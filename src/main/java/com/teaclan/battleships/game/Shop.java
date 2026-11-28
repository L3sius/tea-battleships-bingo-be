package com.teaclan.battleships.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Port Sarim, the shop, and where its gold comes from ({@code shop.json}). Gold is found while firing (salvage) and
 * paid out when one of your own ships sinks, so the team that is behind still has something to spend. Each item has a
 * price and a per-team stock for the whole game, with no restocks; an item missing from {@code items} is not for
 * sale.
 *
 * @param startingGold what each team holds when the game starts
 * @param sinkPayout gold to the owner when a ship of that name sinks; a name left out pays nothing
 */
public record Shop(int startingGold, Salvage salvage, Map<String, Integer> sinkPayout, Map<Item, Stock> items) {

	/** What is for sale. Each one's rules live in {@link Game}; the config only prices and tunes them. */
	public enum Item {
		/** Counts the ship cells in a square of the enemy's waters. */
		@JsonProperty("sonar") SONAR(Target.ENEMY),
		/** Closes a square of your own waters to enemy fire for a while. Public. */
		@JsonProperty("shield") SHIELD(Target.OWN),
		/** A fake one-cell ship in your own waters: a hit on it looks real until it is revealed. */
		@JsonProperty("decoy") DECOY(Target.OWN),
		/** The enemy's next shots may misfire, losing the bullet. */
		@JsonProperty("frozen_powder") FROZEN_POWDER(Target.NONE),
		/** The enemy's next shot that goes off lands on a random open cell instead of the one they aimed at. */
		@JsonProperty("snow_blind") SNOW_BLIND(Target.NONE),
		/** The next bullet the enemy earns comes to you instead. */
		@JsonProperty("plunder") PLUNDER(Target.NONE),
		/** Your next completed task gives an extra bullet. */
		@JsonProperty("double_down") DOUBLE_DOWN(Target.NONE),
		/** For a while, the enemy's tasks in one category stop counting. Public. */
		@JsonProperty("whiteout") WHITEOUT(Target.NONE),
		/** {@code size} of the enemy's open tasks, picked at random, need twice as much for the rest of the game. */
		@JsonProperty("sabotage") SABOTAGE(Target.NONE),
		/**
		 * When your next ship sinks, a one-cell lifeboat escapes to a random free cell within {@code size} of the
		 * wreck (anywhere, if none is free there). The enemy has to sink it too.
		 */
		@JsonProperty("lifeboat") LIFEBOAT(Target.NONE),
		/** One bullet fires a plus shape: the target and the four cells around it. */
		@JsonProperty("barrage") BARRAGE(Target.ENEMY);

		public enum Target {
			@JsonProperty("enemy") ENEMY,
			@JsonProperty("own") OWN,
			@JsonProperty("none") NONE
		}

		private final Target target;

		Item(Target target) {
			this.target = target;
		}

		public Target target() {
			return target;
		}

		/** The JSON key, which is also how the API names the item. */
		public String key() {
			return name().toLowerCase(Locale.ROOT);
		}

		public static Item of(String key) {
			for (Item i : values()) {
				if (i.key().equals(key)) {
					return i;
				}
			}
			return null;
		}
	}

	/** The chance and size of a find, per shot outcome. A decoy hit counts as a hit, so it can't give itself away. */
	public record Salvage(Find miss, Find hit) {
	}

	/** {@code chance} from 0 to 1; the gold is uniform from {@code min} to {@code max}. */
	public record Find(double chance, int min, int max) {
	}

	/**
	 * Price and stock for one item, plus the knobs it uses: {@code size} (sonar and shield square, tasks a sabotage doubles, how far a lifeboat
	 * may row), {@code hours}
	 * (shield duration, decoy reveal delay, whiteout length), {@code shots} and {@code chance} (frozen powder).
	 *
	 * @param stock how many a team may buy in the whole game
	 */
	public record Stock(int price, int stock, Integer size, Integer hours, Integer shots, Double chance) {
	}

	private static final Salvage NONE_SALVAGE = new Salvage(new Find(0, 0, 0), new Find(0, 0, 0));

	/** No shop: nothing for sale and no gold. Used when the event has no {@code shop.json}. */
	public static final Shop NONE = new Shop(0, NONE_SALVAGE, Map.of(), Map.of());

	public Shop {
		sinkPayout = sinkPayout == null ? Map.of() : Map.copyOf(sinkPayout);
		// Keeps shop.json order, which is the order the shop shows them in.
		items = items == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(items));
		if (salvage == null) {
			salvage = NONE_SALVAGE;
		}
	}

	public Stock stock(Item item) {
		return items.get(item);
	}

	/** How many more a team that has already bought {@code bought} of it may buy. */
	public static int left(Stock stock, int bought) {
		return Math.max(0, stock.stock() - bought);
	}

	/** Everything wrong with this shop for {@code fleet}; empty when it is fine. */
	public List<String> problems(Set<String> shipNames) {
		List<String> out = new ArrayList<>();
		if (startingGold < 0) {
			out.add("starting_gold must not be negative");
		}
		check(out, "salvage.miss", salvage.miss());
		check(out, "salvage.hit", salvage.hit());
		sinkPayout.forEach((name, gold) -> {
			if (!shipNames.contains(name)) {
				out.add("sink_payout names " + name + ", which is not in the fleet");
			}
			if (gold == null || gold < 0) {
				out.add("sink_payout for " + name + " must not be negative");
			}
		});
		items.forEach((item, s) -> {
			String k = item.key();
			if (s.price() < 0 || s.stock() < 1) {
				out.add(k + " needs a price of 0 or more and a stock of 1 or more");
			}
			switch (item) {
				case SONAR, SABOTAGE, LIFEBOAT -> requireAtLeast(out, k, "size", s.size(), 1);
				case SHIELD -> {
					requireAtLeast(out, k, "size", s.size(), 1);
					requireAtLeast(out, k, "hours", s.hours(), 1);
				}
				case DECOY, WHITEOUT -> requireAtLeast(out, k, "hours", s.hours(), 1);
				case FROZEN_POWDER -> {
					requireAtLeast(out, k, "shots", s.shots(), 1);
					requireChance(out, k, s.chance());
				}
				default -> {
				}
			}
		});
		return out;
	}

	private static void check(List<String> out, String where, Find f) {
		if (f == null) {
			out.add(where + " is missing");
			return;
		}
		if (f.chance() < 0 || f.chance() > 1 || f.min() < 0 || f.max() < f.min()) {
			out.add(where + " needs a chance from 0 to 1 and 0 <= min <= max");
		}
	}

	private static void requireAtLeast(List<String> out, String item, String field, Integer v, int min) {
		if (v == null || v < min) {
			out.add(item + "." + field + " must be at least " + min);
		}
	}

	private static void requireChance(List<String> out, String item, Double v) {
		if (v == null || v < 0 || v > 1) {
			out.add(item + ".chance must be from 0 to 1");
		}
	}
}
