# Urbelyx Staff APK: owner-managed Mac release

## Release path

The owner builds and signs the release APK on the trusted Mac with one command. The signing keystore stays outside this repository (`~/.urbelyx-staff/urbelyx-staff-release.jks`), and its password stays in the macOS Keychain (item `Urbelyx Staff release key`). The script reads it into the build environment and never prints it. No login to Bayram is needed.

Prepare a JSON changelog array and run a dry-run first:

```sh
scripts/release-staff-apk.sh --version 1.0.1 --version-code 2 --minimum 1.0.0 --minimum-build 1 --changes-file /private/path/staff-changes.json
```

The script defaults to dry-run and performs no build or network operation. `--apply` is the explicit release action:

1. Build and sign `assembleRelease`. Check the signer fingerprint (`STAFF_RELEASE_SIGNER_SHA256`), the package ID, versionName and versionCode.
2. Read the published `https://staff.bayram-sibay.ru/latest.json`. `versionCode` must advance. The same version with the same SHA-256 only resumes Core activation.
3. Commit `latest.json` and `urbelyx-staff-X.Y.Z.apk` as one commit without history, signed with the staff-site signing key from ssh-agent (`urbelyx-staff-site-signing-primary`). Push it to the `staff-apk` branch with `--force-with-lease`. This branch is a release channel: it holds only the current release, so the repository does not grow by an APK per version.
4. Wait (up to `STAFF_PUBLISH_TIMEOUT`, 600 s) until the Bayram updater has verified and published it. Download the public APK and compare its SHA-256.
5. Only then pipe the manifest to Core's `staff:version:set` command on `irkc-linux-207`. Core is untouched if the site did not publish.

The updater on Bayram (`ops/staff-site/update.py`) checks the commit signature against the same `allowed_signers` as `staff-site`, the manifest schema, the file list, size and SHA-256, and the versionCode advance. It keeps the current and the previous APK and removes older ones (see `docs/staff-vps-deploy.md`). Defaults can be overridden with `STAFF_PUBLIC_BASE_URL`, `STAFF_PUBLIC_MANIFEST_URL`, `STAFF_CORE_TARGET`, `STAFF_CORE_APP_DIR`, `ANDROID_RELEASE_*` and `STAFF_RELEASE_GIT_SIGNING_KEY`.

The first release, 1.0.0 (19.11.2026), was uploaded manually before this channel existed.

## On-device update

Core returns the update version, minimum version, changelog, Bayram APK URL, SHA-256, and byte size. Android downloads the APK into its private cache, rejects size or SHA mismatches, checks the package ID and installed signing certificate, then opens Android's normal package installer. Android always asks the person to confirm installation. If installation from Urbelyx Staff is not permitted, the app opens its per-app unknown-source settings first. No silent installation is attempted.

An optional update can be dismissed for the current process; it may be offered again after the app is restarted. A Core HTTP 426 marks the update as mandatory and the dialog cannot be dismissed. If Android asks for install permission, returning from Settings resumes the pending install when permission was granted. Android still requires the person's confirmation in the system installer. Each new download removes stale APK and partial files first and restarts from byte zero; an interrupted download is not treated as a verified APK.

## Relationship to PR #173

This design replaces #173's GitHub tag/manual Actions build and signing workflow, private GitHub Release pickup, APK archive on Core, and Core `/latest.json` and `/download` file service. Build/sign/manifest verification now runs locally on the owner's Mac; Bayram stores and serves release files. The Core version-policy API remains the source of the update prompt and minimum-version gate. The app still enforces the normal package-signature match before handing an update to Android.

The first-party GitHub workflow, Core pull/server scripts, Core APK store, and their tests are removed from this stack. No Core or Bayram server configuration was changed or exercised in this PR.

## Signing and rollback

Use the same stable Android signing certificate and a strictly increasing `versionCode`. The first release uses a signing key different from the debug pilot APKs; phones running a debug pilot build need a one-time uninstall and reinstall to move to the release-signed build. The release script checks the configured signer fingerprint and package metadata before upload. A bad release can currently be revoked only by publishing a newer version; a separate explicit emergency command to stop offering updates can be designed if needed. For a source rollback, rebuild the prior known-good source under a new, higher version name/code, then release it through the same staged path. Do not publish an APK with a lower Android version code.

Release installation on a physical phone, the owner's signing key, Bayram delivery, and Core policy activation are not verified by local code checks.
