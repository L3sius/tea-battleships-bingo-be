package com.teaclan.battleships.api;

import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.teaclan.battleships.engine.GameService;
import com.teaclan.battleships.game.Command;
import com.teaclan.battleships.game.Coord;
import com.teaclan.battleships.game.GameState;

/**
 * Team actions, authorised by the code in {@code X-Team-Code}. One code per team: captains use it to place ships
 * before the start, then share it, and from the start it can only fire. The game rules enforce that split by phase.
 */
@RestController
@RequestMapping("/team")
public class TeamController {
	private static final String CODE = "X-Team-Code";

	private final GameService game;

	public TeamController(GameService game) {
		this.game = game;
	}

	/** {@code at} is the top-left corner of the ship's footprint; {@code rotation} 0, 90, 180 or 270. */
	public record PlaceShipRequest(Coord at, Integer rotation) {
	}

	public record FireRequest(Coord coord) {
	}

	public record BuyRequest(Coord target, String category) {
	}

	/** The login check, and everything only this team may see. */
	@GetMapping("/me")
	public Views.MeView me(@RequestHeader(name = CODE, required = false) String code) {
		return game.read(s -> Views.me(s, game.rules(), team(s, code), game.seq()));
	}

	@PutMapping("/ships/{ship}")
	public Map<String, Long> placeShip(@RequestHeader(name = CODE, required = false) String code,
			@PathVariable String ship, @RequestBody PlaceShipRequest req) {
		int team = teamId(code);
		return Map.of("seq", game.apply(new Command.PlaceShip(team, ship, req.at(),
				// A missing rotation is no rotation the game accepts, so it is refused like a bad one.
				req.rotation() == null ? -1 : req.rotation())));
	}

	@DeleteMapping("/ships/{ship}")
	public Map<String, Long> removeShip(@RequestHeader(name = CODE, required = false) String code,
			@PathVariable String ship) {
		return Map.of("seq", game.apply(new Command.RemoveShip(teamId(code), ship)));
	}

	@PostMapping("/fire")
	public Map<String, Long> fire(@RequestHeader(name = CODE, required = false) String code,
			@RequestBody FireRequest req) {
		long seed = ThreadLocalRandom.current().nextLong(0, Long.MAX_VALUE);
		return Map.of("seq", game.apply(new Command.Fire(teamId(code), req.coord(), seed)));
	}

	/**
	 * Buys an item at Port Sarim and uses it at once. {@code target} is only for the items that aim, {@code category}
	 * only for a whiteout.
	 */
	@PostMapping("/shop/{item}")
	public Map<String, Long> buy(@RequestHeader(name = CODE, required = false) String code,
			@PathVariable String item, @RequestBody(required = false) BuyRequest req) {
		long seed = ThreadLocalRandom.current().nextLong(0, Long.MAX_VALUE);
		Coord target = req == null ? null : req.target();
		String category = req == null ? null : req.category();
		return Map.of("seq", game.apply(new Command.Buy(teamId(code), item, target, seed, false, category)));
	}

	private int teamId(String code) {
		return game.read(s -> team(s, code).id());
	}

	private static GameState.Team team(GameState s, String code) {
		return s.teams().stream()
				.filter(t -> Codes.matches(code, t.codeHash()))
				.findFirst()
				.orElseThrow(() -> new ApiErrors.Unauthorized("unknown team code"));
	}
}
