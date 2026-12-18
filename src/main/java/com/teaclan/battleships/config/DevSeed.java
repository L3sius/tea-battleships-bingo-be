package com.teaclan.battleships.config;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import com.teaclan.battleships.api.Codes;
import com.teaclan.battleships.engine.GameService;
import com.teaclan.battleships.engine.Journal;
import com.teaclan.battleships.game.Command;
import com.teaclan.battleships.game.Coord;
import com.teaclan.battleships.game.Rejected;

/**
 * The {@code dev} profile's sample game, for working on the frontend. Runs only on an empty database. Two teams with
 * the fixed codes {@code red} and {@code blue}, three members each.
 *
 * <p>{@code battleships.dev-seed=running} (the default) plays out the first six hours of a game: fleets placed, Dink
 * drops that complete tasks or only move them along, an admin completion, and shots both ways, so both teams have
 * bullets left and tasks in every state, plus a few Port Sarim purchases. A teammate lands the last piece of a task
 * someone else did most of (Carried and Yoinked on the Statistics page), and everyone logs in and out, Zezima on an
 * alt as well, for the hours played. {@code setup} stops before placement, for
 * trying ship placement. Drops name tasks from {@code config/challenges.json}, so the game it builds depends on that
 * file.
 */
@Component
@Profile("dev")
public class DevSeed implements ApplicationRunner {
	private final GameService game;
	private final String mode;

	public DevSeed(GameService game, @Value("${battleships.dev-seed:running}") String mode) {
		this.game = game;
		this.mode = mode;
	}

	private record Step(int minute, Runnable action) {
	}

	@Override
	public void run(ApplicationArguments args) {
		if (!game.read(s -> s.teams().isEmpty())) {
			return;
		}
		Instant start = Instant.now().minus(Duration.ofHours(6));
		at(start, new Command.CreateTeam("Red", Codes.hash("red")));
		at(start, new Command.CreateTeam("Blue", Codes.hash("blue")));
		roster(start, 0, "Red Captain", "Zezima", "Lynx Titan");
		roster(start, 1, "Blue Captain", "Woox", "B0aty");
		at(start, new Command.AddAccount(0, "Zezima", "Iron Zezima"));
		if (!"running".equals(mode)) {
			return;
		}

		fleet(start, 0, "dingy_1 A1 0", "dingy_2 J10 0", "speedboat_1 C3 0", "speedboat_2 H1 90", "submarine_1 A6 90",
				"destroyer_1 E5 0", "battleship_1 J3 90", "carrier_1 C9 0", "icebreaker_1 C6 0", "barge_1 F1 0",
				"catamaran_1 G7 0", "tugboat_1 A2 0");
		fleet(start, 1, "dingy_1 E1 0", "dingy_2 B10 0", "speedboat_1 A3 90", "speedboat_2 G7 0", "submarine_1 C5 0",
				"destroyer_1 I1 90", "battleship_1 D2 0", "carrier_1 J4 90", "icebreaker_1 A6 0", "barge_1 E8 0",
				"catamaran_1 G9 180", "tugboat_1 F3 90");
		at(start.plusSeconds(60), new Command.StartGame());

		List<Step> steps = new ArrayList<>(List.of(
				// Red
				loot(10, "Zezima", "Kalphite Queen", "Dragon chainbody", 1),
				dink(25, "Lynx Titan", "KILL_COUNT", Map.of("boss", "Vorkath", "count", 412)),
				loot(26, "Lynx Titan", "Vorkath", "Vorkath's head", 1),
				loot(40, "Red Captain", "Zulrah", "Tanzanite fang", 1),
				loot(55, "Zezima", "Corporeal Beast", "Spirit shield", 1),
				loot(70, "Lynx Titan", "Chaos Fanatic", "Odium shard 1", 1),
				loot(100, "Red Captain", "General Graardor", "Bandos tassets", 1),
				loot(102, "Red Captain", "General Graardor", "Bandos boots", 1),
				loot(104, "Zezima", "General Graardor", "Bandos chestplate", 1),
				loot(120, "Lynx Titan", "Callisto", "Tyrannical ring", 1),
				dink(140, "Zezima", "CLUE", Map.of("clueType", "Elite", "numberCompleted", 88,
						"items", List.of(Map.of("name", "Coins", "quantity", 41250, "priceEach", 1)))),
				dink(150, "Zezima", "DEATH", Map.of("killerName", "Vet'ion", "isPvp", false)),
				loot(170, "Red Captain", "Zulrah", "Magic fang", 1),
				loot(190, "Lynx Titan", "Abyssal demon", "Abyssal whip", 1),
				new Step(200, () -> at(start.plus(Duration.ofMinutes(200)),
						new Command.CompleteTask(0, "dragon-limbs-lump-or-metal-slice", "Zezima"))),
				// Blue: the Theatre of Blood drop counts once, for "Avernic or rapier" before the broader "ToB unique".
				loot(15, "Woox", "Theatre of Blood", "Avernic defender hilt", 1),
				loot(35, "B0aty", "Kree'arra", "Armadyl helmet", 1),
				loot(38, "B0aty", "Kree'arra", "Armadyl chestplate", 1),
				loot(39, "Woox", "Kree'arra", "Armadyl chainskirt", 1),
				dink(60, "Blue Captain", "SLAYER", Map.of("slayerTask", "Abyssal demons", "slayerCompleted", "212")),
				loot(80, "Woox", "Barrows", "Dharok's helm", 1),
				loot(110, "B0aty", "Scorpia", "Malediction shard 3", 1),
				dink(130, "Blue Captain", "PET", Map.of("petName", "Pet Chaos Elemental", "duplicate", false)),
				dink(160, "Woox", "COMBAT_ACHIEVEMENT", Map.of("tier", "GRANDMASTER", "task", "Perfect Olm (Solo)")),
				loot(180, "B0aty", "Sarachnis", "Sarachnis cudgel", 1),
				loot(190, "Woox", "Sarachnis", "Sarachnis cudgel", 1),
				// Logins and logouts. Zezima's alt overlaps the main; Lynx Titan crashes and comes back, still on now.
				login(0, "Zezima"), logout(160, "Zezima"), login(120, "Iron Zezima"), logout(240, "Iron Zezima"),
				login(5, "Red Captain"), logout(215, "Red Captain"),
				login(20, "Lynx Titan"), login(300, "Lynx Titan"),
				loot(345, "Lynx Titan", "Goblin", "Bones", 1),
				login(10, "Woox"), logout(350, "Woox"),
				login(30, "B0aty"), logout(200, "B0aty"),
				login(50, "Blue Captain"), logout(140, "Blue Captain"),
				// Shots
				fire(20, 1, "E5"),
				fire(40, 1, "F5"),
				fire(60, 0, "C6"),
				fire(105, 0, "E1"),
				fire(135, 1, "A1"),
				fire(175, 0, "D2"),
				// Port Sarim: each side has lost a dingy by now, and the payout pays for these.
				buy(150, 0, "sonar", "H8"),
				buy(185, 1, "shield", "C5"),
				buy(195, 0, "snow_blind", null)));
		steps.sort(Comparator.comparingInt(Step::minute));
		steps.forEach(s -> s.action().run());
	}

	private void at(Instant when, Command cmd) {
		game.applyAt(cmd, when);
	}

	private void roster(Instant when, int team, String... members) {
		for (String m : members) {
			at(when, new Command.AddMember(team, m));
			at(when, new Command.AddAccount(team, m, m));
		}
	}

	/** Each ship is "key corner rotation", such as "dingy_1 A1 0". */
	private void fleet(Instant when, int team, String... ships) {
		for (String ship : ships) {
			String[] parts = ship.split(" ");
			at(when, new Command.PlaceShip(team, parts[0], Coord.parse(parts[1]), Integer.parseInt(parts[2])));
		}
	}

	private Step fire(int minute, int team, String coord) {
		Instant when = Instant.now().minus(Duration.ofHours(6)).plus(Duration.ofMinutes(minute));
		long seed = Math.abs((long) (team * 31 + coord.hashCode()));
		return new Step(minute, () -> at(when, new Command.Fire(team, Coord.parse(coord), seed)));
	}

	/** {@code target} may be null. Only the shipped shop is known to afford these; another shop may refuse them. */
	private Step buy(int minute, int team, String item, String target) {
		Instant when = Instant.now().minus(Duration.ofHours(6)).plus(Duration.ofMinutes(minute));
		long seed = Math.abs((long) (team * 31 + item.hashCode()));
		Coord at = target == null ? null : Coord.parse(target);
		return new Step(minute, () -> {
			try {
				at(when, new Command.Buy(team, item, at, seed));
			} catch (Rejected e) {
				// A shop.json without this item or with other prices: the sample game simply skips it.
			}
		});
	}

	private Step loot(int minute, String rsn, String source, String item, int quantity) {
		return dink(minute, rsn, "LOOT", Map.of("source", source, "category", "NPC",
				"items", List.of(Map.of("name", item, "quantity", quantity, "priceEach", 1_500_000))));
	}

	private Step login(int minute, String rsn) {
		return dink(minute, rsn, "LOGIN", Map.of("world", 420));
	}

	private Step logout(int minute, String rsn) {
		return dink(minute, rsn, "LOGOUT", Map.of());
	}

	private Step dink(int minute, String rsn, String type, Map<String, Object> extra) {
		Instant when = Instant.now().minus(Duration.ofHours(6)).plus(Duration.ofMinutes(minute));
		String body = Journal.JSON.writeValueAsString(Map.of("type", type, "playerName", rsn, "extra", extra));
		return new Step(minute, () -> game.receiveDinkAt(body, when));
	}
}
