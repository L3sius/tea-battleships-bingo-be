package com.teaclan.battleships.api;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.teaclan.battleships.config.AppProperties;
import com.teaclan.battleships.dink.Names;
import com.teaclan.battleships.engine.GameService;
import com.teaclan.battleships.engine.Store;
import com.teaclan.battleships.game.Command;
import com.teaclan.battleships.game.Coord;
import com.teaclan.battleships.game.GameState;

/** The admin panel, authorised by {@code X-Admin-Code}. */
@RestController
@RequestMapping("/admin")
public class AdminController {
	private static final String CODE = "X-Admin-Code";

	private final GameService game;
	private final Store store;
	private final String adminHash;

	public AdminController(GameService game, Store store, AppProperties props) {
		this.game = game;
		this.store = store;
		this.adminHash = Codes.hash(props.adminCode());
	}

	/**
	 * One admin action. Team codes are made here, never typed in: {@code create_team} and {@code reset_team_code}
	 * answer with the new code, which is the only time it is shown.
	 */
	@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
	@JsonSubTypes({
			@JsonSubTypes.Type(value = Action.CreateTeam.class, name = "create_team"),
			@JsonSubTypes.Type(value = Action.RenameTeam.class, name = "rename_team"),
			@JsonSubTypes.Type(value = Action.ResetTeamCode.class, name = "reset_team_code"),
			@JsonSubTypes.Type(value = Action.AddMember.class, name = "add_member"),
			@JsonSubTypes.Type(value = Action.RemoveMember.class, name = "remove_member"),
			@JsonSubTypes.Type(value = Action.RenameMember.class, name = "rename_member"),
			@JsonSubTypes.Type(value = Action.AddAccount.class, name = "add_account"),
			@JsonSubTypes.Type(value = Action.RemoveAccount.class, name = "remove_account"),
			@JsonSubTypes.Type(value = Action.PlaceShip.class, name = "place_ship"),
			@JsonSubTypes.Type(value = Action.RemoveShip.class, name = "remove_ship"),
			@JsonSubTypes.Type(value = Action.StartGame.class, name = "start_game"),
			@JsonSubTypes.Type(value = Action.EndGame.class, name = "end_game"),
			@JsonSubTypes.Type(value = Action.CompleteTask.class, name = "complete_task"),
			@JsonSubTypes.Type(value = Action.AddProgress.class, name = "add_progress"),
			@JsonSubTypes.Type(value = Action.AdjustGold.class, name = "adjust_gold"),
			@JsonSubTypes.Type(value = Action.GiveItem.class, name = "give_item"),
			@JsonSubTypes.Type(value = Action.ResetShop.class, name = "reset_shop"),
	})
	public sealed interface Action {
		record CreateTeam(String name) implements Action {
		}

		record RenameTeam(int team, String name) implements Action {
		}

		record ResetTeamCode(int team) implements Action {
		}

		record AddMember(int team, String name) implements Action {
		}

		record RemoveMember(int team, String name) implements Action {
		}

		record RenameMember(int team, String member, String name) implements Action {
		}

		record AddAccount(int team, String member, String rsn) implements Action {
		}

		record RemoveAccount(int team, String rsn) implements Action {
		}

		record PlaceShip(int team, String ship, Coord at, Integer rotation) implements Action {
		}

		record RemoveShip(int team, String ship) implements Action {
		}

		record StartGame() implements Action {
		}

		record EndGame() implements Action {
		}

		record CompleteTask(int team, String task, String member) implements Action {
		}

		/** {@code key} is the item, boss or part to add to; null for an open-ended task. */
		record AddProgress(int team, String task, String key, int amount, String member) implements Action {
		}

		/** A negative amount takes gold away. */
		record AdjustGold(int team, int amount) implements Action {
		}

		/** The team uses {@code item} for free, without using up its stock. {@code category} is for a whiteout. */
		record GiveItem(int team, String item, Coord target, String category) implements Action {
		}

		/** {@code what}: shields, decoys, frozen_powder, snow_blind, plunder, double_down or whiteout. */
		record ResetShop(int team, String what) implements Action {
		}
	}

	/** {@code code} is present only for create_team and reset_team_code. */
	public record ActionResult(long seq, String code) {
	}

	@PostMapping("/action")
	public ActionResult action(@RequestHeader(name = CODE, required = false) String code, @RequestBody Action action) {
		requireAdmin(code);
		String newCode = action instanceof Action.CreateTeam || action instanceof Action.ResetTeamCode
				? Codes.generate()
				: null;
		Command cmd = switch (action) {
			case Action.CreateTeam a -> new Command.CreateTeam(a.name(), Codes.hash(newCode));
			case Action.RenameTeam a -> new Command.RenameTeam(a.team(), a.name());
			case Action.ResetTeamCode a -> new Command.SetTeamCode(a.team(), Codes.hash(newCode));
			case Action.AddMember a -> new Command.AddMember(a.team(), a.name());
			case Action.RemoveMember a -> new Command.RemoveMember(a.team(), a.name());
			case Action.RenameMember a -> new Command.RenameMember(a.team(), a.member(), a.name());
			case Action.AddAccount a -> new Command.AddAccount(a.team(), a.member(), a.rsn());
			case Action.RemoveAccount a -> new Command.RemoveAccount(a.team(), a.rsn());
			case Action.PlaceShip a ->
				new Command.PlaceShip(a.team(), a.ship(), a.at(), a.rotation() == null ? -1 : a.rotation());
			case Action.RemoveShip a -> new Command.RemoveShip(a.team(), a.ship());
			case Action.StartGame a -> new Command.StartGame();
			case Action.EndGame a -> new Command.EndGame();
			case Action.CompleteTask a -> new Command.CompleteTask(a.team(), a.task(), a.member());
			case Action.AddProgress a -> new Command.AddProgress(a.team(), a.task(), a.key(), a.amount(), a.member());
			case Action.AdjustGold a -> new Command.AdjustGold(a.team(), a.amount());
			case Action.GiveItem a -> new Command.Buy(a.team(), a.item(), a.target(),
					ThreadLocalRandom.current().nextLong(0, Long.MAX_VALUE), true, a.category());
			case Action.ResetShop a -> new Command.ResetShop(a.team(), a.what());
		};
		return new ActionResult(game.apply(cmd), newCode);
	}

	/** Removes one journal entry and replays the rest; answers with every entry removed. */
	@PostMapping("/revert/{seq}")
	public Map<String, List<Long>> revert(@RequestHeader(name = CODE, required = false) String code,
			@PathVariable long seq) {
		requireAdmin(code);
		return Map.of("reverted", game.revert(seq));
	}

	/** Everything: rosters with Dink activity per account, Dink accounts nobody registered, and the journal tail. */
	@GetMapping("/overview")
	public Views.AdminView overview(@RequestHeader(name = CODE, required = false) String code) {
		requireAdmin(code);
		Map<String, Store.DinkAccount> dink = store.dinkAccounts();
		List<Views.JournalEntry> journal = store.journalTail(50).stream()
				.map(r -> new Views.JournalEntry(r.seq(), r.at(), r.command()))
				.toList();
		return game.read(s -> {
			Map<String, Store.DinkAccount> unknown = new HashMap<>(dink);
			s.teams().stream().flatMap(t -> t.members().stream()).flatMap(m -> m.accounts().stream())
					.forEach(a -> unknown.remove(Names.norm(a)));
			List<Views.AdminMember> strangers = unknown.values().stream()
					.map(a -> new Views.AdminMember("", List.of(a.rsn()), a.lastPost(), a.posts()))
					.toList();
			List<Views.AdminTeam> teams = s.teams().stream().map(t -> Views.adminTeam(s, game.rules(), t, dink))
					.toList();
			List<Views.TaskRef> tasks = game.rules().tasks().values().stream()
					.map(c -> new Views.TaskRef(c.id(), c.name()))
					.toList();
			return new Views.AdminView(game.seq(), Views.state(s, game.rules(), game.seq()), tasks, teams,
					strangers, journal);
		});
	}

	private void requireAdmin(String code) {
		if (!Codes.matches(code, adminHash)) {
			throw new ApiErrors.Unauthorized("unknown admin code");
		}
	}
}
