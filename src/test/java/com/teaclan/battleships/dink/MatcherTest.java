package com.teaclan.battleships.dink;

import static com.teaclan.battleships.TestData.criterion;
import static com.teaclan.battleships.TestData.drop;
import static com.teaclan.battleships.TestData.loot;
import static com.teaclan.battleships.dink.Matcher.contributions;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.teaclan.battleships.TestData;
import com.teaclan.battleships.challenge.ClueTier;
import com.teaclan.battleships.config.EventConfig;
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

	@Test
	void alternativesCountUnderThePartName() {
		var c = criterion("ring-or-coffins");
		assertThat(contributions(c, loot("Hallowed Sepulchre Grand Coffin", drop("Coins", 500, 1))))
				.containsExactly(new Contribution("Grand coffins", 1));
		assertThat(contributions(c, loot("Hallowed Sepulchre Coffin", drop("Coins", 500, 1))))
				.as("the small coffins are not the grand one").isEmpty();
	}

	@Test
	void claimsSayWhichStackAndHowNarrowly() {
		var drop = loot("Kalphite Queen", drop("Coins", 5_000_000, 1), drop("Dragon pickaxe", 1, 2_000_000));
		// The pickaxe is the second stack, asked for by item and source.
		assertThat(Matcher.claims(criterion("kq-dragon-pickaxe"), drop))
				.containsExactly(new Matcher.Claim(1, 0, 1, new Contribution("Dragon pickaxe", 1)));
		// "Anything worth 1m" claims both stacks, as broadly as can be.
		assertThat(Matcher.claims(criterion("any-drop-1m"), drop))
				.extracting(Matcher.Claim::unit, Matcher.Claim::tier)
				.containsExactly(tuple(0, 2), tuple(1, 2));
		// A kill is the whole event.
		assertThat(Matcher.claims(criterion("sire-50"), new Observation.KillCount("Abyssal Sire", null)))
				.extracting(Matcher.Claim::unit).containsExactly(Matcher.WHOLE);
	}

	@Test
	void aWeightMultipliesOnlyItsSource() {
		var c = criterion("mole-claws");
		assertThat(contributions(c, loot("Molanisk", drop("Mole claw", 1, 0))))
				.containsExactly(new Contribution("Mole claw", 100));
		assertThat(contributions(c, loot("Giant Mole", drop("Mole claw", 1, 0))))
				.containsExactly(new Contribution("Mole claw", 1));
	}

	@Test
	void theShippedCompoundTasksCountEveryItemInAPart() {
		var tasks = EventConfig.rules(TestData.SHIPPED_CONFIG).tasks();
		var rev = tasks.get("revenant-loot").criterion();
		for (String weapon : List.of("Craw's bow (u)", "Thammaron's sceptre (u)", "Viggora's chainmace (u)"))
			assertThat(contributions(rev, loot("Revenant knight", drop(weapon, 1, 0))))
					.containsExactly(new Contribution("Revenant weapon", 1));
		for (String artefact : List.of("Ancient emblem", "Ancient totem", "Ancient statuette", "Ancient medallion",
				"Ancient effigy", "Ancient relic"))
			assertThat(contributions(rev, loot("Revenant imp", drop(artefact, 1, 0))))
					.containsExactly(new Contribution("Ancient artefacts", 1));

		var limbs = tasks.get("dragon-limbs-lump-or-metal-slice").criterion();
		for (String part : List.of("Dragon limbs", "Dragon metal lump", "Dragon metal slice"))
			assertThat(contributions(limbs, loot("Rune dragon", drop(part, 1, 0))))
					.as("the kill counts towards the 400 too")
					.contains(new Contribution("Dragon limbs, lump or slice", 1));
		assertThat(contributions(limbs, loot("Adamant dragon", drop("Dragon bones", 1, 0))))
				.containsExactly(new Contribution("Adamant or rune dragon kills", 1));

		var gg = tasks.get("grotesque-guardians-unique").criterion();
		for (String unique : List.of("Granite hammer", "Granite gloves", "Granite ring", "Black tourmaline core",
				"Jar of stone"))
			assertThat(contributions(gg, loot("Dusk", drop(unique, 1, 0))))
					.containsExactly(new Contribution("Grotesque Guardians unique", 1));
		assertThat(contributions(gg, new Observation.Pet("Noon")))
				.containsExactly(new Contribution("Grotesque Guardians unique", 1));
		assertThat(contributions(gg, loot("Dusk", drop("Granite dust", 500, 0))))
				.containsExactly(new Contribution("Granite dust", 500));
		assertThat(contributions(gg, loot("Mad Angel", drop("Granite dust", 500, 0)))).isEmpty();
	}

	@Test
	void aPartThatListsItemsKeepsTheItemThatMatched() {
		var tasks = EventConfig.rules(TestData.SHIPPED_CONFIG).tasks();
		var rev = tasks.get("revenant-loot").criterion();
		assertThat(Matcher.claims(rev, loot("Revenant imp", drop("Ancient relic", 1, 0))))
				.extracting(Matcher.Claim::contribution)
				.containsExactly(new Contribution("Ancient artefacts", 1, "Ancient relic"));
		// A part that counts kills has no item of its own: it is credited under its name.
		var limbs = tasks.get("dragon-limbs-lump-or-metal-slice").criterion();
		assertThat(Matcher.claims(limbs, loot("Adamant dragon", drop("Dragon bones", 1, 0))))
				.extracting(Matcher.Claim::contribution)
				.containsExactly(new Contribution("Adamant or rune dragon kills", 1, "Adamant or rune dragon kills"));
	}

	@Test
	void agilityLapsCountPerCourse() {
		var tasks = EventConfig.rules(TestData.SHIPPED_CONFIG).tasks();
		var rooftops = tasks.get("rooftop-laps").criterion();
		assertThat(contributions(rooftops, new Observation.KillCount("Seers' Village Rooftop", null, true)))
				.containsExactly(new Contribution("Seers' Village Rooftop", 1));
		assertThat(contributions(rooftops, new Observation.KillCount("Ape Atoll Agility", null, true))).isEmpty();
		assertThat(contributions(tasks.get("ape-atoll-laps").criterion(),
				new Observation.KillCount("Ape Atoll Agility", null, true)))
				.containsExactly(new Contribution("Ape Atoll Agility", 1));
		var wyrm = tasks.get("colossal-wyrm-laps").criterion();
		for (String course : List.of("Colossal Wyrm Agility Course (Basic)", "Colossal Wyrm Agility Course (Advanced)"))
			assertThat(contributions(wyrm, new Observation.KillCount(course, null, true)))
					.containsExactly(new Contribution(course, 1));
	}

	@Test
	void journaledKillsFromBeforeTheLapFlagStillRead() {
		assertThat(com.teaclan.battleships.engine.Journal.read("""
				{"kind": "kill_count", "boss": "Vorkath", "seconds": null}""", Observation.class))
				.isEqualTo(new Observation.KillCount("Vorkath", null));
	}

	@Test
	void theShippedSkillingTasksCountTheirMinigameLoot() {
		var tasks = EventConfig.rules(TestData.SHIPPED_CONFIG).tasks();
		var gotr = tasks.get("gotr-uniques").criterion();
		assertThat(contributions(gotr, loot("Guardians of the Rift", drop("Abyssal needle", 1, 0))))
				.containsExactly(new Contribution("Abyssal needle", 1));
		assertThat(contributions(gotr, new Observation.Pet("Abyssal protector"))).hasSize(1);

		// Either part finishes it: the pickaxe, or enough packs opened.
		var pick = tasks.get("broken-dragon-pickaxe").criterion();
		assertThat(contributions(pick, loot("Ore Pack (Volcanic Mine)", drop("Dragon pickaxe (broken)", 1, 0))))
				.contains(new Contribution("Broken dragon pickaxe", 1));
		assertThat(contributions(pick, loot("Ore Pack (Volcanic Mine)", drop("Runite ore", 3, 0))))
				.containsExactly(new Contribution("Ore packs", 1));
		assertThat(contributions(pick, loot("Kalphite Queen", drop("Dragon pickaxe (broken)", 1, 0)))).isEmpty();

		// Wintertodt loot has arrived from both the supply crate and, since the rework, the reward cart.
		var wintertodt = tasks.get("wintertodt-uniques").criterion();
		for (String source : List.of("Supply crate (Wintertodt)", "Reward cart (Wintertodt)"))
			assertThat(contributions(wintertodt, loot(source, drop("Dragon axe", 1, 0)))).hasSize(1);
		assertThat(contributions(wintertodt, loot("Dagannoth Rex", drop("Dragon axe", 1, 0)))).isEmpty();

		// RuneLite names the high gamble's loot this, and Dink sends it only with lootIncludeGambles on.
		assertThat(contributions(tasks.get("ba-granite-shield").criterion(),
				loot("Barbarian Assault high gamble", drop("Granite shield", 1, 0)))).hasSize(1);

		// Hueycoatl hides and obsidian throwing rings drop in stacks, but a stack is one unique.
		assertThat(contributions(tasks.get("hueycoatl-unique").criterion(),
				loot("The Hueycoatl", drop("Hueycoatl hide", 3, 401457))))
				.containsExactly(new Contribution("Hueycoatl hide", 1));
		assertThat(contributions(tasks.get("tzhaar-uniques").criterion(),
				loot("TzHaar-Xil", drop("Toktz-xil-ul", 29, 200))))
				.containsExactly(new Contribution("Toktz-xil-ul", 1));

		assertThat(contributions(tasks.get("trophy-fish").criterion(),
				loot("Deep sea trawling", drop("Swift marlin", 1, 0)))).hasSize(1);
		assertThat(contributions(tasks.get("any-skilling-pet").criterion(), new Observation.Pet("Giant Squirrel")))
				.hasSize(1);

		// One emptied bird house is one, whatever it held; Dink capitalises "Bird House".
		var houses = tasks.get("bird-houses").criterion();
		assertThat(contributions(houses, loot("Redwood Bird House", drop("Bird nest", 1, 0), drop("Feather", 40, 2))))
				.containsExactly(new Contribution("value", 1));
		assertThat(contributions(houses, loot("Bird nest", drop("Ranarr seed", 1, 0)))).isEmpty();

		// Only a Magic seed from a pack counts, so taking a pack's seeds over several clicks can't inflate it.
		var guild = tasks.get("farming-guild").criterion();
		assertThat(contributions(guild, loot("Seed pack", drop("Snapdragon seed", 1, 0), drop("Magic seed", 1, 0))))
				.containsExactly(new Contribution("Magic seeds", 1));
		assertThat(contributions(guild, loot("Seed pack", drop("Snapdragon seed", 1, 0)))).isEmpty();
		assertThat(contributions(guild, loot("Bird nest", drop("Magic seed", 1, 0)))).isEmpty();
		assertThat(contributions(guild, new Observation.KillCount("Hespori", null)))
				.containsExactly(new Contribution("Hespori kills", 1));
	}

	@Test
	void theBisCapesTaskTakesAKillOfEachBossAndAnyFollowerComponent() {
		var capes = EventConfig.rules(TestData.SHIPPED_CONFIG).tasks().get("bis-capes").criterion();
		assertThat(contributions(capes, new Observation.KillCount("TzKal-Zuk", null)))
				.containsExactly(new Contribution("TzKal-Zuk", 1));
		assertThat(contributions(capes, new Observation.KillCount("Sol Heredit", null)))
				.containsExactly(new Contribution("Sol Heredit", 1));
		// The followers have no kill count, so the component they always drop stands in for the kill.
		assertThat(contributions(capes, loot("Porazdir", drop("Demon's heart", 1, 0))))
				.containsExactly(new Contribution("Mage Arena II component", 1));
		assertThat(contributions(capes, loot("Derwen", drop("Justiciar's hand", 1, 0)))).isEmpty();
	}

	private static Observation elite(Drop... items) {
		return new Observation.Clue(ClueTier.ELITE, List.of(items), null);
	}

	private static Observation beginner(int quantity) {
		return new Observation.Clue(ClueTier.BEGINNER, List.of(drop("Cabbage", quantity, 1)), null);
	}
}
