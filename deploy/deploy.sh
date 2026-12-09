#!/usr/bin/env bash
# deploy/deploy.sh: builds the jar here and puts it on the droplet with this checkout's config/, then restarts the
# service. If the new version doesn't answer within a minute, the previous jar and config go back and it restarts on
# those, so a bad config can't leave the game down. Run deploy/setup-droplet.sh once first.
#
#   deploy/deploy.sh            (BATTLESHIPS_HOST defaults to root@161.35.173.209)
#
# Mid-event, the server replays the whole journal against the new config on start. A task removed or renamed in
# challenges.json can make old entries stop applying, so check a config change on a copy of the live database first
# (deploy/README.md).
set -euo pipefail
: "${BATTLESHIPS_HOST:=root@161.35.173.209}"
# The root key tea-hub deploys with (its public half in the droplet's /root/.ssh/authorized_keys);
# BATTLESHIPS_KEY overrides it.
: "${BATTLESHIPS_KEY:=$HOME/.ssh/tea_hub_deploy}"
SSH_OPTS=(-o BatchMode=yes -o IdentitiesOnly=yes -i "$BATTLESHIPS_KEY")
cd "$(dirname "${BASH_SOURCE[0]}")/.."

./gradlew bootJar --console=plain -q
jar=build/libs/tea-battleships-bingo-be.jar
[[ -f "$jar" ]] || { echo "no $jar" >&2; exit 1; }

# The jar and config travel as one tarball, so there is one login.
staging="$(mktemp -d)"
trap 'rm -rf "$staging"' EXIT
cp "$jar" "$staging/app.jar"
cp -r config "$staging/config"
rm -rf "$staging/config/examples"

# What runs on the droplet, with the tarball on its stdin.
remote="$(cat <<'EOF'
set -euo pipefail
new="$(mktemp -d)"
trap 'rm -rf "$new"' EXIT
tar -xzf - -C "$new"
chmod -R u=rwX,go=rX "$new"
cd /opt/battleships
rm -rf app.jar.prev config.prev
[[ -f app.jar ]] && cp -p app.jar app.jar.prev
[[ -d config ]] && cp -rp config config.prev
mv "$new/app.jar" app.jar.new && mv app.jar.new app.jar
rm -rf config && mv "$new/config" config
systemctl restart battleships

up() {
  for _ in $(seq 30); do
    curl -sf http://127.0.0.1:8090/rules >/dev/null && return 0
    sleep 2
  done
  return 1
}
if up; then
  echo "battleships is up"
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
EOF
)"
tar -czf - -C "$staging" app.jar config | ssh "${SSH_OPTS[@]}" "$BATTLESHIPS_HOST" "bash -c $(printf '%q' "$remote")"
