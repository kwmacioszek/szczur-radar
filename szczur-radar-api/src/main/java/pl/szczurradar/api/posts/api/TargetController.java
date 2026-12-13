package pl.szczurradar.api.posts.api;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import pl.szczurradar.api.agents.assessor.contract.Direction;
import pl.szczurradar.api.agents.assessor.contract.ItemType;
import pl.szczurradar.api.agents.assessor.contract.TargetKind;
import pl.szczurradar.api.config.ApiError;
import pl.szczurradar.api.config.ErrorCode;
import pl.szczurradar.api.config.PageLimits;
import pl.szczurradar.api.pipeline.PipelineRunService;
import pl.szczurradar.api.posts.CardPost;
import pl.szczurradar.api.posts.PostFilter;
import pl.szczurradar.api.posts.PostScope;
import pl.szczurradar.api.posts.ScopeCounts;
import pl.szczurradar.api.posts.TargetCatalog;
import pl.szczurradar.api.posts.TargetCatalogCard;
import pl.szczurradar.api.posts.TargetCatalogPage;
import pl.szczurradar.api.posts.TargetOrder;
import pl.szczurradar.api.posts.TargetPeriod;
import pl.szczurradar.api.posts.TargetRow;
import pl.szczurradar.api.posts.TargetTally;
import pl.szczurradar.api.sources.Source;
import pl.szczurradar.api.text.AnchorText;

/**
 * The catalogue of targets (FR-037, FR-038, S-57): the targets of the posts of a period or of one day with how many
 * posts name each and the authors' stances on it ({@link TargetCatalog}, {@link TargetTally}). Any logged-in user
 * (deny-by-default in {@code SecurityConfig}). Read only.
 *
 * <ul>
 *   <li><b>Period:</b> whole Warsaw calendar days ending yesterday (from the injected clock), both included:
 *       {@code yesterday} — D-1, {@code 7d} — D-7…D-1 (the default), {@code 30d} — D-30…D-1; a post is in it by
 *       its {@code publishedAt}. Today is never in it: the night's run fetches D-2…D-1, so today's posts come only
 *       from an admin's run.</li>
 *   <li><b>Day</b> (the day's overview, S-59): {@code day} instead of {@code period} is one Warsaw calendar day,
 *       {@code yyyy-MM-dd} with a year 1–9999 ({@link PublicationDay}), {@code from} = {@code to} = that day, any
 *       day the calendar has — a day to come gives zeros, as the feed's {@code from} and {@code to}. The answer's
 *       {@code period} is then {@code null}. Everything else — the rows, {@code q}, {@code order}, {@code scope},
 *       the pages — is the period's.</li>
 *   <li><b>Rows:</b> the targets of each post's latest {@code ok} assessment, grouped by the anchor text without
 *       case and without a leading {@code #} ({@code key}; FR-011a: {@code #orlen} and {@code Orlen} are one
 *       target, {@code Orlenu} another). A post counts once per key in {@code posts} and once in one of
 *       {@code bullish}, {@code bearish} and {@code other} (every other direction; {@code hedged} changes
 *       nothing; targets of one post with one key in different stances are {@code other}), so
 *       {@code posts = bullish + bearish + other}. {@code name} is the key's most frequent form, {@code kind} its
 *       most frequent kind.</li>
 *   <li><b>{@code q}:</b> a key matches when it contains {@code q} normalized as a key ({@code #ORLEN} finds
 *       {@code orlen} and {@code pkn orlen}); blank is no condition; at most 100 characters, no NUL.</li>
 *   <li><b>{@code order}:</b> {@code posts} — the most posts first (the default) — or {@code name}, both in
 *       Polish collation with the key last, a total order for the pages.</li>
 *   <li><b>{@code scope}:</b> {@code investment} (the default) or {@code all}. The rows are the same in both: the
 *       posts out of the investment scope have no targets (contract-v2.md D15). {@code scopeCounts} counts the
 *       posts of the period in each scope, with targets or without; with {@code q}, the posts with a target whose
 *       key matches, equal in both.</li>
 *   <li><b>Paging:</b> {@code page} from 0 to {@link PageLimits#MAX_PAGE}, {@code size} 1–100, default 50;
 *       {@code total} counts the rows after {@code q}, and a page past the end has no rows.</li>
 * </ul>
 *
 * An unknown {@code period}, {@code scope} or {@code order} (they take contract values only), a {@code day} in another
 * format or with a year outside 1–9999, {@code period} and {@code day} both given, a longer {@code q}, one with a NUL
 * character, or a page out of its bounds is a 400 {@code invalid_request}. One target of the catalogue
 * is its card, {@code GET /api/targets/card} (S-58, {@link #card}).
 */
@RestController
class TargetController {

	/** The period of a request with neither {@code period} nor {@code day}. */
	private static final TargetPeriod DEFAULT_PERIOD = TargetPeriod.LAST_7_DAYS;

	private final TargetCatalog catalog;

	private final Clock clock;

	TargetController(TargetCatalog catalog, Clock clock) {
		this.catalog = catalog;
		this.clock = clock;
	}

	@GetMapping("/api/targets")
	TargetPage list(@RequestParam(required = false) @Nullable TargetPeriod period,
			@RequestParam(required = false) @DateTimeFormat(pattern = PublicationDay.DAY) @Nullable LocalDate day,
			@RequestParam(defaultValue = "investment") PostScope scope,
			@RequestParam(required = false) @Size(max = PostFilter.MAX_QUERY_LENGTH) @Pattern(regexp = "[^\\x00]*") @Nullable String q,
			@RequestParam(defaultValue = "posts") TargetOrder order,
			@RequestParam(defaultValue = "0") @Min(0) @Max(PageLimits.MAX_PAGE) int page,
			@RequestParam(defaultValue = "50") @Min(1) @Max(PageLimits.MAX_SIZE) int size) {
		Days days = days(period, day);
		TargetCatalogPage found = catalog.page(days.from(), days.to(), PipelineRunService.ZONE, scope, q, order, page,
				size);
		return new TargetPage(found.items().stream().map(TargetItem::of).toList(), page, size, found.total(),
				days.period(), days.from(), days.to(), order, scope, found.counts());
	}

	/**
	 * A target's card (FR-038, S-58): one key of the catalogue in the same period and scope — its row, the counts of
	 * both scopes and its {@value TargetCatalog#CARD_STATEMENTS} newest posts with the author's stances on it
	 * ({@link TargetCatalog#card}).
	 *
	 * <ul>
	 *   <li><b>{@code key}:</b> required; normalized as a key ({@code #ORLEN} is {@code orlen}), which then has to be
	 *       non-empty and at most 100 characters. The key is equal, not contained: {@code orlen} is not
	 *       {@code pkn orlen}. A query parameter, not a path segment: a key may have a {@code /}
	 *       ({@code usd/pln}).</li>
	 *   <li><b>{@code period}</b> or <b>{@code day}</b>, and <b>{@code scope}:</b> as the catalogue's; the card is the
	 *       same in both scopes (contract-v2.md D15), and {@code scopeCounts} are the key's posts, equal in both.</li>
	 *   <li><b>Statements:</b> the key's posts newest first ({@code publishedAt}, then the id, both descending), each
	 *       with the author's different stances on the key in the order of the assessment's targets — a direction
	 *       and whether it is hedged (from the post's latest {@code ok} assessment; a direction without
	 *       assertiveness is not hedged).</li>
	 * </ul>
	 *
	 * A key no post of the period names is a card of zeros, named by the key, without a kind and statements, not a
	 * 404. A key longer than {@link TargetCatalog#MAX_KEY_LENGTH} or empty once normalized, an unknown
	 * {@code period} or {@code scope}, or a bad {@code day} or one with {@code period} (as the catalogue's) is a 400
	 * {@code invalid_request}.
	 */
	@GetMapping("/api/targets/card")
	TargetCard card(@RequestParam String key, @RequestParam(required = false) @Nullable TargetPeriod period,
			@RequestParam(required = false) @DateTimeFormat(pattern = PublicationDay.DAY) @Nullable LocalDate day,
			@RequestParam(defaultValue = "investment") PostScope scope) {
		if (key.length() > TargetCatalog.MAX_KEY_LENGTH) {
			throw new InvalidKeyException();
		}
		String normalized = AnchorText.normalize(key);
		if (normalized.isEmpty()) {
			throw new InvalidKeyException();
		}
		Days days = days(period, day);
		TargetCatalogCard found = catalog.card(days.from(), days.to(), PipelineRunService.ZONE, scope, normalized);
		List<TargetStatement> statements = found.statements().stream().map(TargetStatement::of).toList();
		TargetRow row = found.row();
		if (row == null) {
			return new TargetCard(normalized, normalized, null, days.period(), days.from(), days.to(), scope,
					found.counts(), 0, 0, 0, 0, statements);
		}
		return new TargetCard(normalized, row.name(), row.kind(), days.period(), days.from(), days.to(), scope,
				found.counts(), row.posts(), row.bullish(), row.bearish(), row.other(), statements);
	}

	/**
	 * The days a request asks for: {@code day} alone, or the {@code period} ({@link #DEFAULT_PERIOD} when neither is
	 * given) ending yesterday in Warsaw.
	 *
	 * @throws InvalidDayException when both are given, or {@code day} has a year outside 1–9999
	 */
	private Days days(@Nullable TargetPeriod period, @Nullable LocalDate day) {
		if (day != null) {
			if (period != null || PublicationDay.outOfRange(day)) {
				throw new InvalidDayException();
			}
			return new Days(null, day, day);
		}
		TargetPeriod applied = period == null ? DEFAULT_PERIOD : period;
		LocalDate to = LocalDate.ofInstant(clock.instant(), PipelineRunService.ZONE).minusDays(1);
		return new Days(applied, applied.from(to), to);
	}

	@ExceptionHandler(InvalidKeyException.class)
	ResponseEntity<ApiError> invalidKey() {
		return ApiError.response(ErrorCode.INVALID_REQUEST);
	}

	@ExceptionHandler(InvalidDayException.class)
	ResponseEntity<ApiError> invalidDay() {
		return ApiError.response(ErrorCode.INVALID_REQUEST);
	}

	/**
	 * The Warsaw days {@code [from, to]} of a request.
	 *
	 * @param period the period they are, {@code null} for one {@code day}
	 */
	private record Days(@Nullable TargetPeriod period, LocalDate from, LocalDate to) {
	}

	/**
	 * A {@code day} with a year outside 1–9999, or given together with {@code period}: a 400
	 * {@code invalid_request}.
	 */
	private static final class InvalidDayException extends RuntimeException {

		InvalidDayException() {
			super("invalid day");
		}

	}

	/** A card's {@code key} that is too long, or empty once normalized: a 400 {@code invalid_request}. */
	private static final class InvalidKeyException extends RuntimeException {

		InvalidKeyException() {
			super("invalid target key");
		}

	}

	/**
	 * A target's card.
	 *
	 * @param key the normalized key: the target's identity, and the {@code q} of the list of its posts
	 * @param name its most frequent form; the key when no post of the period names it
	 * @param kind its most frequent kind; {@code null} when no post of the period names it
	 * @param period the period asked for; {@code null} for one {@code day}
	 * @param from the period's first Warsaw day, or the day
	 * @param to the period's last Warsaw day — yesterday —, or the day
	 * @param scopeCounts the posts naming it in each scope, equal in both
	 * @param posts the posts naming it: {@code bullish + bearish + other}
	 * @param other the posts with any other stance on it, or with targets of it in different stances
	 * @param statements its newest posts, at most {@value TargetCatalog#CARD_STATEMENTS}
	 */
	record TargetCard(String key, String name, @Nullable TargetKind kind, @Nullable TargetPeriod period,
			LocalDate from, LocalDate to, PostScope scope, ScopeCounts scopeCounts, long posts, long bullish,
			long bearish, long other, List<TargetStatement> statements) {
	}

	/**
	 * A post naming the card's target, as the card shows it.
	 *
	 * @param channel the source's channel in the source's own spelling, without a prefix
	 * @param title {@code null} for a post without one (a Wykop entry)
	 * @param author {@code null} when the source gave none
	 * @param stances the author's different stances on the target, in the order of the assessment's targets
	 */
	record TargetStatement(UUID postId, Source source, String channel, ItemType itemType, Instant publishedAt,
			@Nullable String title, @Nullable String author, List<StatementStance> stances) {

		static TargetStatement of(TargetCatalogCard.Statement statement) {
			CardPost post = statement.post();
			return new TargetStatement(post.id(), post.source(), post.channel(), post.itemType(), post.publishedAt(),
					post.title(), post.author(),
					statement.stances().stream().map(stance -> new StatementStance(stance.direction(), stance.hedged()))
						.toList());
		}

	}

	/** An author's stance on the card's target: the direction, and whether it is hedged ("(ostrożnie)"). */
	record StatementStance(Direction direction, boolean hedged) {
	}

	/**
	 * A page of the catalogue.
	 *
	 * @param total the targets after {@code q}, on every page
	 * @param period the period asked for; {@code null} for one {@code day}
	 * @param from the period's first Warsaw day, or the day
	 * @param to the period's last Warsaw day — yesterday —, or the day
	 * @param scopeCounts the posts of each scope in the period or the day (with {@code q}: those with a matching
	 *     target)
	 */
	record TargetPage(List<TargetItem> items, int page, int size, long total, @Nullable TargetPeriod period,
			LocalDate from, LocalDate to, TargetOrder order, PostScope scope, ScopeCounts scopeCounts) {
	}

	/**
	 * One target of the catalogue ({@link TargetRow}).
	 *
	 * @param key the anchor text without case and without a leading {@code #}: the target's identity, and the
	 *     {@code q} of the list of its posts
	 * @param name its most frequent form
	 * @param posts the posts naming it: {@code bullish + bearish + other}
	 * @param other the posts with any other stance on it, or with targets of it in different stances
	 */
	record TargetItem(String key, String name, TargetKind kind, long posts, long bullish, long bearish, long other) {

		static TargetItem of(TargetRow row) {
			return new TargetItem(row.key(), row.name(), row.kind(), row.posts(), row.bullish(), row.bearish(),
					row.other());
		}

	}

}
