#!/usr/bin/env bash
# deploy/deploy.sh: a manual deploy, for when GitHub Actions can't (pushes to master deploy by themselves through
# .github/workflows/deploy.yml). Builds the jar here and puts it on the droplet with this checkout's config/ as root,
# through the same deploy/battleships-api-release.sh the workflow runs: it refuses a config that drops a task, shop
# item or ship once the game has started, copies the database first, and rolls back if the new version doesn't come
# up. Run deploy/setup-droplet.sh once first.
#
#   deploy/deploy.sh [--force]   (BATTLESHIPS_HOST defaults to root@161.35.173.209)
#
# --force skips the config check, after checking the change on a copy of the live database (deploy/README.md).
set -euo pipefail
: "${BATTLESHIPS_HOST:=root@161.35.173.209}"
# The root key tea-hub deploys with (its public half in the droplet's /root/.ssh/authorized_keys);
# BATTLESHIPS_KEY overrides it.
: "${BATTLESHIPS_KEY:=$HOME/.ssh/tea_hub_deploy}"
SSH_OPTS=(-o BatchMode=yes -o IdentitiesOnly=yes -i "$BATTLESHIPS_KEY")
force=""
case "${1:-}" in
  "") ;;
  --force) force=" force" ;;
  *) echo "usage: deploy/deploy.sh [--force]" >&2; exit 2 ;;
esac
cd "$(dirname "${BASH_SOURCE[0]}")/.."

./gradlew bootJar --console=plain -q
jar=build/libs/tea-battleships-bingo-be.jar
[[ -f "$jar" ]] || { echo "no $jar" >&2; exit 1; }

# Named like the workflow's releases, marked manual (and dirty when the checkout has uncommitted changes).
release="$(date -u +%Y%m%dT%H%M%SZ)-manual-$(git rev-parse --short=12 HEAD)"
[[ -z "$(git status --porcelain)" ]] || release="$release-dirty"

# The jar and config travel as one tarball, so there is one login.
staging="$(mktemp -d)"
trap 'rm -rf "$staging"' EXIT
cp "$jar" "$staging/app.jar"
cp -r config "$staging/config"
rm -rf "$staging/config/examples"

script="$(cat deploy/battleships-api-release.sh)"
tar -czf - -C "$staging" app.jar config | ssh "${SSH_OPTS[@]}" "$BATTLESHIPS_HOST" \
  "bash -c $(printf '%q' "$script") battleships-api-release $(printf '%q' "deploy $release$force")"
