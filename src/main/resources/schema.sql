-- Times are epoch milliseconds, so range queries compare numbers rather than ISO strings.

-- Raw Dink payloads, stored before the webhook is acknowledged. `verdict` stays null until processed.
CREATE TABLE IF NOT EXISTS inbox (
    id INTEGER PRIMARY KEY,
    received_at INTEGER NOT NULL,
    body TEXT NOT NULL,
    verdict TEXT
);
CREATE INDEX IF NOT EXISTS inbox_pending ON inbox (id) WHERE verdict IS NULL;

-- Every accepted command with its time; replaying the live rows rebuilds the game.
CREATE TABLE IF NOT EXISTS journal (
    seq INTEGER PRIMARY KEY,
    at INTEGER NOT NULL,
    command TEXT NOT NULL,
    events TEXT NOT NULL,
    reverted INTEGER NOT NULL DEFAULT 0
);

-- Accepted observations, for raid dedup, disputes and stats.
CREATE TABLE IF NOT EXISTS observations (
    id INTEGER PRIMARY KEY,
    inbox_id INTEGER NOT NULL REFERENCES inbox (id),
    at INTEGER NOT NULL,
    rsn TEXT NOT NULL,
    rsn_key TEXT NOT NULL,
    team INTEGER,
    kind TEXT NOT NULL,
    source_key TEXT,
    fingerprint TEXT NOT NULL,
    observation TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS observations_dedup ON observations (rsn_key, source_key, at);

-- The crew page reads the last half hour of every account.
CREATE INDEX IF NOT EXISTS observations_at ON observations (at);

-- Each account's latest Dink activity, keyed by normalised RSN, updated as posts arrive, so startup needn't scan
-- every inbox body for it. Filled from the inbox once when it starts empty.
CREATE TABLE IF NOT EXISTS presence (
    rsn_key TEXT PRIMARY KEY,
    last_post INTEGER,
    last_login INTEGER,
    last_logout INTEGER,
    world INTEGER
);

-- Each account's Dink post count and latest post of any kind, for the admin overview, kept current as posts arrive:
-- counting them from the inbox took seconds, and the admin page asks often. Filled from the inbox once when it
-- starts empty. `rsn` is the spelling of the latest post.
CREATE TABLE IF NOT EXISTS dink_accounts (
    rsn_key TEXT PRIMARY KEY,
    rsn TEXT NOT NULL,
    last_post INTEGER NOT NULL,
    posts INTEGER NOT NULL
);
