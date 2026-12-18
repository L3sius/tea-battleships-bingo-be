package com.teaclan.battleships.api;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.stereotype.Component;

import com.teaclan.battleships.engine.Store;
import com.teaclan.battleships.engine.StreamPayloads;
import com.teaclan.battleships.game.GameState;
import com.teaclan.battleships.game.Rules;

/**
 * The live stream's data, shaped exactly as the public endpoints return it, so a client can put it straight into what
 * it loaded from them. Task lists go out as the rows that changed: it remembers what each team's list looked like when
 * it last sent it. Only ever called under the game's lock.
 */
@Component
public class LivePayloads implements StreamPayloads {
	/** Each team's task rows as last sent, by task id. */
	private final Map<Integer, Map<String, Views.TaskView>> sent = new HashMap<>();

	@Override
	public Views.StateView state(GameState s, Rules r, long seq) {
		return Views.state(s, r, seq);
	}

	@Override
	public Map<Integer, List<?>> changedTasks(GameState s, Rules r, Collection<Integer> teams) {
		Map<Integer, List<?>> out = new TreeMap<>();
		for (int id : teams) {
			Map<String, Views.TaskView> before = sent.getOrDefault(id, Map.of());
			Map<String, Views.TaskView> now = rows(s, r, id);
			List<Views.TaskView> changed = now.values().stream().filter(t -> !t.equals(before.get(t.id()))).toList();
			sent.put(id, now);
			if (!changed.isEmpty()) {
				out.put(id, changed);
			}
		}
		return out;
	}

	@Override
	public void reset(GameState s, Rules r) {
		sent.clear();
		s.teams().forEach(t -> sent.put(t.id(), rows(s, r, t.id())));
	}

	@Override
	public Views.ActivityItem feedItem(GameState s, Store.ObservationRow row) {
		return Views.activity(s, row);
	}

	private static Map<String, Views.TaskView> rows(GameState s, Rules r, int team) {
		Map<String, Views.TaskView> byId = new LinkedHashMap<>();
		Views.tasks(s, r, s.team(team)).forEach(t -> byId.put(t.id(), t));
		return byId;
	}
}
