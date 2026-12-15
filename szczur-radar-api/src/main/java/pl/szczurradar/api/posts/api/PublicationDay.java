package pl.szczurradar.api.posts.api;

import java.time.LocalDate;

import org.jspecify.annotations.Nullable;

/**
 * The one rule of a day of publication in a request parameter: the feed's {@code from} and {@code to} (FR-035) and the
 * {@code day} of the catalogue of targets and a target's card (S-59). A day is a Warsaw calendar day
 * ({@code PipelineRunService.ZONE}), written exactly {@code yyyy-MM-dd}, with a year from 1 to {@value #MAX_YEAR};
 * anything else is a 400 {@code invalid_request}. The SPA's copy of the rule is {@code isDay} in {@code feedFilter.ts}.
 */
public final class PublicationDay {

	/**
	 * The format of a day, for {@code @DateTimeFormat}: exactly {@code yyyy-MM-dd}. Spring parses a pattern strictly,
	 * so an offset ({@code 2026-10-11Z}, which {@code ISO.DATE} would take) or a one-digit month is a type mismatch.
	 */
	static final String DAY = "uuuu-MM-dd";

	/**
	 * The latest year a day may have; the earliest is 1. The pattern takes signed years up to {@link LocalDate#MAX},
	 * whose next day throws and whose instant Postgres' {@code timestamptz} cannot hold — a 500 instead of a 400. Four
	 * digits, as the SPA's date field gives. The SPA's copy is {@code dayMaxYear} in {@code rules.json}
	 * ({@code SpaRulesTest}).
	 */
	public static final int MAX_YEAR = 9999;

	private PublicationDay() {
	}

	/** Whether {@code day} is given and its year is outside 1–{@value #MAX_YEAR}. */
	static boolean outOfRange(@Nullable LocalDate day) {
		return day != null && (day.getYear() < 1 || day.getYear() > MAX_YEAR);
	}

}
