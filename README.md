# Tea Battleships Bingo: backend

The backend for the Tea clan's Battleships bingo, v2. Two teams each hide a fleet on a board. Every task a team completes in OSRS, detected from Dink webhooks, earns one bullet, and the team picks where to fire it. The first team to sink the enemy fleet wins; at the end time, most ships sunk wins.

Java 25 and Spring Boot 4, with SQLite. The frontend is `tea-battleships-bingo-fe`.

## Run it

```powershell
.\gradlew.bat bootRun --args=--spring.profiles.active=dev
```

The `dev` profile serves on http://localhost:8080 with admin code `admin` and two teams whose codes are `red` and `blue`. On an empty database it plays out the first six hours of a game (fleets placed, drops, tasks done and part done, shots both ways). Add `--battleships.dev-seed=setup` to stop before ship placement instead. Its database is `data/dev.db`; delete it (with its `-wal` and `-shm` files) to start over.

```powershell
.\gradlew.bat build   # compile with warnings as errors, then run the tests
```

## Configuration

Environment variables:

| Variable | Default | |
|---|---|---|
| `ADMIN_CODE` | none, required | The admin panel's code. Use a long random string. |
| `DINK_TOKEN` | none | When set, Dink must post to `/dink?token=...`. `/dink/config` includes it. |
| `TEABOT_URL`, `TEABOT_TOKEN`, `TEABOT_CHANNEL` | none | All three set: game news goes to that Discord channel through teabot. See [Discord announcements](#discord-announcements). |
| `TEABOT_DEATHS_CHANNEL` | none | Team members' deaths go to this channel instead of `TEABOT_CHANNEL`. |
| `CORS_ORIGINS` | `http://localhost:5173` | Comma-separated frontend origins. |
| `DATABASE_PATH` | `data/battleships.db` | |
| `CONFIG_DIR` | `config` | |
| `PORT` | `8080` | |

Event files in `config/` (snake_case keys; an unknown key fails startup):

- `game.json`: the board drawing (`#` is a cell), the fleet (a ship that isn't a straight line draws its footprint in `shape`), and `ends_at` (UTC; when no fleet is sunk by then, most ships sunk wins). `config/examples/teapot-game.json` is a teapot-shaped board.
- `challenges.json`: the task list, in Tweetea's compiled challenge format, so the tile-design pipeline's output drops in unchanged, plus an optional `icon` URL per task and `"secret": true` on tasks kept out of the preview players see before the start. `est_hours` are combined team hours from the tile-design kill rates; nothing in the game reads them. Tests use their own copy of the files in `src/test/resources/test-config/`.
- `ingest.json`: Dink sources to ignore or deduplicate.
- `dink-config.json`: the Dink settings players import.

## Deploying

On the clan droplet at `https://tea-osrs.com/api/`, next to the frontend. Every push to `master` is built, tested and deployed by GitHub Actions (`.github/workflows/deploy.yml`). Setup, updates, backups and rollback are in [deploy/README.md](deploy/README.md).

## Discord announcements

The game start, every shot, task completions, shop buys, deaths of team members and the result are posted to one Discord channel through teabot (`notify/`); set `TEABOT_DEATHS_CHANNEL` to send the deaths to a channel of their own. Without the three `TEABOT_*` settings the backend runs as before and posts nothing.

Before going live:

1. In the clan server, turn the plugin on: `/plugins enable plugin:announcements`.
2. Make a token limited to posting, as a member with Manage Messages in the target channel: `/tokens create label:battleships actions:announcements.post`. teabot shows it once. A token acts as its member, so it stops working if that member loses Manage Messages or leaves.
3. Copy the channel's ID (Discord's Developer Mode, then right-click the channel, then Copy Channel ID).
4. Set on the backend: `TEABOT_URL=https://teabot.tea-osrs.com`, `TEABOT_TOKEN=<the token>`, `TEABOT_CHANNEL=<the ID>`. Keep the token out of git like `ADMIN_CODE`.
5. Restart and check the log for `announcing to channel <ID> through <URL>` (and `announcing deaths to channel <ID>` with `TEABOT_DEATHS_CHANNEL`). The token's member needs Manage Messages there too. The first shot or task should then post. A refused post logs `teabot refused` with teabot's reason (403 `forbidden`: the member lacks Manage Messages; 409 `plugin_not_enabled`: step 1), an unreachable teabot logs `teabot unreachable`. Neither stops the game.

Posts older than two minutes are skipped, so a restart or the dev seed's past game doesn't flood the channel. The lines each post picks from are in `notify/Announcements.java`.

To try it locally, run a dev teabot (it listens on `http://127.0.0.1:8780`) bound to a test server, set the three variables to it and a test channel, and start the `dev` profile.

## How it works

- `game/`: the rules. `Game.handle(state, rules, command, now)` applies one command and returns its events. No I/O, so it is unit-tested directly.
- `engine/`: `GameService` is the single writer. Every command is applied under one lock, journaled to SQLite and broadcast. Startup replays the journal, which is also what makes admin revert work.
- `dink/` and `challenge/`: Dink parsing, exclusions, raid dedup and the challenge matcher, ported from Tweetea (`hballington12/tweety`) with its tests. Two of Tweetea's known weak spots are fixed here: raid dedup survives restarts and compares every drop in the window, and an alt can no longer be on both teams.
- `api/`: HTTP. See [docs/api.md](docs/api.md) for the contract and who may see what.
