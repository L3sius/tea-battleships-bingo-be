package com.teaclan.battleships.challenge;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/** When accumulated contributions complete a challenge. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "kind")
@JsonSubTypes({
		@JsonSubTypes.Type(value = Goal.Total.class, name = "total"),
		@JsonSubTypes.Type(value = Goal.Each.class, name = "each"),
})
public sealed interface Goal {
	int n();

	/** The sum over all keys reaches {@code n}. Use {@code n = 1} for one-off feats. */
	record Total(int n) implements Goal {
	}

	/** Every key listed by the criterion reaches {@code n} on its own. */
	record Each(int n) implements Goal {
	}
}
