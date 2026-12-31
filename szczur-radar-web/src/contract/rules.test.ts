import { describe, expect, it } from 'vitest'
import mockApi from '../../dev/mock-api.js?raw'
import { PASSWORD_MAX_LENGTH, PASSWORD_MIN_LENGTH } from '../api/activation'
import type { Role } from '../api/auth'
import type { ErrorCode } from '../api/client'
import type { NotificationKind } from '../api/notifications'
import {
  type AttentionReason,
  type InterruptionCause,
  RUNS_PAGE_SIZE,
  type RunKind,
  type RunStatus,
  type RunStepName,
  type SourceFetchStatus,
  type StepStatus,
} from '../api/pipeline'
import {
  type Assertiveness,
  type Attribution,
  type ClaimKind,
  DIRECTIONS,
  type FailureClass,
  FAILED_PAGE_SIZE,
  FEED_PAGE_SIZE,
  type Flag,
  type ItemType,
  MAX_ASSESSMENT_ATTEMPTS,
  MAX_PAGE,
  MAX_PAGE_SIZE,
  type Modifier,
  POST_ORDERS,
  type PostOrder,
  type PostScope,
  type PostStage,
  type Provider,
  type QuoteDocument,
  type QuoteField,
  type Reference,
  type Relevance,
  type ResultSource,
  TARGET_KINDS,
} from '../api/posts'
import type { QualityStatus } from '../api/quality'
import { TARGETS_PAGE_SIZE, TARGET_KEY_MAX_LENGTH, type TargetOrder, type TargetPeriod } from '../api/targets'
import { DAY_MAX_YEAR, MAX_QUERY_LENGTH, MAX_SEARCH_WORDS, searchWords } from '../feedFilter'
import { CHANNEL_PREFIXES, ITEM_TYPE_WORDS, labels } from '../labels'
import { MAX_RANGE_DAYS } from '../missingDays'
import { attentionReasons, runTone, sourceTone, stepTone } from '../runs'
import { WHITE_SPACE } from '../whitespace'
import rules from './rules.json'

// rules.json is every rule the SPA copies from the API, and SpaRulesTest (Java) compares it with the server. Here it
// is compared with the SPA's copies, so a rule changed on one side alone turns one of the two tests red.

type ValueSet = keyof typeof rules.values

/** The values of a set, in the file's (= the API's enum's) order. */
function valuesOf(set: ValueSet): string[] {
  return rules.values[set]
}

function sorted(items: readonly string[]): string[] {
  return [...items].sort()
}

describe('white space', () => {
  it('the SPA strips the code points of the API (contract V2 §10)', () => {
    const spa = new RegExp(`[${WHITE_SPACE}]`)
    const matched: number[] = []
    for (let code = 0; code <= 0xffff; code++) {
      if (spa.test(String.fromCharCode(code))) matched.push(code)
    }
    expect(matched).toEqual(rules.whitespace)
  })

  it('the words of the search are split at exactly these characters, as the API does (PostFilter.searchWords)', () => {
    for (const code of rules.whitespace) {
      expect(searchWords(`a${String.fromCharCode(code)}${String.fromCharCode(code)}b`), `U+${code.toString(16)}`).toEqual(['a', 'b'])
    }
    expect(searchWords('a\u200Bb')).toEqual(['a\u200Bb'])
    expect(searchWords(rules.whitespace.map((code) => String.fromCharCode(code)).join(''))).toEqual([])
  })

  it('has no code point beyond the BMP, which the scan above would not see', () => {
    expect(rules.whitespace.every((code) => code <= 0xffff)).toBe(true)
  })
})

describe('the folding of the search', () => {
  it('maps every letter of `from` to one of `to`, the capitals as their small letters', () => {
    expect([...rules.searchFold.to]).toHaveLength([...rules.searchFold.from].length)
    const [small, capital] = [rules.searchFold.from.slice(0, 9), rules.searchFold.from.slice(9)]
    expect(capital.toLowerCase()).toBe(small)
    expect(rules.searchFold.to.slice(0, 9)).toBe(rules.searchFold.to.slice(9))
  })
})

describe('limits', () => {
  const spa: Record<keyof typeof rules.limits, number> = {
    feedQueryMaxLength: MAX_QUERY_LENGTH,
    runRangeMaxDays: MAX_RANGE_DAYS,
    pageMaxSize: MAX_PAGE_SIZE,
    passwordMinLength: PASSWORD_MIN_LENGTH,
    passwordMaxLength: PASSWORD_MAX_LENGTH,
    maxAssessmentAttempts: MAX_ASSESSMENT_ATTEMPTS,
    pageMax: MAX_PAGE,
    dayMaxYear: DAY_MAX_YEAR,
    feedSearchMaxWords: MAX_SEARCH_WORDS,
    targetKeyMaxLength: TARGET_KEY_MAX_LENGTH,
  }

  it('the SPA knows exactly the limits of the file', () => {
    expect(sorted(Object.keys(spa))).toEqual(sorted(Object.keys(rules.limits)))
  })

  it.each(Object.entries(spa))('%s is the API\'s', (name, value) => {
    expect(value).toBe((rules.limits as Record<string, number>)[name])
  })

  it('the mock answers a 400 for the first page above pageMax, like the API', () => {
    expect(mockApi).toContain(`pageNumber > ${rules.limits.pageMax}`)
  })

  it('the mock folds the search with the map of searchFold, and takes the limit of words, like the API', () => {
    expect(mockApi).toContain(`const SEARCH_FOLD_FROM = '${rules.searchFold.from}'`)
    expect(mockApi).toContain(`const SEARCH_FOLD_TO = '${rules.searchFold.to}'`)
    expect(mockApi).toContain(`const MAX_SEARCH_WORDS = ${rules.limits.feedSearchMaxWords}`)
  })

  it('the mock answers a 400 for a size above pageMaxSize, like the API', () => {
    expect(mockApi).toContain(`size <= ${rules.limits.pageMaxSize}`)
  })

  it.each([
    ['FEED_PAGE_SIZE', FEED_PAGE_SIZE],
    ['FAILED_PAGE_SIZE', FAILED_PAGE_SIZE],
    ['RUNS_PAGE_SIZE', RUNS_PAGE_SIZE],
    ['TARGETS_PAGE_SIZE', TARGETS_PAGE_SIZE],
  ])('%s, the page size the SPA asks for, is within 1…pageMaxSize', (_name, size) => {
    expect(size).toBeGreaterThanOrEqual(1)
    expect(size).toBeLessThanOrEqual(rules.limits.pageMaxSize)
  })
})

/** The sets of values that have no entry in `labels`, each with why; every other set must have one. */
const NO_LABEL: Record<string, string> = {
  attentionReason: 'has a text (`attentionReasons` in runs.ts), not a label',
  itemType: 'has a word of its source (`ITEM_TYPE_WORDS`), not a label',
  role: 'the SPA reads it for permissions, never shows it',
  notificationKind: 'one value; the bell shows the run, not the kind',
  postStage: 'the failed list shows the post, and its stage only decides the buttons',
  resultSource: 'the SPA reads it in the raw data, not as a label',
  document: 'part of a quote, shown as the quote',
  field: 'part of a quote, shown as the quote',
  assertiveness: 'shown as "(ostrożnie)" by StanceText, not as a label',
  provider: 'shown in the raw data of an attempt as the API wrote it',
}

describe('labels', () => {
  const sets = Object.keys(rules.values).filter((set) => !(set in NO_LABEL))

  it('are given for exactly the sets of values of the file, except the ones in NO_LABEL', () => {
    expect(sorted(Object.keys(labels))).toEqual(sorted(sets))
  })

  it('NO_LABEL names only sets of the file, each with a reason', () => {
    expect(sorted(Object.keys(NO_LABEL).filter((set) => !(set in rules.values)))).toEqual([])
    expect(Object.values(NO_LABEL).every((reason) => reason.trim() !== '')).toBe(true)
  })

  it.each(sets)('%s has a label for each value and for no other', (set) => {
    expect(sorted(Object.keys(labels[set]))).toEqual(sorted(valuesOf(set as ValueSet)))
  })
})

describe('channel prefixes', () => {
  it('are given for exactly the sources of the file', () => {
    expect(sorted(Object.keys(CHANNEL_PREFIXES))).toEqual(sorted(valuesOf('source')))
  })
})

describe('item type words', () => {
  it('are given for exactly the sources of the file', () => {
    expect(sorted(Object.keys(ITEM_TYPE_WORDS))).toEqual(sorted(valuesOf('source')))
  })

  it.each(Object.entries(ITEM_TYPE_WORDS))('%s has a word for each item type and for no other', (_source, words) => {
    expect(sorted(Object.keys(words))).toEqual(sorted(valuesOf('itemType')))
  })

  it('has no empty word', () => {
    const words = Object.values(ITEM_TYPE_WORDS).flatMap((row) => Object.values(row))
    expect(words.every((word) => word.trim() !== '')).toBe(true)
  })

  it('never gives Reddit a word of Wykop', () => {
    expect(Object.values(ITEM_TYPE_WORDS.reddit)).not.toContain('wpis')
    expect(Object.values(ITEM_TYPE_WORDS.reddit)).not.toContain('znalezisko')
  })
})

describe('the options of the feed filter', () => {
  it('target kinds are the API\'s, in its order', () => {
    expect([...TARGET_KINDS]).toEqual(rules.values.targetKind)
  })

  it('directions are the API\'s, in its order', () => {
    expect([...DIRECTIONS]).toEqual(rules.values.direction)
  })
})

describe('tones', () => {
  it.each(valuesOf('stepStatus'))('step status %s has a tone', (status) => {
    expect(stepTone(status as StepStatus)).toBeTypeOf('string')
  })

  it.each(valuesOf('sourceStatus'))('source status %s has a tone', (status) => {
    expect(sourceTone(status as SourceFetchStatus)).toBeTypeOf('string')
  })

  it.each(valuesOf('runStatus'))('run status %s has a tone', (status) => {
    expect(runTone({ status: status as RunStatus, interruptionCause: null, attentionReasons: [], skipped: 0 })).toBeTypeOf('string')
  })
})

describe('reasons a run needs attention', () => {
  const run = {
    needsAttention: true,
    interruptionCause: null,
    dead: 0,
    processingErrors: 0,
    skipped: 0,
    error: null,
    sourceResults: [],
  }

  it.each(valuesOf('attentionReason'))('%s has a text of its own, not the code as it came', (code) => {
    const texts = attentionReasons({ ...run, attentionReasons: [code as AttentionReason] })
    expect(texts).toHaveLength(1)
    expect(texts[0]).not.toBe(code)
  })
})

// Each tuple must list every member of its union: `Exhaustive` is `never` for a tuple that misses one, and `satisfies`
// rejects a member the union does not have, so the build fails on either. The tuples are then the sets of the file.
/** Compiles only when T lists every member of U; extra members fail `satisfies`. */
type Exhaustive<U, T extends readonly U[]> = [Exclude<U, T[number]>] extends [never] ? T : never

const RUN_STATUSES = ['queued', 'running', 'succeeded', 'partial', 'failed', 'interrupted'] as const satisfies readonly RunStatus[]
const RUN_KINDS = ['range', 'retry', 'posts'] as const satisfies readonly RunKind[]
const STEP_STATUSES = ['running', 'succeeded', 'failed', 'interrupted'] as const satisfies readonly StepStatus[]
const RUN_STEPS = ['fetch', 'store', 'select', 'assess', 'summarize'] as const satisfies readonly RunStepName[]
const INTERRUPTION_CAUSES = ['deploy', 'restart', 'shutdown', 'lost'] as const satisfies readonly InterruptionCause[]
const ATTENTION_REASONS = [
  'failed',
  'interrupted',
  'source_failed',
  'source_empty',
  'dead_posts',
  'processing_errors',
  'skipped',
] as const satisfies readonly AttentionReason[]
const SOURCE_STATUSES = ['succeeded', 'empty', 'failed'] as const satisfies readonly SourceFetchStatus[]
const ITEM_TYPES = ['post', 'link', 'comment'] as const satisfies readonly ItemType[]
const RELEVANCES = ['investment_related', 'not_investment_related', 'unclear'] as const satisfies readonly Relevance[]
const FLAGS = [
  'missing_context',
  'possible_sarcasm',
  'insufficient_content',
  'extraction_limit',
] as const satisfies readonly Flag[]
const MODIFIERS = ['humor', 'promotion'] as const satisfies readonly Modifier[]
const CLAIM_KINDS = [
  'factual_claim',
  'opinion',
  'investment_thesis',
  'question',
  'trade_action',
] as const satisfies readonly ClaimKind[]
const ATTRIBUTIONS = ['author', 'reported', 'unclear'] as const satisfies readonly Attribution[]
const REFERENCES = ['explicit', 'contextual', 'ambiguous', 'unresolved'] as const satisfies readonly Reference[]
const FAILURE_CLASSES = [
  'provider_error',
  'timeout',
  'invalid_structured_output',
  'schema_violation',
  'invalid_reference',
  'fabricated_evidence',
  'domain_invariant_violation',
] as const satisfies readonly FailureClass[]

const ERROR_CODES = [
  'invalid_credentials',
  'not_authenticated',
  'forbidden',
  'too_many_attempts',
  'cross_origin',
  'invalid_request',
  'unsupported_media_type',
  'activation_link_invalid',
  'password_policy',
  'pipeline_busy',
  'notification_unread',
  'post_dead',
  'post_not_found',
  'source_not_configured',
  'not_found',
  'internal_error',
] as const satisfies readonly ErrorCode[]

const QUALITY_STATUSES = ['ok', 'above_threshold', 'not_enough_data'] as const satisfies readonly QualityStatus[]
const ROLES = ['user', 'admin'] as const satisfies readonly Role[]
const NOTIFICATION_KINDS = ['run_attention'] as const satisfies readonly NotificationKind[]
const POST_STAGES = ['stored', 'assessing', 'assessed', 'failed', 'dead'] as const satisfies readonly PostStage[]
const POST_SCOPES = ['investment', 'all'] as const satisfies readonly PostScope[]
const TARGET_PERIODS = ['yesterday', '7d', '30d'] as const satisfies readonly TargetPeriod[]
const TARGET_ORDERS = ['posts', 'name'] as const satisfies readonly TargetOrder[]
const RESULT_SOURCES = ['model', 'prefilter'] as const satisfies readonly ResultSource[]
const QUOTE_DOCUMENTS = ['item', 'parent_post', 'parent_comment'] as const satisfies readonly QuoteDocument[]
const QUOTE_FIELDS = ['title', 'body'] as const satisfies readonly QuoteField[]
const ASSERTIVENESSES = ['hedged', 'unhedged'] as const satisfies readonly Assertiveness[]
const PROVIDERS = ['gemini', 'deepseek', 'openrouter'] as const satisfies readonly Provider[]

/**
 * The TS unions that have a list of values in the file, as exhaustive tuples. Not here: `TargetKind` and `Direction`
 * (derived from `TARGET_KINDS` and `DIRECTIONS`, compared in order above) and `source`, which the SPA types as `string`.
 */
const UNION_TUPLES: Partial<Record<ValueSet, readonly string[]>> = {
  runStatus: RUN_STATUSES satisfies Exhaustive<RunStatus, typeof RUN_STATUSES>,
  runKind: RUN_KINDS satisfies Exhaustive<RunKind, typeof RUN_KINDS>,
  stepStatus: STEP_STATUSES satisfies Exhaustive<StepStatus, typeof STEP_STATUSES>,
  step: RUN_STEPS satisfies Exhaustive<RunStepName, typeof RUN_STEPS>,
  interruptionCause: INTERRUPTION_CAUSES satisfies Exhaustive<InterruptionCause, typeof INTERRUPTION_CAUSES>,
  attentionReason: ATTENTION_REASONS satisfies Exhaustive<AttentionReason, typeof ATTENTION_REASONS>,
  sourceStatus: SOURCE_STATUSES satisfies Exhaustive<SourceFetchStatus, typeof SOURCE_STATUSES>,
  itemType: ITEM_TYPES satisfies Exhaustive<ItemType, typeof ITEM_TYPES>,
  relevance: RELEVANCES satisfies Exhaustive<Relevance, typeof RELEVANCES>,
  flag: FLAGS satisfies Exhaustive<Flag, typeof FLAGS>,
  modifier: MODIFIERS satisfies Exhaustive<Modifier, typeof MODIFIERS>,
  claimKind: CLAIM_KINDS satisfies Exhaustive<ClaimKind, typeof CLAIM_KINDS>,
  attribution: ATTRIBUTIONS satisfies Exhaustive<Attribution, typeof ATTRIBUTIONS>,
  reference: REFERENCES satisfies Exhaustive<Reference, typeof REFERENCES>,
  failureClass: FAILURE_CLASSES satisfies Exhaustive<FailureClass, typeof FAILURE_CLASSES>,
  qualityStatus: QUALITY_STATUSES satisfies Exhaustive<QualityStatus, typeof QUALITY_STATUSES>,
  role: ROLES satisfies Exhaustive<Role, typeof ROLES>,
  notificationKind: NOTIFICATION_KINDS satisfies Exhaustive<NotificationKind, typeof NOTIFICATION_KINDS>,
  postStage: POST_STAGES satisfies Exhaustive<PostStage, typeof POST_STAGES>,
  postScope: POST_SCOPES satisfies Exhaustive<PostScope, typeof POST_SCOPES>,
  postOrder: POST_ORDERS satisfies Exhaustive<PostOrder, typeof POST_ORDERS>,
  targetPeriod: TARGET_PERIODS satisfies Exhaustive<TargetPeriod, typeof TARGET_PERIODS>,
  targetOrder: TARGET_ORDERS satisfies Exhaustive<TargetOrder, typeof TARGET_ORDERS>,
  resultSource: RESULT_SOURCES satisfies Exhaustive<ResultSource, typeof RESULT_SOURCES>,
  document: QUOTE_DOCUMENTS satisfies Exhaustive<QuoteDocument, typeof QUOTE_DOCUMENTS>,
  field: QUOTE_FIELDS satisfies Exhaustive<QuoteField, typeof QUOTE_FIELDS>,
  assertiveness: ASSERTIVENESSES satisfies Exhaustive<Assertiveness, typeof ASSERTIVENESSES>,
  provider: PROVIDERS satisfies Exhaustive<Provider, typeof PROVIDERS>,
}

describe('the unions of src/api', () => {
  it.each(Object.entries(UNION_TUPLES))('%s lists the values of the file', (set, tuple) => {
    expect(sorted(tuple ?? [])).toEqual(sorted(valuesOf(set as ValueSet)))
  })

  it('every set of the file is a union here, except the ones named above', () => {
    const others = Object.keys(rules.values).filter((set) => !(set in UNION_TUPLES))
    expect(sorted(others)).toEqual(['direction', 'source', 'targetKind'])
  })
})

describe('error codes', () => {
  it('the ErrorCode union lists the codes of the file, in its order', () => {
    const codes: readonly string[] = ERROR_CODES satisfies Exhaustive<ErrorCode, typeof ERROR_CODES>
    expect(codes).toEqual(rules.errorCodes)
  })

  const files = import.meta.glob<string>('../**/*.{ts,vue}', { query: '?raw', import: 'default', eager: true })
  const sources: Record<string, string> = {}
  for (const [path, text] of Object.entries(files)) {
    if (!path.endsWith('/contract/rules.test.ts')) sources[path] = text
  }
  sources['dev/mock-api.js'] = mockApi

  /**
   * The codes written as `detail: '<code>'`, `new ApiError(<status>, '<code>')`, `.detail === '<code>'` / `!==`
   * (also reversed: `'<code>' === x.detail`), `.detail).toBe('<code>')` / `.toEqual('<code>')` (also after `.not`), and `case '<code>'`
   * after `.detail)`.
   */
  function literals(text: string): string[] {
    const found = [
      ...text.matchAll(/\bdetail:\s*['"`]([a-z_]+)['"`]/g),
      ...text.matchAll(/new ApiError\(\s*\d+,\s*['"`]([a-z_]+)['"`]/g),
      ...text.matchAll(/\.detail\s*[!=]==?\s*['"`]([a-z_]+)['"`]/g),
      ...text.matchAll(/['"`]([a-z_]+)['"`]\s*[!=]==?\s*[\w$.?]*\.detail\b/g),
      ...text.matchAll(/\.detail\)\s*\.(?:not\.)?(?:toBe|toEqual)\(\s*['"`]([a-z_]+)['"`]/g),
    ]
    if (text.includes('.detail)')) found.push(...text.matchAll(/\bcase\s+['"`]([a-z_]+)['"`]/g))
    return found.map((match) => match[1])
  }

  const hits = Object.entries(sources).flatMap(([path, text]) => literals(text).map((code) => ({ path, code })))

  it('recognises every form', () => {
    const forms = [
      `{ detail: 'code_a' }`,
      `new ApiError(409, 'code_b')`,
      `if (err.detail === 'code_c') return`,
      `if (err.detail !== 'code_d') return`,
      `if ('code_e' === err.detail) return`,
      `if ('code_f' !== err?.detail) return`,
      `expect(error.detail).toBe('code_g')`,
      `expect(error.detail).toEqual('code_h')`,
      `expect(error.detail).not.toBe('code_i')`,
      `switch (err.detail) { case 'code_j': break }`,
    ]
    expect(forms.flatMap((form) => literals(form))).toEqual([
      'code_a', 'code_b', 'code_c', 'code_d', 'code_e', 'code_f', 'code_g', 'code_h', 'code_i', 'code_j',
    ])
  })

  it('finds the codes, so a broken pattern does not pass in silence', () => {
    expect(hits.length).toBeGreaterThanOrEqual(20)
  })

  it('the SPA, its tests and the mock use only codes the API has', () => {
    const unknown = hits.filter((hit) => !rules.errorCodes.includes(hit.code))
    expect(unknown).toEqual([])
  })
})
