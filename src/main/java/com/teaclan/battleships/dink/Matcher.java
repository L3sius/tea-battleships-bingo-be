package com.teaclan.battleships.dink;

import java.util.ArrayList;
import java.util.LinkedHashMap;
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
	/** The unit of a whole event: a kill, a casket, a pet, or a loot drop counted as one kill. */
	public static final int WHOLE = -1;

	private Matcher() {
	}

	/**
	 * {@code amount} towards {@code key}, the challenge's name for what it counts. {@code item} is the finest thing
	 * matched: the item itself inside a compound task's part (key "Ancient artefacts", item "Ancient relic"),
	 * otherwise the key.
	 */
	public record Contribution(String key, int amount, String item) {
		public Contribution(String key, int amount) {
			this(key, amount, key);
		}
	}

	/**
	 * What one unit of an observation adds to a criterion, and how narrowly the criterion asked for it. A unit is one
	 * item stack of a loot drop (its index) or the whole event ({@link #WHOLE}); each unit counts towards one task.
	 * Lower {@code tier} and {@code breadth} are more specific: tier 0 names the item and its source (or the exact
	 * place, time or stack), tier 1 names the item, boss or pet, tier 2 takes anything worth a value or any casket,
	 * and tier 3 is a pet counted as one of a boss's uniques.
	 * {@code breadth} is the size of the list it matched in.
	 */
	public record Claim(int unit, int tier, int breadth, Contribution contribution) {
	}

	public static List<Contribution> contributions(Criterion criterion, Observation obs) {
		Map<String, Integer> merged = new LinkedHashMap<>();
		claims(criterion, obs).forEach(c -> merged.merge(c.contribution().key(), c.contribution().amount(), Integer::sum));
		return merged.entrySet().stream().map(e -> new Contribution(e.getKey(), e.getValue())).toList();
	}

	public static List<Claim> claims(Criterion criterion, Observation obs) {
		return switch (criterion) {
			case Criterion.All(var parts) -> parts(parts, obs);
			case Criterion.Any(var parts) -> parts(parts, obs);
			case Criterion.Loot(var filter, var pets) when obs instanceof Observation.Loot(var source, var items) ->
					loot(filter, source, items);
			// A boss pet as one of its uniques ranks below every pet task, so "Any boss pet" takes it first.
			case Criterion.Loot(var filter, var pets) when obs instanceof Observation.Pet(var name) -> pets.stream()
					.filter(p -> Names.same(p, name))
					.findFirst()
					.map(p -> List.of(new Claim(WHOLE, 3, pets.size(), new Contribution(p, 1))))
					.orElse(List.<Claim>of());
			case Criterion.Clue(var tier, var filter)
					when obs instanceof Observation.Clue(var t, var items, var region) && tier.accepts(t) ->
					clue(filter, items, region);
			case Criterion.KillCount(var bosses) when obs instanceof Observation.KillCount(var boss, var s, var lap) ->
					listed(bosses, boss);
			case Criterion.TimedKill(var boss, var max)
					when obs instanceof Observation.KillCount(var b, var s, var lap) && s != null && Names.same(boss, b) ->
					s <= max ? whole(0, 1, boss) : List.of();
			case Criterion.Slayer(var tasks) when obs instanceof Observation.Slayer(var task) -> listed(tasks, task);
			case Criterion.Pet(var pets) when obs instanceof Observation.Pet(var name) -> listed(pets, name);
			case Criterion.CombatAchievement(var tasks) when obs instanceof Observation.CombatAchievement(var task) ->
					tasks.stream()
							.filter(t -> Names.same(t.name(), task))
							.findFirst()
							.map(t -> whole(1, tasks.size(), t.name()))
							.orElse(List.of());
			default -> List.of();
		};
	}

	/**
	 * A compound or alternatives task's part counts everything its criterion counts, under the part's name. A part
	 * that lists items keeps the item that matched as the contribution's {@code item}, so the site can say who got
	 * which; any other part (kills, any drop from a source) is its own item.
	 */
	private static List<Claim> parts(List<Criterion.Part> parts, Observation obs) {
		List<Claim> out = new ArrayList<>();
		for (Criterion.Part part : parts) {
			boolean listsItems = part.criterion() instanceof Criterion.Loot(LootFilter.Items _, var _);
			for (Claim c : claims(part.criterion(), obs)) {
				String item = listsItems ? c.contribution().item() : part.name();
				out.add(new Claim(c.unit(), c.tier(), c.breadth(),
						new Contribution(part.name(), c.contribution().amount(), item)));
			}
		}
		return out;
	}

	private static List<Claim> whole(int tier, int breadth, String key) {
		return List.of(new Claim(WHOLE, tier, breadth, new Contribution(key, 1)));
	}

	private static List<Claim> listed(List<String> names, String seen) {
		return names.stream()
				.filter(n -> Names.same(n, seen))
				.findFirst()
				.map(n -> whole(1, names.size(), n))
				.orElse(List.of());
	}

	private static List<Claim> loot(LootFilter filter, String source, List<Drop> items) {
		return switch (filter) {
			case LootFilter.Items(var reqs) -> {
				List<Claim> out = new ArrayList<>();
				for (int i = 0; i < items.size(); i++) {
					Drop d = items.get(i);
					ItemReq req = reqs.stream()
							.filter(r -> r.isNamed(d.name()) && r.sources().accepts(source))
							.findFirst()
							.orElse(null);
					if (req == null || req.minQuantity() != null && d.quantity() < req.minQuantity()) {
						continue;
					}
					int amount = (req.minQuantity() == null ? d.quantity() : 1) * req.weight(source);
					out.add(new Claim(i, req.sources().isAny() ? 1 : 0, reqs.size(), new Contribution(req.name(), amount)));
				}
				yield out;
			}
			case LootFilter.Value(var minGp, var per, var sources) when sources.accepts(source) -> switch (per) {
				case STACK -> {
					List<Claim> out = new ArrayList<>();
					for (int i = 0; i < items.size(); i++) {
						if (items.get(i).value() >= minGp) {
							out.add(new Claim(i, 2, Integer.MAX_VALUE, new Contribution("value", 1)));
						}
					}
					yield out;
				}
				// A whole drop counts like a kill: a named source is as narrow as a boss.
				case DROP -> items.stream().mapToLong(Drop::value).sum() >= minGp
						? whole(sources.isAny() ? 2 : 1, sources.isAny() ? Integer.MAX_VALUE : sources.names().size(),
								"value")
						: List.of();
			};
			case LootFilter.Value v -> List.of();
		};
	}

	private static List<Claim> clue(ClueFilter filter, List<Drop> items, Integer region) {
		return switch (filter) {
			case ClueFilter.Count() -> whole(2, Integer.MAX_VALUE, "clue");
			case ClueFilter.Value(var min, var max) -> {
				long total = items.stream().mapToLong(Drop::value).sum();
				yield total >= min && (max == null || total <= max) ? whole(2, Integer.MAX_VALUE, "clue") : List.of();
			}
			case ClueFilter.Region(var ids) ->
					region != null && ids.contains(region) ? whole(0, ids.size(), "clue") : List.of();
			case ClueFilter.Items(var names) -> {
				List<Claim> out = new ArrayList<>();
				for (Drop d : items) {
					names.stream()
							.filter(n -> Names.same(n, d.name()))
							.findFirst()
							.ifPresent(n -> out.add(new Claim(WHOLE, 1, names.size(), new Contribution(n, d.quantity()))));
				}
				yield out;
			}
			case ClueFilter.ExactStack(var item, var quantity) ->
					items.stream().anyMatch(d -> Names.same(item, d.name()) && d.quantity() == quantity)
							? whole(0, 1, "clue")
							: List.of();
		};
	}

	/** Adds contributions into a progress map, keyed as the challenge names them. */
	public static void addInto(Map<String, Integer> counts, List<Contribution> found) {
		found.forEach(c -> counts.merge(c.key(), c.amount(), Integer::sum));
	}
}
