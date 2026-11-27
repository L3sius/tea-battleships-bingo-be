package com.teaclan.battleships.game;

import com.fasterxml.jackson.annotation.JsonProperty;

/** A ship runs right ({@code h}) or down ({@code v}) from its bow. */
public enum Orientation {
	@JsonProperty("h") H,
	@JsonProperty("v") V
}
