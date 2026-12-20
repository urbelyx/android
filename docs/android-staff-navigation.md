# Urbelyx Staff — навигация и границы модулей

Текущая Compose-оболочка использует общий `feature:work` для двух реальных контуров: `/api/worker/v1` для исполнителя и `/api/staff-mobile/v1` для сотрудников с панельными полномочиями. `feature:demo` остаётся отдельным debug-only synthetic adapter и не является источником прав или интеграцией.

## Разделы по правам роли

Меню сотрудника собирается из прав, которые Core присылает в `GET /me` (перечитывается при каждом возвращении в приложение). Свои экраны есть у очереди, проверки отчётов и исполнителей. Раздел, у которого сервер указал `screen: "view"` и название (сейчас «Должники»), рисуется универсальным экраном `feature/work/ServerSection.kt`: поиск, отборы, список со страницами и карточка «подпись — значение» строго по ответу `GET /<id>/view`. Право дали — пункт появился, убрали — пропал и открытый раздел закрылся; новая версия приложения для такого раздела не нужна. Данные раздела хранятся только в памяти. Контракт — Core `docs/android-staff-mobile-api.md`.

## Карта навигации

```text
Вход (выбор рабочего контура; полномочия определяет Core)
├── Исполнитель → реальный Worker API
│   └── Мои назначенные заявки → карточка → start / progress / фото / отчёт на проверку
├── Мастер / руководитель → реальный Staff Mobile API
│   └── Очередь разрешённых ЖЭУ → карточка → назначение исполнителя → контроль статуса / срока
└── Debug: «Прототип на синтетических данных»
    ├── Обзор → метрики / работа, требующая внимания
    ├── Работа → Все / Заявки / Обращения / Поручения → карточка
    │   ├── Исполнитель: начать → заполнить результат → отправить на проверку
    │   ├── Мастер: назначить исполнителя в демо
    │   └── Оператор АДС: направить обращение / принять или вернуть отчёт
    ├── Объекты → дом → новый черновик осмотра / фиксация дефекта
    ├── Чаты → список сообщений → отправить сообщение в демо-диалог
    └── Ещё → уведомления / офлайн и очередь / профиль и хранение
```

Роль в demo — это переключатель сценария, а не представление серверной роли или разрешения. Все четыре ролевых сценария используют один навигационный shell, общие токены, статусы, заголовки, формы и сообщения. Нижняя навигация: Обзор, Работа, Объекты, Чаты, Ещё; вложенные страницы имеют видимый Back. При смене контекста обзор открывается с начала списка.

### Модель рабочего стола

Один layout сводки показывает разные рабочие показатели и приоритетные записи для выбранного демонстрационного контекста:

| Контекст демо | Показатели | Приоритетные записи |
|---|---|---|
| Исполнитель | Назначено, в работе, возвращено, просрочено — только работы текущего синтетического исполнителя | Назначения, возвраты и просрочки |
| Мастер ЖЭУ | Открыто, в работе, не назначено, просрочено — синтетический scope подразделения | Неназначенные, возвращённые и просроченные работы |
| Оператор АДС | Новые обращения, результаты на проверке, возвраты, просрочки | Новые обращения, отчёты на проверке, просрочки |
| Начальник подразделения | Открытые работы, в работе, возвраты, просрочки | Просрочки и возвраты, затем отчёты на проверке |

Карточки показывают срок и отдельную метку просрочки. «Последнее обновление» выбирается по `updatedOrder` синтетической записи, а не по положению в seed-списке. Для Core этот порядок должен приходить из серверного `updated_at`/sequence. Число операций outbox отражается только в состоянии синхронизации и никогда не используется как размер рабочей очереди. Осмотр и дефект имеют `houseId`; счётчики и детали считаются отдельно для каждого дома. Пустой список, ошибка загрузки с повтором и offline-индикатор представлены разными состояниями.

Очередь исполнителя в демонстрационном наборе содержит только работы, назначенные текущему синтетическому исполнителю. Начало доступно только для его назначенной работы, а отправка результата — только для своей активной работы. Направление в АДС доступно только новому обращению. Эти ограничения нужны для правдоподобного UX-теста; серверный ACL и реальный workflow остаются единственным источником разрешений.

## Поверхность → адаптер → реальное состояние

| Поверхность | Текущее поведение | Адаптер / контракт | Статус |
|---|---|---|---|
| Вход, список/карточка назначенной заявки, start, progress, фото и complete | Прямые HTTPS-запросы и экранные ошибки | Реальный `/api/worker/v1` в `core:network` | `IMPLEMENTED` — только worker сценарий |
| Debug ролевой selector и shell | Общая навигация/фильтры; ролевые сводки; сроки и просрочки; empty/error/offline состояния | `feature:demo/SyntheticDemoRepository`, in-memory | `IMPLEMENTED` как prototype |
| Обращения и поручения из общей очереди прототипа | Отдельные type filters и карточки | Core contracts ещё не подключены | `DESIGNED` / `BLOCKED_API` |
| Дома, осмотры и дефекты | Осмотр/дефект добавляются на карточке выбранного дома; счётчики имеют scope этого дома | House / inspection / defect Core API отсутствует в Android-контрактах | `IMPLEMENTED` на синтетике; live `BLOCKED_API` |
| Чаты, уведомления | Отправка/прочтение меняют только синтетический набор | Message delivery / notification API не подключены | `DESIGNED` / `BLOCKED_API` |
| Offline queue / conflict | Локальные in-memory операции, state machine и действия разрешения конфликта | Только `SyntheticDemoRepository`; не SQLite, не WorkManager, не сеть | `IMPLEMENTED` как демонстрация; production `UNVERIFIED` |
| Профиль и хранение | Показывает scope demo; подтверждение сброса удаляет синтетический набор | Без backend/storage | `IMPLEMENTED` как prototype |

## Required Core API contracts before live role flows

- **Capability bootstrap:** authenticated user, permission codes + object scope/membership/assignment; UI-видимость не заменяет server-side ACL.
- **Supervisor queue:** очередь заявок/поручений своего scope, версии/курсоры, сроки/статус, действия назначения и передачи исполнителю с idempotency + audit.
- **Dispatcher actions:** обращение → регистрация/связывание с заявкой/поручением; отдельные `review_accept`/`review_return`, не смешивать с worker `report_submitted` или закрытием обращения.
- **Objects/inspection/defects:** доступные дома/помещения, inspections/defects DTOs, переходы и вложения; server ACL и история каждого изменения.
- **Messages/notices:** список/диалог, отправка, read receipt, delivery state и push subscription с fail-safe scope.
- **Sync:** versioned entity DTO, operation idempotency, conflict response с серверной версией, attachment upload tickets, cursor updates, revoked-session response. Сначала зашифрованная Room DB/outbox и файлы; затем WorkManager, backoff и crash/reboot recovery.

## Validation in this slice

Ten `feature:demo` instrumentation tests run on an Android 15 emulator and exercise all five main sections, four dashboard contexts, latest-record ordering, house-scoped inspections/defects, executor assignment scope/start/report, master reassignment, dispatcher appeal routing/review, empty/error recovery and offline queue/conflict resolution. One app instrumentation test opens the debug prototype from the actual login Activity. Manual emulator captures cover 411 dp and 320 dp widths, long address/title text, scrollable work cards and role-specific dashboards. CI boots the Android 35 emulator and runs the connected tests. They test only synthetic scenarios; no live backend, permissions or cross-organization ACL are simulated as production truth.

## Verified Core API surface for the mobile integration

Source audit on this branch against the current server tree (not inferred from demo):

| Workflow | Existing route / handler | Existing Core service and authorization | Mobile status |
|---|---|---|---|
| App login and worker session | `POST /api/staff-app/v1/auth/login` resolves account type; worker bearer then uses `/api/worker/v1` | `src/staff-app-login-api.js` creates the existing worker session after one server-side identity/password check | Directly integrated; no role selector or speculative failed login |
| Assigned work list/card | `GET /api/worker/v1/applications[?status=]`, `GET /applications/:id` | `listWorkerApplications` / `getWorkerApplication` in `src/modules/applications-read/repository.js`; active worker, explicit assignee, live recursive JEU membership, not archived | Directly integrated |
| Worker start/progress/report | `POST /applications/:id/start`, `/progress`, `/complete` with `Idempotency-Key` | `applyWorkerApplicationOperation` transaction in `src/db.js`; verifies current account, exact assignee, JEU membership and lifecycle state; records history and immutable completion report | Directly integrated; unassigned same-JEU claim now rejected server-side |
| Worker photos | `POST /applications/:id/photos`, `GET /applications/:id/photos/:attachmentId` | Worker attachment handlers in `src/worker-mobile-api.js`; verifies assigned active work and normalizes image before persistence | Directly integrated for upload |
| Staff mobile session and access | `accountType: staff` from `POST /api/staff-app/v1/auth/login`; bearer then uses `/api/staff-mobile/v1` (`GET /me`, `POST /auth/logout`) | The login resolver applies staff credentials/TOTP, Roles capabilities, active department scope and creates the existing hashed revocable staff session; staff API rechecks current access on every request | Real server contract; connected in Android; navigation uses server-returned capabilities |
| Master department queue/detail | `GET /departments`, `/queue?departmentId=…`, `/applications/:id` | Existing `listWorkQueue` / `getApplication`; queue/read capabilities and active `departmentIds` scope are both checked; DTO omits requester name/phone | Real server contract; connected in Android |
| Master assignment and monitoring | `GET /departments/:id/assignees`, `POST /applications/:id/assignment` + `Idempotency-Key` | Existing assignee picker and `updateApplication`; Core checks target worker membership, application lifecycle, active department, Roles permission and actor JEU scope under an account row lock; assignment history and existing notification callback remain active | Real server contract; connected in Android; no mobile closure/review endpoint introduced |
| Dispatcher queue and application control | `GET /api/v2/dispatcher/queue`, `/api/v2/applications`, `/api/v2/applications/:id`, `/:id/history`, `/:id/completion-reports`, `POST /:id/completion-review`, `PATCH /:id` in `src/admin.js` | Existing application read/review/update services; `requireApiAdmin`, current admin session, Roles/ACL grants and department scope; mutations have additional permission and CSRF rules | Functionality exists in V2; no Worker bearer contract for Android |
| Signals / operator inbox | `GET /api/v2/signals`, `POST /api/v2/signals/:id/actions` in `src/admin.js` | Existing signal processing service, API-admin session and signal capabilities/scope | Functionality exists in V2; no Worker bearer contract for Android |
| Staff, departments and role capabilities | `/api/v2/workers`, `/api/v2/organization/departments[/:id/members]`, `/api/v2/roles/capabilities`, `/api/v2/roles/accounts/:id/effective-access` | Existing worker/organization/roles modules, API-admin session and server-side capability gates | Admin APIs exist; no mobile worker-token adapter |
| Chats and account notifications | `/api/v2/chats`, `/api/v2/account/notifications[/:channel]` | Existing chat/notification modules, authenticated admin session and capability checks | Admin APIs exist; no mobile worker-token adapter |
| Houses, inspections, defects | No confirmed employee mobile routes surfaced in the inspected server route inventory; existing house/chat/address data is not an inspection workflow contract | No confirmed worker mobile service contract for inspection or defect lifecycle | Keep demo-only; future contract requires Core owner review |

`requireApiAdmin` remains the V2 cookie session path; the Worker API remains executor-only. Staff Mobile API uses a distinct bearer session rather than panel cookies or worker credentials. The account selector only chooses an authentication adapter; capabilities come from Roles and department membership is re-read from Core per request. Current Roles policy is uniform for active panel accounts, so department scope is the effective data fence today; finer business-role capabilities remain a Core policy follow-up, not an Android workaround.

### Current verified vertical slice

`feature:work` now uses the same login and Compose shell for real sessions; the debug-only prototype is launched in a separate debug Activity and its module dependency is `debugImplementation`. The integrated Android 15 QA run uses a disposable PostgreSQL 16 database, the actual Worker API router, a synthetic worker/JEU/application, and a localhost TLS endpoint. It verifies login, real assignment list/card, start, progress history, a JPEG attachment, report-to-review state, app recreation and server-side session revocation. A separate API regression test covers wrong password, unassigned same-JEU, assigned-but-foreign-JEU, idempotent start and logout. See `test/worker-mobile-assignment-scope-postgres16.integration.test.js` and `android/app/src/androidTest/java/ru/urbelyx/staff/WorkerApiEndToEndTest.kt`.

Persistent local database, durable offline queue, background sync and a conflict UI are not implemented in this real slice. Network failure preserves the encrypted bearer session and displays a retryable error; that behavior is not an offline work capability.
