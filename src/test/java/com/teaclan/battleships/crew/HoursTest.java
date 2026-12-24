package com.teaclan.battleships.crew;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.teaclan.battleships.TestData;
import com.teaclan.battleships.engine.Store;
import com.teaclan.battleships.game.Board;
import com.teaclan.battleships.game.Command;
import com.teaclan.battleships.game.Coord;
import com.teaclan.battleships.game.Game;
import com.teaclan.battleships.game.GameState;
import com.teaclan.battleships.game.Rules;

class HoursTest {
	private static final Instant T0 = Instant.parse("2027-01-01T12:00:00Z");

	private static Instant at(int minutes) {
		return T0.plus(Duration.ofMinutes(minutes));
	}

	private static Store.Post post(String rsn, String type, int minutes) {
		return new Store.Post(rsn, type, at(minutes));
	}

	private static long minutes(List<Hours.Session> sessions, int from, int to) {
		return Hours.played(sessions, at(from), at(to)).toMinutes();
	}

	@Test
	void aSessionRunsFromLoginToLogout() {
		var sessions = Hours.sessions(List.of(post("A", "LOGIN", 0), post("A", "LOOT", 30), post("A", "LOGOUT", 90)),
				at(600));
		assertThat(minutes(sessions, 0, 600)).isEqualTo(90);
	}

	@Test
	void aQuietSessionStillCountsUpToItsLogout() {
		// Three hours of skilling with nothing worth a post.
		var sessions = Hours.sessions(List.of(post("A", "LOGIN", 0), post("A", "LOGOUT", 180)), at(600));
		assertThat(minutes(sessions, 0, 600)).isEqualTo(180);
	}

	@Test
	void aCrashEndsTheSessionShortlyAfterItsLastPost() {
		var crashed = Hours.sessions(List.of(post("A", "LOGIN", 0), post("A", "LOOT", 60), post("A", "LOGIN", 300),
				post("A", "LOGOUT", 320)), at(600));
		assertThat(minutes(crashed, 0, 600)).isEqualTo(70 + 20);
		// Logging straight back in ends the old session at the new login.
		var quick = Hours.sessions(List.of(post("A", "LOGIN", 0), post("A", "LOOT", 60), post("A", "LOGIN", 63),
				post("A", "LOGOUT", 70)), at(600));
		assertThat(minutes(quick, 0, 600)).isEqualTo(70);
	}

	@Test
	void postsWithoutALoginStillMakeASession() {
		var sessions = Hours.sessions(List.of(post("A", "LOOT", 0), post("A", "LOOT", 40), post("A", "LOGOUT", 50)),
				at(600));
		assertThat(minutes(sessions, 0, 600)).isEqualTo(50);
	}

	@Test
	void anOpenSessionWaitsShortlyAfterItsLastPost() {
		var posts = List.of(post("A", "LOGIN", 0), post("A", "LOOT", 100));
		assertThat(minutes(Hours.sessions(posts, at(105)), 0, 105)).isEqualTo(105);
		assertThat(minutes(Hours.sessions(posts, at(112)), 0, 112)).isEqualTo(110);
		// Closed with X: the total stays put instead of climbing for an hour and dropping back.
		assertThat(minutes(Hours.sessions(posts, at(400)), 0, 400)).isEqualTo(110);
	}

	@Test
	void theNextPostFillsInALongKill() {
		var posts = List.of(post("A", "LOGIN", 0), post("A", "KILL_COUNT", 100), post("A", "KILL_COUNT", 112));
		assertThat(minutes(Hours.sessions(posts, at(112)), 0, 112)).isEqualTo(112);
	}

	@Test
	void aSilenceLongerThanTheGameAllowsIsNotPlaying() {
		// Closed with X, and the next LOGIN never arrived: a drop the next day is a new session.
		var overnight = Hours.sessions(List.of(post("A", "LOGIN", 0), post("A", "PET", 60), post("A", "LOOT", 1260),
				post("A", "LOGOUT", 1290)), at(2000));
		assertThat(minutes(overnight, 0, 2000)).isEqualTo(70 + 30);
		var lateLogout = Hours.sessions(List.of(post("A", "LOOT", 0), post("A", "LOGOUT", 361)), at(600));
		assertThat(minutes(lateLogout, 0, 600)).isEqualTo(10);
		var sixHours = Hours.sessions(List.of(post("A", "LOGIN", 0), post("A", "LOGOUT", 360)), at(600));
		assertThat(minutes(sixHours, 0, 600)).as("a full session without a post").isEqualTo(360);
	}

	@Test
	void onlyTheGameWindowCountsAndOverlapsCountOnce() {
		var main = Hours.sessions(List.of(post("A", "LOGIN", -60), post("A", "LOGOUT", 60)), at(600));
		var alt = Hours.sessions(List.of(post("B", "LOGIN", 30), post("B", "LOGOUT", 120)), at(600));
		assertThat(minutes(main, 0, 600)).as("before the start counts for nothing").isEqualTo(60);
		var both = new java.util.ArrayList<>(main);
		both.addAll(alt);
		assertThat(minutes(both, 0, 600)).as("main and alt at once are one player's time").isEqualTo(120);
		assertThat(minutes(both, 0, 90)).as("nor after the end").isEqualTo(90);
	}

	@Test
	void theViewAddsAltsToTheirMainAndPlayersToTheirTeam() {
		Rules rules = new Rules(Board.square(6), List.of(new Rules.ShipSpec("boat", "Boat", 1, null)),
				TestData.challenges().byId(), null);
		GameState s = new GameState();
		List.<Command>of(new Command.CreateTeam("Red", "red-hash"), new Command.CreateTeam("Blue", "blue-hash"),
				new Command.AddMember(0, "Alice"), new Command.AddAccount(0, "Alice", "Alice"),
				new Command.AddAccount(0, "Alice", "Alice Alt"), new Command.AddMember(0, "Dan"),
				new Command.AddAccount(0, "Dan", "Dan"), new Command.AddMember(1, "Bob"),
				new Command.AddAccount(1, "Bob", "Bob")).forEach(c -> Game.handle(s, rules, c, T0));
		var posts = Map.of(
				"alice", List.of(post("Alice", "LOGIN", 0), post("Alice", "LOGOUT", 60)),
				"alice alt", List.of(post("Alice Alt", "LOGIN", 60), post("Alice Alt", "LOGOUT", 90)),
				"bob", List.of(post("Bob", "LOGIN", 0), post("Bob", "LOGOUT", 30)));

		var before = HoursService.build(s, posts, null, null);
		assertThat(before.teams().getFirst().seconds()).as("nothing counts before the start").isZero();

		var view = HoursService.build(s, posts, at(0), at(600));
		var red = view.teams().getFirst();
		assertThat(red.players()).extracting(HoursService.PlayerHours::name, HoursService.PlayerHours::seconds)
				.containsExactly(org.assertj.core.groups.Tuple.tuple("Alice", 90 * 60L),
						org.assertj.core.groups.Tuple.tuple("Dan", 0L));
		assertThat(red.seconds()).isEqualTo(90 * 60L);
		assertThat(view.teams().get(1).seconds()).isEqualTo(30 * 60L);
	}
}
