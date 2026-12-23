package com.teaclan.battleships.game;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * What a command changed. Changes only a team may see (its ships, task progress, bullets) produce {@link TeamUpdated},
 * which names the team and nothing else, so a client knows to refetch {@code /team/me} or that team's tasks. Every
 * event goes out on the public stream.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
		@JsonSubTypes.Type(value = Event.TeamUpdated.class, name = "team_updated"),
		@JsonSubTypes.Type(value = Event.RosterChanged.class, name = "roster_changed"),
		@JsonSubTypes.Type(value = Event.RulesChanged.class, name = "rules_changed"),
		@JsonSubTypes.Type(value = Event.GameStarted.class, name = "game_started"),
		@JsonSubTypes.Type(value = Event.TaskCompleted.class, name = "task_completed"),
		@JsonSubTypes.Type(value = Event.ShotFired.class, name = "shot_fired"),
		@JsonSubTypes.Type(value = Event.GameFinished.class, name = "game_finished"),
		@JsonSubTypes.Type(value = Event.PortSarim.class, name = "port_sarim"),
})
public sealed interface Event {
	/** Private state of {@code team} changed. */
	record TeamUpdated(int team) implements Event {
	}

	/** Team names or members changed. */
	record RosterChanged(int team) implements Event {
	}

	/** The bullet cap changed. */
	record RulesChanged() implements Event {
	}

	record GameStarted(Instant at) implements Event {
	}

	/** {@code by} is the member credited, or null. */
	record TaskCompleted(int team, String task, String name, String by, Instant at) implements Event {
	}

	/**
	 * {@code result} is miss, hit or sunk. {@code ship} and {@code cells} are set only on sunk, so a hit never says
	 * which ship it struck.
	 */
	record ShotFired(int attacker, int target, Coord coord, GameState.Shot.Result result, String ship,
			List<Coord> cells, long seed, Instant at) implements Event {
	}

	/** A new line in Port Sarim's public log. */
	record PortSarim(GameState.Entry entry) implements Event {
	}

	/** {@code winner} is null after a draw. {@code reason} is fleet_sunk, time_up or ended_by_admin. */
	record GameFinished(Integer winner, String reason, Instant at) implements Event {
	}
}
