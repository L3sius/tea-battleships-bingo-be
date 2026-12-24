package com.teaclan.battleships.game;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.function.BiPredicate;
import java.util.stream.Collectors;

import com.teaclan.battleships.challenge.Challenge;
import com.teaclan.battleships.dink.Matcher;
import com.teaclan.battleships.dink.Names;
import com.teaclan.battleships.game.GameState.Entry;
import com.teaclan.battleships.game.GameState.Member;
import com.teaclan.battleships.game.GameState.Phase;
import com.teaclan.battleships.game.GameState.PlacedShip;
import com.teaclan.battleships.game.GameState.Shot;
import com.teaclan.battleships.game.GameState.Team;
import com.teaclan.battleships.game.GameState.TaskProgress;

/**
 * The game rules: applies one command to the state and returns what changed. Pure apart from mutating the state it is
 * given, so replaying the journal rebuilds the same game. Every handler checks before it changes anything, so a
 * rejected command leaves the state untouched.
 */
public final class Game {
	public static final int TEAMS = 2;
	/** What an admin adds to an open-ended task counts under, since there is no item or boss to name. */
	static final String ADMIN_KEY = "admin";

	private final GameState s;
	private final Rules rules;
	private final Instant now;
	private final List<Event> events = new ArrayList<>();
	/** The purchase being handled is an admin's gift. */
	private boolean free;

	private Game(GameState s, Rules rules, Instant now) {
		this.s = s;
		this.rules = rules;
		this.now = now;
	}

	/** Applies {@code cmd}; an empty list means nothing changed and nothing needs journaling. */
	public static List<Event> handle(GameState s, Rules rules, Command cmd, Instant now) {
		Game g = new Game(s, rules, now);
		g.run(cmd);
		return List.copyOf(g.events);
	}

	private void run(Command cmd) {
		switch (cmd) {
			case Command.CreateTeam c -> createTeam(c);
			case Command.RenameTeam c -> renameTeam(c);
			case Command.SetTeamCode c -> setTeamCode(c);
			case Command.AddMember c -> addMember(c);
			case Command.RemoveMember c -> removeMember(c);
			case Command.RenameMember c -> renameMember(c);
			case Command.AddAccount c -> addAccount(c);
			case Command.RemoveAccount c -> removeAccount(c);
			case Command.PlaceShip c -> placeShip(c);
			case Command.RemoveShip c -> removeShip(c);
			case Command.StartGame c -> startGame();
			case Command.EndGame c -> endGame();
			case Command.CompleteTask c -> completeTask(c);
			case Command.AddProgress c -> addProgress(c);
			case Command.Fire c -> fire(c);
			case Command.Observe c -> observe(c);
			case Command.Tick c -> tick();
			case Command.Buy c -> buy(c);
			case Command.AdjustGold c -> adjustGold(c);
			case Command.ResetShop c -> resetShop(c);
			case Command.SetBulletCap c -> setBulletCap(c);
		}
	}

	// Rosters

	private void createTeam(Command.CreateTeam c) {
		requirePhase(Phase.SETUP, "teams can only be added before the start");
		if (s.teams.size() >= TEAMS) {
			throw new Rejected("the game already has " + TEAMS + " teams");
		}
		String name = requireName(c.name(), "team name");
		if (s.teams.stream().anyMatch(t -> Names.same(t.name, name))) {
			throw new Rejected("a team called " + name + " exists");
		}
		requireFreshCode(c.codeHash());
		Team t = new Team(s.teams.size(), name, c.codeHash());
		s.teams.add(t);
		events.add(new Event.RosterChanged(t.id));
	}

	private void renameTeam(Command.RenameTeam c) {
		Team t = team(c.team());
		String name = requireName(c.name(), "team name");
		if (s.teams.stream().anyMatch(o -> o != t && Names.same(o.name, name))) {
			throw new Rejected("a team called " + name + " exists");
		}
		t.name = name;
		events.add(new Event.RosterChanged(t.id));
	}

	private void setTeamCode(Command.SetTeamCode c) {
		Team t = team(c.team());
		requireFreshCode(c.codeHash());
		t.codeHash = c.codeHash();
		events.add(new Event.TeamUpdated(t.id));
	}

	private void addMember(Command.AddMember c) {
		Team t = team(c.team());
		String name = requireName(c.name(), "member name");
		if (s.teams.stream().flatMap(o -> o.members.stream()).anyMatch(m -> Names.same(m.name, name))) {
			throw new Rejected(name + " is already on a team");
		}
		t.members.add(new Member(t.id, name));
		events.add(new Event.RosterChanged(t.id));
	}

	private void removeMember(Command.RemoveMember c) {
		Team t = team(c.team());
		Member m = member(t, c.name());
		t.members.remove(m);
		events.add(new Event.RosterChanged(t.id));
	}

	private void renameMember(Command.RenameMember c) {
		Team t = team(c.team());
		Member m = member(t, c.member());
		String name = requireName(c.name(), "member name");
		if (s.teams.stream().flatMap(o -> o.members.stream()).anyMatch(o -> o != m && Names.same(o.name, name))) {
			throw new Rejected(name + " is already on a team");
		}
		if (m.name.equals(name)) {
			return;
		}
		// Credit is kept under the roster name, so it has to move too or the member's stats would split in two.
		t.tasks.values().forEach(p -> p.renameMember(m.name, name));
		m.name = name;
		// An account that only differs in capitals takes the new spelling; others are real RSNs and stay.
		m.accounts.replaceAll(a -> Names.same(a, name) ? name : a);
		events.add(new Event.RosterChanged(t.id));
	}

	private void addAccount(Command.AddAccount c) {
		Team t = team(c.team());
		Member m = member(t, c.member());
		String rsn = requireName(c.rsn(), "RSN");
		// Checked across every team: Tweetea accepted another team's alt, and the first team got every drop.
		s.memberOf(rsn).ifPresent(other -> {
			throw new Rejected(rsn + " already belongs to " + other.name);
		});
		m.accounts.add(rsn);
		events.add(new Event.RosterChanged(t.id));
	}

	private void removeAccount(Command.RemoveAccount c) {
		Team t = team(c.team());
		Member m = t.members.stream()
				.filter(x -> x.accounts.stream().anyMatch(a -> Names.same(a, c.rsn())))
				.findFirst()
				.orElseThrow(() -> new Rejected(c.rsn() + " is not on this team"));
		m.accounts.removeIf(a -> Names.same(a, c.rsn()));
		events.add(new Event.RosterChanged(t.id));
	}

	// Fleets

	private void placeShip(Command.PlaceShip c) {
		requirePhase(Phase.SETUP, "ships can only be moved before the start");
		Team t = team(c.team());
		Rules.ShipSpec spec = rules.ship(c.ship());
		if (spec == null) {
			throw new Rejected("unknown ship " + c.ship());
		}
		if (c.at() == null) {
			throw new Rejected("a ship needs a cell to go at");
		}
		if (!Rules.ShipSpec.ROTATIONS.contains(c.rotation())) {
			throw new Rejected("a ship turns by 0, 90, 180 or 270 degrees");
		}
		List<Coord> cells = spec.cells(c.at(), c.rotation());
		for (Coord cell : cells) {
			if (!rules.board().contains(cell)) {
				throw new Rejected(spec.name() + " would leave the board at " + cell);
			}
		}
		// Ships may touch, but not overlap. The ship being moved does not block itself.
		for (PlacedShip other : t.ships.values()) {
			if (!other.key.equals(spec.key()) && other.cells.stream().anyMatch(cells::contains)) {
				throw new Rejected(spec.name() + " would overlap " + rules.ship(other.key).name());
			}
		}
		t.ships.put(spec.key(), new PlacedShip(spec.key(), c.at(), c.rotation(), cells));
		events.add(new Event.TeamUpdated(t.id));
	}

	private void removeShip(Command.RemoveShip c) {
		requirePhase(Phase.SETUP, "ships can only be moved before the start");
		Team t = team(c.team());
		if (t.ships.remove(c.ship()) == null) {
			throw new Rejected(c.ship() + " is not placed");
		}
		events.add(new Event.TeamUpdated(t.id));
	}

	// Game flow

	private void startGame() {
		requirePhase(Phase.SETUP, "the game has already started");
		if (s.teams.size() != TEAMS) {
			throw new Rejected("the game needs " + TEAMS + " teams");
		}
		for (Team t : s.teams) {
			List<String> missing = rules.fleet().stream()
					.map(Rules.ShipSpec::key)
					.filter(k -> !t.ships.containsKey(k))
					.toList();
			if (!missing.isEmpty()) {
				throw new Rejected(t.name + " has not placed " + String.join(", ", missing));
			}
		}
		s.phase = Phase.RUNNING;
		s.startedAt = now;
		for (Team t : s.teams) {
			t.gold = shop().startingGold();
		}
		events.add(new Event.GameStarted(now));
	}

	private void endGame() {
		requirePhase(Phase.RUNNING, "the game is not running");
		finishOnScore("ended_by_admin");
	}

	private void tick() {
		if (s.phase != Phase.RUNNING) {
			return;
		}
		Duration delay = Duration.ofHours(decoyHours());
		revealDecoys((owner, shot) -> !now.isBefore(shot.at().plus(delay)));
		if (rules.endsAt() != null && !now.isBefore(rules.endsAt())) {
			finishOnScore("time_up");
		}
	}

	/** Most ships sunk wins, then most cells hit, then whoever reached that score first. */
	private void finishOnScore(String reason) {
		Comparator<Team> score = Comparator.<Team>comparingInt(t -> t.shipsSunk(s))
				.thenComparingInt(Team::cellsHit)
				.thenComparing(this::lastScoringShot, Comparator.reverseOrder());
		Team a = s.teams.get(0);
		Team b = s.teams.get(1);
		int order = score.compare(a, b);
		finish(order == 0 ? null : (order > 0 ? a : b).id, reason);
	}

	/** When the team's score last went up; a team that never scored counts as latest. */
	private Instant lastScoringShot(Team t) {
		return t.shots.stream()
				.filter(x -> x.result().scores())
				.map(Shot::at)
				.max(Comparator.naturalOrder())
				.orElse(Instant.MAX);
	}

	private void finish(Integer winner, String reason) {
		// Nothing is left to bluff about.
		revealDecoys((owner, shot) -> true);
		s.phase = Phase.FINISHED;
		s.finishedAt = now;
		s.winner = winner;
		s.finishReason = reason;
		events.add(new Event.GameFinished(winner, reason, now));
	}

	// Tasks and bullets

	private void observe(Command.Observe c) {
		requirePhase(Phase.RUNNING, "the game is not running");
		Member m = s.memberOf(c.rsn()).orElseThrow(() -> new Rejected(c.rsn() + " is not on a team"));
		Team t = s.teams.get(m.team);
		// Each kill, casket and item stack counts towards one open task, as in Battleships v1: the most specific
		// one, then the one closest to done, then the first in the pool. A Twisted bow goes to "Dex, buckler, Dinh's,
		// maul or tbow" before "CoX unique", so the broad task waits for the next purple. A whited-out task isn't
		// open: the unit goes to the best task outside the whiteout, or to none.
		// The team's own versions of the tasks, sabotaged ones doubled. Built once: candidates compare by identity.
		List<Challenge> pool = rules.tasks().values().stream().map(t::task).toList();
		Map<Integer, Candidate> winners = new HashMap<>();
		int order = 0;
		for (Challenge task : pool) {
			order++;
			TaskProgress p = t.tasks.get(task.id());
			if ((p != null && p.completions > 0) || t.whitedOut(task.category(), now)) {
				continue;
			}
			Map<String, Integer> counts = p == null ? Map.of() : p.counts;
			double along = task.progress(counts);
			for (Matcher.Claim claim : Matcher.claims(task.criterion(), c.observation())) {
				// A full key or part would only swallow the unit.
				if (!task.wants(claim.contribution().key(), counts)) {
					continue;
				}
				winners.merge(claim.unit(), new Candidate(task, claim.tier(), claim.breadth(), along, order),
						(a, b) -> Candidate.BEST.compare(a, b) <= 0 ? a : b);
			}
		}
		if (winners.isEmpty()) {
			return;
		}
		// Each winning task takes everything it claimed from the units it won, in pool order.
		for (Challenge task : pool) {
			List<Matcher.Contribution> found = Matcher.claims(task.criterion(), c.observation()).stream()
					.filter(cl -> winners.containsKey(cl.unit()) && winners.get(cl.unit()).task() == task)
					.map(Matcher.Claim::contribution)
					.toList();
			if (found.isEmpty()) {
				continue;
			}
			TaskProgress p = progress(t, task);
			int before = p.done;
			Map<String, Integer> was = Map.copyOf(p.counts);
			Matcher.addInto(p.counts, found);
			found.forEach(f -> p.credit(m.name, f.item(), f.amount()));
			p.gain(m.name, task.gains(was, p.counts));
			p.done = task.done(p.counts);
			// What the drop did for the task: steps of its target, or the raw amount when the target counts
			// something finer (a mole claw towards 777) or the drop only filled part of a step.
			int amount = p.done > before ? p.done - before
					: found.stream().mapToInt(Matcher.Contribution::amount).sum();
			m.credits.addFirst(new GameState.Credit(task.id(), task.name(), amount, now));
			while (m.credits.size() > GameState.CREDITS_KEPT) {
				m.credits.removeLast();
			}
			if (p.done >= task.target()) {
				complete(t, task, p, m.name);
			}
		}
		events.add(new Event.TeamUpdated(t.id));
	}

	/** A task that could take one unit of an observation; see {@link Matcher.Claim} for tier and breadth. */
	private record Candidate(Challenge task, int tier, int breadth, double along, int order) {
		static final Comparator<Candidate> BEST = Comparator.comparingInt(Candidate::tier)
				.thenComparingInt(Candidate::breadth)
				.thenComparing(Comparator.comparingDouble(Candidate::along).reversed())
				.thenComparingInt(Candidate::order);
	}

	private void completeTask(Command.CompleteTask c) {
		requirePhase(Phase.RUNNING, "tasks only count while the game runs");
		Team t = team(c.team());
		Challenge task = rules.tasks().get(c.task());
		if (task == null) {
			throw new Rejected("unknown task " + c.task());
		}
		TaskProgress existing = t.tasks.get(task.id());
		if (existing != null && existing.completions > 0) {
			throw new Rejected(t.name + " has already completed " + task.name());
		}
		// The roster's spelling, so the credit matches the member however the name was typed.
		String by = c.member() == null || c.member().isBlank() ? null : member(t, c.member()).name;
		TaskProgress p = progress(t, task);
		p.done = t.task(task).target();
		complete(t, task, p, by);
		events.add(new Event.TeamUpdated(t.id));
	}

	private void addProgress(Command.AddProgress c) {
		requirePhase(Phase.RUNNING, "tasks only count while the game runs");
		Team t = team(c.team());
		Challenge base = rules.tasks().get(c.task());
		if (base == null) {
			throw new Rejected("unknown task " + c.task());
		}
		if (c.amount() < 1) {
			throw new Rejected("add at least 1");
		}
		TaskProgress existing = t.tasks.get(base.id());
		if (existing != null && existing.completions > 0) {
			throw new Rejected(t.name + " has already completed " + base.name());
		}
		// The team's own version, so a sabotaged task needs its doubled target.
		Challenge task = t.task(base);
		List<String> keys = task.criterion().keys();
		String key;
		if (keys == null) {
			// Open-ended (any drop worth X, a timed kill): every unit counts the same, whatever its key.
			key = ADMIN_KEY;
		} else {
			// The task's own spelling, so the count lands where its drops would.
			key = keys.stream().filter(k -> c.key() != null && Names.same(k, c.key())).findFirst()
					.orElseThrow(() -> new Rejected(base.name() + " has nothing called " + c.key()));
		}
		TaskProgress p = progress(t, task);
		if (!task.wants(key, p.counts)) {
			throw new Rejected(key + " already has all " + base.name() + " needs");
		}
		String by = c.member() == null || c.member().isBlank() ? null : member(t, c.member()).name;
		Map<String, Integer> was = Map.copyOf(p.counts);
		p.counts.merge(key, c.amount(), Integer::sum);
		if (by != null) {
			p.credit(by, key, c.amount());
			p.gain(by, task.gains(was, p.counts));
		}
		p.done = task.done(p.counts);
		if (p.done >= task.target()) {
			complete(t, task, p, by);
		}
		events.add(new Event.TeamUpdated(t.id));
	}

	private void complete(Team t, Challenge task, TaskProgress p, String by) {
		p.completions++;
		p.completedAt = now;
		p.completedBy = by;
		t.bulletsEarned++;
		events.add(new Event.TaskCompleted(t.id, task.id(), task.name(), by, now));
		long seed = task.id().hashCode() & 0x7fffffff;
		int earned = 1;
		if (t.doubleDown > 0) {
			t.doubleDown--;
			earned++;
			log(new Entry("double_down", t.id, now, Shop.Item.DOUBLE_DOWN, null, null, null, null, null, null, null,
					seed));
		}
		// A plunder waits for the bullet, so nobody has to race to buy it the moment a task lands. It takes one
		// bullet per plunder; a doubled task keeps the other. While the thief is at the bullet cap it keeps waiting:
		// otherwise the enemy could finish a task just then and waste it.
		while (t.plundered > 0 && earned > 0 && room(s.enemyOf(t)) > 0) {
			t.plundered--;
			earned--;
			p.plundered++;
			Team thief = s.enemyOf(t);
			thief.bullets++;
			log(new Entry("plundered", thief.id, now, Shop.Item.PLUNDER, null, null, null, null, null, null, null,
					seed));
			events.add(new Event.TeamUpdated(thief.id));
		}
		int kept = Math.min(earned, room(t));
		t.bullets += kept;
		p.bullets = kept;
		p.lost = earned - kept;
	}

	/** How many more bullets {@code t} can hold. A team over the cap when it came in keeps what it has. */
	private int room(Team t) {
		return s.bulletCap == null ? Integer.MAX_VALUE : Math.max(0, s.bulletCap - t.bullets);
	}

	private void setBulletCap(Command.SetBulletCap c) {
		if (c.cap() != null && c.cap() < 1) {
			throw new Rejected("the bullet cap must be at least 1");
		}
		if (Objects.equals(c.cap(), s.bulletCap)) {
			return;
		}
		s.bulletCap = c.cap();
		events.add(new Event.RulesChanged());
	}

	private static TaskProgress progress(Team t, Challenge task) {
		return t.tasks.computeIfAbsent(task.id(), id -> {
			TaskProgress p = new TaskProgress();
			task.startKeys().forEach(k -> p.counts.put(k, 0));
			return p;
		});
	}

	private void fire(Command.Fire c) {
		requirePhase(Phase.RUNNING, "the game is not running");
		Team t = team(c.team());
		if (t.bullets < 1) {
			throw new Rejected("no bullets left: complete a task to earn one");
		}
		if (c.coord() == null || !rules.board().contains(c.coord())) {
			throw new Rejected("that cell is not on the board");
		}
		if (firedAt(t, c.coord())) {
			throw new Rejected("already fired at " + c.coord());
		}
		Team enemy = s.enemyOf(t);
		if (enemy.shielded(c.coord(), now)) {
			throw new Rejected(c.coord() + " is shielded until " + clock(shieldEnd(enemy, c.coord())));
		}
		t.bullets--;
		SplittableRandom rng = new SplittableRandom(c.seed());
		if (t.frozenShots > 0) {
			t.frozenShots--;
			Shop.Stock powder = shop().stock(Shop.Item.FROZEN_POWDER);
			double chance = powder == null ? 0 : powder.chance();
			if (rng.nextDouble() < chance) {
				log(new Entry("misfire", t.id, now, Shop.Item.FROZEN_POWDER, c.coord(), null, null, null, null, null,
						null, c.seed()));
				events.add(new Event.TeamUpdated(t.id));
				return;
			}
		}
		// Snow blindness waits for a shot that goes off, so a misfire above doesn't use it up. The shot lands on any
		// cell it could legally have been aimed at, the aimed one included. Decoys aren't left out: that would tell
		// the shooter where they aren't.
		Coord target = c.coord();
		if (t.snowBlind > 0) {
			t.snowBlind--;
			List<Coord> open = rules.board().cells().stream()
					.filter(x -> !firedAt(t, x) && !enemy.shielded(x, now))
					.toList();
			target = open.get(rng.nextInt(open.size()));
			log(new Entry("snow_blind", t.id, now, Shop.Item.SNOW_BLIND, c.coord(), List.of(target), null, null, null,
					null, null, c.seed()));
		}
		resolveShot(t, enemy, target, c.seed(), rng);
	}

	/**
	 * Lands one shot that is already paid for: marks the hit, pays out finds and sinkings, and ends the game if that
	 * was the last ship. A decoy hit looks like any other hit to everyone but its owner.
	 */
	private void resolveShot(Team t, Team enemy, Coord coord, long seed, SplittableRandom rng) {
		PlacedShip struck = enemy.ships.values().stream()
				.filter(x -> x.cells.contains(coord))
				.findFirst()
				.orElse(null);
		Shot.Result result = Shot.Result.MISS;
		if (struck != null) {
			struck.hits.add(coord);
			result = Shot.Result.HIT;
			if (struck.hits.size() == struck.cells.size()) {
				struck.sunkAt = now;
				result = Shot.Result.SUNK;
			}
		} else if (enemy.decoys.contains(coord)) {
			result = Shot.Result.DECOY;
		}
		boolean sunk = result == Shot.Result.SUNK;
		Shot shot = new Shot(coord, result, sunk ? struck.key : null, now, seed);
		t.shots.add(shot);
		Shot.Result shown = result == Shot.Result.DECOY ? Shot.Result.HIT : result;
		events.add(new Event.ShotFired(t.id, enemy.id, coord, shown, shot.ship(),
				sunk ? struck.cells : null, seed, now));
		events.add(new Event.TeamUpdated(t.id));

		// Both rolls are always drawn, so whether there was a find never shifts the rolls after it.
		Shop.Find find = shown == Shot.Result.MISS ? shop().salvage().miss() : shop().salvage().hit();
		double roll = rng.nextDouble();
		int amount = rng.nextInt(find.min(), find.max() + 1);
		if (roll < find.chance() && amount > 0) {
			t.gold += amount;
			log(new Entry("salvage", t.id, now, null, coord, null, null, amount, shown != Shot.Result.MISS,
					null, null, seed));
		}
		if (sunk) {
			boolean lifeboat = struck.key.equals(Rules.LIFEBOAT.key());
			int payout = lifeboat ? 0 : shop().sinkPayout().getOrDefault(rules.ship(struck.key).name(), 0);
			if (payout > 0) {
				enemy.gold += payout;
				log(new Entry("sink_payout", enemy.id, now, null, null, null, null, payout, null, struck.key,
						null, seed));
				events.add(new Event.TeamUpdated(enemy.id));
			}
			if (!lifeboat && enemy.lifeboats > 0) {
				launchLifeboat(t, enemy, struck, seed, rng);
			}
			if (enemy.ships.values().stream().allMatch(PlacedShip::sunk)) {
				finish(t.id, "fleet_sunk");
			}
		}
		// A miss or a sinking can leave a decoy hit with nowhere a ship could be. The shooter can work that out, so
		// waiting out the clock would hide nothing.
		if (s.phase == Phase.RUNNING) {
			revealDecoys((owner, x) -> owner == enemy && cannotBeShip(enemy, x.coord()));
		}
	}

	/**
	 * Whether the enemy can already tell that a hit at {@code at} in {@code owner}'s waters is no ship, from what they
	 * see: no afloat ship fits through it on cells they haven't missed, wrecked or seen as a decoy. A one-cell ship sinks
	 * on its first hit, so only longer ships count, and a ship whose cells were all hit would have sunk.
	 */
	private boolean cannotBeShip(Team owner, Coord at) {
		Set<Coord> blocked = new HashSet<>(owner.revealedDecoys);
		owner.ships.values().stream().filter(PlacedShip::sunk).forEach(x -> blocked.addAll(x.cells));
		Set<Coord> hits = new HashSet<>();
		for (Shot x : s.enemyOf(owner).shots) {
			(x.result() == Shot.Result.MISS ? blocked : hits).add(x.coord());
		}
		hits.removeAll(blocked);
		Set<Integer> lengths = owner.ships.values().stream()
				.filter(x -> !x.sunk() && x.cells.size() > 1)
				.map(x -> x.cells.size())
				.collect(Collectors.toSet());
		int[][] directions = { { 1, 0 }, { 0, 1 } };
		for (int length : lengths) {
			for (int[] d : directions) {
				for (int back = 0; back < length; back++) {
					boolean fits = true;
					boolean open = false;
					for (int i = 0; i < length && fits; i++) {
						int col = at.col() + (i - back) * d[0];
						int row = at.row() + (i - back) * d[1];
						Coord x = new Coord(col, row);
						fits = col >= 0 && row >= 0 && rules.board().contains(x) && !blocked.contains(x);
						open |= !hits.contains(x);
					}
					if (fits && open) {
						return false;
					}
				}
			}
		}
		return true;
	}

	/**
	 * Puts {@code owner}'s waiting lifeboat on a random free cell within the shop's {@code size} of the wreck, or
	 * anywhere free when the wreck is boxed in. Free means water nobody has fired at, with no ship, decoy or shield.
	 */
	private void launchLifeboat(Team shooter, Team owner, PlacedShip wreck, long seed, SplittableRandom rng) {
		int reach = shop().stock(Shop.Item.LIFEBOAT) == null ? 0 : shop().stock(Shop.Item.LIFEBOAT).size();
		List<Coord> free = rules.board().cells().stream()
				.filter(x -> !firedAt(shooter, x) && !owner.decoys.contains(x) && !owner.shielded(x, now)
						&& owner.ships.values().stream().noneMatch(p -> p.cells.contains(x)))
				.toList();
		List<Coord> near = free.stream()
				.filter(x -> wreck.cells.stream().anyMatch(w -> Math.max(Math.abs(w.col() - x.col()),
						Math.abs(w.row() - x.row())) <= reach))
				.toList();
		List<Coord> pick = near.isEmpty() ? free : near;
		if (pick.isEmpty()) {
			// Nowhere left to row to: it waits for the next sinking.
			return;
		}
		Coord at = pick.get(rng.nextInt(pick.size()));
		owner.lifeboats--;
		owner.ships.put(Rules.LIFEBOAT.key(),
				new PlacedShip(Rules.LIFEBOAT.key(), at, 0, List.of(at)));
		log(new Entry("lifeboat", owner.id, now, Shop.Item.LIFEBOAT, null, null, null, null, null, wreck.key, null,
				seed));
		events.add(new Event.TeamUpdated(owner.id));
	}

	// Port Sarim

	private void buy(Command.Buy c) {
		requirePhase(Phase.RUNNING, "Port Sarim opens when the game starts");
		Team t = team(c.team());
		Shop.Item item = Shop.Item.of(c.item());
		Shop.Stock stock = item == null ? null : shop().stock(item);
		if (stock == null) {
			throw new Rejected("Port Sarim doesn't sell " + c.item());
		}
		free = c.free();
		if (!free && Shop.left(stock, t.bought(item).size()) < 1) {
			throw new Rejected("you've already bought every " + item.key().replace('_', ' ') + " Port Sarim had");
		}
		if (!free && t.gold < stock.price()) {
			throw new Rejected("not enough gold: it costs " + stock.price() + " and you have " + t.gold);
		}
		if (item.target() != Shop.Item.Target.NONE
				&& (c.target() == null || !rules.board().contains(c.target()))) {
			throw new Rejected("pick a cell on the board");
		}
		Team enemy = s.enemyOf(t);
		SplittableRandom rng = new SplittableRandom(c.seed());
		// Each case checks before it pays, so a refusal leaves the gold untouched.
		switch (item) {
			case SONAR -> {
				List<Coord> cells = square(c.target(), stock.size(), true);
				Set<Coord> ships = new HashSet<>();
				enemy.ships.values().forEach(x -> ships.addAll(x.cells));
				// An unrevealed decoy reads as a ship: that's what it's for.
				enemy.decoys.stream().filter(d -> !enemy.revealedDecoys.contains(d)).forEach(ships::add);
				int count = (int) cells.stream().filter(ships::contains).count();
				pay(t, item, stock);
				log(bought(t, item, stock, c.target(), cells, count, null, c.seed()));
			}
			case SHIELD -> {
				List<Coord> cells = square(c.target(), stock.size(), false);
				if (cells.size() < stock.size() * stock.size()) {
					throw new Rejected("the shield must fit inside your waters");
				}
				Instant until = now.plus(Duration.ofHours(stock.hours()));
				pay(t, item, stock);
				t.shields.add(new GameState.Shield(cells, until));
				log(bought(t, item, stock, null, cells, null, until, c.seed()));
			}
			case DECOY -> {
				Coord at = c.target();
				if (t.ships.values().stream().anyMatch(x -> x.cells.contains(at))) {
					throw new Rejected("a decoy can't sit on one of your ships");
				}
				if (firedAt(enemy, at)) {
					throw new Rejected(enemy.name + " has already fired at " + at);
				}
				if (t.decoys.contains(at)) {
					throw new Rejected("there is already a decoy at " + at);
				}
				pay(t, item, stock);
				t.decoys.add(at);
				// The log says a decoy was bought, never where.
				log(bought(t, item, stock, null, null, null, null, c.seed()));
			}
			case FROZEN_POWDER -> {
				pay(t, item, stock);
				enemy.frozenShots += stock.shots();
				log(bought(t, item, stock, null, null, null, null, c.seed()));
				events.add(new Event.TeamUpdated(enemy.id));
			}
			case SNOW_BLIND -> {
				pay(t, item, stock);
				enemy.snowBlind++;
				log(bought(t, item, stock, null, null, null, null, c.seed()));
				events.add(new Event.TeamUpdated(enemy.id));
			}
			case PLUNDER -> {
				pay(t, item, stock);
				enemy.plundered++;
				log(bought(t, item, stock, null, null, null, null, c.seed()));
				events.add(new Event.TeamUpdated(enemy.id));
			}
			case LIFEBOAT -> {
				// One lifeboat per team: there's only one lifeboat key on the board.
				if (t.lifeboats > 0 || t.ships.containsKey(Rules.LIFEBOAT.key())) {
					throw new Rejected(t.name + " already has a lifeboat");
				}
				if (t.ships.values().stream().allMatch(PlacedShip::sunk)) {
					throw new Rejected("there's no ship left to escape from");
				}
				pay(t, item, stock);
				t.lifeboats++;
				log(bought(t, item, stock, null, null, null, null, c.seed()));
			}
			case DOUBLE_DOWN -> {
				pay(t, item, stock);
				t.doubleDown++;
				log(bought(t, item, stock, null, null, null, null, c.seed()));
			}
			case WHITEOUT -> {
				String category = rules.tasks().values().stream()
						.map(Challenge::category)
						.filter(x -> x != null && c.category() != null && x.equalsIgnoreCase(c.category().trim()))
						.findFirst()
						.orElseThrow(() -> new Rejected("pick a task category to white out"));
				if (enemy.whitedOut(category, now)) {
					throw new Rejected(enemy.name + "'s " + category + " tasks are already whited out");
				}
				boolean open = rules.tasks().values().stream().anyMatch(x -> category.equals(x.category())
						&& (enemy.tasks.get(x.id()) == null || enemy.tasks.get(x.id()).completions == 0));
				if (!open) {
					throw new Rejected(enemy.name + " has no " + category + " tasks left to white out");
				}
				Instant until = now.plus(Duration.ofHours(stock.hours()));
				pay(t, item, stock);
				enemy.whiteouts.add(new GameState.Whiteout(category, until));
				log(new Entry("bought", t.id, now, item, null, null, null, free ? 0 : stock.price(), null, null, until,
						c.seed(), category));
				events.add(new Event.TeamUpdated(enemy.id));
			}
			case SABOTAGE -> {
				List<Challenge> open = rules.tasks().values().stream()
						.filter(x -> !enemy.sabotaged.contains(x.id())
								&& (enemy.tasks.get(x.id()) == null || enemy.tasks.get(x.id()).completions == 0))
						.collect(Collectors.toCollection(ArrayList::new));
				if (open.isEmpty()) {
					throw new Rejected(enemy.name + " has no open tasks left to sabotage");
				}
				// Shuffled with the purchase's seed, so a replay picks the same tasks.
				for (int i = open.size() - 1; i > 0; i--) {
					Collections.swap(open, i, rng.nextInt(i + 1));
				}
				List<Challenge> picked = open.subList(0, Math.min(stock.size(), open.size()));
				pay(t, item, stock);
				for (Challenge x : picked) {
					enemy.sabotaged.add(x.id());
					TaskProgress p = enemy.tasks.get(x.id());
					// Progress so far stays; it just counts towards the bigger target.
					if (p != null) {
						p.done = enemy.task(x).done(p.counts);
					}
				}
				log(bought(t, item, stock, null, null, picked.size(), null, c.seed()));
				events.add(new Event.TeamUpdated(enemy.id));
			}
			case BARRAGE -> {
				if (t.bullets < 1) {
					throw new Rejected("a barrage needs a bullet as well as the gold");
				}
				List<Coord> cells = plus(c.target()).stream()
						.filter(x -> !firedAt(t, x) && !enemy.shielded(x, now))
						.toList();
				if (cells.isEmpty()) {
					throw new Rejected("nothing left to hit around " + c.target());
				}
				pay(t, item, stock);
				t.bullets--;
				log(bought(t, item, stock, c.target(), cells, null, null, c.seed()));
				// Frozen powder and snow blindness only foul single shots; a barrage always goes off where it's aimed.
				for (Coord x : cells) {
					long seed = rng.nextLong(0, Long.MAX_VALUE);
					resolveShot(t, enemy, x, seed, new SplittableRandom(seed));
					if (s.phase != Phase.RUNNING) {
						break;
					}
				}
			}
		}
		events.add(new Event.TeamUpdated(t.id));
	}

	/** An admin's gift costs neither gold nor stock. */
	private void pay(Team t, Shop.Item item, Shop.Stock stock) {
		if (free) {
			return;
		}
		t.gold -= stock.price();
		t.bought.computeIfAbsent(item, k -> new ArrayList<>()).add(now);
	}

	/** {@code gold} on the entry is what was paid: 0 for an admin's gift. */
	private Entry bought(Team t, Shop.Item item, Shop.Stock stock, Coord coord, List<Coord> cells, Integer count,
			Instant until, long seed) {
		return new Entry("bought", t.id, now, item, coord, cells, count, free ? 0 : stock.price(), null, null, until,
				seed);
	}

	private void adjustGold(Command.AdjustGold c) {
		requirePhase(Phase.RUNNING, "gold only counts while the game runs");
		Team t = team(c.team());
		if (c.amount() == 0) {
			throw new Rejected("give or take some gold");
		}
		if (t.gold + c.amount() < 0) {
			throw new Rejected(t.name + " only has " + t.gold + " gold");
		}
		t.gold += c.amount();
		log(new Entry("admin_gold", t.id, now, null, null, null, null, c.amount(), null, null, null, 0));
		events.add(new Event.TeamUpdated(t.id));
	}

	private void resetShop(Command.ResetShop c) {
		requirePhase(Phase.RUNNING, "Port Sarim only trades while the game runs");
		Team t = team(c.team());
		Team enemy = s.enemyOf(t);
		Shop.Item item;
		switch (c.what() == null ? "" : c.what()) {
			case "shields" -> {
				if (t.shields(now).isEmpty()) {
					throw new Rejected(t.name + " has no shields up");
				}
				t.shields.clear();
				item = Shop.Item.SHIELD;
			}
			case "decoys" -> {
				// A hit decoy stays: its shot still has to be revealed.
				if (t.decoys.stream().allMatch(d -> firedAt(enemy, d))) {
					throw new Rejected(t.name + " has no unhit decoys");
				}
				t.decoys.removeIf(d -> !firedAt(enemy, d));
				item = Shop.Item.DECOY;
			}
			case "frozen_powder" -> {
				if (t.frozenShots == 0) {
					throw new Rejected(t.name + "'s powder is dry");
				}
				t.frozenShots = 0;
				item = Shop.Item.FROZEN_POWDER;
			}
			case "snow_blind" -> {
				if (t.snowBlind == 0) {
					throw new Rejected(t.name + " can see just fine");
				}
				t.snowBlind = 0;
				item = Shop.Item.SNOW_BLIND;
			}
			case "plunder" -> {
				if (t.plundered == 0) {
					throw new Rejected("nobody is waiting to plunder " + t.name);
				}
				t.plundered = 0;
				item = Shop.Item.PLUNDER;
			}
			case "double_down" -> {
				if (t.doubleDown == 0) {
					throw new Rejected(t.name + " has no double down waiting");
				}
				t.doubleDown = 0;
				item = Shop.Item.DOUBLE_DOWN;
			}
			case "lifeboat" -> {
				// A launched lifeboat is a ship like any other now; only a waiting one can be called off.
				if (t.lifeboats == 0) {
					throw new Rejected(t.name + " has no lifeboat waiting");
				}
				t.lifeboats = 0;
				item = Shop.Item.LIFEBOAT;
			}
			case "whiteout" -> {
				if (t.whiteouts(now).isEmpty()) {
					throw new Rejected(t.name + " has no tasks whited out");
				}
				t.whiteouts.clear();
				item = Shop.Item.WHITEOUT;
			}
			case "sabotage" -> {
				if (t.sabotaged.isEmpty()) {
					throw new Rejected(t.name + " has no sabotaged tasks");
				}
				List<String> undone = List.copyOf(t.sabotaged);
				t.sabotaged.clear();
				// Back to the usual targets. A task that already has enough under them completes now.
				for (String id : undone) {
					Challenge task = rules.tasks().get(id);
					TaskProgress p = t.tasks.get(id);
					if (task == null || p == null || p.completions > 0) {
						continue;
					}
					p.done = task.done(p.counts);
					if (p.done >= task.target()) {
						complete(t, task, p, null);
					}
				}
				item = Shop.Item.SABOTAGE;
			}
			default -> throw new Rejected("can't clear " + c.what());
		}
		log(new Entry("admin_cleared", t.id, now, item, null, null, null, null, null, null, null, 0));
		events.add(new Event.TeamUpdated(t.id));
	}

	private void log(Entry e) {
		s.ledger.add(e);
		events.add(new Event.PortSarim(e));
	}

	/**
	 * A {@code size} square of board cells: centred on {@code at} (an even size leans down and right), or with
	 * {@code at} as its top-left corner. Cells off the board are left out.
	 */
	private List<Coord> square(Coord at, int size, boolean centred) {
		int from = centred ? -(size - 1) / 2 : 0;
		List<Coord> out = new ArrayList<>();
		for (int dr = from; dr < from + size; dr++) {
			for (int dc = from; dc < from + size; dc++) {
				int col = at.col() + dc;
				int row = at.row() + dr;
				if (col >= 0 && row >= 0 && rules.board().contains(new Coord(col, row))) {
					out.add(new Coord(col, row));
				}
			}
		}
		return out;
	}

	/** {@code at} and its four neighbours, those on the board. */
	private List<Coord> plus(Coord at) {
		int[][] steps = { { 0, 0 }, { 0, -1 }, { -1, 0 }, { 1, 0 }, { 0, 1 } };
		List<Coord> out = new ArrayList<>();
		for (int[] d : steps) {
			int col = at.col() + d[0];
			int row = at.row() + d[1];
			if (col >= 0 && row >= 0 && rules.board().contains(new Coord(col, row))) {
				out.add(new Coord(col, row));
			}
		}
		return out;
	}

	/** Reveals every decoy hit that {@code due} accepts (given the decoy's owner) and that isn't revealed yet. */
	private void revealDecoys(BiPredicate<Team, Shot> due) {
		if (s.teams.size() < TEAMS) {
			return;
		}
		for (Team owner : s.teams) {
			for (Shot shot : s.enemyOf(owner).shots) {
				if (shot.result() == Shot.Result.DECOY && !owner.revealedDecoys.contains(shot.coord())
						&& due.test(owner, shot)) {
					owner.revealedDecoys.add(shot.coord());
					log(new Entry("decoy_revealed", owner.id, now, Shop.Item.DECOY, shot.coord(), null, null, null,
							null, null, null, shot.seed()));
					events.add(new Event.TeamUpdated(owner.id));
				}
			}
		}
	}

	private int decoyHours() {
		Shop.Stock decoy = shop().stock(Shop.Item.DECOY);
		return decoy == null || decoy.hours() == null ? 12 : decoy.hours();
	}

	private Shop shop() {
		return rules.shop();
	}

	private static boolean firedAt(Team t, Coord c) {
		return t.shots.stream().anyMatch(x -> x.coord().equals(c));
	}

	private Instant shieldEnd(Team t, Coord c) {
		return t.shields(now).stream()
				.filter(x -> x.cells().contains(c))
				.map(GameState.Shield::until)
				.max(Comparator.naturalOrder())
				.orElse(now);
	}

	private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("d MMM HH:mm 'UTC'", Locale.ENGLISH)
			.withZone(ZoneOffset.UTC);

	private static String clock(Instant at) {
		return CLOCK.format(at);
	}

	// Checks

	private void requirePhase(Phase phase, String otherwise) {
		if (s.phase != phase) {
			throw new Rejected(otherwise);
		}
	}

	private Team team(int id) {
		if (id < 0 || id >= s.teams.size()) {
			throw new Rejected("unknown team " + id);
		}
		return s.teams.get(id);
	}

	private static Member member(Team t, String name) {
		return t.members.stream()
				.filter(m -> name != null && Names.same(m.name, name))
				.findFirst()
				.orElseThrow(() -> new Rejected(name + " is not on " + t.name));
	}

	private static String requireName(String name, String what) {
		if (name == null || name.isBlank()) {
			throw new Rejected(what + " is required");
		}
		return name.trim();
	}

	private void requireFreshCode(String hash) {
		if (hash == null || hash.isBlank()) {
			throw new Rejected("a team code is required");
		}
		if (s.teams.stream().anyMatch(t -> t.codeHash.equals(hash))) {
			throw new Rejected("another team already uses that code");
		}
	}
}
