// /api/posts, /api/posts/{id}, /api/posts/{id}/raw, /api/admin/posts/failed and /api/admin/posts/restore — the
// contract of szczur-radar-api posts/api/*Controller.
import { apiFetch, apiFetchText } from './client'

/** The shared model's type of a post. */
export type ItemType = 'post' | 'link' | 'comment'

/** Failed assessment attempts after which a post is dead: szczur-radar-api posts/Post.MAX_ASSESSMENT_ATTEMPTS. */
export const MAX_ASSESSMENT_ATTEMPTS = 3

/**
 * The API's largest `page` of any list (szczur-radar-api `PageLimits.MAX_PAGE`, `Integer.MAX_VALUE / 100`): a
 * page's offset is an int in the database query, so a page above it is a 400.
 */
export const MAX_PAGE = 21474836

/** The API's largest `size` of any list (szczur-radar-api `PageLimits.MAX_SIZE`). */
export const MAX_PAGE_SIZE = 100

/** The `size` the feed asks for. */
export const FEED_PAGE_SIZE = 50

/** The `size` the list of failed posts asks for. */
export const FAILED_PAGE_SIZE = 50

export type Relevance = 'investment_related' | 'not_investment_related' | 'unclear'

/** `target.kind` (contract V2 §3), in the contract's order; also the options of the feed filter. */
export const TARGET_KINDS = ['company', 'asset', 'sector', 'macro_topic', 'other', 'unknown'] as const
export type TargetKind = (typeof TARGET_KINDS)[number]

/** `stance.direction` (contract V2 §3), in the contract's order; also the options of the feed filter. */
export const DIRECTIONS = ['bullish', 'bearish', 'neutral', 'mixed', 'not_expressed', 'unclear'] as const
export type Direction = (typeof DIRECTIONS)[number]

export type Flag = 'missing_context' | 'possible_sarcasm' | 'insufficient_content' | 'extraction_limit'
export type Modifier = 'humor' | 'promotion'
export type ClaimKind = 'factual_claim' | 'opinion' | 'investment_thesis' | 'question' | 'trade_action'
export type Attribution = 'author' | 'reported' | 'unclear'
export type Reference = 'explicit' | 'contextual' | 'ambiguous' | 'unresolved'
/** `stance.assertiveness`; the field is `Assertiveness | null`, `null` where the direction has none (table §7.2). */
export type Assertiveness = 'hedged' | 'unhedged'

/** `quote.document`: the input document a quote points to (not the DOM's `Document`). */
export type QuoteDocument = 'item' | 'parent_post' | 'parent_comment'
/** `quote.field`: the text field of the quoted document. */
export type QuoteField = 'title' | 'body'

/** A verbatim fragment of one text field of the input (contract V2 §3, §10). */
export interface Quote {
  document: QuoteDocument
  field: QuoteField
  quote: string
}

/** The author's stance on one target; `claim_ids` are the claims it rests on (contract V2 §3, §7). */
export interface Stance {
  direction: Direction
  assertiveness: Assertiveness | null
  claim_ids: string[]
}

/** A target of the assessment with the author's stance (contract V2 §3). */
export interface Target {
  id: string
  kind: TargetKind
  anchor: Quote
  stance: Stance
  reference: Reference
}

/** What the author states, with one quote from the post; a general claim has no `target_ids` (contract V2 §3). */
export interface Claim {
  id: string
  kind: ClaimKind
  attribution: Attribution
  target_ids: string[]
  evidence: Quote
  statement: string
}

/** The model's output, contract V2 — szczur-radar-api agents/assessor/contract/AssessmentOutputV2. */
export interface AssessmentOutput {
  relevance: Relevance
  modifiers: Modifier[]
  targets: Target[]
  claims: Claim[]
  flags: Flag[]
}

/** What produced an assessment — agents/assessor/Provenance.Source. */
export type ResultSource = 'model' | 'prefilter'

export interface PostItem {
  id: string
  /** The source the post came from: `wykop` or `reddit`. */
  source: string
  /** The source's channel in the source's own spelling, without a prefix: `gielda`, `ValueInvesting`. */
  channel: string
  itemType: ItemType
  publishedAt: string
  title: string | null
  body: string | null
  author: string | null
  webUrl: string | null
  assessment: {
    output: AssessmentOutput
    /** `prefilter` for a post without content, decided without the model. */
    resultSource: ResultSource
    assessedAt: string
  } | null
}

export interface Page<T> {
  items: T[]
  page: number
  size: number
  total: number
}

/**
 * A post's stage — posts/PostStage. The failed list gives only `stored` (when the post is on hold), `failed` and
 * `dead`.
 */
export type PostStage = 'stored' | 'assessing' | 'assessed' | 'failed' | 'dead'

/** The LLM provider of an attempt — llm/Provider. */
export type Provider = 'gemini' | 'deepseek' | 'openrouter'

/** Why an assessment attempt failed — szczur-radar-api agents/assessor/validation/FailureClass. */
export type FailureClass =
  | 'provider_error'
  | 'timeout'
  | 'invalid_structured_output'
  | 'schema_violation'
  | 'invalid_reference'
  | 'fabricated_evidence'
  | 'domain_invariant_violation'

/**
 * A post of the failed list: `failed` (attempts left, retryable), `dead` (no attempts left) or `stored` on hold
 * (`technicalFailures` reached the limit, so the retry run no longer takes it; an admin's retry does). A
 * `failed` post may have technical failures too, and be on hold.
 */
export interface FailedPost {
  id: string
  /** The source the post came from: `wykop` or `reddit`. */
  source: string
  /** The source's channel in the source's own spelling, without a prefix: `gielda`, `ValueInvesting`. */
  channel: string
  itemType: ItemType
  publishedAt: string
  title: string | null
  body: string | null
  webUrl: string | null
  stage: PostStage
  assessmentAttempts: number
  lastAttempt: {
    failureClass: FailureClass | null
    violations: { failureClass: FailureClass; rule: string; path: string; message: string }[]
    assessedAt: string
    provider: Provider | null
    model: string | null
  } | null
  /** Errors of our code or single provider outages in a row since the last stored assessment. */
  technicalFailures: number
  /** The message of the latest of `technicalFailures`. */
  lastTechnicalError: string | null
  /** The retry run no longer takes the post; never true for a dead one. */
  onHold: boolean
}

/**
 * The feed filter (FR-011a): one target of the latest assessment meets every given condition. `target` is a target's
 * key as `/api/targets` gives it, matched exactly: the target's key equals it, so the list holds the posts a target's
 * card counts. `q` is contained in the target's quote (case-insensitive, at most 100 characters); an absent key is no
 * condition.
 * `from` and `to` (FR-035) are days of publication in the Warsaw calendar (`yyyy-MM-dd`), both inclusive, each
 * optional: the post's `publishedAt` falls on one of the days from `from` to `to`.
 * `search` (FR-036) is the words of the search in the title and body: the post holds every word as a fragment of its title
 * or body, whatever the case and the Polish letters, at most 10 words and 100 characters; blank is no condition. It is
 * a field of the request only, never of an answer.
 * `order` (FR-008) is the order of the list when it is not the default: only `oldest` has a value, no key is `newest`.
 */
export interface PostFilter {
  search?: string
  target?: string
  q?: string
  kind?: TargetKind
  direction?: Direction
  from?: string
  to?: string
  order?: Exclude<PostOrder, 'newest'>
}

/**
 * Which assessed posts a list shows (FR-007) — szczur-radar-api posts/PostScope: `investment` leaves out the posts
 * the prefilter decided and those not investment related; `all` shows every assessed post.
 */
export type PostScope = 'investment' | 'all'

/**
 * The order of the feed (FR-008) — szczur-radar-api posts/PostOrder: `newest` (the default) the newest first, `oldest`
 * the oldest first, equal times by the id in the same direction; the counts are the same in both.
 */
export type PostOrder = 'newest' | 'oldest'

/** The orders of the feed, in the API's order; the default first. */
export const POST_ORDERS = ['newest', 'oldest'] as const satisfies readonly PostOrder[]

/** How many posts each scope has after the same filter — szczur-radar-api posts/ScopeCounts. */
export interface ScopeCounts {
  investment: number
  all: number
}

/**
 * A page of the feed: `total` counts the posts of `scope`, `scopeCounts` those of both scopes; `order` is the order
 * applied (an older API, during a deploy, answers without it, so the SPA never draws from it).
 */
export interface PostPage extends Page<PostItem> {
  scope: PostScope
  order: PostOrder
  scopeCounts: ScopeCounts
}

/**
 * The feed: assessed posts of `scope`, newest first, or oldest first with `filter.order`. `page` from 0; only the given
 * keys of `filter` are sent (the default order none, so its request is as without an order), and the scope always.
 */
export function fetchPosts(
  page: number,
  size = FEED_PAGE_SIZE,
  filter: PostFilter = {},
  scope: PostScope = 'investment',
): Promise<PostPage> {
  const params = new URLSearchParams({ page: String(page), size: String(size) })
  if (filter.search) params.set('search', filter.search)
  if (filter.target) params.set('target', filter.target)
  if (filter.q) params.set('q', filter.q)
  if (filter.kind) params.set('kind', filter.kind)
  if (filter.direction) params.set('direction', filter.direction)
  if (filter.from) params.set('from', filter.from)
  if (filter.to) params.set('to', filter.to)
  if (filter.order) params.set('order', filter.order)
  params.set('scope', scope)
  return apiFetch<PostPage>(`/api/posts?${params}`)
}

/** One assessed post, shaped like a feed item; 404 `post_not_found` for any other id, 400 for a malformed one. */
export function fetchPost(id: string): Promise<PostItem> {
  return apiFetch<PostItem>(`/api/posts/${encodeURIComponent(id)}`)
}

/** The post's source item exactly as fetched, as indented JSON text; the same 404 and 400 as `fetchPost`. */
export function fetchPostRaw(id: string): Promise<string> {
  return apiFetchText(`/api/posts/${encodeURIComponent(id)}/raw`)
}

/** Failed, dead and on-hold posts with their latest attempt and technical error (admin). */
export function fetchFailedPosts(page = 0, size = FAILED_PAGE_SIZE): Promise<Page<FailedPost>> {
  return apiFetch<Page<FailedPost>>(`/api/admin/posts/failed?page=${page}&size=${size}`)
}

/** The answer of a restore: how many of the named posts were dead and are restored now. */
export interface RestoreResult {
  restored: number
}

/**
 * Restores the given dead posts for assessment (admin, 1–100 ids): each that is still dead becomes `stored` with
 * no attempts, and the next run assesses it; any other id stays as it is. `restored` counts the restored ones.
 */
export function restorePosts(postIds: string[]): Promise<RestoreResult> {
  return apiFetch<RestoreResult>('/api/admin/posts/restore', {
    method: 'POST',
    body: JSON.stringify({ postIds }),
  })
}
