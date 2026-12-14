package pl.szczurradar.api.posts;

import java.util.List;

/**
 * A page of the feed ({@link PostRepository#findAssessedPage}): its posts in the order asked for ({@link PostOrder}),
 * and the counts of both scopes for the same filter, whatever the order.
 */
public record FeedPage(List<Post> posts, ScopeCounts counts) {
}
