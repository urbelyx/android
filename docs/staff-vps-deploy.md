# Urbelyx Staff site on Bayram VPS

> **Staff is a separate project (17.11.2026).** The app, this install page, the server stack and its updater live in `LoliCatis/urbelyx-staff-android`; the stack follows this repository's `staff-site` branch. It is not connected to the Bayram project or to the Urbelyx Core repository: the only shared things on the VPS are the HTTPS entry (Bayram's Caddy forwards the `staff` subdomain to this stack's loopback port) and the server itself. The released APK is stored inside the stack, in its own Docker volume. The Core side of the tunnel (`Caddyfile.staff-edge`, `ops/staff-edge/`) stays in the Core repository.

## Request flow

```text
Internet client
  -> existing Bayram Caddy (HTTPS for staff.bayram-sibay.ru; runs in a container)
  -> host.docker.internal:<verified port>  (= Docker bridge gateway, e.g. 172.17.0.1; not reachable from the Internet)
  -> isolated Docker Compose project urbelyx-staff
       -> static page in a read-only, unprivileged Caddy container
       -> /latest.json and versioned APKs from the project's own releases volume (read-only)
       -> only approved Staff API paths via staff-core-relay:18080 (frp tunnel to the private Core staff-edge)
  -> Urbelyx Core staff-edge
       -> app API (the update prompt comes from Core's version policy)
```

The separate `urbelyx-staff-tunnel` Docker bridge (`172.31.77.0/29`) belongs to the tunnel project `urbelyx-staff-tunnel` (Core repository, `ops/staff-edge/bayram-compose.yaml`). Its only other member is `staff-frps`, which owns the `staff-core-relay` alias and exposes the single tunnel port 18080 there; Core connects to it outbound with frp (mutual TLS + token). The Staff Compose policy connects `staff-site` to exactly that one external network with its reserved address `172.31.77.2`; no other network, host networking, or extra capability is allowed.

Bayram's Caddy runs in a container, so it cannot reach a port on the host loopback. On Bayram the site therefore binds its single HTTP port to the Docker bridge gateway (`STAFF_SITE_BIND_ADDRESS`, normally `172.17.0.1`), and Bayram's Caddy reaches it as `host.docker.internal` (`extra_hosts: host.docker.internal:host-gateway`). This keeps the two projects independent: no shared Docker network, and if the Staff site is absent Bayram simply returns 502 for the staff host. The updater accepts only `127.0.0.1` or a single address in `172.16.0.0/12` that equals the published binding — never `0.0.0.0` or a routable address.

## APK releases

The released APK is stored **inside this project**, in its own Docker volume `urbelyx-staff-releases` — not in a host directory and not in Bayram's files. Removing the project removes its releases; nothing of Bayram is involved.

The owner builds and signs the release APK on the Mac (`scripts/release-staff-apk.sh` in the `urbelyx-staff-android` repository) and pushes it, together with `latest.json`, as one signed commit without history to the `staff-apk` branch. No login to the VPS is needed. On every timer run the updater fetches that branch with the same read-only deploy key and publishes the release only if: the commit is signed by a key from `/etc/urbelyx-staff/allowed_signers` (the same check as for `staff-site`), the commit holds exactly `latest.json` and the APK it names, the manifest passes the schema (download URL under `STAFF_APK_PUBLIC_BASE`, default `https://staff.bayram-sibay.ru/releases`), the APK size and SHA-256 match the manifest, and `versionCode` is higher than the published one, so an older signed release cannot be replayed. It then writes into the volume through a short-lived helper container (`docker run --rm --network none -v urbelyx-staff-releases:/r ...`): first the APK via `.uploading` and an atomic rename (re-checking the SHA-256), then `latest.json` (keeping `latest.json.previous`), and removes every APK except the current and the previous one. The handled commit is recorded in `.apk-revision`, a refused one in `.apk-failed-revision`. Site updates and APK publishing run independently, so a failure of one does not block the other. The release script waits until the site serves the new manifest and APK, and only then sets Core's version policy.

The site container mounts the volume read-only at `/srv/releases` and serves exactly `/latest.json` and `/releases/urbelyx-staff-X.Y.Z.apk`; `.uploading` files and `latest.json.previous` are not served. Until the first release the volume is empty and the site serves the bundled "nothing released yet" manifest, so the updater's smoke check passes. The Compose policy accepts only this storage: a plain local named volume `urbelyx-staff-releases`, read-only, with no bind mount, no external volume and no driver options (which could disguise a host directory). APKs never enter the image, the source checkout, the host filesystem outside Docker's volume store, or Core.

## Branch and updater

`staff-site` is the deployment branch. The root-owned systemd service fetches only that branch every 45 seconds. It accepts only a fast-forward from the last deployed full SHA, builds an image tagged with that exact SHA, validates Compose and Caddy, recreates only `urbelyx-staff`'s `staff-site` container, then checks the homepage and valid JSON from `/latest.json`. On a failed candidate after the switch, it restores the previous Compose checkout/image and repeats the smoke checks. A failed commit is recorded in `.failed-revision` and is not retried on every timer tick; a new corrective fast-forward commit is attempted. A non-fast-forward update is refused.

The deployment branch must be protected: no force-push/deletion and changes should arrive only through reviewed pull requests. The updater does not build from `main`, other branches, tags, or pull request refs. GitHub Actions are not used. **The urbelyx-staff-android repository is private and GitHub does not offer branch protection for it on the current plan, so trust comes from signed commits instead (see "Signed releases").** Do not make the repository public without explicit approval. The separate `urbelyx-staff` service account owns its checkout and read-only deploy key; it is not added to the Docker group. A root-owned systemd updater is required to call the Docker daemon; the Compose policy validator rejects extra services, host networking, non-loopback ports, host mounts, devices, privilege escalation, and unpinned images before Docker Compose can apply a branch revision. The running container itself uses UID/GID 10001, a read-only filesystem, no Linux capabilities, no-new-privileges, and fixed CPU/memory/PID limits.

State is stored under `/var/lib/urbelyx-staff`: `.deployed-revision`, `.previous-revision`, `.failed-revision`. The source checkout and revision worktrees are under `/opt/urbelyx-staff`; no Bayram path is read by the service account. Logs go to systemd journal:

```sh
systemctl status urbelyx-staff-update.timer
journalctl -u urbelyx-staff-update.service --since today --no-pager
cat /var/lib/urbelyx-staff/.deployed-revision
```

The script never runs `docker compose down`, any Docker prune command, database migration, or service outside its unique Compose project. Old revision checkouts/build cache are not globally pruned automatically; Docker build cache can consume disk and should be monitored separately.

## Initial install (after read-only preflight and owner-provided terminal login)

1. Review the selected `staff-site` commit and ensure the branch protection is in place.
2. Run `ops/staff-site/install-vps.sh` as root. It creates a locked system user and a dedicated Ed25519 read-only deploy key on the VPS, then prints only the public half. Add that public key to the `LoliCatis/urbelyx-staff-android` repository as a read-only deploy key. Do not copy the private half to Mac, Bayram, chat, GitHub, or logs.
3. Pin GitHub's SSH host key for that service account after verifying the fingerprint against GitHub's published fingerprints. Strict host checking is always enabled.
4. Create `/etc/urbelyx-staff/staff-site.env` mode `0640`, root-owned and group-readable by `urbelyx-staff`, with these variable names and values taken from the read-only Bayram preflight (not guessed):

   - `STAFF_SITE_PORT` — unused port verified on Bayram;
   - `STAFF_SITE_BIND_ADDRESS` — the Docker bridge gateway address on Bayram (`docker network inspect bridge` → Gateway, normally `172.17.0.1`); omit it for `127.0.0.1`;
   - `STAFF_CORE_EDGE_UPSTREAM` — exactly `http://staff-core-relay:18080` (the `staff-frps` container of the tunnel project; it forwards only to the Core staff-edge);
   - `STAFF_SITE_TRUSTED_PROXY` — one exact address that this container sees as the source of Bayram Caddy's requests. On Bayram it is **`172.31.77.1`**, the gateway of the `urbelyx-staff-tunnel` network: Bayram Caddy reaches the site through the published port on `172.17.0.1`, and Docker masquerades that traffic to the gateway of the site's network, so Caddy's own container address (e.g. `172.19.0.2`) is never seen. The gateway is fixed by the network's subnet and survives container recreation. The site has no access log; to verify, make a request through the public domain and list the site's open connections (Caddy keeps the upstream connection for a while):
     `nsenter -t "$(docker inspect -f '{{.State.Pid}}' urbelyx-staff-staff-site-1)" -n ss -tn state established '( sport = :8080 )'` — the Peer column shows `[::ffff:172.31.77.1]`, i.e. `172.31.77.1`.
     A wrong value does not break the site, but every client then shares one rate limit (120 requests a minute). A subnet is refused on purpose: it would let any container in it forge the client IP. After changing the value recreate only the site container (`docker compose … up -d --no-deps --force-recreate staff-site` from the deployed release directory);
   - `STAFF_SITE_GIT_SSH_KEY=/var/lib/urbelyx-staff-user/.ssh/github-deploy-key`;
   - `STAFF_SITE_GIT_USER=urbelyx-staff`;
   - `STAFF_SITE_ROOT=/opt/urbelyx-staff`;
   - `STAFF_SITE_STATE_DIR=/var/lib/urbelyx-staff`;
   - `STAFF_SITE_ENV_FILE=/etc/urbelyx-staff/staff-site.env`.

5. Re-run the installer only after the deploy key can clone `staff-site`, the upstream passes a read-only request, and the exact proxy source is known. It installs the root-owned updater and enables its timer. Verify the local page and Core manifest first.
6. Compare Bayram's container inventory before/after. Only the new `urbelyx-staff` project should appear. Do not change the existing Bayram Caddy at this stage.

## Caddy switch and rollback

The existing Bayram Caddy must route only `staff.bayram-sibay.ru` to `http://host.docker.internal:<verified port>`, with `extra_hosts: host.docker.internal:host-gateway` on its service and `X-Forwarded-For` set to the client address. Prepare this as a Web-only change through Bayram's currently installed signed release gate, retaining the prior Caddyfile snapshot and using its explicit Web rollback. Do not edit the Bayram Caddyfile by hand or run the full Bayram release. The exact release SHA and gate compatibility must be shown to the owner before that separate Web-only rollout; this Staff PR does not modify Bayram.

If the public-site change fails, first use the Bayram Web-only rollback to restore its prior staff host block. The old static page remains available until that Caddy change succeeds. To roll back the Urbelyx site container, place a corrective commit on `staff-site` that is a descendant of the current branch head and restores the desired static/Caddy files; the updater fast-forwards to it. A non-fast-forward branch reset is rejected. For a one-time operator recovery, stop the timer and use the saved `.previous-revision` with the matching versioned Compose checkout, then restart the timer after checking the site. No command touches Bayram application containers or Core data.

## Local verification

Run `scripts/test-staff-site.sh` on a Mac with Docker Desktop context `desktop-linux`. It tests Compose's resolved configuration and strict policy validator, real Caddy routing and denial cases, body limit, IP rate limit, updater fast-forward checks, smoke failure/rollback, and duplicate-tick suppression. It uses uniquely named containers/network and deletes only its own container/network and tagged test image. It does not connect to Core, Bayram, WireGuard, GitHub Actions, or production data.

VPS-only checks (not satisfied by local tests): verified free port and actual Caddy source IP; frp tunnel/Core edge reachability (`verify-staff-tunnel.sh bayram-probe` in Core); read-only deploy-key clone; systemd timer operation; live HTTPS and release response; container inventory before/after; branch update and failed-candidate rollback on a VPS test copy. These remain pending until the owner logs in to the VPS terminal and confirms the values and the later Caddy-switch window.


## Updater self-update

After a successful site deployment the updater replaces its installed copy (`/usr/local/libexec/urbelyx-staff/update.py`) with `ops/staff-site/update.py` from the deployed, signed revision. It compiles the file first, swaps it atomically, and the new copy runs from the next timer tick. Updater fixes therefore no longer need a manual `install-vps.sh` run; the unit and timer files still do. The Caddyfile of a candidate image is validated in a throwaway container with `--network none`, so it does not collide with the running site's fixed tunnel address.

## Signed releases

The updater deploys a fetched `staff-site` tip only if `git verify-commit` accepts it against `/etc/urbelyx-staff/allowed_signers` (public keys only, namespace `git`). An unsigned commit, a commit signed by an unlisted key, or a missing/empty signers file is refused before any checkout, image build or Compose run, and the commit is recorded in `.failed-revision` so the timer does not retry it. The signed tip vouches for its whole tree.

Keys: the owner keeps two signing keys, a primary one on the Mac (with a passphrase) and a backup stored offline (encrypted flash drive or password manager). Both public keys are listed on the VPS, so losing the Mac does not stop releases: sign with the backup key.

Create a key (on the Mac, once; choose a passphrase when asked):

```bash
ssh-keygen -t ed25519 -C "urbelyx-staff-release" -f ~/.ssh/urbelyx_staff_release
```

Sign a release commit on `staff-site` (never push unsigned commits there):

```bash
git -c gpg.format=ssh -c user.signingkey=~/.ssh/urbelyx_staff_release.pub commit -S -m "..."
```

Allowed-signers line for each public key: `owner namespaces="git" <contents of the .pub file>`.

Rotation or loss: remove the lost key's line from `/etc/urbelyx-staff/allowed_signers` on the VPS and add the new public key; commits signed by the removed key are refused from then on. If the Mac is stolen, do this first. Requires Git 2.34 or newer on the VPS (check in the read-only preflight).

Tests: `ops/staff-site/test_update.py` signs real commits with temporary keys (owner key accepted, backup key accepted, unsigned refused, unknown key refused, removed key refused, missing signers file refused, no build after a refused signature).
