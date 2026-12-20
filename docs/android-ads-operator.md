# Urbelyx Staff — operator AD workflow

Status: implemented and verified against a disposable Urbelyx Core + PostgreSQL 16 backend and Android emulator. This is QA evidence, not a production deployment or pilot.

## UI → API → Core → authorization → tests

| Mobile surface | `/api/staff-mobile/v1` contract | Existing Core path | Enforcement / evidence |
| --- | --- | --- | --- |
| Queue filters: active, new, urgent, awaiting review | `GET /queue?departmentId=&filter=` | `listWorkQueue()` / applications read service | Current staff session, Roles API capability, department list; foreign department is hidden. |
| Application details, history, worker report | `GET /applications/:id`, `/applications/:id/history`, `/applications/:id/completion-reports` | Existing application read/history/completion report services | Current capability and application read ACL; personal fields are omitted without personal-data capability. |
| Report photo | `GET /applications/:id/attachments/:attachmentId/{thumbnail,preview}` | Existing application attachment lookup and photo store | Report-link validation, attachment capability, Core ACL; validated stored filename, private/no-store response. |
| Accept / return with reason | `POST /applications/:id/completion-review`, `Idempotency-Key: <UUID>`, `{reportId, decision, note}` | Existing `reviewApplicationCompletion()` transaction | Capability + live department/object scope checked at route and again under the Core transaction lock. Application, report, history, closure event, notifications, and mobile receipt commit together. |
| State after decision | Review response plus `GET /applications/:id` and refreshed queue | Existing `getApplication()` and application queue | Client displays confirmed Core state; an unresolved local UUID remains available for retry after activity recreation. |

No second application lifecycle is added. Returning a report leaves the existing Core report-review workflow in its returned state; accepting it uses Core's existing close/history/notification behavior.

## Idempotency and unresolved outcomes

The Android SQLCipher Room database v4 stores one pending review per profile/application with the report ID, decision, reason, UUID and last error. Re-entering the same decision returns the existing UUID; a different decision is blocked until the previous operation is resolved. Core stores the receipt in `staff_mobile_operations` in the same transaction as the review. Retrying the UUID with a different payload is rejected. A lost response after commit returns the stored result and does not add a second history entry, closure event, report, or receipt.

The user must retry an unresolved operation explicitly. A revoked session or changed object scope prevents action; the local operation is retained for later reconciliation rather than silently discarded or resent in the background.

## Current Roles API behavior and scope

The current Roles service uses the repository's uniform-panel test policy: every active user with administrative-panel access receives the same panel capabilities, independent of role name and individual grants. Therefore `application.completion_review` is currently available to all such panel users; this implementation does not claim a per-role AD-only restriction or add one. Staff mobile still uses a separate bearer/session contract and rechecks the current Core capability and object/department scope; it does not reuse worker bearer tokens. Deactivating a panel user revokes their access. A future differentiated operator permission model requires a Core Roles policy change, not an Android role-name check.

Department scope is checked from current membership / all-departments access for the mobile object. In the current shared Core test policy, this mobile check is deliberately exercised with a staff user lacking that application's department membership, and is not generalized to other panel endpoints.

## Verification

- `node --test test/staff-mobile-api.test.js test/worker-department-scope.test.js` — 10 passed.
- Disposable PostgreSQL 16: `test/staff-mobile-completion-review-postgres16.integration.test.js` — passed lost-response replay/no-duplicate checks for acceptance, and return-with-reason checks for `in_progress`, returned report state, history and worker notification outbox; also foreign department denial and membership revocation.
- Android emulator: `AdsOperatorEndToEndTest#workerReportIsReviewedOnceByAdsOperatorAndSurvivesLostResponse` — passed worker submission, queue/report/photo view, accept, response loss, Activity recreation, same-UUID replay, clearing the reconciliation action after refreshed confirmation, foreign JEU denial, and revoked operator session denial.
- Android emulator regression: `ForemanAssignmentEndToEndTest#masterReadsDepartmentQueueAndAssignsWorkerThroughCore` — passed.
- Android `:core:offline:connectedDebugAndroidTest` — 7 tests passed, including Room reopen / stable review UUID.
- Debug and Android-test APK build tasks completed before these targeted checks.

Screenshots from the isolated test are kept outside the repository under `/tmp/urbelyx-ads-operator-e2e/verified-20261104/`.
