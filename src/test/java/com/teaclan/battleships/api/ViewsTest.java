package com.teaclan.battleships.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.teaclan.battleships.TestData;
import com.teaclan.battleships.challenge.Criterion;
import com.teaclan.battleships.challenge.Goal;
import com.teaclan.battleships.challenge.ItemReq;
import com.teaclan.battleships.challenge.LootFilter;
import com.teaclan.battleships.challenge.Sources;
import com.teaclan.battleships.game.Board;
import com.teaclan.battleships.game.Rules;
import com.teaclan.battleships.game.Shop;

class ViewsTest {
	private static final Criterion SHARDS = new Criterion.Loot(new LootFilter.Items(List.of(
			new ItemReq("Odium shard 1", null, Sources.ANY, null, null),
			new ItemReq("Odium shard 2", null, Sources.ANY, null, null))), null);

	@Test
	void eachGoalSaysHowManyOfEveryPartItNeeds() {
		var parts = Views.parts(SHARDS, new Goal.Each(1), Map.of("Odium shard 1", 1));
		assertThat(parts).extracting(Views.TaskPart::need).containsExactly(1, 1);
		assertThat(parts).extracting(Views.TaskPart::count).containsExactly(1, 0);
	}

	@Test
	void alternativesListEachPathWithItsOwnTarget() {
		var any = new Criterion.Any(List.of(
				new Criterion.Part("Odium shards", SHARDS, 2, null, null),
				new Criterion.Part("Scorpia kills", new Criterion.KillCount(List.of("Scorpia")), 100,
						"https://oldschool.runescape.wiki/images/Scorpia%27s_offspring.png", null)));
		var parts = Views.parts(any, new Goal.Each(1), Map.of("Scorpia kills", 40));
		assertThat(parts).extracting(Views.TaskPart::kind).containsOnly("option");
		assertThat(parts).extracting(Views.TaskPart::need).containsExactly(2, 100);
		assertThat(parts).extracting(Views.TaskPart::count).containsExactly(0, 40);
		assertThat(parts).extracting(Views.TaskPart::icon).containsExactly(null,
				"https://oldschool.runescape.wiki/images/Scorpia%27s_offspring.png");
		assertThat(parts).extracting(Views.TaskPart::items).containsExactly(List.of("Odium shard 1", "Odium shard 2"), null);
	}

	@Test
	void totalGoalLetsAnyMixCount() {
		// Five of the same unique is as good as five different ones, so no part has its own target.
		var parts = Views.parts(SHARDS, new Goal.Total(5), Map.of("Odium shard 1", 3));
		assertThat(parts).extracting(Views.TaskPart::need).containsOnlyNulls();
		assertThat(parts.getFirst().sources()).isNull();
	}

	@Test
	void theRulesKeepTheTasksSecretUntilTheStartButNotTheShopsItems() {
		var shop = new Shop(20, null, Map.of(), Map.of(Shop.Item.SONAR, new Shop.Stock(15, 1, 3, null, null, null)));
		Rules rules = new Rules(Board.square(6), List.of(new Rules.ShipSpec("boat", "Boat", 1, null)),
				TestData.challenges().byId(), null, shop);

		Views.RulesView before = Views.rules(rules, true);
		assertThat(before.tasks()).isZero();
		assertThat(before.shop().items()).extracting(Views.ItemView::key).containsExactly(Shop.Item.SONAR);
		assertThat(before.fleet()).hasSize(1);

		Views.RulesView after = Views.rules(rules, false);
		assertThat(after.tasks()).isEqualTo(TestData.challenges().byId().size());
		assertThat(after.shop().items()).extracting(Views.ItemView::key).containsExactly(Shop.Item.SONAR);
	}
}
