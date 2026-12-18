package com.teaclan.battleships.engine;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.teaclan.battleships.crew.PresenceTracker;
import com.teaclan.battleships.dink.Ingest;
import com.teaclan.battleships.dink.Observation;
import com.teaclan.battleships.dink.Payload;
import com.teaclan.battleships.game.Command;
import com.teaclan.battleships.game.Event;
import com.teaclan.battleships.game.Game;
import com.teaclan.battleships.game.GameState;
import com.teaclan.battleships.game.Rejected;
import com.teaclan.battleships.game.Rules;
import com.teaclan.battleships.notify.Announcements;
import com.teaclan.battleships.notify.TeabotNotifier;

/**
 * The single writer: every change to the game goes through this object's lock, is applied by {@link Game}, journaled
 * and then broadcast. Startup replays the journal. Reads take the same lock, so they never see half a command.
 */
@Service
public class GameService {
	private static final Logger log = LoggerFactory.getLogger(GameService.class);

	private final Rules rules;
	private final Ingest ingest;
	private final Store store;
	private final TransactionTemplate tx;
	private final Broadcaster broadcaster;
	private final PresenceTracker presence;
	private final TeabotNotifier notifier;
	/** Runs inbox drains off the request thread, one at a time. */
	private final ExecutorService inboxWorker = Executors.newSingleThreadExecutor();

	private GameState state;
	private long seq;

	public GameService(Rules rules, Ingest ingest, Store store, TransactionTemplate tx, Broadcaster broadcaster,
			PresenceTracker presence, TeabotNotifier notifier) {
		this.rules = rules;
		this.ingest = ingest;
		this.store = store;
		this.tx = tx;
		this.broadcaster = broadcaster;
		this.presence = presence;
		this.notifier = notifier;
		rebuild();
	}

	public Rules rules() {
		return rules;
	}

	/** Reads the state under the lock. Build the whole response inside {@code view}. */
	public synchronized <T> T read(Function<GameState, T> view) {
		return view.apply(state);
	}

	public synchronized long seq() {
		return seq;
	}

	/** Applies, journals and broadcasts one command; returns its sequence number, or 0 if nothing changed. */
	public long apply(Command cmd) {
		return applyAt(cmd, Instant.now());
	}

	/**
	 * {@link #apply} as if it happened at {@code now}. Only for building a past game (the dev seed); the journal is
	 * replayed in sequence order, so times must not go backwards.
	 */
	public synchronized long applyAt(Command cmd, Instant now) {
		List<Event> events = Game.handle(state, rules, cmd, now);
		if (events.isEmpty()) {
			return 0;
		}
		try {
			seq = store.append(now, Journal.write(Command.class, cmd), Journal.writeEvents(events));
		} catch (RuntimeException e) {
			// The state already holds the change; rebuild it from what was actually stored.
			rebuild();
			throw e;
		}
		publish(new Broadcaster.Update(seq, now, events));
		return seq;
	}

	/** Stores a Dink post and wakes the inbox worker. The post is safe on disk before Dink gets its 200. */
	public void receiveDink(String body) {
		Instant now = Instant.now();
		store.insertInbox(now, body);
		presence.record(body, now);
		inboxWorker.execute(this::drainInbox);
	}

	/** A Dink post received at {@code at}, processed at once. Only for building a past game (the dev seed). */
	public void receiveDinkAt(String body, Instant at) {
		store.insertInbox(at, body);
		presence.record(body, at);
		drainInbox();
	}

	/**
	 * Processes every stored post without a verdict. Each post's observation, journal entry and verdict commit
	 * together, so a crash can neither lose nor double count one.
	 */
	public synchronized void drainInbox() {
		for (Store.InboxRow row : store.pendingInbox()) {
			List<Broadcaster.Update> out = new ArrayList<>();
			List<Announcements.Announcement> news = new ArrayList<>();
			try {
				tx.executeWithoutResult(status -> store.setVerdict(row.id(), ingestRow(row, out, news)));
			} catch (RuntimeException e) {
				log.error("inbox row {} failed", row.id(), e);
				rebuild();
				return;
			}
			out.forEach(this::publish);
			notifier.announceDeaths(news, row.receivedAt());
		}
	}

	/** {@code news} collects what to post to Discord once the row has committed: a team member's death. */
	private String ingestRow(Store.InboxRow row, List<Broadcaster.Update> out, List<Announcements.Announcement> news) {
		if (state.phase() != GameState.Phase.RUNNING) {
			return "the game is not running";
		}
		Payload payload;
		try {
			payload = Payload.parse(row.body());
		} catch (IllegalArgumentException e) {
			return "invalid payload: " + e.getMessage();
		}
		String rsn;
		Observation obs;
		switch (ingest.accept(payload, row.receivedAt(), store)) {
			case Ingest.Ignore(var reason) -> {
				if (Ingest.NAMELESS_PET.equals(reason)) {
					String who = state.memberOf(payload.playerName()).map(GameState.Member::name).orElse("not on a team");
					log.warn("{} (member: {}) got a pet Dink could not name, inbox row {}: credit it by hand",
							payload.playerName(), who, row.id());
				}
				return reason;
			}
			case Ingest.Observe o -> {
				rsn = o.rsn();
				obs = o.observation();
			}
		}
		Integer team = state.memberOf(rsn).map(GameState.Member::team).orElse(null);
		store.insertObservation(row.id(), row.receivedAt(), rsn, team, obs, Journal.write(Observation.class, obs));
		if (obs instanceof Observation.Death d && team != null && notifier.enabled()) {
			String player = state.memberOf(rsn).map(GameState.Member::name).orElse(rsn);
			news.add(Announcements.death(player, state.team(team).name(), d.killer(), d.pvp(), Announcements.Pick.RANDOM));
		}
		Command cmd = new Command.Observe(rsn, obs);
		List<Event> events;
		try {
			events = Game.handle(state, rules, cmd, row.receivedAt());
		} catch (Rejected e) {
			return e.getMessage();
		}
		if (events.isEmpty()) {
			return "observed";
		}
		seq = store.append(row.receivedAt(), Journal.write(Command.class, cmd), Journal.writeEvents(events));
		out.add(new Broadcaster.Update(seq, row.receivedAt(), events));
		return "progress";
	}

	/**
	 * Removes one journal entry and replays the rest. Entries that no longer apply (a shot fired with a bullet that no
	 * longer exists) are removed too; returns every removed sequence number.
	 */
	public synchronized List<Long> revert(long target) {
		if (store.liveJournalRow(target).isEmpty()) {
			throw new Rejected("no live journal entry " + target);
		}
		List<Long> dropped = new ArrayList<>(List.of(target));
		tx.executeWithoutResult(status -> {
			store.markReverted(target);
			GameState fresh = new GameState();
			for (Store.JournalRow row : store.journalAfter(0)) {
				try {
					String events = Journal.writeEvents(
							Game.handle(fresh, rules, Journal.read(row.command(), Command.class), row.at()));
					if (!events.equals(row.events())) {
						store.setEvents(row.seq(), events);
					}
				} catch (Rejected e) {
					store.markReverted(row.seq());
					dropped.add(row.seq());
				}
			}
		});
		rebuild();
		broadcaster.resync(seq);
		return dropped;
	}

	/** Subscribes to the live stream, first sending every update after {@code lastSeen} that the client missed. */
	public synchronized SseEmitter subscribe(Long lastSeen) {
		SseEmitter emitter = new SseEmitter(0L);
		if (lastSeen != null) {
			for (Store.JournalRow row : store.journalAfter(lastSeen)) {
				Broadcaster.send(emitter, new Broadcaster.Update(row.seq(), row.at(), Journal.events(row.events())));
			}
		}
		broadcaster.add(emitter);
		return emitter;
	}

	/** Ends the game at its end time, picks up any inbox post a missed wake-up left behind, and pings the stream. */
	@Scheduled(fixedDelay = 5000)
	public void housekeeping() {
		apply(new Command.Tick());
		drainInbox();
		broadcaster.heartbeat();
	}

	/** Sends an update to the live stream and, when teabot is set up, its news to Discord. Call under the lock. */
	private void publish(Broadcaster.Update update) {
		broadcaster.publish(update);
		if (notifier.enabled()) {
			notifier.announce(Announcements.of(update.events(), id -> state.team(id).name(), rules,
					Announcements.Pick.RANDOM), update.at());
		}
	}

	/** Replays the live journal from scratch. */
	private synchronized void rebuild() {
		GameState fresh = new GameState();
		long last = 0;
		for (Store.JournalRow row : store.journalAfter(0)) {
			try {
				Game.handle(fresh, rules, Journal.read(row.command(), Command.class), row.at());
			} catch (Rejected e) {
				// Only possible after a config change such as a removed task; the rest of the game still loads.
				log.warn("journal entry {} no longer applies: {}", row.seq(), e.getMessage());
			}
			last = row.seq();
		}
		state = fresh;
		seq = Math.max(last, store.lastSeq());
	}
}
