package com.teaclan.battleships.challenge;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * Which Dink events count towards a challenge, and under which progress key. The same compiled format as Tweetea's
 * {@code challenges.json}, so the tile-design pipeline's output loads unchanged.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "kind")
@JsonSubTypes({
		@JsonSubTypes.Type(value = Criterion.Loot.class, name = "loot"),
		@JsonSubTypes.Type(value = Criterion.Clue.class, name = "clue"),
		@JsonSubTypes.Type(value = Criterion.KillCount.class, name = "kill_count"),
		@JsonSubTypes.Type(value = Criterion.TimedKill.class, name = "timed_kill"),
		@JsonSubTypes.Type(value = Criterion.Slayer.class, name = "slayer"),
		@JsonSubTypes.Type(value = Criterion.Pet.class, name = "pet"),
		@JsonSubTypes.Type(value = Criterion.CombatAchievement.class, name = "combat_achievement"),
		@JsonSubTypes.Type(value = Criterion.All.class, name = "all"),
		@JsonSubTypes.Type(value = Criterion.Any.class, name = "any"),
})
public sealed interface Criterion {
	/**
	 * LOOT events. Items add their quantity under the item's name. {@code pets} makes a boss's pet one of its uniques:
	 * a PET event for one adds 1 under the pet's name, once no pet task wants it (see {@code Matcher}).
	 */
	record Loot(LootFilter filter, List<String> pets) implements Criterion {
		public Loot {
			pets = pets == null ? List.of() : List.copyOf(pets);
		}
	}

	/** CLUE events of the given tier. */
	record Clue(ClueTier tier, ClueFilter filter) implements Criterion {
	}

	/** KILL_COUNT events: each kill of a listed boss adds 1 under the boss name. */
	record KillCount(List<String> bosses) implements Criterion {
	}

	/** KILL_COUNT events whose time (rounded up) is at or under the limit add 1. */
	record TimedKill(String boss, int maxSeconds) implements Criterion {
	}

	/** SLAYER events whose task monster is listed add 1. */
	record Slayer(List<String> tasks) implements Criterion {
	}

	/** PET events whose pet name is listed add 1. */
	record Pet(List<String> pets) implements Criterion {
	}

	/** COMBAT_ACHIEVEMENT events whose task is listed add 1. */
	record CombatAchievement(List<CaTask> tasks) implements Criterion {
	}

	/** A compound task: every part must reach its own count. Its goal is always {@code each} with n = 1. */
	record All(List<Part> parts) implements Criterion {
	}

	/**
	 * Alternatives: the task is done once any one part reaches its own count ("a Ring of endurance, or 75 grand
	 * coffins"). Its goal is always {@code each} with n = 1, like {@link All}.
	 */
	record Any(List<Part> parts) implements Criterion {
	}

	/**
	 * {@code icon} is an image URL (the OSRS wiki's) for the site to show beside the part, or null. A part is only a
	 * label ("Master casket in the right place"), so the site can't guess one from its name. {@code weight} is how much
	 * of a compound task the part counts as in members' shares, between 0 and 1, or null: parts without one split what
	 * the others leave equally. It only decides credit, never what completes the task.
	 */
	record Part(String name, Criterion criterion, int n, String icon, Double weight) {
	}

	/** The parts of a compound ({@link All}) or alternatives ({@link Any}) task, else null. */
	default List<Part> parts() {
		return switch (this) {
			case All(var parts) -> parts;
			case Any(var parts) -> parts;
			default -> null;
		};
	}

	record CaTask(String name, String description, String tier, String monster) {
	}

	/** Progress keys that goal {@code each} must fill, or null when the keys are open-ended. */
	default List<String> keys() {
		return switch (this) {
			case Loot(LootFilter.Items(var items), var pets) ->
					Stream.concat(items.stream().map(ItemReq::name), pets.stream()).toList();
			case Clue(var tier, ClueFilter.Items(var items)) -> items;
			case KillCount(var bosses) -> bosses;
			case Slayer(var tasks) -> tasks;
			case CombatAchievement(var tasks) -> tasks.stream().map(CaTask::name).toList();
			case Pet(var pets) -> pets;
			case All(var parts) -> parts.stream().map(Part::name).toList();
			case Any(var parts) -> parts.stream().map(Part::name).toList();
			default -> null;
		};
	}

	/** The same criterion with every clue region list emptied: a cryptic clue's region is its answer. */
	default Criterion withoutRegions() {
		return switch (this) {
			case All(var parts) -> new All(withoutRegions(parts));
			case Any(var parts) -> new Any(withoutRegions(parts));
			case Clue(var tier, ClueFilter.Region r) -> new Clue(tier, new ClueFilter.Region(List.of()));
			default -> this;
		};
	}

	private static List<Part> withoutRegions(List<Part> parts) {
		return parts.stream().map(p -> new Part(p.name(), p.criterion().withoutRegions(), p.n(), p.icon(), p.weight())).toList();
	}

	/** Every name list the criterion holds, for emptiness and duplicate checks. */
	default List<List<String>> nameLists() {
		List<List<String>> lists = new ArrayList<>();
		List<String> keys = keys();
		if (keys != null) {
			lists.add(keys);
		}
		switch (this) {
			case Loot(LootFilter.Items(var items), var pets) -> items.stream()
					.filter(i -> i.sources() != null && !i.sources().isAny())
					.forEach(i -> lists.add(i.sources().names()));
			case Loot(LootFilter.Value v, var pets) when v.sources() != null && !v.sources().isAny() ->
					lists.add(v.sources().names());
			case Clue(var tier, ClueFilter.Region(var ids)) when ids == null || ids.isEmpty() -> lists.add(List.of());
			case All(var parts) -> parts.forEach(p -> lists.addAll(p.criterion().nameLists()));
			case Any(var parts) -> parts.forEach(p -> lists.addAll(p.criterion().nameLists()));
			default -> {
			}
		}
		return lists;
	}
}
