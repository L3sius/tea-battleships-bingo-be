package com.teaclan.battleships.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.teaclan.battleships.TestData;
import com.teaclan.battleships.api.Views;
import com.teaclan.battleships.dink.Observation;
import com.teaclan.battleships.engine.Journal;
import com.teaclan.battleships.game.GameState.Entry;
import com.teaclan.battleships.game.GameState.Shot;
import com.teaclan.battleships.game.Shop.Find;
import com.teaclan.battleships.game.Shop.Item;
import com.teaclan.battleships.game.Shop.Stock;

class ShopTest {
	private static final Instant T0 = Instant.parse("2027-01-01T12:00:00Z");

	private GameState s;
	private Rules rules;
	private Instant now;

	/**
	 * A 6x6 board. Each team's boat lies on A1-B1 and its dinghy on A2. Every item costs 10 gold with one in stock for
	 * the game; {@code chance} is the frozen powder and salvage odds, so a test can make them certain.
	 */
	private void setUp(double chance, int startingGold) {
		Map<Item, Stock> items = new LinkedHashMap<>();
		items.put(Item.SONAR, new Stock(10, 1, 3, null, null, null));
		items.put(Item.SHIELD, new Stock(10, 1, 2, 12, null, null));
		items.put(Item.DECOY, new Stock(10, 1, null, 12, null, null));
		items.put(Item.FROZEN_POWDER, new Stock(10, 1, null, null, 2, chance));
		items.put(Item.SNOW_BLIND, new Stock(10, 1, null, null, null, null));
		items.put(Item.PLUNDER, new Stock(10, 1, null, null, null, null));
		items.put(Item.DOUBLE_DOWN, new Stock(10, 1, null, null, null, null));
		items.put(Item.WHITEOUT, new Stock(10, 1, null, 24, null, null));
		items.put(Item.SABOTAGE, new Stock(10, 1, 10, null, null, null));
		items.put(Item.LIFEBOAT, new Stock(10, 1, 4, null, null, null));
		items.put(Item.BARRAGE, new Stock(10, 1, null, null, null, null));
		Shop shop = new Shop(startingGold, new Shop.Salvage(new Find(chance, 3, 3), new Find(chance, 5, 5)),
				Map.of("Dinghy", 40), items);
		rules = new Rules(Board.square(6), List.of(
				new Rules.ShipSpec("boat", "Boat", 2, null),
				new Rules.ShipSpec("dinghy", "Dinghy", 1, null)),
				TestData.challenges().byId(), null, shop);
		s = new GameState();
		now = T0;
		apply(new Command.CreateTeam("Red", "red-hash"));
		apply(new Command.CreateTeam("Blue", "blue-hash"));
		for (int team = 0; team < 2; team++) {
			apply(new Command.PlaceShip(team, "boat", Coord.parse("A1"), 0));
			apply(new Command.PlaceShip(team, "dinghy", Coord.parse("A2"), 0));
		}
		apply(new Command.AddMember(1, "Bob"));
		apply(new Command.AddAccount(1, "Bob", "Bob"));
		apply(new Command.StartGame());
	}

	private List<Event> apply(Command c) {
		return Game.handle(s, rules, c, now);
	}

	private void earn(int team, String... tasks) {
		for (String t : tasks) {
			apply(new Command.CompleteTask(team, t, null));
		}
	}

	private List<Event> buy(int team, Item item, String target) {
		return apply(new Command.Buy(team, item.key(), target == null ? null : Coord.parse(target), 7));
	}

	private List<Event> fire(int team, String coord) {
		return apply(new Command.Fire(team, Coord.parse(coord), 7));
	}

	private List<Event> whiteout(int team, String category) {
		return apply(new Command.Buy(team, Item.WHITEOUT.key(), null, 7, false, category));
	}

	private void bobGets(Observation o) {
		apply(new Command.Observe("Bob", o));
	}

	private Entry lastEntry() {
		return s.ledger.getLast();
	}

	@Test
	void teamsStartWithTheirGoldAndBuyingSpendsIt() {
		setUp(0, 30);
		assertThat(s.team(0).gold()).isEqualTo(30);
		buy(0, Item.DOUBLE_DOWN, null);
		assertThat(s.team(0).gold()).isEqualTo(20);
		assertThat(lastEntry().kind()).isEqualTo("bought");
		assertThat(lastEntry().gold()).isEqualTo(10);
	}

	@Test
	void anItemSellsOutForTheRestOfTheGame() {
		setUp(0, 100);
		buy(0, Item.DOUBLE_DOWN, null);
		assertThatThrownBy(() -> buy(0, Item.DOUBLE_DOWN, null)).hasMessageContaining("already bought every double down");
		// The other team's stock is its own.
		buy(1, Item.DOUBLE_DOWN, null);
		now = T0.plus(Duration.ofDays(30));
		assertThatThrownBy(() -> buy(0, Item.DOUBLE_DOWN, null)).hasMessageContaining("already bought");
		assertThat(s.team(0).gold()).isEqualTo(90);
	}

	@Test
	void buyingNeedsEnoughGoldAndARunningGame() {
		setUp(0, 5);
		assertThatThrownBy(() -> buy(0, Item.DOUBLE_DOWN, null)).hasMessageContaining("not enough gold");
		assertThat(s.team(0).gold()).isEqualTo(5);
		apply(new Command.EndGame());
		assertThatThrownBy(() -> buy(0, Item.DOUBLE_DOWN, null)).hasMessageContaining("game starts");
	}

	@Test
	void portSarimIsShutUntilTheGameStarts() {
		setUp(0, 100);
		s = new GameState();
		apply(new Command.CreateTeam("Red", "red-hash"));
		apply(new Command.CreateTeam("Blue", "blue-hash"));
		assertThatThrownBy(() -> buy(0, Item.DOUBLE_DOWN, null)).hasMessageContaining("game starts");
		assertThatThrownBy(() -> whiteout(0, "Bosses")).hasMessageContaining("game starts");
	}

	@Test
	void aWhiteoutStopsTheEnemysTasksInOneCategoryCounting() {
		setUp(0, 100);
		whiteout(0, "slayer");
		assertThat(lastEntry().category()).isEqualTo("Slayer");
		assertThat(lastEntry().until()).isEqualTo(T0.plus(Duration.ofHours(24)));
		assertThat(s.team(1).whiteouts(now)).extracting(GameState.Whiteout::category).containsExactly("Slayer");

		bobGets(new Observation.KillCount("Abyssal Sire", null));
		assertThat(s.team(1).tasks()).doesNotContainKeys("sire-50", "sire-chest-day");
		// Other categories count as usual.
		bobGets(TestData.loot("Kalphite Queen", TestData.drop("Dragon pickaxe", 1, 0)));
		assertThat(s.team(1).tasks().get("kq-dragon-pickaxe").completions()).isEqualTo(1);
		// The buyer's own tasks are untouched.
		assertThat(s.team(0).whiteouts(now)).isEmpty();

		now = T0.plus(Duration.ofHours(24));
		bobGets(new Observation.KillCount("Abyssal Sire", null));
		assertThat(s.team(1).tasks().keySet()).containsAnyOf("sire-50", "sire-chest-day");
	}

	@Test
	void aWhitedOutDropGoesToTheBestTaskOutsideTheWhiteout() {
		setUp(0, 100);
		whiteout(0, "Raids");
		// "CoX uniques" would take it, but Raids are whited out, so the 1m drop task does.
		bobGets(TestData.loot("Chambers of Xeric", TestData.drop("Twisted bow", 1, 1_500_000_000)));
		assertThat(s.team(1).tasks()).doesNotContainKey("cox-uniques");
		assertThat(s.team(1).tasks().get("any-drop-1m").completions()).isEqualTo(1);
	}

	@Test
	void aWhiteoutNeedsACategoryWithTasksLeft() {
		setUp(0, 100);
		assertThatThrownBy(() -> whiteout(0, null)).hasMessageContaining("pick a task category");
		assertThatThrownBy(() -> whiteout(0, "Fishing")).hasMessageContaining("pick a task category");
		earn(1, "kq-dragon-pickaxe", "mole-claws", "mole-parts");
		assertThatThrownBy(() -> whiteout(0, "Bosses")).hasMessageContaining("no Bosses tasks left");
		assertThat(s.team(0).gold()).isEqualTo(100);
	}

	@Test
	void anAdminCanLiftAWhiteout() {
		setUp(0, 100);
		whiteout(0, "Slayer");
		apply(new Command.ResetShop(1, "whiteout"));
		assertThat(s.team(1).whiteouts(now)).isEmpty();
		bobGets(new Observation.KillCount("Abyssal Sire", null));
		assertThat(s.team(1).tasks().keySet()).containsAnyOf("sire-50", "sire-chest-day");
	}

	/** Completes every task but {@code open} for {@code team}. */
	private void earnAllBut(int team, String... open) {
		rules.tasks().keySet().stream().filter(id -> !List.of(open).contains(id)).forEach(id -> earn(team, id));
	}

	@Test
	void aSabotageDoublesTenOfTheEnemysOpenTasks() {
		setUp(0, 100);
		earn(1, "kq-dragon-pickaxe");
		buy(0, Item.SABOTAGE, null);
		assertThat(s.team(1).sabotaged()).hasSize(10).doesNotContain("kq-dragon-pickaxe");
		assertThat(s.team(0).sabotaged()).isEmpty();
		assertThat(lastEntry().count()).isEqualTo(10);
		assertThat(s.team(0).gold()).isEqualTo(90);
		for (String id : s.team(1).sabotaged()) {
			var task = rules.tasks().get(id);
			if (task.criterion().parts() == null) {
				assertThat(s.team(1).task(task).target()).isEqualTo(task.target() * 2);
			}
		}
	}

	@Test
	void aSabotagedTaskNeedsTwiceAsMuchAndKeepsItsProgress() {
		setUp(0, 100);
		earnAllBut(1, "kq-dragon-pickaxe", "sire-50");
		for (int i = 0; i < 30; i++) {
			bobGets(new Observation.KillCount("Abyssal Sire", null));
		}
		buy(0, Item.SABOTAGE, null);
		// Fewer than ten were open, so it took them all.
		assertThat(s.team(1).sabotaged()).containsExactlyInAnyOrder("kq-dragon-pickaxe", "sire-50");
		assertThat(lastEntry().count()).isEqualTo(2);
		assertThat(s.team(1).tasks().get("sire-50").done()).isEqualTo(30);
		for (int i = 0; i < 20; i++) {
			bobGets(new Observation.KillCount("Abyssal Sire", null));
		}
		assertThat(s.team(1).tasks().get("sire-50").completions()).isZero();

		var pickaxe = TestData.loot("Kalphite Queen", TestData.drop("Dragon pickaxe", 1, 0));
		bobGets(pickaxe);
		assertThat(s.team(1).tasks().get("kq-dragon-pickaxe").completions()).isZero();
		bobGets(pickaxe);
		assertThat(s.team(1).tasks().get("kq-dragon-pickaxe").completions()).isEqualTo(1);
	}

	@Test
	void sabotageDoublesEveryPartOfACompoundTask() {
		var chest = TestData.challenge("sire-chest-day").doubled();
		assertThat(chest.criterion().parts()).extracting(p -> p.n()).containsExactly(10, 2, 2);
		assertThat(chest.target()).isEqualTo(14);
		// Alternatives stay one finish, each path twice as long.
		var ring = TestData.challenge("ring-or-coffins").doubled();
		assertThat(ring.criterion().parts()).extracting(p -> p.n()).containsExactly(2, 6);
		assertThat(ring.target()).isEqualTo(1);
	}

	@Test
	void theSameSeedSabotagesTheSameTasks() {
		setUp(0, 100);
		buy(0, Item.SABOTAGE, null);
		var first = s.team(1).sabotaged();
		setUp(0, 100);
		buy(0, Item.SABOTAGE, null);
		assertThat(s.team(1).sabotaged()).isEqualTo(first);
	}

	@Test
	void aSabotageNeedsAnOpenTask() {
		setUp(0, 100);
		earnAllBut(1);
		assertThatThrownBy(() -> buy(0, Item.SABOTAGE, null)).hasMessageContaining("no open tasks left");
		assertThat(s.team(0).gold()).isEqualTo(100);
	}

	@Test
	void anAdminCanLiftASabotageAndATaskThatHasEnoughCompletes() {
		setUp(0, 100);
		earnAllBut(1, "sire-50");
		buy(0, Item.SABOTAGE, null);
		for (int i = 0; i < 60; i++) {
			bobGets(new Observation.KillCount("Abyssal Sire", null));
		}
		int bullets = s.team(1).bullets();
		apply(new Command.ResetShop(1, "sabotage"));
		assertThat(s.team(1).sabotaged()).isEmpty();
		assertThat(s.team(1).tasks().get("sire-50").completions()).isEqualTo(1);
		assertThat(s.team(1).bullets()).isEqualTo(bullets + 1);
		assertThatThrownBy(() -> apply(new Command.ResetShop(1, "sabotage"))).hasMessageContaining("no sabotaged");
	}

	@Test
	void aLifeboatEscapesTheNextWreckAndHasToBeSunkToWin() {
		setUp(0, 100);
		buy(1, Item.LIFEBOAT, null);
		assertThat(s.team(1).lifeboats()).isEqualTo(1);
		earn(0, "sire-50", "kq-dragon-pickaxe", "mole-claws", "mole-parts");

		fire(0, "A2");
		var boat = s.team(1).ships().get("lifeboat");
		assertThat(boat).isNotNull();
		assertThat(s.team(1).lifeboats()).isZero();
		Coord at = boat.cells().getFirst();
		// Within four of the wreck, on water nobody has fired at or that holds anything.
		assertThat(Math.max(Math.abs(at.col() - 0), Math.abs(at.row() - 1))).isLessThanOrEqualTo(4);
		assertThat(at).isNotIn(Coord.parse("A1"), Coord.parse("B1"), Coord.parse("A2"));
		assertThat(lastEntry().kind()).isEqualTo("lifeboat");
		assertThat(lastEntry().ship()).isEqualTo("dinghy");
		assertThat(lastEntry().coord()).isNull();

		fire(0, "A1");
		fire(0, "B1");
		assertThat(s.phase()).isEqualTo(GameState.Phase.RUNNING);
		fire(0, at.label());
		assertThat(s.phase()).isEqualTo(GameState.Phase.FINISHED);
		assertThat(s.winner()).isZero();
		// It isn't part of the fleet, so the tiebreak still counts two ships.
		assertThat(s.team(0).shipsSunk(s)).isEqualTo(2);
	}

	@Test
	void aTeamGetsOneLifeboat() {
		setUp(0, 100);
		buy(1, Item.LIFEBOAT, null);
		assertThatThrownBy(() -> apply(new Command.Buy(1, "lifeboat", null, 7, true)))
				.hasMessageContaining("already has a lifeboat");
	}

	@Test
	void anAdminCanCallOffAWaitingLifeboat() {
		setUp(0, 100);
		buy(1, Item.LIFEBOAT, null);
		apply(new Command.ResetShop(1, "lifeboat"));
		earn(0, "sire-50");
		fire(0, "A2");
		assertThat(s.team(1).ships()).doesNotContainKey("lifeboat");
		assertThatThrownBy(() -> apply(new Command.ResetShop(1, "lifeboat"))).hasMessageContaining("no lifeboat");
	}

	@Test
	void anItemTheShopDoesNotStockIsRefused() {
		setUp(0, 100);
		assertThatThrownBy(() -> apply(new Command.Buy(0, "kraken", null, 1))).hasMessageContaining("doesn't sell");
	}

	@Test
	void sonarCountsShipCellsAroundItsTarget() {
		setUp(0, 100);
		// A1, B1 and A2 are ship cells; the 3x3 around B2 holds all three.
		buy(0, Item.SONAR, "B2");
		assertThat(lastEntry().count()).isEqualTo(3);
		assertThat(lastEntry().cells()).hasSize(9);
		// Clipped by the corner: A1, B1, A2, B2 are on the board.
		apply(new Command.Buy(0, "sonar", Coord.parse("A1"), 7, true));
		assertThat(lastEntry().cells()).hasSize(4);
		assertThat(lastEntry().count()).isEqualTo(3);
	}

	@Test
	void aShieldClosesCellsToFireUntilItExpires() {
		setUp(0, 100);
		earn(0, "sire-50");
		buy(1, Item.SHIELD, "A1");
		assertThat(s.team(1).shields(now).getFirst().cells()).extracting(Coord::label)
				.containsExactlyInAnyOrder("A1", "B1", "A2", "B2");
		assertThatThrownBy(() -> fire(0, "B2")).hasMessageContaining("shielded until 2 Jan 00:00");
		assertThat(s.team(0).bullets()).isEqualTo(1);
		now = now.plus(Duration.ofHours(12));
		fire(0, "B2");
		assertThat(s.team(0).bullets()).isZero();
	}

	@Test
	void aShieldMustFitOnTheBoard() {
		setUp(0, 100);
		assertThatThrownBy(() -> buy(0, Item.SHIELD, "F6")).hasMessageContaining("fit");
		assertThat(s.team(0).gold()).isEqualTo(100);
	}

	@Test
	void aDecoyHitLooksRealUntilItIsRevealedAndNeverScores() {
		setUp(0, 100);
		buy(1, Item.DECOY, "D4");
		assertThat(lastEntry().coord()).as("the log never says where").isNull();
		earn(0, "sire-50");
		List<Event> events = fire(0, "D4");
		assertThat(events).filteredOn(e -> e instanceof Event.ShotFired)
				.singleElement()
				.extracting(e -> ((Event.ShotFired) e).result())
				.isEqualTo(Shot.Result.HIT);
		assertThat(publicResult(1, "D4")).isEqualTo(Shot.Result.HIT);
		assertThat(s.team(0).cellsHit()).isZero();

		now = now.plus(Duration.ofHours(11));
		apply(new Command.Tick());
		assertThat(publicResult(1, "D4")).isEqualTo(Shot.Result.HIT);
		now = now.plus(Duration.ofHours(1));
		apply(new Command.Tick());
		assertThat(publicResult(1, "D4")).isEqualTo(Shot.Result.DECOY);
		assertThat(lastEntry().kind()).isEqualTo("decoy_revealed");
	}

	@Test
	void anUnhitDecoyNeverLeavesTheTeam() {
		setUp(0, 100);
		List<Event> events = buy(1, Item.DECOY, "E5");
		String published = Journal.JSON.writeValueAsString(Views.state(s, rules, 0, now))
				+ Journal.JSON.writeValueAsString(events);
		assertThat(published).doesNotContain("E5");
	}

	@Test
	void aDecoyCannotSitOnAShipOrAFiredCell() {
		setUp(0, 100);
		assertThatThrownBy(() -> buy(1, Item.DECOY, "A1")).hasMessageContaining("ships");
		earn(0, "sire-50");
		fire(0, "D4");
		assertThatThrownBy(() -> buy(1, Item.DECOY, "D4")).hasMessageContaining("already fired");
	}

	@Test
	void aDecoyHitWithNoRoomForAShipIsRevealedAtOnce() {
		setUp(0, 100);
		buy(1, Item.DECOY, "D4");
		earnAllBut(0);
		for (String miss : List.of("C4", "E4", "D3", "D5")) {
			fire(0, miss);
		}
		List<Event> events = fire(0, "D4");
		// It still lands as a hit, then everyone sees the buoy.
		assertThat(events).filteredOn(e -> e instanceof Event.ShotFired)
				.singleElement()
				.extracting(e -> ((Event.ShotFired) e).result())
				.isEqualTo(Shot.Result.HIT);
		assertThat(publicResult(1, "D4")).isEqualTo(Shot.Result.DECOY);
		assertThat(lastEntry().kind()).isEqualTo("decoy_revealed");
	}

	@Test
	void aDecoyHitIsRevealedOnceTheLastWayOutIsMissed() {
		setUp(0, 100);
		buy(1, Item.DECOY, "F6");
		earnAllBut(0);
		fire(0, "F6");
		fire(0, "E6");
		assertThat(publicResult(1, "F6")).as("the boat could still lie on F5-F6").isEqualTo(Shot.Result.HIT);
		fire(0, "F5");
		assertThat(publicResult(1, "F6")).isEqualTo(Shot.Result.DECOY);
	}

	@Test
	void aLoneHitIsADecoyOnceOnlyOneCellShipsAreAfloat() {
		setUp(0, 100);
		buy(1, Item.DECOY, "D4");
		earnAllBut(0);
		fire(0, "D4");
		fire(0, "A1");
		assertThat(publicResult(1, "D4")).isEqualTo(Shot.Result.HIT);
		fire(0, "B1");
		// The dinghy would have sunk on its first hit, so a hit that's still standing can't be a ship.
		assertThat(publicResult(1, "D4")).isEqualTo(Shot.Result.DECOY);
	}

	@Test
	void decoyHitsSideBySideAreRevealedWhenAShipThereWouldHaveSunk() {
		setUp(0, 100);
		apply(new Command.Buy(1, "decoy", Coord.parse("D4"), 1, true));
		apply(new Command.Buy(1, "decoy", Coord.parse("E4"), 1, true));
		earnAllBut(0);
		for (String miss : List.of("C4", "F4", "D3", "D5", "E3")) {
			fire(0, miss);
		}
		fire(0, "D4");
		assertThat(publicResult(1, "D4")).as("the boat could lie on D4-E4").isEqualTo(Shot.Result.HIT);
		fire(0, "E4");
		// A boat on D4-E4 would have sunk, so D4 is a decoy; E4 could still be the boat's end on E4-E5.
		assertThat(publicResult(1, "D4")).isEqualTo(Shot.Result.DECOY);
		assertThat(publicResult(1, "E4")).isEqualTo(Shot.Result.HIT);
		fire(0, "E5");
		assertThat(publicResult(1, "E4")).isEqualTo(Shot.Result.DECOY);
	}

	@Test
	void sonarSeesAnUnrevealedDecoyAsAShip() {
		setUp(0, 100);
		buy(1, Item.DECOY, "E5");
		buy(0, Item.SONAR, "E5");
		assertThat(lastEntry().count()).isEqualTo(1);
	}

	@Test
	void frozenPowderCanMisfireAndLoseTheBullet() {
		setUp(1, 100);
		buy(1, Item.FROZEN_POWDER, null);
		assertThat(s.team(0).frozenShots()).isEqualTo(2);
		earn(0, "sire-50");
		List<Event> events = fire(0, "D4");
		assertThat(events).noneMatch(e -> e instanceof Event.ShotFired);
		assertThat(lastEntry().kind()).isEqualTo("misfire");
		assertThat(s.team(0).bullets()).isZero();
		assertThat(s.team(0).shots()).isEmpty();
		assertThat(s.team(0).frozenShots()).isEqualTo(1);
	}

	@Test
	void frozenPowderWithNoLuckLetsTheShotThrough() {
		setUp(0, 100);
		buy(1, Item.FROZEN_POWDER, null);
		earn(0, "sire-50");
		fire(0, "D4");
		assertThat(s.team(0).shots()).hasSize(1);
		assertThat(s.team(0).frozenShots()).isEqualTo(1);
	}

	@Test
	void snowBlindSendsTheNextShotToARandomOpenCell() {
		setUp(0, 100);
		buy(1, Item.SNOW_BLIND, null);
		assertThat(s.team(0).snowBlind()).isEqualTo(1);
		earn(0, "sire-50", "dagannoth-task");
		List<Event> events = fire(0, "D4");

		Entry blind = s.ledger.stream().filter(e -> e.kind().equals("snow_blind")).findFirst().orElseThrow();
		assertThat(blind.team()).isZero();
		assertThat(blind.coord().label()).isEqualTo("D4");
		assertThat(blind.cells()).hasSize(1);
		Coord landed = blind.cells().getFirst();
		assertThat(s.team(0).shots()).extracting(Shot::coord).containsExactly(landed);
		assertThat(events).filteredOn(e -> e instanceof Event.ShotFired)
				.extracting(e -> ((Event.ShotFired) e).coord())
				.containsExactly(landed);
		assertThat(s.team(0).snowBlind()).isZero();

		// Only the one shot: the next goes where it's aimed.
		String next = landed.label().equals("F6") ? "F5" : "F6";
		fire(0, next);
		assertThat(s.team(0).shots().getLast().coord().label()).isEqualTo(next);
	}

	@Test
	void snowBlindNeverLandsOnAFiredOrShieldedCell() {
		List<String> shielded = List.of("C3", "D3", "C4", "D4");
		for (long seed = 0; seed < 60; seed++) {
			setUp(0, 100);
			earn(0, "sire-50", "dagannoth-task");
			fire(0, "F6");
			buy(1, Item.SHIELD, "C3");
			buy(1, Item.SNOW_BLIND, null);
			apply(new Command.Fire(0, Coord.parse("F5"), seed));
			String landed = s.team(0).shots().getLast().coord().label();
			assertThat(landed).isNotEqualTo("F6").isNotIn(shielded);
		}
	}

	@Test
	void aMisfireDoesNotUseUpSnowBlindness() {
		setUp(1, 100);
		buy(1, Item.FROZEN_POWDER, null);
		buy(1, Item.SNOW_BLIND, null);
		earn(0, "sire-50");
		fire(0, "D4");
		assertThat(lastEntry().kind()).isEqualTo("misfire");
		assertThat(s.team(0).snowBlind()).isEqualTo(1);
	}

	@Test
	void aBarrageIgnoresSnowBlindness() {
		setUp(0, 100);
		buy(1, Item.SNOW_BLIND, null);
		earn(0, "sire-50");
		buy(0, Item.BARRAGE, "C3");
		assertThat(s.team(0).shots()).extracting(x -> x.coord().label())
				.containsExactlyInAnyOrder("C3", "C2", "B3", "D3", "C4");
		assertThat(s.team(0).snowBlind()).isEqualTo(1);
	}

	@Test
	void plunderWaitsForTheEnemysNextBullet() {
		setUp(0, 100);
		earn(1, "sire-50");
		buy(0, Item.PLUNDER, null);
		// The bullet Blue already holds is safe; the next one it earns is not.
		assertThat(s.team(1).bullets()).isEqualTo(1);
		assertThat(s.team(0).bullets()).isZero();
		assertThat(s.team(1).plundered()).isEqualTo(1);

		earn(1, "dagannoth-task");
		assertThat(s.team(1).bullets()).isEqualTo(1);
		assertThat(s.team(1).bulletsEarned()).isEqualTo(2);
		assertThat(s.team(0).bullets()).isEqualTo(1);
		assertThat(s.team(1).plundered()).isZero();
		assertThat(lastEntry().kind()).isEqualTo("plundered");
		// The feed says what the task paid: nothing, it was plundered.
		assertThat(s.team(1).tasks().get("dagannoth-task").bullets()).isZero();
		assertThat(s.team(1).tasks().get("dagannoth-task").plundered()).isEqualTo(1);
		assertThat(s.team(1).tasks().get("sire-50").bullets()).isEqualTo(1);
		assertThat(lastEntry().team()).isZero();
	}

	@Test
	void plunderTakesOneBulletOfADoubledTask() {
		setUp(0, 100);
		buy(1, Item.DOUBLE_DOWN, null);
		buy(0, Item.PLUNDER, null);
		earn(1, "sire-50");
		assertThat(s.team(1).bullets()).isEqualTo(1);
		assertThat(s.team(0).bullets()).isEqualTo(1);
		assertThat(s.team(1).tasks().get("sire-50").bullets()).isEqualTo(1);
		assertThat(s.team(1).tasks().get("sire-50").plundered()).isEqualTo(1);
	}

	@Test
	void doubleDownGivesTheNextTaskAnExtraBullet() {
		setUp(0, 100);
		buy(0, Item.DOUBLE_DOWN, null);
		earn(0, "sire-50");
		assertThat(s.team(0).bullets()).isEqualTo(2);
		assertThat(s.team(0).bulletsEarned()).isEqualTo(1);
		assertThat(lastEntry().kind()).isEqualTo("double_down");
		assertThat(s.team(0).tasks().get("sire-50").bullets()).isEqualTo(2);
	}

	@Test
	void aTaskFinishedAtTheCapLosesItsBulletButStillCounts() {
		setUp(0, 100);
		apply(new Command.SetBulletCap(1));
		earn(0, "sire-50", "dagannoth-task");
		assertThat(s.team(0).bullets()).isEqualTo(1);
		assertThat(s.team(0).bulletsEarned()).isEqualTo(2);
		assertThat(s.team(0).tasks().get("sire-50").lost()).isZero();
		assertThat(s.team(0).tasks().get("dagannoth-task").bullets()).isZero();
		assertThat(s.team(0).tasks().get("dagannoth-task").lost()).isEqualTo(1);
	}

	@Test
	void doubleDownFillsUpToTheCapAndLosesTheRest() {
		setUp(0, 100);
		apply(new Command.SetBulletCap(1));
		buy(0, Item.DOUBLE_DOWN, null);
		earn(0, "sire-50");
		assertThat(s.team(0).bullets()).isEqualTo(1);
		assertThat(s.team(0).tasks().get("sire-50").bullets()).isEqualTo(1);
		assertThat(s.team(0).tasks().get("sire-50").lost()).isEqualTo(1);
	}

	@Test
	void plunderWaitsWhileTheThiefIsAtTheCap() {
		setUp(0, 100);
		apply(new Command.SetBulletCap(1));
		earn(0, "sire-50");
		buy(0, Item.PLUNDER, null);
		// Red is full: Blue keeps this bullet, and the plunder isn't wasted.
		earn(1, "sire-50");
		assertThat(s.team(0).bullets()).isEqualTo(1);
		assertThat(s.team(1).bullets()).isEqualTo(1);
		assertThat(s.team(1).plundered()).isEqualTo(1);
		assertThat(s.team(1).tasks().get("sire-50").plundered()).isZero();

		// Once Red has room it takes the next one, even though Blue itself is full.
		fire(0, "C3");
		earn(1, "dagannoth-task");
		assertThat(s.team(0).bullets()).isEqualTo(1);
		assertThat(s.team(1).plundered()).isZero();
		assertThat(s.team(1).tasks().get("dagannoth-task").plundered()).isEqualTo(1);
		assertThat(s.team(1).tasks().get("dagannoth-task").lost()).isZero();
	}

	@Test
	void aCapAddedMidGameLeavesBulletsAlreadyHeld() {
		setUp(0, 100);
		earn(0, "sire-50", "dagannoth-task");
		assertThat(apply(new Command.SetBulletCap(1))).containsExactly(new Event.RulesChanged());
		assertThat(apply(new Command.SetBulletCap(1))).as("the same cap again changes nothing").isEmpty();
		assertThat(s.team(0).bullets()).isEqualTo(2);
		fire(0, "C3");
		fire(0, "C4");
		assertThat(s.team(0).bullets()).isZero();
	}

	@Test
	void aBarrageFiresAPlusForOneBulletAndSkipsFiredAndShieldedCells() {
		setUp(0, 100);
		assertThatThrownBy(() -> buy(0, Item.BARRAGE, "C3")).hasMessageContaining("bullet");
		earn(0, "sire-50", "dagannoth-task");
		fire(0, "C2");
		buy(1, Item.SHIELD, "D3");
		buy(0, Item.BARRAGE, "C3");
		// C2 was fired at and D3 is shielded: C3, B3 and C4 remain.
		assertThat(s.team(0).shots()).extracting(x -> x.coord().label()).containsExactly("C2", "C3", "B3", "C4");
		assertThat(s.team(0).bullets()).isZero();
	}

	@Test
	void aBarragesShotsShareTheTimeItWasBought() {
		setUp(0, 100);
		earn(0, "sire-50", "dagannoth-task");
		fire(0, "E5");
		now = T0.plusSeconds(60);
		buy(0, Item.BARRAGE, "C3");
		// The frontend plays a team's shots with the same time as one barrage (docs/api.md), so they must not drift.
		List<Shot> barrage = s.team(0).shots().stream().filter(x -> x.at().equals(now)).toList();
		assertThat(barrage).extracting(x -> x.coord().label())
				.containsExactlyInAnyOrder("C3", "C2", "B3", "D3", "C4");
		assertThat(s.team(0).shots()).hasSize(6);
	}

	@Test
	void aBarrageCanSinkAShip() {
		setUp(0, 100);
		earn(0, "sire-50");
		buy(0, Item.BARRAGE, "A2");
		assertThat(s.team(1).ships().get("dinghy").sunk()).isTrue();
		assertThat(s.team(1).ships().get("boat").hits()).extracting(Coord::label).containsExactly("A1");
	}

	@Test
	void shotsCanFindGold() {
		setUp(1, 0);
		earn(0, "sire-50", "dagannoth-task");
		fire(0, "D4");
		assertThat(s.team(0).gold()).isEqualTo(3);
		fire(0, "B1");
		assertThat(s.team(0).gold()).isEqualTo(8);
		assertThat(lastEntry().won()).isTrue();
	}

	@Test
	void losingAShipPaysItsOwner() {
		setUp(0, 0);
		earn(0, "sire-50");
		fire(0, "A2");
		assertThat(s.team(1).gold()).isEqualTo(40);
		assertThat(lastEntry().kind()).isEqualTo("sink_payout");
		assertThat(lastEntry().ship()).isEqualTo("dinghy");
	}

	@Test
	void theSameSeedGivesTheSameRolls() {
		setUp(0.5, 100);
		earn(0, "sire-50");
		List<Event> first = buy(0, Item.BARRAGE, "C3");
		setUp(0.5, 100);
		earn(0, "sire-50");
		assertThat(buy(0, Item.BARRAGE, "C3")).isEqualTo(first);
	}

	@Test
	void anAdminCanAddAndTakeGoldButNotBelowZero() {
		setUp(0, 10);
		apply(new Command.AdjustGold(0, 40));
		assertThat(s.team(0).gold()).isEqualTo(50);
		assertThat(lastEntry().kind()).isEqualTo("admin_gold");
		apply(new Command.AdjustGold(0, -50));
		assertThat(s.team(0).gold()).isZero();
		assertThatThrownBy(() -> apply(new Command.AdjustGold(0, -1))).hasMessageContaining("only has 0");
	}

	@Test
	void anAdminsGiftCostsNoGoldOrStock() {
		setUp(0, 0);
		apply(new Command.Buy(0, "double_down", null, 1, true));
		apply(new Command.Buy(0, "double_down", null, 1, true));
		assertThat(s.team(0).doubleDown()).isEqualTo(2);
		assertThat(s.team(0).gold()).isZero();
		assertThat(lastEntry().gold()).isZero();
		// Stock is untouched: the team can still buy its own.
		apply(new Command.AdjustGold(0, 10));
		buy(0, Item.DOUBLE_DOWN, null);
		assertThat(s.team(0).doubleDown()).isEqualTo(3);
	}

	@Test
	void anAdminCanClearEffects() {
		setUp(0, 100);
		buy(0, Item.DOUBLE_DOWN, null);
		apply(new Command.ResetShop(0, "double_down"));
		assertThat(s.team(0).doubleDown()).isZero();

		buy(1, Item.SHIELD, "A1");
		apply(new Command.ResetShop(1, "shields"));
		assertThat(s.team(1).shields(now)).isEmpty();

		buy(1, Item.DECOY, "E5");
		apply(new Command.ResetShop(1, "decoys"));
		assertThat(s.team(1).decoys()).isEmpty();

		buy(1, Item.FROZEN_POWDER, null);
		apply(new Command.ResetShop(0, "frozen_powder"));
		assertThat(s.team(0).frozenShots()).isZero();

		buy(1, Item.SNOW_BLIND, null);
		apply(new Command.ResetShop(0, "snow_blind"));
		assertThat(s.team(0).snowBlind()).isZero();
		assertThatThrownBy(() -> apply(new Command.ResetShop(0, "snow_blind"))).hasMessageContaining("see just fine");

		buy(1, Item.PLUNDER, null);
		apply(new Command.ResetShop(0, "plunder"));
		assertThat(s.team(0).plundered()).isZero();

		assertThatThrownBy(() -> apply(new Command.ResetShop(0, "stock"))).hasMessageContaining("can't clear");
		assertThatThrownBy(() -> apply(new Command.ResetShop(0, "frozen_powder"))).hasMessageContaining("dry");
		assertThatThrownBy(() -> apply(new Command.ResetShop(0, "kraken"))).hasMessageContaining("can't clear");
	}

	@Test
	void clearingDecoysKeepsOnesAlreadyHit() {
		setUp(0, 100);
		apply(new Command.Buy(1, "decoy", Coord.parse("E5"), 1, true));
		apply(new Command.Buy(1, "decoy", Coord.parse("F6"), 1, true));
		earn(0, "sire-50");
		fire(0, "E5");
		apply(new Command.ResetShop(1, "decoys"));
		assertThat(s.team(1).decoys()).extracting(Coord::label).containsExactly("E5");
	}

	private Shot.Result publicResult(int owner, String coord) {
		return Views.state(s, rules, 0, now).teams().get(owner).shotsReceived().stream()
				.filter(x -> x.coord().label().equals(coord))
				.findFirst()
				.orElseThrow()
				.result();
	}
}
