# Urbelyx Staff install site

This directory builds the separate `urbelyx-staff` Compose project. The image contains only the installation page, JavaScript, CSS, QR SVG and the Caddy configuration. It never contains an APK, credentials, Core data, Bayram files or a Docker socket. APK files and the live `latest.json` arrive as one signed commit in the `staff-apk` branch; the updater verifies it and writes it into this project's own Docker volume `urbelyx-staff-releases`, which the site serves read-only; only the app API goes to Core through the restricted staff edge.

- APKs must not be committed. Do not publish a debug APK.
- The permanent QR points to `https://edge.sky-guide.ru/`.
- `latest.json` here is the bundled "nothing released yet" manifest (`/srv/latest-empty.json`) served until the first release; Caddy serves `/latest.json` and `/releases/urbelyx-staff-X.Y.Z.apk` from the releases volume and never proxies them to Core.
- API routes are restricted to the exact methods and paths in Core's `Caddyfile.staff-edge` (Urbelyx Core repository, `develop`). Caddy also caps accepted POST bodies at 9 MB and applies a per-client request limit.
- VPS installation and rollback are documented in `docs/staff-vps-deploy.md`.
- The GitHub repository is private and the current plan does not expose branch protection. Keep the VPS updater disabled until an enforceable trust model for `staff-site` is selected.
- QR generation remains local: `uv run --with qrcode==8.2 python scripts/generate_staff_qr.py`.
