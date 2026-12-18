package com.teaclan.battleships.crew;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.teaclan.battleships.dink.Names;
import com.teaclan.battleships.engine.GameService;
import com.teaclan.battleships.engine.Store;
import com.teaclan.battleships.game.GameState;

/** Hours played by every player and team during the game, from the Dink inbox; see {@link Hours}. */
@Service
public class HoursService {
	/** How long an answer is reused: it reads every post of the game, and nobody needs it to the second. */
	static final Duration FRESH = Duration.ofMinutes(1);
	/** How far before the start to look for the LOGIN of a session that was already going. */
	static final Duration LEAD = Duration.ofHours(12);

	/** {@code since} and {@code until} are the game's window, null before the start. Players most hours first. */
	public record View(Instant since, Instant until, List<TeamHours> teams) {
	}

	public record TeamHours(int id, String name, long seconds, List<PlayerHours> players) {
	}

	public record PlayerHours(String name, long seconds) {
	}

	private final GameService game;
	private final Store store;
	private View cached;
	private Instant cachedAt;

	public HoursService(GameService game, Store store) {
		this.game = game;
		this.store = store;
	}

	public synchronized View view() {
		Instant now = Instant.now();
		if (cached == null || cachedAt.plus(FRESH).isBefore(now)) {
			cached = build(now);
			cachedAt = now;
		}
		return cached;
	}

	private View build(Instant now) {
		record Window(Instant since, Instant until) {
		}
		Window w = game.read(s -> s.phase() == GameState.Phase.SETUP ? null
				: new Window(s.startedAt(), s.finishedAt() != null ? s.finishedAt() : now));
		Map<String, List<Store.Post>> byAccount = new HashMap<>();
		if (w != null) {
			for (Store.Post p : store.postsSince(w.since().minus(LEAD))) {
				byAccount.computeIfAbsent(Names.norm(p.rsn()), k -> new ArrayList<>()).add(p);
			}
		}
		return game.read(s -> build(s, byAccount, w == null ? null : w.since(), w == null ? null : w.until()));
	}

	/** Pure, for tests: {@code byAccount} holds each account's posts, oldest first, keyed by normalised RSN. */
	static View build(GameState s, Map<String, List<Store.Post>> byAccount, Instant since, Instant until) {
		List<TeamHours> teams = new ArrayList<>();
		for (GameState.Team t : s.teams()) {
			List<PlayerHours> players = new ArrayList<>();
			for (GameState.Member m : t.members()) {
				long seconds = 0;
				if (since != null) {
					List<Hours.Session> sessions = new ArrayList<>();
					for (String rsn : m.accounts()) {
						sessions.addAll(Hours.sessions(byAccount.getOrDefault(Names.norm(rsn), List.of()), until));
					}
					seconds = Hours.played(sessions, since, until).toSeconds();
				}
				players.add(new PlayerHours(m.name(), seconds));
			}
			players.sort(Comparator.comparingLong(PlayerHours::seconds).reversed().thenComparing(PlayerHours::name));
			teams.add(new TeamHours(t.id(), t.name(), players.stream().mapToLong(PlayerHours::seconds).sum(), players));
		}
		return new View(since, until, teams);
	}
}
