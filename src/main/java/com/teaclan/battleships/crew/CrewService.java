package com.teaclan.battleships.crew;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.teaclan.battleships.dink.Names;
import com.teaclan.battleships.dink.Observation;
import com.teaclan.battleships.engine.GameService;
import com.teaclan.battleships.engine.Journal;
import com.teaclan.battleships.engine.Store;

/** Gathers what the crew page needs: recent Dink events from the store, presence, and the game under its lock. */
@Service
public class CrewService {
	private final GameService game;
	private final Store store;
	private final PresenceTracker presence;
	private final Map<String, Places> places;

	public CrewService(GameService game, Store store, PresenceTracker presence, ItemSources wiki) {
		this.game = game;
		this.store = store;
		this.presence = presence;
		this.places = Crew.places(game.rules(), wiki);
	}

	public Crew.View view() {
		Instant now = Instant.now();
		Map<String, List<Activity.Seen>> recent = new HashMap<>();
		for (Store.Recent r : store.observationsSince(now.minus(Crew.WINDOW))) {
			recent.computeIfAbsent(Names.norm(r.rsn()), k -> new ArrayList<>()).add(seen(r));
		}
		Map<String, Activity.Seen> latest = new HashMap<>();
		for (Store.Recent r : store.latestObservations()) {
			latest.put(Names.norm(r.rsn()), seen(r));
		}
		return game.read(state -> Crew.build(state, game.rules(), places, recent, latest, presence::of, now));
	}

	private static Activity.Seen seen(Store.Recent r) {
		return new Activity.Seen(r.at(), Journal.read(r.observation(), Observation.class));
	}
}
