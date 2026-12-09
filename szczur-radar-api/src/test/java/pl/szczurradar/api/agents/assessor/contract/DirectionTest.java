package pl.szczurradar.api.agents.assessor.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** {@link Direction}'s contract values, both ways. */
class DirectionTest {

	@ParameterizedTest
	@EnumSource(Direction.class)
	void eachDirectionIsReadFromItsContractValue(Direction direction) {
		assertThat(Direction.fromValue(direction.value())).isSameAs(direction);
	}

	/** The constant's name ({@code NOT_EXPRESSED}) is no contract value, nor is any other text. */
	@ParameterizedTest
	@ValueSource(strings = { "NOT_EXPRESSED", "Bullish", "not-expressed", "", "hedged" })
	void anUnknownValueIsAnError(String value) {
		assertThatThrownBy(() -> Direction.fromValue(value)).isInstanceOf(IllegalArgumentException.class)
			.hasMessage("unknown direction: " + value);
	}

}
