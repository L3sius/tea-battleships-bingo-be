package com.teaclan.battleships.game;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.teaclan.battleships.challenge.Challenge;

/**
 * Everything fixed for one event: the board, the fleet each team places, the task list and the end time.
 *
 * @param endsAt when the game stops if no fleet has been sunk; null means it runs until one is
 * @param shop Port Sarim's prices and stock, and where gold comes from
 * @param bulletCap how many unspent bullets a team can hold; null means any number. {@link Command.SetBulletCap} puts
 *     it into the game, so a cap added mid-event leaves everything before it alone
 */
public record Rules(Board board, List<ShipSpec> fleet, Map<String, Challenge> tasks, Instant endsAt, Shop shop,
		Integer bulletCap) {

	/** Rules without a shop. */
	public Rules(Board board, List<ShipSpec> fleet, Map<String, Challenge> tasks, Instant endsAt) {
		this(board, fleet, tasks, endsAt, Shop.NONE);
	}

	/** Rules without a bullet cap. */
	public Rules(Board board, List<ShipSpec> fleet, Map<String, Challenge> tasks, Instant endsAt, Shop shop) {
		this(board, fleet, tasks, endsAt, shop, null);
	}

	/**
	 * One ship every team places. {@code key} is unique; {@code name} and {@code image} may repeat. {@code length} is
	 * how many cells it covers. {@code shape} draws its footprint at rotation 0, a row per string with {@code #} for a
	 * cell and {@code .} for a gap (a plus is {@code .#.}, {@code ###}, {@code .#.}); left out, the ship is a straight
	 * line of {@code length} lying across. Its image shows the ship in that pose.
	 */
	public record ShipSpec(String key, String name, int length, String image, List<String> shape) {
		public static final List<Integer> ROTATIONS = List.of(0, 90, 180, 270);

		public ShipSpec {
			if (shape == null || shape.isEmpty()) {
				shape = List.of("#".repeat(Math.max(length, 0)));
			} else {
				shape = List.copyOf(shape);
			}
		}

		/** A straight ship. */
		public ShipSpec(String key, String name, int length, String image) {
			this(key, name, length, image, null);
		}

		/**
		 * The cells the ship covers with the top-left corner of its footprint at {@code at}, turned {@code rotation}
		 * degrees clockwise from its shape, in reading order. A corner can be a gap (a plus has none of its own).
		 */
		public List<Coord> cells(Coord at, int rotation) {
			List<String> grid = shape;
			for (int turns = Math.floorMod(rotation / 90, 4); turns > 0; turns--) {
				grid = turned(grid);
			}
			List<Coord> out = new ArrayList<>();
			for (int r = 0; r < grid.size(); r++) {
				for (int c = 0; c < grid.get(r).length(); c++) {
					if (grid.get(r).charAt(c) == '#') {
						out.add(new Coord(at.col() + c, at.row() + r));
					}
				}
			}
			return out;
		}

		/** A quarter turn clockwise: the bottom row becomes the first column. */
		private static List<String> turned(List<String> grid) {
			int rows = grid.size();
			List<String> out = new ArrayList<>();
			for (int c = 0; c < grid.getFirst().length(); c++) {
				StringBuilder row = new StringBuilder();
				for (int r = rows - 1; r >= 0; r--) {
					row.append(grid.get(r).charAt(c));
				}
				out.add(row.toString());
			}
			return out;
		}

		List<String> problems() {
			List<String> out = new ArrayList<>();
			int width = shape.getFirst().length();
			if (width == 0 || shape.stream().anyMatch(r -> r.length() != width || !r.matches("[#.]+"))) {
				out.add("ship " + key + " needs a shape of equal rows of # and .");
				return out;
			}
			if (width > Coord.MAX_SIDE || shape.size() > Coord.MAX_SIDE) {
				out.add("ship " + key + " is too big");
			}
			long cells = shape.stream().mapToLong(r -> r.chars().filter(ch -> ch == '#').count()).sum();
			if (cells != length) {
				out.add("ship " + key + " has length " + length + " but its shape covers " + cells + " cells");
			}
			// The footprint's corner is where the ship is placed, so a blank edge row or column would shift it.
			boolean blankEdge = !shape.getFirst().contains("#") || !shape.getLast().contains("#")
					|| shape.stream().noneMatch(r -> r.charAt(0) == '#')
					|| shape.stream().noneMatch(r -> r.charAt(width - 1) == '#');
			if (blankEdge) {
				out.add("ship " + key + " has a blank edge in its shape");
			}
			return out;
		}
	}

	/** The one-cell boat Port Sarim's lifeboat launches. Not in any fleet config, so its key is reserved. */
	public static final ShipSpec LIFEBOAT = new ShipSpec("lifeboat", "Lifeboat", 1, "lifeboat-1.png");

	public Rules {
		fleet = List.copyOf(fleet);
		// Keeps challenges.json order, which is the order players see the list in. Map.copyOf would not.
		tasks = Collections.unmodifiableMap(new LinkedHashMap<>(tasks));
		List<String> problems = new ArrayList<>();
		Set<String> keys = new HashSet<>();
		for (ShipSpec s : fleet) {
			if (s.key() == null || !s.key().matches("[a-z0-9_-]+")) {
				problems.add("ship key must be a lowercase slug: " + s.key());
			} else if (s.key().equals(LIFEBOAT.key())) {
				problems.add("ship key " + s.key() + " is reserved for Port Sarim's lifeboat");
			} else if (!keys.add(s.key())) {
				problems.add("duplicate ship key " + s.key());
			}
			if (s.length() < 1) {
				problems.add("ship " + s.key() + " has a bad length");
			} else {
				problems.addAll(s.problems());
			}
		}
		if (fleet.isEmpty()) {
			problems.add("the fleet is empty");
		}
		if (fleet.stream().mapToInt(ShipSpec::length).sum() > board.cells().size()) {
			problems.add("the fleet does not fit on the board");
		}
		if (bulletCap != null && bulletCap < 1) {
			problems.add("the bullet cap must be at least 1");
		}
		if (shop == null) {
			shop = Shop.NONE;
		}
		problems.addAll(shop.problems(fleet.stream().map(ShipSpec::name).collect(Collectors.toSet())));
		if (!problems.isEmpty()) {
			throw new IllegalArgumentException(String.join("; ", problems));
		}
	}

	public ShipSpec ship(String key) {
		return fleet.stream().filter(s -> s.key().equals(key)).findFirst().orElse(null);
	}

	public int fleetCells() {
		return fleet.stream().mapToInt(ShipSpec::length).sum();
	}
}
