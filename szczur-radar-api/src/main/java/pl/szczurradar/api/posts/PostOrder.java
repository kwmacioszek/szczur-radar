package pl.szczurradar.api.posts;

import java.util.Locale;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * The order of the feed's pages (FR-008, S-54), by the day and time of publication. Each is a total order — equal
 * times broken by the post's id in the same direction —, so the pages of one order never overlap, and both give the
 * same posts and counts; only their order differs. {@link PostRepository#findAssessedPage} reads each from a text of
 * its own, chosen in Java.
 */
public enum PostOrder {

	/** The newest first ({@code published_at DESC, id DESC}): the default, the order of the feed before S-54. */
	NEWEST,

	/** The oldest first ({@code published_at ASC, id ASC}): the reverse of {@link #NEWEST}, equal times too. */
	OLDEST;

	/** The contract value: the lower-case constant name. */
	@JsonValue
	public String value() {
		return name().toLowerCase(Locale.ROOT);
	}

}
