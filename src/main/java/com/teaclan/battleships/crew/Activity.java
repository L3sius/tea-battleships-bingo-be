package com.teaclan.battleships.crew;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.teaclan.battleships.challenge.ClueTier;
import com.teaclan.battleships.dink.Names;
import com.teaclan.battleships.dink.Observation;

/**
 * What a player has been doing lately, read off their Dink events: kills of one boss or loot from one source
 * ({@code kind} "source"), or caskets of one tier ({@code kind} "clue").
 *
 * @param label the source or boss as Dink names it, or the clue tier ("hard")
 * @param count kills, drops or caskets in the window
 */
public record Activity(String kind, String label, int count, Instant since, Instant at) {
	/** One accepted Dink event and when it came in. */
	public record Seen(Instant at, Observation observation) {
	}

	/**
	 * How far back from a player's latest event the lead activity is judged. The whole window would keep a boss they
	 * left twenty minutes ago on top of the one they moved to, just because it had more kills.
	 */
	static final Duration LEAD = Duration.ofMinutes(5);

	/**
	 * The player's activities in {@code recent}, at most {@code limit}: busiest in the {@link #LEAD} before their latest
	 * event first, then latest. A boss kill usually sends both a kill count and its loot, so the two count once:
	 * whichever is higher.
	 */
	public static List<Activity> of(List<Seen> recent, int limit) {
		Map<String, Tally> tallies = new LinkedHashMap<>();
		for (Seen s : recent) {
			switch (s.observation()) {
				case Observation.Loot(var source, var items) -> tally(tallies, "source", source, s.at()).drops.add(s.at());
				case Observation.KillCount(var boss, var seconds, var lap) ->
					tally(tallies, "source", boss, s.at()).kills.add(s.at());
				case Observation.Clue(var tier, var items, var region) ->
					tally(tallies, "clue", tier.name().toLowerCase(Locale.ROOT), s.at()).drops.add(s.at());
				// Slayer task ends, pets, combat achievements and deaths happen alongside an activity, not as one.
				default -> {
				}
			}
		}
		// Measured from the latest event rather than the clock, so an idle player still leads with what they did last.
		Instant cutoff = tallies.values().stream().map(t -> t.at).max(Comparator.naturalOrder())
				.map(latest -> latest.minus(LEAD)).orElse(Instant.MIN);
		return tallies.values().stream()
				.sorted(Comparator.comparingInt((Tally t) -> t.countSince(cutoff)).reversed()
						.thenComparing(t -> t.at, Comparator.reverseOrder()))
				.limit(limit)
				.map(Tally::activity)
				.toList();
	}

	private static Tally tally(Map<String, Tally> tallies, String kind, String label, Instant at) {
		// Dink's kill count says "Whisperer" where its loot says "The Whisperer": one activity.
		Tally t = tallies.computeIfAbsent(kind + ":" + Places.withoutThe(Names.norm(label)),
				k -> new Tally(kind, label, at));
		if (at.isBefore(t.since)) {
			t.since = at;
		}
		if (!at.isBefore(t.at)) {
			t.at = at;
			// The latest spelling, which is Dink's current one.
			t.label = label;
		}
		return t;
	}

	/** Whether this activity moves a task worked on at {@code places}. */
	public boolean helps(Places places) {
		return "clue".equals(kind) ? places.has(ClueTier.valueOf(label.toUpperCase(Locale.ROOT))) : places.has(label);
	}

	private static final class Tally {
		final String kind;
		String label;
		Instant since;
		Instant at;
		final List<Instant> kills = new ArrayList<>();
		final List<Instant> drops = new ArrayList<>();

		Tally(String kind, String label, Instant at) {
			this.kind = kind;
			this.label = label;
			this.since = at;
			this.at = at;
		}

		Activity activity() {
			return new Activity(kind, label, Math.max(kills.size(), drops.size()), since, at);
		}

		int countSince(Instant cutoff) {
			return Math.max(count(kills, cutoff), count(drops, cutoff));
		}

		private static int count(List<Instant> times, Instant cutoff) {
			return (int) times.stream().filter(t -> !t.isBefore(cutoff)).count();
		}
	}
}
