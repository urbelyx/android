#!/usr/bin/env bash
set -euo pipefail

root=$(cd -- "$(dirname -- "$0")/.." && pwd)
fixture=${QA_FIXTURE_FILE:?QA_FIXTURE_FILE must point to the isolated QA fixture JSON}
suite=${1:?pass worker, ads, foreman, power, ai, workers, or code}
args_file=$(mktemp "${TMPDIR:-/tmp}/urbelyx-staff-e2e-args.XXXXXX")
trap 'rm -f "$args_file"' EXIT
adb_cmd=$(command -v adb || printf '%s/platform-tools/adb' "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}")
[[ -x "$adb_cmd" ]] || { echo 'adb is unavailable; install Android platform-tools or set ANDROID_HOME.' >&2; exit 2; }
"$adb_cmd" reverse tcp:3443 tcp:3443
"$adb_cmd" reverse tcp:3444 tcp:3444

node - "$fixture" "$suite" "$args_file" <<'NODE'
const fs = require('node:fs');
const f = JSON.parse(fs.readFileSync(process.argv[2], 'utf8'));
const suite = process.argv[3];
const common = { workerApiBaseUrl: f.baseUrl, workerControlSecret: f.controlSecret };
const suites = {
  worker: {
    class: 'ru.urbelyx.staff.WorkerApiEndToEndTest',
    args: { ...common, workerLogin: f.login, workerPassword: f.password,
      workerApplicationId: f.applicationId, workerOfflineApplicationId: f.offlineApplicationId },
  },
  ads: {
    class: 'ru.urbelyx.staff.StaffReviewRolesEndToEndTest',
    args: { ...common, workerLogin: f.login, workerPassword: f.password, adsApplicationId: f.adsApplicationId,
      operatorLogin: f.operatorLogin, operatorPassword: f.operatorPassword,
      leaderLogin: f.leaderLogin, leaderPassword: f.leaderPassword,
      directorLogin: f.directorLogin, directorPassword: f.directorPassword,
      noProfileLogin: f.noProfileLogin, noProfilePassword: f.noProfilePassword,
      foremanWorkerId: f.foremanWorkerId,
      revokedOperatorLogin: f.revokedOperatorLogin, revokedOperatorPassword: f.revokedOperatorPassword,
      foreignApplicationId: f.foreignApplicationId, foreignReportId: f.foreignReportId },
  },
  workers: {
    class: 'ru.urbelyx.staff.WorkersEndToEndTest',
    args: { ...common, foremanLogin: f.foremanLogin, foremanPassword: f.foremanPassword, workerId: f.workerId,
      workersPeerId: f.workersPeerId, workersOnLeaveId: f.workersOnLeaveId, workersTransferApplicationId: f.workersTransferApplicationId },
  },
  ai: {
    class: 'ru.urbelyx.staff.AiSuggestionEndToEndTest',
    args: { ...common, foremanLogin: f.foremanLogin, foremanPassword: f.foremanPassword,
      aiSuggestionId: f.aiSuggestionId, aiApplicationId: f.aiApplicationId, aiToTopicName: f.aiToTopicName },
  },
  power: {
    class: 'ru.urbelyx.staff.PowerJobEndToEndTest',
    args: { ...common, workerLogin: f.login, workerPassword: f.password,
      powerCutoffApplicationId: f.powerCutoffApplicationId, powerRestoreApplicationId: f.powerRestoreApplicationId },
  },
  code: {
    class: 'ru.urbelyx.staff.WorkerCodeLoginEndToEndTest',
    args: { ...common, foremanLogin: f.foremanLogin, foremanPassword: f.foremanPassword, codeWorkerId: f.codeWorkerId },
  },
  foreman: {
    class: 'ru.urbelyx.staff.ForemanAssignmentEndToEndTest',
    args: { ...common, foremanLogin: f.foremanLogin, foremanPassword: f.foremanPassword,
      foremanApplicationId: f.foremanApplicationId, foremanDepartmentId: f.departmentId, foremanWorkerId: f.foremanWorkerId,
      foremanWorkerName: 'QA Android Исполнитель' },
  },
};
const selected = suites[suite];
if (!selected) throw new Error(`Unsupported E2E suite: ${suite}`);
if (process.env.GITHUB_ACTIONS === 'true') {
  for (const value of [...Object.values(selected.args), selected.class]) console.log(`::add-mask::${value}`);
}
const args = { ...selected.args, class: selected.class };
fs.writeFileSync(process.argv[4], Object.entries(args).map(([key, value]) =>
  `-Pandroid.testInstrumentationRunnerArguments.${key}=${value}`,
).join('\0'), { mode: 0o600 });
NODE

runner_args=()
while IFS= read -r -d '' arg || [[ -n "$arg" ]]; do runner_args+=("$arg"); done < "$args_file"
if "$adb_cmd" shell pm list packages | grep -q '^package:ru\.urbelyx\.staff$'; then
  "$adb_cmd" shell pm clear ru.urbelyx.staff >/dev/null
fi
cd "$root/android"
./gradlew --no-daemon --no-configuration-cache :app:connectedDebugAndroidTest "${runner_args[@]}"
