package com.teaclan.battleships.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import com.teaclan.battleships.challenge.ChallengeSet;
import com.teaclan.battleships.crew.ItemSources;
import com.teaclan.battleships.dink.IngestConfig;
import com.teaclan.battleships.game.Board;
import com.teaclan.battleships.game.Rules;
import com.teaclan.battleships.game.Shop;

/**
 * Loads the event's files from the config directory. Every file uses snake_case keys, like Tweetea's
 * {@code challenges.json}, and unknown keys are errors so a typo fails at startup instead of mid-event.
 */
public final class EventConfig {
	/** {@code game.json}. */
	public record GameFile(List<String> board, List<Rules.ShipSpec> fleet, Instant endsAt, Integer bulletCap) {
	}

	public static final ObjectMapper FILES = JsonMapper.builder()
			.propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
			.enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
			.build();

	private EventConfig() {
	}

	public static Rules rules(Path dir) {
		GameFile game = read(dir.resolve("game.json"), GameFile.class);
		ChallengeSet tasks = read(dir.resolve("challenges.json"), ChallengeSet.class);
		List<String> problems = tasks.problems();
		if (!problems.isEmpty()) {
			throw new IllegalStateException("challenges.json: " + String.join("; ", problems));
		}
		try {
			return new Rules(new Board(game.board()), game.fleet(), tasks.byId(), game.endsAt(), shop(dir),
					game.bulletCap());
		} catch (IllegalArgumentException e) {
			throw new IllegalStateException("game.json or shop.json: " + e.getMessage(), e);
		}
	}

	/** {@code shop.json}, or no shop when the event has none. */
	private static Shop shop(Path dir) {
		Path file = dir.resolve("shop.json");
		return Files.exists(file) ? read(file, Shop.class) : Shop.NONE;
	}

	public static IngestConfig ingest(Path dir) {
		return read(dir.resolve("ingest.json"), IngestConfig.class);
	}

	/** {@code item-sources.json}, or none: only the crew page reads it. */
	public static ItemSources itemSources(Path dir) {
		Path file = dir.resolve("item-sources.json");
		if (!Files.exists(file)) {
			return ItemSources.NONE;
		}
		try {
			return new ItemSources(FILES.readValue(file.toFile(), new TypeReference<Map<String, List<String>>>() {
			}));
		} catch (RuntimeException e) {
			throw new IllegalStateException("cannot read " + file + ": " + e.getMessage(), e);
		}
	}

	/** {@code dink-config.json}: the settings every player imports through Dink's dynamic config URL. */
	public static String dinkConfig(Path dir) {
		try {
			return Files.readString(dir.resolve("dink-config.json"));
		} catch (IOException e) {
			throw new IllegalStateException("cannot read " + dir.resolve("dink-config.json"), e);
		}
	}

	private static <T> T read(Path file, Class<T> type) {
		try {
			return FILES.readValue(file.toFile(), type);
		} catch (RuntimeException e) {
			throw new IllegalStateException("cannot read " + file + ": " + e.getMessage(), e);
		}
	}
}
