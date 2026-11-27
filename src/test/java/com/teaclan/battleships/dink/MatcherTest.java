package com.teaclan.battleships.dink;

import static com.teaclan.battleships.TestData.criterion;
import static com.teaclan.battleships.TestData.drop;
import static com.teaclan.battleships.TestData.loot;
import static com.teaclan.battleships.dink.Matcher.contributions;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.teaclan.battleships.challenge.ClueTier;
import com.teaclan.battleships.dink.Matcher.Contribution;

/** Ported from Tweetea's {@code tests/matcher.rs}, against the same example challenges. */
class MatcherTest {
	@Test
	void itemSourcesAreEnforced() {
		var c = criterion("kq-dragon-pickaxe");
		assertThat(contributions(c, loot("Kalphite Queen", drop("Dragon pickaxe", 1, 0))))
				.containsExactly(new Contribution("Dragon pickaxe", 1));
		assertThat(contributions(c, loot("Venenatis", drop("Dragon pickaxe", 1, 0)))).isEmpty();
		assertThat(contributions(c, loot("kalphite  queen", drop("DRAGON PICKAXE", 1, 0)))).hasSize(1);
	}

	@Test
	void eachItemReportsUnderItsOwnKey() {
		var c = criterion("malediction-ward");
		var got = contributions(c, loot("Scorpia", drop("Malediction shard 3", 1, 0), drop("Malediction shard 2", 1, 0)));
		// Shard 2 only counts from the Crazy archaeologist.
		assertThat(got).containsExactly(new Contribution("Malediction shard 3", 1));
	}

	@Test
	void valueFiltersCountStacks() {
		var items = loot("Zulrah", drop("Zulrah's scales", 20_000, 40), drop("Tanzanite fang", 1, 1_500_000),
				drop("Onyx", 1, 2_000_000));
		assertThat(contributions(criterion("any-drop-1m"), items)).containsExactly(new Contribution("value", 2));
	}

	@Test
	void clueFiltersCheckTierValueAndExactStacks() {
		var c = criterion("elite-clue-150k-200k");
		assertThat(contributions(c, elite(drop("Coins", 160_000, 1)))).hasSize(1);
		assertThat(contributions(c, elite(drop("Coins", 260_000, 1)))).isEmpty();
		var cabbage = criterion("beginner-clue-9-cabbage");
		assertThat(contributions(cabbage, beginner(9))).hasSize(1);
		assertThat(contributions(cabbage, beginner(8))).isEmpty();
	}

	@Test
	void timedKillsNeedATimeWithinTheLimit() {
		var c = criterion("fight-caves-26m");
		assertThat(contributions(c, new Observation.KillCount("TzTok-Jad", 1500))).hasSize(1);
		assertThat(contributions(c, new Observation.KillCount("TzTok-Jad", 1600))).isEmpty();
		assertThat(contributions(c, new Observation.KillCount("TzTok-Jad", null))).isEmpty();
	}

	@Test
	void namedEventsMatchCaseInsensitively() {
		assertThat(contributions(criterion("any-raid-pet"), new Observation.Pet("olmlet")))
				.containsExactly(new Contribution("Olmlet", 1));
		assertThat(contributions(criterion("ca-noxious-foe"), new Observation.CombatAchievement("Noxious Foe")))
				.hasSize(1);
		assertThat(contributions(criterion("sire-50"), new Observation.Pet("Abyssal Sire"))).isEmpty();
	}

	@Test
	void compoundPartsCountUnderThePartName() {
		var c = criterion("sire-chest-day");
		assertThat(contributions(c, new Observation.KillCount("Abyssal Sire", null)))
				.containsExactly(new Contribution("Abyssal Sire kills", 1));
		assertThat(contributions(c, new Observation.Clue(ClueTier.HARD, List.of(), null)))
				.containsExactly(new Contribution("Hard casket", 1));
	}

	private static Observation elite(Drop... items) {
		return new Observation.Clue(ClueTier.ELITE, List.of(items), null);
	}

	private static Observation beginner(int quantity) {
		return new Observation.Clue(ClueTier.BEGINNER, List.of(drop("Cabbage", quantity, 1)), null);
	}
}
