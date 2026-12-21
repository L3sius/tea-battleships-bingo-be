package com.teaclan.battleships.dink;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;

class NamesTest {
	/** The regex version Names replaced, kept as the reference both methods must agree with. */
	private static String reference(String s) {
		String straight = s.replace('‘', '\'').replace('’', '\'').toLowerCase(Locale.ROOT);
		return String.join(" ", straight.trim().split("\\s+"));
	}

	private static final List<String> NAMES = List.of("", " ", "Zulrah", "zulrah", "ZULRAH", "  Zulrah ", "Zul rah",
			"Zul  rah", "zul\trah", "Zul\n rah ", "Zulrahs", "Zulra", "Tumeken's shadow", "Tumeken’s shadow",
			"TUMEKEN‘S  SHADOW", "Ahrim's hood", "Ahrim's  hood ", "Ahrims hood", "Dragon pickaxe", "Dragon pickaxe (or)",
			"Vet'ion", "vet’ion", "Ancient relic", "ancient relic ", "Café", "CAFÉ", "a", "A ", " a", "ab", "a b",
			// A trailing curly quote, the Kelvin sign (lowercases to an ASCII k) and the Turkish dotted I.
			"Ahrim's", "Ahrim’", "Ahrim’ ", "\u212Aril", "Kril", "kril ", "\u0130tem", "item", "i\u0307tem");

	@Test
	void normMatchesTheRegexVersion() {
		for (String s : NAMES) {
			assertThat(Names.norm(s)).as("norm(%s)", s).isEqualTo(reference(s));
		}
	}

	@Test
	void sameAgreesWithComparingNormalisedNames() {
		for (String a : NAMES) {
			for (String b : NAMES) {
				assertThat(Names.same(a, b)).as("same(%s, %s)", a, b).isEqualTo(reference(a).equals(reference(b)));
			}
		}
	}

	@Test
	void ignoresCaseQuotesAndSpacing() {
		assertThat(Names.same("Tumeken's shadow (uncharged)", "  tumeken’s  SHADOW (uncharged)")).isTrue();
		assertThat(Names.same("Branda the Fire Queen", "Branda the Fire Queens")).isFalse();
		assertThat(Names.same("Zul rah", "Zulrah")).isFalse();
	}
}
