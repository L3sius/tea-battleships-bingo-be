package com.teaclan.battleships.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;

import com.teaclan.battleships.TestData;
import com.teaclan.battleships.api.LivePayloads;
import com.teaclan.battleships.config.EventConfig;
import com.teaclan.battleships.crew.PresenceTracker;
import com.teaclan.battleships.dink.Ingest;
import com.teaclan.battleships.game.Board;
import com.teaclan.battleships.game.Command;
import com.teaclan.battleships.game.Coord;
import com.teaclan.battleships.game.Rejected;
import com.teaclan.battleships.game.Rules;
import com.teaclan.battleships.game.Shop;
import com.teaclan.battleships.notify.TeabotNotifier;
import com.teaclan.battleships.notify.TeabotProperties;

import tools.jackson.databind.json.JsonMapper;

/** A bullet cap added to the config of a running game counts from the restart that brings it, and not before. */
class BulletCapStartTest {
	private final Store store;
	private final TransactionTemplate tx;

	BulletCapStartTest() throws Exception {
		Path db = Files.createDirectories(Path.of("build/test-data")).resolve("cap-" + System.nanoTime() + ".db");
		DriverManagerDataSource source = new DriverManagerDataSource("jdbc:sqlite:" + db);
		new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(source);
		store = new Store(JdbcClient.create(source));
		tx = new TransactionTemplate(new DataSourceTransactionManager(source));
	}

	/** The server started on a config with this cap, up to the point where it is ready. */
	private GameService start(Integer cap) {
		Rules rules = new Rules(Board.square(6), List.of(new Rules.ShipSpec("boat", "Boat", 1, null)),
				TestData.challenges().byId(), null, Shop.NONE, cap);
		GameService game = new GameService(rules, new Ingest(EventConfig.ingest(TestData.CONFIG)), store, tx,
				new Broadcaster(JsonMapper.builder().build()), new PresenceTracker(store),
				new TeabotNotifier(new TeabotProperties(null, null, null, null)), new LivePayloads());
		game.applyBulletCap();
		return game;
	}

	private static int bullets(GameService game) {
		return game.read(s -> s.team(0).bullets());
	}

	@Test
	void theCapCountsFromTheRestartThatBringsIt() {
		GameService before = start(null);
		for (int team = 0; team < 2; team++) {
			before.apply(new Command.CreateTeam("Team " + team, "hash-" + team));
			before.apply(new Command.PlaceShip(team, "boat", Coord.parse("A1"), 0));
		}
		before.apply(new Command.StartGame());
		before.apply(new Command.CompleteTask(0, "sire-50", null));
		before.apply(new Command.CompleteTask(0, "dagannoth-task", null));
		long last = before.seq();

		// Two bullets were earned before the cap of one came in: both stay, and both can still be fired.
		GameService capped = start(1);
		assertThat(capped.seq()).isEqualTo(last + 1);
		assertThat(bullets(capped)).isEqualTo(2);
		capped.apply(new Command.Fire(0, Coord.parse("C3"), 7));
		capped.apply(new Command.Fire(0, Coord.parse("C4"), 7));
		long fired = capped.seq();

		// The next restart replays the same game and adds nothing.
		GameService again = start(1);
		assertThat(again.seq()).isEqualTo(fired);
		assertThat(bullets(again)).isZero();
		int shots = again.read(s -> s.team(0).shots().size());
		assertThat(shots).isEqualTo(2);

		assertThatThrownBy(() -> again.revert(last + 1)).isInstanceOf(Rejected.class).hasMessageContaining("bullet cap");
	}
}
