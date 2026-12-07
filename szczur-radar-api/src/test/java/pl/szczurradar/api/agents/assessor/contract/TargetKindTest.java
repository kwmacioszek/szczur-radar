package pl.szczurradar.api.agents.assessor.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** {@link TargetKind}'s contract values, both ways. */
class TargetKindTest {

	@ParameterizedTest
	@EnumSource(TargetKind.class)
	void eachKindIsReadFromItsContractValue(TargetKind kind) {
		assertThat(TargetKind.fromValue(kind.value())).isSameAs(kind);
	}

	/** The constant's name ({@code MACRO_TOPIC}) is no contract value, nor is any other text. */
	@ParameterizedTest
	@ValueSource(strings = { "MACRO_TOPIC", "Company", "macro-topic", "", "person" })
	void anUnknownValueIsAnError(String value) {
		assertThatThrownBy(() -> TargetKind.fromValue(value)).isInstanceOf(IllegalArgumentException.class)
			.hasMessage("unknown target kind: " + value);
	}

}
