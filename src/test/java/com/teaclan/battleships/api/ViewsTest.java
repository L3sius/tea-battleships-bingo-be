package com.teaclan.battleships.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.teaclan.battleships.challenge.Criterion;
import com.teaclan.battleships.challenge.Goal;
import com.teaclan.battleships.challenge.ItemReq;
import com.teaclan.battleships.challenge.LootFilter;
import com.teaclan.battleships.challenge.Sources;

class ViewsTest {
	private static final Criterion SHARDS = new Criterion.Loot(new LootFilter.Items(List.of(
			new ItemReq("Odium shard 1", null, Sources.ANY, null),
			new ItemReq("Odium shard 2", null, Sources.ANY, null))));

	@Test
	void eachGoalSaysHowManyOfEveryPartItNeeds() {
		var parts = Views.parts(SHARDS, new Goal.Each(1), Map.of("Odium shard 1", 1));
		assertThat(parts).extracting(Views.TaskPart::need).containsExactly(1, 1);
		assertThat(parts).extracting(Views.TaskPart::count).containsExactly(1, 0);
	}

	@Test
	void totalGoalLetsAnyMixCount() {
		// Five of the same unique is as good as five different ones, so no part has its own target.
		var parts = Views.parts(SHARDS, new Goal.Total(5), Map.of("Odium shard 1", 3));
		assertThat(parts).extracting(Views.TaskPart::need).containsOnlyNulls();
		assertThat(parts.getFirst().sources()).isNull();
	}
}
