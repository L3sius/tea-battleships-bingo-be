package com.teaclan.battleships.challenge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * One task from {@code challenges.json}. {@code effort} is accepted so Tweetea's files load unchanged, but it is not
 * used yet. {@code icon} is an image URL (usually the OSRS wiki's) for the task list; it is this event's addition to
 * Tweetea's format and may be left out.
 */
public record Challenge(
		String id,
		String name,
		String description,
		double estHours,
		List<String> tags,
		Criterion criterion,
		Goal goal,
		Object effort,
		String icon) {

	public Challenge {
		tags = tags == null ? List.of() : List.copyOf(tags);
	}

	/** Contributions needed in total: the progress bar's target. */
	public int target() {
		if (criterion instanceof Criterion.All(var parts)) {
			return parts.stream().mapToInt(Criterion.Part::n).sum();
		}
		return switch (goal) {
			case Goal.Total(var n) -> n;
			case Goal.Each(var n) -> {
				List<String> keys = criterion.keys();
				yield n * (keys == null ? 0 : keys.size());
			}
		};
	}

	/** Progress towards {@link #target()}: each key or part counts up to what it needs. */
	public int done(Map<String, Integer> counts) {
		if (criterion instanceof Criterion.All(var parts)) {
			return parts.stream().mapToInt(p -> Math.min(counts.getOrDefault(p.name(), 0), p.n())).sum();
		}
		return switch (goal) {
			case Goal.Total(var n) -> Math.min(counts.values().stream().mapToInt(Integer::intValue).sum(), n);
			case Goal.Each(var n) -> counts.values().stream().mapToInt(c -> Math.min(c, n)).sum();
		};
	}

	/** The progress keys a team starts with: the listed keys for goal {@code each}, else none. */
	public List<String> startKeys() {
		List<String> keys = criterion.keys();
		return goal instanceof Goal.Each && keys != null ? keys : List.of();
	}

	/** What players may see. */
	public Challenge forPlayers() {
		return new Challenge(id, name, description, estHours, tags, criterion.withoutRegions(), goal, effort, icon);
	}

	/** Everything the JSON parser cannot check. Empty when the challenge is sound. */
	List<String> problems() {
		List<String> out = new ArrayList<>();
		if (id == null || !id.matches("[a-z0-9-]+")) {
			out.add("id must be a non-empty lowercase slug");
		}
		if (name == null || name.isBlank()) {
			out.add("name is required");
		}
		if (criterion == null || goal == null) {
			out.add("criterion and goal are required");
			return out;
		}
		if (!(estHours > 0) || Double.isInfinite(estHours)) {
			out.add("est_hours must be positive");
		}
		for (List<String> list : criterion.nameLists()) {
			Set<String> unique = new HashSet<>();
			list.forEach(s -> unique.add(s.toLowerCase(Locale.ROOT)));
			if (list.isEmpty() || list.stream().anyMatch(String::isBlank)) {
				out.add("name lists must be non-empty and contain no blank names");
			} else if (unique.size() != list.size()) {
				out.add("duplicate name in " + list);
			}
		}
		if (goal.n() < 1) {
			out.add("goal n must be at least 1");
		}
		out.addAll(criterionProblems(criterion));
		if (criterion instanceof Criterion.All(var parts)) {
			if (parts.size() < 2) {
				out.add("a compound task needs at least two parts");
			}
			if (!(goal instanceof Goal.Each(var n) && n == 1)) {
				out.add("a compound task's goal must be each with n = 1");
			}
			if (parts.stream().anyMatch(p -> p.n() < 1)) {
				out.add("a part's n must be at least 1");
			}
			if (parts.stream().anyMatch(p -> p.criterion() instanceof Criterion.All)) {
				out.add("parts cannot be compound themselves");
			}
		}
		if (goal instanceof Goal.Each && criterion.keys() == null) {
			out.add("goal `each` needs a criterion with listed keys");
		}
		return out;
	}

	private static List<String> criterionProblems(Criterion c) {
		return switch (c) {
			case Criterion.CombatAchievement(var tasks)
					when tasks.stream().anyMatch(t -> t.description() == null || t.description().isBlank()) ->
					List.of("every combat achievement needs its description");
			case Criterion.Clue(var tier, ClueFilter.Value(var min, var max)) when max != null && min > max ->
					List.of("clue min_gp exceeds max_gp");
			case Criterion.All(var parts) ->
					parts.stream().flatMap(p -> criterionProblems(p.criterion()).stream()).toList();
			default -> List.of();
		};
	}
}
