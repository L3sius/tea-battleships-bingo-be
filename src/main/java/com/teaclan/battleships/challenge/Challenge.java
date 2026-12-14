package com.teaclan.battleships.challenge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * One task from {@code challenges.json}. {@code effort} is accepted so Tweetea's files load unchanged, but it is not
 * used yet. {@code icon} is an image URL (usually the OSRS wiki's) for the task list; it is this event's addition to
 * Tweetea's format and may be left out. {@code riddles} are a cryptic clue task's riddles, one per casket, shown apart
 * from the description so players can tell the puzzle from the steps; empty for other tasks. {@code category}
 * groups the task list on the site ("Bosses", "Raids", "Slayer"); null leaves a task ungrouped. {@code secret} keeps a
 * task out of the preview shown before the start: clue tasks, whose riddles are the challenge, and tasks paid out by
 * opening a stored reward (caskets, crates, packs), which Dink cannot date, so teams could stack them up beforehand.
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
		String icon,
		List<String> riddles,
		String category,
		Boolean secret) {

	public Challenge {
		secret = Boolean.TRUE.equals(secret);
		tags = tags == null ? List.of() : List.copyOf(tags);
		// Copied without List.copyOf, which would throw on a null riddle before problems() can name it.
		riddles = riddles == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(riddles));
	}

	/** Contributions needed in total: the progress bar's target. */
	public int target() {
		if (criterion instanceof Criterion.All(var parts)) {
			return parts.stream().mapToInt(Criterion.Part::n).sum();
		}
		// Alternatives are all or nothing; each part shows how close its own path is.
		if (criterion instanceof Criterion.Any) {
			return 1;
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
		if (criterion instanceof Criterion.Any(var parts)) {
			return parts.stream().anyMatch(p -> counts.getOrDefault(p.name(), 0) >= p.n()) ? 1 : 0;
		}
		return switch (goal) {
			case Goal.Total(var n) -> Math.min(counts.values().stream().mapToInt(Integer::intValue).sum(), n);
			case Goal.Each(var n) -> counts.values().stream().mapToInt(c -> Math.min(c, n)).sum();
		};
	}

	/** Whether more under this key would still move the task: a full key or part takes no more. */
	public boolean wants(String key, Map<String, Integer> counts) {
		List<Criterion.Part> parts = criterion.parts();
		if (parts != null) {
			return parts.stream().anyMatch(p -> p.name().equals(key) && counts.getOrDefault(key, 0) < p.n());
		}
		return switch (goal) {
			case Goal.Total(var n) -> counts.values().stream().mapToInt(Integer::intValue).sum() < n;
			case Goal.Each(var n) -> counts.getOrDefault(key, 0) < n;
		};
	}

	/** How far along the task is, from 0 to 1. Alternatives go by their closest part. */
	public double progress(Map<String, Integer> counts) {
		if (criterion instanceof Criterion.Any(var parts)) {
			return parts.stream()
					.mapToDouble(p -> Math.min(1.0, counts.getOrDefault(p.name(), 0) / (double) p.n()))
					.max()
					.orElse(0);
		}
		int target = target();
		return target == 0 ? 0 : done(counts) / (double) target;
	}

	/** The progress keys a team starts with: the listed keys for goal {@code each}, else none. */
	public List<String> startKeys() {
		List<String> keys = criterion.keys();
		return goal instanceof Goal.Each && keys != null ? keys : List.of();
	}

	/**
	 * The same task needing twice as much of everything: twice each part, or twice the goal. Port Sarim's sabotage
	 * puts this on the enemy's tasks; the description still names the usual counts.
	 */
	public Challenge doubled() {
		List<Criterion.Part> parts = criterion.parts();
		if (parts != null) {
			List<Criterion.Part> twice = parts.stream()
					.map(p -> new Criterion.Part(p.name(), p.criterion(), p.n() * 2, p.icon()))
					.toList();
			Criterion c = criterion instanceof Criterion.All ? new Criterion.All(twice) : new Criterion.Any(twice);
			return new Challenge(id, name, description, estHours, tags, c, goal, effort, icon, riddles, category, secret);
		}
		Goal g = goal instanceof Goal.Each ? new Goal.Each(goal.n() * 2) : new Goal.Total(goal.n() * 2);
		return new Challenge(id, name, description, estHours, tags, criterion, g, effort, icon, riddles, category, secret);
	}

	/** What players may see. */
	public Challenge forPlayers() {
		return new Challenge(id, name, description, estHours, tags, criterion.withoutRegions(), goal, effort, icon,
				riddles, category, secret);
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
		if (riddles.stream().anyMatch(r -> r == null || r.isBlank())) {
			out.add("a riddle can't be blank");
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
		List<Criterion.Part> parts = criterion.parts();
		if (parts != null) {
			if (parts.size() < 2) {
				out.add("a compound task needs at least two parts");
			}
			if (!(goal instanceof Goal.Each(var n) && n == 1)) {
				out.add("a compound task's goal must be each with n = 1");
			}
			if (parts.stream().anyMatch(p -> p.n() < 1)) {
				out.add("a part's n must be at least 1");
			}
			if (parts.stream().anyMatch(p -> p.criterion().parts() != null)) {
				out.add("parts cannot be compound themselves");
			}
		}
		if (criterion instanceof Criterion.Loot(var filter, var pets) && !pets.isEmpty() && goal instanceof Goal.Each) {
			out.add("a boss pet only counts towards goal total, as one of the uniques");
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
			case Criterion.Loot(LootFilter.Items(var items), var pets)
					when items.stream().anyMatch(i -> i.weights().values().stream().anyMatch(w -> w == null || w < 1)) ->
					List.of("item weights must be at least 1");
			case Criterion.All(var parts) ->
					parts.stream().flatMap(p -> criterionProblems(p.criterion()).stream()).toList();
			case Criterion.Any(var parts) ->
					parts.stream().flatMap(p -> criterionProblems(p.criterion()).stream()).toList();
			default -> List.of();
		};
	}
}
