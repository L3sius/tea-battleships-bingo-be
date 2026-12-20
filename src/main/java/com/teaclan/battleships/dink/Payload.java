package com.teaclan.battleships.dink;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import com.teaclan.battleships.challenge.ClueTier;

/**
 * The fields of a Dink webhook payload the server uses. Ported from Tweetea's {@code dink.rs}; the payload reference
 * is Dink's {@code docs/json-examples.md}.
 */
public record Payload(String type, String playerName, boolean seasonalWorld, Integer regionId, JsonNode extra) {
	private static final ObjectMapper JSON = JsonMapper.builder().build();
	private static final Pattern LAP = Pattern.compile("\\s(?:lap|Total Ticket) count is", Pattern.CASE_INSENSITIVE);
	/**
	 * Dink takes a pet's name from the clan broadcast and strips only an " at 50 killcount." ending, so a broadcast
	 * that names the boss instead leaves it in: "Huberte from Hueycoatl.". No pet's own name has " from " in it.
	 */
	private static final Pattern PET_SOURCE = Pattern.compile("\\s+from\\s.*$");

	public static Payload parse(String body) {
		JsonNode root;
		try {
			root = JSON.readTree(body);
		} catch (RuntimeException e) {
			throw new IllegalArgumentException("not JSON: " + e.getMessage());
		}
		String type = text(root, "type");
		String player = text(root, "playerName");
		if (type == null || player == null) {
			throw new IllegalArgumentException("payload without type or playerName");
		}
		JsonNode seasonal = root.get("seasonalWorld");
		// Dink has sent this both as a boolean and as the string "true".
		boolean isSeasonal = seasonal != null
				&& (seasonal.isBoolean() ? seasonal.booleanValue() : "true".equalsIgnoreCase(seasonal.asString()));
		JsonNode region = root.get("regionId");
		Integer regionId = region != null && region.isNumber() ? region.intValue() : null;
		JsonNode extra = root.get("extra");
		return new Payload(type, player, isSeasonal, regionId, extra == null ? JSON.createObjectNode() : extra);
	}

	/** The observation this payload describes, or null for a type the game does not use. */
	public Observation observation() {
		return switch (type) {
			case "LOOT" -> new Observation.Loot(need("source"), items());
			case "CLUE" -> new Observation.Clue(clueTier(need("clueType")), items(), regionId);
			case "KILL_COUNT" -> {
				String time = text(extra, "time");
				// The payload has no lap field, only the game message: "Your Ardougne Rooftop lap count is: 200."
				String message = text(extra, "gameMessage");
				boolean lap = message != null && LAP.matcher(message).find();
				yield new Observation.KillCount(need("boss"), time == null ? null : seconds(time), lap);
			}
			case "SLAYER" -> {
				String monster = text(extra, "monster");
				String task = text(extra, "slayerTask");
				if (monster == null && task == null) {
					throw new IllegalArgumentException("slayer payload without a task");
				}
				yield new Observation.Slayer(monster != null ? monster : stripCount(task));
			}
			// A pet Dink cannot name (untradeable pets in some setups) needs an admin completion.
			case "PET" -> {
				String name = text(extra, "petName");
				yield name == null ? null : new Observation.Pet(petName(name));
			}
			case "COMBAT_ACHIEVEMENT" -> new Observation.CombatAchievement(need("task"));
			case "DEATH" -> {
				String killer = text(extra, "killerName");
				JsonNode pvp = extra.get("isPvp");
				yield new Observation.Death(
						killer == null || killer.isBlank() ? null : killer,
						pvp != null && pvp.isBoolean() && pvp.booleanValue());
			}
			default -> null;
		};
	}

	/** Loot taken from another player. */
	public boolean isPvpLoot() {
		return "LOOT".equals(type) && "player".equalsIgnoreCase(text(extra, "category"));
	}

	private String need(String key) {
		String value = text(extra, key);
		if (value == null) {
			throw new IllegalArgumentException(type + " payload without extra." + key);
		}
		return value;
	}

	private List<Drop> items() {
		JsonNode list = extra.get("items");
		List<Drop> out = new ArrayList<>();
		if (list == null || !list.isArray()) {
			return out;
		}
		for (JsonNode i : list) {
			String name = text(i, "name");
			if (name == null) {
				continue;
			}
			Long quantity = number(i.get("quantity"));
			Long price = number(i.get("priceEach"));
			out.add(new Drop(name, quantity == null ? 1 : quantity.intValue(), price == null ? 0 : price));
		}
		return out;
	}

	private static String text(JsonNode node, String key) {
		JsonNode v = node == null ? null : node.get(key);
		return v != null && v.isString() ? v.asString() : null;
	}

	/** Dink sends some numbers as strings, sometimes with thousands separators. */
	static Long number(JsonNode v) {
		if (v == null) {
			return null;
		}
		if (v.isNumber()) {
			return Math.max(0, v.longValue());
		}
		if (v.isString()) {
			try {
				return Long.parseLong(v.asString().replace(",", "").trim());
			} catch (NumberFormatException e) {
				return null;
			}
		}
		return null;
	}

	private static ClueTier clueTier(String s) {
		try {
			return ClueTier.valueOf(s.toUpperCase(Locale.ROOT));
		} catch (IllegalArgumentException e) {
			throw new IllegalArgumentException("unknown clue tier " + s);
		}
	}

	/** "Huberte from Hueycoatl." to "Huberte". A name's own full stop stays: "Vet'ion Jr.". */
	static String petName(String name) {
		return PET_SOURCE.matcher(name).replaceFirst("");
	}

	/** "82 Dust Devils" to "Dust Devils". */
	static String stripCount(String task) {
		return task.replaceFirst("^[0-9, ]+", "");
	}

	/** An ISO-8601 duration ("PT1H2M3.4S") in whole seconds, rounded up; null if it does not parse. */
	public static Integer seconds(String iso) {
		if (!iso.startsWith("PT")) {
			return null;
		}
		double total = 0;
		StringBuilder num = new StringBuilder();
		for (char c : iso.substring(2).toCharArray()) {
			double unit = switch (c) {
				case 'H' -> 3600;
				case 'M' -> 60;
				case 'S' -> 1;
				default -> 0;
			};
			if (unit == 0) {
				num.append(c);
				continue;
			}
			try {
				total += Double.parseDouble(num.toString()) * unit;
			} catch (NumberFormatException e) {
				return null;
			}
			num.setLength(0);
		}
		return num.isEmpty() ? (int) Math.ceil(total) : null;
	}
}
