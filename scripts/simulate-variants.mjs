// Fills the running dev game with one of every UI state, so the designs can be checked:
// every Dink feed row kind, every task reward text (+1, +2, plundered, "+1, 1 plundered", no credit),
// tasks part-way and nearly done, whited out and sabotaged, and every Port Sarim item on the board
// (sonar, shield, decoy hit and unhit, barrage, lifeboat, frozen powder, snow blind) plus miss/hit/sunk.
//
// Needs the backend running with the dev profile (team codes red/blue, admin code admin), on top of the
// DevSeed game. Usage: node scripts/simulate-variants.mjs [http://localhost:8080]
// A second run mostly gets refusals (tasks already done, stock used up): delete data/dev.db and restart first.

const API = process.argv[2] ?? 'http://localhost:8080'
const RED = 0
const BLUE = 1
const CODES = ['red', 'blue']

async function call(label, path, { body, headers = {}, method = 'POST' } = {}) {
    const res = await fetch(API + path, {
        method,
        headers: { 'Content-Type': 'application/json', ...headers },
        body: body === undefined ? undefined : JSON.stringify(body),
    })
    const text = await res.text()
    console.log(`${res.ok ? 'ok  ' : 'FAIL'} ${label}${res.ok ? '' : `: ${res.status} ${text}`}`)
    return res.ok
}

const admin = (label, body) => call(label, '/admin/action', { body, headers: { 'X-Admin-Code': 'admin' } })
const complete = (team, task, member) => admin(`team ${team} completes ${task}`, { type: 'complete_task', team, task, member })
const give = (team, item, target, category) =>
    admin(`team ${team} uses ${item}${target ? ' on ' + target : ''}`, { type: 'give_item', team, item, target, category })
const fire = (team, coord) =>
    call(`team ${team} fires at ${coord}`, '/team/fire', { body: { coord }, headers: { 'X-Team-Code': CODES[team] } })

// Dink posts, as the plugin sends them.
const dink = (rsn, type, extra) => call(`dink ${type} from ${rsn}`, '/dink', { body: { type, playerName: rsn, extra } })
const items = (...list) => list.map(([name, quantity = 1, priceEach = 1_500_000]) => ({ name, quantity, priceEach }))
const loot = (rsn, source, ...list) => dink(rsn, 'LOOT', { source, category: 'NPC', items: items(...list) })

console.log('--- Feed: every kind of Dink row')
await loot('Zezima', 'Kalphite Queen', ['Kq head'])
await loot('Woox', 'Chambers of Xeric', ['Dexterous prayer scroll'], ['Pure essence', 500, 4])
await loot('Lynx Titan', 'Vorkath', ['Dragon bones', 2, 3000], ['Blue dragonhide', 30, 2000], ['Rune kiteshield', 1, 32000], ['Wrath rune', 45, 400], ['Dragonbone necklace'])
await dink('B0aty', 'CLUE', { clueType: 'Master', numberCompleted: 41, items: items(['Coins', 812_000, 1]) })
await dink('Red Captain', 'CLUE', { clueType: 'Beginner', numberCompleted: 3, items: [] })
await dink('Woox', 'KILL_COUNT', { boss: 'Zulrah', count: 1500, time: 'PT58S' })
await dink('Zezima', 'KILL_COUNT', { boss: 'The Nightmare', count: 210, time: 'PT4M12S' })
await dink('Blue Captain', 'KILL_COUNT', { boss: 'Ardougne Rooftop', count: 200, gameMessage: 'Your Ardougne Rooftop lap count is: 200.' })
await dink('Lynx Titan', 'SLAYER', { slayerTask: 'Gargoyles', slayerCompleted: '418' })
await dink('Woox', 'PET', { petName: 'Vorki', duplicate: false })
await dink('Red Captain', 'COMBAT_ACHIEVEMENT', { tier: 'ELITE', task: 'Fragment of Seren Speed-Trialist' })
await dink('Zezima', 'DEATH', { killerName: 'Vorkath', isPvp: false })
await dink('B0aty', 'DEATH', { killerName: 'Pker123', isPvp: true })
await dink('Blue Captain', 'DEATH', {})

console.log('--- Tasks part-way: 4/5 (nearly done), 3/10, 1 of a compound, 3/4')
await loot('Lynx Titan', 'Vorkath', ["Vorkath's head"])
await loot('Lynx Titan', 'Vorkath', ["Vorkath's head"])
await loot('Zezima', 'Vorkath', ["Vorkath's head"])
await loot('Red Captain', 'Barrows', ["Guthan's helm"], ["Karil's crossbow"], ["Ahrim's robetop"])
await loot('Zezima', 'Tormented Demon', ['Tormented synapse'])
await loot('Woox', 'Abyssal Sire', ['Unsired'])
await loot('Woox', 'Abyssal Sire', ['Unsired'])
await loot('B0aty', 'Abyssal Sire', ['Unsired'])

console.log('--- Task rewards: +1, no credit, +2, plundered, +1 bullet 1 plundered')
await complete(RED, 'sunfire-armour', 'Zezima') // +1 bullet
await complete(RED, 'toa-unique', null) // +1 bullet, nobody credited
await give(RED, 'double_down')
await complete(RED, 'cox-unique', 'Lynx Titan') // +2 bullets
await give(BLUE, 'plunder')
await complete(RED, 'nex-unique', 'Red Captain') // plundered
await give(RED, 'double_down')
await give(BLUE, 'plunder')
await complete(RED, 'skotizo-unique', 'Zezima') // +1 bullet, 1 plundered
for (const [task, by] of [['sunfire-armour', 'Woox'], ['toa-unique', 'B0aty'], ['doom-unique', 'Blue Captain'], ['zalcano-unique', 'Woox']])
    await complete(BLUE, task, by)

console.log("--- Board: Red's shots at Blue (miss, hit, sunk + lifeboat, sonar, barrage)")
await give(BLUE, 'lifeboat')
await fire(RED, 'A10') // miss
await fire(RED, 'I1') // hit (destroyer I1-I3)
await fire(RED, 'B10') // sinks dingy_2, Blue's lifeboat escapes
await give(RED, 'sonar', 'G7')
await give(RED, 'barrage', 'H8') // H7 hits speedboat_2

console.log("--- Board: Blue's shots at Red (hit, miss, decoy), shield, decoys, sonar")
await give(RED, 'shield', 'D7')
await give(RED, 'decoy', 'F2')
await give(BLUE, 'decoy', 'J9')
await fire(BLUE, 'J3') // hit (battleship J3 down)
await fire(BLUE, 'B5') // miss
await fire(BLUE, 'F2') // the decoy: shows as hit
await give(BLUE, 'sonar', 'H2')

console.log('--- Frozen powder and snow blind')
await give(BLUE, 'frozen_powder')
await fire(RED, 'J1') // may misfire
await fire(RED, 'F10') // may misfire
await give(RED, 'snow_blind')
await fire(BLUE, 'A2') // lands on a random cell

console.log("--- Red's tasks: whited out and sabotaged")
await give(BLUE, 'whiteout', null, 'Slayer')
await give(BLUE, 'sabotage')

console.log('Done. Log in as red (or blue) to see the team view; admin code is admin.')
