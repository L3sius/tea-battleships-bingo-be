package com.teaclan.battleships.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockPart;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.teaclan.battleships.TestData;
import com.teaclan.battleships.crew.Presence;
import com.teaclan.battleships.crew.PresenceTracker;
import com.teaclan.battleships.dink.Ingest;
import com.teaclan.battleships.engine.Broadcaster;
import com.teaclan.battleships.engine.GameService;
import com.teaclan.battleships.engine.Journal;
import com.teaclan.battleships.engine.Store;
import com.teaclan.battleships.notify.TeabotNotifier;
import com.teaclan.battleships.notify.TeabotProperties;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** One whole game through HTTP: setup, placement, Dink, firing, and what each audience can see. */
@SpringBootTest
@AutoConfigureMockMvc
class ApiTest {
	@DynamicPropertySource
	static void props(DynamicPropertyRegistry r) throws IOException {
		// A fresh file per run. Not a @TempDir: Windows cannot delete it while the pool still holds it open.
		Path db = Files.createDirectories(Path.of("build/test-data")).resolve("api-" + System.nanoTime() + ".db");
		r.add("battleships.database", db::toString);
		r.add("battleships.admin-code", () -> "test-admin");
		r.add("battleships.dink-token", () -> "dink-secret");
		r.add("battleships.config-dir", TestData.CONFIG::toString);
	}

	@Autowired
	MockMvc mvc;

	@Autowired
	GameService game;

	@Autowired
	Store store;

	@Autowired
	Ingest ingest;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	DataSource dataSource;

	@Autowired
	Broadcaster broadcaster;

	/** A stream subscriber that keeps each event it is sent as {@code name} and {@code data}. */
	static class Capture extends SseEmitter {
		record Sent(String name, JsonNode data) {
		}

		final List<Sent> sent = new CopyOnWriteArrayList<>();

		Capture() {
			super(0L);
		}

		@Override
		public void send(SseEventBuilder builder) throws IOException {
			StringBuilder text = new StringBuilder();
			for (var part : builder.build()) {
				text.append(part.getData() instanceof String s ? s : Journal.JSON.writeValueAsString(part.getData()));
			}
			String raw = text.toString();
			if (!raw.startsWith("event:")) {
				return;
			}
			String name = raw.substring("event:".length(), raw.indexOf('\n'));
			String data = raw.substring(raw.indexOf("data:") + "data:".length()).trim();
			sent.add(new Sent(name, Journal.JSON.readTree(data)));
		}

		List<Sent> named(String name) {
			return sent.stream().filter(s -> s.name().equals(name)).toList();
		}
	}

	@Test
	void aWholeGame() throws Exception {
		// Admin makes the teams; each code is shown once.
		mvc.perform(admin("""
				{"type": "start_game"}""")).andExpect(status().isUnprocessableContent());
		mvc.perform(post("/admin/action").contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"start_game\"}"))
				.andExpect(status().isUnauthorized());
		String red = code(admin("""
				{"type": "create_team", "name": "Red"}"""));
		String blue = code(admin("""
				{"type": "create_team", "name": "Blue"}"""));
		mvc.perform(admin("""
				{"type": "add_member", "team": 0, "name": "Alice"}""")).andExpect(status().isOk());
		mvc.perform(admin("""
				{"type": "add_account", "team": 0, "member": "Alice", "rsn": "Alice"}""")).andExpect(status().isOk());

		// Captains place ships with their code; a wrong code gets nothing.
		mvc.perform(get("/team/me").header("X-Team-Code", "nope")).andExpect(status().isUnauthorized());
		placeFleet(red);
		placeFleet(blue);
		mvc.perform(delete("/team/ships/carrier_1").header("X-Team-Code", red)).andExpect(status().isOk());
		mvc.perform(admin("""
				{"type": "start_game"}""")).andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.error").value("Red has not placed carrier_1"));
		place(red, "carrier_1", "D7", 0);

		// Nobody sees a fleet that is still afloat.
		mvc.perform(get("/state")).andExpect(jsonPath("$.teams[1].fleet[0].sunk").value(false))
				.andExpect(jsonPath("$.teams[1].fleet[0].cells").doesNotExist());
		// Until the start only the preview is out, to the public and the teams alike: no secret task and no count.
		// Port Sarim's stock is out anyway.
		int all = TestData.challenges().byId().size();
		mvc.perform(get("/rules")).andExpect(jsonPath("$.tasks").value(0));
		mvc.perform(get("/teams/0/tasks")).andExpect(jsonPath("$.length()").value(all - 1))
				.andExpect(jsonPath("$[?(@.id == 'beginner-clue-9-cabbage')]").isEmpty());
		mvc.perform(get("/team/me").header("X-Team-Code", red)).andExpect(jsonPath("$.tasks.length()").value(all - 1))
				.andExpect(jsonPath("$.tasks[?(@.id == 'beginner-clue-9-cabbage')]").isEmpty());
		mvc.perform(admin("""
				{"type": "start_game"}""")).andExpect(status().isOk());
		mvc.perform(get("/rules")).andExpect(jsonPath("$.tasks").value(all));
		mvc.perform(get("/teams/0/tasks")).andExpect(jsonPath("$.length()").value(all));
		mvc.perform(get("/team/me").header("X-Team-Code", red)).andExpect(jsonPath("$.tasks.length()").value(all));
		mvc.perform(put("/team/ships/dingy_1").header("X-Team-Code", red).contentType(MediaType.APPLICATION_JSON)
				.content("{\"at\":\"J10\",\"rotation\":0}")).andExpect(status().isUnprocessableContent());

		// A Dink drop earns Red a bullet; Dink's multipart format and its token are both checked.
		String pickaxe = """
				{"type": "LOOT", "playerName": "Alice", "extra": {"source": "Kalphite Queen",
				 "items": [{"name": "Dragon pickaxe", "quantity": 1, "priceEach": 1}]}}""";
		mvc.perform(post("/dink").content(pickaxe)).andExpect(status().isUnauthorized());
		Capture stream = new Capture();
		broadcaster.add(stream);
		mvc.perform(MockMvcRequestBuilders.multipart("/dink").param("token", "dink-secret")
				.part(new MockPart("payload_json", pickaxe.getBytes())))
				.andExpect(status().isOk());
		game.drainInbox();
		mvc.perform(get("/team/me").header("X-Team-Code", red)).andExpect(jsonPath("$.bullets").value(1))
				.andExpect(jsonPath("$.canFire").value(true));
		// The drop shows in the public feed, marked as counting and tagged with Red's team.
		mvc.perform(get("/feed"))
				.andExpect(jsonPath("$[0].team").value(0))
				.andExpect(jsonPath("$[0].member").value("Alice"))
				.andExpect(jsonPath("$[0].observation.kind").value("loot"))
				.andExpect(jsonPath("$[0].observation.items[0].name").value("Dragon pickaxe"))
				.andExpect(jsonPath("$[0].counted").value(true));
		mvc.perform(get("/feed").param("team", "1")).andExpect(jsonPath("$").isEmpty());
		mvc.perform(get("/feed").param("counted", "true")).andExpect(jsonPath("$[0].member").value("Alice"));
		// One kind only: the loot is there, and there are no pets yet.
		mvc.perform(get("/feed").param("kind", "loot")).andExpect(jsonPath("$[0].observation.kind").value("loot"));
		mvc.perform(get("/feed").param("kind", "pet")).andExpect(jsonPath("$").isEmpty());

		// The stream carried all of it, so a client applies it without refetching: the update holds the new state and
		// only the task row that moved, then the feed line follows.
		await().until(() -> !stream.named("feed").isEmpty());
		JsonNode update = stream.named("update").getLast().data();
		assertThat(update.get("state").get("teams").get(0).get("bullets").asInt()).isEqualTo(1);
		assertThat(update.get("state").get("seq").asLong()).isEqualTo(update.get("seq").asLong());
		assertThat(update.get("tasks").get("0")).hasSize(1);
		assertThat(update.get("tasks").get("0").get(0).get("completedBy").asString()).isEqualTo("Alice");
		assertThat(update.get("tasks").has("1")).isFalse();
		JsonNode line = stream.named("feed").getLast().data();
		assertThat(line.get("member").asString()).isEqualTo("Alice");
		assertThat(line.get("counted").asBoolean()).isTrue();
		assertThat(line.get("observation").get("items").get(0).get("name").asString()).isEqualTo("Dragon pickaxe");

		// A post from an account nobody registered is kept, but stays off the feed and the stream.
		mvc.perform(MockMvcRequestBuilders.multipart("/dink").param("token", "dink-secret")
				.part(new MockPart("payload_json", """
						{"type": "LOOT", "playerName": "Mallory", "extra": {"source": "Goblin",
						 "items": [{"name": "Bones", "quantity": 1, "priceEach": 1}]}}""".getBytes())))
				.andExpect(status().isOk());
		game.drainInbox();
		mvc.perform(get("/feed")).andExpect(jsonPath("$[?(@.rsn == 'Mallory')]").isEmpty());
		broadcaster.resync(0);
		await().until(() -> !stream.named("resync").isEmpty());
		assertThat(stream.named("feed")).hasSize(1);

		// Tasks and bullets are public: anyone may count them.
		mvc.perform(get("/teams/0/tasks"))
				.andExpect(jsonPath("$[0].completedBy").value("Alice"))
				// Who added what, by item.
				.andExpect(jsonPath("$[0].crew[0].name").value("Alice"))
				.andExpect(jsonPath("$[0].crew[0].total").value(1))
				.andExpect(jsonPath("$[0].crew[0].counts['Dragon pickaxe']").value(1))
				.andExpect(jsonPath("$[1].crew").isEmpty())
				// Every item that would count, with where it has to come from.
				.andExpect(jsonPath("$[0].parts[0].name").value("Dragon pickaxe"))
				.andExpect(jsonPath("$[0].parts[0].kind").value("item"))
				.andExpect(jsonPath("$[0].parts[0].sources[0]").value("Kalphite Queen"))
				.andExpect(jsonPath("$[0].parts[0].count").value(1))
				.andExpect(jsonPath("$[0].parts[0].need").doesNotExist());
		mvc.perform(get("/teams/9/tasks")).andExpect(status().isNotFound());
		mvc.perform(get("/state")).andExpect(jsonPath("$.teams[0].completedTasks[0].by").value("Alice"))
				.andExpect(jsonPath("$.teams[0].bullets").value(1))
				.andExpect(jsonPath("$.teams[0].bulletsEarned").value(1));

		// Red fires at Blue's dingy (G1 in placeFleet) and sinks it.
		mvc.perform(post("/team/fire").header("X-Team-Code", red).contentType(MediaType.APPLICATION_JSON)
				.content("{\"coord\":\"G1\"}")).andExpect(status().isOk());
		mvc.perform(post("/team/fire").header("X-Team-Code", red).contentType(MediaType.APPLICATION_JSON)
				.content("{\"coord\":\"B1\"}")).andExpect(status().isUnprocessableContent());
		mvc.perform(get("/state"))
				.andExpect(jsonPath("$.teams[1].shotsReceived[0].result").value("sunk"))
				.andExpect(jsonPath("$.teams[1].fleet[0].sunk").value(true))
				.andExpect(jsonPath("$.teams[1].fleet[0].cells[0]").value("G1"));

		// Blue's own view shows its whole fleet; Red's code never shows Blue's ships.
		mvc.perform(get("/team/me").header("X-Team-Code", blue))
				.andExpect(jsonPath("$.ships[1].cells[0]").value("A4"))
				.andExpect(jsonPath("$.canFire").value(false));

		// An admin revert of the shot gives the bullet back.
		long fireSeq = game.seq();
		mvc.perform(post("/admin/revert/" + fireSeq).header("X-Admin-Code", "test-admin")).andExpect(status().isOk());
		mvc.perform(get("/team/me").header("X-Team-Code", red)).andExpect(jsonPath("$.bullets").value(1));

		mvc.perform(get("/admin/overview").header("X-Admin-Code", "test-admin"))
				.andExpect(jsonPath("$.teams[0].members[0].dinkPosts").value(1));

		mvc.perform(post("/admin/action").header("X-Admin-Code", "test-admin").contentType(MediaType.APPLICATION_JSON)
				.content("{\"type\":\"rename_member\",\"team\":0,\"member\":\"Alice\",\"name\":\"ALICE\"}"))
				.andExpect(status().isOk());
		mvc.perform(get("/state")).andExpect(jsonPath("$.teams[0].members[0]").value("ALICE"))
				.andExpect(jsonPath("$.teams[0].completedTasks[0].by").value("ALICE"));

		// A restart replays the journal into the same game.
		GameService restarted = new GameService(game.rules(), ingest, store, tx, new Broadcaster(JsonMapper.builder().build()),
				new PresenceTracker(store), new TeabotNotifier(new TeabotProperties(null, null, null, null)),
				new LivePayloads());
		String before = Journal.JSON.writeValueAsString(game.read(s -> Views.state(s, game.rules(), 0)));
		String after = Journal.JSON.writeValueAsString(restarted.read(s -> Views.state(s, game.rules(), 0)));
		assertThat(after).isEqualTo(before);
		int bullets = restarted.read(s -> s.team(0).bullets());
		assertThat(bullets).isEqualTo(1);
	}

	@Test
	void theDinkConfigPointsBackAtThisServer() throws Exception {
		String body = mvc.perform(get("/dink/config").header("X-Forwarded-Host", "bs.example")
				.header("X-Forwarded-Proto", "https")).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		assertThat(Journal.JSON.readTree(body).get("discordWebhook").asString())
				.isEqualTo("https://bs.example/dink?token=dink-secret");
	}

	@Test
	void theDinkConfigKeepsThePathTheProxyServesUnder() throws Exception {
		String body = mvc.perform(get("/dink/config").header("X-Forwarded-Host", "bs.example")
				.header("X-Forwarded-Proto", "https").header("X-Forwarded-Prefix", "/api/"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertThat(Journal.JSON.readTree(body).get("discordWebhook").asString())
				.isEqualTo("https://bs.example/api/dink?token=dink-secret");
	}

	@Test
	void presenceIsFilledFromTheInboxOnceThenKeptCurrent() {
		JdbcClient db = JdbcClient.create(dataSource);
		db.sql("DELETE FROM presence").update();
		Instant t0 = Instant.parse("2026-12-20T10:00:00Z");
		// Two spellings of one account: the fill merges them, taking the later of each time.
		store.insertInbox(t0, "{\"type\": \"LOGIN\", \"playerName\": \"Presence Pat\", \"extra\": {\"world\": 302}}");
		store.insertInbox(t0.plusSeconds(60), "{\"type\": \"CHAT\", \"playerName\": \"presence  pat\", \"extra\": {}}");
		store.insertInbox(t0.plusSeconds(120), "{\"type\": \"LOGOUT\", \"playerName\": \"PRESENCE PAT\", \"extra\": {}}");

		Presence filled = store.presence().get("presence pat");
		assertThat(filled).isEqualTo(new Presence(t0.plusSeconds(60), t0, t0.plusSeconds(120), 302));

		// A post after startup reaches the table, so the next start sees it without the inbox.
		new PresenceTracker(store).record("{\"type\": \"LOGIN\", \"playerName\": \"Presence Pat\", "
				+ "\"extra\": {\"world\": 416}}", t0.plusSeconds(600));
		assertThat(new PresenceTracker(store).of("Presence Pat"))
				.isEqualTo(new Presence(t0.plusSeconds(60), t0.plusSeconds(600), t0.plusSeconds(120), 416));
	}

	@Test
	void dinkAccountCountsAreFilledFromTheInboxOnceThenKeptCurrent() {
		JdbcClient db = JdbcClient.create(dataSource);
		db.sql("DELETE FROM dink_accounts").update();
		Instant t0 = Instant.parse("2026-12-20T10:00:00Z");
		// Two spellings of one account: the fill adds them up under the latest spelling.
		store.insertInbox(t0, "{\"type\": \"LOGIN\", \"playerName\": \"Count Carl\", \"extra\": {}}");
		store.insertInbox(t0.plusSeconds(60), "{\"type\": \"CHAT\", \"playerName\": \"count  carl\", \"extra\": {}}");
		store.insertInbox(t0.plusSeconds(90), "not json");

		store.fillDinkAccounts();
		assertThat(store.dinkAccounts().get("count carl"))
				.isEqualTo(new Store.DinkAccount("count  carl", t0.plusSeconds(60), 2));

		// Filled once: a later start doesn't count the inbox again, and each post adds one.
		store.fillDinkAccounts();
		new PresenceTracker(store).record("{\"type\": \"LOGOUT\", \"playerName\": \"Count Carl\", \"extra\": {}}",
				t0.plusSeconds(600));
		assertThat(store.dinkAccounts().get("count carl"))
				.isEqualTo(new Store.DinkAccount("Count Carl", t0.plusSeconds(600), 3));
	}

	private MockHttpServletRequestBuilder admin(String json) {
		return post("/admin/action").header("X-Admin-Code", "test-admin")
				.contentType(MediaType.APPLICATION_JSON).content(json);
	}

	private String code(MockHttpServletRequestBuilder request) throws Exception {
		String body = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return Journal.JSON.readTree(body).get("code").asString();
	}

	/** A fleet that fits the 10x10 board in config/game.json. */
	private void placeFleet(String code) throws Exception {
		String[][] fleet = {{"dingy_1", "G1"}, {"dingy_2", "A4"}, {"speedboat_1", "B3"}, {"speedboat_2", "H4"},
				{"submarine_1", "E2"}, {"destroyer_1", "E3"}, {"battleship_1", "D5"}, {"carrier_1", "D6"}};
		for (String[] ship : fleet) {
			place(code, ship[0], ship[1], 0);
		}
		// The tug is an L: turned a quarter, its long arm runs across the top.
		place(code, "tugboat_1", "A8", 90);
		mvc.perform(get("/team/me").header("X-Team-Code", code))
				.andExpect(jsonPath("$.ships[?(@.key == 'tugboat_1')].cells[*]")
						.value(org.hamcrest.Matchers.contains("A8", "B8", "C8", "A9", "A10")))
				.andExpect(jsonPath("$.ships[?(@.key == 'tugboat_1')].rotation").value(org.hamcrest.Matchers.contains(90)));
		// A rotation that isn't a quarter turn, or none at all, is refused.
		mvc.perform(put("/team/ships/tugboat_1").header("X-Team-Code", code).contentType(MediaType.APPLICATION_JSON)
				.content("{\"at\":\"A8\",\"rotation\":45}")).andExpect(status().isUnprocessableContent());
		mvc.perform(put("/team/ships/tugboat_1").header("X-Team-Code", code).contentType(MediaType.APPLICATION_JSON)
				.content("{\"at\":\"A8\"}")).andExpect(status().isUnprocessableContent());
	}

	private void place(String code, String ship, String at, int rotation) throws Exception {
		mvc.perform(put("/team/ships/" + ship).header("X-Team-Code", code).contentType(MediaType.APPLICATION_JSON)
				.content("{\"at\":\"" + at + "\",\"rotation\":" + rotation + "}"))
				.andExpect(status().isOk());
	}
}
