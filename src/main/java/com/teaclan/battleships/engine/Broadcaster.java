package com.teaclan.battleships.engine;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.teaclan.battleships.game.Event;

import tools.jackson.databind.json.JsonMapper;

/**
 * The live stream's subscribers. Each journal entry goes out as one {@code update} whose SSE id is its sequence
 * number, so a reconnecting client sends {@code Last-Event-ID} and gets what it missed. Each accepted Dink post goes
 * out as a {@code feed} event, without an id: a client that reconnects reloads the feed instead.
 * <p>
 * Everything here is called under the game's lock, so nothing here may wait for a viewer: a phone that fell asleep
 * mid-write blocks its writer until Tomcat gives up a minute later, and that used to freeze the whole game. Each viewer
 * has a queue and a thread of its own that does the sending; one that falls too far behind is disconnected, and its
 * client reconnects and catches up. Messages become JSON before they are queued, while the lock still holds the game
 * still.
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

	private static final Logger log = LoggerFactory.getLogger(Broadcaster.class);

	/** Messages a viewer may have waiting; a busy minute is well under this. */
	static final int MAX_WAITING = 200;

	/** One server-sent event. {@code event} is null for a comment, {@code id} for one a client can't resume from. */
	private record Message(String event, String id, String data) {
	}

	/** The data is already JSON; as text it is written as it is, in UTF-8 as the stream format requires. */
	private static final MediaType TEXT = new MediaType("text", "plain", StandardCharsets.UTF_8);
	private static final Message PING = new Message(null, null, "ping");
	/** Tells a viewer's thread to end the stream. */
	private static final Message CLOSE = new Message(null, null, "");

	private final JsonMapper json;
	private final List<Viewer> viewers = new CopyOnWriteArrayList<>();
	private volatile boolean stopped;

	public Broadcaster(JsonMapper json) {
		this.json = json;
	}

	public void add(SseEmitter emitter) {
		add(emitter, List.of());
	}

	/** Adds a viewer, who first gets {@code missed}, however long that is. */
	public void add(SseEmitter emitter, List<Update> missed) {
		if (stopped) {
			// Shutting down: a client that reconnected straight away would hold the server open again.
			emitter.complete();
			return;
		}
		Viewer viewer = new Viewer(emitter, missed);
		viewers.add(viewer);
		emitter.onCompletion(viewer::close);
		emitter.onTimeout(viewer::close);
		emitter.onError(e -> viewer.close());
		Thread.ofVirtual().name("stream-viewer").start(viewer);
		if (stopped) {
			viewer.close();
		}
	}

	public void publish(Update update) {
		sendAll(message(update));
	}

	/** One accepted Dink post, shaped as a {@code GET /feed} item. */
	public void feed(Object item) {
		sendAll(new Message("feed", null, json.writeValueAsString(item)));
	}

	/** History was rewritten (an admin revert): clients must refetch everything. */
	public void resync(long seq) {
		sendAll(new Message("resync", Long.toString(seq), "{}"));
	}

	/** A comment line that keeps proxies from closing an idle stream. */
	public void heartbeat() {
		viewers.forEach(Viewer::ping);
	}

	private void sendAll(Message message) {
		viewers.forEach(v -> v.queue(message));
	}

	private Message message(Update update) {
		return new Message("update", Long.toString(update.seq()), json.writeValueAsString(update));
	}

	/** Streams are open from construction; this only makes the lifecycle call {@link #stop} on shutdown. */
	@Override
	public void start() {
		stopped = false;
	}

	@Override
	public void stop() {
		stopped = true;
		viewers.forEach(Viewer::close);
	}

	@Override
	public boolean isRunning() {
		return !stopped;
	}

	/** One open stream: its waiting messages, and the thread that sends them in order. */
	private final class Viewer implements Runnable {
		private final SseEmitter emitter;
		private final List<Update> missed;
		private final BlockingQueue<Message> waiting = new LinkedBlockingQueue<>();
		private volatile boolean closed;

		Viewer(SseEmitter emitter, List<Update> missed) {
			this.emitter = emitter;
			this.missed = missed;
		}

		/** Never blocks. */
		void queue(Message message) {
			if (closed) {
				return;
			}
			if (waiting.size() >= MAX_WAITING) {
				log.info("disconnecting a stream viewer that is {} messages behind", waiting.size());
				close();
				return;
			}
			waiting.add(message);
		}

		/** Only an idle stream needs one. */
		void ping() {
			if (waiting.isEmpty()) {
				queue(PING);
			}
		}

		/** Never blocks: the viewer's own thread ends the stream, once a write it is stuck in lets go. */
		void close() {
			closed = true;
			viewers.remove(this);
			waiting.clear();
			waiting.add(CLOSE);
		}

		@Override
		public void run() {
			try {
				for (Update update : missed) {
					if (closed) {
						break;
					}
					send(message(update));
				}
				for (Message next = waiting.take(); next != CLOSE; next = waiting.take()) {
					send(next);
				}
				emitter.complete();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} catch (IOException | IllegalStateException e) {
				fail(e);
			} finally {
				close();
			}
		}

		private void send(Message m) throws IOException {
			if (m.event() == null) {
				emitter.send(SseEmitter.event().comment(m.data()));
				return;
			}
			SseEmitter.SseEventBuilder event = SseEmitter.event().name(m.event());
			if (m.id() != null) {
				event.id(m.id());
			}
			emitter.send(event.data(m.data(), TEXT));
		}

		private void fail(Exception cause) {
			try {
				emitter.completeWithError(cause);
			} catch (IllegalStateException e) {
				// The server already ended this request when the connection broke.
				log.debug("stream was already closed", e);
			}
		}
	}
}
