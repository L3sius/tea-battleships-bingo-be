package com.teaclan.battleships.api;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;

/** Team and admin codes. Only hashes are stored or journaled; a team's code is shown once, when it is made. */
public final class Codes {
	/** No 0/O or 1/I/L, so a code read out over Discord voice survives. */
	private static final String ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789";
	private static final SecureRandom RANDOM = new SecureRandom();

	private Codes() {
	}

	/** Twelve characters in three groups, e.g. {@code k7dm-x3qa-p9tw}: about 59 bits. */
	public static String generate() {
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < 12; i++) {
			if (i > 0 && i % 4 == 0) {
				out.append('-');
			}
			out.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
		}
		return out.toString();
	}

	public static String hash(String code) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256")
					.digest(code.trim().getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** Compares in constant time, so response timing does not leak how much of a code matched. */
	public static boolean matches(String code, String hash) {
		return code != null && !code.isBlank() && MessageDigest.isEqual(
				hash(code).getBytes(StandardCharsets.UTF_8), hash.getBytes(StandardCharsets.UTF_8));
	}
}
