package com.teaclan.battleships.challenge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.teaclan.battleships.dink.Names;

/** A compiled challenge file: {@code { "challenges": [...] }}. */
public record ChallengeSet(List<Challenge> challenges) {
	public ChallengeSet {
		challenges = List.copyOf(challenges);
	}

	/** Every problem found, prefixed with the challenge id. Empty when the file is sound. */
	public List<String> problems() {
		List<String> errors = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (Challenge c : challenges) {
			if (!seen.add(c.id())) {
				errors.add(c.id() + ": duplicate id");
			}
			c.problems().forEach(p -> errors.add(c.id() + ": " + p));
		}
		// A pet can turn up in a loot drop too (a raid chest, the Tempoross reward pool). Pets belong to the pet
		// tasks, so no loot task may list one.
		List<String> pets = new ArrayList<>();
		challenges.forEach(c -> pets(c.criterion(), pets));
		for (Challenge c : challenges) {
			for (ItemReq item : items(c.criterion(), new ArrayList<>())) {
				if (pets.stream().anyMatch(p -> Names.same(p, item.name()))) {
					errors.add(c.id() + ": " + item.name() + " is a pet; only pet tasks may count it");
				}
			}
		}
		return errors;
	}

	private static void pets(Criterion c, List<String> out) {
		if (c instanceof Criterion.Pet(var pets)) {
			out.addAll(pets);
		} else if (c != null && c.parts() != null) {
			c.parts().forEach(p -> pets(p.criterion(), out));
		}
	}

	private static List<ItemReq> items(Criterion c, List<ItemReq> out) {
		if (c instanceof Criterion.Loot(LootFilter.Items(var items), var pets)) {
			out.addAll(items);
		} else if (c != null && c.parts() != null) {
			c.parts().forEach(p -> items(p.criterion(), out));
		}
		return out;
	}

	/** By id, in file order. */
	public Map<String, Challenge> byId() {
		Map<String, Challenge> out = new LinkedHashMap<>();
		challenges.forEach(c -> out.put(c.id(), c));
		return out;
	}
}
