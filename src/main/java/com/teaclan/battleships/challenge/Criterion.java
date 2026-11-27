package com.teaclan.battleships.challenge;

import java.util.ArrayList;
import java.util.List;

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
})
public sealed interface Criterion {
	/** LOOT events. Items add their quantity under the item's name. */
	record Loot(LootFilter filter) implements Criterion {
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

	record Part(String name, Criterion criterion, int n) {
	}

	record CaTask(String name, String description, String tier, String monster) {
	}

	/** Progress keys that goal {@code each} must fill, or null when the keys are open-ended. */
	default List<String> keys() {
		return switch (this) {
			case Loot(LootFilter.Items(var items)) -> items.stream().map(ItemReq::name).toList();
			case Clue(var tier, ClueFilter.Items(var items)) -> items;
			case KillCount(var bosses) -> bosses;
			case Slayer(var tasks) -> tasks;
			case CombatAchievement(var tasks) -> tasks.stream().map(CaTask::name).toList();
			case Pet(var pets) -> pets;
			case All(var parts) -> parts.stream().map(Part::name).toList();
			default -> null;
		};
	}

	/** The same criterion with every clue region list emptied: a cryptic clue's region is its answer. */
	default Criterion withoutRegions() {
		return switch (this) {
			case All(var parts) -> new All(parts.stream()
					.map(p -> new Part(p.name(), p.criterion().withoutRegions(), p.n()))
					.toList());
			case Clue(var tier, ClueFilter.Region r) -> new Clue(tier, new ClueFilter.Region(List.of()));
			default -> this;
		};
	}

	/** Every name list the criterion holds, for emptiness and duplicate checks. */
	default List<List<String>> nameLists() {
		List<List<String>> lists = new ArrayList<>();
		List<String> keys = keys();
		if (keys != null) {
			lists.add(keys);
		}
		switch (this) {
			case Loot(LootFilter.Items(var items)) -> items.stream()
					.filter(i -> i.sources() != null && !i.sources().isAny())
					.forEach(i -> lists.add(i.sources().names()));
			case Loot(LootFilter.Value v) when v.sources() != null && !v.sources().isAny() ->
					lists.add(v.sources().names());
			case Clue(var tier, ClueFilter.Region(var ids)) when ids == null || ids.isEmpty() -> lists.add(List.of());
			case All(var parts) -> parts.forEach(p -> lists.addAll(p.criterion().nameLists()));
			default -> {
			}
		}
		return lists;
	}
}
