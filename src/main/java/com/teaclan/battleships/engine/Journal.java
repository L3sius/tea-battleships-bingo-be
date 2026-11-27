package com.teaclan.battleships.engine;

import java.util.List;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import com.teaclan.battleships.game.Event;

/**
 * The JSON form of journaled commands, events and observations. Its own mapper, so changing how the API serialises
 * cannot change what is already in the database.
 */
public final class Journal {
	public static final ObjectMapper JSON = JsonMapper.builder().build();

	private Journal() {
	}

	private static final TypeReference<List<Event>> EVENTS = new TypeReference<>() {
	};

	/** Written as the declared type, so the type id is always there. */
	public static <T> String write(Class<T> type, T value) {
		return JSON.writerFor(type).writeValueAsString(value);
	}

	public static String writeEvents(List<Event> events) {
		return JSON.writerFor(EVENTS).writeValueAsString(events);
	}

	public static <T> T read(String json, Class<T> type) {
		return JSON.readValue(json, type);
	}

	public static List<Event> events(String json) {
		return JSON.readValue(json, EVENTS);
	}
}
