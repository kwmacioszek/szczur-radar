package pl.szczurradar.api.posts;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * The order of the catalogue of targets ({@link TargetTally#page}), each a total order, so the pages never
 * overlap.
 */
public enum TargetOrder {

	/** The most posts first, then by name (Polish collation), then by key. */
	POSTS("posts"),

	/** By name (Polish collation), then by key. */
	NAME("name");

	private final String value;

	TargetOrder(String value) {
		this.value = value;
	}

	/** The contract value: {@code posts}, {@code name}. */
	@JsonValue
	public String value() {
		return value;
	}

}
