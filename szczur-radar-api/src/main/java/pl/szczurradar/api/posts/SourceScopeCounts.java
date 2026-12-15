package pl.szczurradar.api.posts;

import pl.szczurradar.api.sources.Source;

/**
 * How many posts one source has in each {@link PostScope}, a row of the day's overview (S-59,
 * {@link PostRepository#countPublishedInBySource}).
 *
 * @param source the source
 * @param counts its posts in each scope
 */
public record SourceScopeCounts(Source source, ScopeCounts counts) {
}
