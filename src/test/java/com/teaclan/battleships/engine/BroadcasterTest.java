package com.teaclan.battleships.engine;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class BroadcasterTest {
	/** An emitter that remembers being completed, which SseEmitter itself doesn't expose. */
	private static final class Recording extends SseEmitter {
		boolean completed;

		@Override
		public synchronized void complete() {
			completed = true;
			super.complete();
		}
	}

	@Test
	void shutdownClosesEveryStreamAndTurnsAwayNewOnes() {
		Broadcaster broadcaster = new Broadcaster();
		broadcaster.start();
		Recording open = new Recording();
		broadcaster.add(open);
		assertThat(open.completed).isFalse();

		broadcaster.stop();
		assertThat(open.completed).isTrue();
		assertThat(broadcaster.isRunning()).isFalse();

		// A client reconnecting while the server shuts down is closed at once rather than holding it open.
		Recording late = new Recording();
		broadcaster.add(late);
		assertThat(late.completed).isTrue();
	}
}
