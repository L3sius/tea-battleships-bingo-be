package com.teaclan.battleships.crew;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.teaclan.battleships.dink.Names;

/**
 * {@code config/item-sources.json}: where each task item that counts from any source, and each pet, drops, according
 * to the wiki (written by {@code scripts/item-sources.mjs}). Only the crew page reads it, to tell which tasks a
 * player's activity helps; scoring never does.
 */
public final class ItemSources {
	public static final ItemSources NONE = new ItemSources(Map.of());

	private final Map<String, List<String>> byItem = new HashMap<>();

	public ItemSources(Map<String, List<String>> sources) {
		sources.forEach((item, from) -> byItem.put(Names.norm(item), List.copyOf(from)));
	}

	/** Where {@code item} drops; empty when the wiki lists nowhere. */
	public List<String> of(String item) {
		return byItem.getOrDefault(Names.norm(item), List.of());
	}
}
