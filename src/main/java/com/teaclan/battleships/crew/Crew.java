package com.teaclan.battleships.crew;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import com.teaclan.battleships.challenge.Challenge;
import com.teaclan.battleships.dink.Names;
import com.teaclan.battleships.game.GameState;
import com.teaclan.battleships.game.GameState.Member;
import com.teaclan.battleships.game.GameState.TaskProgress;
import com.teaclan.battleships.game.Rules;

/**
 * The crew page: every player on both teams, whether they're playing, what they've been doing lately and which of
 * their team's open tasks that helps. Public, like the activity feed it is read from.
 */
public final class Crew {
	/** How far back "lately" reaches. */
	public static final Duration WINDOW = Duration.ofMinutes(30);
	/** Activities shown per player: the main one and, for a mixed session, the runner-up. */
	static final int ACTIVITIES = 2;

	public record View(int windowMinutes, List<TeamView> teams) {
	}

	public record TeamView(int id, String name, List<Player> players) {
	}

	/**
	 * @param status active, online or offline (see {@link Presence})
	 * @param activities what the player did in the window, busiest first; empty when nothing
	 * @param last when the window is empty, the player's latest activity however old, else null
	 * @param credits the latest drops that moved a task, newest first
	 */
	public record Player(String name, List<String> accounts, String status, Instant lastSeen, Integer world,
			List<Doing> activities, Doing last, List<GameState.Credit> credits) {
	}

	/** An {@link Activity} and the open tasks it helps, most specific first. */
	public record Doing(String kind, String label, int count, Instant since, Instant at, List<Help> helps) {
	}

	public record Help(String id, String name, int done, int target) {
	}

	private Crew() {
	}

	/**
	 * @param recent each account's events in the window, oldest first, keyed by normalised RSN
	 * @param latest each account's latest event however old, keyed by normalised RSN
	 * @param places where each task can be worked on, by task id
	 */
	public static View build(GameState state, Rules rules, Map<String, Places> places,
			Map<String, List<Activity.Seen>> recent, Map<String, Activity.Seen> latest, Function<String, Presence> presence,
			Instant now) {
		// The tasks are secret until the start, so nothing can say which ones an activity helps.
		boolean secret = state.phase() == GameState.Phase.SETUP;
		List<TeamView> teams = new ArrayList<>();
		for (GameState.Team t : state.teams()) {
			List<Player> players = new ArrayList<>();
			for (Member m : t.members()) {
				List<Activity.Seen> seen = new ArrayList<>();
				Activity.Seen newest = null;
				List<Presence> accounts = new ArrayList<>();
				for (String rsn : m.accounts()) {
					seen.addAll(recent.getOrDefault(Names.norm(rsn), List.of()));
					Activity.Seen l = latest.get(Names.norm(rsn));
					if (l != null && (newest == null || l.at().isAfter(newest.at()))) {
						newest = l;
					}
					accounts.add(presence.apply(rsn));
				}
				seen.sort(Comparator.comparing(Activity.Seen::at));
				List<Doing> doing = Activity.of(seen, ACTIVITIES).stream()
						.map(a -> doing(a, t, rules, places, now, secret)).toList();
				Doing last = doing.isEmpty() && newest != null
						? Activity.of(List.of(newest), 1).stream().findFirst().map(a -> doing(a, t, rules, places, now, secret))
								.orElse(null)
						: null;
				Presence p = Presence.best(accounts, now);
				players.add(new Player(m.name(), m.accounts(), p.status(now).name().toLowerCase(Locale.ROOT),
						p.lastSeen(), p.world(), doing, last, m.credits()));
			}
			// Who's playing first, then whoever was seen last.
			players.sort(Comparator.comparing((Player x) -> Presence.Status.valueOf(x.status().toUpperCase(Locale.ROOT)))
					.thenComparing(Player::lastSeen, Comparator.nullsLast(Comparator.reverseOrder()))
					.thenComparing(Player::name));
			teams.add(new TeamView(t.id(), t.name(), players));
		}
		return new View((int) WINDOW.toMinutes(), teams);
	}

	/**
	 * The team's open tasks {@code a} helps. Ranked as a drop is awarded: the task with the fewest places first (it's
	 * the most about this activity), then the one closest to done, then pool order. So "Awakener's orbs" leads and
	 * "Any boss pet", which every boss helps, trails.
	 */
	private static Doing doing(Activity a, GameState.Team team, Rules rules, Map<String, Places> places, Instant now,
			boolean secret) {
		record Ranked(Help help, int breadth, double along, int order) {
		}
		List<Ranked> helps = new ArrayList<>();
		int order = 0;
		Map<String, TaskProgress> progress = team.tasks();
		for (Challenge config : secret ? List.<Challenge>of() : rules.tasks().values()) {
			order++;
			Challenge task = team.task(config);
			Places at = places.get(task.id());
			TaskProgress p = progress.get(task.id());
			// A whited-out task takes nothing right now, so it helps nothing either.
			if (at == null || (p != null && p.completions() > 0) || team.whitedOut(task.category(), now)
					|| !a.helps(at)) {
				continue;
			}
			Map<String, Integer> counts = p == null ? Map.of() : p.counts();
			helps.add(new Ranked(new Help(task.id(), task.name(), p == null ? 0 : p.done(), task.target()),
					at.breadth(), task.progress(counts), order));
		}
		helps.sort(Comparator.comparingInt(Ranked::breadth)
				.thenComparing(Comparator.comparingDouble(Ranked::along).reversed())
				.thenComparingInt(Ranked::order));
		return new Doing(a.kind(), a.label(), a.count(), a.since(), a.at(),
				helps.stream().map(Ranked::help).toList());
	}

	/** Where every task can be worked on, by id. Worked out once at startup. */
	public static Map<String, Places> places(Rules rules, ItemSources wiki) {
		Map<String, Places> out = new HashMap<>();
		rules.tasks().forEach((id, task) -> out.put(id, Places.of(task.criterion(), wiki)));
		return out;
	}
}
