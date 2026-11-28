package com.teaclan.battleships.crew;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.Objects;

/**
 * One account's Dink posts as presence. Dink has no heartbeat: it posts when something happens, plus LOGIN and LOGOUT
 * (through its metadata webhook). A crash or lost connection sends no LOGOUT, so a quiet account counts as offline
 * after {@link #ONLINE} anyway.
 *
 * @param lastPost the latest post about something done in game (not a LOGIN or LOGOUT), or null
 * @param lastLogin the latest LOGIN, or null
 * @param lastLogout the latest LOGOUT, or null
 * @param world the world of the latest LOGIN, or null
 */
public record Presence(Instant lastPost, Instant lastLogin, Instant lastLogout, Integer world) {
	/** Something happened in game this recently: the player is busy. */
	public static final Duration ACTIVE = Duration.ofMinutes(10);
	/** Logged in or posted this recently, and not logged out since: still around, between kills or banking. */
	public static final Duration ONLINE = Duration.ofMinutes(60);

	public enum Status {
		ACTIVE, ONLINE, OFFLINE
	}

	public static final Presence NEVER = new Presence(null, null, null, null);

	public Status status(Instant now) {
		Instant around = latest(lastPost, lastLogin);
		if (around == null || (lastLogout != null && !lastLogout.isBefore(around))) {
			return Status.OFFLINE;
		}
		if (lastPost != null && Duration.between(lastPost, now).compareTo(ACTIVE) <= 0) {
			return Status.ACTIVE;
		}
		return Duration.between(around, now).compareTo(ONLINE) <= 0 ? Status.ONLINE : Status.OFFLINE;
	}

	/** When the account was last heard from, LOGOUT included. */
	public Instant lastSeen() {
		return latest(latest(lastPost, lastLogin), lastLogout);
	}

	/** This presence after one more Dink post of {@code type} at {@code at}. */
	public Presence after(String type, Instant at, Integer loginWorld) {
		return switch (type) {
			case "LOGOUT" -> new Presence(lastPost, lastLogin, later(lastLogout, at), world);
			case "LOGIN" -> new Presence(lastPost, later(lastLogin, at), lastLogout,
					loginWorld != null ? loginWorld : world);
			default -> new Presence(later(lastPost, at), lastLogin, lastLogout, world);
		};
	}

	/** A member's presence over all their accounts: the most present one, then the latest seen. */
	public static Presence best(Collection<Presence> accounts, Instant now) {
		return accounts.stream()
				.min(Comparator.comparing((Presence p) -> p.status(now))
						.thenComparing(Presence::lastSeen, Comparator.nullsLast(Comparator.reverseOrder())))
				.orElse(NEVER);
	}

	private static Instant later(Instant a, Instant b) {
		return a == null || b.isAfter(a) ? b : Objects.requireNonNull(a);
	}

	private static Instant latest(Instant a, Instant b) {
		return a == null ? b : b == null ? a : later(a, b);
	}
}
