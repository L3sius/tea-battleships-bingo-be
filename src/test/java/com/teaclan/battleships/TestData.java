package com.teaclan.battleships;

import java.nio.file.Path;
import java.util.List;

import com.teaclan.battleships.challenge.Challenge;
import com.teaclan.battleships.challenge.ChallengeSet;
import com.teaclan.battleships.challenge.Criterion;
import com.teaclan.battleships.config.EventConfig;
import com.teaclan.battleships.dink.Drop;
import com.teaclan.battleships.dink.Observation;

/**
 * Fixtures shared by the tests. {@code CONFIG} is a test copy of the event files with Tweetea's example challenges,
 * so tests don't move when the real task pool in {@code config/} changes.
 */
public final class TestData {
	public static final Path CONFIG = Path.of("src/test/resources/test-config");
	/** The event files the app ships with. */
	public static final Path SHIPPED_CONFIG = Path.of("config");

	private TestData() {
	}

	public static ChallengeSet challenges() {
		return EventConfig.FILES.readValue(CONFIG.resolve("challenges.json").toFile(), ChallengeSet.class);
	}

	public static Challenge challenge(String id) {
		return challenges().challenges().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
	}

	public static Criterion criterion(String id) {
		return challenge(id).criterion();
	}

	public static Drop drop(String name, int quantity, long priceEach) {
		return new Drop(name, quantity, priceEach);
	}

	public static Observation.Loot loot(String source, Drop... items) {
		return new Observation.Loot(source, List.of(items));
	}
}
