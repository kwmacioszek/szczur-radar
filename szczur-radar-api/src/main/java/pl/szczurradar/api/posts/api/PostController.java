package pl.szczurradar.api.posts.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;

import pl.szczurradar.api.agents.assessor.Provenance;
import pl.szczurradar.api.agents.assessor.contract.AssessmentOutputV2;
import pl.szczurradar.api.agents.assessor.contract.Direction;
import pl.szczurradar.api.agents.assessor.contract.ItemType;
import pl.szczurradar.api.agents.assessor.contract.TargetKind;
import pl.szczurradar.api.config.ApiError;
import pl.szczurradar.api.config.ErrorCode;
import pl.szczurradar.api.config.PageLimits;
import pl.szczurradar.api.pipeline.PipelineRunService;
import pl.szczurradar.api.posts.Assessment;
import pl.szczurradar.api.posts.AssessmentRepository;
import pl.szczurradar.api.posts.FeedPage;
import pl.szczurradar.api.posts.Post;
import pl.szczurradar.api.posts.PostFilter;
import pl.szczurradar.api.posts.PostNotFoundException;
import pl.szczurradar.api.posts.PostOrder;
import pl.szczurradar.api.posts.PostRepository;
import pl.szczurradar.api.posts.PostScope;
import pl.szczurradar.api.posts.PostStage;
import pl.szczurradar.api.posts.ScopeCounts;
import pl.szczurradar.api.raw.RawPayloadStore;
import pl.szczurradar.api.sources.Source;

/**
 * The feed (US-01, FR-006, FR-007): assessed posts, newest first or oldest first (FR-008), each with its latest
 * {@code ok} assessment, optionally filtered by that assessment (FR-011a), by the day of publication (FR-035) and by
 * words of its title and body (FR-036); and one assessed post (US-01, FR-009, its original's link FR-010) with its
 * source's raw payload (FR-009). Any logged-in user (deny-by-default in {@code SecurityConfig}).
 */
@RestController
public class PostController {

	/**
	 * Reads a raw payload for display without changing a value: decimals as {@code BigDecimal} (never
	 * rounded through {@code double}, trailing zeros kept), integers of any size exact.
	 */
	private static final JsonMapper RAW_JSON = JsonMapper.builder()
		.enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
		.disable(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES)
		.build();

	/**
	 * The format of {@code from} and {@code to}: exactly {@code yyyy-MM-dd}. Spring parses a pattern strictly, so
	 * an offset ({@code 2026-10-11Z}, which {@code ISO.DATE} would take) or a one-digit month is a type mismatch.
	 */
	private static final String DAY = "uuuu-MM-dd";

	/**
	 * The latest year {@code from} and {@code to} may have; the earliest is 1. The pattern takes signed years up to
	 * {@link LocalDate#MAX}, whose next day throws and whose instant Postgres' {@code timestamptz} cannot hold — a
	 * 500 instead of a 400. Four digits, as the SPA's date field gives. The SPA's copy is {@code dayMaxYear} in
	 * {@code rules.json} ({@code SpaRulesTest}).
	 */
	public static final int MAX_YEAR = 9999;

	private final PostRepository posts;

	private final AssessmentRepository assessments;

	private final RawPayloadStore rawPayloads;

	PostController(PostRepository posts, AssessmentRepository assessments, RawPayloadStore rawPayloads) {
		this.posts = posts;
		this.assessments = assessments;
		this.rawPayloads = rawPayloads;
	}

	/**
	 * {@code page} from 0 to {@link PageLimits#MAX_PAGE} (more is a 400 {@code invalid_request}, an offset the
	 * database cannot take); {@code size} 1–100, default 50. {@code order} ({@link PostOrder}, FR-008):
	 * {@code newest} — the default — orders by {@code publishedAt} then id, newest first; {@code oldest} by the same
	 * two, oldest first; the counts are the same in both. {@code scope} ({@link PostScope}, FR-007):
	 * {@code investment} — the default — leaves out the posts whose latest {@code ok} assessment the prefilter made or
	 * found {@code not_investment_related}; {@code all} keeps every assessed post. The filter (FR-011a;
	 * {@link PostRepository#findAssessedPage}) keeps the posts whose latest {@code ok} assessment has one target
	 * meeting every given condition: {@code q} — its {@code anchor.quote} contains the text, case-insensitively (white
	 * space at both ends ignored; blank = no condition; at most 100 characters); {@code kind} — its kind;
	 * {@code direction} — the direction of the author's stance on it. {@code order}, {@code scope}, {@code kind} and
	 * {@code direction} take contract values ({@code oldest}, {@code all}, {@code macro_topic}, {@code bullish}); an
	 * empty {@code order} or {@code scope} is its default. {@code from} and {@code to} are days of publication in the
	 * Warsaw calendar ({@link PipelineRunService#ZONE}), {@code yyyy-MM-dd}, both inclusive
	 * and each optional (empty = no bound; one day is {@code from} = {@code to}); no limit on the range's length,
	 * and a day to come gives an empty page. An unknown value, a longer {@code q} or one with a NUL character
	 * (which Postgres text cannot hold), a day in another format or with a year outside 1–9999, or {@code from}
	 * after {@code to} is a 400 {@code invalid_request}. {@code total} counts the posts of the scope applied after
	 * the filter, and {@code scopeCounts} those of both scopes after the same filter.
	 * <p>
	 * {@code search} (FR-036) keeps the posts whose title or body contains every word of it, each as a part of a word
	 * or more, ignoring case and Polish letters ({@code zabka} finds {@code ŻABKA}, {@code orlen} finds
	 * {@code Orlenu}); the words are split at white space (§10 set), in any order, and need not stand together or in
	 * the same field. It holds together with every other condition (AND); without a target condition the two scope
	 * counts may differ. Blank is no condition; at most 100 characters, without a NUL, and at most
	 * {@value PostFilter#MAX_SEARCH_WORDS} words, else a 400 {@code invalid_request}.
	 */
	@GetMapping("/api/posts")
	PostPage list(@RequestParam(defaultValue = "0") @Min(0) @Max(PageLimits.MAX_PAGE) int page,
			@RequestParam(defaultValue = "50") @Min(1) @Max(PageLimits.MAX_SIZE) int size,
			@RequestParam(required = false) @Size(max = PostFilter.MAX_QUERY_LENGTH) @Pattern(regexp = "[^\\x00]*") @Nullable String q,
			@RequestParam(required = false) @Nullable TargetKind kind,
			@RequestParam(required = false) @Nullable Direction direction,
			@RequestParam(required = false) @DateTimeFormat(pattern = DAY) @Nullable LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(pattern = DAY) @Nullable LocalDate to,
			@RequestParam(defaultValue = "investment") PostScope scope,
			@RequestParam(defaultValue = "newest") PostOrder order,
			@RequestParam(required = false) @Size(max = PostFilter.MAX_QUERY_LENGTH) @Pattern(regexp = "[^\\x00]*") @Nullable String search) {
		if (outOfRange(from) || outOfRange(to) || (from != null && to != null && from.isAfter(to))) {
			throw new InvalidDaysException();
		}
		Instant publishedFrom = from == null ? null : from.atStartOfDay(PipelineRunService.ZONE).toInstant();
		Instant publishedBefore = to == null ? null : to.plusDays(1).atStartOfDay(PipelineRunService.ZONE).toInstant();
		PostFilter filter = new PostFilter(q, kind, direction, publishedFrom, publishedBefore, search);
		if (filter.searchWords().size() > PostFilter.MAX_SEARCH_WORDS) {
			throw new TooManySearchWordsException();
		}
		FeedPage found = posts.findAssessedPage(filter, scope, order, page, size);
		Map<UUID, Assessment> latestOk = assessments.findLatestOk(found.posts().stream().map(Post::getId).toList())
			.stream()
			.collect(Collectors.toMap(Assessment::getPostId, Function.identity()));
		return new PostPage(found.posts().stream().map(post -> PostItem.of(post, latestOk.get(post.getId()))).toList(),
				page, size, found.counts().of(scope), scope, order, found.counts());
	}

	/** One assessed post, as an item of the feed. */
	@GetMapping("/api/posts/{id}")
	PostItem detail(@PathVariable UUID id) {
		Post post = assessed(id);
		return PostItem.of(post, assessments.findLatestOk(List.of(id)).stream().findFirst().orElse(null));
	}

	/**
	 * The raw payload of one assessed post, indented for reading: the values are unchanged, though a number may
	 * change notation and an escape comes back as its character. Bytes with an explicit JSON type, so neither a
	 * message converter nor a charset default changes the content.
	 */
	@GetMapping("/api/posts/{id}/raw")
	ResponseEntity<byte[]> raw(@PathVariable UUID id) {
		byte[] stored = rawPayloads.load(assessed(id).getRawPayload());
		byte[] indented = RAW_JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(RAW_JSON.readTree(stored));
		return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(indented);
	}

	@ExceptionHandler(PostNotFoundException.class)
	ResponseEntity<ApiError> notFound() {
		return ApiError.response(ErrorCode.POST_NOT_FOUND);
	}

	@ExceptionHandler(InvalidDaysException.class)
	ResponseEntity<ApiError> invalidDays() {
		return ApiError.response(ErrorCode.INVALID_REQUEST);
	}

	@ExceptionHandler(TooManySearchWordsException.class)
	ResponseEntity<ApiError> tooManySearchWords() {
		return ApiError.response(ErrorCode.INVALID_REQUEST);
	}

	/** Whether {@code day} is given and its year is outside 1–{@value #MAX_YEAR}. */
	private static boolean outOfRange(@Nullable LocalDate day) {
		return day != null && (day.getYear() < 1 || day.getYear() > MAX_YEAR);
	}

	/** The post {@code id} if it is assessed; an unknown id and any other stage are alike not found. */
	private Post assessed(UUID id) {
		return posts.findById(id)
			.filter(post -> post.getStage() == PostStage.ASSESSED)
			.orElseThrow(() -> new PostNotFoundException(id));
	}

	/**
	 * The feed's {@code from} or {@code to} with a year outside 1–{@value #MAX_YEAR}, or {@code from} after
	 * {@code to}: a 400 {@code invalid_request}.
	 */
	private static final class InvalidDaysException extends RuntimeException {

		InvalidDaysException() {
			super("invalid days of publication");
		}

	}

	/** The feed's {@code search} with more than {@value PostFilter#MAX_SEARCH_WORDS} words: a 400 {@code invalid_request}. */
	private static final class TooManySearchWordsException extends RuntimeException {

		TooManySearchWordsException() {
			super("too many search words");
		}

	}

	/**
	 * A page of the feed.
	 *
	 * @param total the posts of {@code scope} after the filter: {@code scopeCounts} of {@code scope}
	 * @param scope the scope applied
	 * @param order the order applied: the counts are the same in both
	 * @param scopeCounts the posts of each scope after the same filter
	 */
	record PostPage(List<PostItem> items, int page, int size, long total, PostScope scope, PostOrder order,
			ScopeCounts scopeCounts) {
	}

	/**
	 * One post of the feed.
	 *
	 * @param source the {@link Source} it came from: {@code wykop} or {@code reddit}
	 * @param channel the source's channel in the source's own spelling, without a prefix: {@code gielda},
	 *     {@code ValueInvesting}
	 * @param itemType the shared model's type: {@code post}, {@code link} or {@code comment}
	 * @param assessment its latest {@code ok} assessment; {@code null} only if none was found (should not happen
	 *     for an assessed post)
	 */
	record PostItem(UUID id, Source source, String channel, ItemType itemType, Instant publishedAt,
			@Nullable String title, @Nullable String body, @Nullable String author, @Nullable String webUrl,
			@Nullable AssessmentView assessment) {

		static PostItem of(Post post, @Nullable Assessment assessment) {
			return new PostItem(post.getId(), post.getSource(), post.getChannel(), post.getItemType(),
					post.getPublishedAt(), post.getTitle(), post.getBody(), post.getAuthor(), post.getWebUrl(),
					assessment == null ? null : AssessmentView.of(assessment));
		}

	}

	/**
	 * The assessment shown in the feed: the contract V2 output and where it came from.
	 *
	 * @param resultSource {@code model}, or {@code prefilter} for a post without content (§11)
	 */
	record AssessmentView(AssessmentOutputV2 output, Provenance.Source resultSource, Instant assessedAt) {

		static AssessmentView of(Assessment assessment) {
			Provenance provenance = assessment.getProvenance();
			return new AssessmentView(assessment.getOutput(), provenance.source(), provenance.assessedAt());
		}

	}

}
