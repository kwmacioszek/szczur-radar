package pl.szczurradar.api.posts.api;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import pl.szczurradar.api.agents.assessor.contract.TargetKind;
import pl.szczurradar.api.config.ApiError;
import pl.szczurradar.api.config.ErrorCode;
import pl.szczurradar.api.pipeline.PipelineRunService;
import pl.szczurradar.api.posts.PostScope;
import pl.szczurradar.api.posts.ScopeCounts;
import pl.szczurradar.api.posts.SourceScopeCounts;
import pl.szczurradar.api.posts.TargetCatalog;
import pl.szczurradar.api.posts.TargetCatalogDay;
import pl.szczurradar.api.posts.TargetOrder;
import pl.szczurradar.api.posts.TargetRow;
import pl.szczurradar.api.posts.TargetTally;
import pl.szczurradar.api.sources.Source;

/**
 * The day's overview (FR-039, S-59): the numbers of one Warsaw day of publication, its first targets and, for a day
 * without posts, the latest earlier day with some ({@link TargetCatalog#day}). Any logged-in user (deny-by-default in
 * {@code SecurityConfig}). Read only. The table of the day's targets is the catalogue of the same day,
 * {@code GET /api/targets?day=} ({@code TargetController}), and a target's card over it
 * {@code GET /api/targets/card?day=}.
 *
 * <ul>
 *   <li><b>{@code day}:</b> one Warsaw calendar day, {@code yyyy-MM-dd} with a year 1–9999 ({@link PublicationDay}),
 *       as the catalogue's {@code day}; yesterday in Warsaw (from the injected clock) when not given. Any day the
 *       calendar has: a day to come gives zeros.</li>
 *   <li><b>{@code scope}:</b> {@code investment} (the default) or {@code all}: it chooses only the posts of each
 *       source ({@code sources}). The targets are the same in both — the posts out of the investment scope have
 *       none (contract-v2.md D15) —, and {@code scopeCounts} counts the day's posts in both scopes, with targets or
 *       without.</li>
 *   <li><b>Numbers:</b> {@code targets} — the targets of the day's catalogue; {@code stances} — the pairs (post,
 *       target), each once in one of {@code bullish}, {@code bearish} and {@code other} by the catalogue's rule, so
 *       {@code stances = bullish + bearish + other}, the sum of the catalogue's {@code posts}.</li>
 *   <li><b>{@code top}:</b> the first {@value TargetCatalog#TOP_TARGETS} rows of the day's catalogue in its order
 *       {@code posts} (the most posts first, then by name in Polish collation, then by key), each with its
 *       {@value TargetCatalog#TOP_STATEMENTS} newest posts as a target's card shows them.</li>
 *   <li><b>{@code earlierDay}:</b> only for a day without a post of either scope, the latest earlier Warsaw day with
 *       one; else, or without such a day, {@code null}.</li>
 * </ul>
 *
 * All its numbers come from one snapshot, so the posts of the sources add up to the scope's count, and the cards to
 * the numbers. A {@code day} in another format or with a year outside 1–9999, or an unknown {@code scope} (contract
 * values only), is a 400 {@code invalid_request}.
 */
@RestController
class OverviewController {

	private final TargetCatalog catalog;

	private final Clock clock;

	OverviewController(TargetCatalog catalog, Clock clock) {
		this.catalog = catalog;
		this.clock = clock;
	}

	@GetMapping("/api/overview")
	DayOverview overview(
			@RequestParam(required = false) @DateTimeFormat(pattern = PublicationDay.DAY) @Nullable LocalDate day,
			@RequestParam(defaultValue = "investment") PostScope scope) {
		if (PublicationDay.outOfRange(day)) {
			throw new InvalidDayException();
		}
		LocalDate applied = day == null
				? LocalDate.ofInstant(clock.instant(), PipelineRunService.ZONE).minusDays(1) : day;
		TargetCatalogDay found = catalog.day(applied, PipelineRunService.ZONE, scope);
		List<SourcePosts> sources = found.sources()
			.stream()
			.filter(source -> source.counts().of(scope) > 0)
			.map(source -> new SourcePosts(source.source(), source.counts().of(scope)))
			.toList();
		TargetTally.Totals totals = found.totals();
		List<DayTarget> top = found.top().stream().map(DayTarget::of).toList();
		return new DayOverview(applied, scope, found.counts(), sources, totals.targets(), totals.stances(),
				totals.bullish(), totals.bearish(), totals.other(), top, found.earlierDay());
	}

	@ExceptionHandler(InvalidDayException.class)
	ResponseEntity<ApiError> invalidDay() {
		return ApiError.response(ErrorCode.INVALID_REQUEST);
	}

	/** A {@code day} with a year outside 1–9999: a 400 {@code invalid_request}. */
	private static final class InvalidDayException extends RuntimeException {

		InvalidDayException() {
			super("invalid day");
		}

	}

	/**
	 * One day's overview.
	 *
	 * @param day the Warsaw day: the one asked for, or yesterday
	 * @param scopeCounts the day's posts in each scope, with targets or without
	 * @param sources the day's posts of each source in {@code scope}: a source with at least one, in the order of the
	 *     sources; they add up to {@code scopeCounts} of {@code scope}
	 * @param targets the targets of the day's catalogue
	 * @param stances the pairs (post, target): {@code bullish + bearish + other}
	 * @param other the pairs with any other stance, or with targets of one key in different stances
	 * @param top the first targets of the day's catalogue, at most {@value TargetCatalog#TOP_TARGETS}
	 * @param earlierDay the latest earlier Warsaw day with a post, only when the day has none of either scope
	 */
	record DayOverview(LocalDate day, PostScope scope, ScopeCounts scopeCounts, List<SourcePosts> sources, long targets,
			long stances, long bullish, long bearish, long other, List<DayTarget> top, @Nullable LocalDate earlierDay) {
	}

	/**
	 * A source's posts of the day in the overview's scope ({@link SourceScopeCounts}).
	 *
	 * @param posts at least 1
	 */
	record SourcePosts(Source source, long posts) {
	}

	/**
	 * One of the day's first targets: its row of the day's catalogue ({@link TargetOrder#POSTS}) and its newest posts.
	 *
	 * @param key the anchor text without case and without a leading {@code #}: the target's identity, the key of its
	 *     card and the {@code q} of the list of its posts
	 * @param name its most frequent form
	 * @param posts the posts naming it: {@code bullish + bearish + other}
	 * @param other the posts with any other stance on it, or with targets of it in different stances
	 * @param statements its newest posts, newest first, at most {@value TargetCatalog#TOP_STATEMENTS}
	 */
	record DayTarget(String key, String name, TargetKind kind, long posts, long bullish, long bearish, long other,
			List<TargetStatement> statements) {

		static DayTarget of(TargetCatalogDay.Top top) {
			TargetRow row = top.row();
			return new DayTarget(row.key(), row.name(), row.kind(), row.posts(), row.bullish(), row.bearish(),
					row.other(), top.statements().stream().map(TargetStatement::of).toList());
		}

	}

}
