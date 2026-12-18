package com.teaclan.battleships.engine;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import com.teaclan.battleships.game.GameState;
import com.teaclan.battleships.game.Rules;

/**
 * What the live stream carries besides the events, so a client can apply an update instead of refetching: the public
 * state, the task rows that moved and each accepted Dink post. Built by the public views ({@code api}), always under
 * the game's lock.
 */
public interface StreamPayloads {
	/** The public state, as {@code GET /state} shows it. */
	Object state(GameState s, Rules r, long seq);

	/**
	 * The rows of these teams' task lists that differ from the last ones sent (or remembered by {@link #reset}), by
	 * team id. Teams with no change are left out.
	 */
	Map<Integer, List<?>> changedTasks(GameState s, Rules r, Collection<Integer> teams);

	/** Remembers every team's task list as it stands, so the next {@link #changedTasks} compares against it. */
	void reset(GameState s, Rules r);

	/** One accepted Dink post, as {@code GET /feed} shows it. */
	Object feedItem(GameState s, Store.ObservationRow row);
}
