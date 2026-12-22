package com.teaclan.battleships.crew;

import static com.teaclan.battleships.TestData.criterion;
import static com.teaclan.battleships.TestData.drop;
import static com.teaclan.battleships.TestData.loot;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.teaclan.battleships.TestData;
import com.teaclan.battleships.challenge.ClueFilter;
import com.teaclan.battleships.challenge.ClueTier;
import com.teaclan.battleships.challenge.Criterion;
import com.teaclan.battleships.dink.Observation;
import com.teaclan.battleships.game.Board;
import com.teaclan.battleships.game.Command;
import com.teaclan.battleships.game.Coord;
import com.teaclan.battleships.game.Game;
import com.teaclan.battleships.game.GameState;
import com.teaclan.battleships.game.Rules;
import com.teaclan.battleships.game.Shop;

class CrewTest {
	private static final Instant NOW = Instant.parse("2027-01-01T12:00:00Z");
	private static final ItemSources WIKI = new ItemSources(Map.of(
			"Twisted bow", List.of("Chambers of Xeric"),
			"Olmlet", List.of("Chambers of Xeric"),
			"Mole claw", List.of("Giant Mole", "Molanisk"),
			"Mole skin", List.of("Giant Mole"),
			"Ring of endurance", List.of("Skeleton (Barrows)")));

	private static Activity.Seen at(int minutesAgo, Observation o) {
		return new Activity.Seen(NOW.minus(Duration.ofMinutes(minutesAgo)), o);
	}

	@Test
	void placesComeFromTheTaskOrFromTheWiki() {
		assertThat(Places.of(criterion("sire-50"), WIKI).sources()).containsExactly("abyssal sire");
		assertThat(Places.of(criterion("cox-uniques"), WIKI).sources()).containsExactly("chambers of xeric");
		assertThat(Places.of(criterion("mole-parts"), WIKI).breadth()).isEqualTo(2);
		assertThat(Places.of(criterion("elite-clue-150k-200k"), WIKI).has(ClueTier.ELITE)).isTrue();
		// Compound tasks take every part's places.
		assertThat(Places.of(criterion("sire-chest-day"), WIKI).sources()).contains("abyssal sire");
		// Any drop worth 1m: everything helps, so nothing is named.
		assertThat(Places.of(criterion("any-drop-1m"), WIKI).breadth()).isZero();
	}

	@Test
	void aCrypticCasketHasNoPlaceSinceAnyOtherSpotWouldNotHelp() {
		var cryptic = new Criterion.Clue(ClueTier.HARD, new ClueFilter.Region(List.of(12345)));
		assertThat(Places.of(cryptic, WIKI).breadth()).isZero();
		assertThat(Places.of(new Criterion.Clue(ClueTier.HARD, new ClueFilter.Count()), WIKI).has(ClueTier.HARD)).isTrue();
	}

	@Test
	void aWikiNameMatchesDinksWithoutItsBrackets() {
		Places ring = Places.of(criterion("ring-or-coffins"), WIKI);
		assertThat(ring.has("Skeleton")).isTrue();
		assertThat(ring.has("skeleton (barrows)")).isTrue();
		assertThat(ring.has("Skeleton mage")).isFalse();
	}

	@Test
	void aKillAndItsLootCountOnceWhenDinkNamesTheBossTwoWays() {
		// Dink's kill count says "Whisperer", its loot "The Whisperer": one activity, and it helps the tasks
		// written either way.
		List<Activity> doing = Activity.of(List.of(
				at(10, new Observation.KillCount("Whisperer", null)),
				at(10, loot("The Whisperer", drop("Shadow quartz", 1, 0))),
				at(5, new Observation.KillCount("Whisperer", null)),
				at(5, loot("The Whisperer", drop("Shadow quartz", 1, 0)))), 2);
		assertThat(doing).hasSize(1);
		Activity whisperer = doing.getFirst();
		assertThat(whisperer.count()).isEqualTo(2);
		assertThat(whisperer.helps(new Places(Set.of("whisperer"), Set.of()))).isTrue();
		assertThat(whisperer.helps(new Places(Set.of("the whisperer"), Set.of()))).isTrue();
		assertThat(whisperer.helps(new Places(Set.of("the leviathan"), Set.of()))).isFalse();
	}

	@Test
	void aKillAloneHelpsATaskWhoseSourceTheWikiNamesWithThe() {
		// The wiki's drop tables say "The Hueycoatl"; a lone kill count says "Hueycoatl".
		Activity kill = Activity.of(List.of(at(1, new Observation.KillCount("Hueycoatl", null))), 1).getFirst();
		assertThat(kill.helps(new Places(Set.of("the hueycoatl"), Set.of()))).isTrue();
		assertThat(new Places(Set.of("hueycoatl"), Set.of()).has("The Hueycoatl")).isTrue();
		// Only a leading "The": a name that merely contains it stays apart.
		assertThat(new Places(Set.of("the hueycoatl"), Set.of()).has("Other Hueycoatl")).isFalse();
	}

	@Test
	void aKillAndItsLootCountOnceAndTheBusiestActivityLeads() {
		List<Activity> doing = Activity.of(List.of(
				at(20, new Observation.KillCount("Abyssal Sire", null)),
				at(20, loot("Abyssal Sire", drop("Ashes", 1, 0))),
				at(12, new Observation.Clue(ClueTier.HARD, List.of(), null)),
				at(10, new Observation.KillCount("Abyssal Sire", null)),
				at(10, loot("Abyssal Sire", drop("Ashes", 1, 0))),
				at(5, new Observation.Pet("Abyssal orphan"))), 2);
		assertThat(doing).extracting(Activity::kind, Activity::label, Activity::count)
				.containsExactly(tuple("source", "Abyssal Sire", 2),
						tuple("clue", "hard", 1));
		assertThat(doing.getFirst().since()).isEqualTo(NOW.minus(Duration.ofMinutes(20)));
	}

	@Test
	void theActivityAPlayerMovedToLeadsOverABusierOneTheyLeft() {
		// Thirteen Venator kills twenty minutes ago, then three Spindel kills in the last few: Spindel is what they're
		// doing, though the window still counts both in full.
		List<Activity.Seen> seen = new ArrayList<>();
		for (int m = 30; m > 17; m--) {
			seen.add(at(m, new Observation.KillCount("Venator", null)));
		}
		for (int m = 3; m > 0; m--) {
			seen.add(at(m, new Observation.KillCount("Spindel", null)));
		}
		assertThat(Activity.of(seen, 2)).extracting(Activity::label, Activity::count)
				.containsExactly(tuple("Spindel", 3), tuple("Venator", 13));
	}

	@Test
	void aSlowBossWithNoKillInTheLastFewMinutesStillLeadsByItsLatestKill() {
		// Seven minutes a kill: none in the lead's span but the last, which an older, busier activity can't beat.
		List<Activity> doing = Activity.of(List.of(
				at(29, loot("Skeleton", drop("Bones", 1, 0))),
				at(28, loot("Skeleton", drop("Bones", 1, 0))),
				at(27, loot("Skeleton", drop("Bones", 1, 0))),
				at(14, new Observation.KillCount("Phosani's Nightmare", null)),
				at(7, new Observation.KillCount("Phosani's Nightmare", null))), 2);
		assertThat(doing).extracting(Activity::label).containsExactly("Phosani's Nightmare", "Skeleton");
	}

	@Test
	void presenceFollowsPostsLoginsAndLogouts() {
		assertThat(Presence.NEVER.after("LOGIN", NOW.minus(Duration.ofMinutes(1)), 420).status(NOW))
				.as("logging in is being around, not being busy").isEqualTo(Presence.Status.ONLINE);
		Presence p = Presence.NEVER.after("LOGIN", NOW.minus(Duration.ofMinutes(90)), 420);
		assertThat(p.status(NOW)).as("logged in, then silent for an hour and a half").isEqualTo(Presence.Status.OFFLINE);
		p = p.after("LOOT", NOW.minus(Duration.ofMinutes(30)), null);
		assertThat(p.status(NOW)).isEqualTo(Presence.Status.ONLINE);
		p = p.after("KILL_COUNT", NOW.minus(Duration.ofMinutes(2)), null);
		assertThat(p.status(NOW)).isEqualTo(Presence.Status.ACTIVE);
		p = p.after("LOGOUT", NOW.minus(Duration.ofMinutes(1)), null);
		assertThat(p.status(NOW)).isEqualTo(Presence.Status.OFFLINE);
		assertThat(p.lastSeen()).isEqualTo(NOW.minus(Duration.ofMinutes(1)));
		assertThat(p.world()).isEqualTo(420);
	}

	@Test
	void anAltsPresenceCountsForItsMain() {
		Presence quiet = Presence.NEVER.after("LOOT", NOW.minus(Duration.ofHours(5)), null);
		Presence busy = Presence.NEVER.after("LOOT", NOW.minus(Duration.ofMinutes(1)), null);
		assertThat(Presence.best(List.of(quiet, busy), NOW)).isEqualTo(busy);
		assertThat(Presence.best(List.of(), NOW)).isEqualTo(Presence.NEVER);
	}

	@Test
	void thePageListsEachPlayersActivityAndTheTasksItHelpsMostSpecificFirst() {
		Rules rules = new Rules(Board.square(6), List.of(new Rules.ShipSpec("boat", "Boat", 1, null)),
				TestData.challenges().byId(), null);
		GameState s = new GameState();
		Instant start = NOW.minus(Duration.ofHours(1));
		List<Command> setup = List.of(
				new Command.CreateTeam("Red", "red-hash"), new Command.CreateTeam("Blue", "blue-hash"),
				new Command.AddMember(0, "Alice"), new Command.AddAccount(0, "Alice", "Alice"),
				new Command.AddAccount(0, "Alice", "Alice Alt"),
				new Command.AddMember(1, "Bob"), new Command.AddAccount(1, "Bob", "Bob"),
				new Command.PlaceShip(0, "boat", Coord.parse("A1"), 0),
				new Command.PlaceShip(1, "boat", Coord.parse("A1"), 0),
				new Command.StartGame(),
				new Command.Observe("Alice Alt", loot("Molanisk", drop("Mole claw", 1, 0))));
		setup.forEach(c -> Game.handle(s, rules, c, start));

		Map<String, List<Activity.Seen>> recent = Map.of(
				"alice alt", List.of(at(8, loot("Giant Mole", drop("Mole claw", 1, 0))),
						at(4, loot("Giant Mole", drop("Big bones", 1, 0)))));
		Map<String, Activity.Seen> latest = Map.of(
				"alice alt", at(4, loot("Giant Mole", drop("Big bones", 1, 0))),
				"bob", new Activity.Seen(NOW.minus(Duration.ofDays(1)), new Observation.KillCount("Abyssal Sire", null)));
		Map<String, Presence> presence = Map.of(
				"alice alt", Presence.NEVER.after("LOOT", NOW.minus(Duration.ofMinutes(4)), null),
				"bob", Presence.NEVER.after("LOGOUT", NOW.minus(Duration.ofDays(1)), null));

		Crew.View view = Crew.build(s, rules, Crew.places(rules, WIKI), recent, latest,
				rsn -> presence.getOrDefault(rsn.toLowerCase(), Presence.NEVER), NOW);

		Crew.Player alice = view.teams().get(0).players().getFirst();
		assertThat(alice.status()).isEqualTo("active");
		assertThat(alice.activities()).hasSize(1);
		Crew.Doing mole = alice.activities().getFirst();
		assertThat(mole.label()).isEqualTo("Giant Mole");
		assertThat(mole.count()).isEqualTo(2);
		// "Mole claws" (claws only, but from two places) and "Mole claw and skin": the one already under way leads.
		assertThat(mole.helps()).extracting(Crew.Help::id).containsExactly("mole-claws", "mole-parts");
		assertThat(alice.credits()).extracting(GameState.Credit::task).containsExactly("mole-claws");
		assertThat(alice.last()).isNull();

		Crew.Player bob = view.teams().get(1).players().getFirst();
		assertThat(bob.status()).isEqualTo("offline");
		assertThat(bob.activities()).isEmpty();
		assertThat(bob.last().label()).isEqualTo("Abyssal Sire");
		assertThat(bob.last().helps()).extracting(Crew.Help::id).containsExactly("sire-50", "sire-chest-day");
	}

	@Test
	void aWhitedOutTaskHelpsNothingUntilTheWhiteoutEnds() {
		var shop = new Shop(0, null, Map.of(),
				Map.of(Shop.Item.WHITEOUT, new Shop.Stock(10, 1, null, 24, null, null)));
		Rules rules = new Rules(Board.square(6), List.of(new Rules.ShipSpec("boat", "Boat", 1, null)),
				TestData.challenges().byId(), null, shop);
		GameState s = new GameState();
		List<Command> setup = List.of(
				new Command.CreateTeam("Red", "red-hash"), new Command.CreateTeam("Blue", "blue-hash"),
				new Command.AddMember(1, "Bob"), new Command.AddAccount(1, "Bob", "Bob"),
				new Command.PlaceShip(0, "boat", Coord.parse("A1"), 0),
				new Command.PlaceShip(1, "boat", Coord.parse("A1"), 0),
				new Command.StartGame(),
				new Command.Buy(0, "whiteout", null, 1, true, "Slayer"));
		setup.forEach(c -> Game.handle(s, rules, c, NOW));
		Map<String, List<Activity.Seen>> recent = Map.of(
				"bob", List.of(at(5, new Observation.KillCount("Abyssal Sire", null))));

		Crew.View during = Crew.build(s, rules, Crew.places(rules, WIKI), recent, Map.of(), rsn -> Presence.NEVER, NOW);
		assertThat(during.teams().get(1).players().getFirst().activities().getFirst().helps()).isEmpty();

		Crew.View after = Crew.build(s, rules, Crew.places(rules, WIKI), recent, Map.of(), rsn -> Presence.NEVER,
				NOW.plus(Duration.ofHours(24)));
		assertThat(after.teams().get(1).players().getFirst().activities().getFirst().helps())
				.extracting(Crew.Help::id).containsExactly("sire-50", "sire-chest-day");
	}

	@Test
	void beforeTheStartAnActivityNamesNoTasks() {
		Rules rules = new Rules(Board.square(6), List.of(new Rules.ShipSpec("boat", "Boat", 1, null)),
				TestData.challenges().byId(), null);
		GameState s = new GameState();
		List.<Command>of(new Command.CreateTeam("Red", "red-hash"), new Command.AddMember(0, "Bob"),
				new Command.AddAccount(0, "Bob", "Bob")).forEach(c -> Game.handle(s, rules, c, NOW));
		Map<String, List<Activity.Seen>> recent = Map.of(
				"bob", List.of(at(5, new Observation.KillCount("Abyssal Sire", null))));

		Crew.View view = Crew.build(s, rules, Crew.places(rules, WIKI), recent, Map.of(), rsn -> Presence.NEVER, NOW);
		Crew.Doing sire = view.teams().getFirst().players().getFirst().activities().getFirst();
		assertThat(sire.label()).isEqualTo("Abyssal Sire");
		assertThat(sire.helps()).isEmpty();
	}
}
