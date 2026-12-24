package com.teaclan.battleships.game;

import static com.teaclan.battleships.TestData.drop;
import static com.teaclan.battleships.TestData.loot;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.assertj.core.groups.Tuple.tuple;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.teaclan.battleships.TestData;
import com.teaclan.battleships.challenge.ClueTier;
import com.teaclan.battleships.dink.Observation;
import com.teaclan.battleships.game.GameState.Phase;
import com.teaclan.battleships.game.GameState.Shot;

class GameTest {
	private static final Instant T0 = Instant.parse("2027-01-01T12:00:00Z");

	/** A 6x6 board with two ships per team: a 2-long boat and a 1-long dinghy. */
	private final Rules rules = new Rules(Board.square(6), List.of(
			new Rules.ShipSpec("boat", "Boat", 2, null),
			new Rules.ShipSpec("dinghy", "Dinghy", 1, null)),
			TestData.challenges().byId(), T0.plusSeconds(3600));

	private GameState s;
	private Instant now;

	@BeforeEach
	void setUp() {
		s = new GameState();
		now = T0;
		apply(new Command.CreateTeam("Red", "red-hash"));
		apply(new Command.CreateTeam("Blue", "blue-hash"));
		apply(new Command.AddMember(0, "Alice"));
		apply(new Command.AddAccount(0, "Alice", "Alice"));
		apply(new Command.AddAccount(0, "alice", "Alice Alt"));
		apply(new Command.AddMember(1, "Bob"));
		apply(new Command.AddAccount(1, "Bob", "Bob"));
	}

	private List<Event> apply(Command c) {
		return Game.handle(s, rules, c, now);
	}

	private void placeAll() {
		for (int team = 0; team < 2; team++) {
			apply(new Command.PlaceShip(team, "boat", Coord.parse("A1"), 0));
			apply(new Command.PlaceShip(team, "dinghy", Coord.parse("A2"), 0));
		}
	}

	private void start() {
		placeAll();
		apply(new Command.StartGame());
	}

	/** Gives a team bullets by having an admin complete tasks. */
	private void earn(int team, String... tasks) {
		for (String t : tasks) {
			apply(new Command.CompleteTask(team, t, null));
		}
	}

	@Test
	void theGameHasExactlyTwoTeams() {
		assertThatThrownBy(() -> apply(new Command.CreateTeam("Green", "green-hash"))).isInstanceOf(Rejected.class);
	}

	@Test
	void codesAndAccountsAreUniqueAcrossTeams() {
		assertThatThrownBy(() -> apply(new Command.SetTeamCode(1, "red-hash"))).hasMessageContaining("code");
		assertThatThrownBy(() -> apply(new Command.AddAccount(1, "Bob", "ALICE ALT")))
				.hasMessageContaining("belongs to Alice");
	}

	@Test
	void shipsMustStayOnTheBoardAndNotOverlapButMayTouch() {
		assertThatThrownBy(() -> apply(new Command.PlaceShip(0, "boat", Coord.parse("F1"), 0)))
				.hasMessageContaining("leave the board");
		apply(new Command.PlaceShip(0, "boat", Coord.parse("A1"), 0));
		assertThatThrownBy(() -> apply(new Command.PlaceShip(0, "dinghy", Coord.parse("B1"), 0)))
				.hasMessageContaining("overlap");
		apply(new Command.PlaceShip(0, "dinghy", Coord.parse("C1"), 0));
		// Moving a ship onto its own old cells is fine.
		apply(new Command.PlaceShip(0, "boat", Coord.parse("A1"), 90));
		assertThat(s.team(0).ships().get("boat").cells()).containsExactly(Coord.parse("A1"), Coord.parse("A2"));
	}

	@Test
	void aShapedBoardOnlyAcceptsItsCells() {
		Board teapot = new Board(List.of(".##.", "####", ".##."));
		assertThat(teapot.contains(Coord.parse("A1"))).isFalse();
		assertThat(teapot.contains(Coord.parse("B1"))).isTrue();
		assertThat(teapot.contains(Coord.parse("E2"))).isFalse();
		assertThat(teapot.cells()).hasSize(8);
	}

	@Test
	void theGameStartsOnlyWithEveryShipPlaced() {
		apply(new Command.PlaceShip(0, "boat", Coord.parse("A1"), 0));
		assertThatThrownBy(() -> apply(new Command.StartGame())).hasMessageContaining("has not placed");
		start();
		assertThat(s.phase()).isEqualTo(Phase.RUNNING);
		assertThatThrownBy(() -> apply(new Command.PlaceShip(0, "boat", Coord.parse("A3"), 0)))
				.as("fleets are fixed once the game runs")
				.isInstanceOf(Rejected.class);
	}

	@Test
	void dinkProgressCountsOnlyWhileRunning() {
		var pickaxe = new Command.Observe("Alice Alt", loot("Kalphite Queen", drop("Dragon pickaxe", 1, 0)));
		assertThatThrownBy(() -> apply(pickaxe)).hasMessageContaining("not running");
		start();
		List<Event> events = apply(pickaxe);
		assertThat(events).contains(new Event.TaskCompleted(0, "kq-dragon-pickaxe", "Dragon Pickaxe", "Alice", now));
		assertThat(s.team(0).bullets()).isEqualTo(1);
		assertThat(apply(pickaxe)).as("a completed task counts once").isEmpty();
		assertThat(s.team(0).bullets()).isEqualTo(1);
	}

	@Test
	void progressAccumulatesUntilTheGoal() {
		start();
		var sire = new Command.Observe("Bob", new Observation.KillCount("Abyssal Sire", null));
		for (int i = 0; i < 49; i++) {
			apply(sire);
		}
		assertThat(s.team(1).tasks().get("sire-50").done()).isEqualTo(49);
		assertThat(s.team(1).bullets()).isZero();
		apply(sire);
		assertThat(s.team(1).bullets()).isEqualTo(1);
		// Each kill counted once: the compound task's Sire part got none of them, and gets the next.
		assertThat(s.team(1).tasks()).doesNotContainKey("sire-chest-day");
		apply(sire);
		assertThat(s.team(1).tasks().get("sire-chest-day").counts()).containsEntry("Abyssal Sire kills", 1);
	}

	@Test
	void aDropGoesToTheMostSpecificTaskFirst() {
		start();
		// Worth over 1m, but "a Dragon pickaxe from the Kalphite Queen" names it, so it takes the drop.
		var pickaxe = new Command.Observe("Bob", loot("Kalphite Queen", drop("Dragon pickaxe", 1, 2_000_000)));
		apply(pickaxe);
		assertThat(s.team(1).tasks().get("kq-dragon-pickaxe").completions()).isEqualTo(1);
		assertThat(s.team(1).tasks()).doesNotContainKey("any-drop-1m");
		// The pickaxe task is done, so the next one falls through to the broad task.
		apply(pickaxe);
		assertThat(s.team(1).tasks().get("any-drop-1m").completions()).isEqualTo(1);
		assertThat(s.team(1).bullets()).isEqualTo(2);
	}

	@Test
	void eachStackOfADropFindsItsOwnTask() {
		start();
		apply(new Command.Observe("Bob", loot("Giant Mole", drop("Mole claw", 1, 0), drop("Mole skin", 1, 0))));
		// The claw goes to the narrower list; the skin only fits the other.
		assertThat(s.team(1).tasks().get("mole-claws").counts()).containsEntry("Mole claw", 1);
		assertThat(s.team(1).tasks().get("mole-parts").counts()).containsOnly(Map.entry("Mole skin", 1));
	}

	@Test
	void aTieGoesToTheTaskClosestToDone() {
		start();
		// A hard casket puts the compound task 1 of 7 along, while "50 Sire kills" is at 0. Both name the Sire alone.
		apply(new Command.Observe("Bob", new Observation.Clue(ClueTier.HARD, List.of(), null)));
		apply(new Command.Observe("Bob", new Observation.KillCount("Abyssal Sire", null)));
		assertThat(s.team(1).tasks().get("sire-chest-day").counts()).containsEntry("Abyssal Sire kills", 1);
		assertThat(s.team(1).tasks()).doesNotContainKey("sire-50");
	}

	@Test
	void aBossPetCountsAsAUniqueOnceThePetTaskIsDone() {
		start();
		var olmlet = new Command.Observe("Bob", new Observation.Pet("Olmlet"));
		apply(olmlet);
		assertThat(s.team(1).tasks().get("any-raid-pet").completions()).isEqualTo(1);
		assertThat(s.team(1).tasks()).doesNotContainKey("cox-uniques");
		apply(olmlet);
		apply(new Command.Observe("Bob", loot("Chambers of Xeric", drop("Twisted bow", 1, 0))));
		assertThat(s.team(1).tasks().get("cox-uniques").counts()).containsEntry("Olmlet", 1).containsEntry("Twisted bow", 1);
		assertThat(s.team(1).tasks().get("cox-uniques").completions()).isEqualTo(1);
	}

	@Test
	void aCountedDropIsCreditedToItsMemberForTheCrewPage() {
		start();
		apply(new Command.Observe("Alice Alt", loot("Molanisk", drop("Mole claw", 1, 0))));
		apply(new Command.Observe("Alice", loot("Kalphite Queen", drop("Coins", 100, 1))));
		var alice = s.memberOf("Alice").orElseThrow();
		assertThat(alice.credits()).extracting(GameState.Credit::task, GameState.Credit::amount)
				.containsExactly(tuple("mole-claws", 100));
		for (int i = 0; i < 4; i++) {
			apply(new Command.Observe("Alice", new Observation.KillCount("Abyssal Sire", null)));
		}
		assertThat(alice.credits()).as("only the latest few are kept").hasSize(3)
				.allMatch(c -> c.task().startsWith("sire"));
	}

	@Test
	void aTaskRemembersWhatEachMemberAdded() {
		start();
		apply(new Command.AddMember(1, "Carol"));
		apply(new Command.AddAccount(1, "Carol", "Carol"));
		// Alts count for their main, under the roster name.
		apply(new Command.Observe("Alice Alt", loot("Giant Mole", drop("Mole claw", 1, 0))));
		apply(new Command.Observe("Alice", loot("Giant Mole", drop("Mole claw", 2, 0))));
		apply(new Command.Observe("Bob", loot("Giant Mole", drop("Mole skin", 1, 0))));
		apply(new Command.Observe("Carol", loot("Giant Mole", drop("Mole skin", 1, 0))));
		assertThat(s.team(0).tasks().get("mole-claws").crew()).containsOnly(Map.entry("Alice", Map.of("Mole claw", 3)));
		assertThat(s.team(1).tasks().get("mole-parts").crew())
				.containsExactly(Map.entry("Bob", Map.of("Mole skin", 1)), Map.entry("Carol", Map.of("Mole skin", 1)));
		// A compound part without items of its own is credited under the part's name.
		var coffin = new Command.Observe("Bob",
				TestData.loot("Hallowed Sepulchre Grand Coffin", TestData.drop("Coins", 500, 1)));
		apply(coffin);
		apply(coffin);
		assertThat(s.team(1).tasks().get("ring-or-coffins").crew()).containsOnly(Map.entry("Bob", Map.of("Grand coffins", 2)));
	}

	@Test
	void renamingAMemberMovesTheirCredit() {
		start();
		apply(new Command.Observe("Bob", loot("Giant Mole", drop("Mole claw", 1, 0))));
		apply(new Command.CompleteTask(1, "ring-or-coffins", "Bob"));
		var claws = s.team(1).tasks().get("mole-claws");
		var gained = claws.gains().get("Bob");
		assertThat(gained).isNotEmpty();

		assertThat(apply(new Command.RenameMember(1, "bob", "BOB"))).containsExactly(new Event.RosterChanged(1));
		assertThat(s.team(1).members()).extracting(GameState.Member::name).containsExactly("BOB");
		assertThat(s.team(1).members().getFirst().accounts()).containsExactly("BOB");
		assertThat(claws.crew()).containsOnlyKeys("BOB");
		assertThat(claws.gains()).containsOnly(Map.entry("BOB", gained));
		assertThat(s.team(1).tasks().get("ring-or-coffins").completedBy()).isEqualTo("BOB");

		// Dink matches names whatever their capitals, so later drops join the same credit.
		apply(new Command.Observe("Bob", loot("Giant Mole", drop("Mole claw", 1, 0))));
		assertThat(claws.crew()).containsOnlyKeys("BOB");
	}

	@Test
	void aRenameKeepsOtherAccountsAndRefusesATakenName() {
		apply(new Command.RenameMember(0, "Alice", "Alicia"));
		assertThat(s.team(0).members().getFirst().accounts()).containsExactly("Alice", "Alice Alt");
		assertThat(apply(new Command.RenameMember(0, "Alicia", "Alicia"))).isEmpty();
		assertThatThrownBy(() -> apply(new Command.RenameMember(0, "Alicia", "bob"))).hasMessageContaining("already on a team");
		assertThatThrownBy(() -> apply(new Command.RenameMember(0, "Nobody", "X"))).hasMessageContaining("is not on");
		assertThatThrownBy(() -> apply(new Command.RenameMember(0, "Alicia", " "))).hasMessageContaining("required");
	}

	@Test
	void aMembersShareWeighsEveryPartTheSame() {
		start();
		apply(new Command.AddMember(1, "Carol"));
		apply(new Command.AddAccount(1, "Carol", "Carol"));
		// The slayer task and the casket are two parts of three; five kills, though more drops, are the third.
		// The first Dagannoth task finishes the task that asks for only that.
		apply(new Command.Observe("Carol", new Observation.Slayer("Dagannoth")));
		apply(new Command.Observe("Carol", new Observation.Slayer("Dagannoth")));
		apply(new Command.Observe("Carol", new Observation.Clue(ClueTier.HARD, List.of(), null)));
		for (int i = 0; i < 5; i++) {
			apply(new Command.Observe("Bob", new Observation.KillCount("Abyssal Sire", null)));
		}
		var p = s.team(1).tasks().get("sire-chest-day");
		var task = TestData.challenge("sire-chest-day");
		assertThat(p.completedBy()).isEqualTo("Bob");
		assertThat(task.share(p.gains().get("Bob"), p.counts())).isCloseTo(1 / 3.0, within(1e-9));
		assertThat(task.share(p.gains().get("Carol"), p.counts())).isCloseTo(2 / 3.0, within(1e-9));
	}

	@Test
	void onAnAlternativesTaskOnlyTheOptionThatFinishedItCounts() {
		start();
		apply(new Command.AddMember(1, "Carol"));
		apply(new Command.AddAccount(1, "Carol", "Carol"));
		var coffin = new Command.Observe("Bob",
				TestData.loot("Hallowed Sepulchre Grand Coffin", TestData.drop("Coins", 500, 1)));
		apply(coffin);
		apply(coffin);
		var task = TestData.challenge("ring-or-coffins");
		var p = s.team(1).tasks().get("ring-or-coffins");
		assertThat(task.share(p.gains().get("Bob"), p.counts())).as("closest option while none is done")
				.isCloseTo(2 / 3.0, within(1e-9));
		apply(new Command.Observe("Carol", loot("Barrows", drop("Ring of endurance", 1, 0))));
		p = s.team(1).tasks().get("ring-or-coffins");
		assertThat(p.completedBy()).isEqualTo("Carol");
		assertThat(task.share(p.gains().get("Carol"), p.counts())).isEqualTo(1.0);
		assertThat(task.share(p.gains().get("Bob"), p.counts())).isZero();
	}

	@Test
	void aWeightedSourceCountsSeveralTimesOver() {
		start();
		apply(new Command.Observe("Bob", loot("Molanisk", drop("Mole claw", 1, 0))));
		apply(new Command.Observe("Bob", loot("Giant Mole", drop("Mole claw", 1, 0))));
		assertThat(s.team(1).tasks().get("mole-claws").counts()).containsEntry("Mole claw", 101);
	}

	@Test
	void anyOnePartFinishesAnAlternativesTask() {
		start();
		var coffin = new Command.Observe("Bob",
				TestData.loot("Hallowed Sepulchre Grand Coffin", TestData.drop("Coins", 500, 1)));
		apply(coffin);
		apply(coffin);
		assertThat(s.team(1).tasks().get("ring-or-coffins").done()).isZero();
		assertThat(s.team(1).bullets()).isZero();
		apply(coffin);
		assertThat(s.team(1).bullets()).isEqualTo(1);
		assertThat(s.team(1).tasks().get("ring-or-coffins").counts())
				.containsEntry("Grand coffins", 3)
				.doesNotContainEntry("Ring of endurance", 1);
	}

	@Test
	void unknownAccountsAreRejected() {
		start();
		assertThatThrownBy(() -> apply(new Command.Observe("Stranger", new Observation.Pet("Olmlet"))))
				.hasMessageContaining("not on a team");
	}

	@Test
	void firingNeedsABulletAndAFreshCell() {
		start();
		assertThatThrownBy(() -> apply(new Command.Fire(0, Coord.parse("A1"), 1))).hasMessageContaining("bullets");
		earn(0, "sire-50", "dagannoth-task");
		apply(new Command.Fire(0, Coord.parse("F6"), 1));
		assertThatThrownBy(() -> apply(new Command.Fire(0, Coord.parse("F6"), 2))).hasMessageContaining("already");
		assertThatThrownBy(() -> apply(new Command.Fire(0, Coord.parse("G1"), 2))).hasMessageContaining("board");
		assertThat(s.team(0).bullets()).isEqualTo(1);
	}

	@Test
	void hitsDoNotNameTheShipUntilItSinks() {
		start();
		earn(0, "sire-50", "dagannoth-task", "any-raid-pet");
		List<Event> hit = apply(new Command.Fire(0, Coord.parse("A1"), 7));
		assertThat(hit).contains(new Event.ShotFired(0, 1, Coord.parse("A1"), Shot.Result.HIT, null, null, 7, now));
		List<Event> sunk = apply(new Command.Fire(0, Coord.parse("B1"), 8));
		assertThat(sunk).contains(new Event.ShotFired(0, 1, Coord.parse("B1"), Shot.Result.SUNK, "boat",
				List.of(Coord.parse("A1"), Coord.parse("B1")), 8, now));
		assertThat(apply(new Command.Fire(0, Coord.parse("C3"), 9)).getFirst())
				.isEqualTo(new Event.ShotFired(0, 1, Coord.parse("C3"), Shot.Result.MISS, null, null, 9, now));
	}

	@Test
	void sinkingTheWholeFleetWins() {
		start();
		earn(0, "sire-50", "dagannoth-task", "any-raid-pet");
		apply(new Command.Fire(0, Coord.parse("A1"), 1));
		apply(new Command.Fire(0, Coord.parse("B1"), 1));
		List<Event> last = apply(new Command.Fire(0, Coord.parse("A2"), 1));
		assertThat(last).contains(new Event.GameFinished(0, "fleet_sunk", now));
		assertThat(s.phase()).isEqualTo(Phase.FINISHED);
		assertThatThrownBy(() -> apply(new Command.Fire(1, Coord.parse("A1"), 1))).isInstanceOf(Rejected.class);
	}

	@Test
	void atTheEndTimeMostShipsSunkWins() {
		start();
		earn(0, "sire-50", "dagannoth-task");
		earn(1, "sire-50", "dagannoth-task", "any-raid-pet");
		apply(new Command.Fire(0, Coord.parse("A2"), 1)); // Red sinks the dinghy.
		apply(new Command.Fire(1, Coord.parse("A1"), 1)); // Blue hits a cell too but sinks nothing.
		apply(new Command.Fire(1, Coord.parse("A3"), 1));
		assertThat(apply(new Command.Tick())).as("before the end time").isEmpty();
		now = T0.plusSeconds(3600);
		assertThat(apply(new Command.Tick())).containsExactly(new Event.GameFinished(0, "time_up", now));
	}

	@Test
	void equalScoresGoToWhoeverGotThereFirst() {
		start();
		earn(0, "sire-50");
		earn(1, "sire-50");
		now = T0.plusSeconds(60);
		apply(new Command.Fire(1, Coord.parse("A1"), 1));
		now = T0.plusSeconds(120);
		apply(new Command.Fire(0, Coord.parse("A1"), 1));
		List<Event> end = apply(new Command.EndGame());
		assertThat(end).containsExactly(new Event.GameFinished(1, "ended_by_admin", now));
	}

	@Test
	void nobodyScoringIsADraw() {
		start();
		assertThat(apply(new Command.EndGame())).containsExactly(new Event.GameFinished(null, "ended_by_admin", now));
	}

	@Test
	void adminCompletionCreditsTheRosterSpelling() {
		start();
		List<Event> events = apply(new Command.CompleteTask(0, "any-raid-pet", "ALICE"));
		assertThat(events).contains(new Event.TaskCompleted(0, "any-raid-pet", "Raid Pet", "Alice", now));
		assertThatThrownBy(() -> apply(new Command.CompleteTask(0, "any-raid-pet", null)))
				.hasMessageContaining("already");
		assertThatThrownBy(() -> apply(new Command.CompleteTask(0, "any-raid-pet-typo", null)))
				.hasMessageContaining("unknown task");
	}
	@Test
	void anAdminAddsAMissedDropWithoutFinishingTheTask() {
		start();
		for (int i = 0; i < 48; i++) {
			apply(new Command.Observe("Alice", new Observation.KillCount("Abyssal Sire", null)));
		}
		// Two kills Dink missed: the first leaves the task open, the second finishes it like a drop would.
		apply(new Command.AddProgress(0, "sire-50", "abyssal sire", 1, "alice"));
		var p = s.team(0).tasks().get("sire-50");
		assertThat(p.done()).isEqualTo(49);
		assertThat(p.completions()).isZero();
		assertThat(p.crew()).containsEntry("Alice", Map.of("Abyssal Sire", 49));
		List<Event> events = apply(new Command.AddProgress(0, "sire-50", "Abyssal Sire", 1, null));
		assertThat(events).contains(new Event.TaskCompleted(0, "sire-50", "Abyssal Sire", null, now));
		assertThat(s.team(0).bullets()).isEqualTo(1);
		assertThatThrownBy(() -> apply(new Command.AddProgress(0, "sire-50", "Abyssal Sire", 1, null)))
				.hasMessageContaining("already completed");
	}

	@Test
	void anAdminAddsToOnePartOfACompoundTask() {
		start();
		apply(new Command.AddProgress(1, "sire-chest-day", "Hard casket", 1, "Bob"));
		var p = s.team(1).tasks().get("sire-chest-day");
		assertThat(p.counts()).containsEntry("Hard casket", 1);
		assertThat(p.completions()).isZero();
		assertThatThrownBy(() -> apply(new Command.AddProgress(1, "sire-chest-day", "Hard casket", 1, null)))
				.as("a full part takes no more").hasMessageContaining("already has all");
		assertThatThrownBy(() -> apply(new Command.AddProgress(1, "sire-chest-day", "Elite casket", 1, null)))
				.hasMessageContaining("nothing called");
		assertThatThrownBy(() -> apply(new Command.AddProgress(1, "sire-chest-day", "Hard casket", 0, null)))
				.hasMessageContaining("at least 1");
	}
}
