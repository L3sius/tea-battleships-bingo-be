# Deploying

The API runs on the clan droplet (`161.35.173.209`) behind Caddy, at `https://tea-osrs.com/api/`. The site and the API share the origin: the frontend repo's Caddy block serves the site and proxies `/api/*` here, telling the server its prefix so the Dink config points players at `/api/dink`.

- `/opt/battleships/app.jar` and `/opt/battleships/config/`: put there by `deploy.sh`, with the previous pair kept as `app.jar.prev` and `config.prev`.
- `/etc/battleships/battleships.env`: settings and secrets (admin code, Dink token, teabot), mode 600. See `battleships.env.example`.
- `/var/lib/battleships/battleships.db`: the game.
- `battleships.service` runs it as the `battleships` user on `127.0.0.1:8090`, with Java 25 (Temurin).

All scripts log in as root with `~/.ssh/tea_hub_deploy`, the key tea-hub deploys with (`BATTLESHIPS_KEY` picks another). Harry (`hballington12`) adds root keys.

## First time

1. `bash deploy/setup-droplet.sh`: Java, the user, the env file with fresh secrets (it prints the admin code once), the service.
2. Fill `TEABOT_*` in `/etc/battleships/battleships.env` (see the main README's "Discord announcements").
3. `bash deploy/deploy.sh`: builds the jar, uploads it with `config/`, starts the service and waits for it to answer.
4. In the frontend repo, run its `deploy/setup-droplet.sh`. Until then `tea-osrs.com` still serves Tweetea and the API is only reachable on the droplet.
5. Open `https://tea-osrs.com/admin` with the admin code: create both teams (each team's code is shown once), add members and their alts, and hand the codes to the captains.

## Updating

`bash deploy/deploy.sh`. If the new version doesn't answer within a minute, it puts the previous jar and config back and restarts on them.

- Logs: `journalctl -u battleships -f`.
- After editing the env file: `systemctl restart battleships`.

Every start replays the whole journal against the current config. A code change is safe when the tests pass. A config change mid-event (a task's target, a price) is safe when it only changes numbers. Removing or renaming a task can make old entries stop applying: before deploying one, take a backup, run it locally against that copy (`DATABASE_PATH=<copy> ADMIN_CODE=x ./gradlew bootRun`), and compare `/state`.

## Backups

There is no automatic backup on the droplet. `bash deploy/backup.sh [label]` saves a consistent copy into `backups/` here.

- Daily while the game runs.
- Before every risky change: `bash deploy/backup.sh before-<change>`.
- After the end. Keep that one: it feeds the recap and calibrates future tiles (strip player names before sharing it).

## Starting over

To throw a test game away before launch: `systemctl stop battleships`, delete `/var/lib/battleships/battleships.db` with its `-wal` and `-shm` files, `systemctl start battleships`. The server starts an empty game in setup.
