# Urbelyx Staff public edge and Core contract

> Перенесено из репозитория Байрама (`docs/urbelyx-staff-core-contract.md`, PR #46 и ветка 55). Актуальный белый список путей на стороне Core: `Caddyfile.staff-edge` и `ops/staff-edge/` в репозитории Urbelyx Core (`develop`). Сайт, стек и APK — в этом репозитории.

> **Устарело (17.11.2026):** туннель сделан на frp, а не на WireGuard; текущая схема — `docs/staff-vps-deploy.md` здесь и `docs/staff-edge-network.md` в Core. Разделы про WireGuard ниже — история.

Status: **PROPOSED — blocked on Core-side confirmation**. No WireGuard peer, proxy endpoint, upload limit, or production route is active from this repository.

## Public routes

Only `staff.bayram-sibay.ru` may serve these paths:

| Public path | Method | Core upstream path | Purpose |
| --- | --- | --- | --- |
| `/` and static assets | GET, HEAD | none | Installation page and locally generated QR |
| `/latest.json` | GET, HEAD | none — file in the project's own releases volume | Current release metadata, `Cache-Control: no-store` |
| `/releases/urbelyx-staff-X.Y.Z.apk` | GET, HEAD | none — file in the project's own releases volume | Immutable versioned APK |
| `/api/worker/v1/*` | Defined by Core OpenAPI | Same path | Worker application API |
| `/api/staff-mobile/v1/*` | Defined by Core OpenAPI | Same path | Staff mobile API |
| `POST /api/staff-app/v1/auth/login` | Core staff-app contract | Same path | Unified account login |
| `POST /api/staff-app/v1/auth/totp` | Core staff-app contract | Same path | Staff second-factor verification |

There is no catch-all proxy. These Core routes exist only in the unimported Caddy snippet (bundled in the Web image) until the WireGuard path, Core listeners, and API authentication are verified. Within `/api/staff-app/v1/*`, only the two exact POST auth paths above are forwarded; other methods and paths return 404. Do not widen this allowlist. To activate later, define it with a top-level `import /etc/caddy/urbelyx-core-routes.caddy`, then add `import urbelyx_core_routes` inside the staff host block after the private upstream is confirmed. Bayram API, PostgreSQL, and admin routes are not upstream targets.

## Release metadata

> Updated 17.11.2026: APKs are stored and served on Bayram (owner decision; release script from #266). Core no longer serves `/latest.json` or `/download`.

`latest.json` is written by the Mac release script into the `urbelyx-staff` project's own Docker volume and served from it:

```json
{
  "available": true,
  "version": "1.2.3",
  "versionCode": 123,
  "minimumSupportedVersion": "1.0.0",
  "downloadUrl": "https://staff.bayram-sibay.ru/releases/urbelyx-staff-1.2.3.apk",
  "sha256": "<64 lowercase hexadecimal characters>",
  "sizeBytes": 12345678,
  "changelog": ["Short release note"]
}
```

While nothing is released the file says `"available": false` with null values. It never contains a Core/WireGuard address, filesystem path or credential. The installation page links only to a same-origin `/releases/urbelyx-staff-X.Y.Z.apk` from `downloadUrl`; the app takes the update prompt (version, minimum version, URL, SHA-256, size) from Core's version policy, which the script sets after the upload.

## Download behavior

- Versioned APK files are immutable; a release never overwrites an existing version. Temporary `.uploading` files and `latest.json.previous` are not served.
- Only GET and HEAD; any other method or file name under `/releases/` returns 404.

## WireGuard data required from the Core owner

Each peer generates and keeps its own private key. Exchange public keys through the approved secure channel. To complete the peer config, provide/confirm:

1. Core's WireGuard interface address/prefix and whether REG.RU can route to it.
2. Core's public/NAT endpoint and outbound UDP capability; Core should initiate to REG.RU and use persistent keepalive if behind NAT.
3. A UDP listen port on REG.RU selected only after checking host and provider firewall use; it must not be 80/443.
4. The exact Core HTTP listener address and port reachable over WireGuard, bound only to the WG interface or an equivalently firewalled private interface.
5. Core OpenAPI method/path/auth requirements for both API prefixes; confirm the same public paths above are implemented or provide explicit same-prefix mappings.
6. Maximum upload/photo size, request timeout, response timeout, and required content types.
7. File service guarantees for checksum, size, HEAD, Range, 404, and unavailable behavior.

Do not provide private keys, passwords, access tokens, or real APKs in this repository or chat. Do not connect to `10.1.2.207` from Bayram tooling; Core-side setup and values belong to the Urbelyx owner/Codex.

## Activation and rollback

1. Obtain the confirmed Core contract and WireGuard peer details. Configure the Core peer to initiate outbound; verify handshake and a restricted private HTTP probe from the REG.RU host.
2. Confirm Docker-to-host WireGuard routing is restricted to the single Core WG address and required port. No private LAN route, Core admin panel, STĒK, or PostgreSQL route is allowed.
3. Use the reviewed Core route snippet bundled in the signed Web image, define it at top-level, and import it into the staff host only after local Caddy validation and review of the exact Core API contract. Until then, `latest.json` says `available:false` and no APK is linked.
4. Deploy through an approved signed Web-only operation. Check admin health/401, staff HTTPS, latest metadata, download HEAD/Range, auth behavior, and single VK/outbox instances.
5. Roll back an approved Staff Web release with the explicit `bayram-web-rollback <release-sha>` operation. It verifies the signed release and root-owned pre-release snapshot, then restores the prior Caddyfile, Compose files and Staff directory while recreating only Web and preserving Caddy certificate volumes. This operation is implemented in PR #46 source but is not installed on production. Disable the Core peer or remove explicit routes if tunnel health/security checks fail.

## Public HTTPS

The named staff host uses Caddy's normal automatic HTTPS (public ACME issuers such as Let's Encrypt/ZeroSSL); it must not use `tls internal` or a manually purchased/uploaded certificate. Keep the existing `caddy_data` and `caddy_config` Compose volumes so Caddy can retain certificate and renewal state. The public Compose overlay publishes ports 80, 443 TCP and 443 UDP; the base Compose's `127.0.0.1:18443 → 8443` mapping is supplementary. Read-only VPS inspection on 2026-11-05 confirmed those public mappings and persistent volumes on the running Web container. The current bind-mounted production Caddyfile has only the admin host, so staff HTTPS is not active yet. After an approved rollout, verify the staff certificate hostname/validity, HTTPS response and Caddy ACME/renewal activity, then confirm `admin.bayram-sibay.ru` still responds. No second Caddy instance or DNS change is needed. These live checks have not been performed because production has not been restarted.

## Release-gate source discrepancy

Read-only VPS inspection on 2026-11-05 confirmed the installed gate is separate from repository source: its active watcher uses OpenSSH SSHSIG verification (`ssh-keygen -Y verify`, signer `bayram-release-builder`, namespace `bayram-release`, and the existing `allowed_signers` file), while the installed deployer has no Web-only mode. PR #46 now adds tracked source for an image-free Web-only bundle that signs the Caddyfile, Compose overlay, and Staff static files together, plus an installer and a mode that preserves the installed SSHSIG trust chain and deployment lock. The Web-only operation pins the currently running Web image, validates the Caddy config and Compose topology, mounts `/opt/urbelyx-staff/public` read-only, and recreates only Web; it does not run backup/migrations or update API, database, VK, outbox, or backup services. These files have not been installed on production and no production package/deployment has been performed. A reviewed one-time installation and separate approval of an exact rollout are still required.
