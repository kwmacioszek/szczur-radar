package pl.szczurradar.api.posts;

/**
 * How many posts each {@link PostScope} has, both for the same conditions, so a list can show the size of the
 * scope it does not show.
 *
 * @param investment the posts of {@link PostScope#INVESTMENT}
 * @param all the posts of {@link PostScope#ALL}; never fewer than {@code investment}
 */
public record ScopeCounts(long investment, long all) {

	/** The count of {@code scope}. */
	public long of(PostScope scope) {
		return switch (scope) {
			case INVESTMENT -> investment;
			case ALL -> all;
		};
	}

}
