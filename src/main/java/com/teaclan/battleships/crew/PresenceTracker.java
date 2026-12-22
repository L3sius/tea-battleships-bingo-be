package com.teaclan.battleships.crew;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import com.teaclan.battleships.dink.Names;
import com.teaclan.battleships.dink.Payload;
import com.teaclan.battleships.engine.Store;

/**
 * Every account's presence, kept in memory so the crew page doesn't scan the whole inbox on each request. Loaded from
 * the presence table at startup, then fed each Dink post as it arrives, whatever the game phase and whether or not it
 * counts. Each post is written through to the table too, so the next start has it without reading the inbox. It
 * also counts each account's posts for the admin overview.
 */
@Component
public class PresenceTracker {
	private final Store store;
	private final Map<String, Presence> byAccount = new ConcurrentHashMap<>();

	public PresenceTracker(Store store) {
		this.store = store;
		byAccount.putAll(store.presence());
		store.fillDinkAccounts();
	}

	/** One raw Dink post. Anything that doesn't parse is ignored here; the inbox reports it. */
	public void record(String body, Instant at) {
		Payload p;
		try {
			p = Payload.parse(body);
		} catch (IllegalArgumentException e) {
			return;
		}
		JsonNode world = p.extra().get("world");
		Integer loginWorld = world != null && world.isNumber() ? world.intValue() : null;
		String key = Names.norm(p.playerName());
		Presence post = Presence.NEVER.after(p.type(), at, loginWorld);
		byAccount.merge(key, post, (old, fresh) -> old.after(p.type(), at, loginWorld));
		store.upsertPresence(key, post);
		store.countDinkPosts(p.playerName(), at, 1);
	}

	public Presence of(String rsn) {
		return byAccount.getOrDefault(Names.norm(rsn), Presence.NEVER);
	}
}
