package com.teaclan.battleships.api;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Part;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.node.ObjectNode;

import com.teaclan.battleships.config.AppProperties;
import com.teaclan.battleships.config.EventConfig;
import com.teaclan.battleships.engine.GameService;
import com.teaclan.battleships.engine.Journal;

/** The Dink webhook, and the settings players import into Dink. */
@RestController
public class DinkController {
	private final GameService game;
	private final String token;
	private final String dinkConfig;

	public DinkController(GameService game, AppProperties props) {
		this.game = game;
		this.token = props.dinkToken() == null || props.dinkToken().isBlank() ? null : props.dinkToken();
		this.dinkConfig = EventConfig.dinkConfig(Path.of(props.configDir()));
	}

	/**
	 * Dink posts {@code multipart/form-data} with a {@code payload_json} part (plus an optional screenshot, which is
	 * ignored) or plain JSON. The body is stored before the 200 and processed afterwards.
	 */
	@PostMapping("/dink")
	public ResponseEntity<Void> receive(@RequestParam(name = "token", required = false) String given,
			HttpServletRequest request) throws Exception {
		if (token != null && !token.equals(given)) {
			throw new ApiErrors.Unauthorized("bad token");
		}
		String type = request.getContentType() == null ? "" : request.getContentType();
		String body;
		if (type.startsWith("multipart/")) {
			// Dink sends payload_json as a plain form field, which servlet containers expose as a parameter; a part
			// with a file name is read as a part.
			body = request.getParameter("payload_json");
			if (body == null) {
				Part part = request.getPart("payload_json");
				if (part == null) {
					throw new IllegalArgumentException("multipart body without payload_json");
				}
				body = new String(part.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			}
		} else {
			body = new String(request.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		}
		game.receiveDink(body);
		return ResponseEntity.ok().build();
	}

	/**
	 * The event's Dink settings with the webhook pointing back at {@code /dink}, token included. Players paste this
	 * URL into Dink's "Dynamic Config URL" once, so nobody types the webhook or the token. The address is the one the
	 * proxy forwarded, so it is the one the player reached. In production the site's proxy serves this API under
	 * {@code /api} and says so in {@code X-Forwarded-Prefix}.
	 */
	@GetMapping(path = "/dink/config", produces = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<String> config(
			@RequestHeader(name = "X-Forwarded-Host", required = false) String forwardedHost,
			@RequestHeader(name = "X-Forwarded-Proto", required = false) String forwardedProto,
			@RequestHeader(name = "X-Forwarded-Prefix", required = false) String forwardedPrefix,
			@RequestHeader(name = "Host", required = false) String host) {
		String server = forwardedHost != null ? forwardedHost : host != null ? host : "localhost";
		String scheme = forwardedProto != null ? forwardedProto : "http";
		String prefix = forwardedPrefix == null ? "" : forwardedPrefix.replaceAll("/+$", "");
		ObjectNode config = (ObjectNode) Journal.JSON.readTree(dinkConfig);
		String webhook = scheme + "://" + server + prefix + "/dink" + (token == null ? "" : "?token=" + token);
		config.put("discordWebhook", webhook);
		// LOGIN and LOGOUT only go to the metadata webhook; the crew page uses them for who's online.
		config.put("metadataWebhook", webhook);
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Journal.JSON.writeValueAsString(config));
	}
}
