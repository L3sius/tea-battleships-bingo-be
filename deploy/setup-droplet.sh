#!/usr/bin/env bash
# deploy/setup-droplet.sh: prepares the clan droplet to run the API, once, as root (one SSH login). Safe to run
# again: it never touches an existing env file or database.
#
#   deploy/setup-droplet.sh            (BATTLESHIPS_HOST defaults to root@161.35.173.209)
#
# On the droplet it:
# - installs a Java 25 runtime (Eclipse Temurin's apt repository) unless one is there
# - makes the system user battleships and /opt/battleships (the jar and config/, filled by deploy/deploy.sh)
# - writes /etc/battleships/battleships.env from battleships.env.example with fresh ADMIN_CODE and DINK_TOKEN,
#   only if it doesn't exist yet, and prints the admin code once
# - installs and enables battleships.service; deploy/deploy.sh starts it
# Caddy is the frontend repo's job: its deploy/setup-droplet.sh proxies https://tea-osrs.com/api/ to port 8090.
set -euo pipefail
: "${BATTLESHIPS_HOST:=root@161.35.173.209}"
# The root key tea-hub deploys with (its public half in the droplet's /root/.ssh/authorized_keys);
# BATTLESHIPS_KEY overrides it.
: "${BATTLESHIPS_KEY:=$HOME/.ssh/tea_hub_deploy}"
SSH_OPTS=(-o BatchMode=yes -o IdentitiesOnly=yes -i "$BATTLESHIPS_KEY")
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

# The files travel inside the remote script, so there is only the one login.
{
  echo 'set -euo pipefail'
  echo "cat > /tmp/battleships.service <<'BATTLESHIPS_SERVICE_EOF'"
  cat "$here/battleships.service"
  echo 'BATTLESHIPS_SERVICE_EOF'
  echo "cat > /tmp/battleships.env.example <<'BATTLESHIPS_ENV_EOF'"
  cat "$here/battleships.env.example"
  echo 'BATTLESHIPS_ENV_EOF'
  cat <<'EOF'
if ! java -version 2>&1 | grep -q 'version "25'; then
  apt-get update -q
  apt-get install -yq wget gpg
  install -d -m 755 /etc/apt/keyrings
  wget -qO - https://packages.adoptium.net/artifactory/api/gpg/key/public | gpg --dearmor --yes -o /etc/apt/keyrings/adoptium.gpg
  echo "deb [signed-by=/etc/apt/keyrings/adoptium.gpg] https://packages.adoptium.net/artifactory/deb $(. /etc/os-release && echo "$VERSION_CODENAME") main" \
    > /etc/apt/sources.list.d/adoptium.list
  apt-get update -q
  apt-get install -yq temurin-25-jre
fi
java -version 2>&1 | head -1
command -v sqlite3 >/dev/null || apt-get install -yq sqlite3

if ss -ltn | grep -q '127.0.0.1:8090 ' && ! systemctl is-active -q battleships; then
  echo "port 8090 is taken by something else: change PORT in battleships.env.example and Caddy's block" >&2
  exit 1
fi

id battleships >/dev/null 2>&1 || useradd --system --home /var/lib/battleships --shell /usr/sbin/nologin battleships
install -d -o root -g root -m 755 /opt/battleships /opt/battleships/config

install -d -o root -g root -m 700 /etc/battleships
if [[ ! -f /etc/battleships/battleships.env ]]; then
  admin="$(openssl rand -hex 24)"
  dink="$(openssl rand -hex 24)"
  sed -e "s|^ADMIN_CODE=.*|ADMIN_CODE=$admin|" -e "s|^DINK_TOKEN=.*|DINK_TOKEN=$dink|" \
    /tmp/battleships.env.example > /etc/battleships/battleships.env
  chmod 600 /etc/battleships/battleships.env
  echo "wrote /etc/battleships/battleships.env; the admin code (shown once, keep it out of chat): $admin"
else
  echo "kept the existing /etc/battleships/battleships.env"
fi
rm /tmp/battleships.env.example

install -o root -g root -m 644 /tmp/battleships.service /etc/systemd/system/battleships.service
rm /tmp/battleships.service
systemctl daemon-reload
systemctl enable battleships
echo "ready: run deploy/deploy.sh to put the jar and config up and start it"
EOF
} | ssh "${SSH_OPTS[@]}" "$BATTLESHIPS_HOST" 'bash -s'
