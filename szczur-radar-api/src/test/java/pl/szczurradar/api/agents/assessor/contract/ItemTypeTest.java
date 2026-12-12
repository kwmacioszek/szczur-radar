package pl.szczurradar.api.agents.assessor.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** {@link ItemType}'s contract values, both ways. */
class ItemTypeTest {

	@ParameterizedTest
	@EnumSource(ItemType.class)
	void eachItemTypeIsReadFromItsContractValue(ItemType type) {
		assertThat(ItemType.fromValue(type.value())).isSameAs(type);
	}

	/** The constant's name ({@code POST}) is no contract value, nor is a source's own type name. */
	@ParameterizedTest
	@ValueSource(strings = { "POST", "Link", "entry", "", "submission" })
	void anUnknownValueIsAnError(String value) {
		assertThatThrownBy(() -> ItemType.fromValue(value)).isInstanceOf(IllegalArgumentException.class)
			.hasMessage("unknown item type: " + value);
	}

}
