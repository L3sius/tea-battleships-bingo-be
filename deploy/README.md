# Deploying

The API runs on the clan droplet (`161.35.173.209`) behind Caddy, at `https://tea-osrs.com/api/`. The site and the API share the origin: the frontend repo's Caddy block serves the site and proxies `/api/*` here, telling the server its prefix so the Dink config points players at `/api/dink`.

The clan's Dink URL, `https://api.tea-osrs.com/dink/config`, is the one the site shows. The `api.tea-osrs.com` block in the droplet's own `/etc/caddy/Caddyfile` (not in either repo) sends `/dink` and `/dink/config` there to this server, so whoever set Dink up for Tweetea, which had that URL before, is connected without touching RuneLite: Dink reimports the config when the client starts, or at a login 3 hours after its last import. The rest of that block serves `/osrs/*` assets. Tweety is stopped and disabled since 2026-12-12; its final database is kept off the droplet. The next event takes the URL over by pointing those two paths at its own server.

- `/opt/battleships/app.jar` and `/opt/battleships/config/`: put there by `battleships-api-release.sh`, with the previous pair kept as `app.jar.prev` and `config.prev`. `/opt/battleships/RELEASE` names the release that's live (timestamp and commit).
- `/etc/battleships/battleships.env`: settings and secrets (admin code, Dink token, teabot), mode 600. See `battleships.env.example`.
- `/var/lib/battleships/battleships.db`: the game. `/var/lib/battleships/backups/` holds a copy from before each of the last 20 deploys.
- `battleships.service` runs it as the `battleships` user on `127.0.0.1:8090`, with Java 25 (Temurin).

GitHub Actions deploys as `battleships-api-deploy`, whose key may only run `/usr/local/bin/battleships-api-release` (through sudo). Its private half is the repo secret `DEPLOY_SSH_KEY`, next to `DEPLOY_KNOWN_HOSTS` (the droplet's host keys). The scripts here log in as root with `~/.ssh/tea_hub_deploy`, the key tea-hub deploys with (`BATTLESHIPS_KEY` picks another). Harry (`hballington12`) adds root keys.

## First time

1. Make the deploy key: `ssh-keygen -t ed25519 -N '' -f ~/.ssh/battleships-api-deploy`.
2. `bash deploy/setup-droplet.sh`: Java, the user, the env file with fresh secrets (it prints the admin code once), the service, the release script and the deploy user.
3. Give GitHub the key: `gh secret set DEPLOY_SSH_KEY < ~/.ssh/battleships-api-deploy`, and the host keys: `ssh-keygen -F 161.35.173.209 | grep -v '^#' | gh secret set DEPLOY_KNOWN_HOSTS`.
4. Fill `TEABOT_*` in `/etc/battleships/battleships.env` (see the main README's "Discord announcements").
5. Push to `master`, or run `bash deploy/deploy.sh`: either builds the jar, uploads it with `config/`, starts the service and waits for it to answer.
6. In the frontend repo, run its `deploy/setup-droplet.sh`. Until then `tea-osrs.com` still serves Tweetea and the API is only reachable on the droplet.
7. Open `https://tea-osrs.com/admin` with the admin code: create both teams (each team's code is shown once), add members and their alts, and hand the codes to the captains.

## Updating

Push to `master`. The Deploy workflow builds with warnings as errors, runs the tests and hands the jar and `config/` to `battleships-api-release.sh` on the droplet, which:

1. once the game has started, refuses a config that drops a task, shop item or ship, or changes the board, and deploys nothing (see below);
2. copies the database to `/var/lib/battleships/backups/before-<release>.db`;
3. swaps in the new jar and config and restarts. If the new version doesn't answer within a minute, it puts the previous pair back and restarts on them.

`bash deploy/deploy.sh` does the same from this machine, for when Actions can't (it deploys whatever is checked out, uncommitted changes included). After editing `battleships-api-release.sh`, rerun `deploy/setup-droplet.sh` so the droplet's copy matches.

- Logs: `journalctl -u battleships -f`.
- After editing the env file: `systemctl restart battleships`.

Every start replays the whole journal against the current config. A code change is safe when the tests pass. A config change mid-event (a task's target, a price) is safe when it only changes numbers. Removing or renaming a task, shop item or ship can make old entries stop applying, which is why the release refuses it once the game has started. To deploy one anyway: take a backup, run it locally against that copy (`DATABASE_PATH=<copy> ADMIN_CODE=x ./gradlew bootRun`), compare `/state`, then run the Deploy workflow by hand with **force** ticked (or `deploy/deploy.sh --force`).

## Backups

There is no automatic backup on the droplet. `bash deploy/backup.sh [label]` saves a consistent copy into `backups/` here.

- Daily while the game runs.
- Before every risky change: `bash deploy/backup.sh before-<change>`.
- After the end. Keep that one: it feeds the recap and calibrates future tiles (strip player names before sharing it).

## Starting over

To throw a test game away before launch: `systemctl stop battleships`, delete `/var/lib/battleships/battleships.db` with its `-wal` and `-shm` files, `systemctl start battleships`. The server starts an empty game in setup.
