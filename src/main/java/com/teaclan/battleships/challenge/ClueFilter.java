package com.teaclan.battleships.challenge;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "by")
@JsonSubTypes({
		@JsonSubTypes.Type(value = ClueFilter.Count.class, name = "count"),
		@JsonSubTypes.Type(value = ClueFilter.Value.class, name = "value"),
		@JsonSubTypes.Type(value = ClueFilter.Region.class, name = "region"),
		@JsonSubTypes.Type(value = ClueFilter.Items.class, name = "items"),
		@JsonSubTypes.Type(value = ClueFilter.ExactStack.class, name = "exact_stack"),
})
public sealed interface ClueFilter {
	/** Every casket adds 1. */
	record Count() implements ClueFilter {
	}

	/** A casket whose total value lies in {@code [minGp, maxGp]} adds 1. */
	record Value(long minGp, Long maxGp) implements ClueFilter {
	}

	/** A casket opened in one of these regions adds 1 (needs Dink's {@code includeLocation}). */
	record Region(List<Integer> regionIds) implements ClueFilter {
	}

	/** Listed reward items add their quantity under the item name. */
	record Items(List<String> items) implements ClueFilter {
	}

	/** A casket holding exactly {@code quantity} of {@code item} in one stack adds 1. */
	record ExactStack(String item, int quantity) implements ClueFilter {
	}
}
