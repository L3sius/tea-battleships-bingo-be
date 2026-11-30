package com.teaclan.battleships.notify;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where game announcements go, through teabot's service API. Off unless all three are set.
 *
 * @param url teabot's base address, such as {@code https://teabot.example.org} ({@code TEABOT_URL})
 * @param token a teabot token, best limited to {@code announcements.post} ({@code TEABOT_TOKEN})
 * @param channel the Discord text channel's ID ({@code TEABOT_CHANNEL})
 */
@ConfigurationProperties("battleships.teabot")
public record TeabotProperties(String url, String token, String channel) {
	public TeabotProperties {
		url = blankToNull(url);
		token = blankToNull(token);
		channel = blankToNull(channel);
		if (url != null && url.endsWith("/")) {
			url = url.substring(0, url.length() - 1);
		}
		if (channel != null && !channel.chars().allMatch(Character::isDigit)) {
			throw new IllegalStateException("battleships.teabot.channel (TEABOT_CHANNEL) must be a channel ID");
		}
	}

	public boolean enabled() {
		return url != null && token != null && channel != null;
	}

	private static String blankToNull(String s) {
		return s == null || s.isBlank() ? null : s.trim();
	}
}
