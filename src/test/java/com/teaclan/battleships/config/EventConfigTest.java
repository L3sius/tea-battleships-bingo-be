package com.teaclan.battleships.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.teaclan.battleships.TestData;
import com.teaclan.battleships.challenge.Challenge;
import com.teaclan.battleships.challenge.ChallengeSet;
import com.teaclan.battleships.game.Rules;

class EventConfigTest {
	@Test
	void theShippedConfigLoads() {
		Rules rules = EventConfig.rules(TestData.SHIPPED_CONFIG);
		assertThat(rules.board().cells()).hasSize(100);
		assertThat(rules.fleet()).isNotEmpty();
		assertThat(rules.bulletCap()).isEqualTo(3);
		assertThat(rules.tasks()).isNotEmpty();
		assertThat(rules.tasks().values()).allMatch(t -> t.icon() != null, "every shipped task has an icon");
		assertThat(rules.tasks().values()).extracting(Challenge::category).as("every shipped task is in a group the site knows")
				.isSubsetOf("Bosses", "Raids", "Slayer", "Wilderness", "Skilling", "Clues", "Misc");
		assertThat(rules.tasks().get("cow-slippers").riddles()).containsExactly("That's no place for a cow!");
		assertThat(rules.tasks().values()).filteredOn(t -> t.description().startsWith("Cryptic"))
				.as("riddles live in their own field").isEmpty();
	}

	@Test
	void theShippedDinkConfigSendsEveryLap() {
		// Dink sends one lap in 1000 by default; the lap tasks need each one.
		assertThat(com.teaclan.battleships.engine.Journal.JSON.readTree(EventConfig.dinkConfig(TestData.SHIPPED_CONFIG))
				.get("killCountIntervalLaps").asInt()).isEqualTo(1);
	}

	@Test
	void theShippedDinkConfigSendsGambleLoot() {
		// Without it Dink skips the high gamble's LOOT, and the Granite shield task can never count.
		assertThat(com.teaclan.battleships.engine.Journal.JSON.readTree(EventConfig.dinkConfig(TestData.SHIPPED_CONFIG))
				.get("lootIncludeGambles").asBoolean()).isTrue();
	}

	@Test
	void onlyPetTasksMayCountAPet() {
		ChallengeSet set = EventConfig.FILES.readValue("""
				{ "challenges": [
				  { "id": "pets", "name": "Pets", "est_hours": 1, "goal": { "kind": "total", "n": 1 },
				    "criterion": { "kind": "pet", "pets": ["Skotos"] } },
				  { "id": "skotizo", "name": "Skotizo", "est_hours": 1, "goal": { "kind": "total", "n": 1 },
				    "criterion": { "kind": "loot", "filter": { "by": "items",
				      "items": [{ "name": "Dark claw", "sources": "any" }, { "name": "skotos", "sources": "any" }] } } }
				] }
				""", ChallengeSet.class);
		assertThat(set.problems()).containsExactly("skotizo: skotos is a pet; only pet tasks may count it");
	}

	@Test
	void aBlankRiddleIsAProblem() {
		ChallengeSet set = EventConfig.FILES.readValue("""
				{ "challenges": [
				  { "id": "clue", "name": "Clue", "est_hours": 1, "riddles": ["Where it all began.", " "],
				    "goal": { "kind": "total", "n": 1 }, "criterion": { "kind": "kill_count", "bosses": ["Vorkath"] } }
				] }
				""", ChallengeSet.class);
		assertThat(set.problems()).containsExactly("clue: a riddle can't be blank");
	}

	@Test
	void theTeapotExampleLoads(@TempDir Path dir) throws IOException {
		Files.copy(TestData.SHIPPED_CONFIG.resolve("examples/teapot-game.json"), dir.resolve("game.json"));
		Files.copy(TestData.CONFIG.resolve("challenges.json"), dir.resolve("challenges.json"));
		Rules rules = EventConfig.rules(dir);
		// Open space around the shape isn't water.
		assertThat(rules.board().cells().size()).isLessThan(rules.board().width() * rules.board().height());
	}

	@Test
	void aTypoInAConfigKeyFailsAtStartup(@TempDir Path dir) throws IOException {
		Files.copy(TestData.CONFIG.resolve("challenges.json"), dir.resolve("challenges.json"));
		Files.writeString(dir.resolve("game.json"), """
				{"board": ["##"], "fleet": [{"key": "a", "name": "A", "length": 1}], "ends_att": null}""");
		assertThatThrownBy(() -> EventConfig.rules(dir)).hasMessageContaining("ends_att");
	}

	@Test
	void theShippedShopLoads() {
		Rules rules = EventConfig.rules(TestData.SHIPPED_CONFIG);
		assertThat(rules.shop().items()).isNotEmpty();
		assertThat(rules.shop().sinkPayout()).isNotEmpty();
	}

	@Test
	void anUnknownShopItemOrShipFails(@TempDir Path dir) throws IOException {
		Files.copy(TestData.CONFIG.resolve("challenges.json"), dir.resolve("challenges.json"));
		Files.writeString(dir.resolve("game.json"), """
				{"board": ["##"], "fleet": [{"key": "a", "name": "A", "length": 1}]}""");
		Files.writeString(dir.resolve("shop.json"), """
				{"starting_gold": 0, "salvage": {"miss": {"chance": 0, "min": 0, "max": 0},
				 "hit": {"chance": 0, "min": 0, "max": 0}}, "sink_payout": {}, "items": {"kraken": {"price": 1,
				 "stock": 1}}}""");
		assertThatThrownBy(() -> EventConfig.rules(dir)).hasMessageContaining("kraken");
		Files.writeString(dir.resolve("shop.json"), """
				{"starting_gold": 0, "salvage": {"miss": {"chance": 0, "min": 0, "max": 0},
				 "hit": {"chance": 0, "min": 0, "max": 0}}, "sink_payout": {"Dingy": 5}, "items": {}}""");
		assertThatThrownBy(() -> EventConfig.rules(dir)).hasMessageContaining("Dingy");
	}

	@Test
	void aFleetTooBigForTheBoardFails(@TempDir Path dir) throws IOException {
		Files.copy(TestData.CONFIG.resolve("challenges.json"), dir.resolve("challenges.json"));
		Files.writeString(dir.resolve("game.json"), """
				{"board": ["##"], "fleet": [{"key": "a", "name": "A", "length": 3}]}""");
		assertThatThrownBy(() -> EventConfig.rules(dir)).hasMessageContaining("does not fit");
	}

	@Test
	void challengeProblemsAreReportedById() {
		ChallengeSet bad = EventConfig.FILES.readValue("""
				{"challenges": [
				  {"id": "Bad Id", "name": "x", "description": "x", "est_hours": 1,
				   "criterion": {"kind": "kill_count", "bosses": []}, "goal": {"kind": "total", "n": 0}},
				  {"id": "dup", "name": "x", "description": "x", "est_hours": 1,
				   "criterion": {"kind": "pet", "pets": ["Olmlet"]}, "goal": {"kind": "total", "n": 1}},
				  {"id": "dup", "name": "x", "description": "x", "est_hours": 1,
				   "criterion": {"kind": "loot", "filter": {"by": "value", "min_gp": 1, "per": "stack", "sources": "any"}},
				   "goal": {"kind": "each", "n": 1}}
				]}""", ChallengeSet.class);
		List<String> problems = bad.problems();
		assertThat(problems).anyMatch(p -> p.startsWith("Bad Id: id must be"));
		assertThat(problems).anyMatch(p -> p.contains("non-empty"));
		assertThat(problems).anyMatch(p -> p.contains("goal n must be at least 1"));
		assertThat(problems).contains("dup: duplicate id");
		assertThat(problems).anyMatch(p -> p.contains("goal `each` needs"));
	}

	@Test
	void theSampleChallengesAreSound() {
		assertThat(TestData.challenges().problems()).isEmpty();
	}
}
