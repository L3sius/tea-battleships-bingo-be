#!/usr/bin/env bash
# deploy/battleships-api-release.sh: puts a new version of the API live, as root on the droplet. deploy/setup-droplet.sh
# installs it as /usr/local/bin/battleships-api-release. GitHub Actions runs it through the restricted user
# battleships-api-deploy (.github/workflows/deploy.yml), and deploy/deploy.sh sends it along for a manual deploy.
#
#   battleships-api-release "deploy <release> [force]"   (a tarball of app.jar and config/ on stdin)
#
# The command is one string because the deploy key's forced command passes SSH's original command on as it came.
#
# Once the game has started, every restart replays the journal against the config, and entries that name a task, shop
# item or ship the config no longer has stop applying. So while the game is not in setup, a config that drops one of
# those, or changes the board, is refused and nothing changes. `force` deploys it anyway: check it on a copy of the
# live database first (deploy/README.md).
#
# Before swapping, the database is copied to /var/lib/battleships/backups/ (the newest 20 are kept; they share the
# droplet's disk, so deploy/backup.sh still pulls copies off it). If the new version doesn't answer within a minute,
# the previous jar and config go back and it restarts on those.
set -euo pipefail
[[ "${1:-}" =~ ^deploy\ ([0-9A-Za-z._-]{1,80})(\ force)?$ ]] || { echo "usage: deploy <release> [force]" >&2; exit 2; }
release="${BASH_REMATCH[1]}"
force="${BASH_REMATCH[2]:+yes}"
app=/opt/battleships
db=/var/lib/battleships/battleships.db
backups=/var/lib/battleships/backups

new="$(mktemp -d)"
trap 'rm -rf "$new"' EXIT
tar -xzf - -C "$new" --no-same-owner
for f in app.jar config/game.json config/challenges.json config/shop.json; do
  [[ -f "$new/$f" ]] || { echo "the upload has no $f: nothing was deployed" >&2; exit 1; }
done
chmod -R u=rwX,go=rX "$new"

# An unreachable server counts as started: the check only costs a refusal, which `force` gets past.
phase="$(curl -sf http://127.0.0.1:8090/state | python3 -c 'import json, sys; print(json.load(sys.stdin)["phase"])' || echo unknown)"
echo "release $release; the game is in phase $phase"
if [[ "$phase" != setup && -d "$app/config" ]]; then
  if ! python3 - "$app/config" "$new/config" <<'PY'
import json
import sys
from pathlib import Path


def names(folder):
    load = lambda name: json.loads((Path(folder) / name).read_text(encoding="utf-8"))
    game = load("game.json")
    return {
        "task": {c["id"] for c in load("challenges.json")["challenges"]},
        "shop item": set(load("shop.json")["items"]),
        "ship": {s["key"] for s in game["fleet"]},
        "board": {"\n".join(game["board"])},
    }


live, new = names(sys.argv[1]), names(sys.argv[2])
gone = [f"{kind} {name!r}" if kind != "board" else "the board's shape"
        for kind in live for name in sorted(live[kind] - new[kind])]
if gone:
    print("the new config drops or changes what the journal relies on: " + ", ".join(gone), file=sys.stderr)
    sys.exit(1)
PY
  then
    if [[ -z "$force" ]]; then
      echo "nothing was deployed. Check the change on a copy of the live database (deploy/README.md), then deploy with force." >&2
      exit 1
    fi
    echo "forced: deploying anyway" >&2
  fi
fi

if [[ -f "$db" ]]; then
  install -d -m 700 "$backups"
  sqlite3 "$db" ".backup '$backups/before-$release.db'"
  ls -1t "$backups"/before-*.db | tail -n +21 | xargs -r rm --
  echo "database copied to $backups/before-$release.db"
fi

cd "$app"
rm -rf app.jar.prev config.prev
[[ -f app.jar ]] && cp -p app.jar app.jar.prev
[[ -d config ]] && cp -rp config config.prev
mv "$new/app.jar" app.jar.new && mv app.jar.new app.jar
rm -rf config && mv "$new/config" config
systemctl restart battleships

up() {
  # Allow 8 minutes: on the busy one-CPU droplet the journal replay grows with the game, and by Dec 21 startup
  # took 3.5 minutes.
  for _ in $(seq 240); do
    curl -sf http://127.0.0.1:8090/rules >/dev/null && return 0
    sleep 2
  done
  return 1
}
if up; then
  echo "$release" > RELEASE
  echo "battleships is up on $release"
  exit 0
fi
echo "the new version didn't come up; its log:" >&2
journalctl -u battleships -n 40 --no-pager >&2
if [[ -f app.jar.prev ]]; then
  mv app.jar.prev app.jar
  rm -rf config && mv config.prev config
  systemctl restart battleships
  up && echo "rolled back to the previous version, which is up" >&2
fi
exit 1
