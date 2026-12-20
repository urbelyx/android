import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import hashlib
import json
import re

from update import Updater, UpdateError, is_fast_forward, validate_apk_manifest, validate_compose


def compose_config(context: Path, sha: str = "a" * 40) -> dict:
    return {
        "services": {
            "staff-site": {
                "image": f"urbelyx-staff-site:{sha}",
                "build": {"context": str(context), "dockerfile": "Dockerfile"},
                "user": "10001:10001",
                "read_only": True,
                "cap_drop": ["ALL"],
                "security_opt": ["no-new-privileges:true"],
                "ports": [{"host_ip": "127.0.0.1", "published": "18444", "target": 8080, "protocol": "tcp"}],
                "environment": {
                    "STAFF_CORE_EDGE_UPSTREAM": "http://staff-core-relay:18080",
                    "STAFF_SITE_TRUSTED_PROXY": "172.19.0.1/32",
                },
                "networks": {"staff-tunnel": {"ipv4_address": "172.31.77.2"}},
                "volumes": [{"type": "volume", "source": "releases", "target": "/srv/releases", "read_only": True, "volume": {}}],
                "labels": {"com.urbelyx.project": "urbelyx-staff"},
                "restart": "unless-stopped",
            }
        },
        "volumes": {"releases": {"name": "urbelyx-staff-releases", "labels": {"com.urbelyx.project": "urbelyx-staff"}}},
        "networks": {"staff-tunnel": {"name": "urbelyx-staff-tunnel", "ipam": {}, "external": True}},
    }


class ComposePolicyTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.context = Path(self.tmp.name) / "ops/staff-site"
        self.context.mkdir(parents=True)
        self.env = {
            "STAFF_SITE_REVISION": "a" * 40,
            "STAFF_SITE_PORT": "18444",
            "STAFF_CORE_EDGE_UPSTREAM": "http://staff-core-relay:18080",
            "STAFF_SITE_TRUSTED_PROXY": "172.19.0.1/32",
        }

    def tearDown(self):
        self.tmp.cleanup()

    def test_accepts_pinned_unprivileged_loopback_compose(self):
        validate_compose(compose_config(self.context), self.context.parent.parent, self.env)

    def test_rejects_public_bind(self):
        config = compose_config(self.context)
        config["services"]["staff-site"]["ports"][0]["host_ip"] = "0.0.0.0"
        with self.assertRaisesRegex(UpdateError, "loopback"):
            validate_compose(config, self.context.parent.parent, self.env)

    def test_rejects_host_network_and_privileged_mounts(self):
        for key, value in (("network_mode", "host"), ("privileged", True), ("volumes", ["/opt:/host:ro"])):
            with self.subTest(key=key):
                config = compose_config(self.context)
                config["services"]["staff-site"][key] = value
                with self.assertRaises(UpdateError):
                    validate_compose(config, self.context.parent.parent, self.env)

    def test_rejects_extra_service_wrong_image_and_public_upstream(self):
        config = compose_config(self.context)
        config["services"]["other"] = {}
        with self.assertRaisesRegex(UpdateError, "services"):
            validate_compose(config, self.context.parent.parent, self.env)
        config = compose_config(self.context)
        config["services"]["staff-site"]["image"] = "urbelyx-staff-site:latest"
        with self.assertRaisesRegex(UpdateError, "pinned"):
            validate_compose(config, self.context.parent.parent, self.env)
        # Use a public address (not a documentation-only reserved range, which
        # Python may classify as private depending on its version).
        self.env["STAFF_CORE_EDGE_UPSTREAM"] = "http://1.1.1.1:18080"
        with self.assertRaisesRegex(UpdateError, "approved tunnel relay"):
            validate_compose(compose_config(self.context), self.context.parent.parent, self.env)

    def test_only_the_named_external_tunnel_network_is_allowed(self):
        mutations = (
            lambda c: c["networks"].update(other={"name": "other", "external": True}),
            lambda c: c["networks"]["staff-tunnel"].update(name="wrong-network"),
            lambda c: c["networks"]["staff-tunnel"].update(external=False),
            lambda c: c["services"]["staff-site"]["networks"].update(other=None),
            lambda c: c["services"]["staff-site"]["networks"]["staff-tunnel"].update(ipv4_address="172.20.0.9"),
        )
        for mutate in mutations:
            with self.subTest(mutate=mutate):
                config = compose_config(self.context)
                mutate(config)
                with self.assertRaises(UpdateError):
                    validate_compose(config, self.context.parent.parent, self.env)

    def test_site_may_bind_to_docker_bridge_gateway_for_containerised_caddy(self):
        config = compose_config(self.context)
        config["services"]["staff-site"]["ports"][0]["host_ip"] = "172.17.0.1"
        self.env["STAFF_SITE_BIND_ADDRESS"] = "172.17.0.1"
        validate_compose(config, self.context.parent.parent, self.env)

    def test_bind_address_must_match_and_stay_local(self):
        cases = {
            "0.0.0.0": "0.0.0.0",          # all interfaces
            "168.222.142.194": "168.222.142.194",  # routable
            "192.168.0.180": "192.168.0.180",      # host LAN/NAT address
            "10.1.2.3": "10.1.2.3",
            "172.16.0.0": "172.16.0.0",    # network address
            "not-an-ip": "not-an-ip",
        }
        for env_value, host_ip in cases.items():
            with self.subTest(bind=env_value):
                config = compose_config(self.context)
                config["services"]["staff-site"]["ports"][0]["host_ip"] = host_ip
                self.env["STAFF_SITE_BIND_ADDRESS"] = env_value
                with self.assertRaises(UpdateError):
                    validate_compose(config, self.context.parent.parent, self.env)
        # A gateway in the env file must match the published binding (no silent fallback to another address).
        config = compose_config(self.context)
        config["services"]["staff-site"]["ports"][0]["host_ip"] = "172.18.0.1"
        self.env["STAFF_SITE_BIND_ADDRESS"] = "172.17.0.1"
        with self.assertRaisesRegex(UpdateError, "loopback or the approved Docker bridge gateway"):
            validate_compose(config, self.context.parent.parent, self.env)
        # Without the variable only loopback is accepted.
        self.env.pop("STAFF_SITE_BIND_ADDRESS")
        config = compose_config(self.context)
        config["services"]["staff-site"]["ports"][0]["host_ip"] = "172.17.0.1"
        with self.assertRaises(UpdateError):
            validate_compose(config, self.context.parent.parent, self.env)

    def test_smoke_check_uses_the_bound_address(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            updater = Updater(root, root / "state", root / "config.env", {
                "STAFF_SITE_PORT": "18444", "STAFF_SITE_BIND_ADDRESS": "172.17.0.1",
            })
            ready = subprocess.CompletedProcess(["curl"], 0, "", "")
            with patch("update.subprocess.run", return_value=ready), patch("update.run", return_value="{}") as fake_run:
                updater.smoke()
            urls = [call.args[0][-1] for call in fake_run.call_args_list]
            self.assertEqual(urls, ["http://172.17.0.1:18444/", "http://172.17.0.1:18444/latest.json"])

    def test_core_upstream_is_the_named_tunnel_relay_only(self):
        for value in (
            "http://staff-core-relay:18081",
            "https://staff-core-relay:18080",
            "http://other-relay:18080",
            "http://staff-core-relay:18080/api",
            "http://user@staff-core-relay:18080",
        ):
            with self.subTest(value=value):
                self.env["STAFF_CORE_EDGE_UPSTREAM"] = value
                with self.assertRaisesRegex(UpdateError, "approved tunnel relay"):
                    validate_compose(compose_config(self.context), self.context.parent.parent, self.env)

    def test_releases_volume_is_the_only_storage_and_is_read_only(self):
        base = compose_config(self.context)["services"]["staff-site"]["volumes"][0]
        cases = {
            "writable": dict(base, read_only=False),
            "host bind": {"type": "bind", "source": "/var/lib/bayram", "target": "/srv/releases", "read_only": True},
            "other volume": dict(base, source="other"),
            "other target": dict(base, target="/srv"),
            "extra option": dict(base, consistency="cached"),
        }
        for label, mount in cases.items():
            with self.subTest(label):
                config = compose_config(self.context)
                config["services"]["staff-site"]["volumes"] = [mount]
                with self.assertRaises(UpdateError):
                    validate_compose(config, self.context.parent.parent, self.env)
        for volumes in ([], [base, dict(base, target="/srv/other")]):
            with self.subTest(count=len(volumes)):
                config = compose_config(self.context)
                config["services"]["staff-site"]["volumes"] = volumes
                with self.assertRaises(UpdateError):
                    validate_compose(config, self.context.parent.parent, self.env)

    def test_releases_volume_cannot_disguise_a_host_path(self):
        definitions = {
            "external volume": {"name": "urbelyx-staff-releases", "external": True},
            "bind via driver options": {"name": "urbelyx-staff-releases", "driver": "local",
                                        "driver_opts": {"type": "none", "o": "bind", "device": "/var/lib/bayram"}},
            "foreign driver": {"name": "urbelyx-staff-releases", "driver": "nfs"},
            "other name": {"name": "bayram-data"},
        }
        for label, definition in definitions.items():
            with self.subTest(label):
                config = compose_config(self.context)
                config["volumes"] = {"releases": definition}
                with self.assertRaises(UpdateError):
                    validate_compose(config, self.context.parent.parent, self.env)
        config = compose_config(self.context)
        config["volumes"]["second"] = {"name": "urbelyx-staff-second"}
        with self.assertRaises(UpdateError):
            validate_compose(config, self.context.parent.parent, self.env)

    def test_rejects_broad_trusted_proxy(self):
        self.env["STAFF_SITE_TRUSTED_PROXY"] = "172.16.0.0/12"
        with self.assertRaisesRegex(UpdateError, "single exact address"):
            validate_compose(compose_config(self.context), self.context.parent.parent, self.env)


class FastForwardTests(unittest.TestCase):
    def test_accepts_only_descendants(self):
        with tempfile.TemporaryDirectory() as temp:
            repo = Path(temp) / "repo"
            repo.mkdir()
            subprocess.run(["git", "init", "-q", str(repo)], check=True)
            subprocess.run(["git", "-C", str(repo), "config", "user.email", "test@example.invalid"], check=True)
            subprocess.run(["git", "-C", str(repo), "config", "user.name", "Staff test"], check=True)
            (repo / "state.txt").write_text("one\n")
            subprocess.run(["git", "-C", str(repo), "add", "state.txt"], check=True)
            subprocess.run(["git", "-C", str(repo), "commit", "-qm", "first"], check=True)
            old = subprocess.check_output(["git", "-C", str(repo), "rev-parse", "HEAD"], text=True).strip()
            (repo / "state.txt").write_text("two\n")
            subprocess.run(["git", "-C", str(repo), "commit", "-qam", "forward"], check=True)
            forward = subprocess.check_output(["git", "-C", str(repo), "rev-parse", "HEAD"], text=True).strip()
            self.assertTrue(is_fast_forward(repo, old, forward, {}))
            subprocess.run(["git", "-C", str(repo), "checkout", "-qb", "diverged", old], check=True)
            (repo / "other.txt").write_text("different\n")
            subprocess.run(["git", "-C", str(repo), "add", "other.txt"], check=True)
            subprocess.run(["git", "-C", str(repo), "commit", "-qm", "diverged"], check=True)
            diverged = subprocess.check_output(["git", "-C", str(repo), "rev-parse", "HEAD"], text=True).strip()
            self.assertFalse(is_fast_forward(repo, forward, diverged, {}))


class RollbackTests(unittest.TestCase):
    def test_smoke_failure_restores_previous_revision_and_waits_for_new_commit(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp) / "project"
            state = Path(temp) / "state"
            old = "1" * 40
            new = "2" * 40
            (root / "source").mkdir(parents=True)
            (root / "releases" / old / "ops/staff-site").mkdir(parents=True)
            (root / "releases" / new / "ops/staff-site").mkdir(parents=True)
            state.mkdir()
            (state / ".deployed-revision").write_text(old + "\n")
            updater = Updater(root, state, Path(temp) / "config.env", {
                "STAFF_SITE_GIT_USER": "",
                "STAFF_SITE_PORT": "18444",
                "STAFF_CORE_EDGE_UPSTREAM": "http://staff-core-relay:18080",
                "STAFF_SITE_TRUSTED_PROXY": "172.19.0.1/32",
            })
            calls = []
            updater.git = lambda args, label: new if args[:1] == ["rev-parse"] else ""
            updater.verify_signature = lambda sha: None
            updater.validate = lambda *_: None
            updater.caddy_validate = lambda sha: calls.append((sha, "caddy-validate"))
            updater.compose = lambda revision, sha, args, label: calls.append((sha, args[0])) or ""
            updater.smoke = unittest.mock.Mock(side_effect=[UpdateError("manifest smoke check failed (exit=22)"), None])
            with patch("update.os.geteuid", return_value=501), patch("update.is_fast_forward", return_value=True):
                with self.assertRaisesRegex(UpdateError, "manifest smoke check"):
                    updater.update()
                self.assertEqual((state / ".deployed-revision").read_text().strip(), old)
                self.assertEqual((state / ".failed-revision").read_text().strip(), new)
                self.assertIn((old, "up"), calls)
                calls.clear()
                self.assertFalse(updater.update())
                self.assertEqual(calls, [])


    def test_untrusted_signature_stops_before_any_checkout_or_build(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp) / "project"
            state = Path(temp) / "state"
            new = "3" * 40
            (root / "source").mkdir(parents=True)
            updater = Updater(root, state, Path(temp) / "config.env", {"STAFF_SITE_GIT_USER": "", "STAFF_SITE_PORT": "18444"})
            seen = []
            updater.git = lambda args, label: seen.append(args[0]) or (new if args[:1] == ["rev-parse"] else "")
            updater.verify_signature = unittest.mock.Mock(side_effect=UpdateError("commit signature check failed (exit=1)"))
            updater.compose = lambda *a, **k: seen.append("compose") or ""
            with patch("update.os.geteuid", return_value=501):
                with self.assertRaisesRegex(UpdateError, "signature"):
                    updater.update()
                self.assertEqual((state / ".failed-revision").read_text().strip(), new)
                self.assertNotIn("compose", seen)
                self.assertNotIn("worktree", seen)
                self.assertFalse((state / ".deployed-revision").exists())
                self.assertFalse(updater.update())


class CaddyValidateAndSelfUpdateTests(unittest.TestCase):
    def test_caddy_validation_runs_without_network(self):
        updater = Updater(Path("/nonexistent"), Path("/nonexistent-state"), Path("/nonexistent.env"),
                          {"STAFF_CORE_EDGE_UPSTREAM": "http://staff-core-relay:18080", "STAFF_SITE_TRUSTED_PROXY": "172.31.77.1"})
        with patch("update.run") as run:
            updater.caddy_validate("a" * 40)
        args = run.call_args.args[0]
        self.assertEqual(args[:2], ["docker", "run"])
        self.assertEqual(args[args.index("--network") + 1], "none", "проверка не занимает адрес сайта в сети туннеля")
        self.assertIn("urbelyx-staff-site:" + "a" * 40, args)
        self.assertNotIn("compose", args)

    def test_self_update_replaces_only_the_installed_copy(self):
        with tempfile.TemporaryDirectory() as temp:
            installed = Path(temp) / "update.py"
            installed.write_text("old = 1\n")
            revision = Path(temp) / "rev"
            (revision / "ops/staff-site").mkdir(parents=True)
            (revision / "ops/staff-site/update.py").write_text("new = 2\n")
            updater = Updater(Path(temp), Path(temp) / "state", Path(temp) / "env", {"STAFF_SITE_UPDATER_PATH": str(installed)})
            updater.self_update(revision)
            self.assertEqual(installed.read_text(), "old = 1\n", "запущенный не из установленного места файл не трогается")
            with patch("update.__file__", str(installed)):
                updater.self_update(revision)
            self.assertEqual(installed.read_text(), "new = 2\n")
            (revision / "ops/staff-site/update.py").write_text("def broken(:\n")
            with patch("update.__file__", str(installed)):
                updater.self_update(revision)
            self.assertEqual(installed.read_text(), "new = 2\n", "файл с ошибкой не ставится")


BASE = "https://edge.sky-guide.ru/releases"


def release_manifest(version="1.0.1", code=2, apk=b"apk-bytes"):
    return {"available": True, "version": version, "versionCode": code, "minimumSupportedVersion": "1.0.0",
            "downloadUrl": f"{BASE}/urbelyx-staff-{version}.apk", "sha256": hashlib.sha256(apk).hexdigest(),
            "sizeBytes": len(apk), "changelog": ["Исправления"]}


class ApkManifestTests(unittest.TestCase):
    def test_accepts_valid_manifest(self):
        self.assertEqual(validate_apk_manifest(release_manifest(), BASE), "urbelyx-staff-1.0.1.apk")

    def test_rejects_wrong_url_extra_fields_and_bad_values(self):
        bad = [
            dict(release_manifest(), downloadUrl="https://evil.example/urbelyx-staff-1.0.1.apk"),
            dict(release_manifest(), extra=1),
            dict(release_manifest(), version="1.0"),
            dict(release_manifest(), versionCode=0),
            dict(release_manifest(), versionCode=True),
            dict(release_manifest(), sha256="ABC"),
            dict(release_manifest(), sizeBytes=0),
            dict(release_manifest(), minimumSupportedVersion="2.0.0"),
            dict(release_manifest(), available=False),
            dict(release_manifest(), changelog=["x" * 301]),
        ]
        for manifest in bad:
            with self.assertRaises(UpdateError):
                validate_apk_manifest(manifest, BASE)


class FakeVolume:
    """Том выпусков в памяти: понимает ровно те команды, которые шлёт обновлятель."""

    def __init__(self, files=None):
        self.files = dict(files or {})

    def __call__(self, script, *, data=None, label):
        if script.startswith("if test -f /r/latest.json; then cat"):
            return self.files.get("latest.json", b"{}")
        if m := re.fullmatch(r"cat > /r/(\S+)\.uploading; chmod 0644 /r/\S+; mv /r/\S+ /r/\S+", script):
            self.files[m.group(1)] = data
            return b""
        if m := re.fullmatch(r"sha256sum /r/(\S+)", script):
            return f"{hashlib.sha256(self.files[m.group(1)]).hexdigest()}  /r/{m.group(1)}".encode()
        if script.startswith("cat > /r/latest.json.uploading"):
            if "latest.json" in self.files:
                self.files["latest.json.previous"] = self.files["latest.json"]
            self.files["latest.json"] = data
            return b""
        if script.startswith("for f in /r/urbelyx-staff-*.apk"):
            keep = re.findall(r"'([^']+)'", script)
            for name in [n for n in self.files if n.startswith("urbelyx-staff-") and n.endswith(".apk")]:
                if name not in keep:
                    del self.files[name]
            return b""
        raise AssertionError(f"unexpected volume command: {script}")


class ApkChannelTests(unittest.TestCase):
    """Настоящий git и ssh-подписи: публикуется только подписанный выпуск с растущим versionCode."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.base = Path(self.tmp.name)
        self.source = self.base / "root" / "source"
        self.source.mkdir(parents=True)
        self.keys = {}
        for name in ("owner", "stranger"):
            key = self.base / name
            subprocess.run(["ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-C", name, "-f", str(key)], check=True)
            self.keys[name] = key
        self.git("init", "-q")
        self.git("config", "user.email", "t@example.test")
        self.git("config", "user.name", "t")
        self.git("config", "commit.gpgsign", "false")

    def tearDown(self):
        self.tmp.cleanup()

    def git(self, *args):
        return subprocess.run(["git", "-C", str(self.source), *args], check=True, capture_output=True, text=True).stdout.strip()

    def release_commit(self, manifest, apk, signer="owner", extra=None):
        self.git("checkout", "-q", "--orphan", f"rel-{manifest['versionCode']}-{signer}-{bool(extra)}")
        self.git("rm", "-rqf", "--ignore-unmatch", ".")
        for path in list(self.source.iterdir()):
            if path.name != ".git":
                path.unlink()
        (self.source / "latest.json").write_text(json.dumps(manifest, ensure_ascii=False))
        (self.source / f"urbelyx-staff-{manifest['version']}.apk").write_bytes(apk)
        if extra:
            (self.source / extra).write_text("x")
        self.git("add", "-A")
        sign = ["-c", "gpg.format=ssh", "-c", f"user.signingkey={self.keys[signer]}.pub"] if signer else []
        self.git(*sign, "commit", "-q", *(["-S"] if signer else []), "-m", "release")
        return self.git("rev-parse", "HEAD")

    def updater(self, volume):
        signers = self.base / "allowed_signers"
        signers.write_text(f'owner namespaces="git" {self.keys["owner"].with_suffix(".pub").read_text().strip()}\n')
        env = {"STAFF_SITE_ALLOWED_SIGNERS": str(signers), "STAFF_SITE_GIT_USER": "",
               "PATH": "/usr/bin:/bin:/usr/local/bin:/opt/homebrew/bin"}
        updater = Updater(self.base / "root", self.base / "state", self.base / "env", env=env)
        updater.volume = volume
        return updater

    def test_publishes_signed_release_keeps_previous_and_removes_older(self):
        old = {"latest.json": json.dumps(release_manifest("1.0.0", 1, b"v1")).encode(),
               "urbelyx-staff-1.0.0.apk": b"v1", "urbelyx-staff-0.9.0.apk": b"v0"}
        volume = FakeVolume(old)
        apk = b"new-apk"
        sha = self.release_commit(release_manifest("1.0.1", 2, apk), apk)
        self.assertTrue(self.updater(volume)._publish_apk(sha))
        self.assertEqual(volume.files["urbelyx-staff-1.0.1.apk"], apk)
        self.assertEqual(json.loads(volume.files["latest.json"])["version"], "1.0.1")
        self.assertIn("urbelyx-staff-1.0.0.apk", volume.files, "предыдущая версия остаётся для отката")
        self.assertNotIn("urbelyx-staff-0.9.0.apk", volume.files, "более старые удаляются")
        self.assertEqual(json.loads(volume.files["latest.json.previous"])["version"], "1.0.0")

    def test_same_release_again_is_a_no_op(self):
        apk = b"same"
        manifest = release_manifest("1.0.1", 2, apk)
        volume = FakeVolume({"latest.json": json.dumps(manifest).encode(), "urbelyx-staff-1.0.1.apk": apk})
        sha = self.release_commit(manifest, apk)
        self.assertFalse(self.updater(volume)._publish_apk(sha))

    def test_sync_fetches_branch_publishes_once_and_skips_repeat(self):
        remote = self.base / "remote.git"
        subprocess.run(["git", "init", "-q", "--bare", str(remote)], check=True)
        apk = b"fetched-apk"
        sha = self.release_commit(release_manifest("1.0.1", 2, apk), apk)
        self.git("remote", "add", "origin", str(remote))
        self.git("push", "-q", "origin", f"{sha}:refs/heads/staff-apk")
        volume = FakeVolume({})
        updater = self.updater(volume)
        updater.env.pop("GIT_SSH_COMMAND", None)
        self.assertTrue(updater.sync_apk())
        self.assertEqual(volume.files["urbelyx-staff-1.0.1.apk"], apk)
        self.assertEqual((self.base / "state" / ".apk-revision").read_text().strip(), sha)
        self.assertFalse(updater.sync_apk(), "тот же выпуск второй раз не публикуется")

    def test_sync_without_branch_does_nothing(self):
        remote = self.base / "remote.git"
        subprocess.run(["git", "init", "-q", "--bare", str(remote)], check=True)
        self.git("remote", "add", "origin", str(remote))
        updater = self.updater(FakeVolume({}))
        updater.env.pop("GIT_SSH_COMMAND", None)
        self.assertFalse(updater.sync_apk())

    def test_refuses_unsigned_foreign_signer_old_version_bad_checksum_and_extra_files(self):
        current = {"latest.json": json.dumps(release_manifest("1.0.1", 2, b"cur")).encode(), "urbelyx-staff-1.0.1.apk": b"cur"}
        apk = b"next"
        cases = {
            "unsigned": self.release_commit(release_manifest("1.0.2", 3, apk), apk, signer=None),
            "stranger": self.release_commit(release_manifest("1.0.2", 3, apk), apk, signer="stranger"),
            "older": self.release_commit(release_manifest("1.0.0", 1, apk), apk),
            "checksum": self.release_commit(dict(release_manifest("1.0.2", 3, apk), sha256="0" * 64), apk),
            "extra": self.release_commit(release_manifest("1.0.2", 3, apk), apk, extra="run.sh"),
        }
        for name, sha in cases.items():
            volume = FakeVolume(current)
            with self.subTest(name), self.assertRaises(UpdateError):
                self.updater(volume)._publish_apk(sha)
            self.assertEqual(volume.files, current, f"{name}: том не изменился")


if __name__ == "__main__":
    unittest.main()


class SignatureTests(unittest.TestCase):
    """Real git + ssh-keygen: only commits signed by a pinned key may be deployed."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.base = Path(self.tmp.name)
        self.source = self.base / "root" / "source"
        self.source.mkdir(parents=True)
        self.keys = {}
        for name in ("owner", "backup", "stranger"):
            key = self.base / name
            subprocess.run(["ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-C", name, "-f", str(key)], check=True)
            self.keys[name] = key
        git = lambda *a: subprocess.run(["git", "-C", str(self.source), *a], check=True, capture_output=True, text=True)
        git("init", "-q")
        git("config", "user.email", "t@example.test")
        git("config", "user.name", "t")
        git("config", "commit.gpgsign", "false")
        (self.source / "f").write_text("1")
        git("add", "f")
        git("commit", "-q", "-m", "unsigned")
        self.unsigned = git("rev-parse", "HEAD").stdout.strip()
        self.signed = {}
        for name in self.keys:
            (self.source / "f").write_text(name)
            git("add", "f")
            git("-c", "gpg.format=ssh", "-c", f"user.signingkey={self.keys[name]}.pub", "commit", "-q", "-S", "-m", name)
            self.signed[name] = git("rev-parse", "HEAD").stdout.strip()

    def tearDown(self):
        self.tmp.cleanup()

    def updater(self, allowed=("owner", "backup")):
        signers = self.base / "allowed_signers"
        lines = [f'{n} namespaces="git" {(self.keys[n].with_suffix(".pub")).read_text().strip()}' for n in allowed]
        signers.write_text("\n".join(lines) + "\n")
        env = {"STAFF_SITE_ALLOWED_SIGNERS": str(signers), "PATH": "/usr/bin:/bin:/usr/local/bin:/opt/homebrew/bin"}
        return Updater(self.base / "root", self.base / "state", self.base / "env", env=env)

    def test_accepts_either_pinned_key(self):
        updater = self.updater()
        updater.verify_signature(self.signed["owner"])
        updater.verify_signature(self.signed["backup"])

    def test_rejects_unsigned_and_unknown_signer(self):
        updater = self.updater()
        for sha in (self.unsigned, self.signed["stranger"]):
            with self.subTest(sha=sha), self.assertRaisesRegex(UpdateError, "signature"):
                updater.verify_signature(sha)

    def test_removed_key_is_no_longer_trusted(self):
        with self.assertRaisesRegex(UpdateError, "signature"):
            self.updater(allowed=("backup",)).verify_signature(self.signed["owner"])

    def test_missing_or_empty_signers_file_fails_closed(self):
        updater = self.updater()
        for content in (None, ""):
            path = Path(updater.env["STAFF_SITE_ALLOWED_SIGNERS"])
            path.unlink(missing_ok=True)
            if content is not None:
                path.write_text(content)
            with self.subTest(content=content), self.assertRaisesRegex(UpdateError, "allowed signers"):
                updater.verify_signature(self.signed["owner"])


class FailureOutputTests(unittest.TestCase):
    def test_failure_tail_masks_env_values_and_keeps_paths(self):
        from update import failure_tail
        env = {"STAFF_CORE_EDGE_UPSTREAM": "http://staff-core-relay:18080", "SOME_TOKEN": "s3cr3t-value",
               "DOCKER_CONFIG": "/var/lib/urbelyx-staff/docker", "SHORT": "ab"}
        output = "line one\nfailed to reach http://staff-core-relay:18080 with s3cr3t-value\n" \
                 "-----BEGIN OPENSSH PRIVATE KEY-----\nmkdir /var/lib/urbelyx-staff/docker: denied\n"
        tail = failure_tail(output, env)
        self.assertEqual(tail[1], "failed to reach *** with ***")
        self.assertEqual(tail[2], "[private key material hidden]")
        self.assertIn("/var/lib/urbelyx-staff/docker", tail[3])
        self.assertNotIn("s3cr3t-value", " ".join(tail))

    def test_failure_tail_keeps_only_last_lines(self):
        from update import FAILURE_TAIL_LINES, failure_tail
        tail = failure_tail("\n".join(f"l{i}" for i in range(30)), {})
        self.assertEqual(len(tail), FAILURE_TAIL_LINES)
        self.assertEqual(tail[-1], "l29")

    def test_run_logs_masked_tail_on_failure(self):
        from update import run
        with patch("update.log") as log:
            with self.assertRaises(UpdateError):
                run(["sh", "-c", "echo boom-$X >&2; exit 3"], env={"X": "hidden-value", "PATH": "/usr/bin:/bin"}, label="demo")
        self.assertIn("demo: boom-***", " ".join(call.args[0] for call in log.call_args_list))

    def test_docker_config_defaults_to_state_dir(self):
        with tempfile.TemporaryDirectory() as temp:
            updater = Updater(Path(temp) / "root", Path(temp) / "state", Path(temp) / "env", env={})
            self.assertEqual(updater.env["DOCKER_CONFIG"], str(Path(temp) / "state" / "docker"))


class SmokeWaitTests(unittest.TestCase):
    def test_smoke_waits_for_caddy_to_start(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            updater = Updater(root, root / "state", root / "config.env", {"STAFF_SITE_PORT": "18444"})
            refused = subprocess.CalledProcessError(7, ["curl"])
            ok = subprocess.CompletedProcess(["curl"], 0, "", "")
            with patch("update.subprocess.run", side_effect=[refused, refused, ok]) as probe, \
                    patch("update.time.sleep") as sleep, patch("update.run", return_value="{}") as checked:
                updater.smoke()
            self.assertEqual(probe.call_count, 3)
            self.assertEqual(sleep.call_count, 2)
            self.assertEqual(checked.call_count, 2)

    def test_smoke_gives_up_after_the_deadline(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            updater = Updater(root, root / "state", root / "config.env", {"STAFF_SITE_PORT": "18444"})
            refused = subprocess.CalledProcessError(7, ["curl"])
            clock = iter(range(0, 1000, 10))
            with patch("update.subprocess.run", side_effect=refused), patch("update.time.sleep"), \
                    patch("update.time.monotonic", side_effect=lambda: next(clock)), \
                    patch("update.run", side_effect=UpdateError("homepage smoke check failed (exit=7)")):
                with self.assertRaisesRegex(UpdateError, "homepage smoke check"):
                    updater.smoke()

    def test_failed_switch_reports_container_state(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            updater = Updater(root, root / "state", root / "config.env", {"STAFF_SITE_PORT": "18444", "SECRET_X": "hide-me-please"})
            result = subprocess.CompletedProcess(["docker"], 0, "urbelyx-staff-staff-site-1 exited Exited (1)\nerror hide-me-please\n", "")
            with patch("update.subprocess.run", return_value=result), patch("update.log") as log:
                updater.report_container(root, "a" * 40)
            text = " ".join(call.args[0] for call in log.call_args_list)
            self.assertIn("container state: urbelyx-staff-staff-site-1 exited", text)
            self.assertNotIn("hide-me-please", text)
