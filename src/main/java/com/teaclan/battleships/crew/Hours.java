package com.teaclan.battleships.crew;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.teaclan.battleships.engine.Store;

/**
 * Hours played, worked out from Dink's posts. Dink has no heartbeat: it sends LOGIN and LOGOUT (through its metadata
 * webhook) and a post whenever something happens. So a session runs from a LOGIN, or the first post without one, to
 * the LOGOUT. A crash or lost connection sends no LOGOUT: such a session ends a little after its last post, or at the
 * next LOGIN if that comes sooner.
 */
public final class Hours {
	/** How long after its last post a session without a LOGOUT is taken to have lasted. */
	static final Duration GRACE = Duration.ofMinutes(10);
	/** A session still open this long after its last post is taken to have crashed; see {@link Presence}. */
	static final Duration STALE = Duration.ofHours(1);

	public record Session(Instant start, Instant end) {
	}

	private Hours() {
	}

	/** One account's sessions from its posts, oldest first. A session still going at {@code now} ends there. */
	public static List<Session> sessions(List<Store.Post> posts, Instant now) {
		List<Session> out = new ArrayList<>();
		Instant start = null;
		Instant last = null;
		for (Store.Post p : posts) {
			switch (p.type() == null ? "" : p.type()) {
				case "LOGOUT" -> {
					if (start != null) {
						out.add(new Session(start, p.at()));
						start = null;
					}
				}
				case "LOGIN" -> {
					if (start != null) {
						out.add(new Session(start, earlier(last.plus(GRACE), p.at())));
					}
					start = p.at();
					last = p.at();
				}
				default -> {
					if (start == null) {
						start = p.at();
					}
					last = p.at();
				}
			}
		}
		if (start != null) {
			out.add(new Session(start, Duration.between(last, now).compareTo(STALE) <= 0 ? now : last.plus(GRACE)));
		}
		return out;
	}

	/** Time covered by any of {@code sessions} between {@code from} and {@code to}, overlaps counted once. */
	public static Duration played(List<Session> sessions, Instant from, Instant to) {
		List<Session> sorted = sessions.stream().sorted(Comparator.comparing(Session::start)).toList();
		Duration total = Duration.ZERO;
		Instant covered = from;
		for (Session s : sorted) {
			Instant start = later(s.start(), covered);
			Instant end = earlier(s.end(), to);
			if (end.isAfter(start)) {
				total = total.plus(Duration.between(start, end));
				covered = end;
			}
		}
		return total;
	}

	private static Instant earlier(Instant a, Instant b) {
		return a.isBefore(b) ? a : b;
	}

	private static Instant later(Instant a, Instant b) {
		return a.isAfter(b) ? a : b;
	}
}
