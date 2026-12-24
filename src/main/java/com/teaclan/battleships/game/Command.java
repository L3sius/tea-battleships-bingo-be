package com.teaclan.battleships.game;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import com.teaclan.battleships.dink.Observation;

/**
 * Everything that can change the game. Accepted commands are journaled as JSON and replayed on startup, so a field may
 * be added with a default but never renamed or removed.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
		@JsonSubTypes.Type(value = Command.CreateTeam.class, name = "create_team"),
		@JsonSubTypes.Type(value = Command.RenameTeam.class, name = "rename_team"),
		@JsonSubTypes.Type(value = Command.SetTeamCode.class, name = "set_team_code"),
		@JsonSubTypes.Type(value = Command.AddMember.class, name = "add_member"),
		@JsonSubTypes.Type(value = Command.RemoveMember.class, name = "remove_member"),
		@JsonSubTypes.Type(value = Command.RenameMember.class, name = "rename_member"),
		@JsonSubTypes.Type(value = Command.AddAccount.class, name = "add_account"),
		@JsonSubTypes.Type(value = Command.RemoveAccount.class, name = "remove_account"),
		@JsonSubTypes.Type(value = Command.PlaceShip.class, name = "place_ship"),
		@JsonSubTypes.Type(value = Command.RemoveShip.class, name = "remove_ship"),
		@JsonSubTypes.Type(value = Command.StartGame.class, name = "start_game"),
		@JsonSubTypes.Type(value = Command.EndGame.class, name = "end_game"),
		@JsonSubTypes.Type(value = Command.CompleteTask.class, name = "complete_task"),
		@JsonSubTypes.Type(value = Command.AddProgress.class, name = "add_progress"),
		@JsonSubTypes.Type(value = Command.Fire.class, name = "fire"),
		@JsonSubTypes.Type(value = Command.Observe.class, name = "observe"),
		@JsonSubTypes.Type(value = Command.Buy.class, name = "buy"),
		@JsonSubTypes.Type(value = Command.AdjustGold.class, name = "adjust_gold"),
		@JsonSubTypes.Type(value = Command.ResetShop.class, name = "reset_shop"),
		@JsonSubTypes.Type(value = Command.SetBulletCap.class, name = "set_bullet_cap"),
		@JsonSubTypes.Type(value = Command.Tick.class, name = "tick"),
})
public sealed interface Command {
	/** Only the hash of a team code is ever journaled; the code itself is shown once to the admin. */
	record CreateTeam(String name, String codeHash) implements Command {
	}

	record RenameTeam(int team, String name) implements Command {
	}

	record SetTeamCode(int team, String codeHash) implements Command {
	}

	record AddMember(int team, String name) implements Command {
	}

	record RemoveMember(int team, String name) implements Command {
	}

	/** {@code name} is what {@code member} is called from now on; everything they did moves along. */
	record RenameMember(int team, String member, String name) implements Command {
	}

	/** Links an RSN (main or alt) to a member. */
	record AddAccount(int team, String member, String rsn) implements Command {
	}

	record RemoveAccount(int team, String rsn) implements Command {
	}

	/**
	 * Placing a ship that is already placed moves it. {@code at} is the top-left corner of its footprint and
	 * {@code rotation} the degrees it turns clockwise from its shape: 0, 90, 180 or 270.
	 */
	record PlaceShip(int team, String ship, Coord at, int rotation) implements Command {
		/**
		 * Also reads entries journaled before ships had shapes, which named the {@code bow} and an {@code orientation}
		 * of {@code h} or {@code v}. A straight ship's bow is its top-left corner, and running down is a quarter turn.
		 */
		@JsonCreator
		static PlaceShip read(@JsonProperty("team") int team, @JsonProperty("ship") String ship,
				@JsonProperty("at") Coord at, @JsonProperty("rotation") Integer rotation, @JsonProperty("bow") Coord bow,
				@JsonProperty("orientation") String orientation) {
			if (at == null && bow != null) {
				return new PlaceShip(team, ship, bow, "v".equals(orientation) ? 90 : 0);
			}
			return new PlaceShip(team, ship, at, rotation == null ? 0 : rotation);
		}
	}

	record RemoveShip(int team, String ship) implements Command {
	}

	record StartGame() implements Command {
	}

	/** Stops the game now and scores it as if the end time had passed. */
	record EndGame() implements Command {
	}

	/** The admin fallback for anything Dink misses. {@code member} is optional credit. */
	record CompleteTask(int team, String task, String member) implements Command {
	}

	/**
	 * The admin fallback for a drop Dink missed on a task that needs several: adds {@code amount} under {@code key}
	 * (an item, boss or part, as the task lists them; null for an open-ended task) and completes the task if that
	 * reaches its target. {@code member} is optional credit.
	 */
	record AddProgress(int team, String task, String key, int amount, String member) implements Command {
	}

	/** {@code seed} picks the shot animation, so every viewer sees the same one. */
	record Fire(int team, Coord coord, long seed) implements Command {
	}

	record Observe(String rsn, Observation observation) implements Command {
	}

	/**
	 * Buys {@code item} at Port Sarim and uses it at once. {@code target} is a cell for the items that aim (null for
	 * the rest); {@code category} is the task category a whiteout blocks (null for the rest); {@code seed} decides
	 * every roll the item makes, so a replay gives the same result. {@code free} is an admin's gift: no gold, no stock.
	 */
	record Buy(int team, String item, Coord target, long seed, boolean free, String category) implements Command {
		public Buy(int team, String item, Coord target, long seed) {
			this(team, item, target, seed, false, null);
		}

		public Buy(int team, String item, Coord target, long seed, boolean free) {
			this(team, item, target, seed, free, null);
		}
	}

	/** An admin adds (or, with a negative amount, takes) gold. */
	record AdjustGold(int team, int amount) implements Command {
	}

	/**
	 * An admin clears part of a team's Port Sarim state: {@code shields}, {@code decoys} (those not yet hit),
	 * {@code frozen_powder} (on its cannon), {@code snow_blind}, {@code plunder} (waiting for its next bullet),
	 * {@code double_down}, {@code whiteout} (the blocks on its tasks) or {@code sabotage} (the doubling on its
	 * tasks) or {@code lifeboat} (one still waiting for a wreck).
	 */
	record ResetShop(int team, String what) implements Command {
	}

	/**
	 * From now on a team holds at most {@code cap} unspent bullets (null: any number). The server journals it when it
	 * starts on a config with another cap than the game has, so a replay applies the cap from that moment and never to
	 * the bullets earned before it.
	 */
	record SetBulletCap(Integer cap) implements Command {
	}

	/** Checks the end time. Journaled only when it ends the game. */
	record Tick() implements Command {
	}
}
