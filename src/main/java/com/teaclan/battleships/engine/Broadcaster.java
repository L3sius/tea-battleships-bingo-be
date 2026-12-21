package com.teaclan.battleships.engine;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.teaclan.battleships.game.Event;

/**
 * The live stream's subscribers. Each journal entry goes out as one {@code update} whose SSE id is its sequence
 * number, so a reconnecting client sends {@code Last-Event-ID} and gets what it missed. Each accepted Dink post goes
 * out as a {@code feed} event, without an id: a client that reconnects reloads the feed instead.
 * <p>
 * On shutdown it closes every stream before the web server starts waiting for open requests to finish: a stream never
 * finishes by itself, so that wait used to run out systemd's stop timeout and end in a kill. Clients reconnect and
 * catch up through {@code Last-Event-ID}. As a {@link SmartLifecycle} in the default phase it stops before the
 * server's graceful shutdown, which runs in a lower one.
 */
@Component
public class Broadcaster implements SmartLifecycle {
	/**
	 * One journal entry's events. A live update also carries what they changed, so clients apply it without
	 * refetching: {@code state} as {@code GET /state} shows it, and {@code tasks}, the rows of each team's task list
	 * that moved. Updates replayed to a reconnecting client carry neither (null): those clients refetch.
	 */
	public record Update(long seq, Instant at, List<Event> events, Object state, Map<Integer, List<?>> tasks) {
		public Update(long seq, Instant at, List<Event> events) {
			this(seq, at, events, null, null);
		}
	}

	private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();
	private volatile boolean stopped;

	public void add(SseEmitter emitter) {
		if (stopped) {
			// Shutting down: a client that reconnected straight away would hold the server open again.
			emitter.complete();
			return;
		}
		emitters.add(emitter);
		emitter.onCompletion(() -> emitters.remove(emitter));
		emitter.onTimeout(() -> emitters.remove(emitter));
		emitter.onError(e -> emitters.remove(emitter));
	}

	public void publish(Update update) {
		emitters.forEach(e -> send(e, update));
	}

	/** One accepted Dink post, shaped as a {@code GET /feed} item. */
	public void feed(Object item) {
		emitters.forEach(e -> trySend(e, SseEmitter.event().name("feed").data(item)));
	}

	/** History was rewritten (an admin revert): clients must refetch everything. */
	public void resync(long seq) {
		emitters.forEach(e -> trySend(e, SseEmitter.event().name("resync").id(Long.toString(seq)).data("{}")));
	}

	/** A comment line that keeps proxies from closing an idle stream. */
	public void heartbeat() {
		emitters.forEach(e -> trySend(e, SseEmitter.event().comment("ping")));
	}

	/** Streams are open from construction; this only makes the lifecycle call {@link #stop} on shutdown. */
	@Override
	public void start() {
		stopped = false;
	}

	@Override
	public void stop() {
		stopped = true;
		emitters.forEach(SseEmitter::complete);
		emitters.clear();
	}

	@Override
	public boolean isRunning() {
		return !stopped;
	}

	public static boolean send(SseEmitter emitter, Update update) {
		return trySend(emitter, SseEmitter.event().name("update").id(Long.toString(update.seq())).data(update));
	}

	private static boolean trySend(SseEmitter emitter, SseEmitter.SseEventBuilder event) {
		try {
			emitter.send(event);
			return true;
		} catch (IOException | IllegalStateException e) {
			emitter.completeWithError(e);
			return false;
		}
	}
}
