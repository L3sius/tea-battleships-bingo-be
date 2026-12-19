package com.teaclan.battleships.crew;

import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

import com.teaclan.battleships.challenge.ClueFilter;
import com.teaclan.battleships.challenge.ClueTier;
import com.teaclan.battleships.challenge.Criterion;
import com.teaclan.battleships.challenge.ItemReq;
import com.teaclan.battleships.challenge.LootFilter;
import com.teaclan.battleships.dink.Names;

/**
 * Where a task can be worked on: the loot sources and bosses whose kills move it, and the clue tiers whose caskets
 * do. Comes from the task's own criterion, plus the wiki's drop tables for items that count from any source. A task
 * open to any source at all ("any drop worth 1m") has no places: every activity would help it, so naming it says
 * nothing.
 *
 * @param sources normalised names (see {@link Names#norm})
 */
public record Places(Set<String> sources, Set<ClueTier> tiers) {
	public static Places of(Criterion criterion, ItemSources wiki) {
		Set<String> sources = new HashSet<>();
		Set<ClueTier> tiers = EnumSet.noneOf(ClueTier.class);
		collect(criterion, wiki, sources, tiers);
		return new Places(Set.copyOf(sources), Set.copyOf(tiers));
	}

	private static void collect(Criterion c, ItemSources wiki, Set<String> sources, Set<ClueTier> tiers) {
		switch (c) {
			case Criterion.Loot(LootFilter.Items(var items), var pets) -> {
				for (ItemReq i : items) {
					add(sources, i.sources().isAny() ? wiki.of(i.name()) : i.sources().names());
				}
				pets.forEach(p -> add(sources, wiki.of(p)));
			}
			case Criterion.Loot(LootFilter.Value(var min, var per, var from), var pets) -> {
				if (from != null && !from.isAny()) {
					add(sources, from.names());
				}
			}
			// A casket helps a cryptic task only where its riddle points, and that stays secret: no place to name.
			case Criterion.Clue(var tier, ClueFilter.Region r) -> {
			}
			case Criterion.Clue(var tier, var filter) -> {
				if (tier == null) {
					tiers.addAll(EnumSet.allOf(ClueTier.class));
				} else {
					tiers.add(tier);
				}
			}
			case Criterion.KillCount(var bosses) -> add(sources, bosses);
			case Criterion.TimedKill(var boss, var seconds) -> sources.add(Names.norm(boss));
			case Criterion.Slayer(var tasks) -> add(sources, tasks);
			case Criterion.Pet(var pets) -> pets.forEach(p -> add(sources, wiki.of(p)));
			case Criterion.CombatAchievement(var tasks) -> tasks.forEach(t -> {
				if (t.monster() != null) {
					sources.add(Names.norm(t.monster()));
				}
			});
			case Criterion.All(var parts) -> parts.forEach(p -> collect(p.criterion(), wiki, sources, tiers));
			case Criterion.Any(var parts) -> parts.forEach(p -> collect(p.criterion(), wiki, sources, tiers));
		}
	}

	private static void add(Set<String> to, Collection<String> names) {
		names.forEach(n -> to.add(Names.norm(n)));
	}

	/** How many places: fewer means the task is more about this one activity. */
	public int breadth() {
		return sources.size() + tiers.size();
	}

	/**
	 * Whether loot from (or a kill of) {@code source} moves the task. The wiki tells monsters apart by place
	 * ("Skeleton (Barrows)") where Dink just says "Skeleton", so the name without its brackets matches too. A leading
	 * "The" doesn't count either: Dink's kill count says "Hueycoatl" where its loot and the wiki say "The Hueycoatl".
	 */
	public boolean has(String source) {
		String s = withoutThe(Names.norm(source));
		return sources.stream().map(Places::withoutThe)
				.anyMatch(p -> p.equals(s) || (p.endsWith(")") && bare(p).equals(s)));
	}

	/** A normalised name without a leading "the ". */
	static String withoutThe(String name) {
		return name.startsWith("the ") ? name.substring(4) : name;
	}

	public boolean has(ClueTier tier) {
		return tiers.contains(tier);
	}

	private static String bare(String name) {
		int open = name.lastIndexOf(" (");
		return open < 0 ? name : name.substring(0, open);
	}
}
