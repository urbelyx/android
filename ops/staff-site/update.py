#!/usr/bin/env python3
"""Deploy the reviewed `staff-site` branch as one isolated Compose project."""

from __future__ import annotations

import fcntl
import hashlib
import ipaddress
import json
import os
import pwd
import re
import shlex
import subprocess
import sys
import time
from pathlib import Path
from urllib.parse import urlparse


PROJECT = "urbelyx-staff"
INSTALLED_UPDATER = "/usr/local/libexec/urbelyx-staff/update.py"
SERVICE = "staff-site"
BRANCH = "staff-site"
IMAGE_PREFIX = "urbelyx-staff-site"
SHA_RE = re.compile(r"^[0-9a-f]{40}$")


class UpdateError(RuntimeError):
    pass


def log(message: str) -> None:
    print(f"urbelyx-staff-update: {message}", flush=True)


# Environment values that are safe to leave visible in a failure tail (paths and names, no secrets).
VISIBLE_ENV = frozenset({
    "PATH", "HOME", "USER", "LOGNAME", "SHELL", "LANG", "PWD", "DOCKER_CONFIG",
    "STAFF_SITE_ROOT", "STAFF_SITE_STATE_DIR", "STAFF_SITE_ENV_FILE", "STAFF_SITE_GIT_SSH_KEY",
    "STAFF_SITE_GIT_USER", "STAFF_SITE_IMAGE", "STAFF_SITE_REVISION",
})
FAILURE_TAIL_LINES = 8
# Caddy needs a moment after `compose up` before it accepts connections.
SMOKE_WAIT_SECONDS = 30
FAILURE_LINE_CHARS = 300


# ---- Выпуски APK: ветка staff-apk -> том urbelyx-staff-releases -------------------------------------------
# Каждый выпуск — одно подписанное изменение (без родителя) в ветке staff-apk: latest.json и один APK.
# Обновлятель берёт его тем же ключом только для чтения, проверяет подпись теми же ключами, что и сайт,
# сверяет описание, размер и SHA-256 и публикует в том. Номер versionCode обязан расти: старый подписанный
# выпуск подсунуть нельзя. Хранятся текущий и предыдущий APK, остальные удаляются.
APK_BRANCH = "staff-apk"
APK_PUBLIC_BASE_DEFAULT = "https://edge.sky-guide.ru/releases"
APK_HELPER_IMAGE = "caddy:2.11.9-alpine@sha256:0bbb055bda6793c999bde78b1b5ce3e89f829fb031af2cf50056ea1246559fee"
APK_MAX_BYTES = 200 * 1024 * 1024
SEMVER_RE = re.compile(r"^(0|[1-9][0-9]{0,4})\.(0|[1-9][0-9]{0,4})\.(0|[1-9][0-9]{0,4})$")
SHA256_RE = re.compile(r"^[0-9a-f]{64}$")
APK_MANIFEST_KEYS = frozenset({"available", "version", "versionCode", "minimumSupportedVersion", "downloadUrl",
                               "sha256", "sizeBytes", "changelog"})


def parse_semver(value: object) -> tuple[int, int, int]:
    if not isinstance(value, str) or not SEMVER_RE.fullmatch(value):
        raise UpdateError("release version is not X.Y.Z")
    return tuple(int(part) for part in value.split("."))  # type: ignore[return-value]


def apk_filename(version: str) -> str:
    return f"urbelyx-staff-{version}.apk"


def validate_apk_manifest(manifest: object, public_base: str) -> str:
    """Проверить описание выпуска из ветки staff-apk; вернуть имя APK-файла."""
    if not isinstance(manifest, dict) or set(manifest) != APK_MANIFEST_KEYS:
        raise UpdateError("release manifest has unexpected fields")
    if manifest["available"] is not True:
        raise UpdateError("release manifest is not marked available")
    version = manifest["version"]
    if parse_semver(manifest["minimumSupportedVersion"]) > parse_semver(version):
        raise UpdateError("minimum supported version exceeds the release version")
    code = manifest["versionCode"]
    if not isinstance(code, int) or isinstance(code, bool) or not 0 < code < 2_100_000_000:
        raise UpdateError("release versionCode is invalid")
    if not isinstance(manifest["sha256"], str) or not SHA256_RE.fullmatch(manifest["sha256"]):
        raise UpdateError("release SHA-256 is invalid")
    size = manifest["sizeBytes"]
    if not isinstance(size, int) or isinstance(size, bool) or not 0 < size <= APK_MAX_BYTES:
        raise UpdateError("release size is invalid")
    filename = apk_filename(version)
    if manifest["downloadUrl"] != f"{public_base.rstrip('/')}/{filename}":
        raise UpdateError("release download URL does not match the published location")
    changes = manifest["changelog"]
    if not isinstance(changes, list) or len(changes) > 30 or any(
            not isinstance(line, str) or not line.strip() or len(line) > 300 for line in changes):
        raise UpdateError("release changelog must be up to 30 short lines")
    return filename


def failure_tail(output: str, env: dict[str, str] | None) -> list[str]:
    """Last lines of a failed command, with every other environment value masked.

    Without this the journal only said "Git fetch failed (exit=1)" and each cause took a manual
    reproduction on the server. Values from the env file (ports, upstreams, anything secret) are
    replaced by *** so the tail never forwards them.
    """
    secrets = sorted(
        (value for key, value in (env or {}).items() if key not in VISIBLE_ENV and len(value) >= 4),
        key=len, reverse=True,
    )
    lines = [line.strip() for line in output.splitlines() if line.strip()][-FAILURE_TAIL_LINES:]
    masked = []
    for line in lines:
        if "PRIVATE KEY" in line:
            line = "[private key material hidden]"
        for value in secrets:
            line = line.replace(value, "***")
        masked.append(line[:FAILURE_LINE_CHARS])
    return masked


def run(args: list[str], *, env: dict[str, str] | None = None, label: str) -> str:
    result = subprocess.run(args, text=True, capture_output=True, env=env)
    if result.returncode:
        for line in failure_tail(result.stderr or result.stdout or "", env):
            log(f"  {label}: {line}")
        raise UpdateError(f"{label} failed (exit={result.returncode})")
    return result.stdout.strip()


def _approved_tunnel_relay(value: str) -> bool:
    parsed = urlparse(value)
    return (
        parsed.scheme == "http"
        and parsed.hostname == TUNNEL_RELAY_HOST
        and parsed.port == TUNNEL_RELAY_PORT
        and parsed.username is None
        and parsed.password is None
        and parsed.path in ("", "/")
        and not parsed.query
        and not parsed.fragment
    )


def is_fast_forward(repo: Path, old: str, new: str, env: dict[str, str]) -> bool:
    result = subprocess.run(
        ["git", "-C", str(repo), "merge-base", "--is-ancestor", old, new],
        text=True, capture_output=True, env=env,
    )
    if result.returncode == 0:
        return True
    if result.returncode == 1:
        return False
    raise UpdateError(f"Git ancestry check failed (exit={result.returncode})")


APK_MOUNT_TARGET = "/srv/releases"


RELEASES_VOLUME = "urbelyx-staff-releases"
TUNNEL_NETWORK = "staff-tunnel"
TUNNEL_NETWORK_NAME = "urbelyx-staff-tunnel"
TUNNEL_SITE_ADDRESS = "172.31.77.2"
TUNNEL_RELAY_HOST = "staff-core-relay"
TUNNEL_RELAY_PORT = 18080
# Bayram's Caddy runs in a container and cannot reach the host loopback. The site may therefore bind to the
# Docker bridge gateway address (reached from Caddy as host.docker.internal → host-gateway) instead of
# 127.0.0.1. Only loopback or an address inside Docker's private bridge range is accepted — never 0.0.0.0
# or a routable address, so the port is not published to the Internet.
SITE_LOOPBACK = "127.0.0.1"
DOCKER_BRIDGE_RANGE = ipaddress.ip_network("172.16.0.0/12")


def site_bind_address(env: dict[str, str]) -> str:
    value = env.get("STAFF_SITE_BIND_ADDRESS", "") or SITE_LOOPBACK
    try:
        address = ipaddress.ip_address(value)
    except ValueError as exc:
        raise UpdateError("STAFF_SITE_BIND_ADDRESS must be an IPv4 address") from exc
    if value == SITE_LOOPBACK:
        return value
    if address.version != 4 or address not in DOCKER_BRIDGE_RANGE or address == DOCKER_BRIDGE_RANGE.network_address:
        raise UpdateError("STAFF_SITE_BIND_ADDRESS must be 127.0.0.1 or a Docker bridge gateway in 172.16.0.0/12")
    return value


def validate_releases_volume(volumes: list, top_level: dict | None) -> None:
    """Allow exactly one storage: the project's own named volume with released APKs, read-only at /srv/releases.

    No host paths: a bind mount, an external volume or a local volume with driver options (which can disguise a
    bind of any host directory) is refused.
    """
    if len(volumes) != 1 or not isinstance(volumes[0], dict):
        raise UpdateError("only the releases volume may be mounted")
    mount = volumes[0]
    if set(mount) - {"type", "source", "target", "read_only", "volume"}:
        raise UpdateError("unexpected options on the releases volume mount")
    if (
        mount.get("type") != "volume"
        or mount.get("source") != "releases"
        or mount.get("target") != APK_MOUNT_TARGET
        or mount.get("read_only") is not True
        or (mount.get("volume") or {}) not in ({}, {"nocopy": False})
    ):
        raise UpdateError("the releases volume must be mounted read-only at /srv/releases")
    if not isinstance(top_level, dict) or set(top_level) != {"releases"}:
        raise UpdateError("exactly one named volume, releases, is allowed")
    definition = top_level["releases"] or {}
    if definition.get("name") != RELEASES_VOLUME:
        raise UpdateError("the releases volume must be named urbelyx-staff-releases")
    if definition.get("external") or definition.get("driver_opts") or definition.get("driver") not in (None, "local"):
        raise UpdateError("the releases volume must be a plain local volume (no external volume, no driver options)")
    if set(definition) - {"name", "labels", "driver"}:
        raise UpdateError("unexpected options on the releases volume")


def validate_compose(config: dict, revision_dir: Path, env: dict[str, str]) -> None:
    services = config.get("services")
    if not isinstance(services, dict) or set(services) != {SERVICE}:
        raise UpdateError("unsafe Compose services")
    service = services[SERVICE]
    sha = env.get("STAFF_SITE_REVISION", "")
    image = f"{IMAGE_PREFIX}:{sha}"
    if not SHA_RE.fullmatch(sha) or service.get("image") != image:
        raise UpdateError("image is not pinned to the fetched commit")
    build = service.get("build")
    if not isinstance(build, dict) or Path(build.get("context", "")).resolve() != (revision_dir / "ops/staff-site").resolve():
        raise UpdateError("build context escapes the Staff site directory")
    if build.get("dockerfile") != "Dockerfile":
        raise UpdateError("unexpected Dockerfile")
    if service.get("user") != "10001:10001" or service.get("read_only") is not True:
        raise UpdateError("container must run unprivileged with a read-only filesystem")
    if service.get("privileged") or service.get("network_mode") == "host":
        raise UpdateError("unsafe container privilege or host networking")
    service_networks = service.get("networks")
    if not isinstance(service_networks, dict) or set(service_networks) != {TUNNEL_NETWORK}:
        raise UpdateError("staff-site must use exactly the approved tunnel network")
    network_options = service_networks[TUNNEL_NETWORK]
    if network_options != {"ipv4_address": TUNNEL_SITE_ADDRESS}:
        raise UpdateError("staff-site must use only its reserved tunnel address")
    networks = config.get("networks")
    if not isinstance(networks, dict) or set(networks) != {TUNNEL_NETWORK}:
        raise UpdateError("exactly one external tunnel network is allowed")
    tunnel_network = networks[TUNNEL_NETWORK]
    if (
        not isinstance(tunnel_network, dict)
        or tunnel_network.get("name") != TUNNEL_NETWORK_NAME
        or tunnel_network.get("external") is not True
        or set(tunnel_network) - {"name", "external", "ipam"}
        or tunnel_network.get("ipam", {}) != {}
    ):
        raise UpdateError("the approved external tunnel network definition is required")
    if service.get("cap_drop") != ["ALL"] or "no-new-privileges:true" not in service.get("security_opt", []):
        raise UpdateError("container capability restrictions are missing")
    if service.get("devices") or service.get("volumes_from"):
        raise UpdateError("host mounts/devices are forbidden")
    validate_releases_volume(service.get("volumes") or [], config.get("volumes"))
    if service.get("container_name") or service.get("ports") is None:
        raise UpdateError("Compose must use project-managed naming and a local-only port")
    port = str(env.get("STAFF_SITE_PORT", ""))
    ports = service["ports"]
    if len(ports) != 1:
        raise UpdateError("exactly one published port is required")
    binding = ports[0]
    if (
        binding.get("host_ip") != site_bind_address(env)
        or str(binding.get("published")) != port
        or str(binding.get("target")) != "8080"
        or binding.get("protocol") != "tcp"
    ):
        raise UpdateError("Staff site must publish only its HTTP port on loopback or the approved Docker bridge gateway")
    expected_environment = {"STAFF_CORE_EDGE_UPSTREAM", "STAFF_SITE_TRUSTED_PROXY"}
    service_environment = service.get("environment") or {}
    if set(service_environment) != expected_environment:
        raise UpdateError("unexpected container environment variables")
    if not _approved_tunnel_relay(env.get("STAFF_CORE_EDGE_UPSTREAM", "")):
        raise UpdateError("Core upstream must target the approved tunnel relay")
    try:
        trusted_proxy = ipaddress.ip_network(env.get("STAFF_SITE_TRUSTED_PROXY", ""), strict=False)
    except ValueError as exc:
        raise UpdateError("trusted proxy must be a valid IP/CIDR") from exc
    if trusted_proxy.prefixlen != trusted_proxy.max_prefixlen:
        raise UpdateError("trusted proxy must be a single exact address")


class Updater:
    def __init__(self, root: Path, state: Path, env_file: Path, env: dict[str, str] | None = None):
        self.root = root
        self.source = root / "source"
        self.releases = root / "releases"
        self.state = state
        self.env_file = env_file
        self.marker = state / ".deployed-revision"
        self.previous = state / ".previous-revision"
        self.failed = state / ".failed-revision"
        self.env = dict(os.environ if env is None else env)
        self.env.update(
            STAFF_SITE_ROOT=str(root),
            STAFF_SITE_STATE_DIR=str(state),
        )
        # ProtectHome=true hides /root, so the Docker CLI (buildx state, credentials) needs its own
        # writable config directory inside the state dir that the unit allows.
        self.env.setdefault("DOCKER_CONFIG", str(state / "docker"))
        self.ssh_key = self.env.get("STAFF_SITE_GIT_SSH_KEY", "/etc/urbelyx-staff/github-deploy-key")
        self.env["GIT_SSH_COMMAND"] = shlex.join(
            ["ssh", "-i", self.ssh_key, "-o", "IdentitiesOnly=yes", "-o", "StrictHostKeyChecking=yes",
             # known_hosts is a root-owned pin on a read-only path; do not try to rewrite it.
             "-o", "UpdateHostKeys=no"]
        )

    def compose(self, revision_dir: Path, sha: str, args: list[str], *, label: str) -> str:
        env = dict(self.env, STAFF_SITE_IMAGE=f"{IMAGE_PREFIX}:{sha}", STAFF_SITE_REVISION=sha)
        cmd = [
            "docker", "compose", "--project-name", PROJECT, "--env-file", str(self.env_file),
            "--file", str(revision_dir / "ops/staff-site/compose.yaml"), *args,
        ]
        return run(cmd, env=env, label=label)

    def git(self, args: list[str], *, label: str) -> str:
        command = ["git", "-C", str(self.source), *args]
        git_user = self.env.get("STAFF_SITE_GIT_USER", "urbelyx-staff")
        env = dict(self.env)
        if os.geteuid() == 0 and git_user:
            account = pwd.getpwnam(git_user)
            env.update(HOME=account.pw_dir, USER=git_user, LOGNAME=git_user)
            command = ["runuser", "--user", git_user, "--", "env", f"GIT_SSH_COMMAND={self.env['GIT_SSH_COMMAND']}", *command]
        return run(command, env=env, label=label)

    def validate(self, revision_dir: Path, sha: str) -> None:
        env = dict(self.env, STAFF_SITE_IMAGE=f"{IMAGE_PREFIX}:{sha}", STAFF_SITE_REVISION=sha)
        output = self.compose(revision_dir, sha, ["config", "--format", "json"], label="Compose validation")
        try:
            validate_compose(json.loads(output), revision_dir, env)
        except (ValueError, TypeError, KeyError) as exc:
            raise UpdateError("Compose validation returned an invalid config") from exc

    def verify_signature(self, sha: str) -> None:
        """Fail closed unless the fetched tip is signed by a key pinned in the allowed-signers file.

        GitHub branch protection is unavailable for this private repository, so authenticity
        comes from the commit signature, checked before any checkout, build or Compose run.
        The signed tip vouches for its whole tree; intermediate commits need no signature.
        """
        path = Path(self.env.get("STAFF_SITE_ALLOWED_SIGNERS", "/etc/urbelyx-staff/allowed_signers"))
        try:
            usable = path.is_file() and path.stat().st_size > 0
        except OSError:
            usable = False
        if not usable:
            raise UpdateError("allowed signers file is missing or empty")
        self.git(
            ["-c", "gpg.format=ssh", "-c", f"gpg.ssh.allowedSignersFile={path}", "verify-commit", sha],
            label="commit signature check",
        )

    def report_container(self, revision_dir: Path, sha: str) -> None:
        """Log the candidate container's state and last log lines (masked), so a crash is visible in journalctl."""
        env = dict(self.env, STAFF_SITE_IMAGE=f"{IMAGE_PREFIX}:{sha}", STAFF_SITE_REVISION=sha)
        base = ["docker", "compose", "--project-name", PROJECT, "--env-file", str(self.env_file),
                "--file", str(revision_dir / "ops/staff-site/compose.yaml")]
        for args, label in (
            (["ps", "--all", "--format", "{{.Name}} {{.State}} {{.Status}}", SERVICE], "container state"),
            (["logs", "--no-color", "--tail", "20", SERVICE], "container log"),
        ):
            try:
                result = subprocess.run([*base, *args], text=True, capture_output=True, env=env, timeout=30)
            except (OSError, subprocess.TimeoutExpired):
                continue
            for line in failure_tail((result.stdout or "") + (result.stderr or ""), env):
                log(f"  {label}: {line}")

    def smoke(self) -> None:
        port = self.env["STAFF_SITE_PORT"]
        host = site_bind_address(self.env)
        homepage = ["curl", "--fail", "--silent", "--show-error", "--max-time", "10", f"http://{host}:{port}/"]
        deadline = time.monotonic() + SMOKE_WAIT_SECONDS
        while True:
            try:
                # Quiet probe first: a refused connection while Caddy is still starting is expected.
                subprocess.run(homepage, text=True, capture_output=True, env=self.env, check=True)
                break
            except subprocess.CalledProcessError:
                if time.monotonic() >= deadline:
                    break
                time.sleep(1)
        run(homepage, label="homepage smoke check")
        manifest = run(
            ["curl", "--fail", "--silent", "--show-error", "--max-time", "10", f"http://{host}:{port}/latest.json"],
            label="release manifest smoke check",
        )
        try:
            if not isinstance(json.loads(manifest), dict):
                raise ValueError
        except ValueError as exc:
            raise UpdateError("release manifest smoke check returned invalid JSON") from exc


    # ---- Выпуски APK ------------------------------------------------------------------------------------
    def volume(self, script: str, *, data: bytes | None = None, label: str) -> bytes:
        """Команда в томе выпусков через короткоживущий контейнер без сети (как у скрипта выпуска с Mac)."""
        cmd = ["docker", "run", "--rm", "-i", "--network", "none", "--user", "0:0",
               "-v", f"{RELEASES_VOLUME}:/r", APK_HELPER_IMAGE, "sh", "-ec", script]
        result = subprocess.run(cmd, input=data if data is not None else b"", capture_output=True, env=self.env)
        if result.returncode:
            for line in failure_tail(result.stderr.decode("utf-8", "replace"), self.env):
                log(f"  {label}: {line}")
            raise UpdateError(f"{label} failed (exit={result.returncode})")
        return result.stdout

    def git_blob(self, sha: str, path: str, *, label: str) -> bytes:
        command = ["git", "-C", str(self.source), "cat-file", "blob", f"{sha}:{path}"]
        git_user = self.env.get("STAFF_SITE_GIT_USER", "urbelyx-staff")
        env = dict(self.env)
        if os.geteuid() == 0 and git_user:
            account = pwd.getpwnam(git_user)
            env.update(HOME=account.pw_dir, USER=git_user, LOGNAME=git_user)
            command = ["runuser", "--user", git_user, "--", *command]
        result = subprocess.run(command, capture_output=True, env=env)
        if result.returncode:
            raise UpdateError(f"{label} failed (exit={result.returncode})")
        return result.stdout

    def current_release(self) -> dict:
        raw = self.volume("if test -f /r/latest.json; then cat /r/latest.json; else echo '{}'; fi", label="read published manifest")
        try:
            current = json.loads(raw.decode("utf-8") or "{}")
        except (UnicodeDecodeError, ValueError) as exc:
            raise UpdateError("published manifest is not valid JSON") from exc
        return current if isinstance(current, dict) else {}

    def sync_apk(self) -> bool:
        """Опубликовать новый подписанный выпуск из ветки staff-apk. True — если что-то опубликовано."""
        self.state.mkdir(parents=True, exist_ok=True)
        marker = self.state / ".apk-revision"
        failed = self.state / ".apk-failed-revision"
        with (self.state / "apk.lock").open("w") as lock:
            try:
                fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            except BlockingIOError as exc:
                raise UpdateError("another APK sync is already running") from exc
            branches = self.git(["ls-remote", "--heads", "origin", APK_BRANCH], label="APK branch lookup")
            if not branches.strip():
                return False
            self.git(["fetch", "--quiet", "origin", APK_BRANCH, "--no-tags"], label="APK fetch")
            candidate = self.git(["rev-parse", "FETCH_HEAD"], label="resolve APK commit")
            if not SHA_RE.fullmatch(candidate):
                raise UpdateError("fetched APK revision is not a full Git SHA")
            if marker.exists() and marker.read_text().strip() == candidate:
                return False
            if failed.exists() and failed.read_text().strip() == candidate:
                return False
            try:
                published = self._publish_apk(candidate)
            except UpdateError:
                failed.write_text(candidate + "\n")
                raise
            temp = marker.with_suffix(".tmp")
            temp.write_text(candidate + "\n")
            os.replace(temp, marker)
            failed.unlink(missing_ok=True)
            return published

    def _publish_apk(self, candidate: str) -> bool:
        self.verify_signature(candidate)
        public_base = self.env.get("STAFF_APK_PUBLIC_BASE", APK_PUBLIC_BASE_DEFAULT)
        files = sorted(line for line in self.git(["ls-tree", "--name-only", candidate], label="APK tree").splitlines() if line)
        try:
            manifest = json.loads(self.git_blob(candidate, "latest.json", label="read release manifest").decode("utf-8"))
        except (UnicodeDecodeError, ValueError) as exc:
            raise UpdateError("release manifest is not valid JSON") from exc
        filename = validate_apk_manifest(manifest, public_base)
        if files != sorted(["latest.json", filename]):
            raise UpdateError("APK commit must contain only latest.json and the released APK")
        current = self.current_release()
        current_code = current.get("versionCode") if current.get("available") is True else 0
        current_code = current_code if isinstance(current_code, int) and not isinstance(current_code, bool) else 0
        if current_code == manifest["versionCode"] and current.get("sha256") == manifest["sha256"]:
            log(f"APK {manifest['version']} is already published")
            return False
        if manifest["versionCode"] <= current_code:
            raise UpdateError(f"refusing APK versionCode {manifest['versionCode']}: published is {current_code}")
        apk = self.git_blob(candidate, filename, label="read release APK")
        if len(apk) != manifest["sizeBytes"] or hashlib.sha256(apk).hexdigest() != manifest["sha256"]:
            raise UpdateError("release APK size or SHA-256 does not match its manifest")
        log(f"publishing APK {manifest['version']} (versionCode {manifest['versionCode']})")
        self.volume(f"cat > /r/{filename}.uploading; chmod 0644 /r/{filename}.uploading; mv /r/{filename}.uploading /r/{filename}",
                    data=apk, label="APK upload")
        stored = self.volume(f"sha256sum /r/{filename}", label="APK checksum").decode("utf-8", "replace").split()
        if not stored or stored[0] != manifest["sha256"]:
            raise UpdateError("uploaded APK checksum does not match; manifest unchanged")
        body = (json.dumps(manifest, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf-8")
        self.volume("cat > /r/latest.json.uploading; chmod 0644 /r/latest.json.uploading; "
                    "if test -f /r/latest.json; then cp -p /r/latest.json /r/latest.json.previous; fi; "
                    "mv /r/latest.json.uploading /r/latest.json", data=body, label="manifest publish")
        previous = apk_filename(current["version"]) if current_code and isinstance(current.get("version"), str) \
            and SEMVER_RE.fullmatch(current["version"]) else "none"
        self.volume("for f in /r/urbelyx-staff-*.apk; do test -e \"$f\" || continue; "
                    f"case \"$(basename \"$f\")\" in '{filename}'|'{previous}') ;; *) rm -f \"$f\" ;; esac; done",
                    label="old APK cleanup")
        log(f"PASS published APK {manifest['version']}")
        return True


    def caddy_validate(self, sha: str) -> None:
        """Проверить Caddyfile нового образа в отдельном контейнере без сети.

        Раньше проверка шла через `compose run`: он подключал контейнер к сети туннеля с тем же фиксированным
        адресом 172.31.77.2, который уже занят работающим сайтом, и любое обновление после первого падало с
        «Address already in use». Сеть для проверки не нужна: Caddy только разбирает конфигурацию.
        """
        image = f"{IMAGE_PREFIX}:{sha}"
        run(["docker", "run", "--rm", "--network", "none", "--cap-drop", "ALL", "--security-opt", "no-new-privileges:true",
             "--user", "10001:10001", "--tmpfs", "/tmp:rw,noexec,nosuid,size=8m",
             "-e", f"STAFF_CORE_EDGE_UPSTREAM={self.env.get('STAFF_CORE_EDGE_UPSTREAM', '')}",
             "-e", f"STAFF_SITE_TRUSTED_PROXY={self.env.get('STAFF_SITE_TRUSTED_PROXY', '')}",
             "--entrypoint", "caddy", image, "validate", "--config", "/etc/caddy/Caddyfile", "--adapter", "caddyfile"],
            env=self.env, label="Caddy validation")

    def self_update(self, revision_dir: Path) -> None:
        """После удачного выпуска сайта поставить update.py из этой (подписанной) ревизии на место установленного.

        Так исправления обновлятеля больше не требуют ручной переустановки на сервере. Срабатывает только для
        установленной копии; новый файл сначала компилируется, замена атомарная, действует со следующего запуска.
        """
        installed = Path(self.env.get("STAFF_SITE_UPDATER_PATH", INSTALLED_UPDATER))
        if not installed.exists() or Path(__file__).resolve() != installed.resolve():
            return
        candidate = revision_dir / "ops/staff-site/update.py"
        try:
            new = candidate.read_bytes()
            if new == installed.read_bytes():
                return
            compile(new, str(candidate), "exec")
        except (OSError, SyntaxError, ValueError) as exc:
            log(f"updater self-update skipped ({exc.__class__.__name__})")
            return
        temp = installed.with_name(installed.name + ".new")
        temp.write_bytes(new)
        os.chmod(temp, 0o755)
        os.replace(temp, installed)
        log("updater replaced with the deployed revision; it takes effect on the next run")

    def update(self) -> bool:
        self.state.mkdir(parents=True, exist_ok=True)
        self.releases.mkdir(parents=True, exist_ok=True)
        Path(self.env["DOCKER_CONFIG"]).mkdir(mode=0o700, parents=True, exist_ok=True)
        lock_path = self.state / "update.lock"
        with lock_path.open("w") as lock:
            try:
                fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            except BlockingIOError as exc:
                raise UpdateError("another update is already running") from exc
            self.git(["fetch", "--quiet", "origin", BRANCH, "--no-tags"], label="Git fetch")
            candidate = self.git(["rev-parse", "FETCH_HEAD"], label="resolve fetched commit")
            if not SHA_RE.fullmatch(candidate):
                raise UpdateError("fetched revision is not a full Git SHA")
            if self.failed.exists() and self.failed.read_text().strip() == candidate:
                log(f"candidate {candidate} already failed; waiting for a new fast-forward commit")
                return False
            try:
                self.verify_signature(candidate)
            except UpdateError:
                self.failed.write_text(candidate + "\n")
                raise
            old = self.marker.read_text().strip() if self.marker.exists() else ""
            if old:
                if not SHA_RE.fullmatch(old):
                    raise UpdateError("deployed revision marker is invalid")
                git_env = dict(self.env)
                if os.geteuid() == 0 and self.env.get("STAFF_SITE_GIT_USER", "urbelyx-staff"):
                    git_user = self.env.get("STAFF_SITE_GIT_USER", "urbelyx-staff")
                    account = pwd.getpwnam(git_user)
                    git_env.update(HOME=account.pw_dir, USER=git_user, LOGNAME=git_user)
                    ff_result = subprocess.run(
                        ["runuser", "--user", git_user, "--", "env",
                         f"GIT_SSH_COMMAND={self.env['GIT_SSH_COMMAND']}", "git", "-C", str(self.source),
                         "merge-base", "--is-ancestor", old, candidate],
                        text=True, capture_output=True, env=git_env,
                    )
                    ff = ff_result.returncode == 0
                    if ff_result.returncode not in (0, 1):
                        raise UpdateError(f"Git ancestry check failed (exit={ff_result.returncode})")
                else:
                    ff = is_fast_forward(self.source, old, candidate, git_env)
                if not ff:
                    self.failed.write_text(candidate + "\n")
                    raise UpdateError("refusing non-fast-forward update")
                if old == candidate:
                    log(f"already current at {candidate}")
                    return False
            revision_dir = self.releases / candidate
            if not revision_dir.exists():
                self.git(["worktree", "add", "--detach", str(revision_dir), candidate], label="prepare checkout")
            log(f"deploying {candidate}")
            switched = False
            try:
                self.validate(revision_dir, candidate)
                self.compose(revision_dir, candidate, ["build", "--pull", SERVICE], label="image build")
                self.caddy_validate(candidate)
                switched = True
                self.compose(revision_dir, candidate, ["up", "--detach", "--no-deps", "--force-recreate", SERVICE], label="container switch")
                self.smoke()
            except UpdateError as deploy_error:
                if switched:
                    self.report_container(revision_dir, candidate)
                if old and switched:
                    old_dir = self.releases / old
                    try:
                        if not old_dir.is_dir():
                            raise UpdateError("previous checkout is missing")
                        self.compose(old_dir, old, ["up", "--detach", "--no-deps", "--force-recreate", SERVICE], label="rollback switch")
                        self.smoke()
                        log(f"rollback PASS at {old}; candidate failed: {deploy_error}")
                    except UpdateError as rollback_error:
                        self.failed.write_text(candidate + "\n")
                        raise UpdateError(f"candidate failed: {deploy_error}; rollback failed: {rollback_error}") from rollback_error
                elif not old and switched:
                    self.compose(revision_dir, candidate, ["stop", SERVICE], label="stop initial failed container")
                self.failed.write_text(candidate + "\n")
                raise
            if old:
                self.previous.write_text(old + "\n")
            temp = self.marker.with_suffix(".tmp")
            temp.write_text(candidate + "\n")
            os.replace(temp, self.marker)
            self.failed.unlink(missing_ok=True)
            log(f"PASS deployed {candidate}")
            self.self_update(revision_dir)
            return True


def main() -> int:
    root = Path(os.environ.get("STAFF_SITE_ROOT", "/opt/urbelyx-staff"))
    state = Path(os.environ.get("STAFF_SITE_STATE_DIR", "/var/lib/urbelyx-staff"))
    env_file = Path(os.environ.get("STAFF_SITE_ENV_FILE", "/etc/urbelyx-staff/staff-site.env"))
    updater = Updater(root, state, env_file)
    status = 0
    # Сайт и выпуски APK обновляются независимо: сбой одного не останавливает другое.
    for name, step in (("site", updater.update), ("apk", updater.sync_apk)):
        try:
            step()
        except UpdateError as exc:
            log(f"FAIL {name}: {exc}")
            status = 1
        except OSError as exc:
            log(f"FAIL {name}: operating system error ({exc.__class__.__name__})")
            status = 1
    return status


if __name__ == "__main__":
    sys.exit(main())
