package com.teaclan.battleships.challenge;

import com.fasterxml.jackson.annotation.JsonProperty;

public enum ClueTier {
	@JsonProperty("any") ANY,
	@JsonProperty("beginner") BEGINNER,
	@JsonProperty("easy") EASY,
	@JsonProperty("medium") MEDIUM,
	@JsonProperty("hard") HARD,
	@JsonProperty("elite") ELITE,
	@JsonProperty("master") MASTER;

	public boolean accepts(ClueTier got) {
		return this == ANY || this == got;
	}
}
