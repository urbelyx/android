#!/usr/bin/env bash
set -Eeuo pipefail

repo_root=$(cd -- "$(dirname -- "$0")/.." && pwd)
[[ "$(docker context show)" == desktop-linux ]] || { echo "FAIL: Docker context must be desktop-linux" >&2; exit 2; }

echo "== updater policy and transaction tests =="
(cd "$repo_root/ops/staff-site" && python3 -m unittest -v test_update)

echo "== Installer creates every path the updater unit needs =="
python3 - "$repo_root" <<'PY'
import re, sys
from pathlib import Path
site = Path(sys.argv[1]) / "ops/staff-site"
unit = (site / "urbelyx-staff-update.service").read_text()
installer = (site / "install-vps.sh").read_text()
variables = dict(re.findall(r'^(\w+)=(/\S+)$', installer, re.M))
created = set()
for line in installer.splitlines():
    if line.startswith("install -d"):
        for token in line.split():
            token = token.strip('"')
            for name, value in variables.items():
                token = token.replace("$" + name, value).replace("${" + name + "}", value)
            if token.startswith("/"):
                created.add(token)
match = re.search(r"^ReadWritePaths=(.*)$", unit, re.M)
paths = match.group(1).split() if match else ["/opt/urbelyx-staff", "/var/lib/urbelyx-staff"]
missing = [p for p in paths if p not in created]
if missing:
    raise SystemExit("FAIL installer does not create ReadWritePaths: " + " ".join(missing))
print("PASS installer creates", " ".join(paths))
if re.search(r"^User=", unit, re.M):
    raise SystemExit("FAIL updater unit sets User=; with ProtectKernel* it breaks runuser (cannot set user id)")
print("PASS updater unit runs as root without User=")
for option in ("ProtectSystem", "ProtectHome", "ProtectKernel", "ProtectControlGroups"):
    if re.search(rf"^{option}", unit, re.M):
        raise SystemExit(f"FAIL updater unit sets {option}; it broke runuser/docker build on Bayram")
for option in ("NoNewPrivileges=true", "PrivateTmp=true", "UMask=0077"):
    if option not in unit:
        raise SystemExit(f"FAIL updater unit lost {option}")
print("PASS updater unit keeps only Docker-compatible hardening")
dockerfile = (site / "Dockerfile").read_text()
if "ENV XCADDY_SETCAP=0" not in dockerfile:
    raise SystemExit("FAIL Dockerfile must set XCADDY_SETCAP=0: a caddy binary with file capabilities cannot exec under cap_drop ALL")
print("PASS caddy binary is built without file capabilities")
PY

echo "== Docker Compose resolved configuration =="
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
export STAFF_SITE_PORT=18444
export STAFF_CORE_EDGE_UPSTREAM=http://staff-core-relay:18080
export STAFF_SITE_TRUSTED_PROXY=172.19.0.1/32
export STAFF_SITE_REVISION=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
export STAFF_SITE_IMAGE=urbelyx-staff-site:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
docker compose --project-name urbelyx-staff-config-test --env-file /dev/null \
  --file "$repo_root/ops/staff-site/compose.yaml" config --format json > "$tmp/compose.json"
python3 - "$repo_root" "$tmp/compose.json" <<'PY'
import json
import sys
from pathlib import Path

repo = Path(sys.argv[1])
sys.path.insert(0, str(repo / "ops/staff-site"))
from update import validate_compose

config = json.loads(Path(sys.argv[2]).read_text())
validate_compose(config, repo, {
    "STAFF_SITE_REVISION": "a" * 40,
    "STAFF_SITE_PORT": "18444",
    "STAFF_CORE_EDGE_UPSTREAM": "http://staff-core-relay:18080",
    "STAFF_SITE_TRUSTED_PROXY": "172.19.0.1/32",
})
print("PASS resolved Docker Compose policy")
PY

echo "== Docker Compose with the Bayram bridge-gateway bind =="
STAFF_SITE_BIND_ADDRESS=172.17.0.1 docker compose --project-name urbelyx-staff-config-test --env-file /dev/null \
  --file "$repo_root/ops/staff-site/compose.yaml" config --format json > "$tmp/compose-gw.json"
python3 - "$repo_root" "$tmp/compose-gw.json" <<'PY'
import json
import sys
from pathlib import Path

repo = Path(sys.argv[1])
sys.path.insert(0, str(repo / "ops/staff-site"))
from update import UpdateError, validate_compose

config = json.loads(Path(sys.argv[2]).read_text())
env = {
    "STAFF_SITE_REVISION": "a" * 40,
    "STAFF_SITE_PORT": "18444",
    "STAFF_SITE_BIND_ADDRESS": "172.17.0.1",
    "STAFF_CORE_EDGE_UPSTREAM": "http://staff-core-relay:18080",
    "STAFF_SITE_TRUSTED_PROXY": "172.19.0.1/32",
}
assert config["services"]["staff-site"]["ports"][0]["host_ip"] == "172.17.0.1"
validate_compose(config, repo, env)
env["STAFF_SITE_BIND_ADDRESS"] = "0.0.0.0"
try:
    validate_compose(config, repo, env)
except UpdateError:
    pass
else:
    raise SystemExit("FAIL 0.0.0.0 bind accepted")
print("PASS gateway bind resolved and accepted; 0.0.0.0 rejected")
PY

echo "== Caddy proxy integration and isolation =="
"$repo_root/scripts/test-staff-site-proxy.sh"
