package pl.szczurradar.api.posts;

import java.util.Locale;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Which assessed posts a list shows (FR-007, Q-15): {@link #INVESTMENT} — the default — leaves out the posts
 * whose latest {@code ok} assessment the prefilter made or found {@code not_investment_related}; {@link #ALL}
 * shows every assessed post. Neither changes a post: the hidden ones stay in the database and open by their
 * link. The feed takes it now; the catalogue of targets, a target's card and the day's overview later.
 */
public enum PostScope {

	INVESTMENT, ALL;

	/** The contract value: the lower-case constant name. */
	@JsonValue
	public String value() {
		return name().toLowerCase(Locale.ROOT);
	}

}
