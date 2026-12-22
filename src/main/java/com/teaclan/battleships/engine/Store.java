package com.teaclan.battleships.engine;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import com.teaclan.battleships.crew.Presence;
import com.teaclan.battleships.dink.Ingest;
import com.teaclan.battleships.dink.Names;
import com.teaclan.battleships.dink.Observation;

/** SQLite persistence: the Dink inbox, the command journal and accepted observations. */
@Repository
public class Store implements Ingest.RecentLoot {
	public record JournalRow(long seq, Instant at, String command, String events) {
	}

	public record InboxRow(long id, Instant receivedAt, String body) {
	}

	/** An account Dink has posted for, so the admin can see whose plugin is connected. */
	public record DinkAccount(String rsn, Instant lastPost, long posts) {
	}

	private final JdbcClient db;

	public Store(JdbcClient db) {
		this.db = db;
	}

	public long insertInbox(Instant at, String body) {
		KeyHolder key = new GeneratedKeyHolder();
		db.sql("INSERT INTO inbox (received_at, body) VALUES (?, ?)")
				.params(at.toEpochMilli(), body)
				.update(key);
		return key.getKey().longValue();
	}

	public List<InboxRow> pendingInbox() {
		return db.sql("SELECT id, received_at, body FROM inbox WHERE verdict IS NULL ORDER BY id")
				.query((rs, i) -> new InboxRow(rs.getLong(1), Instant.ofEpochMilli(rs.getLong(2)), rs.getString(3)))
				.list();
	}

	public void setVerdict(long id, String verdict) {
		db.sql("UPDATE inbox SET verdict = ? WHERE id = ?").params(verdict, id).update();
	}

	public long append(Instant at, String command, String events) {
		KeyHolder key = new GeneratedKeyHolder();
		db.sql("INSERT INTO journal (at, command, events) VALUES (?, ?, ?)")
				.params(at.toEpochMilli(), command, events)
				.update(key);
		return key.getKey().longValue();
	}

	/** Live journal rows after {@code seq}, oldest first. */
	public List<JournalRow> journalAfter(long seq) {
		return db.sql("SELECT seq, at, command, events FROM journal WHERE seq > ? AND reverted = 0 ORDER BY seq")
				.param(seq)
				.query((rs, i) -> new JournalRow(rs.getLong(1), Instant.ofEpochMilli(rs.getLong(2)), rs.getString(3),
						rs.getString(4)))
				.list();
	}

	/** The newest live journal rows, newest first, for the admin's revert list. */
	public List<JournalRow> journalTail(int limit) {
		return db.sql("SELECT seq, at, command, events FROM journal WHERE reverted = 0 ORDER BY seq DESC LIMIT ?")
				.param(limit)
				.query((rs, i) -> new JournalRow(rs.getLong(1), Instant.ofEpochMilli(rs.getLong(2)), rs.getString(3),
						rs.getString(4)))
				.list();
	}

	public Optional<JournalRow> liveJournalRow(long seq) {
		return db.sql("SELECT seq, at, command, events FROM journal WHERE seq = ? AND reverted = 0")
				.param(seq)
				.query((rs, i) -> new JournalRow(rs.getLong(1), Instant.ofEpochMilli(rs.getLong(2)), rs.getString(3),
						rs.getString(4)))
				.optional();
	}

	public long lastSeq() {
		return db.sql("SELECT COALESCE(MAX(seq), 0) FROM journal").query(Long.class).single();
	}

	public void markReverted(long seq) {
		db.sql("UPDATE journal SET reverted = 1 WHERE seq = ?").param(seq).update();
	}

	public void setEvents(long seq, String events) {
		db.sql("UPDATE journal SET events = ? WHERE seq = ?").params(events, seq).update();
	}

	/** Stores an accepted Dink event; returns its id, which is also its {@code /feed} id. */
	public long insertObservation(long inboxId, Instant at, String rsn, Integer team, Observation obs, String json) {
		String kind = switch (obs) {
			case Observation.Loot o -> "loot";
			case Observation.Clue o -> "clue";
			case Observation.KillCount o -> "kill_count";
			case Observation.Slayer o -> "slayer";
			case Observation.Pet o -> "pet";
			case Observation.CombatAchievement o -> "combat_achievement";
			case Observation.Death o -> "death";
		};
		String source = obs.lootSource();
		return db.sql("""
				INSERT INTO observations (inbox_id, at, rsn, rsn_key, team, kind, source_key, fingerprint, observation)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id""")
				.params(inboxId, at.toEpochMilli(), rsn, Names.norm(rsn), team, kind,
						source == null ? null : Names.norm(source), Ingest.fingerprint(obs), json)
				.query(Long.class)
				.single();
	}

	@Override
	public List<String> fingerprints(String rsn, String source, Instant since) {
		return db.sql("SELECT fingerprint FROM observations WHERE rsn_key = ? AND source_key = ? AND at >= ?")
				.params(Names.norm(rsn), Names.norm(source), since.toEpochMilli())
				.query(String.class)
				.list();
	}

	/** One accepted Dink event. {@code verdict} is "progress" when it moved one of the team's tasks. */
	public record ObservationRow(long id, Instant at, int team, String rsn, String observation, String verdict) {
		public ObservationRow withVerdict(String verdict) {
			return new ObservationRow(id, at, team, rsn, observation, verdict);
		}
	}

	/**
	 * Accepted Dink events of accounts on a team, newest first. {@code team} null means every team; {@code countedOnly}
	 * keeps just the ones that moved a task. {@code before} pages back: only ids below it. Posts from accounts nobody
	 * registered are stored without a team and left out (they used to show as the first team's).
	 */
	public List<ObservationRow> observations(Integer team, boolean countedOnly, String kind, Long before, int limit) {
		return db.sql("""
				SELECT o.id, o.at, o.team, o.rsn, o.observation, i.verdict FROM observations o
				JOIN inbox i ON i.id = o.inbox_id
				WHERE o.team IS NOT NULL AND (:team IS NULL OR o.team = :team) AND (:counted = 0 OR i.verdict = 'progress')
				  AND (:kind IS NULL OR json_extract(o.observation, '$.kind') = :kind)
				  AND (:before IS NULL OR o.id < :before)
				ORDER BY o.id DESC LIMIT :limit""")
				.param("team", team).param("counted", countedOnly ? 1 : 0).param("kind", kind).param("before", before)
				.param("limit", limit)
				.query((rs, i) -> new ObservationRow(rs.getLong(1), Instant.ofEpochMilli(rs.getLong(2)), rs.getInt(3),
						rs.getString(4), rs.getString(5), rs.getString(6)))
				.list();
	}

	/**
	 * Every account's presence, keyed by normalised RSN, for {@code PresenceTracker} to start from. The first start
	 * after the table was added fills it from the inbox, the slow way; after that each post keeps it current.
	 */
	public Map<String, Presence> presence() {
		boolean empty = db.sql("SELECT NOT EXISTS (SELECT 1 FROM presence)").query(Boolean.class).single();
		if (empty) {
			presenceFromInbox().forEach((rsn, p) -> upsertPresence(Names.norm(rsn), p));
		}
		Map<String, Presence> out = new HashMap<>();
		db.sql("SELECT rsn_key, last_post, last_login, last_logout, world FROM presence").query(rs -> {
			Object world = rs.getObject(5);
			out.put(rs.getString(1), new Presence(instant(rs, 2), instant(rs, 3), instant(rs, 4),
					world instanceof Number n ? n.intValue() : null));
		});
		return out;
	}

	/**
	 * Merges {@code p} into the account's row: each time keeps the later of the two, and the world goes with the later
	 * LOGIN. SQLite evaluates every SET expression against the row as it was.
	 */
	public void upsertPresence(String rsnKey, Presence p) {
		db.sql("""
				INSERT INTO presence (rsn_key, last_post, last_login, last_logout, world) VALUES (?, ?, ?, ?, ?)
				ON CONFLICT (rsn_key) DO UPDATE SET
				    last_post = COALESCE(MAX(last_post, excluded.last_post), last_post, excluded.last_post),
				    last_login = COALESCE(MAX(last_login, excluded.last_login), last_login, excluded.last_login),
				    last_logout = COALESCE(MAX(last_logout, excluded.last_logout), last_logout, excluded.last_logout),
				    world = CASE WHEN excluded.world IS NOT NULL AND excluded.last_login IS NOT NULL
				                      AND (last_login IS NULL OR excluded.last_login >= last_login)
				                 THEN excluded.world ELSE world END""")
				.params(rsnKey, millis(p.lastPost()), millis(p.lastLogin()), millis(p.lastLogout()), p.world())
				.update();
	}

	private static Long millis(Instant at) {
		return at == null ? null : at.toEpochMilli();
	}

	/** Each RSN's presence worked out from every inbox body: slow, so only for filling the table. */
	private Map<String, Presence> presenceFromInbox() {
		Map<String, Presence> out = new HashMap<>();
		db.sql("""
				SELECT json_extract(body, '$.playerName') AS rsn,
				       MAX(CASE WHEN json_extract(body, '$.type') NOT IN ('LOGIN', 'LOGOUT') THEN received_at END),
				       MAX(CASE WHEN json_extract(body, '$.type') = 'LOGIN' THEN received_at END),
				       MAX(CASE WHEN json_extract(body, '$.type') = 'LOGOUT' THEN received_at END)
				FROM inbox WHERE json_valid(body) AND rsn IS NOT NULL GROUP BY rsn""")
				.query(rs -> {
					out.put(rs.getString(1), new Presence(instant(rs, 2), instant(rs, 3), instant(rs, 4), null));
				});
		// The world of each account's latest login: SQLite takes the other columns from the MAX row.
		db.sql("""
				SELECT json_extract(body, '$.playerName') AS rsn, MAX(received_at), json_extract(body, '$.extra.world')
				FROM inbox WHERE json_valid(body) AND json_extract(body, '$.type') = 'LOGIN' GROUP BY rsn""")
				.query(rs -> {
					Presence p = out.get(rs.getString(1));
					Object world = rs.getObject(3);
					if (p != null && world instanceof Number n) {
						out.put(rs.getString(1), new Presence(p.lastPost(), p.lastLogin(), p.lastLogout(), n.intValue()));
					}
				});
		return out;
	}

	private static Instant instant(ResultSet rs, int column) throws SQLException {
		long ms = rs.getLong(column);
		return rs.wasNull() ? null : Instant.ofEpochMilli(ms);
	}

	/** Accepted Dink events from {@code since} on, oldest first, with each account's key. */
	public record Recent(String rsn, Instant at, String observation) {
	}

	public List<Recent> observationsSince(Instant since) {
		return db.sql("SELECT rsn, at, observation FROM observations WHERE at >= ? ORDER BY at, id")
				.param(since.toEpochMilli())
				.query((rs, i) -> new Recent(rs.getString(1), Instant.ofEpochMilli(rs.getLong(2)), rs.getString(3)))
				.list();
	}

	/** Each account's latest accepted Dink event, however old, for players with nothing recent. */
	public List<Recent> latestObservations() {
		return db.sql("""
				SELECT rsn, at, observation FROM observations
				WHERE id IN (SELECT MAX(id) FROM observations GROUP BY rsn_key)""")
				.query((rs, i) -> new Recent(rs.getString(1), Instant.ofEpochMilli(rs.getLong(2)), rs.getString(3)))
				.list();
	}

	/** One Dink post's account, type (LOGIN, LOGOUT, LOOT…) and arrival, for working out play sessions. */
	public record Post(String rsn, String type, Instant at) {
	}

	/** Every Dink post that arrived from {@code since} on, oldest first, whatever it was and however it was judged. */
	public List<Post> postsSince(Instant since) {
		return db.sql("""
				SELECT json_extract(body, '$.playerName') AS rsn, json_extract(body, '$.type'), received_at FROM inbox
				WHERE received_at >= ? AND json_valid(body) AND rsn IS NOT NULL ORDER BY received_at, id""")
				.param(since.toEpochMilli())
				.query((rs, i) -> new Post(rs.getString(1), rs.getString(2), Instant.ofEpochMilli(rs.getLong(3))))
				.list();
	}

	/** Every account Dink has posted for, keyed by normalised RSN, latest post first. */
	public Map<String, DinkAccount> dinkAccounts() {
		Map<String, DinkAccount> out = new LinkedHashMap<>();
		db.sql("SELECT rsn_key, rsn, last_post, posts FROM dink_accounts ORDER BY last_post DESC").query(rs -> {
			out.put(rs.getString(1), new DinkAccount(rs.getString(2), Instant.ofEpochMilli(rs.getLong(3)), rs.getLong(4)));
		});
		return out;
	}

	/** Counts {@code posts} more Dink posts for an account, the latest at {@code at}, spelled {@code rsn}. */
	public void countDinkPosts(String rsn, Instant at, long posts) {
		db.sql("""
				INSERT INTO dink_accounts (rsn_key, rsn, last_post, posts) VALUES (?, ?, ?, ?)
				ON CONFLICT (rsn_key) DO UPDATE SET
				    rsn = CASE WHEN excluded.last_post >= last_post THEN excluded.rsn ELSE rsn END,
				    last_post = MAX(last_post, excluded.last_post),
				    posts = posts + excluded.posts""")
				.params(Names.norm(rsn), rsn, at.toEpochMilli(), posts)
				.update();
	}

	/**
	 * Fills the account counts from the inbox, the slow way, if the table is empty: the first start after it was
	 * added. After that each post keeps it current.
	 */
	public void fillDinkAccounts() {
		boolean empty = db.sql("SELECT NOT EXISTS (SELECT 1 FROM dink_accounts)").query(Boolean.class).single();
		if (!empty) {
			return;
		}
		db.sql("""
				SELECT json_extract(body, '$.playerName') AS rsn, MAX(received_at), COUNT(*) FROM inbox
				WHERE json_valid(body) AND rsn IS NOT NULL GROUP BY rsn ORDER BY MAX(received_at)""")
				.query((rs, i) -> new DinkAccount(rs.getString(1), Instant.ofEpochMilli(rs.getLong(2)), rs.getLong(3)))
				.list()
				// Oldest first, so where spellings differ the latest one's is kept.
				.forEach(a -> countDinkPosts(a.rsn(), a.lastPost(), a.posts()));
	}
}
