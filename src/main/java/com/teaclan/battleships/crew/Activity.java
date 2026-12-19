package com.teaclan.battleships.crew;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.teaclan.battleships.challenge.ClueTier;
import com.teaclan.battleships.dink.Names;
import com.teaclan.battleships.dink.Observation;

/**
 * What a player has been doing lately, read off their Dink events: kills of one boss or loot from one source
 * ({@code kind} "source"), or caskets of one tier ({@code kind} "clue").
 *
 * @param label the source or boss as Dink names it, or the clue tier ("hard")
 * @param count kills, drops or caskets in the window
 * @param names every spelling of the source seen in the window: Dink's kill count says "Whisperer" where its loot
 *        says "The Whisperer", and tasks follow whichever they count
 */
public record Activity(String kind, String label, int count, Instant since, Instant at, Set<String> names) {
	/** One accepted Dink event and when it came in. */
	public record Seen(Instant at, Observation observation) {
	}

	/**
	 * The player's activities in {@code recent}, busiest first (then latest), at most {@code limit}. A boss kill
	 * usually sends both a kill count and its loot, so the two count once: whichever is higher.
	 */
	public static List<Activity> of(List<Seen> recent, int limit) {
		Map<String, Tally> tallies = new LinkedHashMap<>();
		for (Seen s : recent) {
			switch (s.observation()) {
				case Observation.Loot(var source, var items) -> tally(tallies, "source", source, s.at()).drops++;
				case Observation.KillCount(var boss, var seconds, var lap) -> tally(tallies, "source", boss, s.at()).kills++;
				case Observation.Clue(var tier, var items, var region) ->
					tally(tallies, "clue", tier.name().toLowerCase(Locale.ROOT), s.at()).drops++;
				// Slayer task ends, pets, combat achievements and deaths happen alongside an activity, not as one.
				default -> {
				}
			}
		}
		return tallies.values().stream()
				.map(Tally::activity)
				.sorted(Comparator.comparingInt(Activity::count).reversed()
						.thenComparing(Activity::at, Comparator.reverseOrder()))
				.limit(limit)
				.toList();
	}

	private static Tally tally(Map<String, Tally> tallies, String kind, String label, Instant at) {
		Tally t = tallies.computeIfAbsent(kind + ":" + withoutThe(Names.norm(label)), k -> new Tally(kind, label, at));
		t.names.add(label);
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

	/** Whether this activity moves a task worked on at {@code places}, under any of its names. */
	public boolean helps(Places places) {
		return "clue".equals(kind)
				? places.has(ClueTier.valueOf(label.toUpperCase(Locale.ROOT)))
				: names.stream().anyMatch(places::has);
	}

	private static String withoutThe(String name) {
		return name.startsWith("the ") ? name.substring(4) : name;
	}

	private static final class Tally {
		final String kind;
		String label;
		Instant since;
		Instant at;
		final Set<String> names = new LinkedHashSet<>();
		int kills;
		int drops;

		Tally(String kind, String label, Instant at) {
			this.kind = kind;
			this.label = label;
			this.since = at;
			this.at = at;
		}

		Activity activity() {
			return new Activity(kind, label, Math.max(kills, drops), since, at, Set.copyOf(names));
		}
	}
}
