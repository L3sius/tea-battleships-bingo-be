package com.teaclan.battleships.notify;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntFunction;

import com.teaclan.battleships.game.Event;
import com.teaclan.battleships.game.GameState;
import com.teaclan.battleships.game.Rules;
import com.teaclan.battleships.game.Shop;

/**
 * Turns one update's events into Discord announcements. It reads only the public events, which already hide what
 * must stay hidden (a decoy hit is a plain hit, a hit never names its ship), so a post can never say more than the
 * live stream does. Each kind of post picks one of a few lines, so a busy channel doesn't read like a log.
 */
public final class Announcements {
	/** {@code colour} is one of teabot's: blurple, green, red or gold. */
	public record Announcement(String title, String body, String colour) {
	}

	/** Picks an index below {@code n}; tests pin it. */
	@FunctionalInterface
	public interface Pick {
		int below(int n);

		Pick RANDOM = n -> ThreadLocalRandom.current().nextInt(n);
	}

	private static final List<String> STARTED = List.of(
			"Fleets are hidden and the guns are loaded. Every task you finish is a bullet.",
			"The ice has cracked and the fleets are out. Go earn some bullets.",
			"Hot tea in one hand, cannon in the other. Every finished task is a shot.");

	private static final List<String> MISS = List.of(
			"Splash. Nothing but cold water.",
			"A fine shot at a very empty patch of sea.",
			"The fish are unimpressed.",
			"Somewhere a seagull is laughing.",
			"Missed. The ocean says thanks for the iron.",
			"That one's going to be a lovely reef in a few hundred years.");

	private static final List<String> HIT = List.of(
			"Hit! Something of {target}'s is out there.",
			"Hit! {target} is going to need a bigger bucket.",
			"Hit! Splinters everywhere, and they aren't ice.",
			"Hit! {target}'s crew just spilled their tea.",
			"Hit! That was not a seal.");

	private static final List<String> SUNK = List.of(
			"Direct hit. {target}'s {ship} goes down.",
			"{target}'s {ship} is sleeping with the fishes.",
			"Glug glug. {target}'s {ship} is now a shipwreck for divers.",
			"{target}'s {ship} sinks. Somebody tell Davy Jones he has company.",
			"{target}'s {ship} slips under the ice. Hats off, lads.");

	private static final List<String> TASK = List.of(
			"{player} finished {task}. One more bullet for {team}.",
			"{player} came back with {task}. Load the cannon.",
			"{task}: done, by {player}. {enemy}, start bailing.",
			"{player} ticked off {task}. That's ammunition.",
			"Thanks to {player}, {task} is done and {team} has another bullet.");

	private static final List<String> TASK_NOBODY = List.of(
			"{task} is done. One more bullet for {team}.",
			"{team} ticked off {task}. Load the cannon.");

	private static final List<String> DEATH = List.of(
			"{player} has been killed by {killer}. {team} pours one out.",
			"{killer} sent {player} back to Lumbridge.",
			"{player} lost a fight with {killer}. The gravestone timer is ticking.",
			"{player} vs {killer}: {killer} wins on points. And on everything else.",
			"Bad news for {team}: {player} died to {killer}.",
			"{player} tried to tank {killer}. {killer} disagreed.",
			"{killer} 1, {player} 0. {team}, send a rescue boat.",
			"Man overboard! {player} went down to {killer}.",
			"{player} forgot to eat. {killer} didn't forget to hit.",
			"{killer} has added {player} to its collection log.",
			"{player} is now sitting in Death's office explaining how {killer} happened.",
			"{team}'s crew holds a minute's silence for {player}. {killer} doesn't.",
			"{player} found out {killer} hits harder than the winter wind.",
			"Somebody check {player}'s gravestone. {killer} left it near the bank, hopefully.",
			"{player} was put on ice by {killer}.");

	private static final List<String> DEATH_NO_KILLER = List.of(
			"{player} died. Nobody's quite sure how.",
			"{player} is taking an unscheduled trip to Death's office.",
			"{player} has died. {team} lowers the flags to half mast.",
			"{player} fell over. Permanently. Well, until they respawn.",
			"{player} slipped on the ice. Fatally.",
			"{player} has died of mysterious causes. {team} suspects the tea.",
			"{player} is no more. Their prayer points went first, then the rest.",
			"Down goes {player}. {team} is one deckhand short until they run back.");

	private static final List<String> DEATH_PVP = List.of(
			"{player} got cleaned in the Wilderness by {killer}. Hope it was a cheap setup.",
			"{killer} PKed {player}. {team} demands a rematch.",
			"{player} went to the Wilderness and the Wilderness won.",
			"{killer} says thanks for the loot, {player}.",
			"{player} met {killer} past the ditch. It went about as well as you'd think.",
			"Sit. {killer} just sat {player}.");

	/**
	 * Lines for a killer every player knows, keyed by the NPC name Dink sends. A death to one of them takes its own line
	 * half the time and a general one the rest, so a team that keeps trying still gets variety.
	 */
	private static final Map<String, List<String>> DEATH_BY_KILLER = Map.ofEntries(
			Map.entry("TzTok-Jad", List.of("{player} missed a prayer switch. Jad did not miss.",
					"Jad sends {player} home without a fire cape. Again?")),
			Map.entry("TzKal-Zuk", List.of("Zuk ends {player}'s Inferno run. So close, so hot.",
					"{player} reached Zuk, and Zuk reached back.")),
			Map.entry("Zulrah", List.of("{player} stood in the venom cloud. Zulrah says thanks.",
					"Zulrah changed colour and {player} didn't change prayers.")),
			Map.entry("Vorkath", List.of("Vorkath's fireball found {player}. Run, they said.",
					"{player} forgot to run from the fireball. Vorkath did not forget to throw it.")),
			Map.entry("Sol Heredit", List.of("Sol Heredit wins the crowd. {player} wins a trip to the lobby.",
					"{player} lasted twelve waves and one Sol Heredit.")),
			Map.entry("Verzik Vitur", List.of("Verzik lets {player} out of the Theatre the quick way.")),
			Map.entry("Tumeken's Warden", List.of("The Wardens have judged {player}. The verdict was not great.")),
			Map.entry("Elidinis' Warden", List.of("The Wardens have judged {player}. The verdict was not great.")),
			Map.entry("Chicken", List.of("A chicken killed {player}. {team} will never let this go.")),
			Map.entry("Cow", List.of("{player} was beaten by a cow. Moo.")));

	private static final List<String> BOUGHT = List.of(
			"{team} hands over {gold} gold at Port Sarim. Let's see if it was worth it.",
			"Port Sarim's shopkeeper rubs their hands: {team} just bought {item}.",
			"{team} went shopping. Mind your back, {enemy}.");

	private static final Map<Shop.Item, List<String>> BOUGHT_ITEM = Map.ofEntries(
			Map.entry(Shop.Item.SONAR, List.of("Ping... ping... {team} is listening to the deep.",
					"{team} drops a sonar in {enemy}'s waters. Something's down there. Or nothing is.")),
			Map.entry(Shop.Item.SHIELD, List.of("{team} raises a wall of ice. Shoot somewhere else.",
					"An ice shield goes up over {team}'s waters. Very cold, very rude.")),
			Map.entry(Shop.Item.DECOY, List.of("{team} bought a Decoy Buoy. Or did they? Yes, they did.",
					"Somewhere in {team}'s waters bobs a very convincing fake.")),
			Map.entry(Shop.Item.FROZEN_POWDER, List.of("{team} slipped frozen powder into {enemy}'s magazine.",
					"{enemy}'s gunpowder is looking awfully frosty.")),
			Map.entry(Shop.Item.SNOW_BLIND, List.of("{team} kicks snow in {enemy}'s eyes. Good luck aiming.",
					"{enemy}'s next shot is going wherever the wind takes it.")),
			Map.entry(Shop.Item.PLUNDER, List.of("{team} hires pirates. {enemy}'s next bullet has a new owner.",
					"Arr. {team} is waiting to plunder {enemy}'s next bullet.")),
			Map.entry(Shop.Item.DOUBLE_DOWN, List.of("{team} doubles down. Their next task pays two bullets.",
					"Double or nothing? Just double. {team}'s next task pays twice.")),
			Map.entry(Shop.Item.WHITEOUT, List.of("A whiteout rolls over {enemy}. Their {category} tasks stop counting.",
					"{enemy} can't see a thing. {category} tasks are snowed in.")),
			Map.entry(Shop.Item.SABOTAGE, List.of("{team} sabotaged {count} of {enemy}'s tasks. Twice the grind now.",
					"Someone's been tampering with {enemy}'s task list. {count} of them just got harder.")),
			Map.entry(Shop.Item.LIFEBOAT, List.of("{team} stowed a lifeboat. The next sinking might not be the end.",
					"{team} bought a lifeboat. Women, children and captains first.")),
			Map.entry(Shop.Item.BARRAGE, List.of("{team} orders a barrage. Everybody duck.",
					"Ice Barrage incoming on {enemy}! Hope they brought a coat.")));

	private static final List<String> FINISHED_SUNK = List.of(
			"{winner} sank the whole enemy fleet. The sea belongs to them.",
			"{winner} wins! {loser}'s fleet is a very expensive reef now.");

	private static final List<String> FINISHED_TIME = List.of(
			"{winner} led when time ran out.",
			"The clock stops and {winner} is on top. Put the kettle on.");

	private static final List<String> DRAW = List.of(
			"It ends in a draw. Everyone's equally wet.",
			"A draw. Both fleets limp home for a cuppa.");

	private Announcements() {
	}

	public static List<Announcement> of(List<Event> events, IntFunction<String> teamName, Rules rules, Pick pick) {
		List<Announcement> out = new ArrayList<>();
		for (Event e : events) {
			switch (e) {
				case Event.GameStarted g -> out.add(new Announcement("The battle has begun", pick(STARTED, pick), "green"));
				case Event.ShotFired s -> out.add(shot(s, teamName, rules, pick));
				case Event.TaskCompleted t -> out.add(task(t, teamName, pick));
				case Event.PortSarim p when "bought".equals(p.entry().kind()) -> out.add(bought(p.entry(), teamName, pick));
				case Event.GameFinished f -> out.add(finished(f, teamName, pick));
				default -> {
				}
			}
		}
		return out;
	}

	/** A team member's death, which Dink reports but no task counts. {@code killer} may be null. */
	public static Announcement death(String player, String team, String killer, boolean pvp, Pick pick) {
		List<String> own = killer == null || pvp ? null : DEATH_BY_KILLER.get(killer);
		List<String> lines = killer == null ? DEATH_NO_KILLER
				: pvp ? DEATH_PVP : own != null && pick.below(2) == 0 ? own : DEATH;
		return new Announcement(player + " has died", fill(pick(lines, pick),
				Map.of("player", player, "team", team, "killer", killer == null ? "" : killer)), "red");
	}

	private static Announcement shot(Event.ShotFired s, IntFunction<String> teamName, Rules rules, Pick pick) {
		String title = teamName.apply(s.attacker()) + " fires at " + s.coord();
		Map<String, String> vars = Map.of("target", teamName.apply(s.target()), "ship", shipName(s.ship(), rules));
		return switch (s.result()) {
			case MISS -> new Announcement(title, fill(pick(MISS, pick), vars), "blurple");
			case SUNK -> new Announcement(title, fill(pick(SUNK, pick), vars), "red");
			// DECOY never reaches the public events, but a hit is what everyone would see anyway.
			case HIT, DECOY -> new Announcement(title, fill(pick(HIT, pick), vars), "gold");
		};
	}

	private static Announcement task(Event.TaskCompleted t, IntFunction<String> teamName, Pick pick) {
		String team = teamName.apply(t.team());
		Map<String, String> vars = Map.of("team", team, "enemy", teamName.apply(1 - t.team()), "task", t.name(),
				"player", t.by() == null ? "" : t.by());
		return new Announcement(team + " earns a bullet", fill(pick(t.by() == null ? TASK_NOBODY : TASK, pick), vars),
				"green");
	}

	private static Announcement bought(GameState.Entry e, IntFunction<String> teamName, Pick pick) {
		String team = teamName.apply(e.team());
		String item = itemName(e.item());
		Map<String, String> vars = Map.of("team", team, "enemy", teamName.apply(1 - e.team()), "item", item,
				"gold", e.gold() == null ? "" : e.gold().toString(), "category",
				e.category() == null ? "" : e.category(), "count", e.count() == null ? "" : e.count().toString());
		boolean gift = e.gold() != null && e.gold() == 0;
		// Mostly the item's own line, now and then a general one. A gift cost nothing, so it gets the item's own.
		List<String> lines = gift || pick.below(4) > 0 ? BOUGHT_ITEM.get(e.item()) : BOUGHT;
		String title = gift ? "Port Sarim gifts " + team + " " + item : team + " buys " + item;
		return new Announcement(title, fill(pick(lines, pick), vars), "blurple");
	}

	private static Announcement finished(Event.GameFinished f, IntFunction<String> teamName, Pick pick) {
		if (f.winner() == null) {
			return new Announcement("The battle is over", pick(DRAW, pick), "green");
		}
		String winner = teamName.apply(f.winner());
		List<String> lines = "fleet_sunk".equals(f.reason()) ? FINISHED_SUNK
				: "time_up".equals(f.reason()) ? FINISHED_TIME : List.of("{winner} wins.");
		return new Announcement(winner + " wins",
				fill(pick(lines, pick), Map.of("winner", winner, "loser", teamName.apply(1 - f.winner()))), "green");
	}

	private static String pick(List<String> lines, Pick pick) {
		return lines.get(pick.below(lines.size()));
	}

	private static String fill(String line, Map<String, String> vars) {
		String out = line;
		for (Map.Entry<String, String> v : vars.entrySet()) {
			out = out.replace("{" + v.getKey() + "}", v.getValue());
		}
		return out;
	}

	/** As the shop shows it. */
	static String itemName(Shop.Item item) {
		return switch (item) {
			case SONAR -> "Sonar";
			case SHIELD -> "Ice Shield";
			case DECOY -> "Decoy Buoy";
			case FROZEN_POWDER -> "Frozen Powder";
			case SNOW_BLIND -> "Snow Blind";
			case PLUNDER -> "Plunder";
			case DOUBLE_DOWN -> "Double Down";
			case WHITEOUT -> "Whiteout";
			case SABOTAGE -> "Sabotage";
			case LIFEBOAT -> "Lifeboat";
			case BARRAGE -> "Barrage";
		};
	}

	private static String shipName(String key, Rules rules) {
		if (Rules.LIFEBOAT.key().equals(key)) {
			return Rules.LIFEBOAT.name();
		}
		Rules.ShipSpec spec = key == null ? null : rules.ship(key);
		return spec == null ? "ship" : spec.name();
	}
}
