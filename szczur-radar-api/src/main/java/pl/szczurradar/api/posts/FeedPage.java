package pl.szczurradar.api.posts;

import java.util.List;

/**
 * A page of the feed ({@link PostRepository#findAssessedPage}): its posts, newest first, and the counts of both
 * scopes for the same filter.
 */
public record FeedPage(List<Post> posts, ScopeCounts counts) {
}
