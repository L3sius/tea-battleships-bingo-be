package com.teaclan.battleships.engine;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.teaclan.battleships.game.Event;

/**
 * The live stream's subscribers. Each journal entry goes out as one {@code update} whose SSE id is its sequence
 * number, so a reconnecting client sends {@code Last-Event-ID} and gets what it missed.
 */
@Component
public class Broadcaster {
	/** One journal entry's events. */
	public record Update(long seq, Instant at, List<Event> events) {
	}

	private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();

	public void add(SseEmitter emitter) {
		emitters.add(emitter);
		emitter.onCompletion(() -> emitters.remove(emitter));
		emitter.onTimeout(() -> emitters.remove(emitter));
		emitter.onError(e -> emitters.remove(emitter));
	}

	public void publish(Update update) {
		emitters.forEach(e -> send(e, update));
	}

	/** History was rewritten (an admin revert): clients must refetch everything. */
	public void resync(long seq) {
		emitters.forEach(e -> trySend(e, SseEmitter.event().name("resync").id(Long.toString(seq)).data("{}")));
	}

	/** A comment line that keeps proxies from closing an idle stream. */
	public void heartbeat() {
		emitters.forEach(e -> trySend(e, SseEmitter.event().comment("ping")));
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
