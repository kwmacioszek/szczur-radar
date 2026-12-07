package pl.szczurradar.api.posts;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * The period of the catalogue of targets (FR-037): whole calendar days ending on the last day the caller names
 * (yesterday, in Warsaw, for the route), both ends included. The night's run fetches D-2…D-1, so a period ending
 * yesterday is a period of complete days.
 */
public enum TargetPeriod {

	/** Only the last day. */
	YESTERDAY("yesterday", 1),

	/** The last 7 days. */
	LAST_7_DAYS("7d", 7),

	/** The last 30 days. */
	LAST_30_DAYS("30d", 30);

	private final String value;

	private final int days;

	TargetPeriod(String value, int days) {
		this.value = value;
		this.days = days;
	}

	/** The contract value: {@code yesterday}, {@code 7d}, {@code 30d}. */
	@JsonValue
	public String value() {
		return value;
	}

	/** How many calendar days the period has. */
	public int days() {
		return days;
	}

	/** The first day of the period that ends on {@code to}: {@code to − (days − 1)}. */
	public LocalDate from(LocalDate to) {
		return to.minusDays(days - 1);
	}

}
