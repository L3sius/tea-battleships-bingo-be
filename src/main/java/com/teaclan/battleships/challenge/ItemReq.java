package com.teaclan.battleships.challenge;

import java.util.List;
import java.util.Map;

import com.teaclan.battleships.dink.Names;

/**
 * One wanted item. {@code name} is the game's spelling and the progress key. When {@code minQuantity} is set, only a
 * stack at least that big counts, and it adds 1 instead of its quantity (25 Soaked pages in place of a duplicate).
 * {@code weights} multiplies what a stack adds when it comes from a named source (a Molanisk's mole claw counts 100);
 * other sources count once. Weights stay on the server: players only get the hint the description gives.
 */
public record ItemReq(String name, List<String> aliases, Sources sources, Integer minQuantity,
		Map<String, Integer> weights) {
	public ItemReq {
		aliases = aliases == null ? List.of() : List.copyOf(aliases);
		weights = weights == null ? Map.of() : Map.copyOf(weights);
	}

	public boolean isNamed(String seen) {
		return Names.same(name, seen) || aliases.stream().anyMatch(a -> Names.same(a, seen));
	}

	/** How many times over a stack from this source counts. */
	public int weight(String source) {
		return weights.entrySet().stream()
				.filter(e -> Names.same(e.getKey(), source))
				.mapToInt(Map.Entry::getValue)
				.findFirst()
				.orElse(1);
	}
}
