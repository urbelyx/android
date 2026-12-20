#!/usr/bin/env bash
# Выпуск Urbelyx Staff с Mac владельца одной командой, без входа на Байрам.
#   1. Собрать и подписать APK, проверить подпись, пакет и версию.
#   2. Положить выпуск (latest.json + APK) одним подписанным изменением в ветку staff-apk.
#   3. Дождаться, пока обновлятель на Байраме опубликует его на сайте (он проверяет подпись и SHA-256).
#   4. Включить версию в Core (сервер 207) только после того, как сайт отдаёт новый APK.
set -euo pipefail
usage() {
  cat <<'EOF'
Dry-run by default. Release only with the explicit --apply flag.
scripts/release-staff-apk.sh --version X.Y.Z --version-code N --minimum X.Y.Z \
  --changes-file path/to/changelog.json [--apply]
Apply builds and signs on the owner's Mac, pushes one signed release commit to the
staff-apk branch, waits until the Bayram updater publishes it on the site, then
activates the version in Core. No Bayram login is needed.
EOF
}
version=''; version_code=''; minimum=''; changes_file=''; apply=false
while (($#)); do
  case "$1" in
    --version) version="${2:?}"; shift 2 ;;
    --version-code) version_code="${2:?}"; shift 2 ;;
    --minimum) minimum="${2:?}"; shift 2 ;;
    --changes-file) changes_file="${2:?}"; shift 2 ;;
    --apply) apply=true; shift ;;
    --help|-h) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage >&2; exit 2 ;;
  esac
done
[[ "$version" =~ ^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$ ]] || { echo 'Invalid --version' >&2; exit 2; }
[[ "$minimum" =~ ^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$ ]] || { echo 'Invalid --minimum' >&2; exit 2; }
[[ "$version_code" =~ ^[1-9][0-9]*$ ]] || { echo 'Invalid --version-code' >&2; exit 2; }
[[ -f "$changes_file" ]] || { echo 'A JSON changelog file is required' >&2; exit 2; }
python3 - "$version" "$minimum" "$changes_file" <<'PY'
import json, sys
version, minimum, path = sys.argv[1:]
def parse(value): return tuple(map(int, value.split('.')))
if parse(minimum) > parse(version): raise SystemExit('minimum supported version cannot exceed release version')
with open(path, encoding='utf-8') as source: changes = json.load(source)
if not isinstance(changes, list) or len(changes) > 30 or any(not isinstance(line, str) or not line.strip() or len(line) > 300 for line in changes):
    raise SystemExit('changelog must be an array of up to 30 short strings')
PY
if [[ "$apply" != true ]]; then
  printf 'DRY RUN: would build and sign Urbelyx Staff %s (versionCode %s) locally.\n' "$version" "$version_code"
  printf 'DRY RUN: would push one signed release commit to the staff-apk branch, wait for the site to publish it, then update Core policy.\n'
  printf 'No build, network, push, or Core update was performed. Re-run with --apply to execute.\n'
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
STAFF_CORE_TARGET="${STAFF_CORE_TARGET:-irkc-linux-207}"
STAFF_CORE_APP_DIR="${STAFF_CORE_APP_DIR:-/opt/irkc-dispatch-bot}"
STAFF_PUBLISH_TIMEOUT="${STAFF_PUBLISH_TIMEOUT:-600}"
# Ключ подписи выпусков — тот же, которым подписывается staff-site (в /etc/urbelyx-staff/allowed_signers на Байраме).
STAFF_RELEASE_GIT_SIGNING_KEY="${STAFF_RELEASE_GIT_SIGNING_KEY:-$(ssh-add -L 2>/dev/null | awk '$3 == "urbelyx-staff-site-signing-primary" {print $1" "$2; exit}')}"
[[ -n "$STAFF_RELEASE_GIT_SIGNING_KEY" ]] || { echo 'The staff-site signing key is not loaded in ssh-agent (urbelyx-staff-site-signing-primary)' >&2; exit 2; }
[[ "$STAFF_CORE_APP_DIR" =~ ^/[A-Za-z0-9_./-]+$ && "$STAFF_CORE_APP_DIR" != *'/../'* && "$STAFF_CORE_APP_DIR" != */.. ]] \
  || { echo 'Remote paths must be absolute and contain only safe path characters' >&2; exit 2; }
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

# 1. Сборка и проверки.
(cd "$project_dir/android" && ./gradlew --no-daemon :app:assembleRelease -PstaffVersionName="$version" -PstaffVersionCode="$version_code")
apk="$project_dir/android/app/build/outputs/apk/release/app-release.apk"
[[ -f "$apk" ]] || { echo 'Signed release APK was not produced' >&2; exit 1; }
build_tools="$ANDROID_HOME/build-tools/$(ls "$ANDROID_HOME/build-tools" | sort -V | tail -1)"
"${APKSIGNER:-$build_tools/apksigner}" verify --verbose --print-certs "$apk" > "$tmp_dir/apksigner.txt"
actual_signer="$(sed -n 's/^Signer #1 certificate SHA-256 digest: //p' "$tmp_dir/apksigner.txt" | head -1 | tr 'A-F' 'a-f')"
expected_signer="$(printf '%s' "$STAFF_RELEASE_SIGNER_SHA256" | tr 'A-F' 'a-f' | tr -d ':')"
[[ "$actual_signer" == "$expected_signer" ]] || { echo 'APK signer does not match the approved release fingerprint' >&2; exit 1; }
# Пакет и версия: apkanalyzer из cmdline-tools, если он есть, иначе aapt2 из build-tools.
badging="$("$build_tools/aapt2" dump badging "$apk" | sed -n '1p')"
badge() { sed -E "s/.* $1='([^']*)'.*/\1/" <<<"$badging"; }
[[ "$(sed -E "s/^package: name='([^']*)'.*/\1/" <<<"$badging")" == 'ru.urbelyx.staff' ]] || { echo 'Unexpected APK application ID' >&2; exit 1; }
[[ "$(badge versionName)" == "$version" ]] || { echo 'APK version name mismatch' >&2; exit 1; }
[[ "$(badge versionCode)" == "$version_code" ]] || { echo 'APK version code mismatch' >&2; exit 1; }

size="$(wc -c < "$apk" | tr -d ' ')"
sha256="$(shasum -a 256 "$apk" | awk '{print $1}')"
filename="urbelyx-staff-${version}.apk"
manifest="$tmp_dir/latest.json"
python3 - "$manifest" "$version" "$version_code" "$minimum" "${STAFF_PUBLIC_BASE_URL%/}/${filename}" "$sha256" "$size" "$changes_file" <<'PY'
import json, sys
target, version, version_code, minimum, url, sha256, size, changes_path = sys.argv[1:]
with open(changes_path, encoding='utf-8') as source: changes = json.load(source)
with open(target, 'w', encoding='utf-8') as output:
    json.dump({'available': True, 'version': version, 'versionCode': int(version_code), 'minimumSupportedVersion': minimum,
               'downloadUrl': url, 'sha256': sha256, 'sizeBytes': int(size), 'changelog': changes}, output, ensure_ascii=False, separators=(',', ':'))
    output.write('\n')
PY

# 2. Что сейчас опубликовано: versionCode обязан расти; тот же выпуск допускается только для повтора активации.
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

if [[ "$published_sha" != "$sha256" ]]; then
  # 3. Один подписанный выпуск без истории в ветке staff-apk (старые выпуски в ней не копятся).
  remote="$(git -C "$project_dir" remote get-url origin)"
  old_tip="$(git ls-remote "$remote" refs/heads/staff-apk | awk '{print $1}')"
  repo="$tmp_dir/staff-apk"
  git init -q "$repo"
  cp "$manifest" "$repo/latest.json"
  cp "$apk" "$repo/$filename"
  git -C "$repo" add latest.json "$filename"
  git -C "$repo" -c user.name="$(git -C "$project_dir" config user.name)" -c user.email="$(git -C "$project_dir" config user.email)" \
    -c gpg.format=ssh -c user.signingkey="key::$STAFF_RELEASE_GIT_SIGNING_KEY" \
    commit -q -S -m "Выпуск Urbelyx Staff ${version} (versionCode ${version_code})"
  printf 'release namespaces="git" %s\n' "$STAFF_RELEASE_GIT_SIGNING_KEY" > "$tmp_dir/allowed_signers"
  git -C "$repo" -c gpg.format=ssh -c gpg.ssh.allowedSignersFile="$tmp_dir/allowed_signers" verify-commit HEAD >/dev/null 2>&1 \
    || { echo 'The release commit signature did not verify locally' >&2; exit 1; }
  git -C "$repo" push -q --force-with-lease="refs/heads/staff-apk:${old_tip}" "$remote" HEAD:refs/heads/staff-apk
  echo "Pushed signed release ${version} to staff-apk; waiting for the site to publish it (up to ${STAFF_PUBLISH_TIMEOUT}s)."

  deadline=$((SECONDS + STAFF_PUBLISH_TIMEOUT))
  until [[ "$(curl -fsS --max-time 20 "$STAFF_PUBLIC_MANIFEST_URL" 2>/dev/null | python3 -c 'import json,sys
try: print(json.load(sys.stdin).get("sha256") or "")
except Exception: print("")')" == "$sha256" ]]; do
    (( SECONDS < deadline )) || { echo 'The site did not publish the release in time; Core was not changed. Check urbelyx-staff-update on Bayram.' >&2; exit 1; }
    sleep 15
  done
else
  echo "The site already serves ${version} with the same SHA-256; skipping the push."
fi
downloaded_sha="$(curl -fsS --max-time 300 "${STAFF_PUBLIC_BASE_URL%/}/${filename}" | shasum -a 256 | awk '{print $1}')"
[[ "$downloaded_sha" == "$sha256" ]] || { echo 'The published APK does not match the built APK; Core was not changed.' >&2; exit 1; }

# 4. Только теперь — версия в Core.
ssh -o BatchMode=yes "$STAFF_CORE_TARGET" "cd '${STAFF_CORE_APP_DIR}' && docker compose exec -T bot node /app/scripts/set-staff-app-version.mjs --manifest-stdin" < "$manifest"
printf 'Released Urbelyx Staff %s (%s bytes, SHA-256 %s): site published, Core policy updated.\n' "$version" "$size" "$sha256"
