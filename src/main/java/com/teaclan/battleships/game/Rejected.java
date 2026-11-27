package com.teaclan.battleships.game;

/** A command the rules refuse. The message is shown to the player or admin as is. */
public class Rejected extends RuntimeException {
	public Rejected(String message) {
		super(message);
	}
}
