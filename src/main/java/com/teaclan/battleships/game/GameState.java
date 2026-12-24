package com.teaclan.battleships.game;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonProperty;

import com.teaclan.battleships.challenge.Challenge;
import com.teaclan.battleships.dink.Names;

/**
 * The whole game, rebuilt on startup by replaying the journal. Only {@link Game} changes it, and only on the engine's
 * single writer; everything else reads.
 */
public final class GameState {
	public enum Phase {
		/** Captains place ships with their team code; Dink posts are stored but count for nothing. */
		@JsonProperty("setup") SETUP,
		/** Tasks earn bullets and teams fire. Fleets are fixed. */
		@JsonProperty("running") RUNNING,
		@JsonProperty("finished") FINISHED
	}

	Phase phase = Phase.SETUP;
	final List<Team> teams = new ArrayList<>();
	Instant startedAt;
	Instant finishedAt;
	/** Null after a draw. */
	Integer winner;
	String finishReason;
	/** How many unspent bullets a team can hold; null means any number. */
	Integer bulletCap;
	/** Port Sarim's public log: purchases, finds, payouts and what the items did, oldest first. */
	final List<Entry> ledger = new ArrayList<>();

	public Phase phase() {
		return phase;
	}

	public List<Team> teams() {
		return List.copyOf(teams);
	}

	public Team team(int id) {
		return teams.get(id);
	}

	public Instant startedAt() {
		return startedAt;
	}

	public Instant finishedAt() {
		return finishedAt;
	}

	public Integer winner() {
		return winner;
	}

	public String finishReason() {
		return finishReason;
	}

	public Integer bulletCap() {
		return bulletCap;
	}

	public List<Entry> ledger() {
		return List.copyOf(ledger);
	}

	/** The team whose code hashes to {@code hash}. */
	public Optional<Team> teamByCodeHash(String hash) {
		return teams.stream().filter(t -> t.codeHash.equals(hash)).findFirst();
	}

	/** The team and member an account belongs to, alts included. */
	public Optional<Member> memberOf(String rsn) {
		return teams.stream()
				.flatMap(t -> t.members.stream())
				.filter(m -> m.accounts.stream().anyMatch(a -> Names.same(a, rsn)))
				.findFirst();
	}

	public static final class Team {
		final int id;
		String name;
		String codeHash;
		final List<Member> members = new ArrayList<>();
		final Map<String, PlacedShip> ships = new LinkedHashMap<>();
		final Map<String, TaskProgress> tasks = new LinkedHashMap<>();
		int bulletsEarned;
		/** Unspent. Tasks add them; firing, a misfire or a barrage spends them. */
		int bullets;
		int gold;
		/** How many of this team's next shots may misfire (frozen powder). */
		int frozenShots;
		/** How many of this team's next shots that go off land on a random cell instead (snow blind). */
		int snowBlind;
		/** How many of this team's next earned bullets go to the enemy instead (plunder). */
		int plundered;
		/** How many of this team's next completed tasks give an extra bullet. */
		int doubleDown;
		/** How many lifeboats wait to escape this team's next sunk ships. */
		int lifeboats;
		/** When this team bought each item, for its stock, which lasts the whole game. */
		final Map<Shop.Item, List<Instant>> bought = new EnumMap<>(Shop.Item.class);
		/** Shields over this team's own waters, expired ones included. */
		final List<Shield> shields = new ArrayList<>();
		/** Enemy whiteouts on this team's task categories, expired ones included. */
		final List<Whiteout> whiteouts = new ArrayList<>();
		/** Ids of this team's tasks the enemy sabotaged: each needs twice as much for the rest of the game. Public. */
		final Set<String> sabotaged = new LinkedHashSet<>();
		/** Decoys in this team's own waters. Private: nobody else learns where they are until one is revealed. */
		final Set<Coord> decoys = new LinkedHashSet<>();
		/** Decoys the enemy hit and that have since been revealed. */
		final Set<Coord> revealedDecoys = new LinkedHashSet<>();
		/** Shots this team fired at the enemy board, in order. */
		final List<Shot> shots = new ArrayList<>();

		Team(int id, String name, String codeHash) {
			this.id = id;
			this.name = name;
			this.codeHash = codeHash;
		}

		public int id() {
			return id;
		}

		public String name() {
			return name;
		}

		/** SHA-256 of the team code; the code itself is never stored. */
		public String codeHash() {
			return codeHash;
		}

		public List<Member> members() {
			return List.copyOf(members);
		}

		public Map<String, PlacedShip> ships() {
			return Map.copyOf(ships);
		}

		/** Progress per task id; a task with no entry has seen nothing yet. */
		public Map<String, TaskProgress> tasks() {
			return Map.copyOf(tasks);
		}

		public int bulletsEarned() {
			return bulletsEarned;
		}

		public int bullets() {
			return bullets;
		}

		public int gold() {
			return gold;
		}

		public int frozenShots() {
			return frozenShots;
		}

		public int snowBlind() {
			return snowBlind;
		}

		public int plundered() {
			return plundered;
		}

		public int doubleDown() {
			return doubleDown;
		}

		public int lifeboats() {
			return lifeboats;
		}

		/** When this team bought {@code item}, oldest first. */
		public List<Instant> bought(Shop.Item item) {
			return List.copyOf(bought.getOrDefault(item, List.of()));
		}

		/** Shields still up at {@code now}. */
		public List<Shield> shields(Instant now) {
			return shields.stream().filter(x -> x.until().isAfter(now)).toList();
		}

		/** The whiteouts on this team's tasks that are still on. */
		public List<Whiteout> whiteouts(Instant now) {
			return whiteouts.stream().filter(x -> x.until().isAfter(now)).toList();
		}

		/** Whether this team's tasks in {@code category} are whited out at {@code now}. */
		public boolean whitedOut(String category, Instant now) {
			return category != null && whiteouts.stream()
					.anyMatch(x -> x.category().equals(category) && x.until().isAfter(now));
		}

		public Set<String> sabotaged() {
			return Set.copyOf(sabotaged);
		}

		/** {@code task} as this team has to do it: doubled if the enemy sabotaged it. */
		public Challenge task(Challenge task) {
			return sabotaged.contains(task.id()) ? task.doubled() : task;
		}

		public boolean shielded(Coord c, Instant now) {
			return shields(now).stream().anyMatch(x -> x.cells().contains(c));
		}

		public Set<Coord> decoys() {
			return Set.copyOf(decoys);
		}

		public Set<Coord> revealedDecoys() {
			return Set.copyOf(revealedDecoys);
		}

		public List<Shot> shots() {
			return List.copyOf(shots);
		}

		public int shipsSunk(GameState s) {
			// A lifeboat isn't part of the fleet: sinking it wins the game, but both fleets still compare like for like.
			return (int) s.enemyOf(this).ships.values().stream()
					.filter(x -> x.sunk() && !x.key.equals(Rules.LIFEBOAT.key()))
					.count();
		}

		/** Real hits only: a decoy never scores, revealed or not. */
		public int cellsHit() {
			return (int) shots.stream().filter(x -> x.result().scores()).count();
		}
	}

	public static final class Member {
		final int team;
		String name;
		final List<String> accounts = new ArrayList<>();
		/** The member's latest drops that moved a task, newest first, at most {@link #CREDITS_KEPT}. */
		final List<Credit> credits = new ArrayList<>();

		Member(int team, String name) {
			this.team = team;
			this.name = name;
		}

		public int team() {
			return team;
		}

		public String name() {
			return name;
		}

		public List<String> accounts() {
			return List.copyOf(accounts);
		}

		public List<Credit> credits() {
			return List.copyOf(credits);
		}
	}

	static final int CREDITS_KEPT = 3;

	/** One task a member's drop moved, and by how much: the crew page's "last counted". */
	public record Credit(String task, String name, int amount, Instant at) {
	}

	public static final class PlacedShip {
		final String key;
		final Coord at;
		final int rotation;
		final List<Coord> cells;
		final Set<Coord> hits = new LinkedHashSet<>();
		Instant sunkAt;

		PlacedShip(String key, Coord at, int rotation, List<Coord> cells) {
			this.key = key;
			this.at = at;
			this.rotation = rotation;
			this.cells = List.copyOf(cells);
		}

		public String key() {
			return key;
		}

		/** The top-left corner of the ship's footprint, as placed. */
		public Coord at() {
			return at;
		}

		/** Degrees clockwise from the ship's shape. */
		public int rotation() {
			return rotation;
		}

		public List<Coord> cells() {
			return cells;
		}

		public Set<Coord> hits() {
			return Set.copyOf(hits);
		}

		public boolean sunk() {
			return sunkAt != null;
		}

		public Instant sunkAt() {
			return sunkAt;
		}
	}

	/**
	 * A team's progress on one task. {@code completions} is a count rather than a flag so repeatable tasks with a
	 * rising requirement can slot in later; for now every task completes at most once.
	 */
	public static final class TaskProgress {
		final Map<String, Integer> counts = new LinkedHashMap<>();
		/**
		 * What each member added, by roster name, then by the finest thing the drop matched: the item (even inside a
		 * compound task's part), else the boss, pet or key it counted under. In the order they first helped.
		 */
		final Map<String, Map<String, Integer>> crew = new LinkedHashMap<>();
		/** How much of the task each member's drops did, by roster name, then by key; see {@link Challenge#gains}. */
		final Map<String, Map<String, Double>> gains = new LinkedHashMap<>();
		int done;
		int completions;
		Instant completedAt;
		String completedBy;
		/** Bullets the team got to keep: 2 with double down, fewer for each one plunder took or the cap lost. */
		int bullets;
		/** Bullets the enemy's plunder took from the completion. */
		int plundered;
		/** Bullets lost because the team already held as many as the cap allows. */
		int lost;

		public Map<String, Integer> counts() {
			return Map.copyOf(counts);
		}

		/** What each member added; see {@link #crew}. Copies, in the order they first helped. */
		public Map<String, Map<String, Integer>> crew() {
			Map<String, Map<String, Integer>> out = new LinkedHashMap<>();
			crew.forEach((member, items) -> out.put(member, new LinkedHashMap<>(items)));
			return out;
		}

		void credit(String member, String item, int amount) {
			crew.computeIfAbsent(member, k -> new LinkedHashMap<>()).merge(item, amount, Integer::sum);
		}

		void gain(String member, Map<String, Double> gained) {
			Map<String, Double> mine = gains.computeIfAbsent(member, k -> new LinkedHashMap<>());
			gained.forEach((key, g) -> mine.merge(key, g, Double::sum));
		}

		/** Moves everything credited to {@code from} over to {@code to}, on top of any credit already under that name. */
		void renameMember(String from, String to) {
			Map<String, Integer> added = crew.remove(from);
			if (added != null) {
				added.forEach((item, amount) -> credit(to, item, amount));
			}
			Map<String, Double> gained = gains.remove(from);
			if (gained != null) {
				gain(to, gained);
			}
			if (from.equals(completedBy)) {
				completedBy = to;
			}
		}

		/** What each member gained; see {@link #gains}. Copies. */
		public Map<String, Map<String, Double>> gains() {
			Map<String, Map<String, Double>> out = new LinkedHashMap<>();
			gains.forEach((member, keys) -> out.put(member, new LinkedHashMap<>(keys)));
			return out;
		}

		public int done() {
			return done;
		}

		public int completions() {
			return completions;
		}

		public Instant completedAt() {
			return completedAt;
		}

		/** The member credited, or null when an admin completed it without naming one. */
		public String completedBy() {
			return completedBy;
		}

		public int bullets() {
			return bullets;
		}

		public int plundered() {
			return plundered;
		}

		public int lost() {
			return lost;
		}
	}

	/** {@code ship} is set only when the shot sank it: hits on a live ship never say which ship. */
	public record Shot(Coord coord, Result result, String ship, Instant at, long seed) {
		public enum Result {
			@JsonProperty("miss") MISS,
			@JsonProperty("hit") HIT,
			@JsonProperty("sunk") SUNK,
			/** Hit a decoy. Shown to everyone as a hit until the decoy is revealed. */
			@JsonProperty("decoy") DECOY;

			public boolean scores() {
				return this == HIT || this == SUNK;
			}
		}
	}

	/** A shield over {@code cells} of its team's own waters until {@code until}. Public. */
	public record Shield(List<Coord> cells, Instant until) {
	}

	/** Its team's tasks in {@code category} count for nothing until {@code until}. Public. */
	public record Whiteout(String category, Instant until) {
	}

	/**
	 * One line of Port Sarim's public log. {@code kind} says which fields are set:
	 * <ul>
	 * <li>{@code bought}: {@code item} and {@code gold} (the price), plus what it did. Sonar sets {@code coord},
	 * {@code cells} and {@code count}; shield {@code cells} and {@code until}; barrage {@code coord} and {@code cells}.
	 * A decoy's cell is never logged.</li>
	 * <li>{@code salvage}: gold found on a shot at {@code coord}; {@code won} is true when the shot hit.</li>
	 * <li>{@code sink_payout}: gold paid to {@code team} when its {@code ship} sank.</li>
	 * <li>{@code misfire}: {@code team}'s shot at {@code coord} misfired, losing the bullet.</li>
	 * <li>{@code snow_blind}: {@code team} aimed at {@code coord} but, snow-blind, fired at the one cell in
	 * {@code cells} instead (possibly the same one). The shot itself follows as usual.</li>
	 * <li>{@code decoy_revealed}: the hit at {@code coord} in {@code team}'s waters was a decoy.</li>
	 * <li>{@code double_down}: a completed task gave {@code team} an extra bullet.</li>
	 * <li>{@code plundered}: {@code team} took the bullet the enemy had just earned.</li>
	 * <li>{@code lifeboat}: a lifeboat escaped {@code team}'s wreck of {@code ship}. Where it went stays secret.</li>
	 * </ul>
	 * A whiteout's {@code bought} line sets {@code category} and {@code until}; it's null on every other line.
	 * {@code seed} lets every client pick the same flavour text.
	 */
	public record Entry(String kind, int team, Instant at, Shop.Item item, Coord coord, List<Coord> cells,
			Integer count, Integer gold, Boolean won, String ship, Instant until, long seed, String category) {
		public Entry(String kind, int team, Instant at, Shop.Item item, Coord coord, List<Coord> cells,
				Integer count, Integer gold, Boolean won, String ship, Instant until, long seed) {
			this(kind, team, at, item, coord, cells, count, gold, won, ship, until, seed, null);
		}
	}

	/** The other team. The game has exactly two once it starts. */
	public Team enemyOf(Team t) {
		return teams.get(t.id == 0 ? 1 : 0);
	}
}
