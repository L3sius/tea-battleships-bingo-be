package com.teaclan.battleships.notify;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where game announcements go, through teabot's service API. Off unless all three are set.
 *
 * @param url teabot's base address, such as {@code https://teabot.example.org} ({@code TEABOT_URL})
 * @param token a teabot token, best limited to {@code announcements.post} ({@code TEABOT_TOKEN})
 * @param channel the Discord text channel's ID ({@code TEABOT_CHANNEL})
 * @param deathsChannel optional: where team members' deaths go instead, so they don't drown out the game news
 *            ({@code TEABOT_DEATHS_CHANNEL}). Unset, they go to {@code channel} with the rest.
 */
@ConfigurationProperties("battleships.teabot")
public record TeabotProperties(String url, String token, String channel, String deathsChannel) {
	public TeabotProperties {
		url = blankToNull(url);
		token = blankToNull(token);
		channel = blankToNull(channel);
		deathsChannel = blankToNull(deathsChannel);
		if (url != null && url.endsWith("/")) {
			url = url.substring(0, url.length() - 1);
		}
		requireId(channel, "battleships.teabot.channel (TEABOT_CHANNEL)");
		requireId(deathsChannel, "battleships.teabot.deaths-channel (TEABOT_DEATHS_CHANNEL)");
	}

	/** Where deaths are posted: their own channel when set, else the main one. */
	public String deathsChannelOrMain() {
		return deathsChannel != null ? deathsChannel : channel;
	}

	private static void requireId(String channel, String setting) {
		if (channel != null && !channel.chars().allMatch(Character::isDigit)) {
			throw new IllegalStateException(setting + " must be a channel ID");
		}
	}

	public boolean enabled() {
		return url != null && token != null && channel != null;
	}

	private static String blankToNull(String s) {
		return s == null || s.isBlank() ? null : s.trim();
	}
}
