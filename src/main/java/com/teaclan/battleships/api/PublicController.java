package com.teaclan.battleships.api;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.teaclan.battleships.crew.Crew;
import com.teaclan.battleships.crew.CrewService;
import com.teaclan.battleships.crew.HoursService;
import com.teaclan.battleships.engine.GameService;
import com.teaclan.battleships.engine.Store;
import com.teaclan.battleships.game.GameState;

/** What anyone may read, logged in or not. */
@RestController
public class PublicController {
	private final GameService game;
	private final Store store;
	private final CrewService crew;
	private final HoursService hours;

	public PublicController(GameService game, Store store, CrewService crew, HoursService hours) {
		this.game = game;
		this.store = store;
		this.crew = crew;
		this.hours = hours;
	}

	/** The board shape, the fleet and the end time; the tasks and the shop only from the start. */
	@GetMapping("/rules")
	public Views.RulesView rules() {
		return game.read(s -> Views.rules(game.rules(), Views.secretUntilStart(s)));
	}

	/** Both boards as spectators see them. */
	@GetMapping("/state")
	public Views.StateView state() {
		return game.read(s -> Views.state(s, game.rules(), game.seq()));
	}

	/**
	 * A team's whole task list with its progress. Public: anyone may follow (and count) a team's tasks. Only the
	 * preview until the game starts.
	 */
	@GetMapping("/teams/{id}/tasks")
	public List<Views.TaskView> tasks(@PathVariable int id) {
		return game.read(s -> {
			GameState.Team t = team(s, id);
			return Views.tasks(s, game.rules(), t);
		});
	}

	/**
	 * Every team's Dink activity, newest first: each accepted drop, kill, clue and so on, with whether it moved a
	 * task. {@code team} narrows it to one team, {@code counted=true} to what moved a task, {@code kind} to one kind of
	 * observation (say {@code pet}), and {@code before} (an item id) pages back.
	 */
	@GetMapping("/feed")
	public List<Views.ActivityItem> feed(@RequestParam(name = "team", required = false) Integer team,
			@RequestParam(name = "counted", defaultValue = "false") boolean counted,
			@RequestParam(name = "kind", required = false) String kind,
			@RequestParam(name = "before", required = false) Long before,
			@RequestParam(name = "limit", defaultValue = "200") int limit) {
		var rows = store.observations(team, counted, kind, before, Math.clamp(limit, 1, 500));
		return game.read(s -> rows.stream().map(row -> Views.activity(s, row)).toList());
	}

	/**
	 * Every player on both teams: whether they're playing, what they've been doing in the last half hour and which of
	 * their team's open tasks it helps. Public, like the feed it is read from.
	 */
	@GetMapping("/crew")
	public Crew.View crew() {
		return crew.view();
	}

	/** Hours each player and team played during the game, from Dink's LOGIN, LOGOUT and other posts. */
	@GetMapping("/hours")
	public HoursService.View hours() {
		return hours.view();
	}

	private static GameState.Team team(GameState s, int id) {
		return s.teams().stream().filter(t -> t.id() == id).findFirst()
				.orElseThrow(() -> new ApiErrors.NotFound("no such team"));
	}

	/**
	 * Server-sent events: {@code update} per journal entry (id = its seq) and {@code resync} after an admin revert.
	 * A reconnecting EventSource sends {@code Last-Event-ID} on its own and gets the updates it missed. A client that
	 * reconnects with a new EventSource (to back off on its own schedule) cannot set that header, so it passes
	 * {@code ?lastEventId=} instead.
	 */
	@GetMapping(path = "/stream", produces = "text/event-stream")
	public SseEmitter stream(@RequestHeader(name = "Last-Event-ID", required = false) Long header,
			@RequestParam(name = "lastEventId", required = false) Long param) {
		return game.subscribe(header != null ? header : param);
	}
}
