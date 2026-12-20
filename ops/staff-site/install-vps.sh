#!/usr/bin/env bash
set -Eeuo pipefail

if [[ "$(uname -s)" != Linux || "$(id -u)" != 0 ]]; then
  echo "Run this installer as root on the Linux VPS." >&2
  exit 2
fi

staff_user=urbelyx-staff
staff_home=/var/lib/urbelyx-staff-user
project_root=/opt/urbelyx-staff
config_dir=/etc/urbelyx-staff
# Updater state (.deployed-revision, locks, Docker config). Created up front so the first run has it;
# with the older sandboxed unit a missing dir failed with 226/NAMESPACE.
state_dir=/var/lib/urbelyx-staff
key_file=$staff_home/.ssh/github-deploy-key
known_hosts=$staff_home/.ssh/known_hosts
# Staff is its own project: the stack, the install page and the app live in urbelyx-staff-android.
repo_url=git@github.com:LoliCatis/urbelyx-staff-android.git

if ! id "$staff_user" >/dev/null 2>&1; then
  useradd --system --home-dir "$staff_home" --create-home --shell /usr/sbin/nologin "$staff_user"
fi

install -d -o "$staff_user" -g "$staff_user" -m 0750 "$project_root" "$project_root/releases"
install -d -o "$staff_user" -g "$staff_user" -m 0700 "$staff_home/.ssh"
install -d -o root -g "$staff_user" -m 0750 "$config_dir"
install -d -o root -g root -m 0700 "$state_dir"
install -d -o root -g root -m 0755 /usr/local/libexec/urbelyx-staff

if [[ ! -s "$key_file" ]]; then
  runuser --user "$staff_user" -- ssh-keygen -q -t ed25519 -N '' -C 'urbelyx-staff-read-only' -f "$key_file"
  chmod 0600 "$key_file"
fi

echo "Read-only deploy public key (add it to this repository only after verifying the requested access):"
cat "$key_file.pub"

if [[ ! -s "$known_hosts" ]] || ! ssh-keygen -F github.com -f "$known_hosts" >/dev/null 2>&1; then
  echo "GitHub host key is not pinned for the service account. Add a host key after verifying it against GitHub's published fingerprints, then rerun." >&2
  exit 10
fi

if [[ ! -d "$project_root/source/.git" ]]; then
  if ! runuser --user "$staff_user" -- env \
      GIT_SSH_COMMAND="ssh -i $key_file -o IdentitiesOnly=yes -o StrictHostKeyChecking=yes -o UserKnownHostsFile=$known_hosts" \
      git clone --quiet --single-branch --branch staff-site "$repo_url" "$project_root/source"; then
    echo "Read-only clone failed. Confirm the public deploy key is attached to the urbelyx-staff-android repository and rerun." >&2
    exit 11
  fi
fi

if [[ ! -s "$config_dir/staff-site.env" ]]; then
  cat >&2 <<'EOF'
Missing /etc/urbelyx-staff/staff-site.env. Create it after the read-only Bayram preflight with these names:
STAFF_SITE_PORT=<verified free port>
STAFF_SITE_BIND_ADDRESS=<Docker bridge gateway, normally 172.17.0.1; omit for 127.0.0.1>
STAFF_CORE_EDGE_UPSTREAM=http://staff-core-relay:18080
STAFF_SITE_TRUSTED_PROXY=<one exact source IP of Bayram Caddy as seen by this container; on Bayram 172.31.77.1, the urbelyx-staff-tunnel gateway>
STAFF_SITE_GIT_SSH_KEY=/var/lib/urbelyx-staff-user/.ssh/github-deploy-key
STAFF_SITE_GIT_USER=urbelyx-staff
STAFF_SITE_ROOT=/opt/urbelyx-staff
STAFF_SITE_STATE_DIR=/var/lib/urbelyx-staff
STAFF_SITE_ENV_FILE=/etc/urbelyx-staff/staff-site.env
EOF
  exit 12
fi

if [[ ! -s "$config_dir/allowed_signers" ]]; then
  cat >&2 <<'EOF'
Missing /etc/urbelyx-staff/allowed_signers. The updater deploys only commits signed by the keys listed there.
Put the PUBLIC parts of the owner's two signing keys (primary and offline backup), one per line, in this form:
owner namespaces="git" ssh-ed25519 AAAA...
backup namespaces="git" ssh-ed25519 AAAA...
Never put private keys on the VPS. See docs/staff-vps-deploy.md, section "Signed releases".
EOF
  exit 13
fi
chown root:"$staff_user" "$config_dir/allowed_signers"
chmod 0640 "$config_dir/allowed_signers"

chmod 0640 "$config_dir/staff-site.env"
chown root:"$staff_user" "$config_dir/staff-site.env"
install -o root -g root -m 0755 "$(dirname "$0")/update.py" /usr/local/libexec/urbelyx-staff/update.py
install -o root -g root -m 0644 "$(dirname "$0")/urbelyx-staff-update.service" /etc/systemd/system/urbelyx-staff-update.service
install -o root -g root -m 0644 "$(dirname "$0")/urbelyx-staff-update.timer" /etc/systemd/system/urbelyx-staff-update.timer
systemctl daemon-reload
systemctl enable --now urbelyx-staff-update.timer
echo "Installed timer. Verify with: systemctl status urbelyx-staff-update.timer"
