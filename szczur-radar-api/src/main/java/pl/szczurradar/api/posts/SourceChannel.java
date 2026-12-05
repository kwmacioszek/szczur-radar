package pl.szczurradar.api.posts;

import pl.szczurradar.api.sources.Source;

/**
 * One source's targets of successful model assessments over a channel window ({@link AssessmentQuality#channelWindow}).
 *
 * @param source the posts' source
 * @param targets the targets counted
 * @param channelTargets those among them whose anchor names their post's channel
 * @param thresholdPercent the source's threshold ({@link Source#channelTargetThresholdPercent()})
 * @param status the window's state against the threshold
 */
public record SourceChannel(Source source, long targets, long channelTargets, int thresholdPercent,
		QualityStatus status) {
}
