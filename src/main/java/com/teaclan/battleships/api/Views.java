package com.teaclan.battleships.api;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.teaclan.battleships.challenge.Challenge;
import com.teaclan.battleships.challenge.ClueFilter;
import com.teaclan.battleships.challenge.Criterion;
import com.teaclan.battleships.challenge.Goal;
import com.teaclan.battleships.challenge.ItemReq;
import com.teaclan.battleships.challenge.LootFilter;
import com.teaclan.battleships.dink.Names;
import com.teaclan.battleships.dink.Observation;
import com.teaclan.battleships.engine.Journal;
import com.teaclan.battleships.engine.Store;
import com.teaclan.battleships.engine.Store.DinkAccount;
import com.teaclan.battleships.game.Coord;
import com.teaclan.battleships.game.GameState;
import com.teaclan.battleships.game.GameState.PlacedShip;
import com.teaclan.battleships.game.GameState.Shot;
import com.teaclan.battleships.game.GameState.Team;
import com.teaclan.battleships.game.GameState.TaskProgress;
import com.teaclan.battleships.game.Rules;
import com.teaclan.battleships.game.Shop;

/**
 * What each audience may see. The public view never includes a live ship's position or hit count; that's only in the
 * team's own view. Tasks, bullets and Dink activity are public: anyone may count a team's bullets.
 */
public final class Views {
	private Views() {
	}

	// GET /rules

	public record RulesView(BoardView board, List<Rules.ShipSpec> fleet, Instant endsAt, int tasks, ShopView shop) {
	}

	/** {@code rows} uses the config's drawing: {@code #} is a cell, anything else is not. */
	public record BoardView(int width, int height, List<String> rows) {
	}

	/** Port Sarim: what is for sale, in shop order, and where gold comes from. */
	public record ShopView(int startingGold, Shop.Salvage salvage, Map<String, Integer> sinkPayout,
			List<ItemView> items) {
	}

	/**
	 * One item for sale. {@code target} says which waters it aims at ({@code none} for items that don't);
	 * {@code bullet} is true when it also costs a bullet. The knobs are null when the item doesn't use them.
	 */
	public record ItemView(Shop.Item key, Shop.Item.Target target, boolean bullet, int price, int stock,
			Integer size, Integer hours, Integer shots, Double chance) {
	}

	/**
	 * Before the game starts only a preview of the tasks is out: every public and team view leaves the secret ones
	 * out (see {@link Challenge#secret()}), and the rules give no task count. The admin's views show them all. Port
	 * Sarim's items are public from the first day: the whole stock was known anyway, and buying still waits for the
	 * start.
	 */
	public static boolean secretUntilStart(GameState s) {
		return s.phase() == GameState.Phase.SETUP;
	}

	/** Before the start ({@code secret}) the task count is 0. The shop's items are always listed. */
	public static RulesView rules(Rules r, boolean secret) {
		Shop shop = r.shop();
		List<ItemView> items = shop.items().entrySet().stream().map(e -> {
			Shop.Item i = e.getKey();
			Shop.Stock s = e.getValue();
			return new ItemView(i, i.target(), i == Shop.Item.BARRAGE, s.price(), s.stock(), s.size(), s.hours(),
					s.shots(), s.chance());
		}).toList();
		return new RulesView(new BoardView(r.board().width(), r.board().height(), r.board().rows()), r.fleet(),
				r.endsAt(), secret ? 0 : r.tasks().size(),
				new ShopView(shop.startingGold(), shop.salvage(), shop.sinkPayout(), items));
	}

	// GET /state

	/**
	 * {@code bulletCap} is how many unspent bullets a team can hold, or null for any number. {@code ledger} is Port
	 * Sarim's public log, oldest first.
	 */
	public record StateView(long seq, GameState.Phase phase, Instant startedAt, Instant endsAt, Instant finishedAt,
			Integer winner, String finishReason, Integer bulletCap, List<PublicTeam> teams, List<GameState.Entry> ledger) {
	}

	/**
	 * {@code shotsReceived} are the enemy's shots at this team's board. {@code frozenShots} counts the team's next
	 * shots that may misfire; {@code snowBlind} its next shots that land on a random cell; {@code plundered} its next
	 * earned bullets that go to the enemy; {@code doubleDown} its next tasks that give an extra bullet; {@code lifeboats}
	 * the lifeboats waiting for its next sunk ship (a launched one is in {@code fleet}, as "Lifeboat"). {@code shields}
	 * are the ones still up, and {@code whiteouts} the enemy's blocks on this team's task categories that are still on.
	 * {@code sabotaged} are the ids of this team's tasks the enemy doubled, for good. {@code stock} is what the team may still buy of each item in this game (empty before the
	 * start).
	 */
	public record PublicTeam(int id, String name, List<String> members, int bullets, int bulletsEarned, int gold,
			int frozenShots, int snowBlind, int plundered, int doubleDown, int lifeboats, List<GameState.Shield> shields,
			List<GameState.Whiteout> whiteouts, List<String> sabotaged, List<StockView> stock,
			List<CompletedTask> completedTasks, List<PublicShip> fleet, List<ShotView> shotsReceived) {
	}

	public record StockView(Shop.Item item, int left) {
	}

	/**
	 * {@code bullets} is what the team got to keep (2 with double down); {@code plundered} what the enemy took;
	 * {@code lost} what didn't fit under the bullet cap.
	 */
	public record CompletedTask(String task, String name, String by, Instant at, int bullets, int plundered,
			int lost) {
	}

	/**
	 * Afloat or sunk, nothing in between: {@code cells} and {@code rotation} appear only once the ship is sunk.
	 * {@code shape} is the footprint at rotation 0, the same for every team.
	 */
	public record PublicShip(String key, String name, int length, String image, List<String> shape, boolean sunk,
			List<Coord> cells, Integer rotation, Instant sunkAt) {
	}

	public record ShotView(Coord coord, Shot.Result result, String ship, Instant at, long seed) {
	}

	public static StateView state(GameState s, Rules r, long seq) {
		return state(s, r, seq, Instant.now());
	}

	/** {@code now} decides which shields are still up. */
	public static StateView state(GameState s, Rules r, long seq, Instant now) {
		List<PublicTeam> teams = s.teams().stream().map(t -> publicTeam(s, r, t, now)).toList();
		return new StateView(seq, s.phase(), s.startedAt(), r.endsAt(), s.finishedAt(), s.winner(),
				s.finishReason(), s.bulletCap(), teams, s.ledger());
	}

	private static List<StockView> stock(GameState s, Rules r, Team t) {
		if (s.startedAt() == null) {
			return List.of();
		}
		return r.shop().items().entrySet().stream()
				.map(e -> new StockView(e.getKey(),
						Shop.left(e.getValue(), t.bought(e.getKey()).size())))
				.toList();
	}

	private static PublicTeam publicTeam(GameState s, Rules r, Team t, Instant now) {
		List<String> members = t.members().stream().map(GameState.Member::name).toList();
		List<CompletedTask> done = t.tasks().entrySet().stream()
				.filter(e -> e.getValue().completions() > 0 && r.tasks().containsKey(e.getKey()))
				.map(e -> new CompletedTask(e.getKey(), r.tasks().get(e.getKey()).name(), e.getValue().completedBy(),
						e.getValue().completedAt(), e.getValue().bullets(), e.getValue().plundered(),
						e.getValue().lost()))
				.sorted(Comparator.comparing(CompletedTask::at))
				.toList();
		Map<String, PlacedShip> placed = t.ships();
		List<PublicShip> fleet = fleet(r, t).stream().map(spec -> {
			PlacedShip p = placed.get(spec.key());
			boolean sunk = p != null && p.sunk();
			return new PublicShip(spec.key(), spec.name(), spec.length(), spec.image(), spec.shape(), sunk,
					sunk ? p.cells() : null, sunk ? p.rotation() : null, sunk ? p.sunkAt() : null);
		}).toList();
		List<ShotView> received = s.teams().size() < 2 ? List.of() : shots(s.enemyOf(t).shots(), t.revealedDecoys());
		boolean running = s.phase() == GameState.Phase.RUNNING;
		List<GameState.Shield> shields = running ? t.shields(now) : List.of();
		List<GameState.Whiteout> whiteouts = running ? t.whiteouts(now) : List.of();
		return new PublicTeam(t.id(), t.name(), members, t.bullets(), t.bulletsEarned(), t.gold(), t.frozenShots(),
				t.snowBlind(), t.plundered(),
				t.doubleDown(), t.lifeboats(), shields, whiteouts,
				r.tasks().keySet().stream().filter(t.sabotaged()::contains).toList(), stock(s, r, t), done, fleet,
				received);
	}

	/**
	 * Shots into the waters of a team whose revealed decoys are {@code revealed}. A decoy hit shows as a plain hit
	 * until it is revealed.
	 */
	private static List<ShotView> shots(List<Shot> shots, Set<Coord> revealed) {
		return shots.stream().map(x -> {
			Shot.Result shown = x.result() == Shot.Result.DECOY && !revealed.contains(x.coord())
					? Shot.Result.HIT
					: x.result();
			return new ShotView(x.coord(), shown, x.ship(), x.at(), x.seed());
		}).toList();
	}

	// GET /team/me

	/** {@code decoys} are private: only this team learns where its decoys sit until one is hit and revealed. */
	public record MeView(long seq, int team, String name, GameState.Phase phase, boolean canPlaceShips,
			boolean canFire, int bullets, int bulletsEarned, int gold, List<OwnShip> ships, List<DecoyView> decoys,
			List<ShotView> shotsFired, List<TaskView> tasks) {
	}

	/** One of the team's own decoys: {@code hit} once the enemy fired at it, {@code revealed} once everyone knows. */
	public record DecoyView(Coord coord, boolean hit, boolean revealed) {
	}

	/**
	 * A ship of the caller's own fleet. {@code shape} is its footprint at rotation 0 (see {@link Rules.ShipSpec}).
	 * {@code at}, {@code rotation} and {@code cells} are null until placed.
	 */
	public record OwnShip(String key, String name, int length, String image, List<String> shape, Coord at,
			Integer rotation, List<Coord> cells, List<Coord> hits, boolean sunk) {
	}

	/**
	 * One task with the team's progress. {@code counts} is progress per key (item, boss, or part of a compound
	 * task), so the site can show what is still missing. {@code riddles} are a cryptic clue task's riddles, apart from
	 * the description's steps; empty for other tasks. {@code category} groups the list on the site, or
	 * is null. {@code sabotaged} says the enemy doubled it: {@code target} and the parts' {@code need} are already
	 * doubled, while the description still names the usual counts.
	 */
	public record TaskView(String id, String name, String description, List<String> riddles, String icon,
			String category, List<String> tags, int target, int done, Map<String, Integer> counts, List<TaskPart> parts,
			List<TaskCredit> crew, boolean completed, String completedBy, Instant completedAt, boolean sabotaged) {
	}

	/**
	 * What one member added to a task. {@code counts} is keyed by the finest thing each drop matched: the item, even
	 * inside a compound task's part, else the boss, pet or key it counted under ("value" for any drop worth X).
	 * {@code total} sums them. Members come most first. {@code share} is how much of the task the member's drops did,
	 * from 0 to 1, with every part weighing the same (see {@link Challenge#share}).
	 */
	public record TaskCredit(String name, int total, Map<String, Integer> counts, double share) {
	}

	/**
	 * One thing that moves a task: an item, a boss, a pet and so on. {@code sources} is null when any source counts.
	 * Lets the site show everything that would count, not just what has dropped so far. {@code need} is how many of
	 * this part the task wants on its own (each of the three shards), or null when any mix counts towards the
	 * task's target (any five Demonic gorilla uniques, repeats included). {@code icon} and {@code items} are set only on
	 * the parts of compound and alternatives tasks: a picture for the part, and the items (and pets) it takes, when it
	 * takes items. The site finds item and pet images by name.
	 */
	public record TaskPart(String name, String kind, List<String> sources, int count, Integer need, String icon,
			List<String> items) {
	}

	/** The configured fleet, plus the lifeboat once one has launched. */
	private static List<Rules.ShipSpec> fleet(Rules r, Team t) {
		if (!t.ships().containsKey(Rules.LIFEBOAT.key())) {
			return r.fleet();
		}
		List<Rules.ShipSpec> out = new ArrayList<>(r.fleet());
		out.add(Rules.LIFEBOAT);
		return out;
	}

	/** The team's whole fleet, placed or not, in fleet order. */
	public static List<OwnShip> ownShips(Rules r, Team t) {
		Map<String, PlacedShip> placed = t.ships();
		return fleet(r, t).stream().map(spec -> {
			PlacedShip p = placed.get(spec.key());
			return p == null
					? new OwnShip(spec.key(), spec.name(), spec.length(), spec.image(), spec.shape(), null, null, null,
							List.of(), false)
					: new OwnShip(spec.key(), spec.name(), spec.length(), spec.image(), spec.shape(), p.at(),
							p.rotation(), p.cells(), p.cells().stream().filter(p.hits()::contains).toList(), p.sunk());
		}).toList();
	}

	/** The team's tasks with their progress, in config order: before the start, only the preview's. */
	public static List<TaskView> tasks(GameState s, Rules r, Team t) {
		boolean preview = secretUntilStart(s);
		Map<String, TaskProgress> progress = t.tasks();
		return r.tasks().values().stream()
				.filter(c -> !preview || !c.secret())
				.map(c -> task(t.task(c).forPlayers(), progress.get(c.id()), t.sabotaged().contains(c.id())))
				.toList();
	}

	public static MeView me(GameState s, Rules r, Team t, long seq) {
		List<OwnShip> ships = ownShips(r, t);
		List<TaskView> tasks = tasks(s, r, t);
		boolean setup = s.phase() == GameState.Phase.SETUP;
		boolean running = s.phase() == GameState.Phase.RUNNING;
		boolean paired = s.teams().size() == 2;
		List<DecoyView> decoys = decoys(s, t);
		List<ShotView> fired = paired ? shots(t.shots(), s.enemyOf(t).revealedDecoys()) : List.of();
		return new MeView(seq, t.id(), t.name(), s.phase(), setup, running && t.bullets() > 0, t.bullets(),
				t.bulletsEarned(), t.gold(), ships, decoys, fired, tasks);
	}

	/** The team's decoys, in board order. Only for the team itself and the admin. */
	private static List<DecoyView> decoys(GameState s, Team t) {
		Set<Coord> enemyFiredAt = s.teams().size() == 2
				? s.enemyOf(t).shots().stream().map(Shot::coord).collect(Collectors.toSet())
				: Set.of();
		return t.decoys().stream()
				.sorted(Comparator.comparing(Coord::row).thenComparing(Coord::col))
				.map(d -> new DecoyView(d, enemyFiredAt.contains(d), t.revealedDecoys().contains(d)))
				.toList();
	}

	private static TaskView task(Challenge c, TaskProgress p, boolean sabotaged) {
		Map<String, Integer> counts = p != null ? p.counts() : blankCounts(c);
		return new TaskView(c.id(), c.name(), c.description(), c.riddles(), c.icon(), c.category(), c.tags(),
				c.target(), p == null ? 0 : p.done(),
				counts, parts(c.criterion(), c.goal(), counts), crew(c, p), p != null && p.completions() > 0,
				p == null ? null : p.completedBy(), p == null ? null : p.completedAt(), sabotaged);
	}

	/** Who added what, most first; ties keep the order they first helped. */
	private static List<TaskCredit> crew(Challenge c, TaskProgress p) {
		if (p == null) {
			return List.of();
		}
		Map<String, Map<String, Double>> gains = p.gains();
		Map<String, Integer> counts = p.counts();
		return p.crew().entrySet().stream()
				.map(e -> new TaskCredit(e.getKey(), e.getValue().values().stream().mapToInt(Integer::intValue).sum(),
						e.getValue(), share(c.share(gains.getOrDefault(e.getKey(), Map.of()), counts))))
				.sorted(Comparator.comparingInt(TaskCredit::total).reversed())
				.toList();
	}

	/** Rounded, so the sums of doubles don't send 0.30000000000000004 over the wire. */
	private static double share(double s) {
		return Math.round(s * 10000) / 10000.0;
	}

	static List<TaskPart> parts(Criterion criterion, Goal goal, Map<String, Integer> counts) {
		Integer need = goal instanceof Goal.Each(var n) ? n : null;
		return switch (criterion) {
			case Criterion.Loot(LootFilter.Items(var items), var pets) -> Stream.concat(
					items.stream().map(i -> new TaskPart(i.name(), "item", i.sources().names(),
							counts.getOrDefault(i.name(), 0), need, null, null)),
					named(pets, "pet", counts, need).stream())
					.toList();
			case Criterion.Clue(var tier, ClueFilter.Items(var items)) -> named(items, "item", counts, need);
			case Criterion.KillCount(var bosses) -> named(bosses, "boss", counts, need);
			case Criterion.Slayer(var tasks) -> named(tasks, "monster", counts, need);
			case Criterion.Pet(var pets) -> named(pets, "pet", counts, need);
			case Criterion.CombatAchievement(var tasks) ->
				named(tasks.stream().map(Criterion.CaTask::name).toList(), "combat_achievement", counts, need);
			// A compound task's parts each carry their own count.
			case Criterion.All(var parts) -> parts.stream()
					.map(p -> new TaskPart(p.name(), "part", null, counts.getOrDefault(p.name(), 0), p.n(), p.icon(),
							partItems(p.criterion())))
					.toList();
			// Alternatives: any one of these finishes the task.
			case Criterion.Any(var parts) -> parts.stream()
					.map(p -> new TaskPart(p.name(), "option", null, counts.getOrDefault(p.name(), 0), p.n(), p.icon(),
							partItems(p.criterion())))
					.toList();
			// Open-ended (any drop worth X, a timed kill): nothing to list.
			default -> List.of();
		};
	}

	// What a compound part takes, when it's a list of items (and pets) the site can picture.
	private static List<String> partItems(Criterion criterion) {
		return criterion instanceof Criterion.Loot(LootFilter.Items(var items), var pets)
				? Stream.concat(items.stream().map(ItemReq::name), pets.stream()).toList()
				: null;
	}

	private static List<TaskPart> named(List<String> names, String kind, Map<String, Integer> counts,
			Integer need) {
		return names.stream().map(n -> new TaskPart(n, kind, null, counts.getOrDefault(n, 0), need, null, null))
				.toList();
	}

	private static Map<String, Integer> blankCounts(Challenge c) {
		return c.startKeys().stream().collect(Collectors.toMap(k -> k, k -> 0, (a, b) -> a,
				LinkedHashMap::new));
	}

	// GET /feed

	/**
	 * One Dink event. {@code member} is the roster name behind {@code rsn} (null if the account has since been
	 * removed); {@code counted} is true when it moved a task.
	 */
	public record ActivityItem(long id, Instant at, int team, String rsn, String member, Observation observation,
			boolean counted) {
	}

	public static ActivityItem activity(GameState s, Store.ObservationRow row) {
		Observation obs = Journal.read(row.observation(), Observation.class);
		// Where a casket was opened answers a cryptic clue, so it never leaves the server.
		if (obs instanceof Observation.Clue c) {
			obs = new Observation.Clue(c.tier(), c.items(), null);
		}
		String member = s.memberOf(row.rsn()).map(GameState.Member::name).orElse(null);
		return new ActivityItem(row.id(), row.at(), row.team(), row.rsn(), member, obs,
				"progress".equals(row.verdict()));
	}

	// GET /admin/overview

	/** {@code tasks} is the whole task list, for the manual completion form. */
	public record AdminView(long seq, StateView state, List<TaskRef> tasks, List<AdminTeam> teams,
			List<AdminMember> unknownAccounts, List<JournalEntry> journal) {
	}

	public record TaskRef(String id, String name) {
	}

	/**
	 * {@code completedTasks} holds task ids. {@code ships} and {@code decoys} are the whole fleet, as the team itself
	 * sees it.
	 */
	public record AdminTeam(int id, String name, List<AdminMember> members, List<OwnShip> ships,
			List<DecoyView> decoys, int bullets, int bulletsEarned, List<String> completedTasks) {
	}

	/** In {@code unknownAccounts}, {@code name} is empty: Dink posted for an RSN nobody registered. */
	public record AdminMember(String name, List<String> accounts, Instant lastDinkPost, long dinkPosts) {
	}

	/** {@code command} is the journaled JSON, for picking an entry to revert. */
	public record JournalEntry(long seq, Instant at, String command) {
	}

	public static AdminTeam adminTeam(GameState s, Rules r, Team t, Map<String, DinkAccount> dink) {
		List<AdminMember> members = t.members().stream().map(m -> {
			var posts = m.accounts().stream().map(a -> dink.get(Names.norm(a)))
					.filter(Objects::nonNull).toList();
			Instant last = posts.stream().map(DinkAccount::lastPost)
					.max(Comparator.naturalOrder()).orElse(null);
			long count = posts.stream().mapToLong(DinkAccount::posts).sum();
			return new AdminMember(m.name(), m.accounts(), last, count);
		}).toList();
		List<String> completed = t.tasks().entrySet().stream()
				.filter(e -> e.getValue().completions() > 0)
				.map(Map.Entry::getKey)
				.sorted()
				.toList();
		return new AdminTeam(t.id(), t.name(), members, ownShips(r, t), decoys(s, t), t.bullets(),
				t.bulletsEarned(), completed);
	}
}
