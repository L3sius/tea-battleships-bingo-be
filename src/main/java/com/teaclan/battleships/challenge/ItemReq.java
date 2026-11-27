package com.teaclan.battleships.challenge;

import java.util.List;

import com.teaclan.battleships.dink.Names;

/**
 * One wanted item. {@code name} is the game's spelling and the progress key. When {@code minQuantity} is set, only a
 * stack at least that big counts, and it adds 1 instead of its quantity (25 Soaked pages in place of a duplicate).
 */
public record ItemReq(String name, List<String> aliases, Sources sources, Integer minQuantity) {
	public ItemReq {
		aliases = aliases == null ? List.of() : List.copyOf(aliases);
	}

	public boolean isNamed(String seen) {
		return Names.same(name, seen) || aliases.stream().anyMatch(a -> Names.same(a, seen));
	}
}
