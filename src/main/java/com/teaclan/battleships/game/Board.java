package com.teaclan.battleships.game;

import java.util.ArrayList;
import java.util.List;

/**
 * The playable cells, drawn in config as rows of text: {@code #} is a cell, {@code .} or a space is not. Any shape
 * works (a teapot, say); both teams' boards share it.
 */
public record Board(List<String> rows) {
	public Board {
		rows = List.copyOf(rows);
		if (rows.isEmpty() || height(rows) > Coord.MAX_SIDE || width(rows) > Coord.MAX_SIDE) {
			throw new IllegalArgumentException("the board needs 1 to " + Coord.MAX_SIDE + " rows and columns");
		}
		for (String r : rows) {
			if (!r.matches("[#. ]*")) {
				throw new IllegalArgumentException("board rows may only hold '#', '.' and spaces: " + r);
			}
		}
		if (rows.stream().noneMatch(r -> r.indexOf('#') >= 0)) {
			throw new IllegalArgumentException("the board has no cells");
		}
	}

	public static Board square(int side) {
		return new Board(java.util.Collections.nCopies(side, "#".repeat(side)));
	}

	public int width() {
		return width(rows);
	}

	public int height() {
		return height(rows);
	}

	public boolean contains(Coord c) {
		return c.row() >= 0 && c.row() < rows.size() && c.col() >= 0 && c.col() < rows.get(c.row()).length()
				&& rows.get(c.row()).charAt(c.col()) == '#';
	}

	public List<Coord> cells() {
		List<Coord> out = new ArrayList<>();
		for (int r = 0; r < rows.size(); r++) {
			for (int c = 0; c < rows.get(r).length(); c++) {
				if (rows.get(r).charAt(c) == '#') {
					out.add(new Coord(c, r));
				}
			}
		}
		return out;
	}

	private static int width(List<String> rows) {
		return rows.stream().mapToInt(String::length).max().orElse(0);
	}

	private static int height(List<String> rows) {
		return rows.size();
	}
}
