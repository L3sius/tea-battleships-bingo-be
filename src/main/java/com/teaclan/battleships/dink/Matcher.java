package com.teaclan.battleships.dink;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.teaclan.battleships.challenge.ClueFilter;
import com.teaclan.battleships.challenge.Criterion;
import com.teaclan.battleships.challenge.ItemReq;
import com.teaclan.battleships.challenge.LootFilter;

/**
 * Which contributions an observation makes towards a criterion. Keys are the canonical names from the challenge, so
 * goal {@code each} can check every listed key. Ported from Tweetea's {@code matcher.rs}.
 */
public final class Matcher {
	private Matcher() {
	}

	public record Contribution(String key, int amount) {
	}

	public static List<Contribution> contributions(Criterion criterion, Observation obs) {
		return switch (criterion) {
			case Criterion.All(var parts) -> parts.stream().map(p -> part(p, obs)).filter(c -> c != null).toList();
			case Criterion.Loot(var filter) when obs instanceof Observation.Loot(var source, var items) ->
					loot(filter, source, items);
			case Criterion.Clue(var tier, var filter)
					when obs instanceof Observation.Clue(var t, var items, var region) && tier.accepts(t) ->
					clue(filter, items, region);
			case Criterion.KillCount(var bosses) when obs instanceof Observation.KillCount(var boss, var s) ->
					listed(bosses, boss);
			case Criterion.TimedKill(var boss, var max)
					when obs instanceof Observation.KillCount(var b, var s) && s != null && Names.same(boss, b) ->
					s <= max ? List.of(new Contribution(boss, 1)) : List.of();
			case Criterion.Slayer(var tasks) when obs instanceof Observation.Slayer(var task) -> listed(tasks, task);
			case Criterion.Pet(var pets) when obs instanceof Observation.Pet(var name) -> listed(pets, name);
			case Criterion.CombatAchievement(var tasks) when obs instanceof Observation.CombatAchievement(var task) ->
					tasks.stream()
							.filter(t -> Names.same(t.name(), task))
							.findFirst()
							.map(t -> List.of(new Contribution(t.name(), 1)))
							.orElse(List.of());
			default -> List.of();
		};
	}

	/** A compound task's part counts everything its criterion counts, under the part's name. */
	private static Contribution part(Criterion.Part part, Observation obs) {
		int amount = contributions(part.criterion(), obs).stream().mapToInt(Contribution::amount).sum();
		return amount > 0 ? new Contribution(part.name(), amount) : null;
	}

	private static List<Contribution> listed(List<String> names, String seen) {
		return names.stream()
				.filter(n -> Names.same(n, seen))
				.findFirst()
				.map(n -> List.of(new Contribution(n, 1)))
				.orElse(List.of());
	}

	private static List<Contribution> loot(LootFilter filter, String source, List<Drop> items) {
		return switch (filter) {
			case LootFilter.Items(var reqs) -> {
				List<Contribution> out = new ArrayList<>();
				for (Drop d : items) {
					ItemReq req = reqs.stream()
							.filter(r -> r.isNamed(d.name()) && r.sources().accepts(source))
							.findFirst()
							.orElse(null);
					if (req == null) {
						continue;
					}
					if (req.minQuantity() == null) {
						out.add(new Contribution(req.name(), d.quantity()));
					} else if (d.quantity() >= req.minQuantity()) {
						out.add(new Contribution(req.name(), 1));
					}
				}
				yield out;
			}
			case LootFilter.Value(var minGp, var per, var sources) when sources.accepts(source) -> {
				int hits = switch (per) {
					case STACK -> (int) items.stream().filter(d -> d.value() >= minGp).count();
					case DROP -> items.stream().mapToLong(Drop::value).sum() >= minGp ? 1 : 0;
				};
				yield hits > 0 ? List.of(new Contribution("value", hits)) : List.of();
			}
			case LootFilter.Value v -> List.of();
		};
	}

	private static List<Contribution> clue(ClueFilter filter, List<Drop> items, Integer region) {
		List<Contribution> one = List.of(new Contribution("clue", 1));
		return switch (filter) {
			case ClueFilter.Count() -> one;
			case ClueFilter.Value(var min, var max) -> {
				long total = items.stream().mapToLong(Drop::value).sum();
				yield total >= min && (max == null || total <= max) ? one : List.of();
			}
			case ClueFilter.Region(var ids) -> region != null && ids.contains(region) ? one : List.of();
			case ClueFilter.Items(var names) -> items.stream()
					.flatMap(d -> names.stream()
							.filter(n -> Names.same(n, d.name()))
							.findFirst()
							.map(n -> new Contribution(n, d.quantity()))
							.stream())
					.toList();
			case ClueFilter.ExactStack(var item, var quantity) ->
					items.stream().anyMatch(d -> Names.same(item, d.name()) && d.quantity() == quantity) ? one : List.of();
		};
	}

	/** Adds contributions into a progress map, keyed as the challenge names them. */
	public static void addInto(Map<String, Integer> counts, List<Contribution> found) {
		found.forEach(c -> counts.merge(c.key(), c.amount(), Integer::sum));
	}
}
