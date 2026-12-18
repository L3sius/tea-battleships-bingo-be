package com.teaclan.battleships.notify;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;
import com.teaclan.battleships.engine.Journal;

import tools.jackson.databind.JsonNode;

class TeabotNotifierTest {
	private record Received(String path, String auth, String body) {
	}

	private final BlockingQueue<Received> received = new LinkedBlockingQueue<>();
	private HttpServer server;

	@BeforeEach
	void startFakeTeabot() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			received.add(new Received(exchange.getRequestURI().getPath(),
					exchange.getRequestHeaders().getFirst("Authorization"),
					new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
			byte[] ok = "{\"output\":{}}".getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(200, ok.length);
			exchange.getResponseBody().write(ok);
			exchange.close();
		});
		server.start();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private TeabotNotifier notifier() {
		return notifier(null);
	}

	private TeabotNotifier notifier(String deathsChannel) {
		return new TeabotNotifier(new TeabotProperties("http://127.0.0.1:" + server.getAddress().getPort() + "/",
				"teabot_1_secret", "1234567890123456789", deathsChannel));
	}

	private String channelOfNextPost() throws InterruptedException {
		Received r = received.poll(5, TimeUnit.SECONDS);
		assertThat(r).isNotNull();
		return Journal.JSON.readTree(r.body()).get("input").get("channel").toString();
	}

	private static final Announcements.Announcement HIT = new Announcements.Announcement("Red fires at C4", "Hit!",
			"gold");

	@Test
	void postsToAnnouncementsWithTheTokenAndAnExactChannelId() throws InterruptedException {
		notifier().announce(List.of(HIT), Instant.now());

		Received r = received.poll(5, TimeUnit.SECONDS);
		assertThat(r).isNotNull();
		assertThat(r.path()).isEqualTo("/api/v1/actions/announcements.post");
		assertThat(r.auth()).isEqualTo("Bearer teabot_1_secret");
		JsonNode input = Journal.JSON.readTree(r.body()).get("input");
		// Past 2^53, so it must arrive as the exact digits, not rounded through a double.
		assertThat(input.get("channel").toString()).isEqualTo("1234567890123456789");
		assertThat(input.get("title").asString()).isEqualTo("Red fires at C4");
		assertThat(input.get("body").asString()).isEqualTo("Hit!");
		assertThat(input.get("colour").asString()).isEqualTo("gold");
	}

	@Test
	void deathsGoToTheirOwnChannelWhenOneIsSet() throws InterruptedException {
		TeabotNotifier notifier = notifier("1583526332107858072");
		notifier.announceDeaths(List.of(HIT), Instant.now());
		assertThat(channelOfNextPost()).isEqualTo("1583526332107858072");
		notifier.announce(List.of(HIT), Instant.now());
		assertThat(channelOfNextPost()).isEqualTo("1234567890123456789");
	}

	@Test
	void withoutADeathsChannelDeathsGoWithTheRest() throws InterruptedException {
		notifier().announceDeaths(List.of(HIT), Instant.now());
		assertThat(channelOfNextPost()).isEqualTo("1234567890123456789");
	}

	@Test
	void oldUpdatesAreHistoryNotNews() throws InterruptedException {
		notifier().announce(List.of(HIT), Instant.now().minus(TeabotNotifier.STALE).minusSeconds(1));
		assertThat(received.poll(500, TimeUnit.MILLISECONDS)).isNull();
	}

	@Test
	void offWithoutAllThreeSettings() {
		assertThat(new TeabotProperties("http://x", "t", null, null).enabled()).isFalse();
		assertThat(new TeabotProperties("http://x", " ", "1", null).enabled()).isFalse();
		assertThat(new TeabotProperties("http://x", "t", "1", null).enabled()).isTrue();
	}
}
