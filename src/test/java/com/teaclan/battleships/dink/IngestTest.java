package com.teaclan.battleships.dink;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.teaclan.battleships.TestData;
import com.teaclan.battleships.challenge.ClueTier;
import com.teaclan.battleships.config.EventConfig;

/** Ported from Tweetea's {@code tests/dink.rs}, plus the raid dedup cases Tweetea got wrong. */
class IngestTest {
	private static final Instant AT = Instant.parse("2026-01-01T00:00:00Z");

	private final Ingest ingest = new Ingest(EventConfig.ingest(TestData.CONFIG));

	/** An in-memory stand-in for the observations table. */
	private final List<Object[]> accepted = new ArrayList<>();
	private final Ingest.RecentLoot recent = (rsn, source, since) -> accepted.stream()
			.filter(r -> Names.same((String) r[0], rsn) && Names.same((String) r[1], source)
					&& !((Instant) r[3]).isBefore(since))
			.map(r -> (String) r[2])
			.toList();

	private static Payload payload(String type, String extra) {
		return Payload.parse("""
				{"type": "%s", "playerName": "Zezima", "accountType": "NORMAL", "seasonalWorld": "false",
				 "dinkAccountHash": "abc", "regionId": 12850, "extra": %s, "embeds": []}""".formatted(type, extra));
	}

	private static Payload loot(String source) {
		return payload("LOOT", """
				{"source": "%s", "category": "NPC", "killCount": 60,
				 "items": [{"id": 1, "name": "Dragon pickaxe", "quantity": 1, "priceEach": 1200000}]}"""
				.formatted(source));
	}

	private Ingest.Verdict accept(Payload p, Instant at) {
		Ingest.Verdict v = ingest.accept(p, at, recent);
		if (v instanceof Ingest.Observe(var rsn, var obs) && obs.lootSource() != null) {
			accepted.add(new Object[] {rsn, obs.lootSource(), Ingest.fingerprint(obs), at});
		}
		return v;
	}

	private Observation observed(Payload p) {
		if (accept(p, AT) instanceof Ingest.Observe(var rsn, var obs) && rsn.equals("Zezima")) {
			return obs;
		}
		throw new AssertionError("not observed: " + p);
	}

	@Test
	void eachUsedTypeBecomesAnObservation() {
		assertThat(observed(loot("Kalphite Queen"))).isEqualTo(
				new Observation.Loot("Kalphite Queen", List.of(new Drop("Dragon pickaxe", 1, 1_200_000))));
		var clue = observed(payload("CLUE", """
				{"clueType": "Elite", "numberCompleted": 3, "items": [{"name": "Coins", "quantity": "1,000", "priceEach": 1}]}"""));
		assertThat(clue).isEqualTo(new Observation.Clue(ClueTier.ELITE, List.of(new Drop("Coins", 1000, 1)), 12850));
		assertThat(observed(payload("KILL_COUNT", """
				{"boss": "TzTok-Jad", "count": 3, "time": "PT25M59.4S", "isPersonalBest": true}""")))
				.isEqualTo(new Observation.KillCount("TzTok-Jad", 1560));
		assertThat(observed(payload("KILL_COUNT", """
				{"boss": "Ardougne Rooftop", "count": 200, "gameMessage": "Your Ardougne Rooftop lap count is: 200."}""")))
				.isEqualTo(new Observation.KillCount("Ardougne Rooftop", null, true));
		assertThat(observed(payload("KILL_COUNT", """
				{"boss": "Vorkath", "count": 9, "gameMessage": "Your Vorkath kill count is: 9."}""")))
				.isEqualTo(new Observation.KillCount("Vorkath", null, false));
		assertThat(observed(payload("SLAYER", """
				{"slayerTask": "82 Dust Devils", "slayerCompleted": "30", "slayerPoints": "15"}""")))
				.isEqualTo(new Observation.Slayer("Dust Devils"));
		assertThat(observed(payload("PET", """
				{"petName": "Ikkle hydra", "duplicate": false}"""))).isEqualTo(new Observation.Pet("Ikkle hydra"));
		// What Dink sent for New Eridu's Huberte on 2026-12-20: the broadcast's boss stayed in the name.
		assertThat(observed(payload("PET", """
				{"petName": "Huberte from Hueycoatl.", "duplicate": false, "previouslyOwned": false}""")))
				.isEqualTo(new Observation.Pet("Huberte"));
		assertThat(observed(payload("PET", """
				{"petName": "Vet'ion Jr.", "duplicate": false}"""))).isEqualTo(new Observation.Pet("Vet'ion Jr."));
		assertThat(observed(payload("COMBAT_ACHIEVEMENT", """
				{"tier": "ELITE", "task": "Noxious Foe"}"""))).isEqualTo(new Observation.CombatAchievement("Noxious Foe"));
		assertThat(observed(payload("DEATH", """
				{"valueLost": 12000, "isPvp": false, "killerName": "Vorkath", "killerNpcId": 8061}""")))
				.isEqualTo(new Observation.Death("Vorkath", false));
		assertThat(observed(payload("DEATH", """
				{"valueLost": 0}"""))).isEqualTo(new Observation.Death(null, false));
	}

	@Test
	void unusablePayloadsAreIgnoredWithAReason() {
		assertIgnored(payload("LEVEL", "{}"), "unused");
		assertIgnored(payload("PET", """
				{"duplicate": false}"""), Ingest.NAMELESS_PET);
		assertIgnored(loot("Tarnished ring"), "excluded");
		assertIgnored(loot("LARRAN'S BIG CHEST"), "excluded");
		assertIgnored(payload("LOOT", """
				{"source": "Some Player", "category": "PLAYER", "items": []}"""), "player");
		assertIgnored(Payload.parse("""
				{"type": "LOOT", "playerName": "Zezima", "seasonalWorld": true, "extra": {"source": "Vorkath"}}"""),
				"seasonal");
		assertIgnored(payload("LOOT", """
				{"items": []}"""), "extra.source");
	}

	@Test
	void raidLootResentWithinTheWindowCountsOnce() {
		var raid = loot("Theatre of Blood");
		assertThat(accept(raid, AT)).isInstanceOf(Ingest.Observe.class);
		assertThat(accept(raid, AT.plus(Duration.ofMinutes(1)))).isInstanceOf(Ingest.Ignore.class);
		assertThat(accept(raid, AT.plus(Duration.ofMinutes(30)))).isInstanceOf(Ingest.Observe.class);
		assertThat(accept(loot("Vorkath"), AT)).isInstanceOf(Ingest.Observe.class);
		assertThat(accept(loot("Vorkath"), AT)).as("only raids deduplicate").isInstanceOf(Ingest.Observe.class);
	}

	@Test
	void raidDedupComparesEveryDropInTheWindow() {
		var a = loot("Chambers of Xeric");
		var b = payload("LOOT", """
				{"source": "Chambers of Xeric", "items": [{"name": "Twisted bow", "quantity": 1, "priceEach": 1}]}""");
		assertThat(accept(a, AT)).isInstanceOf(Ingest.Observe.class);
		assertThat(accept(b, AT.plusSeconds(10))).isInstanceOf(Ingest.Observe.class);
		// Tweetea remembered only the latest drop, so A, B, A counted A twice.
		assertThat(accept(a, AT.plusSeconds(20))).isInstanceOf(Ingest.Ignore.class);
	}

	@Test
	void isoDurationsParseToWholeSeconds() {
		assertThat(Payload.seconds("PT46M34S")).isEqualTo(2794);
		assertThat(Payload.seconds("PT1H0M0.2S")).isEqualTo(3601);
		assertThat(Payload.seconds("PT7.8S")).isEqualTo(8);
		assertThat(Payload.seconds("46M")).isNull();
		assertThat(Payload.seconds("PT5")).isNull();
	}

	@Test
	void anEmptyConfigExcludesNothing() {
		assertThat(new Ingest(IngestConfig.none()).excluded("Tarnished ring")).isFalse();
	}

	private void assertIgnored(Payload p, String why) {
		assertThat(accept(p, AT)).isInstanceOfSatisfying(Ingest.Ignore.class,
				i -> assertThat(i.reason()).contains(why));
	}
}
