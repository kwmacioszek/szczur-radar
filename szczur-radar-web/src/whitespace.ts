// The white space of contract-v2.md §10, as the API has it (szczur-radar-api `text/Whitespace.java`): the feed
// filter strips it from the ends of its text, and the quote highlighting finds a quote the way the validator does
// (D6). The set is a copied rule: `contract/rules.test.ts` keeps it equal to `contract/rules.json`, which the API's
// `SpaRulesTest` keeps equal to the server.

/**
 * The body of a regex character class (for use inside `[...]`) matching exactly the set of contract-v2.md §10.
 * `String.trim()` and `\s` are different sets: they keep U+0085 and U+001C–U+001F and drop U+FEFF. Every element is
 * in the BMP, so testing single UTF-16 code units gives what the API's test of code points gives.
 */
export const WHITE_SPACE = '\\t-\\r\\x1C-\\x20\\x85\\xA0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000'

const RUNS = new RegExp(`[${WHITE_SPACE}]+`, 'g')

/**
 * The normalization of §10, like `Whitespace.normalize`: every white space character becomes a space, runs of them
 * one space, both ends are trimmed. Nothing else changes (case, markdown, quotes, NFC).
 */
export function normalizeWhitespace(text: string): string {
  const spaced = text.replace(RUNS, ' ')
  const start = spaced.startsWith(' ') ? 1 : 0
  const end = spaced.endsWith(' ') ? spaced.length - 1 : spaced.length
  return start >= end ? '' : spaced.slice(start, end)
}
