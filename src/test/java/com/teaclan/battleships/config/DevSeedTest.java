package com.teaclan.battleships.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.teaclan.battleships.engine.GameService;
import com.teaclan.battleships.game.GameState;

/** The dev seed plays out against the shipped task pool, so a pool change that breaks it shows up here. */
@SpringBootTest
@ActiveProfiles("dev")
class DevSeedTest {
	@DynamicPropertySource
	static void props(DynamicPropertyRegistry r) throws IOException {
		Path db = Files.createDirectories(Path.of("build/test-data")).resolve("seed-" + System.nanoTime() + ".db");
		r.add("battleships.database", db::toString);
	}

	@Autowired
	GameService game;

	/** Typed as int, so AssertJ doesn't have to guess between its overloads. */
	private int count(Function<GameState, Integer> read) {
		return game.read(read);
	}

	@Test
	void theSeededGameIsMidway() {
		assertThat(game.read(GameState::phase)).isEqualTo(GameState.Phase.RUNNING);
		// Red: 5 tasks done (one by an admin), 3 shots. Blue: 4 done, 3 shots.
		assertThat(count(s -> s.team(0).bulletsEarned())).isEqualTo(5);
		assertThat(count(s -> s.team(0).bullets())).isEqualTo(2);
		assertThat(count(s -> s.team(1).bulletsEarned())).isEqualTo(4);
		assertThat(count(s -> s.team(1).bullets())).isEqualTo(1);
		// Each side has sunk the other's first dingy.
		assertThat(count(s -> s.team(0).shipsSunk(s))).isEqualTo(1);
		assertThat(count(s -> s.team(1).shipsSunk(s))).isEqualTo(1);
		// Some tasks are part done.
		assertThat(count(s -> s.team(0).tasks().get("zulrah-uniques").completions())).isEqualTo(1);
		assertThat(count(s -> s.team(0).tasks().get("ward-shards").done())).isEqualTo(1);
		// A teammate lands the last piece of each side's three-piece God Wars task.
		String bandos = game.read(s -> s.team(0).tasks().get("graardor-unique").completedBy());
		String armadyl = game.read(s -> s.team(1).tasks().get("kree-arra-unique").completedBy());
		assertThat(bandos).isEqualTo("Zezima");
		assertThat(armadyl).isEqualTo("Woox");
		// The shipped shop affords every sample purchase: a sonar, a shield and a snow blind.
		List<String> bought = game.read(s -> s.ledger().stream()
				.filter(e -> e.kind().equals("bought"))
				.map(e -> e.item().key())
				.toList());
		assertThat(bought).containsExactly("sonar", "shield", "snow_blind");
	}
}
