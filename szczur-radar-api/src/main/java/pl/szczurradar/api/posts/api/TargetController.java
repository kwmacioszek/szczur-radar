package pl.szczurradar.api.posts.api;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import pl.szczurradar.api.agents.assessor.contract.TargetKind;
import pl.szczurradar.api.config.PageLimits;
import pl.szczurradar.api.pipeline.PipelineRunService;
import pl.szczurradar.api.posts.PostFilter;
import pl.szczurradar.api.posts.PostScope;
import pl.szczurradar.api.posts.ScopeCounts;
import pl.szczurradar.api.posts.TargetCatalog;
import pl.szczurradar.api.posts.TargetCatalogPage;
import pl.szczurradar.api.posts.TargetOrder;
import pl.szczurradar.api.posts.TargetPeriod;
import pl.szczurradar.api.posts.TargetRow;
import pl.szczurradar.api.posts.TargetTally;

/**
 * The catalogue of targets (FR-037, FR-038, S-57): the targets of the posts of a period with how many posts name
 * each and the authors' stances on it ({@link TargetCatalog}, {@link TargetTally}). Any logged-in user
 * (deny-by-default in {@code SecurityConfig}). Read only.
 *
 * <ul>
 *   <li><b>Period:</b> whole Warsaw calendar days ending yesterday (from the injected clock), both included:
 *       {@code yesterday} — D-1, {@code 7d} — D-7…D-1 (the default), {@code 30d} — D-30…D-1; a post is in it by
 *       its {@code publishedAt}. Today is never in it: the night's run fetches D-2…D-1, so today's posts come only
 *       from an admin's run.</li>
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
 * An unknown {@code period}, {@code scope} or {@code order} (they take contract values only), a longer {@code q},
 * one with a NUL character, or a page out of its bounds is a 400 {@code invalid_request}.
 */
@RestController
class TargetController {

	private final TargetCatalog catalog;

	private final Clock clock;

	TargetController(TargetCatalog catalog, Clock clock) {
		this.catalog = catalog;
		this.clock = clock;
	}

	@GetMapping("/api/targets")
	TargetPage list(@RequestParam(defaultValue = "7d") TargetPeriod period,
			@RequestParam(defaultValue = "investment") PostScope scope,
			@RequestParam(required = false) @Size(max = PostFilter.MAX_QUERY_LENGTH) @Pattern(regexp = "[^\\x00]*") @Nullable String q,
			@RequestParam(defaultValue = "posts") TargetOrder order,
			@RequestParam(defaultValue = "0") @Min(0) @Max(PageLimits.MAX_PAGE) int page,
			@RequestParam(defaultValue = "50") @Min(1) @Max(PageLimits.MAX_SIZE) int size) {
		LocalDate to = LocalDate.ofInstant(clock.instant(), PipelineRunService.ZONE).minusDays(1);
		LocalDate from = period.from(to);
		TargetCatalogPage found = catalog.page(from, to, PipelineRunService.ZONE, scope, q, order, page, size);
		return new TargetPage(found.items().stream().map(TargetItem::of).toList(), page, size, found.total(), period,
				from, to, order, scope, found.counts());
	}

	/**
	 * A page of the catalogue.
	 *
	 * @param total the targets after {@code q}, on every page
	 * @param from the period's first Warsaw day
	 * @param to the period's last Warsaw day: yesterday
	 * @param scopeCounts the posts of each scope in the period (with {@code q}: those with a matching target)
	 */
	record TargetPage(List<TargetItem> items, int page, int size, long total, TargetPeriod period, LocalDate from,
			LocalDate to, TargetOrder order, PostScope scope, ScopeCounts scopeCounts) {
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
