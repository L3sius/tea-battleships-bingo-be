# Tea Battleships Bingo: backend

Java 25 + Spring Boot 4 (Jackson 3, `tools.jackson.*`) + SQLite. Serves `tea-battleships-bingo-fe`. The contract is [docs/api.md](docs/api.md); update it with every API change.

## tea-skills

Load `tea-skills:events` (read `references/battleships.md`) before changing secrecy rules or event flow, `tea-skills:challenge-engine` before touching `dink/` or `challenge/`, and `tea-skills:tile-design` for `config/challenges.json`.

## Rules

- All game changes go through `GameService.apply` as a `Command`. Commands are journaled and replayed on startup: add fields with defaults, never rename or remove a command or field.
- `Game` handlers check everything before changing anything, so a rejected command leaves the state untouched.
- Public views never show a live ship's cells or hits: ship status is afloat or sunk only. Tasks, bullets and Dink activity are public for every team.
- Only hashes of team codes are journaled. A new code is shown once, in the admin action's answer.

## Checks

`.\gradlew.bat build` compiles with `-Xlint:all -Werror` and runs the tests. Add tests for rule changes in `src/test/.../game/GameTest.java`; pure Dink and matcher logic has its own tests ported from Tweetea.

Run the dev server from PowerShell: `.\gradlew.bat bootRun --args=--spring.profiles.active=dev`.

## Git

- Never co-author git commits or PRs: no `Co-Authored-By` trailers in commit messages and no "Generated with" lines in PR descriptions.
