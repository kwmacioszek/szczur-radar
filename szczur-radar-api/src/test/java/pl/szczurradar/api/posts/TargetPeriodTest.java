package pl.szczurradar.api.posts;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** {@link TargetPeriod}: whole days ending on the given day, and the contract values. */
class TargetPeriodTest {

	private static final LocalDate YESTERDAY = LocalDate.parse("2026-10-19");

	@Test
	void yesterdayIsOneDay() {
		assertThat(TargetPeriod.YESTERDAY.from(YESTERDAY)).isEqualTo(YESTERDAY);
	}

	@Test
	void sevenDaysEndOnTheGivenDay() {
		assertThat(TargetPeriod.LAST_7_DAYS.from(YESTERDAY)).isEqualTo(LocalDate.parse("2026-10-13"));
	}

	/** Across a month's end. */
	@Test
	void thirtyDaysEndOnTheGivenDay() {
		assertThat(TargetPeriod.LAST_30_DAYS.from(YESTERDAY)).isEqualTo(LocalDate.parse("2026-09-20"));
	}

	@Test
	void eachPeriodHasItsDays() {
		assertThat(TargetPeriod.values()).extracting(TargetPeriod::days).containsExactly(1, 7, 30);
	}

	@Test
	void theContractValuesAreTheWireValues() {
		JsonMapper json = JsonMapper.builder().build();

		assertThat(TargetPeriod.values()).extracting(TargetPeriod::value).containsExactly("yesterday", "7d", "30d");
		assertThat(json.writeValueAsString(TargetPeriod.LAST_7_DAYS)).isEqualTo("\"7d\"");
		assertThat(json.writeValueAsString(TargetOrder.POSTS)).isEqualTo("\"posts\"");
		assertThat(TargetOrder.values()).extracting(TargetOrder::value).containsExactly("posts", "name");
	}

}
