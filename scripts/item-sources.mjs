// Writes config/item-sources.json: where each task item that counts "from any source", and each pet, drops,
// according to the OSRS wiki's drop tables. The crew page uses it to tell which tasks a player's current activity
// helps (killing the Abyssal Sire helps "Unsired"). Scoring never reads it.
//
// Re-run whenever challenges.json gains such an item: node scripts/item-sources.mjs

import { readFile, writeFile } from 'node:fs/promises'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const UA = 'battleships-item-sources/1.0'
const API = 'https://oldschool.runescape.wiki/api.php'

// Wiki drop-table pages whose name differs from the loot source (or boss) Dink reports. A monster's wiki
// disambiguation ("Skeleton (Barrows)") needs none: the server also tries the name without it.
const ALIASES = {
    'Rewards Chest (Fortis Colosseum)': ['Fortis Colosseum'],
    'Ancient chest': ['Chambers of Xeric'],
    'Monumental chest': ['Theatre of Blood'],
    'Chest (Tombs of Amascut)': ['Tombs of Amascut'],
    'Chest (The Fractured Archive)': ['Fractured Archive'],
    'Chest (Barrows)': ['Barrows'],
    'Reward Chest (The Gauntlet)': ['The Gauntlet', 'Corrupted Gauntlet', 'Corrupted Hunllef'],
    'Reward Cart': ['Wintertodt', 'Supply crate (Wintertodt)'],
    'Reward pool': ['Tempoross', 'Reward pool (Tempoross)'],
}

function wanted(cfg) {
    const items = new Set()
    const walk = (c) => {
        if (c.parts) return c.parts.forEach((p) => walk(p.criterion))
        if (c.kind === 'loot' && c.filter.by === 'items')
            for (const i of c.filter.items) if (!Array.isArray(i.sources)) items.add(i.name)
        for (const p of c.pets ?? []) items.add(p)
    }
    for (const t of cfg.challenges) walk(t.criterion)
    return [...items].sort()
}

async function sources(item) {
    const name = item.replace(/'/g, "\\'")
    const query = `bucket('dropsline').select('page_name','drop_json').where('item_name','${name}').limit(500).run()`
    const res = await fetch(`${API}?${new URLSearchParams({ action: 'bucket', format: 'json', query })}`, {
        headers: { 'User-Agent': UA },
    })
    const json = await res.json()
    if (json.error) throw new Error(`${item}: ${JSON.stringify(json.error)}`)
    const out = new Set()
    for (const row of json.bucket ?? []) {
        let drop = {}
        try {
            drop = JSON.parse(row.drop_json)
        } catch {}
        // "Rewards Chest (Fortis Colosseum)#Wave 7" is one wave of one chest.
        const page = String(drop['Dropped from'] ?? row.page_name).split('#')[0].trim()
        for (const s of ALIASES[page] ?? [page]) out.add(s)
    }
    return [...out].sort()
}

const cfg = JSON.parse(await readFile(path.join(root, 'config', 'challenges.json'), 'utf8'))
const result = {}
const missing = []
for (const item of wanted(cfg)) {
    const found = await sources(item)
    if (found.length) result[item] = found
    else missing.push(item)
    await new Promise((r) => setTimeout(r, 200))
}
await writeFile(path.join(root, 'config', 'item-sources.json'), JSON.stringify(result, null, 2) + '\n')
console.log(`${Object.keys(result).length} items with sources`)
if (missing.length) console.log(`no wiki drop source (${missing.length}): ${missing.join(', ')}`)
