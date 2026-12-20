#!/usr/bin/env bash
set -Eeuo pipefail

repo_root=$(cd -- "$(dirname -- "$0")/.." && pwd)
site_dir="$repo_root/ops/staff-site"
[[ "$(docker context show)" == desktop-linux ]] || { echo "FAIL: Docker context must be desktop-linux" >&2; exit 2; }

run_id="$(date -u +%Y%m%dT%H%M%S)-$$-$RANDOM"
project="urbelyx-staff-site-test-$run_id"
network="$project-net"
core="$project-core"
site="$project-site"
image="urbelyx-staff-site-test:$run_id"
tmp=$(mktemp -d)
port="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1]); s.close()')"
failures=0
checks=0

cleanup() {
  docker rm -f "$site" "$core" >/dev/null 2>&1 || true
  docker volume rm "$volume" >/dev/null 2>&1 || true
  docker network rm "$network" >/dev/null 2>&1 || true
  docker image rm "$image" >/dev/null 2>&1 || true
  rm -rf "$tmp"
}
trap cleanup EXIT INT TERM

check_eq() {
  local label=$1 expected=$2 actual=$3
  checks=$((checks + 1))
  if [[ "$actual" == "$expected" ]]; then echo "PASS $label"; else echo "FAIL $label (expected $expected, got $actual)"; failures=$((failures + 1)); fi
}

cat > "$tmp/core.caddy" <<'EOF'
:8080 {
  respond "CORE method={http.request.method} path={http.request.uri.path} xff={http.request.header.X-Forwarded-For}" 200
}
EOF

# The project's releases volume as the Mac release script leaves it (a test-only volume with the run label).
volume="$project-releases"

docker network create --label com.urbelyx.project=urbelyx-staff-android --label "com.urbelyx.qa.run-id=$run_id" "$network" >/dev/null
docker run -d --rm --name "$core" --network "$network" --network-alias core \
  --label com.urbelyx.project=urbelyx-staff-android --label "com.urbelyx.qa.run-id=$run_id" \
  -v "$tmp/core.caddy:/etc/caddy/Caddyfile:ro" caddy:2.11.9-alpine >/dev/null
docker build --pull --file "$site_dir/Dockerfile" --tag "$image" "$site_dir" >/dev/null
docker volume create --label com.urbelyx.project=urbelyx-staff-android --label "com.urbelyx.qa.run-id=$run_id" "$volume" >/dev/null
gateway=$(docker network inspect -f '{{(index .IPAM.Config 0).Gateway}}' "$network")
docker run -d --rm --name "$site" --network "$network" -p "127.0.0.1:$port:8080" \
  --label com.urbelyx.project=urbelyx-staff-android --label "com.urbelyx.qa.run-id=$run_id" \
  -e STAFF_CORE_EDGE_UPSTREAM=http://core:8080 -e "STAFF_SITE_TRUSTED_PROXY=$gateway/32" \
  --read-only --tmpfs /tmp:rw,noexec,nosuid,size=8m -v "$volume:/srv/releases:ro" \
  "$image" >/dev/null

base="http://127.0.0.1:$port"
ready=false
for _ in $(seq 1 60); do
  if curl -fsS --max-time 1 "$base/" -o /dev/null 2>/dev/null; then ready=true; break; fi
  sleep 0.5
done
[[ "$ready" == true ]] || { echo "FAIL Caddy did not become ready" >&2; exit 1; }

checks=$((checks + 1))
if docker exec "$site" wget -q -O /dev/null http://127.0.0.1:8080/; then
  echo "PASS configured container healthcheck command"
else
  echo "FAIL configured container healthcheck command"
  failures=$((failures + 1))
fi

curl_body() { curl --silent --show-error --max-time 5 -H "X-Forwarded-For: $2" -X "$1" "$base$3"; }
curl_code() { curl --silent --output /dev/null --write-out '%{http_code}' --max-time 5 -X "$1" "$base$2"; }

check_eq "homepage is served locally" "200" "$(curl_code GET /)"
check_eq "before the first release /latest.json says nothing is available" "False" "$(curl_body GET 198.51.100.10 /latest.json | python3 -c 'import json,sys; print(json.load(sys.stdin)["available"])')"

# Publish a release into the volume exactly as the release script does (write through a helper container).
docker run --rm -i --network none --label com.urbelyx.project=urbelyx-staff-android --label "com.urbelyx.qa.run-id=$run_id" \
  --user 0:0 -v "$volume:/r" "$image" sh -ec '
    printf "APK-BYTES" > /r/urbelyx-staff-1.0.0.apk
    printf "partial" > /r/urbelyx-staff-1.1.0.apk.uploading
    printf "previous" > /r/latest.json.previous
    printf "{\"available\":true,\"version\":\"1.0.0\",\"versionCode\":1,\"downloadUrl\":\"https://edge.sky-guide.ru/releases/urbelyx-staff-1.0.0.apk\"}\n" > /r/latest.json
    chmod 0644 /r/*' 
check_eq "/latest.json is served from the releases volume, not Core" "1.0.0" "$(curl_body GET 198.51.100.10 /latest.json | python3 -c 'import json,sys; print(json.load(sys.stdin)["version"])')"
check_eq "versioned APK is served" "APK-BYTES" "$(curl_body GET 198.51.100.10 /releases/urbelyx-staff-1.0.0.apk)"
check_eq "versioned APK has the Android package type" "application/vnd.android.package-archive" "$(curl --silent --output /dev/null --write-out '%{content_type}' --max-time 5 "$base/releases/urbelyx-staff-1.0.0.apk")"
check_eq "previous manifest is not served" "404" "$(curl_code GET /releases/latest.json.previous)"
check_eq "unfinished upload is not served" "404" "$(curl_code GET /releases/urbelyx-staff-1.1.0.apk.uploading)"
check_eq "unversioned name is not served" "404" "$(curl_code GET /releases/latest.json)"
check_eq "old /download route is gone" "404" "$(curl_code GET /download)"
check_eq "write to releases is not allowed" "404" "$(curl_code POST /releases/urbelyx-staff-1.0.0.apk)"

while read -r method path; do
  [[ -z "$method" ]] && continue
  actual=$(curl_body "$method" 198.51.100.20 "$path")
  expected="CORE method=$method path=${path%%\?*} xff=198.51.100.20"
  check_eq "allow $method $path" "$expected" "$actual"
done <<'ROUTES'
POST /api/worker/v1/auth/login
GET /api/worker/v1/me
POST /api/worker/v1/auth/logout
GET /api/worker/v1/applications?status=open
GET /api/worker/v1/applications/41
POST /api/worker/v1/applications/41/start
POST /api/worker/v1/applications/41/progress
POST /api/worker/v1/applications/41/photos
POST /api/worker/v1/applications/41/complete
POST /api/staff-app/v1/auth/login
POST /api/staff-app/v1/auth/totp
POST /api/staff-mobile/v1/auth/login
GET /api/staff-mobile/v1/me
POST /api/staff-mobile/v1/auth/logout
GET /api/staff-mobile/v1/departments
GET /api/staff-mobile/v1/queue?departmentId=3
GET /api/staff-mobile/v1/departments/3/assignees
GET /api/staff-mobile/v1/applications/41
GET /api/staff-mobile/v1/applications/41/history
GET /api/staff-mobile/v1/applications/41/completion-reports
GET /api/staff-mobile/v1/applications/41/attachments/9/thumbnail
GET /api/staff-mobile/v1/applications/41/attachments/9/preview
POST /api/staff-mobile/v1/applications/41/assignment
POST /api/staff-mobile/v1/applications/41/completion-review
ROUTES

check_eq "GET staff login is denied" "404" "$(curl_code GET /api/staff-app/v1/auth/login)"
check_eq "unlisted API path is denied" "404" "$(curl_code GET /api/worker/v1/admin)"
check_eq "unlisted method is denied" "404" "$(curl_code DELETE /api/staff-mobile/v1/queue)"

dd if=/dev/zero of="$tmp/too-large.bin" bs=1m count=10 status=none
large_status=$(curl --silent --output /dev/null --write-out '%{http_code}' --max-time 15 \
  -H 'X-Forwarded-For: 198.51.100.30' -X POST --data-binary "@$tmp/too-large.bin" "$base/api/worker/v1/applications/41/photos")
check_eq "POST body larger than 9 MB is rejected" "413" "$large_status"

rate_code=0
for _ in $(seq 1 121); do
  rate_code=$(curl --silent --output /dev/null --write-out '%{http_code}' --max-time 5 \
    -H 'X-Forwarded-For: 198.51.100.250' "$base/")
done
check_eq "121st request from one client in a minute is rate limited" "429" "$rate_code"

echo "checks=$checks failures=$failures"
[[ "$failures" == 0 ]]
