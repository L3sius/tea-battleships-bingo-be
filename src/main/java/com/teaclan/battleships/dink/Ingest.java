package com.teaclan.battleships.dink;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * The filter between a stored Dink payload and the game: seasonal worlds, PvP loot, excluded sources and re-sent raid
 * loot are ignored with a reason.
 */
public final class Ingest {
	/**
	 * Raid loot already accepted for this account and source since {@code since}, as fingerprints. Backed by the
	 * observations table, so dedup survives a restart and compares against every drop in the window, not only the
	 * latest (both were weak spots in Tweetea's in-memory version).
	 */
	public interface RecentLoot {
		List<String> fingerprints(String rsn, String source, Instant since);
	}

	public sealed interface Verdict {
	}

	public record Observe(String rsn, Observation observation) implements Verdict {
	}

	public record Ignore(String reason) implements Verdict {
	}

	/**
	 * A pet Dink couldn't name: none of the messages it names pets from showed up (often the in-game collection log
	 * notification is off). It can't count, but it's kept apart from other unused posts so it can be credited by hand.
	 */
	public static final String NAMELESS_PET = "pet without a name";

	private final IngestConfig cfg;

	public Ingest(IngestConfig cfg) {
		this.cfg = cfg;
	}

	public Verdict accept(Payload p, Instant at, RecentLoot recent) {
		if (p.seasonalWorld()) {
			return new Ignore("seasonal world");
		}
		if (cfg.excludePvpLoot() && p.isPvpLoot()) {
			return new Ignore("loot from a player");
		}
		Observation obs;
		try {
			obs = p.observation();
		} catch (IllegalArgumentException e) {
			return new Ignore(e.getMessage());
		}
		if (obs == null) {
			return new Ignore("PET".equals(p.type()) ? NAMELESS_PET : "unused notification type");
		}
		String source = obs.lootSource();
		if (source != null) {
			if (excluded(source)) {
				return new Ignore("excluded source");
			}
			if (isDedupSource(source)) {
				Instant since = at.minus(Duration.ofMinutes(cfg.dedupMinutes()));
				if (recent.fingerprints(p.playerName(), source, since).contains(fingerprint(obs))) {
					return new Ignore("duplicate raid loot");
				}
			}
		}
		return new Observe(p.playerName(), obs);
	}

	public boolean excluded(String source) {
		String s = Names.norm(source);
		return cfg.excludedSources().stream().anyMatch(x -> Names.norm(x).equals(s))
				|| cfg.excludedPrefixes().stream().anyMatch(x -> s.startsWith(Names.norm(x)));
	}

	private boolean isDedupSource(String source) {
		return cfg.dedupSources().stream().anyMatch(s -> Names.same(s, source));
	}

	/** An order-independent description of a loot drop; empty for anything else. */
	public static String fingerprint(Observation obs) {
		if (!(obs instanceof Observation.Loot(var source, var items))) {
			return "";
		}
		return String.join(",", items.stream().map(d -> Names.norm(d.name()) + "x" + d.quantity()).sorted().toList());
	}
}
