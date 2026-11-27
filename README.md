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
| `CORS_ORIGINS` | `http://localhost:5173` | Comma-separated frontend origins. |
| `DATABASE_PATH` | `data/battleships.db` | |
| `CONFIG_DIR` | `config` | |
| `PORT` | `8080` | |

Event files in `config/` (snake_case keys; an unknown key fails startup):

- `game.json`: the board drawing (`#` is a cell), the fleet, and `ends_at`. `config/examples/teapot-game.json` is a teapot-shaped board.
- `challenges.json`: the task list, in Tweetea's compiled challenge format, so the tile-design pipeline's output drops in unchanged, plus an optional `icon` URL per task. The current file is v1's 100-tile pool converted (the 2 manual tiles left out), a stand-in until the v2 pool is designed; its `est_hours` are rough. Tests use their own copy of the files in `src/test/resources/test-config/`.
- `ingest.json`: Dink sources to ignore or deduplicate.
- `dink-config.json`: the Dink settings players import.

## How it works

- `game/`: the rules. `Game.handle(state, rules, command, now)` applies one command and returns its events. No I/O, so it is unit-tested directly.
- `engine/`: `GameService` is the single writer. Every command is applied under one lock, journaled to SQLite and broadcast. Startup replays the journal, which is also what makes admin revert work.
- `dink/` and `challenge/`: Dink parsing, exclusions, raid dedup and the challenge matcher, ported from Tweetea (`hballington12/tweety`) with its tests. Two of Tweetea's known weak spots are fixed here: raid dedup survives restarts and compares every drop in the window, and an alt can no longer be on both teams.
- `api/`: HTTP. See [docs/api.md](docs/api.md) for the contract and who may see what.
