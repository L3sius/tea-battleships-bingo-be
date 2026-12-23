package com.teaclan.battleships.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import tools.jackson.databind.json.JsonMapper;

@Timeout(20)
class BroadcasterTest {
	/** An emitter that remembers what it was sent and being completed, which SseEmitter itself doesn't expose. */
	private static class Recording extends SseEmitter {
		final List<String> sent = new CopyOnWriteArrayList<>();
		volatile boolean completed;

		@Override
		public void send(SseEventBuilder builder) throws IOException {
			StringBuilder text = new StringBuilder();
			builder.build().forEach(part -> text.append(part.getData()));
			sent.add(text.toString());
		}

		@Override
		public void complete() {
			completed = true;
			super.complete();
		}

		List<String> ids() {
			return sent.stream().filter(s -> s.contains("id:"))
					.map(s -> s.substring(s.indexOf("id:") + 3, s.indexOf('\n', s.indexOf("id:")))).toList();
		}
	}

	/** A viewer whose connection stalled: every write hangs until {@code wake}. */
	private static final class Stalled extends Recording {
		final CountDownLatch writing = new CountDownLatch(1);
		final CountDownLatch wake = new CountDownLatch(1);

		@Override
		public void send(SseEventBuilder builder) throws IOException {
			writing.countDown();
			try {
				wake.await();
			} catch (InterruptedException e) {
				throw new IOException(e);
			}
			super.send(builder);
		}
	}

	private final Broadcaster broadcaster = new Broadcaster(JsonMapper.builder().build());

	private static Broadcaster.Update update(long seq) {
		return new Broadcaster.Update(seq, Instant.EPOCH, List.of());
	}

	@Test
	void shutdownClosesEveryStreamAndTurnsAwayNewOnes() {
		broadcaster.start();
		Recording open = new Recording();
		broadcaster.add(open);
		assertThat(open.completed).isFalse();

		broadcaster.stop();
		await().until(() -> open.completed);
		assertThat(broadcaster.isRunning()).isFalse();

		// A client reconnecting while the server shuts down is closed at once rather than holding it open.
		Recording late = new Recording();
		broadcaster.add(late);
		assertThat(late.completed).isTrue();
	}

	@Test
	void aStalledViewerHoldsUpNobodyElse() throws Exception {
		Stalled stalled = new Stalled();
		Recording other = new Recording();
		broadcaster.add(stalled);
		broadcaster.add(other);
		broadcaster.publish(update(1));
		stalled.writing.await();

		long before = System.nanoTime();
		List<String> expected = new ArrayList<>(List.of("1"));
		for (int seq = 2; seq <= 100; seq++) {
			broadcaster.publish(update(seq));
			broadcaster.heartbeat();
			expected.add(Integer.toString(seq));
		}
		assertThat(Duration.ofNanos(System.nanoTime() - before)).isLessThan(Duration.ofSeconds(2));
		await().untilAsserted(() -> assertThat(other.ids()).isEqualTo(expected));
		assertThat(stalled.sent).isEmpty();

		// It only fell a little behind, so once it reads again it gets everything, in order.
		stalled.wake.countDown();
		await().untilAsserted(() -> assertThat(stalled.ids()).isEqualTo(expected));
		assertThat(stalled.completed).isFalse();
	}

	@Test
	void aViewerTooFarBehindIsDisconnected() throws Exception {
		Stalled stalled = new Stalled();
		Recording other = new Recording();
		broadcaster.add(stalled);
		broadcaster.add(other);
		broadcaster.publish(update(1));
		stalled.writing.await();
		for (int seq = 2; seq <= Broadcaster.MAX_WAITING + 2; seq++) {
			broadcaster.publish(update(seq));
			// The healthy viewer keeps up; without this the loop would outrun it too.
			String id = Integer.toString(seq);
			await().pollInterval(Duration.ofMillis(1)).until(() -> other.ids().contains(id));
		}

		// What it never got isn't sent late: its client reconnects from the last update it saw.
		stalled.wake.countDown();
		await().until(() -> stalled.completed);
		assertThat(stalled.ids()).containsExactly("1");
		assertThat(other.completed).isFalse();
	}

	@Test
	void missedUpdatesComeBeforeLiveOnesHoweverManyThereAre() {
		Recording viewer = new Recording();
		List<Broadcaster.Update> missed = new ArrayList<>();
		List<String> expected = new ArrayList<>();
		for (int seq = 1; seq <= Broadcaster.MAX_WAITING * 3; seq++) {
			missed.add(update(seq));
			expected.add(Integer.toString(seq));
		}
		broadcaster.add(viewer, missed);
		broadcaster.publish(update(9999));
		expected.add("9999");
		await().untilAsserted(() -> assertThat(viewer.ids()).isEqualTo(expected));
	}

	@Test
	void aMessageIsFixedWhenItIsPublished() throws Exception {
		Stalled stalled = new Stalled();
		broadcaster.add(stalled);
		List<String> names = new ArrayList<>(List.of("Žaibas"));
		broadcaster.feed(Map.of("names", names));
		stalled.writing.await();
		names.set(0, "changed later");
		stalled.wake.countDown();
		await().untilAsserted(() -> assertThat(stalled.sent)
				.containsExactly("event:feed\ndata: {\"names\":[\"Žaibas\"]}\n\n"));
	}
}
