package com.teaclan.battleships.dink;

/** One item stack in a loot drop or clue casket. */
public record Drop(String name, int quantity, long priceEach) {
	public long value() {
		return priceEach * quantity;
	}
}
