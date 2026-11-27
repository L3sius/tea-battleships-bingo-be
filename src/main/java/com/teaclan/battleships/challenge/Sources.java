package com.teaclan.battleships.challenge;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import com.teaclan.battleships.dink.Names;

/**
 * Loot sources as Dink reports them in {@code extra.source}, or the string {@code "any"} as an explicit opt-out.
 * {@code names} is null for "any".
 */
public record Sources(List<String> names) {
	public static final Sources ANY = new Sources(null);

	@JsonCreator(mode = JsonCreator.Mode.DELEGATING)
	public static Sources of(Object json) {
		if ("any".equals(json)) {
			return ANY;
		}
		if (json instanceof List<?> list) {
			List<String> names = new ArrayList<>();
			for (Object o : list) {
				if (!(o instanceof String s)) {
					throw new IllegalArgumentException("sources must be strings");
				}
				names.add(s);
			}
			return new Sources(List.copyOf(names));
		}
		throw new IllegalArgumentException("sources must be \"any\" or a list of names");
	}

	@JsonValue
	public Object json() {
		return names == null ? "any" : names;
	}

	public boolean isAny() {
		return names == null;
	}

	public boolean accepts(String source) {
		return isAny() || names.stream().anyMatch(n -> Names.same(n, source));
	}
}
