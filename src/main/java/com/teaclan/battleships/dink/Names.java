package com.teaclan.battleships.dink;

import java.util.Locale;

/**
 * Case-insensitive name comparison for RSNs, items, bosses and sources. The matcher compares every name a task lists
 * with every drop, and startup replays the whole journal through it, so neither method uses a regex and
 * {@link #same} compares plain ASCII names without building new strings.
 */
public final class Names {
	private Names() {
	}

	/** Lowercase, straight quotes, single spaces: Dink and the wiki disagree on all three. */
	public static String norm(String s) {
		String straight = s.replace('‘', '\'').replace('’', '\'').toLowerCase(Locale.ROOT).trim();
		if (!needsCollapse(straight)) {
			return straight;
		}
		StringBuilder out = new StringBuilder(straight.length());
		boolean gap = false;
		for (int i = 0; i < straight.length(); i++) {
			char c = straight.charAt(i);
			if (isSpace(c)) {
				gap = true;
				continue;
			}
			if (gap) {
				out.append(' ');
				gap = false;
			}
			out.append(c);
		}
		return out.toString();
	}

	public static boolean same(String a, String b) {
		if (a.equals(b)) {
			return true;
		}
		int i = skipSpace(a, 0);
		int j = skipSpace(b, 0);
		while (i < a.length() && j < b.length()) {
			char x = a.charAt(i);
			char y = b.charAt(j);
			if (x >= 0x80 || y >= 0x80) {
				// Curly quotes and the odd non-English letter: rare enough to take the allocating path. Everything
				// compared so far was ASCII, so a mismatch found before this point was a real one.
				return norm(a).equals(norm(b));
			}
			if (isSpace(x) || isSpace(y)) {
				// A run of spaces matches a run of spaces, unless it is trailing on one side only.
				if (!isSpace(x) || !isSpace(y)) {
					return false;
				}
				i = skipSpace(a, i);
				j = skipSpace(b, j);
				continue;
			}
			if (lower(x) != lower(y)) {
				return false;
			}
			i++;
			j++;
		}
		// One side ran out: equal only if all that is left on both is trailing space. A non-ASCII remainder (a trailing
		// curly quote) still has to go through norm.
		if (hasNonAscii(a, i) || hasNonAscii(b, j)) {
			return norm(a).equals(norm(b));
		}
		return skipSpace(a, i) == a.length() && skipSpace(b, j) == b.length();
	}

	/** Whether a trimmed string has a run of spaces, or a space other than ' ', that norm must turn into one ' '. */
	private static boolean needsCollapse(String s) {
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (isSpace(c) && (c != ' ' || isSpace(s.charAt(i + 1)))) {
				return true;
			}
		}
		return false;
	}

	/** Whitespace as {@code trim()} sees it: spaces, tabs, line breaks and control characters, which no name holds. */
	private static boolean isSpace(char c) {
		return c <= ' ';
	}

	private static int skipSpace(String s, int i) {
		while (i < s.length() && isSpace(s.charAt(i))) {
			i++;
		}
		return i;
	}

	private static boolean hasNonAscii(String s, int from) {
		for (int i = from; i < s.length(); i++) {
			if (s.charAt(i) >= 0x80) {
				return true;
			}
		}
		return false;
	}

	private static char lower(char c) {
		return c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c;
	}
}
