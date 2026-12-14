package com.teaclan.battleships.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.teaclan.battleships.engine.Journal;

class ShipShapeTest {
	private static final Rules.ShipSpec TUG = new Rules.ShipSpec("tug", "Tugboat", 5, null,
			List.of("#..", "#..", "###"));

	private static List<String> labels(List<Coord> cells) {
		return cells.stream().map(Coord::label).toList();
	}

	@Test
	void aStraightShipLiesAcrossAtZeroAndDownAtNinety() {
		Rules.ShipSpec boat = new Rules.ShipSpec("boat", "Boat", 3, null);
		assertThat(labels(boat.cells(Coord.parse("B2"), 0))).containsExactly("B2", "C2", "D2");
		assertThat(labels(boat.cells(Coord.parse("B2"), 90))).containsExactly("B2", "B3", "B4");
		assertThat(labels(boat.cells(Coord.parse("B2"), 180))).containsExactly("B2", "C2", "D2");
		assertThat(labels(boat.cells(Coord.parse("B2"), 270))).containsExactly("B2", "B3", "B4");
	}

	@Test
	void anLTurnsClockwiseAroundTheCornerOfItsFootprint() {
		assertThat(labels(TUG.cells(Coord.parse("A1"), 0))).containsExactly("A1", "A2", "A3", "B3", "C3");
		assertThat(labels(TUG.cells(Coord.parse("A1"), 90))).containsExactly("A1", "B1", "C1", "A2", "A3");
		assertThat(labels(TUG.cells(Coord.parse("A1"), 180))).containsExactly("A1", "B1", "C1", "C2", "C3");
		assertThat(labels(TUG.cells(Coord.parse("A1"), 270))).containsExactly("C1", "C2", "A3", "B3", "C3");
	}

	@Test
	void aPlusLeavesItsCornersFree() {
		Rules.ShipSpec plus = new Rules.ShipSpec("plus", "Icebreaker", 5, null, List.of(".#.", "###", ".#."));
		assertThat(labels(plus.cells(Coord.parse("A1"), 90))).containsExactly("B1", "A2", "B2", "C2", "B3");
	}

	@Test
	void aShapeMustMatchItsLengthAndFillItsEdges() {
		assertThatThrownBy(() -> new Rules(Board.square(6),
				List.of(new Rules.ShipSpec("u", "U", 4, null, List.of("#.#", "###"))), java.util.Map.of(), null))
				.hasMessageContaining("covers 5 cells");
		assertThatThrownBy(() -> new Rules(Board.square(6),
				List.of(new Rules.ShipSpec("gap", "Gap", 2, null, List.of("#.", "#."))), java.util.Map.of(), null))
				.hasMessageContaining("blank edge");
		assertThatThrownBy(() -> new Rules(Board.square(6),
				List.of(new Rules.ShipSpec("bad", "Bad", 2, null, List.of("##", "#"))), java.util.Map.of(), null))
				.hasMessageContaining("equal rows");
	}

	@Test
	void theGameRefusesAnythingButAQuarterTurnAndKeepsShapesOnTheBoard() {
		Rules rules = new Rules(Board.square(6), List.of(TUG), java.util.Map.of(), null);
		GameState s = new GameState();
		java.time.Instant now = java.time.Instant.parse("2027-01-01T12:00:00Z");
		Game.handle(s, rules, new Command.CreateTeam("Red", "red-hash"), now);
		assertThatThrownBy(() -> Game.handle(s, rules, new Command.PlaceShip(0, "tug", Coord.parse("A1"), 45), now))
				.hasMessageContaining("90");
		// Its footprint is three wide, so D is the last column it fits from.
		assertThatThrownBy(() -> Game.handle(s, rules, new Command.PlaceShip(0, "tug", Coord.parse("E1"), 0), now))
				.hasMessageContaining("leave the board");
		Game.handle(s, rules, new Command.PlaceShip(0, "tug", Coord.parse("D4"), 270), now);
		assertThat(s.team(0).ships().get("tug").rotation()).isEqualTo(270);
		assertThat(labels(s.team(0).ships().get("tug").cells())).containsExactly("F4", "F5", "D6", "E6", "F6");
	}

	@Test
	void placementsJournaledBeforeShapesReadAsCornerAndRotation() {
		assertThat(Journal.read("{\"type\":\"place_ship\",\"team\":1,\"ship\":\"carrier_1\",\"bow\":\"C2\",\"orientation\":\"v\"}",
				Command.class)).isEqualTo(new Command.PlaceShip(1, "carrier_1", Coord.parse("C2"), 90));
		assertThat(Journal.read("{\"type\":\"place_ship\",\"team\":0,\"ship\":\"dingy_1\",\"bow\":\"A1\",\"orientation\":\"h\"}",
				Command.class)).isEqualTo(new Command.PlaceShip(0, "dingy_1", Coord.parse("A1"), 0));
		Command.PlaceShip now = new Command.PlaceShip(0, "tug", Coord.parse("D4"), 270);
		assertThat(Journal.read(Journal.write(Command.class, now), Command.class)).isEqualTo(now);
	}
}
