package com.teaclan.battleships.dink;

import java.util.Locale;

/** Case-insensitive name comparison for RSNs, items, bosses and sources. */
public final class Names {
	private Names() {
	}

	/** Lowercase, straight quotes, single spaces: Dink and the wiki disagree on all three. */
	public static String norm(String s) {
		String straight = s.replace('‘', '\'').replace('’', '\'').toLowerCase(Locale.ROOT);
		return String.join(" ", straight.trim().split("\\s+"));
	}

	public static boolean same(String a, String b) {
		return norm(a).equals(norm(b));
	}
}
