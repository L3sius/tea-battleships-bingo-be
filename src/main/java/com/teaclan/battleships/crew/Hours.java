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
 * the LOGOUT. Closing the client with X, or a crash, sends no LOGOUT: such a session ends a little after its last post,
 * or at the next LOGIN if that comes sooner.
 */
public final class Hours {
	/** How long after its last post a session without a LOGOUT is taken to have lasted. */
	static final Duration GRACE = Duration.ofMinutes(10);
	/**
	 * A silence longer than this wasn't spent playing: the game logs everyone out after 6 hours, so the LOGOUT and the
	 * next LOGIN never reached us. A shorter one counts once a post or LOGOUT ends it, as quiet skilling.
	 */
	static final Duration LONGEST_SILENCE = Duration.ofHours(6);

	public record Session(Instant start, Instant end) {
	}

	private Hours() {
	}

	/**
	 * One account's sessions from its posts, oldest first. An open one counts up to {@link #GRACE} after its last post,
	 * and the next post fills in the rest: counting on to {@code now} would have to be taken back if they had left.
	 */
	public static List<Session> sessions(List<Store.Post> posts, Instant now) {
		List<Session> out = new ArrayList<>();
		Instant start = null;
		Instant last = null;
		for (Store.Post p : posts) {
			if (start != null && Duration.between(last, p.at()).compareTo(LONGEST_SILENCE) > 0) {
				out.add(new Session(start, last.plus(GRACE)));
				start = null;
			}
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
			out.add(new Session(start, earlier(last.plus(GRACE), now)));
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
