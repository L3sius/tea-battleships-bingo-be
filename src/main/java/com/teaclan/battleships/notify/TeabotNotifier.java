package com.teaclan.battleships.notify;

import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.teaclan.battleships.engine.Journal;

/**
 * Posts announcements to Discord through teabot's {@code announcements.post}. Posts go out one at a time, off the
 * game's lock, and a failure is only logged: Discord being down must never stop a shot.
 */
@Component
public class TeabotNotifier {
	private static final Logger log = LoggerFactory.getLogger(TeabotNotifier.class);
	/** Older updates are history being rebuilt (the dev seed), not news. */
	static final Duration STALE = Duration.ofMinutes(2);

	private final TeabotProperties props;
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
	private final ExecutorService sender = Executors.newSingleThreadExecutor();

	public TeabotNotifier(TeabotProperties props) {
		this.props = props;
		if (props.enabled()) {
			log.info("announcing to channel {} through {}", props.channel(), props.url());
			if (props.deathsChannel() != null) {
				log.info("announcing deaths to channel {}", props.deathsChannel());
			}
		}
	}

	public boolean enabled() {
		return props.enabled();
	}

	/** Queues the announcements of an update that happened {@code at}. */
	public void announce(List<Announcements.Announcement> announcements, Instant at) {
		announce(announcements, at, props.channel());
	}

	/** Queues team members' deaths, which go to their own channel when one is set. */
	public void announceDeaths(List<Announcements.Announcement> deaths, Instant at) {
		announce(deaths, at, props.deathsChannelOrMain());
	}

	private void announce(List<Announcements.Announcement> announcements, Instant at, String channel) {
		if (!props.enabled() || announcements.isEmpty() || at.isBefore(Instant.now().minus(STALE))) {
			return;
		}
		announcements.forEach(a -> sender.execute(() -> post(a, channel)));
	}

	void post(Announcements.Announcement a, String channel) {
		// Discord IDs are past 2^53; a BigInteger is written as a plain JSON number either way.
		Map<String, Object> input = Map.of("channel", new BigInteger(channel), "title", a.title(),
				"body", a.body(), "colour", a.colour());
		HttpRequest request = HttpRequest.newBuilder(URI.create(props.url() + "/api/v1/actions/announcements.post"))
				.timeout(Duration.ofSeconds(10))
				.header("Authorization", "Bearer " + props.token())
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(Journal.JSON.writeValueAsString(Map.of("input", input))))
				.build();
		try {
			HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 200) {
				log.warn("teabot refused \"{}\": {} {}", a.title(), response.statusCode(), response.body());
			}
		} catch (Exception e) {
			if (e instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			log.warn("teabot unreachable for \"{}\": {}", a.title(), e.toString());
		}
	}
}
