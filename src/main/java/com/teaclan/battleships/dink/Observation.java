package com.teaclan.battleships.dink;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import com.teaclan.battleships.challenge.ClueTier;

/** A normalised in-game event, decoupled from the Dink payload format. Journaled, so keep it stable. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "kind")
@JsonSubTypes({
		@JsonSubTypes.Type(value = Observation.Loot.class, name = "loot"),
		@JsonSubTypes.Type(value = Observation.Clue.class, name = "clue"),
		@JsonSubTypes.Type(value = Observation.KillCount.class, name = "kill_count"),
		@JsonSubTypes.Type(value = Observation.Slayer.class, name = "slayer"),
		@JsonSubTypes.Type(value = Observation.Pet.class, name = "pet"),
		@JsonSubTypes.Type(value = Observation.CombatAchievement.class, name = "combat_achievement"),
		@JsonSubTypes.Type(value = Observation.Death.class, name = "death"),
})
public sealed interface Observation {
	record Loot(String source, List<Drop> items) implements Observation {
	}

	/** {@code region} is where the casket was opened. It answers a cryptic clue, so it never leaves the server. */
	record Clue(ClueTier tier, List<Drop> items, Integer region) implements Observation {
	}

	/** {@code seconds} is the kill time when Dink reports one, rounded up. */
	record KillCount(String boss, Integer seconds) implements Observation {
	}

	record Slayer(String task) implements Observation {
	}

	record Pet(String name) implements Observation {
	}

	record CombatAchievement(String task) implements Observation {
	}

	/** Stored for disputes and stats only. No task counts deaths. */
	record Death(String killer, boolean pvp) implements Observation {
	}

	/** The loot source, for exclusions and raid dedup; null for anything but loot. */
	@JsonIgnore
	default String lootSource() {
		return this instanceof Loot l ? l.source() : null;
	}
}
