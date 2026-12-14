// The full bodies of the shared API responses as typed TS literals, the other half of the JSON files next to this one:
// one sample per file, each named in SAMPLES by its file. The API's integration tests compare each real body, masked,
// with its file (ContractFiles); shapes.test.ts finds every file, requires its sample here and compares the two, and
// the type annotations make vue-tsc reject a field the type does not know. A field added in Java therefore changes the
// file (the integration test prints the new body), this sample and the TS type together, in one PR.
//
// Masks, as in the files: a UUID is '<uuid>', an ISO-8601 instant is '<instant>'; every other value is literal.
import type { ActivationLookup } from '../api/activation'
import type { User } from '../api/auth'
import type { Freshness } from '../api/freshness'
import type { NotificationList } from '../api/notifications'
import type { DayOverview } from '../api/overview'
import type { MissingDays, Run, SourceState } from '../api/pipeline'
import type { FailedPost, Page, PostItem, PostPage, RestoreResult } from '../api/posts'
import type { QualityWindow } from '../api/quality'
import type { TargetCard, TargetPage } from '../api/targets'

/** A range run of the daily cron that ended partial: one source failed, elements were skipped, a post died. */
export const sampleRun: Run = {
  id: '<uuid>',
  kind: 'range',
  status: 'partial',
  interruptionCause: null,
  needsAttention: true,
  attentionReasons: ['source_failed', 'dead_posts', 'processing_errors', 'skipped'],
  scheduled: true,
  rangeFrom: '<instant>',
  rangeTo: '<instant>',
  sources: ['wykop', 'reddit'],
  requestedPostIds: null,
  createdAt: '<instant>',
  startedAt: '<instant>',
  finishedAt: '<instant>',
  lastActivityAt: '<instant>',
  fetched: 12,
  newPosts: 10,
  assessedOk: 8,
  assessedFailed: 1,
  processingErrors: 1,
  dead: 1,
  skipped: 2,
  sourcesFailed: 1,
  sourcesEmpty: 0,
  llmRetries: 3,
  flexFallbacks: 1,
  inFlight: 0,
  error: 'reddit failed: IllegalStateException: 503',
  steps: [
    {
      step: 'fetch',
      status: 'succeeded',
      startedAt: '<instant>',
      finishedAt: '<instant>',
      itemsIn: null,
      itemsOut: 12,
      error: null,
    },
    {
      step: 'store',
      status: 'succeeded',
      startedAt: '<instant>',
      finishedAt: '<instant>',
      itemsIn: 10,
      itemsOut: 10,
      error: null,
    },
    {
      step: 'select',
      status: 'succeeded',
      startedAt: '<instant>',
      finishedAt: '<instant>',
      itemsIn: 10,
      itemsOut: 10,
      error: null,
    },
    {
      step: 'assess',
      status: 'succeeded',
      startedAt: '<instant>',
      finishedAt: '<instant>',
      itemsIn: 10,
      itemsOut: 8,
      error: null,
    },
  ],
  sourceResults: [
    {
      source: 'wykop',
      status: 'succeeded',
      fetched: 12,
      skipped: 2,
      error: null,
      finishedAt: '<instant>',
    },
    {
      source: 'reddit',
      status: 'failed',
      fetched: 0,
      skipped: 0,
      error: 'IllegalStateException: 503',
      finishedAt: '<instant>',
    },
  ],
}

/** An assessed post with a bullish target resting on an author's claim and a target with only a reported one. */
export const samplePost: PostItem = {
  id: '<uuid>',
  source: 'wykop',
  channel: 'gielda',
  itemType: 'post',
  publishedAt: '<instant>',
  title: 'XTB i CDR po wynikach',
  body: 'XTB po wynikach poleci w górę, dokupuję.\nAnalityk pisze, że CDR spadnie.\n#gielda ',
  author: 'uzytkownik1',
  webUrl: 'https://wykop.pl/wpis/12345',
  assessment: {
    output: {
      relevance: 'investment_related',
      modifiers: [],
      targets: [
        {
          id: 't1',
          kind: 'company',
          anchor: { document: 'item', field: 'body', quote: 'XTB' },
          stance: { direction: 'bullish', assertiveness: 'unhedged', claim_ids: ['c1'] },
          reference: 'explicit',
        },
        {
          id: 't2',
          kind: 'company',
          anchor: { document: 'item', field: 'body', quote: 'CDR' },
          stance: { direction: 'not_expressed', assertiveness: null, claim_ids: [] },
          reference: 'explicit',
        },
      ],
      claims: [
        {
          id: 'c1',
          kind: 'investment_thesis',
          attribution: 'author',
          target_ids: ['t1'],
          evidence: { document: 'item', field: 'body', quote: 'XTB po wynikach poleci w górę' },
          statement: 'Teza testowa.',
        },
        {
          id: 'c2',
          kind: 'investment_thesis',
          attribution: 'reported',
          target_ids: ['t2'],
          evidence: { document: 'item', field: 'body', quote: 'Analityk pisze, że CDR spadnie' },
          statement: 'Teza testowa.',
        },
      ],
      flags: [],
    },
    resultSource: 'model',
    assessedAt: '<instant>',
  },
}

/** Both sources with an update, in the API's order. */
export const sampleFreshness: Freshness = {
  sources: [
    { source: 'wykop', lastUpdatedAt: '<instant>' },
    { source: 'reddit', lastUpdatedAt: '<instant>' },
  ],
}

/** The logged-in account (POST /api/auth/login and GET /api/auth/me answer the same shape). */
export const sampleUser: User = {
  id: '<uuid>',
  email: 'contract@szczur.test',
  role: 'admin',
}

/** The account a valid activation link sets a password for (POST /api/auth/activation/lookup). */
export const sampleActivationLookup: ActivationLookup = {
  email: 'contract@szczur.test',
}

/**
 * An admin's notifications (GET /api/admin/notifications), newest first: an unread one about a run interrupted by a
 * deploy, with its cause and error, and a read one about a partial run with a dead post and neither.
 */
export const sampleNotifications: NotificationList = {
  unread: 1,
  items: [
    {
      id: '<uuid>',
      kind: 'run_attention',
      createdAt: '<instant>',
      readAt: null,
      run: {
        id: '<uuid>',
        kind: 'retry',
        status: 'interrupted',
        interruptionCause: 'deploy',
        attentionReasons: ['interrupted'],
        finishedAt: '<instant>',
        assessedFailed: 2,
        dead: 1,
        processingErrors: 3,
        skipped: 4,
        error: 'interrupted: a new deployment took over',
      },
    },
    {
      id: '<uuid>',
      kind: 'run_attention',
      createdAt: '<instant>',
      readAt: '<instant>',
      run: {
        id: '<uuid>',
        kind: 'retry',
        status: 'partial',
        interruptionCause: null,
        attentionReasons: ['dead_posts'],
        finishedAt: '<instant>',
        assessedFailed: 1,
        dead: 1,
        processingErrors: 0,
        skipped: 0,
        error: null,
      },
    },
  ],
}

/** A notification the API no longer finds the run of: `run` is null. */
export const sampleNotificationsWithoutRun: NotificationList = {
  unread: 1,
  items: [
    {
      id: '<uuid>',
      kind: 'run_attention',
      createdAt: '<instant>',
      readAt: null,
      run: null,
    },
  ],
}

/** Every registered source in the API's order (GET /api/admin/pipeline-runs/sources): Wykop configured, Reddit not. */
export const sampleSources: SourceState[] = [
  { source: 'wykop', configured: true },
  { source: 'reddit', configured: false },
]

/** The days without data (GET /api/admin/pipeline-runs/missing-days): one missing Reddit only, one missing both. */
export const sampleMissingDays: MissingDays = {
  from: '2026-10-09',
  to: '2026-10-22',
  days: [
    { day: '2026-10-19', sources: ['reddit'] },
    { day: '2026-10-20', sources: ['wykop', 'reddit'] },
  ],
}

/**
 * The 202 of a started range with leftovers (POST /api/admin/pipeline-runs): the retry run, then the range run, both
 * queued, so nothing has started and neither has a step or a source result.
 */
export const sampleStartedRuns: Run[] = [
  {
    id: '<uuid>',
    kind: 'retry',
    status: 'queued',
    interruptionCause: null,
    needsAttention: false,
    attentionReasons: [],
    scheduled: false,
    rangeFrom: null,
    rangeTo: null,
    sources: [],
    requestedPostIds: null,
    createdAt: '<instant>',
    startedAt: null,
    finishedAt: null,
    lastActivityAt: null,
    fetched: 0,
    newPosts: 0,
    assessedOk: 0,
    assessedFailed: 0,
    processingErrors: 0,
    dead: 0,
    skipped: 0,
    sourcesFailed: 0,
    sourcesEmpty: 0,
    llmRetries: 0,
    flexFallbacks: 0,
    inFlight: 0,
    error: null,
    steps: [],
    sourceResults: [],
  },
  {
    id: '<uuid>',
    kind: 'range',
    status: 'queued',
    interruptionCause: null,
    needsAttention: false,
    attentionReasons: [],
    scheduled: false,
    rangeFrom: '<instant>',
    rangeTo: '<instant>',
    sources: ['wykop'],
    requestedPostIds: null,
    createdAt: '<instant>',
    startedAt: null,
    finishedAt: null,
    lastActivityAt: null,
    fetched: 0,
    newPosts: 0,
    assessedOk: 0,
    assessedFailed: 0,
    processingErrors: 0,
    dead: 0,
    skipped: 0,
    sourcesFailed: 0,
    sourcesEmpty: 0,
    llmRetries: 0,
    flexFallbacks: 0,
    inFlight: 0,
    error: null,
    steps: [],
    sourceResults: [],
  },
]

/**
 * A page of the feed in the scope all (GET /api/posts?page=0&size=10&scope=all), in the default order, newest first
 * (`order` `newest`): a model's assessment
 * with a modifier and a flag, a comment without a title, an author or an address, a post the model found not
 * investment related, and a Reddit link without a body that the prefilter assessed.
 */
export const samplePostsPage: PostPage = {
  items: [
    {
      id: '<uuid>',
      source: 'wykop',
      channel: 'gielda',
      itemType: 'post',
      publishedAt: '<instant>',
      title: 'XTB i CDR po wynikach',
      body: 'XTB po wynikach poleci w górę, dokupuję.\nAnalityk pisze, że CDR spadnie.\n#gielda ',
      author: 'uzytkownik1',
      webUrl: 'https://wykop.pl/wpis/12345',
      assessment: {
        output: {
          relevance: 'investment_related',
          modifiers: ['humor'],
          targets: [
            {
              id: 't1',
              kind: 'company',
              anchor: {
                document: 'item',
                field: 'body',
                quote: 'XTB',
              },
              stance: {
                direction: 'bullish',
                assertiveness: 'unhedged',
                claim_ids: ['c1'],
              },
              reference: 'explicit',
            },
            {
              id: 't2',
              kind: 'company',
              anchor: {
                document: 'item',
                field: 'body',
                quote: 'CDR',
              },
              stance: {
                direction: 'not_expressed',
                assertiveness: null,
                claim_ids: [],
              },
              reference: 'explicit',
            },
          ],
          claims: [
            {
              id: 'c1',
              kind: 'investment_thesis',
              attribution: 'author',
              target_ids: ['t1'],
              evidence: {
                document: 'item',
                field: 'body',
                quote: 'XTB po wynikach poleci w górę',
              },
              statement: 'Teza testowa.',
            },
            {
              id: 'c2',
              kind: 'investment_thesis',
              attribution: 'reported',
              target_ids: ['t2'],
              evidence: {
                document: 'item',
                field: 'body',
                quote: 'Analityk pisze, że CDR spadnie',
              },
              statement: 'Teza testowa.',
            },
          ],
          flags: ['possible_sarcasm'],
        },
        resultSource: 'model',
        assessedAt: '<instant>',
      },
    },
    {
      id: '<uuid>',
      source: 'wykop',
      channel: 'gielda',
      itemType: 'comment',
      publishedAt: '<instant>',
      title: null,
      body: 'XTB po wynikach poleci w górę, dokupuję.\nAnalityk pisze, że CDR spadnie.\n#gielda ',
      author: null,
      webUrl: null,
      assessment: {
        output: {
          relevance: 'investment_related',
          modifiers: [],
          targets: [
            {
              id: 't1',
              kind: 'company',
              anchor: {
                document: 'item',
                field: 'body',
                quote: 'XTB',
              },
              stance: {
                direction: 'bullish',
                assertiveness: 'unhedged',
                claim_ids: ['c1'],
              },
              reference: 'explicit',
            },
            {
              id: 't2',
              kind: 'company',
              anchor: {
                document: 'item',
                field: 'body',
                quote: 'CDR',
              },
              stance: {
                direction: 'not_expressed',
                assertiveness: null,
                claim_ids: [],
              },
              reference: 'explicit',
            },
          ],
          claims: [
            {
              id: 'c1',
              kind: 'investment_thesis',
              attribution: 'author',
              target_ids: ['t1'],
              evidence: {
                document: 'item',
                field: 'body',
                quote: 'XTB po wynikach poleci w górę',
              },
              statement: 'Teza testowa.',
            },
            {
              id: 'c2',
              kind: 'investment_thesis',
              attribution: 'reported',
              target_ids: ['t2'],
              evidence: {
                document: 'item',
                field: 'body',
                quote: 'Analityk pisze, że CDR spadnie',
              },
              statement: 'Teza testowa.',
            },
          ],
          flags: [],
        },
        resultSource: 'model',
        assessedAt: '<instant>',
      },
    },
    {
      id: '<uuid>',
      source: 'wykop',
      channel: 'gielda',
      itemType: 'post',
      publishedAt: '<instant>',
      title: null,
      body: 'Dzień dobry, kawa i wykresy na dziś.',
      author: 'uzytkownik3',
      webUrl: 'https://wykop.pl/wpis/12346',
      assessment: {
        output: {
          relevance: 'not_investment_related',
          modifiers: [],
          targets: [],
          claims: [],
          flags: [],
        },
        resultSource: 'model',
        assessedAt: '<instant>',
      },
    },
    {
      id: '<uuid>',
      source: 'reddit',
      channel: 'stocks',
      itemType: 'link',
      publishedAt: '<instant>',
      title: '🚀🚀',
      body: null,
      author: 'uzytkownik2',
      webUrl: 'https://www.reddit.com/r/stocks/comments/abc123/',
      assessment: {
        output: {
          relevance: 'unclear',
          modifiers: [],
          targets: [],
          claims: [],
          flags: ['insufficient_content'],
        },
        resultSource: 'prefilter',
        assessedAt: '<instant>',
      },
    },
  ],
  page: 0,
  size: 10,
  total: 4,
  scope: 'all',
  order: 'newest',
  scopeCounts: {
    investment: 2,
    all: 4,
  },
}

/**
 * A page of the failed list (GET /api/admin/posts/failed?page=0&size=10), newest first: a failed post with one
 * violation and no technical error, a failed one whose attempt names no provider or model, a failed Reddit one, a dead one, and a
 * stored one on hold, never assessed, with its technical error.
 */
export const sampleFailedPostsPage: Page<FailedPost> = {
  items: [
    {
      id: '<uuid>',
      source: 'wykop',
      channel: 'gielda',
      itemType: 'post',
      publishedAt: '<instant>',
      title: 'XTB i CDR po wynikach',
      body: 'XTB po wynikach poleci w górę, dokupuję.\nAnalityk pisze, że CDR spadnie.\n#gielda ',
      webUrl: 'https://wykop.pl/wpis/12345',
      stage: 'failed',
      assessmentAttempts: 1,
      lastAttempt: {
        failureClass: 'schema_violation',
        violations: [
          {
            failureClass: 'schema_violation',
            rule: 'schema:required',
            path: '$.claims[0]',
            message: 'required property \'evidence\' not found',
          },
        ],
        assessedAt: '<instant>',
        provider: 'gemini',
        model: 'gemini-3.1-flash-lite',
      },
      technicalFailures: 0,
      lastTechnicalError: null,
      onHold: false,
    },
    {
      id: '<uuid>',
      source: 'wykop',
      channel: 'gielda',
      itemType: 'link',
      publishedAt: '<instant>',
      title: 'CD Projekt: wyniki za kwartał',
      body: null,
      webUrl: 'https://wykop.pl/link/778/cd-projekt-wyniki-za-kwartal',
      stage: 'failed',
      assessmentAttempts: 2,
      lastAttempt: {
        failureClass: 'timeout',
        violations: [
          {
            failureClass: 'timeout',
            rule: 'call',
            path: '$',
            message: 'no answer within 300s',
          },
        ],
        assessedAt: '<instant>',
        provider: null,
        model: null,
      },
      technicalFailures: 0,
      lastTechnicalError: null,
      onHold: false,
    },
    {
      id: '<uuid>',
      source: 'reddit',
      channel: 'stocks',
      itemType: 'post',
      publishedAt: '<instant>',
      title: 'NVDA earnings thread',
      body: 'Guidance looks strong, adding more.',
      webUrl: 'https://www.reddit.com/r/stocks/comments/abc123/',
      stage: 'failed',
      assessmentAttempts: 1,
      lastAttempt: {
        failureClass: 'schema_violation',
        violations: [
          {
            failureClass: 'schema_violation',
            rule: 'schema:required',
            path: '$.claims[0]',
            message: 'required property \'evidence\' not found',
          },
        ],
        assessedAt: '<instant>',
        provider: 'gemini',
        model: 'gemini-3.1-flash-lite',
      },
      technicalFailures: 0,
      lastTechnicalError: null,
      onHold: false,
    },
    {
      id: '<uuid>',
      source: 'wykop',
      channel: 'gielda',
      itemType: 'link',
      publishedAt: '<instant>',
      title: 'PKO BP: dywidenda rekordowa',
      body: 'Kupuję PKO przed dywidendą.',
      webUrl: 'https://wykop.pl/link/777/pko-bp-dywidenda-rekordowa',
      stage: 'dead',
      assessmentAttempts: 3,
      lastAttempt: {
        failureClass: 'fabricated_evidence',
        violations: [
          {
            failureClass: 'fabricated_evidence',
            rule: 'D6',
            path: '$.claims[0].evidence.quote',
            message: 'quote is not a fragment of item.body',
          },
        ],
        assessedAt: '<instant>',
        provider: 'gemini',
        model: 'gemini-3.1-flash-lite',
      },
      technicalFailures: 0,
      lastTechnicalError: null,
      onHold: false,
    },
    {
      id: '<uuid>',
      source: 'wykop',
      channel: 'gielda',
      itemType: 'comment',
      publishedAt: '<instant>',
      title: null,
      body: 'Orlen znowu w dół, trzymam.',
      webUrl: null,
      stage: 'stored',
      assessmentAttempts: 0,
      lastAttempt: null,
      technicalFailures: 3,
      lastTechnicalError: 'IllegalStateException: a bug in the mapper',
      onHold: true,
    },
  ],
  page: 0,
  size: 10,
  total: 5,
}

/**
 * A page of runs (GET /api/admin/pipeline-runs?page=0&size=10), newest first: a succeeded retry run that never
 * recorded its times, an admin's run of chosen posts, an admin's retry run a restart interrupted in its open assess
 * step, and the cron's partial range run (as `sampleRun`).
 */
export const sampleRunsPage: Page<Run> = {
  items: [
    {
      id: '<uuid>',
      kind: 'retry',
      status: 'succeeded',
      interruptionCause: null,
      needsAttention: false,
      attentionReasons: [],
      scheduled: false,
      rangeFrom: null,
      rangeTo: null,
      sources: [],
      requestedPostIds: null,
      createdAt: '<instant>',
      startedAt: null,
      finishedAt: null,
      lastActivityAt: null,
      fetched: 0,
      newPosts: 0,
      assessedOk: 0,
      assessedFailed: 0,
      processingErrors: 0,
      dead: 0,
      skipped: 0,
      sourcesFailed: 0,
      sourcesEmpty: 0,
      llmRetries: 0,
      flexFallbacks: 0,
      inFlight: 0,
      error: null,
      steps: [],
      sourceResults: [],
    },
    {
      id: '<uuid>',
      kind: 'posts',
      status: 'succeeded',
      interruptionCause: null,
      needsAttention: false,
      attentionReasons: [],
      scheduled: false,
      rangeFrom: null,
      rangeTo: null,
      sources: [],
      requestedPostIds: ['<uuid>', '<uuid>'],
      createdAt: '<instant>',
      startedAt: '<instant>',
      finishedAt: '<instant>',
      lastActivityAt: '<instant>',
      fetched: 0,
      newPosts: 0,
      assessedOk: 2,
      assessedFailed: 0,
      processingErrors: 0,
      dead: 0,
      skipped: 0,
      sourcesFailed: 0,
      sourcesEmpty: 0,
      llmRetries: 0,
      flexFallbacks: 0,
      inFlight: 0,
      error: null,
      steps: [
        {
          step: 'select',
          status: 'succeeded',
          startedAt: '<instant>',
          finishedAt: '<instant>',
          itemsIn: null,
          itemsOut: 2,
          error: null,
        },
        {
          step: 'assess',
          status: 'succeeded',
          startedAt: '<instant>',
          finishedAt: '<instant>',
          itemsIn: 2,
          itemsOut: 2,
          error: null,
        },
      ],
      sourceResults: [],
    },
    {
      id: '<uuid>',
      kind: 'retry',
      status: 'interrupted',
      interruptionCause: 'restart',
      needsAttention: true,
      attentionReasons: ['interrupted'],
      scheduled: false,
      rangeFrom: null,
      rangeTo: null,
      sources: [],
      requestedPostIds: null,
      createdAt: '<instant>',
      startedAt: '<instant>',
      finishedAt: '<instant>',
      lastActivityAt: '<instant>',
      fetched: 0,
      newPosts: 0,
      assessedOk: 2,
      assessedFailed: 1,
      processingErrors: 0,
      dead: 0,
      skipped: 0,
      sourcesFailed: 0,
      sourcesEmpty: 0,
      llmRetries: 1,
      flexFallbacks: 0,
      inFlight: 0,
      error: 'interrupted: the application restarted',
      steps: [
        {
          step: 'select',
          status: 'succeeded',
          startedAt: '<instant>',
          finishedAt: '<instant>',
          itemsIn: null,
          itemsOut: 5,
          error: null,
        },
        {
          step: 'assess',
          status: 'interrupted',
          startedAt: '<instant>',
          finishedAt: null,
          itemsIn: 5,
          itemsOut: null,
          error: 'interrupted: the application restarted',
        },
      ],
      sourceResults: [],
    },
    {
      id: '<uuid>',
      kind: 'range',
      status: 'partial',
      interruptionCause: null,
      needsAttention: true,
      attentionReasons: ['source_failed', 'dead_posts', 'processing_errors', 'skipped'],
      scheduled: true,
      rangeFrom: '<instant>',
      rangeTo: '<instant>',
      sources: ['wykop', 'reddit'],
      requestedPostIds: null,
      createdAt: '<instant>',
      startedAt: '<instant>',
      finishedAt: '<instant>',
      lastActivityAt: '<instant>',
      fetched: 12,
      newPosts: 10,
      assessedOk: 8,
      assessedFailed: 1,
      processingErrors: 1,
      dead: 1,
      skipped: 2,
      sourcesFailed: 1,
      sourcesEmpty: 0,
      llmRetries: 3,
      flexFallbacks: 1,
      inFlight: 0,
      error: 'reddit failed: IllegalStateException: 503',
      steps: [
        {
          step: 'fetch',
          status: 'succeeded',
          startedAt: '<instant>',
          finishedAt: '<instant>',
          itemsIn: null,
          itemsOut: 12,
          error: null,
        },
        {
          step: 'store',
          status: 'succeeded',
          startedAt: '<instant>',
          finishedAt: '<instant>',
          itemsIn: 10,
          itemsOut: 10,
          error: null,
        },
        {
          step: 'select',
          status: 'succeeded',
          startedAt: '<instant>',
          finishedAt: '<instant>',
          itemsIn: 10,
          itemsOut: 10,
          error: null,
        },
        {
          step: 'assess',
          status: 'succeeded',
          startedAt: '<instant>',
          finishedAt: '<instant>',
          itemsIn: 10,
          itemsOut: 8,
          error: null,
        },
      ],
      sourceResults: [
        {
          source: 'wykop',
          status: 'succeeded',
          fetched: 12,
          skipped: 2,
          error: null,
          finishedAt: '<instant>',
        },
        {
          source: 'reddit',
          status: 'failed',
          fetched: 0,
          skipped: 0,
          error: 'IllegalStateException: 503',
          finishedAt: '<instant>',
        },
      ],
    },
  ],
  page: 0,
  size: 10,
  total: 4,
}

/** A restore that named one dead post and one in another stage. */
export const sampleRestoreResult: RestoreResult = {
  restored: 1,
}

/**
 * The quality window (GET /api/admin/assessment-quality) of 6–12 March 2025: failed attempts — Wykop at 5.0 %, its
 * threshold exactly (`ok`), Reddit at 33.3 % against 25 % (`above_threshold`); theses in another language — Wykop at
 * 2.0 % of 500, its threshold exactly (`ok`), Reddit at 30.1 % of 501 against 30 % (`above_threshold`); targets naming
 * the channel — Wykop at 1.0 % of 500, its threshold exactly (`ok`), Reddit at 10.2 % of 501 against 2 %
 * (`above_threshold`).
 */
export const sampleAssessmentQuality: QualityWindow = {
  from: '2025-03-06',
  to: '2025-03-12',
  windowDays: 7,
  minAttempts: 100,
  minTheses: 500,
  minTargets: 500,
  sources: [
    {
      source: 'wykop',
      attempts: 200,
      failed: 10,
      classes: [
        { failureClass: 'schema_violation', count: 4 },
        { failureClass: 'fabricated_evidence', count: 6 },
      ],
      thresholdPercent: 5,
      status: 'ok',
      language: { theses: 500, otherLanguage: 10, thresholdPercent: 2, status: 'ok' },
      channel: { targets: 500, channelTargets: 5, thresholdPercent: 1, status: 'ok' },
    },
    {
      source: 'reddit',
      attempts: 120,
      failed: 40,
      classes: [
        { failureClass: 'schema_violation', count: 20 },
        { failureClass: 'fabricated_evidence', count: 15 },
        { failureClass: 'domain_invariant_violation', count: 5 },
      ],
      thresholdPercent: 25,
      status: 'above_threshold',
      language: { theses: 501, otherLanguage: 151, thresholdPercent: 30, status: 'above_threshold' },
      channel: { targets: 501, channelTargets: 51, thresholdPercent: 2, status: 'above_threshold' },
    },
  ],
}

/**
 * The same window with fewer than 100 attempts, 500 theses and 500 targets per source: the thresholds are not
 * checked; Wykop has no failed attempt, 46 theses and 46 targets, Reddit no thesis or target at all.
 */
export const sampleAssessmentQualityFewAttempts: QualityWindow = {
  from: '2025-03-06',
  to: '2025-03-12',
  windowDays: 7,
  minAttempts: 100,
  minTheses: 500,
  minTargets: 500,
  sources: [
    {
      source: 'wykop',
      attempts: 46,
      failed: 0,
      classes: [],
      thresholdPercent: 5,
      status: 'not_enough_data',
      language: { theses: 46, otherLanguage: 1, thresholdPercent: 2, status: 'not_enough_data' },
      channel: { targets: 46, channelTargets: 1, thresholdPercent: 1, status: 'not_enough_data' },
    },
    {
      source: 'reddit',
      attempts: 3,
      failed: 1,
      classes: [{ failureClass: 'provider_error', count: 1 }],
      thresholdPercent: 25,
      status: 'not_enough_data',
      language: { theses: 0, otherLanguage: 0, thresholdPercent: 30, status: 'not_enough_data' },
      channel: { targets: 0, channelTargets: 0, thresholdPercent: 2, status: 'not_enough_data' },
    },
  ],
}

/** The same window when the API could not read the theses: no language measure, the failed attempts as usual. */
export const sampleAssessmentQualityLanguageUnavailable: QualityWindow = {
  from: '2025-03-06',
  to: '2025-03-12',
  windowDays: 7,
  minAttempts: 100,
  minTheses: 500,
  minTargets: 500,
  sources: [
    {
      source: 'wykop',
      attempts: 123,
      failed: 3,
      classes: [{ failureClass: 'schema_violation', count: 3 }],
      thresholdPercent: 5,
      status: 'ok',
      language: null,
      channel: { targets: 120, channelTargets: 0, thresholdPercent: 1, status: 'not_enough_data' },
    },
    {
      source: 'reddit',
      attempts: 2,
      failed: 0,
      classes: [],
      thresholdPercent: 25,
      status: 'not_enough_data',
      language: null,
      channel: { targets: 0, channelTargets: 0, thresholdPercent: 2, status: 'not_enough_data' },
    },
  ],
}

/** The same window when the API could not read the targets: no channel measure, the other two as usual. */
export const sampleAssessmentQualityChannelUnavailable: QualityWindow = {
  from: '2025-03-06',
  to: '2025-03-12',
  windowDays: 7,
  minAttempts: 100,
  minTheses: 500,
  minTargets: 500,
  sources: [
    {
      source: 'wykop',
      attempts: 123,
      failed: 3,
      classes: [{ failureClass: 'schema_violation', count: 3 }],
      thresholdPercent: 5,
      status: 'ok',
      language: { theses: 600, otherLanguage: 0, thresholdPercent: 2, status: 'ok' },
      channel: null,
    },
    {
      source: 'reddit',
      attempts: 2,
      failed: 0,
      classes: [],
      thresholdPercent: 25,
      status: 'not_enough_data',
      language: { theses: 0, otherLanguage: 0, thresholdPercent: 30, status: 'not_enough_data' },
      channel: null,
    },
  ],
}

/**
 * A page of the catalogue of targets for 7 days in the investment scope: targets of several kinds, the most posts
 * first, with empty stances; more posts in the period than with targets, and more in the scope all.
 */
export const sampleTargetsPage: TargetPage = {
  items: [
    { key: 'xtb', name: 'XTB', kind: 'company', posts: 3, bullish: 2, bearish: 0, other: 1 },
    { key: 'cdr', name: 'CDR', kind: 'company', posts: 2, bullish: 0, bearish: 2, other: 0 },
    { key: 'stopy procentowe', name: 'stopy procentowe', kind: 'macro_topic', posts: 1, bullish: 0, bearish: 0, other: 1 },
    { key: 'złoto', name: 'Złoto', kind: 'asset', posts: 1, bullish: 0, bearish: 0, other: 1 },
  ],
  page: 0,
  size: 50,
  total: 4,
  period: '7d',
  from: '2026-10-13',
  to: '2026-10-19',
  order: 'posts',
  scope: 'investment',
  scopeCounts: { investment: 4, all: 6 },
}

/**
 * The card of Orlen for 7 days in the investment scope: a Reddit post with a title, bullish hedged and bearish (two
 * stances, so other), a Wykop entry without a title or an author, bullish, and a Wykop entry mixed.
 */
export const sampleTargetCard: TargetCard = {
  key: 'orlen',
  name: 'Orlen',
  kind: 'company',
  period: '7d',
  from: '2026-10-13',
  to: '2026-10-19',
  scope: 'investment',
  scopeCounts: { investment: 3, all: 3 },
  posts: 3,
  bullish: 1,
  bearish: 0,
  other: 2,
  statements: [
    {
      postId: '<uuid>',
      source: 'reddit',
      channel: 'stocks',
      itemType: 'post',
      publishedAt: '<instant>',
      title: 'Orlen po wynikach',
      author: 'uzytkownik1',
      stances: [
        { direction: 'bullish', hedged: true },
        { direction: 'bearish', hedged: false },
      ],
    },
    {
      postId: '<uuid>',
      source: 'wykop',
      channel: 'gielda',
      itemType: 'post',
      publishedAt: '<instant>',
      title: null,
      author: null,
      stances: [{ direction: 'bullish', hedged: false }],
    },
    {
      postId: '<uuid>',
      source: 'wykop',
      channel: 'gielda',
      itemType: 'post',
      publishedAt: '<instant>',
      title: null,
      author: 'uzytkownik1',
      stances: [{ direction: 'mixed', hedged: false }],
    },
  ],
}

/** The card of a key no post of the period names: zeros, named by the key, without a kind or statements. */
export const sampleTargetCardEmpty: TargetCard = {
  key: 'kghm',
  name: 'kghm',
  kind: null,
  period: '7d',
  from: '2026-10-13',
  to: '2026-10-19',
  scope: 'investment',
  scopeCounts: { investment: 0, all: 0 },
  posts: 0,
  bullish: 0,
  bearish: 0,
  other: 0,
  statements: [],
}

/**
 * A page of the catalogue of one day (S-59), 15 October in the investment scope: XTB bullish and mixed, CDR bearish;
 * no period, the day both first and last; a post outside the investment scope counted only in all.
 */
export const sampleTargetsPageDay: TargetPage = {
  items: [
    { key: 'xtb', name: 'XTB', kind: 'company', posts: 2, bullish: 1, bearish: 0, other: 1 },
    { key: 'cdr', name: 'CDR', kind: 'company', posts: 1, bullish: 0, bearish: 1, other: 0 },
  ],
  page: 0,
  size: 50,
  total: 2,
  period: null,
  from: '2026-10-15',
  to: '2026-10-15',
  order: 'posts',
  scope: 'investment',
  scopeCounts: { investment: 2, all: 3 },
}

/**
 * The card of Orlen for one day (S-59), 16 October in the investment scope: a Reddit post bullish hedged and a Wykop
 * entry bearish; no period, the day both first and last.
 */
export const sampleTargetCardDay: TargetCard = {
  key: 'orlen',
  name: 'Orlen',
  kind: 'company',
  period: null,
  from: '2026-10-16',
  to: '2026-10-16',
  scope: 'investment',
  scopeCounts: { investment: 2, all: 2 },
  posts: 2,
  bullish: 1,
  bearish: 1,
  other: 0,
  statements: [
    {
      postId: '<uuid>',
      source: 'reddit',
      channel: 'stocks',
      itemType: 'post',
      publishedAt: '<instant>',
      title: 'Orlen po wynikach',
      author: 'uzytkownik1',
      stances: [{ direction: 'bullish', hedged: true }],
    },
    {
      postId: '<uuid>',
      source: 'wykop',
      channel: 'gielda',
      itemType: 'post',
      publishedAt: '<instant>',
      title: null,
      author: 'uzytkownik1',
      stances: [{ direction: 'bearish', hedged: false }],
    },
  ],
}

/**
 * The overview of one day (S-59), 16 October in the investment scope: XTB in a Wykop entry and a Reddit post, both
 * bullish; CDR bearish in the entry; Orlen in the Reddit post bullish hedged and bearish, so one other stance shown as
 * two. A post found not investment related and a prefiltered one count only in all. The day has posts, so no earlier
 * day.
 */
export const sampleOverview: DayOverview = {
  day: '2026-10-16',
  scope: 'investment',
  scopeCounts: { investment: 2, all: 4 },
  sources: [
    { source: 'wykop', posts: 1 },
    { source: 'reddit', posts: 1 },
  ],
  targets: 3,
  stances: 4,
  bullish: 2,
  bearish: 1,
  other: 1,
  top: [
    {
      key: 'xtb',
      name: 'XTB',
      kind: 'company',
      posts: 2,
      bullish: 2,
      bearish: 0,
      other: 0,
      statements: [
        {
          postId: '<uuid>',
          source: 'wykop',
          channel: 'gielda',
          itemType: 'post',
          publishedAt: '<instant>',
          title: null,
          author: 'uzytkownik1',
          stances: [{ direction: 'bullish', hedged: false }],
        },
        {
          postId: '<uuid>',
          source: 'reddit',
          channel: 'stocks',
          itemType: 'post',
          publishedAt: '<instant>',
          title: 'Orlen po wynikach',
          author: 'uzytkownik1',
          stances: [{ direction: 'bullish', hedged: false }],
        },
      ],
    },
    {
      key: 'cdr',
      name: 'CDR',
      kind: 'company',
      posts: 1,
      bullish: 0,
      bearish: 1,
      other: 0,
      statements: [
        {
          postId: '<uuid>',
          source: 'wykop',
          channel: 'gielda',
          itemType: 'post',
          publishedAt: '<instant>',
          title: null,
          author: 'uzytkownik1',
          stances: [{ direction: 'bearish', hedged: false }],
        },
      ],
    },
    {
      key: 'orlen',
      name: 'Orlen',
      kind: 'company',
      posts: 1,
      bullish: 0,
      bearish: 0,
      other: 1,
      statements: [
        {
          postId: '<uuid>',
          source: 'reddit',
          channel: 'stocks',
          itemType: 'post',
          publishedAt: '<instant>',
          title: 'Orlen po wynikach',
          author: 'uzytkownik1',
          stances: [
            { direction: 'bullish', hedged: true },
            { direction: 'bearish', hedged: false },
          ],
        },
      ],
    },
  ],
  earlierDay: null,
}

/** The overview of a day without posts (S-59), 18 October: zeros, and the latest earlier day with a post. */
export const sampleOverviewEmpty: DayOverview = {
  day: '2026-10-18',
  scope: 'investment',
  scopeCounts: { investment: 0, all: 0 },
  sources: [],
  targets: 0,
  stances: 0,
  bullish: 0,
  bearish: 0,
  other: 0,
  top: [],
  earlierDay: '2026-10-16',
}

/** Every contract file (its name next to this one) with its sample; shapes.test.ts requires one for each file. */
export const SAMPLES: Record<string, unknown> = {
  'run.json': sampleRun,
  'post.json': samplePost,
  'freshness.json': sampleFreshness,
  'user.json': sampleUser,
  'activation-lookup.json': sampleActivationLookup,
  'notifications.json': sampleNotifications,
  'notifications-without-run.json': sampleNotificationsWithoutRun,
  'sources.json': sampleSources,
  'missing-days.json': sampleMissingDays,
  'started-runs.json': sampleStartedRuns,
  'posts-page.json': samplePostsPage,
  'failed-posts-page.json': sampleFailedPostsPage,
  'runs-page.json': sampleRunsPage,
  'restore-result.json': sampleRestoreResult,
  'assessment-quality.json': sampleAssessmentQuality,
  'assessment-quality-few-attempts.json': sampleAssessmentQualityFewAttempts,
  'assessment-quality-language-unavailable.json': sampleAssessmentQualityLanguageUnavailable,
  'assessment-quality-channel-unavailable.json': sampleAssessmentQualityChannelUnavailable,
  'targets-page.json': sampleTargetsPage,
  'target-card.json': sampleTargetCard,
  'target-card-empty.json': sampleTargetCardEmpty,
  'targets-page-day.json': sampleTargetsPageDay,
  'target-card-day.json': sampleTargetCardDay,
  'overview.json': sampleOverview,
  'overview-empty.json': sampleOverviewEmpty,
}
