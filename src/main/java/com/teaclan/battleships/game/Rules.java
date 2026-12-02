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
 */
public record Rules(Board board, List<ShipSpec> fleet, Map<String, Challenge> tasks, Instant endsAt, Shop shop) {

	/** Rules without a shop. */
	public Rules(Board board, List<ShipSpec> fleet, Map<String, Challenge> tasks, Instant endsAt) {
		this(board, fleet, tasks, endsAt, Shop.NONE);
	}

	/** One ship every team places. {@code key} is unique; {@code name} and {@code image} may repeat. */
	public record ShipSpec(String key, String name, int length, String image) {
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
			if (s.length() < 1 || s.length() > Coord.MAX_SIDE) {
				problems.add("ship " + s.key() + " has a bad length");
			}
		}
		if (fleet.isEmpty()) {
			problems.add("the fleet is empty");
		}
		if (fleet.stream().mapToInt(ShipSpec::length).sum() > board.cells().size()) {
			problems.add("the fleet does not fit on the board");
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
