#!/usr/bin/env bash
# Выпуск Urbelyx Про (новая платформа) с Mac владельца. Три шага, каждый — своим флагом:
#   --apply     собрать и подписать APK из чистого дерева, проверить подпись, пакет, версию и коммит внутри APK;
#               положить выпуск (APK + latest.json) в ~/Downloads/urbelyx-release/<версия>/. Ничего не публикует.
#   --publish   выложить на сайт (ветка staff-apk; обновлятель сайта проверяет подпись коммита и SHA-256).
#               ТОЛЬКО по слову владельца: выпуск заменит приложение на телефонах сотрудников.
#   --activate  объявить версию ядру новой платформы на 207 (infra deploy/bin/app-version.sh) — только когда сайт
#               уже отдаёт этот APK. Тоже по слову владельца. Запускать вместе с --publish (одна сборка):
#               повторная сборка может дать другой SHA-256, и тогда скрипт откажется менять ядро.
# Старую систему (/opt/irkc-dispatch-bot, set-staff-app-version.mjs) скрипт больше не трогает.
set -euo pipefail
usage() {
  cat <<'USAGE'
Dry-run by default.
scripts/release-staff-apk.sh --version X.Y.Z --version-code N --minimum X.Y.Z --minimum-build N \
  --changes-file path/to/changelog.json [--apply] [--publish] [--activate]
  --apply     build and sign on the owner's Mac into ~/Downloads/urbelyx-release/<version>/ (nothing is published)
  --publish   owner's word only: push the signed release to the staff-apk branch and wait for the site
  --activate  owner's word only: set the version in the new-platform core on 207 (bin/app-version.sh)
USAGE
}
version=''; version_code=''; minimum=''; minimum_build=''; changes_file=''; apply=false; publish=false; activate=false
while (($#)); do
  case "$1" in
    --version) version="${2:?}"; shift 2 ;;
    --version-code) version_code="${2:?}"; shift 2 ;;
    --minimum) minimum="${2:?}"; shift 2 ;;
    --minimum-build) minimum_build="${2:?}"; shift 2 ;;
    --changes-file) changes_file="${2:?}"; shift 2 ;;
    --apply) apply=true; shift ;;
    --publish) publish=true; apply=true; shift ;;
    --activate) activate=true; apply=true; shift ;;
    --help|-h) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage >&2; exit 2 ;;
  esac
done
[[ "$version" =~ ^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$ ]] || { echo 'Invalid --version' >&2; exit 2; }
[[ "$version_code" =~ ^[1-9][0-9]*$ ]] || { echo 'Invalid --version-code' >&2; exit 2; }
[[ "$minimum" =~ ^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$ ]] || { echo 'Invalid --minimum (site: minimum supported version X.Y.Z)' >&2; exit 2; }
[[ "$minimum_build" =~ ^[1-9][0-9]*$ ]] || { echo 'Invalid --minimum-build (core: minimum versionCode)' >&2; exit 2; }
[[ -f "$changes_file" ]] || { echo 'A JSON changelog file is required' >&2; exit 2; }
python3 - "$version" "$minimum" "$version_code" "$minimum_build" "$changes_file" <<'PY'
import json, sys
version, minimum, code, minimum_build, path = sys.argv[1:]
def parse(value): return tuple(map(int, value.split('.')))
if parse(minimum) > parse(version): raise SystemExit('--minimum cannot exceed --version')
if int(minimum_build) > int(code): raise SystemExit('--minimum-build cannot exceed --version-code')
with open(path, encoding='utf-8') as source: changes = json.load(source)
if not isinstance(changes, list) or len(changes) > 30 or any(not isinstance(line, str) or not line.strip() or len(line) > 300 for line in changes):
    raise SystemExit('changelog must be an array of up to 30 short strings')
PY
if [[ "$apply" != true ]]; then
  printf 'DRY RUN: would build and sign Urbelyx %s (versionCode %s; minimum %s / build %s) into ~/Downloads/urbelyx-release/%s/.\n' \
    "$version" "$version_code" "$minimum" "$minimum_build" "$version"
  printf 'DRY RUN: --publish would push it to the staff-apk branch (site); --activate would set it in the core on 207.\n'
  printf 'No build, network, push, or core update was performed.\n'
  exit 0
fi
[[ "$(uname -s)" == 'Darwin' ]] || { echo 'Release signing is restricted to the owner Mac' >&2; exit 2; }

# Настройки по умолчанию для Mac владельца; пароль ключа подписи берётся из связки ключей и не выводится.
KEYCHAIN_ITEM="${STAFF_RELEASE_KEYCHAIN_ITEM:-Urbelyx Staff release key}"
export ANDROID_RELEASE_KEYSTORE_PATH="${ANDROID_RELEASE_KEYSTORE_PATH:-$HOME/.urbelyx-staff/urbelyx-staff-release.jks}"
export ANDROID_RELEASE_KEY_ALIAS="${ANDROID_RELEASE_KEY_ALIAS:-urbelyx-staff}"
if [[ -z "${ANDROID_RELEASE_STORE_PASSWORD:-}" ]]; then
  ANDROID_RELEASE_STORE_PASSWORD="$(security find-generic-password -s "$KEYCHAIN_ITEM" -a urbelyx-staff -w)" \
    || { echo "Keychain item \"$KEYCHAIN_ITEM\" is not readable" >&2; exit 2; }
  export ANDROID_RELEASE_STORE_PASSWORD
fi
export ANDROID_RELEASE_KEY_PASSWORD="${ANDROID_RELEASE_KEY_PASSWORD:-$ANDROID_RELEASE_STORE_PASSWORD}"
STAFF_RELEASE_SIGNER_SHA256="${STAFF_RELEASE_SIGNER_SHA256:-EB:7D:75:82:2A:FB:07:B0:57:2A:7A:3D:A8:4E:50:18:72:38:C5:38:FA:8E:B8:69:28:66:B0:FB:A9:1F:84:76}"
STAFF_PUBLIC_BASE_URL="${STAFF_PUBLIC_BASE_URL:-https://edge.sky-guide.ru/releases}"
STAFF_PUBLIC_MANIFEST_URL="${STAFF_PUBLIC_MANIFEST_URL:-https://edge.sky-guide.ru/latest.json}"
# Ядро новой платформы на 207 (не старая система): папка установки infra/deploy.
STAFF_CORE_TARGET="${STAFF_CORE_TARGET:-irkc-linux-207}"
STAFF_CORE_DEPLOY_DIR="${STAFF_CORE_DEPLOY_DIR:-urbelyx-platform/infra/deploy}"
STAFF_PUBLISH_TIMEOUT="${STAFF_PUBLISH_TIMEOUT:-600}"
# Название и значок в сборке (-PstaffBrand) и подпись приложения, которая обязана получиться.
STAFF_BRAND="${STAFF_BRAND:-yadro}"
STAFF_APP_LABEL="${STAFF_APP_LABEL:-Ядро}"
[[ "$STAFF_BRAND" =~ ^[a-z][a-z0-9-]*$ ]] || { echo 'Invalid STAFF_BRAND' >&2; exit 2; }
# Адрес ядра вшивается в приложение: телефон с неверным адресом исправит только новая сборка.
STAFF_SERVER_URL="${STAFF_SERVER_URL:-https://yadro.sky-guide.ru:8443}"
STAFF_SERVER_URL="${STAFF_SERVER_URL%/}"
[[ "$STAFF_SERVER_URL" =~ ^https://[A-Za-z0-9.-]+(:[0-9]+)?$ ]] || { echo 'Invalid STAFF_SERVER_URL (https://host[:port])' >&2; exit 2; }
gradle_args=("-PstaffBrand=$STAFF_BRAND" "-PstaffServerUrl=$STAFF_SERVER_URL")
STAFF_RELEASE_DIR="${STAFF_RELEASE_DIR:-$HOME/Downloads/urbelyx-release}"
[[ "$STAFF_CORE_DEPLOY_DIR" =~ ^[A-Za-z0-9_./-]+$ && "$STAFF_CORE_DEPLOY_DIR" != *'..'* ]] \
  || { echo 'Core deploy path must contain only safe path characters' >&2; exit 2; }
[[ "$STAFF_CORE_TARGET" =~ ^([A-Za-z0-9_.-]+@)?[A-Za-z0-9_.-]+$ ]] || { echo 'SSH target must be a host name or user@host' >&2; exit 2; }
[[ "$STAFF_PUBLISH_TIMEOUT" =~ ^[1-9][0-9]*$ ]] || { echo 'Invalid STAFF_PUBLISH_TIMEOUT' >&2; exit 2; }
python3 - "$STAFF_PUBLIC_BASE_URL" "$STAFF_PUBLIC_MANIFEST_URL" <<'PY'
import sys
from urllib.parse import urlparse
for value in sys.argv[1:]:
    url = urlparse(value)
    if url.scheme != 'https' or not url.hostname or url.username or url.password or url.query or url.fragment:
        raise SystemExit('Public URLs must be HTTPS without credentials, query, or fragment')
PY
[[ -f "$ANDROID_RELEASE_KEYSTORE_PATH" ]] || { echo 'Release keystore is not readable at the configured path' >&2; exit 2; }
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export PATH="$JAVA_HOME/bin:$PATH"

project_dir="$(cd "$(dirname "$0")/.." && pwd)"
tmp_dir="$(mktemp -d "${TMPDIR:-/tmp}/urbelyx-staff-release.XXXXXX")"
trap 'rm -rf "$tmp_dir"' EXIT
# Выпуск — только из закоммиченного кода: коммит внутри APK должен совпасть с тем, что лежит в git.
[[ -z "$(git -C "$project_dir" status --porcelain)" ]] || { echo 'Working tree has uncommitted changes; release only from a clean commit' >&2; exit 1; }
commit="$(git -C "$project_dir" rev-parse HEAD)"

# Публиковать можно, только когда ядро уже отвечает по адресу, который вшивается в приложение.
if [[ "$publish" == true || "$activate" == true ]]; then
  curl -fsS --max-time 30 -o /dev/null "$STAFF_SERVER_URL/app/version" \
    || { echo "The core does not answer at $STAFF_SERVER_URL; nothing was built or published" >&2; exit 1; }
fi

# 1. Сборка и проверки.
(cd "$project_dir/android" && ./gradlew --no-daemon :app:assembleRelease -PstaffVersionName="$version" -PstaffVersionCode="$version_code" "${gradle_args[@]}")
apk="$project_dir/android/app/build/outputs/apk/release/app-release.apk"
[[ -f "$apk" ]] || { echo 'Signed release APK was not produced' >&2; exit 1; }
build_tools="$ANDROID_HOME/build-tools/$(ls "$ANDROID_HOME/build-tools" | sort -V | tail -1)"
"${APKSIGNER:-$build_tools/apksigner}" verify --verbose --print-certs "$apk" > "$tmp_dir/apksigner.txt"
actual_signer="$(sed -n 's/^Signer #1 certificate SHA-256 digest: //p' "$tmp_dir/apksigner.txt" | head -1 | tr 'A-F' 'a-f')"
expected_signer="$(printf '%s' "$STAFF_RELEASE_SIGNER_SHA256" | tr 'A-F' 'a-f' | tr -d ':')"
[[ "$actual_signer" == "$expected_signer" ]] || { echo 'APK signer does not match the approved release fingerprint' >&2; exit 1; }
"$build_tools/aapt2" dump badging "$apk" > "$tmp_dir/badging.txt"
badging="$(sed -n '1p' "$tmp_dir/badging.txt")"
badge() { sed -E "s/.* $1='([^']*)'.*/\1/" <<<"$badging"; }
[[ "$(sed -E "s/^package: name='([^']*)'.*/\1/" <<<"$badging")" == 'ru.urbelyx.staff' ]] || { echo 'Unexpected APK application ID' >&2; exit 1; }
[[ "$(badge versionName)" == "$version" ]] || { echo 'APK version name mismatch' >&2; exit 1; }
[[ "$(badge versionCode)" == "$version_code" ]] || { echo 'APK version code mismatch' >&2; exit 1; }
grep -qxF "application-label:'$STAFF_APP_LABEL'" "$tmp_dir/badging.txt" || { echo "APK label is not \"$STAFF_APP_LABEL\": check -PstaffBrand" >&2; exit 1; }
server_hits="$(unzip -p "$apk" 'classes*.dex' | LC_ALL=C grep -acF "$STAFF_SERVER_URL" || true)"
[[ "$server_hits" -gt 0 ]] || { echo "Core address $STAFF_SERVER_URL is not inside the APK" >&2; exit 1; }
apk_commit="$(unzip -p "$apk" assets/build-commit.txt 2>/dev/null | tr -d '[:space:]')"
[[ "$apk_commit" == "$commit" ]] || { echo "Commit inside the APK ($apk_commit) differs from HEAD ($commit)" >&2; exit 1; }

size="$(wc -c < "$apk" | tr -d ' ')"
sha256="$(shasum -a 256 "$apk" | awk '{print $1}')"
filename="urbelyx-staff-${version}.apk"
release_dir="$STAFF_RELEASE_DIR/$version"
mkdir -p "$release_dir"
cp "$apk" "$release_dir/$filename"
manifest="$release_dir/latest.json"          # для сайта: ровно поля, которые принимает ops/staff-site/update.py
core_manifest="$release_dir/core-version.json" # для ядра: bin/app-version.sh (минимальная сборка — номером)
python3 - "$manifest" "$core_manifest" "$version" "$version_code" "$minimum" "$minimum_build" "${STAFF_PUBLIC_BASE_URL%/}/${filename}" "$sha256" "$size" "$changes_file" "$commit" <<'PY'
import json, sys
site, core, version, version_code, minimum, minimum_build, url, sha256, size, changes_path, commit = sys.argv[1:]
with open(changes_path, encoding='utf-8') as source: changes = json.load(source)
common = {'available': True, 'version': version, 'versionCode': int(version_code), 'downloadUrl': url,
          'sha256': sha256, 'sizeBytes': int(size), 'changelog': changes}
for target, extra in ((site, {'minimumSupportedVersion': minimum}), (core, {'minimumBuild': int(minimum_build), 'commit': commit})):
    with open(target, 'w', encoding='utf-8') as output:
        json.dump({**common, **extra}, output, ensure_ascii=False, separators=(',', ':'))
        output.write('\n')
PY
printf 'Built Urbelyx %s (versionCode %s, commit %s): %s (%s bytes, SHA-256 %s).\n' "$version" "$version_code" "${commit:0:12}" "$release_dir/$filename" "$size" "$sha256"
if [[ "$publish" != true && "$activate" != true ]]; then
  echo 'Nothing was published. --publish and --activate need the owner'"'"'s word.'
  exit 0
fi

# 2. Сайт: versionCode обязан расти; тот же выпуск допускается только для повтора.
curl -fsS --max-time 30 "$STAFF_PUBLIC_MANIFEST_URL" > "$tmp_dir/published.json"
published_sha="$(python3 -c 'import json,sys; m=json.load(open(sys.argv[1])); print(m.get("sha256") or "")' "$tmp_dir/published.json")"
node --input-type=module - "$project_dir" "$tmp_dir/published.json" "$version_code" "$version" "$sha256" <<'JS'
import { readFile } from 'node:fs/promises';
import { pathToFileURL } from 'node:url';
const [, , projectDir, path, nextCodeText, version, sha256] = process.argv;
const { assertVersionCodeAdvance } = await import(pathToFileURL(`${projectDir}/scripts/staff-release-version-code.mjs`));
const previous = JSON.parse(await readFile(path, 'utf8'));
assertVersionCodeAdvance(previous.versionCode || 0, nextCodeText, {
  previousVersion: previous.version ?? undefined, nextVersion: version,
  previousSha256: previous.sha256 ?? undefined, nextSha256: sha256,
});
JS

if [[ "$publish" == true && "$published_sha" != "$sha256" ]]; then
  # Ключ подписи выпусков — тот же, которым подписывается staff-site (allowed_signers обновлятеля сайта).
  STAFF_RELEASE_GIT_SIGNING_KEY="${STAFF_RELEASE_GIT_SIGNING_KEY:-$(ssh-add -L 2>/dev/null | awk '$3 == "urbelyx-staff-site-signing-primary" {print $1" "$2; exit}')}"
  [[ -n "$STAFF_RELEASE_GIT_SIGNING_KEY" ]] || { echo 'The staff-site signing key is not loaded in ssh-agent (urbelyx-staff-site-signing-primary)' >&2; exit 2; }
  # Сайт забирает выпуски из LoliCatis/urbelyx-staff-android (install-vps.sh, repo_url), а не из репозитория кода:
  # выпуск, отправленный в origin (urbelyx/android), сайт никогда не увидит. Способ входа в git — как у origin.
  remote="${STAFF_SITE_REMOTE:-$(git -C "$project_dir" remote get-url origin | sed -E 's#[^/:]+/[^/:]+$#LoliCatis/urbelyx-staff-android.git#')}"
  old_tip="$(git ls-remote "$remote" refs/heads/staff-apk | awk '{print $1}')"
  repo="$tmp_dir/staff-apk"
  git init -q "$repo"
  cp "$manifest" "$repo/latest.json"
  cp "$apk" "$repo/$filename"
  git -C "$repo" add latest.json "$filename"
  git -C "$repo" -c user.name="$(git -C "$project_dir" config user.name)" -c user.email="$(git -C "$project_dir" config user.email)" \
    -c gpg.format=ssh -c user.signingkey="key::$STAFF_RELEASE_GIT_SIGNING_KEY" \
    commit -q -S -m "Выпуск Urbelyx ${version} (versionCode ${version_code})"
  printf 'release namespaces="git" %s\n' "$STAFF_RELEASE_GIT_SIGNING_KEY" > "$tmp_dir/allowed_signers"
  git -C "$repo" -c gpg.format=ssh -c gpg.ssh.allowedSignersFile="$tmp_dir/allowed_signers" verify-commit HEAD >/dev/null 2>&1 \
    || { echo 'The release commit signature did not verify locally' >&2; exit 1; }
  git -C "$repo" push -q --force-with-lease="refs/heads/staff-apk:${old_tip}" "$remote" HEAD:refs/heads/staff-apk
  echo "Pushed signed release ${version} to staff-apk; waiting for the site to publish it (up to ${STAFF_PUBLISH_TIMEOUT}s)."
  deadline=$((SECONDS + STAFF_PUBLISH_TIMEOUT))
  until [[ "$(curl -fsS --max-time 20 "$STAFF_PUBLIC_MANIFEST_URL" 2>/dev/null | python3 -c 'import json,sys
try: print(json.load(sys.stdin).get("sha256") or "")
except Exception: print("")')" == "$sha256" ]]; do
    (( SECONDS < deadline )) || { echo 'The site did not publish the release in time; the core was not changed.' >&2; exit 1; }
    sleep 15
  done
elif [[ "$published_sha" == "$sha256" ]]; then
  echo "The site already serves ${version} with the same SHA-256."
fi

if [[ "$activate" == true ]]; then
  # 3. Ядро — только когда сайт отдаёт ровно этот файл: иначе телефоны получат «обновите» без рабочей ссылки.
  downloaded_sha="$(curl -fsS --max-time 300 "${STAFF_PUBLIC_BASE_URL%/}/${filename}" | shasum -a 256 | awk '{print $1}')"
  [[ "$downloaded_sha" == "$sha256" ]] || { echo 'The site does not serve this APK; the core was not changed.' >&2; exit 1; }
  ssh -o BatchMode=yes "$STAFF_CORE_TARGET" "cd \"\$HOME/${STAFF_CORE_DEPLOY_DIR}\" && bin/app-version.sh --manifest-stdin" < "$core_manifest"
  printf 'Core on %s now announces Urbelyx %s (versionCode %s, minimum build %s).\n' "$STAFF_CORE_TARGET" "$version" "$version_code" "$minimum_build"
fi
