// The places of a post's title and body that its assessment rests on: the anchor of each target and the quote of each
// claim, to highlight in the post's panel. A quote has no position (contract V2 §3), only its field and its text; the
// validator's guarantee is D6, `Whitespace.normalize(field).contains(Whitespace.normalize(quote))`, case-sensitive
// (szczur-radar-api `QuoteIsFragmentRule`). So a quote is found here by that rule, in the field normalized with a map
// of each of its code units back to the original, and its range is in UTF-16 code units of the original text. A
// change of the white space set (§10) changes `whitespace.ts` with `contract/rules.json`.
import type { AssessmentOutput, Claim, Quote, QuoteField, Target } from './api/posts'
import { normalizeWhitespace, WHITE_SPACE } from './whitespace'

/** A piece of a field: the segments of a field, in order, are the whole field. */
export interface Segment {
  text: string
  marked: boolean
}

/** The segments of the post's title and body (none for a field that is null); `any` when a segment is marked. */
export interface PostHighlights {
  title: Segment[]
  body: Segment[]
  any: boolean
}

/** `[start, end)` in UTF-16 code units of the original field. */
type Range = readonly [number, number]

const WHITE_SPACE_UNIT = new RegExp(`[${WHITE_SPACE}]`)

/** The field normalized like `normalizeWhitespace`, and for each code unit of it the index of its origin. */
interface Normalized {
  text: string
  /** The origin of each code unit; a space that replaced a run of white space maps to the run's first character. */
  origin: number[]
}

function normalizeWithOrigin(field: string): Normalized {
  let text = ''
  const origin: number[] = []
  let pending = -1
  for (let i = 0; i < field.length; i++) {
    const unit = field[i]
    if (WHITE_SPACE_UNIT.test(unit)) {
      if (pending < 0) pending = i
      continue
    }
    if (pending >= 0 && text.length > 0) {
      text += ' '
      origin.push(pending)
    }
    pending = -1
    text += unit
    origin.push(i)
  }
  return { text, origin }
}

/**
 * The range of the match of `length` units at `at` of the normalized field. A normalized quote starts and ends with
 * a character that is not white space, so the range starts and ends with the same characters in the original. Each
 * unit of a surrogate pair has its own origin, so a quote that holds the whole pair marks it whole; one that ends or
 * starts inside a pair (a lone surrogate, which D6's `contains` accepts as well) splits it at the mark's edge.
 */
function rangeAt(field: Normalized, at: number, length: number): Range {
  return [field.origin[at], field.origin[at + length - 1] + 1]
}

/** Every match of `quote` in the normalized field, overlapping ones too, as ranges of the original. */
function* occurrences(field: Normalized, quote: string): Generator<Range> {
  for (let at = field.text.indexOf(quote); at >= 0; at = field.text.indexOf(quote, at + 1)) {
    yield rangeAt(field, at, quote.length)
  }
}

/** The quote normalized, or null when it is not one of this field's quotes or nothing is left of it (D5, D7). */
function quoteIn(quote: Quote | null | undefined, field: QuoteField): string | null {
  if (!quote || quote.document !== 'item' || quote.field !== field || typeof quote.quote !== 'string') return null
  const normalized = normalizeWhitespace(quote.quote)
  return normalized === '' ? null : normalized
}

function contains(outer: Range, inner: Range): boolean {
  return outer[0] <= inner[0] && inner[1] <= outer[1]
}

function list<T>(items: readonly T[] | null | undefined): readonly T[] {
  return Array.isArray(items) ? items : []
}

/**
 * The ranges of one field: each claim's quote at its first match; each target's anchor at its first match that lies
 * within the quote of one of its own claims (a claim with the target among its `target_ids`) in this field, else at
 * its first match — a target without claims too. A quote without a match is left out.
 */
function rangesOf(text: string, field: QuoteField, output: AssessmentOutput): Range[] {
  const normalized = normalizeWithOrigin(text)
  const ranges: Range[] = []
  const claimRanges: { claim: Claim; range: Range }[] = []
  for (const claim of list(output.claims)) {
    const quote = quoteIn(claim?.evidence, field)
    if (quote === null) continue
    const first = occurrences(normalized, quote).next()
    if (first.done) continue
    ranges.push(first.value)
    claimRanges.push({ claim, range: first.value })
  }
  for (const target of list<Target>(output.targets)) {
    const quote = quoteIn(target?.anchor, field)
    if (quote === null) continue
    const own = claimRanges.filter(({ claim }) => list(claim.target_ids).includes(target.id)).map(({ range }) => range)
    let chosen: Range | null = null
    for (const range of occurrences(normalized, quote)) {
      chosen ??= range
      if (own.length === 0 || own.some((claimRange) => contains(claimRange, range))) {
        chosen = range
        break
      }
    }
    if (chosen) ranges.push(chosen)
  }
  return ranges
}

/** The ranges sorted, with the overlapping and the touching ones merged into one. */
function merged(ranges: Range[]): Range[] {
  const result: [number, number][] = []
  for (const [start, end] of [...ranges].sort((a, b) => a[0] - b[0] || a[1] - b[1])) {
    const last = result.at(-1)
    if (last && start <= last[1]) last[1] = Math.max(last[1], end)
    else result.push([start, end])
  }
  return result
}

/** The field cut at the ranges' edges: the segments, in order, are the whole field; empty ones are left out. */
function segmentsOf(text: string, ranges: Range[]): Segment[] {
  const segments: Segment[] = []
  let at = 0
  for (const [start, end] of merged(ranges)) {
    if (start > at) segments.push({ text: text.slice(at, start), marked: false })
    segments.push({ text: text.slice(start, end), marked: true })
    at = end
  }
  if (at < text.length) segments.push({ text: text.slice(at), marked: false })
  return segments
}

function fieldSegments(text: string | null, field: QuoteField, output: AssessmentOutput | null): Segment[] {
  if (typeof text !== 'string') return []
  try {
    return segmentsOf(text, output ? rangesOf(text, field, output) : [])
  } catch {
    // An output that is not what the contract says marks nothing; the text is still shown whole.
    return segmentsOf(text, [])
  }
}

/**
 * The title and the body of a post cut into segments, marked where its assessment's quotes of `document: item` are
 * found by rule D6 (contract V2 §10). Never throws: what cannot be found is not marked.
 */
export function highlights(title: string | null, body: string | null, output: AssessmentOutput | null): PostHighlights {
  const titleSegments = fieldSegments(title, 'title', output)
  const bodySegments = fieldSegments(body, 'body', output)
  return {
    title: titleSegments,
    body: bodySegments,
    any: [...titleSegments, ...bodySegments].some((segment) => segment.marked),
  }
}
