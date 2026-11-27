package com.teaclan.battleships.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Deployment settings, from environment variables in production.
 *
 * @param configDir the event files: game.json, challenges.json, ingest.json, dink-config.json
 * @param adminCode the admin panel's code ({@code ADMIN_CODE}); a long random string in production
 * @param dinkToken when set, Dink must post to {@code /dink?token=...} ({@code DINK_TOKEN})
 * @param corsOrigins the frontend origins allowed to call the API
 */
@ConfigurationProperties("battleships")
public record AppProperties(String configDir, String adminCode, String dinkToken, List<String> corsOrigins) {
	public AppProperties {
		if (adminCode == null || adminCode.isBlank()) {
			throw new IllegalStateException("battleships.admin-code (ADMIN_CODE) must be set");
		}
		configDir = configDir == null || configDir.isBlank() ? "config" : configDir;
		corsOrigins = corsOrigins == null ? List.of() : List.copyOf(corsOrigins);
	}
}
