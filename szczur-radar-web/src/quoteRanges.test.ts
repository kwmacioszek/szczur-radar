import { describe, expect, it } from 'vitest'
import type { AssessmentOutput, Claim, PostItem, PostPage, Quote, QuoteDocument, QuoteField, Target } from './api/posts'
import post from './contract/post.json'
import postsPage from './contract/posts-page.json'
import { installMock } from './contract/mockApi'
import { highlights, type Segment } from './quoteRanges'
import { normalizeWhitespace } from './whitespace'

// The cases of research.md section 5 (context/changes/reader-quote-highlighting): rule D6 of the validator
// (`QuoteIsFragmentRule`) with a map back to the original text, the choice of a repeated anchor's match, and the
// merging of ranges. Cases 2, 3, 16, 24 and 25 take the text of a real post from the API's fixtures.

function quote(text: string, field: QuoteField = 'body', document: QuoteDocument = 'item'): Quote {
  return { document, field, quote: text }
}

function target(id: string, anchor: Quote, claimIds: string[] = []): Target {
  return {
    id,
    kind: 'company',
    anchor,
    stance: { direction: claimIds.length ? 'bullish' : 'not_expressed', assertiveness: null, claim_ids: claimIds },
    reference: 'explicit',
  }
}

function claim(id: string, targetIds: string[], evidence: Quote): Claim {
  return { id, kind: 'opinion', attribution: 'author', target_ids: targetIds, evidence, statement: 'Teza.' }
}

function output(targets: Target[], claims: Claim[] = []): AssessmentOutput {
  return { relevance: 'investment_related', modifiers: [], targets, claims, flags: [] }
}

/** The body's highlights of an assessment with these targets and claims. */
function body(text: string, targets: Target[], claims: Claim[] = []): Segment[] {
  return highlights(null, text, output(targets, claims)).body
}

/** The marked ranges `[start, end)` of the segments, in UTF-16 code units of the field. */
function ranges(segments: Segment[]): [number, number][] {
  const result: [number, number][] = []
  let at = 0
  for (const segment of segments) {
    if (segment.marked) result.push([at, at + segment.text.length])
    at += segment.text.length
  }
  return result
}

function marked(segments: Segment[]): string[] {
  return segments.filter((segment) => segment.marked).map((segment) => segment.text)
}

function text(segments: Segment[]): string {
  return segments.map((segment) => segment.text).join('')
}

// --- texts of real posts ---------------------------------------------------------------------------------------

/**
 * szczur-radar-api src/test/resources/fixtures/assessor/gold/posts.json, `gielda-2026-10-02-009`: U+00A0 between
 * words, where the model (fixtures/llm/recordings/deepseek-flash/gielda-2026-10-02-009.json, c2) wrote a space.
 */
const NBSP_POST =
  'Witam #gielda, to mój pierwszy wpis tutaj. Przyszedłem wam się do czegoś przyznać. Inwestuję od kilku lat ale zdecydowana większość moich ruchów giełdowych to było kupowanie #orlen jak trochę spadł i sprzedawanie jak trochę urósł. Do tej pory działało bezbłędnie. No ale aktualnie jestem posiadaczem 750 akcji średnio po 150 (╯°□°）╯︵ ┻━┻\n\n! czas dokupić, gorzej już nie będzie prawda?'

/**
 * szczur-radar-api src/test/resources/fixtures/reddit/search-posts-inwestowanie.json, post `1xgn59l` (the title and
 * `selftext` as the mapper keeps them), with quotes of fixtures/llm/scenario-days/reddit-1xgn59l.json: c3 ends with
 * a space where the post has `\n\n`, and c2 quotes the title.
 */
const REDDIT_TITLE = 'Co musi się wydarzyć by wycofać się z S&P500 lub innego ETF'
const REDDIT_BODY =
  'Chciałem zasięgnąć opinii na temat inwestowania w ETF-y. W moim portfelu największy udział ma S&P 500. Inwestuję z myślą o emeryturze (horyzont ok. 25 lat).\n\nDużo mówi się o bańce AI, kryzysach itp. Chciałbym poznać wasze zdanie: co musiałoby się wydarzyć, żebyście zrezygnowali z dalszego inwestowania w S&P 500 lub zaczęli go wyprzedawać? Spadek o 30%? Wojna? Kryzys związany z AI albo kryzys bankowy? Gdzie jest ta granica, po przekroczeniu której warto powiedzieć sobie „dość”?\n\nDobrze to przemyśleć teraz, dopóki nie ma paniki. Jaki jest wasz pomysł?'
const REDDIT_C3 =
  'co musiałoby się wydarzyć, żebyście zrezygnowali z dalszego inwestowania w S&P 500 lub zaczęli go wyprzedawać? Spadek o 30%? Wojna? Kryzys związany z AI albo kryzys bankowy? Gdzie jest ta granica, po przekroczeniu której warto powiedzieć sobie „dość”? '

/**
 * szczur-radar-api src/test/resources/fixtures/assessor/gold/posts.json, `gielda-2026-10-01-031`, with the quotes
 * of fixtures/llm/recordings/deepseek-flash/gielda-2026-10-01-031.json: the anchor `micrus` is at 20 and at 215,
 * and only the second lies in a quote of its claims (c1 39–139, c2 162–222).
 */
const MICRUS_POST =
  'Grubasowi znowu się micrus nie podoba. Jak złe wyniki to kibel, bo złe wyniki, a jak zajebiste wyniki do kibel, bo następne mogą być gorsze nawet pomimo tego, że Sanjaya mówi, że 2027 dalej będzie dobrym rokiem dla micrusa xD\n#gielda '

/**
 * szczur-radar-api src/test/resources/fixtures/assessor/gold/posts.json, `gielda-2026-10-01-016`, with the quotes
 * of fixtures/llm/recordings/deepseek-flash/gielda-2026-10-01-016.json: emoji (surrogate pairs) before the quotes,
 * so UTF-16 offsets differ from code points (ACN: UTF-16 121–124, code points 119–122), and at a quote's end.
 */
const EMOJI_POST =
  '**Dzisiaj raportują - 01.10.2026** (top 10 według kapitalizacji, > $10B, USA)\n\u{1F305}  = przed otwarciem\n\u{1F319} = po zamknięciu\n\n[ACN](<url> (Accenture plc) — \u{1F305}\n[NKE](<url> (Nike, Inc.) — \u{1F319}\n\nWyniki pojawią się na tagu po zamknięciu sesji.\nWszystkie wyniki z ostatnich 90 dni dostępne [na stronie](<url>\n\n#gielda #wykopindex #krachsmieciuchindex'

// --- the table -------------------------------------------------------------------------------------------------

describe('a quote found by rule D6 (white space of contract §10)', () => {
  it('1: an exact match marks its range', () => {
    expect(ranges(body('Kupuję XTB dziś', [target('t1', quote('XTB'))]))).toEqual([[7, 10]])
  })

  it('2: a space of the quote matches a no-break space of the post (gielda-2026-10-02-009)', () => {
    const segments = body(NBSP_POST, [target('t1', quote('#orlen'), ['c1', 'c2'])], [
      claim('c1', ['t1'], quote('aktualnie jestem posiadaczem 750 akcji średnio po 150')),
      claim('c2', ['t1'], quote('czas dokupić, gorzej już nie będzie prawda?')),
    ])
    expect(marked(segments)).toEqual([
      '#orlen',
      'aktualnie jestem posiadaczem 750 akcji średnio po 150',
      'czas dokupić, gorzej już nie będzie prawda?',
    ])
  })

  it('3: a quote ending in a space ends its mark at the last character, before the line break (reddit-1xgn59l)', () => {
    const result = highlights(REDDIT_TITLE, REDDIT_BODY, output(
      [target('t1', quote('S&P 500'), ['c1', 'c2', 'c3']), target('t2', quote('ETF', 'title'), ['c2'])],
      [
        claim('c1', ['t1'], quote('W moim portfelu największy udział ma S&P 500.')),
        claim('c2', ['t1', 't2'], quote(REDDIT_TITLE, 'title')),
        claim('c3', ['t1'], quote(REDDIT_C3)),
      ],
    ))
    const c3 = result.body.findIndex((segment) => segment.marked && segment.text.startsWith('co musiałoby'))
    expect(result.body[c3].text).toBe(REDDIT_C3.trimEnd())
    expect(result.body[c3 + 1]).toEqual({ text: '\n\nDobrze to przemyśleć teraz, dopóki nie ma paniki. Jaki jest wasz pomysł?', marked: false })
  })

  it('4: a quote across a line break is one range with the break inside it', () => {
    expect(body('ropa\ntanieje', [], [claim('c1', [], quote('ropa tanieje'))])).toEqual([
      { text: 'ropa\ntanieje', marked: true },
    ])
  })

  it('5: a run of mixed white space matches one space', () => {
    expect(ranges(body('a \n\t　b', [], [claim('c1', [], quote('a b'))]))).toEqual([[0, 6]])
  })

  it('6: white space at the start of the field does not shift the range', () => {
    expect(ranges(body('  \nabc def', [target('t1', quote('abc'))]))).toEqual([[3, 6]])
  })

  it('7: a character outside the set (U+200B) is not white space, as in D6', () => {
    expect(ranges(body('ab​c', [], [claim('c1', [], quote('abc'))]))).toEqual([])
  })

  it('8: case matters, as in D6: no case-insensitive fallback', () => {
    expect(ranges(body('spy to rynek', [target('t1', quote('SPY'))]))).toEqual([])
  })

  it('9: a quote without the post\'s markdown is not found, and the other quotes are still marked', () => {
    expect(marked(body('**TA** uses charts', [target('t1', quote('charts'))], [claim('c1', [], quote('TA uses'))])))
      .toEqual(['charts'])
  })

  it('10: a quote of only white space, or empty, is left out (D7)', () => {
    expect(body('a b', [target('t1', quote(' \n'))], [claim('c1', [], quote(''))])).toEqual([
      { text: 'a b', marked: false },
    ])
  })

  it('11: a quote of a null field marks nothing, and the other field keeps its marks (D5)', () => {
    const result = highlights(null, 'Orlen ogłasza buyback', output([target('t1', quote('Orlen', 'title'))], [
      claim('c1', [], quote('buyback')),
    ]))
    expect(result.title).toEqual([])
    expect(marked(result.body)).toEqual(['buyback'])
  })

  it('12: a quote of another document than the item is left out', () => {
    expect(ranges(body('Orlen ogłasza buyback', [target('t1', quote('Orlen', 'body', 'parent_post'))], [
      claim('c1', [], quote('buyback', 'body', 'parent_comment')),
    ]))).toEqual([])
  })

  it('13: a quote of the title marks the title, not the body', () => {
    const result = highlights('Orlen ogłasza buyback', 'Orlen ogłasza buyback', output([], [
      claim('c1', [], quote('ogłasza buyback', 'title')),
    ]))
    expect(marked(result.title)).toEqual(['ogłasza buyback'])
    expect(marked(result.body)).toEqual([])
    expect(text(result.title)).toBe('Orlen ogłasza buyback')
  })
})

describe('the match chosen for a repeated quote', () => {
  it('14: a repeated claim quote marks its first match', () => {
    expect(ranges(body('x A y A', [], [claim('c1', [], quote('A'))]))).toEqual([[2, 3]])
  })

  it('15: a repeated anchor whose first match lies in its claim\'s quote marks the first', () => {
    expect(ranges(body('Kupiłem PKO, bo PKO jest tanie', [target('t1', quote('PKO'), ['c1'])], [
      claim('c1', ['t1'], quote('Kupiłem PKO')),
    ]))).toEqual([[0, 11]])
  })

  it('16: a repeated anchor marks the match in its claim\'s quote, not the first (gielda-2026-10-01-031)', () => {
    const segments = body(MICRUS_POST, [
      target('t1', quote('micrus'), ['c1', 'c2']),
      target('t2', quote('kibel'), ['c1']),
    ], [
      claim('c1', ['t1', 't2'], quote('Jak złe wyniki to kibel, bo złe wyniki, a jak zajebiste wyniki do kibel, bo następne mogą być gorsze')),
      claim('c2', ['t1'], quote('Sanjaya mówi, że 2027 dalej będzie dobrym rokiem dla micrusa')),
    ])
    expect(ranges(segments)).toEqual([[39, 139], [162, 222]])
    expect(MICRUS_POST.indexOf('micrus')).toBe(20)
    // Without its claim's quote the anchor is at its first match; with it, at the match at 215, inside the quote.
    expect(ranges(body(MICRUS_POST, [target('t1', quote('micrus'), ['c2'])]))).toEqual([[20, 26]])
    expect(ranges(body(MICRUS_POST, [target('t1', quote('micrus'), ['c2'])], [
      claim('c2', ['t1'], quote('micrusa xD')),
    ]))).toEqual([[215, 225]])
  })

  it('16: a claim of another target does not draw the anchor to its match', () => {
    expect(ranges(body('PKO tanieje, a PKO BP to inna sprawa', [target('t1', quote('PKO'))], [
      claim('c1', ['t2'], quote('PKO BP')),
    ]))).toEqual([[0, 3], [15, 21]])
  })

  it('17: a repeated anchor without claims marks its first match', () => {
    expect(ranges(body('USD rośnie, USD spada', [target('t1', quote('USD'))]))).toEqual([[0, 3]])
  })

  it('22: an anchor inside another anchor is marked at its first match, inside the other one', () => {
    expect(body('PLTR i PL', [target('t1', quote('PLTR')), target('t2', quote('PL'))])).toEqual([
      { text: 'PLTR', marked: true },
      { text: ' i PL', marked: false },
    ])
  })

  it('23: overlapping matches are matches: the first one is chosen', () => {
    expect(ranges(body('aaa', [target('t1', quote('aa'))]))).toEqual([[0, 2]])
    // The second, overlapping match is found when it lies in the target's claim.
    expect(ranges(body('aaab', [target('t1', quote('aa'), ['c1'])], [claim('c1', ['t1'], quote('aab'))]))).toEqual([[1, 4]])
  })

  it('26: a target without claims has its anchor marked', () => {
    expect(marked(body('Wczoraj Enel-Med podał wyniki, a rynek spada', [
      target('t1', quote('Enel-Med')),
      target('t2', quote('rynek'), ['c1']),
    ], [claim('c1', ['t2'], quote('rynek spada'))]))).toEqual(['Enel-Med', 'rynek spada'])
  })
})

describe('ranges merged into one mark', () => {
  it('18: an anchor inside its claim\'s quote gives one mark', () => {
    expect(body('Dla Orlenu to dobra wiadomość', [target('t1', quote('Orlenu'), ['c1'])], [
      claim('c1', ['t1'], quote('Dla Orlenu to dobra wiadomość')),
    ])).toEqual([{ text: 'Dla Orlenu to dobra wiadomość', marked: true }])
  })

  it('19: an anchor equal to its claim\'s quote gives one mark', () => {
    expect(body('Pompujemy', [target('t1', quote('Pompujemy'), ['c1'])], [claim('c1', ['t1'], quote('Pompujemy'))]))
      .toEqual([{ text: 'Pompujemy', marked: true }])
  })

  it('20: partly overlapping quotes give one mark', () => {
    expect(body('A B C D E', [], [claim('c1', [], quote('A B C')), claim('c2', [], quote('C D'))])).toEqual([
      { text: 'A B C D', marked: true },
      { text: ' E', marked: false },
    ])
  })

  it('21: touching quotes give one mark', () => {
    expect(body('AB', [], [claim('c1', [], quote('A')), claim('c2', [], quote('B'))])).toEqual([
      { text: 'AB', marked: true },
    ])
  })
})

describe('UTF-16 offsets', () => {
  it('24: an emoji before the quote shifts its range by two code units (gielda-2026-10-01-016)', () => {
    const segments = body(EMOJI_POST, [target('t1', quote('ACN')), target('t2', quote('NKE'))])
    expect(ranges(segments)).toEqual([[121, 124], [154, 157]])
    expect(marked(segments)).toEqual(['ACN', 'NKE'])
  })

  it('25: an emoji at the end of a quote is marked whole, both units of its pair (gielda-2026-10-01-016)', () => {
    const c1 = '[ACN](<url> (Accenture plc) — \u{1F305}'
    const segments = body(EMOJI_POST, [], [claim('c1', ['t1'], quote(c1))])
    expect(marked(segments)).toEqual([c1])
    expect(ranges(segments)).toEqual([[120, 152]])
    expect(marked(segments)[0].endsWith('\u{1F305}')).toBe(true)
  })
})

describe('the field kept whole', () => {
  it('27: an assessment with nothing to mark (the prefilter\'s, or none) gives the field whole, unmarked', () => {
    const prefilter = highlights('Tytuł', 'https://stooq.pl/q/?s=cdr', output([]))
    expect(prefilter).toEqual({
      title: [{ text: 'Tytuł', marked: false }],
      body: [{ text: 'https://stooq.pl/q/?s=cdr', marked: false }],
      any: false,
    })
    expect(highlights('Tytuł', 'https://stooq.pl/q/?s=cdr', null)).toEqual(prefilter)
    expect(highlights(null, null, null)).toEqual({ title: [], body: [], any: false })
  })

  it('28: highlighting off shows the same text: the segments without their marks are the field', () => {
    const segments = body('Dla Orlenu to dobra wiadomość, ropa\ntanieje.', [target('t1', quote('Orlenu'))], [
      claim('c1', [], quote('ropa tanieje')),
    ])
    expect(marked(segments)).toEqual(['Orlenu', 'ropa\ntanieje'])
    expect(text(segments)).toBe('Dla Orlenu to dobra wiadomość, ropa\ntanieje.')
  })

  it('29: the segments of every field of the real posts above are the field', () => {
    for (const field of [NBSP_POST, REDDIT_TITLE, REDDIT_BODY, MICRUS_POST, EMOJI_POST]) {
      const segments = body(field, [target('t1', quote('a'))], [claim('c1', [], quote('e'))])
      expect(text(segments)).toBe(field)
      expect(segments.every((segment) => segment.text.length > 0)).toBe(true)
    }
  })

  it('marks nothing and does not throw on an output that is not what the contract says', () => {
    const broken = [
      { targets: null, claims: null },
      { targets: [null, { id: 't1', anchor: null }], claims: [{ id: 'c1', evidence: { document: 'item', field: 'body' } }] },
      { targets: [{ id: 't1', anchor: { document: 'item', field: 'body', quote: 'a' } }], claims: [{ id: 'c1', target_ids: 'x' }] },
    ] as unknown as AssessmentOutput[]
    for (const output of broken) {
      expect(() => highlights('a', 'a', output)).not.toThrow()
      expect(text(highlights('a', 'a', output).body)).toBe('a')
    }
  })

  it('any is true only when a segment of either field is marked', () => {
    expect(highlights('Orlen', null, output([target('t1', quote('Orlen', 'title'))])).any).toBe(true)
    expect(highlights('Orlen', 'PKO', output([target('t1', quote('PKN'))])).any).toBe(false)
  })
})

describe('30: the white space set of contract §10', () => {
  it('U+0085, U+2028, U+3000 and U+202F are white space, and a quote matches across them', () => {
    expect(body('a\u0085b c　d e', [], [claim('c1', [], quote('a b c d e'))])).toEqual([
      { text: 'a\u0085b c　d e', marked: true },
    ])
  })

  it('normalizes like Whitespace.normalize: each character a space, runs one space, the ends trimmed', () => {
    expect(normalizeWhitespace('\u0085 a  b\t　c  ')).toBe('a b c')
    expect(normalizeWhitespace(' \n\t')).toBe('')
    expect(normalizeWhitespace('a​b﻿')).toBe('a​b﻿')
  })
})

// --- the data the SPA is shown -----------------------------------------------------------------------------------

/** The quotes of the post's assessment that point at the post itself: anchors and claim quotes. */
function quotesOf(item: PostItem): Quote[] {
  const assessment = item.assessment?.output
  if (!assessment) return []
  return [...assessment.targets.map((t) => t.anchor), ...assessment.claims.map((c) => c.evidence)].filter(
    (q) => q.document === 'item',
  )
}

/**
 * The quotes of the post that `highlights` does not find: each alone (an anchor of a target without claims), found
 * when exactly its text, normalized, is marked. Also checks that the segments of the whole assessment are the fields.
 */
function notFound(item: PostItem): Quote[] {
  const whole = highlights(item.title, item.body, item.assessment?.output ?? null)
  expect(text(whole.title)).toBe(item.title ?? '')
  expect(text(whole.body)).toBe(item.body ?? '')
  return quotesOf(item).filter((q) => {
    const alone = highlights(item.title, item.body, output([target('t', q)]))
    const found = marked(alone[q.field])
    return !(found.length === 1 && normalizeWhitespace(found[0]) === normalizeWhitespace(q.quote))
  })
}

async function mockFeed(): Promise<PostItem[]> {
  const api = await installMock()
  const items: PostItem[] = []
  // Every post of the feed: the scope "all" (4 pages of 50), not only the investment posts of the default scope.
  for (let page = 0; page <= 3; page++) {
    const response = await api.call('GET', `/api/posts?page=${page}&size=50&scope=all`)
    expect(response.status).toBe(200)
    items.push(...(response.body as PostPage).items)
  }
  return items
}

describe('every quote the SPA is shown is found', () => {
  it('in the contract files post.json and posts-page.json', () => {
    const items = [post as unknown as PostItem, ...(postsPage as unknown as PostPage).items]
    const quotes = items.flatMap(quotesOf)
    expect(quotes.length).toBeGreaterThan(0)
    expect(items.flatMap(notFound)).toEqual([])
  })

  it('in the mock\'s 165 posts of the feed, titles and null bodies included', async () => {
    const items = await mockFeed()
    expect(items).toHaveLength(165)
    const quotes = items.flatMap(quotesOf)
    expect(quotes.length).toBeGreaterThan(0)
    expect(quotes.some((q) => q.field === 'title')).toBe(true)
    expect(items.some((item) => item.body === null && quotesOf(item).length > 0)).toBe(true)
    expect(items.flatMap(notFound)).toEqual([])
  })

  it('the check is red for a quote the post does not have', () => {
    const copy = structuredClone(post) as unknown as PostItem
    const first = copy.assessment!.output.claims[0].evidence
    first.quote = 'tego zdania nie ma w poście'
    expect(notFound(copy)).toEqual([first])
  })
})
