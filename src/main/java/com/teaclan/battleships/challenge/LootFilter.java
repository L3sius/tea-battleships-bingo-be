package com.teaclan.battleships.challenge;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "by")
@JsonSubTypes({
		@JsonSubTypes.Type(value = LootFilter.Items.class, name = "items"),
		@JsonSubTypes.Type(value = LootFilter.Value.class, name = "value"),
})
public sealed interface LootFilter {
	/** Specific items, each restricted to its own sources. */
	record Items(List<ItemReq> items) implements LootFilter {
	}

	/** Any loot worth at least {@code minGp}; each qualifying stack (or whole drop) adds 1. */
	record Value(long minGp, Scope per, Sources sources) implements LootFilter {
	}

	enum Scope {
		/** One item stack: {@code priceEach * quantity}. */
		@JsonProperty("stack") STACK,
		/** The whole drop: the sum over every stack in one LOOT event. */
		@JsonProperty("drop") DROP
	}
}
