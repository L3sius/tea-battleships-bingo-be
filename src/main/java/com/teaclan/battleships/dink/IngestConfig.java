package com.teaclan.battleships.dink;

import java.util.List;

/**
 * {@code config/ingest.json}: Dink sources the server ignores or deduplicates. Names compare case-insensitively.
 *
 * @param excludedSources sources ignored entirely because they are unreliable or abusable
 * @param excludedPrefixes sources ignored when they start with one of these, e.g. "Tarnished"
 * @param excludePvpLoot ignore loot from killing players (Dink category {@code PLAYER})
 * @param dedupSources raid chests whose loot Dink can re-send; identical loot within the window counts once
 */
public record IngestConfig(
		List<String> excludedSources,
		List<String> excludedPrefixes,
		boolean excludePvpLoot,
		List<String> dedupSources,
		int dedupMinutes) {

	public IngestConfig {
		excludedSources = excludedSources == null ? List.of() : List.copyOf(excludedSources);
		excludedPrefixes = excludedPrefixes == null ? List.of() : List.copyOf(excludedPrefixes);
		dedupSources = dedupSources == null ? List.of() : List.copyOf(dedupSources);
	}

	public static IngestConfig none() {
		return new IngestConfig(List.of(), List.of(), false, List.of(), 0);
	}
}
