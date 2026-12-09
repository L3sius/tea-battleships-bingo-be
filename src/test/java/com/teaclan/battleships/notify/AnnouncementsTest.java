package com.teaclan.battleships.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;

import org.junit.jupiter.api.Test;

import com.teaclan.battleships.TestData;
import com.teaclan.battleships.game.Board;
import com.teaclan.battleships.game.Coord;
import com.teaclan.battleships.game.Event;
import com.teaclan.battleships.game.GameState;
import com.teaclan.battleships.game.GameState.Shot.Result;
import com.teaclan.battleships.game.Rules;
import com.teaclan.battleships.game.Shop;

class AnnouncementsTest {
	private static final Instant T0 = Instant.parse("2027-01-01T12:00:00Z");
	private static final IntFunction<String> NAMES = id -> id == 0 ? "Red" : "Blue";
	/** Always the first line, so the text can be checked exactly. */
	private static final Announcements.Pick FIRST = n -> 0;
	private final Rules rules = new Rules(Board.square(6), List.of(new Rules.ShipSpec("boat", "Galleon", 2, null)),
			TestData.challenges().byId(), T0.plusSeconds(3600));

	private List<Announcements.Announcement> of(Event... events) {
		return Announcements.of(List.of(events), NAMES, rules, FIRST);
	}

	private static Event.ShotFired shot(Result result, String ship) {
		return new Event.ShotFired(0, 1, Coord.parse("C4"), result, ship, null, 1, T0);
	}

	private static Event.PortSarim bought(Shop.Item item, int gold) {
		return new Event.PortSarim(new GameState.Entry("bought", 0, T0, item, null, null, 10, gold, null, null, null,
				1, "Bossing"));
	}

	@Test
	void shotsSayWhoFiredWhereAndWhatHappened() {
		assertThat(of(shot(Result.MISS, null), shot(Result.HIT, null), shot(Result.SUNK, "boat")))
				.extracting(Announcements.Announcement::title, Announcements.Announcement::body,
						Announcements.Announcement::colour)
				.containsExactly(
						tuple("Red fires at C4", "Splash. Nothing but cold water.", "blurple"),
						tuple("Red fires at C4", "Hit! Something of Blue's is out there.", "gold"),
						tuple("Red fires at C4", "Direct hit. Blue's Galleon goes down.", "red"));
	}

	@Test
	void aDecoyReadsExactlyLikeAHit() {
		for (int i = 0; i < 5; i++) {
			int line = i;
			Announcements.Pick pick = n -> line % n;
			assertThat(Announcements.of(List.of(shot(Result.DECOY, null)), NAMES, rules, pick))
					.isEqualTo(Announcements.of(List.of(shot(Result.HIT, null)), NAMES, rules, pick));
		}
	}

	@Test
	void theLifeboatHasItsOwnName() {
		assertThat(of(shot(Result.SUNK, Rules.LIFEBOAT.key())).getFirst().body()).contains("Blue's Lifeboat");
	}

	@Test
	void everyLineFillsAllItsBlanks() {
		for (int i = 0; i < 12; i++) {
			int line = i;
			Announcements.Pick pick = n -> line % n;
			List<Event> events = new ArrayList<>(List.of(new Event.GameStarted(T0),
					shot(Result.MISS, null), shot(Result.HIT, null), shot(Result.SUNK, "boat"),
					new Event.TaskCompleted(0, "t", "Zulrah's scales", "Alice", T0),
					new Event.TaskCompleted(0, "t", "Zulrah's scales", null, T0),
					new Event.GameFinished(0, "fleet_sunk", T0), new Event.GameFinished(0, "time_up", T0),
					new Event.GameFinished(null, "time_up", T0)));
			for (Shop.Item item : Shop.Item.values()) {
				events.add(bought(item, 25));
				events.add(bought(item, 0));
			}
			List<Announcements.Announcement> posts = new ArrayList<>(
					Announcements.of(events, NAMES, rules, pick));
			posts.add(Announcements.death("Alice", "Red", "Vet'ion", false, pick));
			posts.add(Announcements.death("Alice", "Red", "Some PKer", true, pick));
			posts.add(Announcements.death("Alice", "Red", null, false, pick));
			assertThat(posts).hasSize(events.size() + 3)
					.allSatisfy(a -> assertThat(a.title() + a.body()).doesNotContain("{", "}"));
		}
	}

	@Test
	void taskCompletionsCreditThePlayer() {
		assertThat(of(new Event.TaskCompleted(0, "t", "Zulrah's scales", "Alice", T0),
				new Event.TaskCompleted(1, "t", "Zulrah's scales", null, T0)))
				.extracting(Announcements.Announcement::title, Announcements.Announcement::body)
				.containsExactly(
						tuple("Red earns a bullet", "Alice finished Zulrah's scales. One more bullet for Red."),
						tuple("Blue earns a bullet", "Zulrah's scales is done. One more bullet for Blue."));
	}

	@Test
	void shopBuysNameTheItemAndAGiftSaysSo() {
		assertThat(of(bought(Shop.Item.WHITEOUT, 40), bought(Shop.Item.SONAR, 0)))
				.extracting(Announcements.Announcement::title, Announcements.Announcement::body)
				.containsExactly(
						tuple("Red buys Whiteout", "Red hands over 40 gold at Port Sarim. Let's see if it was worth it."),
						tuple("Port Sarim gifts Red Sonar", "Ping... ping... Red is listening to the deep."));
		// Other ledger lines (salvage, payouts) are not purchases.
		assertThat(of(new Event.PortSarim(new GameState.Entry("salvage", 0, T0, null, Coord.parse("A1"), null,
				null, 5, false, null, null, 1)))).isEmpty();
	}

	@Test
	void deathsNameTheKillerWhenThereIsOne() {
		assertThat(Announcements.death("Alice", "Red", "Vet'ion", false, FIRST))
				.isEqualTo(new Announcements.Announcement("Alice has died",
						"Alice has been killed by Vet'ion. Red pours one out.", "red"));
		assertThat(Announcements.death("Alice", "Red", null, false, FIRST).body())
				.isEqualTo("Alice died. Nobody's quite sure how.");
		assertThat(Announcements.death("Alice", "Red", "Some PKer", true, FIRST).body()).contains("Wilderness");
	}

	@Test
	void aFamousKillerSometimesGetsItsOwnLine() {
		assertThat(Announcements.death("Alice", "Red", "TzTok-Jad", false, FIRST).body())
				.isEqualTo("Alice missed a prayer switch. Jad did not miss.");
		assertThat(Announcements.death("Alice", "Red", "TzTok-Jad", false, n -> n == 2 ? 1 : 0).body())
				.isEqualTo("Alice has been killed by TzTok-Jad. Red pours one out.");
		// A PK by a player who happens to share a boss's name is still a PK.
		assertThat(Announcements.death("Alice", "Red", "Zulrah", true, FIRST).body()).contains("Wilderness");
	}

	@Test
	void startAndFinishAreAnnounced() {
		assertThat(of(new Event.GameStarted(T0), new Event.GameFinished(1, "fleet_sunk", T0),
				new Event.GameFinished(null, "time_up", T0)))
				.extracting(Announcements.Announcement::title, Announcements.Announcement::body)
				.containsExactly(
						tuple("The battle has begun",
								"Fleets are hidden and the guns are loaded. Every task you finish is a bullet."),
						tuple("Blue wins", "Blue sank the whole enemy fleet. The sea belongs to them."),
						tuple("The battle is over", "It ends in a draw. Everyone's equally wet."));
	}

	@Test
	void privateAndBookkeepingEventsStayQuiet() {
		assertThat(of(new Event.TeamUpdated(0), new Event.RosterChanged(1))).isEmpty();
	}
}
