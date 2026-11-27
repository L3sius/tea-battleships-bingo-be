package com.teaclan.battleships.challenge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
		return errors;
	}

	/** By id, in file order. */
	public Map<String, Challenge> byId() {
		Map<String, Challenge> out = new LinkedHashMap<>();
		challenges.forEach(c -> out.put(c.id(), c));
		return out;
	}
}
