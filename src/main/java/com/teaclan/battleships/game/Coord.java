package com.teaclan.battleships.game;

import java.util.Locale;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * A board cell. {@code col} and {@code row} start at 0; the label is the column letter plus the 1-based row ("C4"),
 * the same notation v1 used, and it is how coordinates travel in JSON.
 */
public record Coord(int col, int row) {
	public static final int MAX_SIDE = 26;

	@JsonCreator
	public static Coord parse(String label) {
		String s = label == null ? "" : label.trim().toUpperCase(Locale.ROOT);
		if (s.length() < 2 || s.charAt(0) < 'A' || s.charAt(0) > 'Z') {
			throw new IllegalArgumentException("bad coordinate " + label);
		}
		try {
			int row = Integer.parseInt(s.substring(1)) - 1;
			if (row < 0 || row >= MAX_SIDE) {
				throw new IllegalArgumentException("bad coordinate " + label);
			}
			return new Coord(s.charAt(0) - 'A', row);
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("bad coordinate " + label);
		}
	}

	@JsonValue
	public String label() {
		return (char) ('A' + col) + Integer.toString(row + 1);
	}

	public Coord step(Orientation o, int n) {
		return o == Orientation.H ? new Coord(col + n, row) : new Coord(col, row + n);
	}

	@Override
	public String toString() {
		return label();
	}
}
