package com.teaclan.battleships.crew;

import java.time.Duration;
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
	/**
	 * How long an answer is reused. Every open board polls it, so a crowd watching would otherwise each cost a read;
	 * shared, they cost one every few seconds, and the page only polls every 30 s anyway.
	 */
	static final Duration FRESH = Duration.ofSeconds(5);

	private final GameService game;
	private final Store store;
	private final PresenceTracker presence;
	private final Map<String, Places> places;
	private Crew.View cached;
	private Instant cachedAt;

	public CrewService(GameService game, Store store, PresenceTracker presence, ItemSources wiki) {
		this.game = game;
		this.store = store;
		this.presence = presence;
		this.places = Crew.places(game.rules(), wiki);
	}

	public synchronized Crew.View view() {
		Instant now = Instant.now();
		if (cached == null || cachedAt.plus(FRESH).isBefore(now)) {
			cached = build(now);
			cachedAt = now;
		}
		return cached;
	}

	private Crew.View build(Instant now) {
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
