package pl.szczurradar.api.posts;

import java.time.LocalDate;
import java.util.List;

/**
 * The targets naming their post's channel over {@value AssessmentQuality#WINDOW_DAYS} calendar days
 * ({@link AssessmentQuality#channelWindow}).
 *
 * @param from the window's first day
 * @param to the window's last day
 * @param sources each source with at least one target in the window, in {@link pl.szczurradar.api.sources.Source}
 *     order
 */
public record ChannelWindow(LocalDate from, LocalDate to, List<SourceChannel> sources) {

	public ChannelWindow {
		sources = List.copyOf(sources);
	}

}
