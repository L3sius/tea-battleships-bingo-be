# API

JSON over HTTP, camelCase fields. Coordinates are strings: a column letter plus a 1-based row (`"C4"`). Every error is `{"error": "..."}`:

| Status | Meaning |
|---|---|
| 400 | The request could not be read (bad JSON, bad coordinate). |
| 401 | The team or admin code is missing or wrong. |
| 422 | The rules refuse it right now. `error` says why and is fit to show to the player. |

## Who sees what

| | Public | Team (`X-Team-Code`) | Admin (`X-Admin-Code`) |
|---|---|---|---|
| Board shape, fleet list, end time | yes | yes | yes |
| Shots on both boards with miss/hit/sunk | yes | yes | yes |
| A sunk ship's cells | yes | yes | yes |
| A live ship's position or hits on it | no | own fleet only | yes |
| Completed tasks, with who completed them | yes | yes | yes |
| Task progress and the remaining task list | yes | yes | yes |
| Dink activity (drops, kills, clues…) | yes | yes | yes |
| Unspent bullets | yes | yes | yes |
| Gold, Port Sarim purchases and what they did, shields | yes | yes | yes |
| Where a decoy sits (until a hit on it is revealed) | no | own decoys only | no |

A hit on a live ship never says which ship it struck. Hit counts per ship plus public shot coordinates gave away the remaining cells in v1.

Tasks, bullets and Dink activity are public. Each task is one bullet and shots are public, so anyone could count a team's bullets anyway; the organisers decided that's fine and part of the fun.

## Public

### `GET /rules`

Fixed for the whole event, except that the task count stays secret until the game starts: during setup `tasks` is 0. `game_started` is the cue to fetch it again. Port Sarim's items are listed from the first day, but nothing can be bought until the start.

```json
{
  "board": { "width": 10, "height": 10, "rows": ["##########", "..."] },
  "fleet": [{ "key": "carrier_1", "name": "Carrier", "length": 5, "image": "carrier-1.png", "shape": ["#####"] },
            { "key": "tugboat_1", "name": "Tugboat", "length": 5, "image": null, "shape": ["#..", "#..", "###"] }],
  "endsAt": "2027-02-01T20:00:00Z",
  "tasks": 40,
  "shop": {
    "startingGold": 10,
    "salvage": { "miss": { "chance": 0.15, "min": 3, "max": 8 }, "hit": { "chance": 0.3, "min": 5, "max": 12 } },
    "sinkPayout": { "Dingy": 30, "Carrier": 10 },
    "items": [{ "key": "sonar", "target": "enemy", "bullet": false, "price": 15, "stock": 1,
                "size": 3, "hours": null, "shots": null, "chance": null }]
  }
}
```

`rows` is the config's drawing: `#` is a playable cell, anything else is not. Boards need not be rectangular.

A ship's `shape` is its footprint at rotation 0, a row per string: `#` is a cell of the ship, `.` a gap (a plus is `[".#.", "###", ".#."]`). A straight ship is one row, lying across. `length` is how many cells it covers, and `image` (or null) shows the ship in that pose.

`shop` is Port Sarim (from `config/shop.json`; without that file there is no shop and `items` is empty):

- Gold comes from `salvage` (each shot has `chance` to find `min` to `max` gold; a decoy hit counts as a hit) and `sinkPayout` (gold to the owner when a ship of that name sinks). Each team starts with `startingGold`.
- `items` are in shop order. `target` is the waters the item aims at: `enemy`, `own` or `none`. `bullet` is true when it also costs a bullet. Each team may buy `stock` of an item in the whole game; nothing restocks. The knobs are null when an item doesn't use them.

| `key` | Does | Knobs |
|---|---|---|
| `sonar` | Counts the ship cells in a `size` square centred on the target (an unrevealed decoy counts as a ship). | `size` |
| `shield` | Closes a `size` square of your own waters (the target is its top-left cell) to enemy fire for `hours`. Public. | `size`, `hours` |
| `decoy` | A fake one-cell ship on the target in your own waters. A hit on it shows as `hit` to everyone until `hours` after the hit, then as `decoy`. It's revealed sooner, even as it lands, once the shooter could tell: no afloat ship of two or more cells fits through it on cells they haven't missed or wrecked (a one-cell ship sinks on its first hit, and a ship whose cells were all hit would have sunk). Never scores. | `hours` |
| `frozen_powder` | The enemy's next `shots` single shots each misfire with `chance`, losing the bullet. A barrage is not affected. | `shots`, `chance` |
| `snow_blind` | The enemy's next single shot that goes off lands on a random cell they could have aimed at (not fired at, not shielded; possibly the one they picked). A misfire doesn't use it up, and a barrage is not affected. | |
| `plunder` | The next bullet the enemy earns comes to you instead (logged as `plundered`). Bullets they already hold are safe; a doubled task keeps its other bullet. While you hold as many as the bullet cap allows it keeps waiting, and takes the first one they earn once you have room. | |
| `double_down` | Your next completed task gives an extra bullet, as far as the bullet cap allows. | |
| `whiteout` | The enemy's tasks in one category (sent as `category` when buying) count for nothing for `hours`. A drop that fits one of them goes to the best task outside the category instead, or to none. Progress already made stays. Public. | `hours` |
| `sabotage` | `size` of the enemy's open tasks, picked at random by the purchase's seed, need twice as much for the rest of the game: twice the goal, or twice every part of a compound or alternatives task. Progress already made stays and counts towards the new target. Public. | `size` |
| `lifeboat` | When the buyer's next ship sinks, a one-cell Lifeboat escapes to a random free cell (water nobody has fired at, with no ship, decoy or shield) within `size` cells of the wreck, or anywhere free if none is near. It's a ship like any other from then on, so the enemy has to sink it to win, but it never counts in the ships-sunk tiebreak and pays no gold. Its cell stays secret; that it launched is public. One per team. | `size` |
| `barrage` | For one bullet, fires at the target and the four cells beside it, skipping cells already fired at or shielded. | |

### `GET /state`

Both boards as spectators see them.

```json
{
  "seq": 42,
  "phase": "setup | running | finished",
  "startedAt": null, "endsAt": null, "finishedAt": null,
  "winner": null,
  "finishReason": "fleet_sunk | time_up | ended_by_admin",
  "bulletCap": 3,
  "teams": [{
    "id": 0,
    "name": "Red",
    "members": ["Alice"],
    "bullets": 1, "bulletsEarned": 3,
    "gold": 42, "frozenShots": 0, "snowBlind": 0, "plundered": 0, "doubleDown": 1, "lifeboats": 0,
    "shields": [{ "cells": ["C5", "D5", "C6", "D6"], "until": "..." }],
    "whiteouts": [{ "category": "Bosses", "until": "..." }],
    "sabotaged": ["sire-50", "vorkath-head"],
    "stock": [{ "item": "sonar", "left": 1 }],
    "completedTasks": [{ "task": "kq-dragon-pickaxe", "name": "Dragon Pickaxe", "by": "Alice", "at": "...", "bullets": 1, "plundered": 0, "lost": 0 }],
    "fleet": [{ "key": "dingy_1", "name": "Dingy", "length": 1, "image": "dingy-1.png", "shape": ["#"], "sunk": true, "cells": ["A1"], "rotation": 0, "sunkAt": "..." }],
    "shotsReceived": [{ "coord": "A1", "result": "sunk", "ship": "dingy_1", "at": "...", "seed": 123 }]
  }],
  "ledger": [{ "kind": "bought", "team": 0, "at": "...", "item": "sonar", "coord": "H8",
               "cells": ["G7", "..."], "count": 2, "gold": 15, "won": null, "ship": null,
               "until": null, "seed": 99 }]
}
```

- `winner` is a team id, or null while playing and after a draw.
- `bulletCap` is how many unspent bullets a team can hold, or null for any number. A bullet earned at the cap is lost, though its task still completes. It comes from `bullet_cap` in `config/game.json`; the server journals a change (`set_bullet_cap`) the first time it starts with it, so the cap counts from then on and never touches bullets earned before. A team holding more at that moment keeps them.
- `fleet[].cells`, `rotation` and `sunkAt` are null until the ship sinks.
- `shotsReceived` are the enemy's shots at this team's board. `ship` is set only on `sunk`. `result` is `miss`, `hit`, `sunk` or `decoy`; a decoy hit reads `hit` until it is revealed.
- `seed` picks the shot animation (`seed % animationCount`), so every viewer sees the same one.
- `bullets` is unspent; `bulletsEarned` counts every task completed. `completedTasks[].by` is null when an admin completed the task without crediting anyone. `bullets` is what the team got to keep (2 with double down, 0 when plunder took it), `plundered` how many the enemy's plunder took from it and `lost` how many didn't fit under `bulletCap`.
- `frozenShots` is how many of the team's next shots may misfire; `snowBlind` how many of its next shots land on a random cell; `plundered` how many of its next earned bullets go to the enemy; `doubleDown` how many of its next tasks give an extra bullet; `lifeboats` how many lifeboats wait for its next sunk ship (a launched one is in `fleet` with key `lifeboat`). `shields` are the ones still up, and `whiteouts` the enemy's whiteouts on this team's task categories that are still on. `sabotaged` lists the ids of this team's tasks the enemy doubled, in task order; they stay doubled. `stock` is what the team may still buy of each item this game (empty before the start).
- `ledger` is Port Sarim's public log, oldest first. `kind` says which fields are set:
  - `bought`: `item` and `gold` (the price), plus what it did. Sonar sets `coord`, `cells` and `count`; shield `cells` and `until`; whiteout `category` and `until`; sabotage `count` (how many tasks it doubled); barrage `coord` and `cells` (the cells it fired at). A decoy's cell is never logged.
  - `salvage`: `gold` found by `team` on its shot at `coord`; `won` is true when that shot hit.
  - `sink_payout`: `gold` paid to `team` when its `ship` sank.
  - `misfire`: `team`'s shot at `coord` misfired, losing the bullet.
  - `snow_blind`: `team` aimed at `coord` but fired at the one cell in `cells` instead (it may be the same cell). The shot itself follows as usual.
  - `decoy_revealed`: the hit at `coord` in `team`'s waters was a decoy.
  - `double_down`: a completed task gave `team` an extra bullet.
  - `plundered`: `team` took the bullet the enemy had just earned.
  - `lifeboat`: a lifeboat escaped `team`'s wreck of `ship` (a ship key). Where it went is never logged.
  - `admin_gold`: an admin gave `team` `gold` (negative: took it).
  - `admin_cleared`: an admin cleared `team`'s `item` effect.
- `seed` on a ledger entry lets every client pick the same flavour text.

### `GET /teams/{id}/tasks`

That team's whole task list with progress, shaped like `/team/me`'s `tasks`. Only the preview until the game starts (see `/team/me`). 404 for an unknown team.

### `GET /feed?team=&counted=&kind=&before=&limit=200`

Every team's Dink activity, newest first (at most 500 per call): every accepted drop, kill, clue, slayer task, pet, combat achievement and death, whether or not it counted. Posts from accounts nobody registered are kept for the admin page but left out.

```json
[{ "id": 812, "at": "...", "team": 0, "rsn": "Alice Alt", "member": "Alice", "counted": true,
   "observation": { "kind": "loot", "source": "Kalphite Queen", "items": [{ "name": "Dragon pickaxe", "quantity": 1, "priceEach": 1200000 }] } }]
```

- `team` narrows it to one team; `counted=true` to events that moved a task; `kind` to one `observation.kind` (`kind=pet` lists every pet of the game in one call); `before` (an `id`) pages back.
- `counted` is true when the event moved one of the team's tasks.
- `observation.kind` is `loot` (`source`, `items`), `clue` (`tier`, `items`), `kill_count` (`boss`, `seconds` or null, `lap`: true for an agility lap, where `boss` is the course), `slayer` (`task`), `pet` (`name`), `combat_achievement` (`task`) or `death` (`killer` or null, `pvp`).
- A clue's region is never sent: where a casket was opened answers a cryptic clue.
- Load it once: the stream's `feed` event pushes each new item as it is accepted. Reload after the stream reconnects.

### `GET /crew`

Every player on both teams: whether they're playing, what they did in the last half hour (`windowMinutes`) and which of their team's open tasks that helps (none until the game starts). Public, like `/feed`. Not on the stream; poll it.

```json
{ "windowMinutes": 30, "teams": [{ "id": 0, "name": "Red", "players": [
  { "name": "Lynx Titan", "accounts": ["Lynx Titan"], "status": "active", "lastSeen": "...", "world": 420,
    "activities": [{ "kind": "source", "label": "Duke Sucellus", "count": 18, "since": "...", "at": "...",
                     "helps": [{ "id": "awakener-s-orbs", "name": "Awakener's orbs", "done": 4, "target": 10 }, "..."] }],
    "last": null,
    "credits": [{ "task": "awakener-s-orbs", "name": "Awakener's orbs", "amount": 1, "at": "..." }] }] }] }
```

- `status` is `active` (a Dink post in the last 10 minutes), `online` (logged in and posted in the last hour) or `offline`. Dink posts only when something happens, plus LOGIN and LOGOUT through its metadata webhook (which `/dink/config` sets), so a crash reads as offline after an hour. `world` is the one from the latest LOGIN, or null. Alts count for their main.
- `activities` are the busiest first, at most two: `kind` `source` (kills of a boss or loot from one source, `label` as Dink names it; a kill and its loot count once) or `clue` (caskets, `label` the tier). Empty when the player did nothing in the window; then `last` is their latest activity however old (`count` 1), or null if they never posted.
- `helps` lists the team's open tasks the activity moves, most specific first: fewest places to work on it, then closest to done, then pool order. Places come from the task's sources and bosses, plus `config/item-sources.json` (written from the wiki by `scripts/item-sources.mjs`) for items that count from any source. Tasks open to any source at all ("any drop worth 1m") are never listed.
- `credits` are the player's latest drops that moved a task, newest first, at most three; `amount` is how far the task moved.

### `GET /hours`

Hours each player and team played during the game. Public. Cached for a minute; poll it.

```json
{ "since": "...", "until": "...", "teams": [{ "id": 0, "name": "Red", "seconds": 5400,
  "players": [{ "name": "Lynx Titan", "seconds": 5400 }] }] }
```

- `since` is the start and `until` the end, or now while the game runs; both null during setup, when every count is 0.
- A session runs from a Dink LOGIN, or the first post without one, to the LOGOUT. A session with no LOGOUT (closed with X, or a crash) ends 10 minutes after its last post, or at the next LOGIN if sooner. One still open counts up to 10 minutes after its last post; the next post or LOGOUT fills in the gap. A silence of more than 6 hours, when the game logs everyone out, is never counted.
- A player's time joins their main and alts, counting time on two at once only once. `seconds` on a team sums its players. Players come most first. Only accounts whose Dink posts here count.

### `GET /stream`

Server-sent events. One `update` per journal entry, with the entry's `seq` as the SSE id:

```
event: update
id: 43
data: {"seq":43,"at":"...","events":[{"type":"shot_fired", ...}],"state":{...},"tasks":{"0":[...]}}
```

A live update carries what it changed, so a client applies it instead of refetching:

- `state` is `GET /state` as of this update (its `seq` is the update's).
- `tasks` holds, by team id, the rows of that team's task list (shaped as in `/teams/{id}/tasks`) that changed with this update. Teams with no change are left out, so `{}` means no task moved. A row whose `id` the client doesn't have yet (the start reveals the secret tasks) means: reload that team's list.
- Updates replayed after a reconnect have `state` and `tasks` null: refetch `/state` and the task lists the events touch, as the event table below says.

Each accepted Dink post from an account on a team also arrives as `event: feed`, without an id, its `data` one `/feed` item, sent after the update the post caused. A client that reconnects reloads `/feed` instead of expecting missed ones.

`EventSource` resends `Last-Event-ID` on reconnect, and the server replays every update after it, so nothing is missed. A client that reconnects with a new `EventSource` cannot set that header and passes `?lastEventId=43` instead. Updates may repeat across a reconnect; ignore any `seq` you have already applied. After an admin revert the server sends `event: resync`: refetch `/state` (and `/team/me`).

The server never waits for a slow client: one that falls 200 messages behind is disconnected, and catches up when it reconnects.

Event types:

| `type` | Fields | Notes |
|---|---|---|
| `roster_changed` | `team` | Names or members changed. Refetch `/state`. |
| `rules_changed` | | The bullet cap changed. Refetch `/state`. |
| `team_updated` | `team` | That team's ships, progress or bullets changed. Refetch `/state`, its tasks, and `/team/me` if it is your team. |
| `game_started` | `at` | |
| `task_completed` | `team`, `task`, `name`, `by`, `at` | Comes with that team's `team_updated`. |
| `shot_fired` | `attacker`, `target`, `coord`, `result`, `ship`, `cells`, `seed`, `at` | `ship` and `cells` only on `sunk`. |
| `game_finished` | `winner`, `reason`, `at` | |
| `port_sarim` | `entry` | A new `ledger` line, shaped as in `/state`. Comes with `team_updated` for each team it changed. |

## Team

Every call takes `X-Team-Code`. One code per team: captains use it to place ships during setup, then share it with the team. Once the game runs, the code can only fire.

### `GET /team/me`

The login check, and everything only this team may see. Until the game starts `tasks` is a preview: tasks marked `secret` in `challenges.json` are left out (clue tasks, and tasks paid out by opening a stored reward, which teams could stack up beforehand). `game_started` brings the rest.

```json
{
  "seq": 42, "team": 0, "name": "Red", "phase": "running",
  "canPlaceShips": false, "canFire": true,
  "bullets": 2, "bulletsEarned": 5, "gold": 42,
  "ships": [{ "key": "carrier_1", "name": "Carrier", "length": 5, "image": "carrier-1.png", "shape": ["#####"],
              "at": "A9", "rotation": 0, "cells": ["A9", "B9", "C9", "D9", "E9"], "hits": ["B9"], "sunk": false }],
  "decoys": [{ "coord": "F9", "hit": false, "revealed": false }],
  "shotsFired": [{ "coord": "C4", "result": "miss", "ship": null, "at": "...", "seed": 99 }],
  "tasks": [{ "id": "malediction-ward", "name": "Malediction ward", "description": "...", "riddles": [], "category": "Wilderness",
              "icon": "https://oldschool.runescape.wiki/images/Malediction_shard_2.png", "tags": [],
              "target": 3, "done": 1, "counts": { "Malediction shard 1": 1, "Malediction shard 2": 0, "Malediction shard 3": 0 },
              "parts": [{ "name": "Malediction shard 1", "kind": "item", "sources": ["Chaos Fanatic"], "count": 1 }, "..."],
              "crew": [{ "name": "Alice", "total": 1, "counts": { "Malediction shard 1": 1 }, "share": 0.3333 }],
              "completed": false, "completedBy": null, "completedAt": null, "sabotaged": false }]
}
```

- An unplaced ship has `at`, `rotation` and `cells` null.
- `decoys` are private to the team: `hit` once the enemy fired at one, `revealed` once everyone can see it was a decoy.
- `tasks` lists every task, completed or not. `riddles` are a cryptic clue task's riddles, one per casket, kept apart from `description` (the steps); empty for other tasks. `category` groups the task list ("Bosses", "Raids", "Slayer" and so on), or is null. `icon` is an image URL (the OSRS wiki's) or null. `counts` is progress per key (item, boss, or part of a compound task), so the site can show what is still missing. `parts` lists everything that would move the task, including what hasn't dropped yet: `kind` is `item`, `boss`, `monster` (slayer task), `pet` (on a pet task, or a boss's pet that counts as one of its uniques), `combat_achievement`, `part` (of a compound task, which needs every part) or `option` (of an alternatives task, which any one option finishes; its `target` is 1 and `done` stays 0 until then); `sources` is null when any source counts. `need` is how many of that part the task wants on its own ("each of the three shards"), or null when any mix counts towards `target` ("any 5 uniques", repeats included). `icon` is an image URL on the parts and options of compound tasks, else null, and `items` lists the items (and pets) such a part takes, when it takes items: the site finds item and pet images by name. It's empty for open-ended tasks, such as any drop worth X. `crew` is what each member added, most first (ties in the order they first helped), alts counted for their main: `counts` is keyed by the finest thing each drop matched, the item even inside a compound task's part (`"Ancient relic"`, not `"Ancient artefacts"`), else the boss, pet or part name, or `"value"`/`"clue"` for open-ended tasks; `total` sums them. `share` is how much of the task the member's drops did, from 0 to 1: every part of a compound task, and every listed key of an "each" task, weighs the same however many it needs (3 Hallowfell count as much as 15,000 Granite dust), except that a part with a `weight` in `challenges.json` counts as that much and the rest split what's left (the casket of a casket-and-kills clue task is 0.05, its kills 0.95), anything past what a part needs gains nothing, and on an alternatives task only the option that finished it counts (the closest one while none has). Drops credit their member's share; a hand completion credits none. Only drops Dink sent count: a task an admin ticked off shows its `completedBy` with an empty `crew`. Rebuilt from the journal, so it covers the whole game. `sabotaged` is true when the enemy doubled the task: `target` and every `need` are already doubled, while `description` still names the usual counts.

### `PUT /team/ships/{key}`

```json
{ "at": "A9", "rotation": 90 }
```

`at` is the top-left corner of the ship's footprint, which can be a gap (a plus has no cell there). `rotation` turns the ship's `shape` 0, 90, 180 or 270 degrees clockwise; anything else, or none, is refused. A straight ship at 0 runs right from `at` and at 90 runs down. Placing a ship that is already placed moves it. Ships may touch but not overlap, and every cell must be on the board. Setup only.

### `DELETE /team/ships/{key}`

Setup only.

### `POST /team/fire`

```json
{ "coord": "C4" }
```

Spends one bullet. The result arrives as a `shot_fired` event and in `/state`. Refused without a bullet, off the board, at a cell this team already fired at, or at a shielded cell (no bullet is spent). Under frozen powder the shot may misfire instead: the bullet is gone, no `shot_fired` follows, and the cell stays open. Frozen powder is checked first. A snow-blind shot that goes off lands on a random open cell instead of `coord` (`snow_blind` in the ledger, then a `shot_fired` for the cell it hit). Any shot may find gold (`salvage` in the ledger).

### `POST /team/shop/{item}`

```json
{ "target": "C4" }
```

Buys `item` at Port Sarim and uses it at once. `target` is needed only by items whose `target` isn't `none`, and `category` (a task category, any case) only by a whiteout; send no body, or `{}`, for the rest. A whiteout is refused when the enemy has no open task in the category or it's already whited out. Running only. Refused when the item isn't sold, the team has bought all its stock, the team lacks the gold (or, for a barrage, a bullet), or the target doesn't suit the item. A refusal costs nothing. The outcome arrives as a `port_sarim` event and in `/state`'s `ledger`; a barrage's shots also arrive as `shot_fired`, all in one update. They all carry the time of the purchase, and a team's single shots never share a time, so clients play shots from one team with the same `at` as one barrage.

## Admin

Every call takes `X-Admin-Code`.

### `POST /admin/action`

One action per call, picked by `type`. The answer is `{"seq": 17, "code": null}`. `code` is set only by `create_team` and `reset_team_code`, and that is the only time the new code is shown.

| `type` | Fields | When |
|---|---|---|
| `create_team` | `name` | Setup. At most two teams. |
| `rename_team` | `team`, `name` | Any time. |
| `reset_team_code` | `team` | Any time. The old code stops working. |
| `add_member` | `team`, `name` | Any time. |
| `remove_member` | `team`, `name` | Any time. |
| `rename_member` | `team`, `member`, `name` | Any time. `member` becomes `name`, and their task credit moves along. An account that differs from `name` only in capitals takes its spelling. Refused when someone else has the name. |
| `add_account` | `team`, `member`, `rsn` | Any time. Mains and alts. An RSN can belong to one member only, across both teams. |
| `remove_account` | `team`, `rsn` | Any time. |
| `place_ship` | `team`, `ship`, `at`, `rotation` | Setup. |
| `remove_ship` | `team`, `ship` | Setup. |
| `start_game` | | Setup, with both teams and both fleets complete. |
| `end_game` | | Running. Scores the game as if the end time had passed. |
| `complete_task` | `team`, `task`, `member` (optional) | Running. The fallback for anything Dink misses. Gives the bullet, if `bulletCap` leaves room for it. |
| `add_progress` | `team`, `task`, `key`, `amount`, `member` (optional) | Running. Adds a drop Dink missed to a task that needs several: `amount` (at least 1) under `key`, one of the task's `parts` names (an item, boss or part; ignored for an open-ended task with no parts). A key that already has all it needs is refused. Completes the task, with its bullet, once it reaches its target. |
| `adjust_gold` | `team`, `amount` | Running. Negative takes gold; a team can't go below 0. Logged as `admin_gold`. |
| `give_item` | `team`, `item`, `target` (for items that aim), `category` (for a whiteout) | Running. The team uses the item free: no gold, no stock. Logged as `bought` with `gold` 0. A barrage still needs a bullet. |
| `reset_shop` | `team`, `what` | Running. `what` is `shields`, `decoys` (those not yet hit), `frozen_powder` (on this team's cannon), `snow_blind` (on this team's gunners), `plunder` (waiting for this team's next bullet), `double_down`, `whiteout`, `sabotage` (on this team's tasks) or `lifeboat` (one still waiting for a wreck). Lifting a sabotage puts the usual targets back, and a task that already has enough completes at once. Logged as `admin_cleared` with the `item`. |

### `POST /admin/revert/{seq}`

Removes one journal entry and replays the rest. Entries that no longer apply are removed too (a shot fired with a bullet that only the reverted entry gave). The bullet cap's own entry is refused. Answers `{"reverted": [seq, ...]}` and sends `resync` on the stream.

### `GET /admin/overview`

`state` (the public view), `tasks` (every task's `id` and `name`, for `complete_task`), `teams` with members, accounts, Dink posts per member, the whole fleet as the team sees it (`ships`, shaped like `/team/me`), bullets and the ids of tasks completed, `unknownAccounts` (RSNs Dink posted for that nobody registered), and the last 50 `journal` entries for picking one to revert.

## Dink

### `POST /dink?token=...`

The webhook. Takes Dink's multipart body (`payload_json`) or plain JSON. The post is stored before the 200 and processed afterwards. Posts before the start are stored but count for nothing.

### `GET /dink/config`

The settings players paste into Dink's "Dynamic Config URL", with the webhook (and token) pointing back at this server. The metadata webhook (LOGIN and LOGOUT, for `/crew`) points there too. It sends every agility lap (`killCountIntervalLaps` 1) for the lap tasks.
