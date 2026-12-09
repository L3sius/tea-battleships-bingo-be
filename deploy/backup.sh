#!/usr/bin/env bash
# deploy/backup.sh: copies the live database off the droplet into backups/ here (gitignored). Run it daily during
# the event, before every risky live change, and once after the end. sqlite3's .backup takes a consistent copy while
# the game keeps running, WAL included, so there are no -wal or -shm files to carry.
#
#   deploy/backup.sh [label]    (BATTLESHIPS_HOST defaults to root@161.35.173.209)
set -euo pipefail
: "${BATTLESHIPS_HOST:=root@161.35.173.209}"
# The root key tea-hub deploys with (its public half in the droplet's /root/.ssh/authorized_keys);
# BATTLESHIPS_KEY overrides it.
: "${BATTLESHIPS_KEY:=$HOME/.ssh/tea_hub_deploy}"
SSH_OPTS=(-o BatchMode=yes -o IdentitiesOnly=yes -i "$BATTLESHIPS_KEY")
cd "$(dirname "${BASH_SOURCE[0]}")/.."
label="${1:+-$1}"
out="backups/battleships-$(date -u +%Y%m%dT%H%M%SZ)$label.db"
mkdir -p backups
ssh "${SSH_OPTS[@]}" "$BATTLESHIPS_HOST" 'set -euo pipefail
  tmp="$(mktemp)"
  trap "rm -f $tmp" EXIT
  sqlite3 /var/lib/battleships/battleships.db ".backup $tmp"
  cat "$tmp"' > "$out"
echo "saved $out ($(wc -c < "$out") bytes)"
