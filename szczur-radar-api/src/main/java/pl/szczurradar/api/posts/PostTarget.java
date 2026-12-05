package pl.szczurradar.api.posts;

import pl.szczurradar.api.sources.Source;

/**
 * One target ({@code targets[]}) of a successful assessment with a model call, with its post's source and channel:
 * a row of {@link AssessmentRepository#findModelTargets}; {@link AssessmentQuality} classifies it.
 *
 * @param source the post's source
 * @param channel the post's channel ({@code posts.channel}: Wykop's tag, a subreddit), in the source's spelling
 * @param quote the target's anchor ({@code anchor.quote}) as the model wrote it
 */
public record PostTarget(Source source, String channel, String quote) {
}
