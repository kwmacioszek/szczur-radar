# measurement — live runs and recordings (test-only)

Code here calls real LLM APIs and never runs in CI. Keys come only from your shell; they never go
into the repo, CI or Railway. Keep each provider's settings in its own file outside the repo
(`chmod 600`), e.g. `~/.config/szczur-radar/<provider>.env`:

```bash
export LLM_API_PROVIDER=<gemini|deepseek|openrouter> LLM_MODEL=<model id> LLM_API_KEY=<key>
```

A run creates one `LlmClient` (`LlmClientFactory.create(...)`) and reuses it for every post: the
client's HTTP pools and threads are not closed (`llm/CLAUDE.md`).

Tests here are tagged `measurement`: the default `./mvnw test` / `verify` (and CI) skip them, and
the `measurement` profile runs only them — no Spring context, and no Docker except `ReadCostProbe`
(below), which starts its own Postgres:

```bash
( source ~/.config/szczur-radar/<provider>.env && ./mvnw -Pmeasurement test -Dtest=<Class> )
```

## Live smoke (`LiveSmokeTest`, plan phase 4)

Assesses the first 30 assessable posts of
`context/archive/2026-09-27-assessment-contract-harness/pilot/wykop-gielda-sample-2026-09-29.json` through
`Assessor` (prefilter, one call, parser, D1–D15) with the provider from `LLM_*`, and prints each
result and a summary: inputs read, prefilter rejections, model calls (the denominator), contract
compliance, failure classes, schema rules broken (`schema:additionalProperties`,
`schema:uniqueItems` close checks N1/N2 of `implementation-notes.md`), the model ids reported,
tokens (with cache), median time, retries and flex fallbacks. Nothing is written to the repo.
`-Dsmoke.sample=<path>` reads another sample of the same shape.

```bash
# one run per provider; the three runs of the plan:
#   gemini      LLM_MODEL=gemini-3.1-flash-lite
#   deepseek    LLM_MODEL=deepseek-v4-flash
#   openrouter  LLM_MODEL=openai/gpt-6-luna LLM_SERVICE_TIER=flex LLM_TIMEOUT=5m
( source ~/.config/szczur-radar/gemini.env && ./mvnw -Pmeasurement test -Dtest=LiveSmokeTest )
```

Pass mark per provider (plan, phase 4): compliance ≥ 90 % and at most one `provider_error` or
`invalid_structured_output`. Put the summaries (with the denominator; for Luna flex the retries,
fallbacks and median time) in the PR description.

## Recording provider payloads (`src/test/resources/fixtures/<provider>/`)

The client tests (`llm/*ClientTest`) replay one real success response per provider on a local HTTP
server. To re-record one, run from `szczur-radar-api/` (the request is example 1 of
`context/foundation/llm-assessment/examples.md`; the key is read from the env file and never
printed). Check the saved body for keys and personal data before committing.

```bash
# request body: system prompt + example 1 input + the V2 schema simplified per provider exactly as
# llm/transport/ProviderSchemas does ($ref inlined; Gemini without count limits; DeepSeek also without
# lengths; OpenRouter also without uniqueItems, which OpenAI strict mode rejects)
python3 - <<'EOF' > /tmp/llm-request.json
import json
schema = json.load(open("src/main/resources/assessor/assessment-output-v2.schema.json"))
def simplify(node, drop, props=False):
    if isinstance(node, dict):
        if not props and "$ref" in node:
            return simplify(schema["$defs"][node["$ref"].split("/")[-1]], drop)
        return {k: simplify(v, drop, not props and k == "properties") for k, v in node.items()
                if props or k not in drop | {"$defs", "$schema"}}
    return [simplify(v, drop) for v in node] if isinstance(node, list) else node
counts = {"minItems", "maxItems"}
post = {"schema_version": "AssessmentInputV1", "item": {"item_type": "post",
        "published_at": "2026-09-28T16:36:16+02:00", "channels": ["gielda"], "title": None,
        "body": "to koniec dla pamięciorzy \n#gielda "},
        "context": {"parent_post": None, "parent_comment": None}}
print(json.dumps({"system": "Oceń wpis według kontraktu. Zwróć wyłącznie JSON zgodny ze schematem.",
                  "user": json.dumps(post, ensure_ascii=False, separators=(",", ":")),
                  "gemini": simplify(schema, counts),
                  "deepseek": simplify(schema, counts | {"minLength", "maxLength"}),
                  "openrouter": simplify(schema, counts | {"minLength", "maxLength", "uniqueItems"})},
                 ensure_ascii=False))
EOF

# DeepSeek: JSON mode, thinking off, schema in the system prompt after the client's fixed paragraph
# (DeepSeekClient.SCHEMA_INSTRUCTION). Run it twice: the second answer reports prompt cache hits.
( source ~/.config/szczur-radar/deepseek.env; python3 - <<'EOF' |
import json, os; r = json.load(open("/tmp/llm-request.json"))
print(json.dumps({"model": os.environ["LLM_MODEL"], "temperature": 0,
  "response_format": {"type": "json_object"}, "thinking": {"type": "disabled"},
  "messages": [{"role": "system", "content": r["system"] + "\n\nReturn exactly one JSON object, with no other text, that conforms to this JSON Schema:\n" + json.dumps(r["deepseek"], ensure_ascii=False, separators=(",", ":"))},
               {"role": "user", "content": r["user"]}]}, ensure_ascii=False))
EOF
  curl -sS https://api.deepseek.com/chat/completions -H "Authorization: Bearer $LLM_API_KEY" \
    -H 'Content-Type: application/json' --data-binary @- ) > src/test/resources/fixtures/deepseek/chat-completion.json

# Gemini (Google AI Studio): generateContent with a response JSON schema
( source ~/.config/szczur-radar/gemini.env; python3 - <<'EOF' |
import json; r = json.load(open("/tmp/llm-request.json"))
print(json.dumps({"systemInstruction": {"parts": [{"text": r["system"]}]},
  "contents": [{"role": "user", "parts": [{"text": r["user"]}]}],
  "generationConfig": {"temperature": 0, "responseMimeType": "application/json",
                       "responseJsonSchema": r["gemini"]}}, ensure_ascii=False))
EOF
  curl -sS "https://generativelanguage.googleapis.com/v1beta/models/$LLM_MODEL:generateContent" \
    -H "x-goog-api-key: $LLM_API_KEY" -H 'Content-Type: application/json' --data-binary @- ) \
  > src/test/resources/fixtures/gemini/generate-content.json

# OpenRouter (flex upstream for Luna): strict json_schema
( source ~/.config/szczur-radar/openrouter.env; python3 - <<'EOF' |
import json, os; r = json.load(open("/tmp/llm-request.json"))
print(json.dumps({"model": os.environ["LLM_MODEL"], "temperature": 0,
  "response_format": {"type": "json_schema", "json_schema": {"name": "json_schema", "strict": True, "schema": r["openrouter"]}},
  "provider": {"only": ["openai/flex"], "allow_fallbacks": False},
  "messages": [{"role": "system", "content": r["system"]}, {"role": "user", "content": r["user"]}]}, ensure_ascii=False))
EOF
  curl -sS https://openrouter.ai/api/v1/chat/completions -H "Authorization: Bearer $LLM_API_KEY" \
    -H 'Content-Type: application/json' --data-binary @- ) > src/test/resources/fixtures/openrouter/chat-completion.json
```

The recordings only need to be real responses of the API shape; whether the model's answer meets
the contract is measured separately (live smoke, gold recordings).

## Gold sample (`WykopGoldSampler`, plan phase 5)

Reads every #gielda entry and link added on the requested days through
`sources/wykop/WykopRepository` (Wykop search API: `GET search/entries` and `GET search/links` with
`tags[]`, `date_from`/`date_to`, 50 per page until `pagination.total`), maps
each element with `sources/wykop/WykopMapper`, anonymizes it (`@nick` and authors' nicks →
`@uzytkownikN`, URLs → `<url>`, white space untouched), drops entries without content (`Prefilter`),
draws 60 posts per day with a fixed seed and writes
`src/test/resources/fixtures/assessor/gold/posts.json` (`[{post_id, day, input}]`). Raw API answers
are never written. Days 2026-09-28 and 2026-09-29 (the pilots) are refused. Each post records
`media: {photo, embed, survey}` (presence only) for the labeling sheet; the model sees text only.
Links to the original posts are not written anywhere (a link leads to the author).

```bash
# keys of a Wykop app (dev.wykop.pl), only in your shell
( export WYKOP_KEY=… WYKOP_SECRET=… && \
  ./mvnw -Pmeasurement test -Dtest=WykopGoldSampler -Dgold.days=<d1>,<d2> )
# optional: -Dgold.perDay=60 -Dgold.seed=20261004 -Dgold.out=<path>
```

Check the printed counts and skim `posts.json` for nicks or names the anonymizer missed before
committing it. Then label every post in
`context/archive/2026-09-27-assessment-contract-harness/pilot/labeling-gold.html` (guidelines v1.0) and save the
export as `src/test/resources/fixtures/assessor/gold/labels.json`. `GoldDataTest` is skipped until
the files exist and mandatory from then on (≥ 100 posts not marked "hard", two days, no nicks or
URLs, every anchor taken from its post). Metrics: `GoldMetrics` (thresholds in `GoldMetrics.Metric`).

### Metric definitions (`GoldMetrics`, the same in CI and in the report)

Every labeled post counts; a post without a valid output (`failed` or not recorded) has no relevance
and no targets — it is wrong wherever it counts and never leaves a denominator. Posts labeled
"hard" count only for compliance. Targets are paired one-to-one by `AnchorMatcher`. An empty gold
denominator is a measurement error (`InsufficientGoldException`), never a passed threshold.

| Metric | Numerator / denominator | Threshold |
| --- | --- | --- |
| contract compliance | valid outputs / all labeled posts | ≥ 95 % |
| relevance (binary) | model relevance = gold / posts with gold relevance other than `unclear` (model `unclear` = wrong) | ≥ 80 % |
| target recall | matched gold targets / gold targets | ≥ 80 % |
| target precision | matched model targets / model targets (0 when the model returns none) | ≥ 70 % |
| direction accuracy | gold targets with a direction other than `not_expressed` whose matched model target has the same direction / all such gold targets — **an unmatched gold target is wrong** (review of phase 5, F7: kept strict); `unclear` and `not_expressed` count as the same answer (2026-10-05) | ≥ 70 % ¹ |
| dominant direction | posts whose model dominant direction (more bullish than bearish targets or the reverse) equals the gold one / posts where gold has one | ≥ 75 % |
| contradictions | gold bullish/bearish targets whose matched model target has the opposite direction / gold bullish/bearish targets (unmatched = not a contradiction) | ≤ 10 % ¹ |

¹ Relaxed from ≥ 75 % and ≤ 3 % by the user's decision of 2026-10-06: no measured model met them; the
default (`luna`) keeps a margin and closing the gap is post-MVP "LLM hardening" (report
`context/archive/2026-09-27-assessment-contract-harness/reports/gold-2026-10-06.md`).

## Paging probe (`WykopPagingProbe`, S-16)

Measures, on live answers and before the paging logic changes, how the Wykop search pages behave:
for each of the last `probe.days` closed days (default 30, Warsaw time) it reads the #gielda
`GET search/entries` and `GET search/links` page by page straight through
`sources/wykop/WykopApiClient` (raw pages, not `WykopRepository`; the same query: `tags[]`, the whole
day as `date_from`/`date_to`, `sort=newest`, 50 per page, 300 ms between requests). A resource stops
at an empty page, a short page or when its unique elements (by resource and id) reach the first
page's `pagination.total` (at most 200 pages).

It prints only counts — no content, nicks, ids or URLs, and nothing is written to disk:

- per day and resource: pages, each page's `total` (and whether it changed between pages), elements
  received / unique / duplicated, an empty or short page before the total, unique elements below the
  total, and whether the pre-S-16 stop rule (received elements, duplicates included, reach the total) would
  have stopped short of the unique total;
- for the whole run: the same counts summed, the distribution of the elements' `status` per resource
  (absent and `null` apart) with how many of each have no text (an entry with blank `content`, a link
  with blank `title` and `description`), and the elements without text.

```bash
# keys of a Wykop app (dev.wykop.pl), only in your shell
( export WYKOP_KEY=… WYKOP_SECRET=… && \
  ./mvnw -Pmeasurement test -Dtest=WykopPagingProbe )
# optional: -Dprobe.days=30
```

Cost: about 7 requests per day (~6 pages of entries, 1 of links) and one `auth`, about 1–2 min for
30 days. The run fails at the end when a request failed (everything is printed first). The aggregates
and the conclusion (does the search return deleted elements, and in what shape; how often the paging
is inconsistent) go into `context/changes/wykop-ingest-completeness/change.md` (`## Notes`).

## Read cost (`ReadCostProbe`, target-projection, S-56, S-58, S-54, target-exact-feed-filter)

Measures the routes of the feed (`GET /api/posts`, since S-56 also with `search`, since S-54 also oldest first, since
target-exact-feed-filter also with `target`), the
catalogue of targets (`GET /api/targets`) and a target's card (`GET /api/targets/card`, S-58) on synthetic
data shaped as production's, no key and no model calls; it replaces S-52's and S-57's `FeedScopeCostProbe`, whose
data (270 posts a day, 401 target keys) and literal values measured another plan than the application's. It starts a
Postgres 18 through Testcontainers (Docker, like the `*IT`) limited to 1 CPU and without autovacuum, migrates it with
Flyway and fills it, deterministically, with about 204 000 posts, 480 a Warsaw day back from a fixed day: 2 % never
assessed, and of the assessed 8 % prefiltered, 12 % `not_investment_related`, 25 % investment posts without targets
and 55 % with 1–6 targets; 23 % of the targets' quotes are one-off phrases, the rest come from 3000 names with a power
law in four spellings; an assessment row of production's size (`output` about 600 B) and about 3 % of the posts with a
failed attempt before the `ok` one. The texts of the posts are real ones (S-56): see "Texts of the posts" below. The probe checks the shape of the catalogue's 30-day window (19 000–24 000 target
rows, 6 500–8 500 keys; production 21 867 and 7 583) and fails outside it. Flyway migrates the database before the
data, so the backfill of `V17` finds nothing there: after the data the probe runs that backfill's own two statements,
read from `db/migration/V17__post_facts.sql`, which write the facts the routes read (`posts.investment`,
`post_targets`). Then `VACUUM ANALYZE` and a change of the newest fifth of the posts (the worst state of the
visibility map).

Each route sends the repositories' own SQL (`PostRepository` and `AssessmentRepository` constants, with the values
`findAssessedPage`, `findTargetStances`, `countPublishedIn`, `findCardPosts` and `findLatestOk` bind) as parameters of a statement prepared on the server, on a connection
with `plan_cache_mode = force_custom_plan` and on one with `force_generic_plan` (the pool's connections reach the
generic plan) and the application's session options — `options` = `-c jit=off`, read from `application.properties` (since
`search-target-feed-cost` the API's connections run without Postgres' JIT, so the probe's do too) —, 3 warm-up runs and
10 measured ones each. A feed route is its page and its counts; a catalogue route is
`TargetCatalog.page` without HTTP and JSON (the targets streamed into `TargetTally`, its first page and the period's
counts); a card route is `TargetCatalog.card` without HTTP and JSON, in one `REPEATABLE READ` transaction (the same
stream into `TargetTally.card` — the most frequent name in 30 days, the rare one in 7 —, then `CARD_POSTS` and
`LATEST_WITH_STATUS` for the 20 newest posts, the assessments' output read for "(ostrożnie)" by
`TargetCatalog.hedgedAt`). Since S-59 (`daily-overview`) the catalogue and the card of the most frequent name are also
measured for one day (`day`, `from` = `to`: "Katalog, jeden dzień", "Karta celu, jeden dzień, częsty cel"), the table
of the day's overview and a card over it: yesterday, the overview's default day — every day of the probe has 480
posts, and yesterday is among the newest days changed after `VACUUM ANALYZE`. The day's overview of the same day
("Przegląd dnia", `GET /api/overview`) is `TargetCatalog.day` without HTTP and JSON, in one `REPEATABLE READ`
transaction and in its order: one pass of `TARGET_STANCES` into `TargetTally.day`, `PERIOD_COUNTS` and
`SOURCE_COUNTS`, then `CARD_POSTS` and `LATEST_WITH_STATUS` once for the posts of its three cards, and `LATEST_BEFORE`
only for a day without posts (never yesterday of the probe). The report (markdown: the Postgres
version, the CPU limit, the rows, the window's shape, then the median and the maximum of each route in both modes,
next to its worse median before the reads changed and after they changed to the facts — `read-cost-after.md` of
target-projection, "—" for the card's routes, measured first in S-58, and for the routes of one day, first in
S-59) goes to the standard
output and, with `-Dcost.out=<path>`, to that file; `-Dcost.threshold=<ms>` fails the run for every route whose worse
median is above it, and names them. The threshold has no default: it is the measure (about 1 s of server time a route
on production) divided by the factor production/probe, which the report before the change measured on the two
catalogue queries of production (`context/changes/target-projection/evidence/read-cost-before.md`: 2.21), so 450 ms
by the owner's decision of 2026-12-09.

```bash
./mvnw -Pmeasurement test -Dtest=ReadCostProbe -Dcost.out=<path> [-Dcost.threshold=450]
```

**Texts of the posts (S-56, `post-content-search`).** A search reads the texts, so their lengths and words decide its
cost; the probe takes both from real, already anonymized texts of the repository, never from a dictionary of its own
(the 50 words of the earlier probe made every word frequent). The corpus is `Corpus` in the probe: Wykop's bodies from
the gold set `src/test/resources/fixtures/assessor/gold/posts.json` (read in place, 120 posts) and Reddit's titles and
bodies from `src/test/resources/measurement/search-corpus/reddit-posts.json` (392 posts, `[{title, body}]`, copied from
`context/archive/2026-10-30-reddit-quality-and-cost/sample/posts.json`, nothing else of them). A text is runs of 4–14
consecutive words of its corpus, from a random place, up to a length drawn from the lengths of its samples (so a few
long Reddit posts and many short Wykop ones, as in production). 11 % of the posts are Reddit's (`source` `reddit`,
`posts.language` `en`), each with a title, as production's 2 693 of 25 007; Wykop's lengths are scaled to production's
mean body of 133 characters (`evidence/production-stats.md` of the change), and Wykop posts have no title. About 0.5 % of
the posts that are not prefiltered also hold the rare word with a Polish letter, `Żabka`, `ŻABKA` or `żabka`, which the
search `zabka` must find. The titles and bodies of the targets' claims and quotes stay synthetic (they feed the catalogue,
whose window the probe still checks against production's). The report's header says what the generated texts came to:
Reddit's posts, posts with a title, characters in all (production: 7.0 million at 25 007 posts), the mean Wykop body, the
posts with the rare word and the size of `ix_posts_search_trgm`. A change of the corpus or the generator changes every
random draw after it, so the report of an earlier commit is not comparable with a later one's.

**Search routes (S-56).** Each is the statement `PostRepository.findSearchedPage` chooses for its filter —
`SEARCH_FEED_INDEXED`, `SEARCH_FEED_SCANNED` or, with a target condition, `SEARCH_TARGET_FEED_INDEXED` (from the word,
when `PostFilter.searchesByWordFirst()`) or `SEARCH_TARGET_FEED` (from the targets) — with the values it binds (the ten
word slots, an unused one `''`), run as one statement for the page's ids and both counts, followed by the page's posts
read by key; the choice among the four is the one place the probe copies from the repository, and it asks
`searchesByWordFirst()` instead of copying that rule. The
routes, all in the investment scope, page 0 unless named: the rare word `zabka`; no hits (`xiaomiq`); a frequent word
(`jest`); a medium one (`market`); `usd`; two, five and ten words; `zabka` with a week of dates; `jest` on page 40; `market`
with the rare target `q`; `jest` with a kind and direction; and `s&p`, the 2-letter `ai` and `na`. Since
`search-target-feed-cost` (#217) eight more, each with a wide target condition and in the gate: the ten words with the kind
and direction and with the kind alone; `jest` with the kind alone; `zabka` with the kind and direction; and `na` and `nie`
(a word in about 74 000 of the probe's posts) each with the kind and direction and with the kind alone. A route of the older
list keeps its column "Przed"; a search has "—" there (nothing before the change to compare with), and the probe fails if
a route of the report "before" is not among those measured.

**Oldest first (S-54, `post-list-sorting`).** `GET /api/posts?order=oldest` reads a text of its own on every path
(`FEED_PAGE_OLDEST`, `TARGET_FEED_PAGE_OLDEST`, `SEARCH_FEED_INDEXED_OLDEST`, `SEARCH_FEED_SCANNED_OLDEST`,
`SEARCH_TARGET_FEED_OLDEST`, `SEARCH_TARGET_FEED_INDEXED_OLDEST`: the same text with both columns of both `ORDER BY` ascending), which the probe chooses by
the order as `PostRepository.findAssessedPage` and `findSearchedPage` do; the counts are the same texts in both orders.
Its routes, in the investment scope: the list without a filter, its far page (2000), the kind and direction, the frequent
word `jest`, and `jest` on page 40 — each named "od najstarszych", with "—" in the columns "Przed" and "Po
target-projection".

**The target's key (`target-exact-feed-filter`).** `GET /api/posts?target=<key>` keeps the posts with a target whose
key, `post_targets.target_key` (V19: the anchor normalized by `text/AnchorText`'s rule in the database, with the index
`ix_post_targets_target_key`), equals it — the posts a target's card counts. Its condition is one more line of
`MATCHING_TARGETS`, `CAST(:target AS text) IS NULL OR t.target_key = CAST(:target AS text)`, so every text with a target
condition (`TARGET_FEED_PAGE`, `TARGET_FEED_COUNT`, `SEARCH_TARGET_FEED` and their `_OLDEST` texts) carries it, empty on
the older routes (not `SEARCH_TARGET_FEED_INDEXED`, which a filter with a key never takes); the probe binds `target` on each of them as the repository does. Its routes, in the investment scope,
page 0 unless named, with the keys of the most frequent name (rank 1) and the rare one (rank 4) as the catalogue answers
them: the frequent `target`; the rare `target`; the rare `target` with a week of dates; `jest` with the frequent
`target`; the frequent `target` on page 40; and the frequent `target` oldest first — "—" in the columns "Przed" and "Po
target-projection". The header gives the rows of `post_targets` of each key. The older routes with a target condition
are measured again with the empty condition; the search `jest` with a kind and direction (#217) was the baseline of
`search-target-feed-cost` (below).

**The gate and the searches without a word for the index.** `-Dcost.threshold` judges every route but the unindexed
ones: a search with no target condition and no word of a run of three letters or digits (`PostFilter.searchPattern()` is
`null`) — here `s&p`, `ai` and `na` — reads every text of the filter's posts, whatever the database does, so its cost
is the size of the texts, not a plan to improve. That is the owner's decision of 2026-12-10: those routes are measured and
reported, the column "Bramka" says "bez bramki" for them and "w bramce" for the rest, and the report's last paragraph names
them with their medians; they are never in the list of routes above the threshold. The probe checks that exactly these
three are the unindexed ones, so a route that falls out of the index by a change of the rule shows as a failed run, not as
a quiet exemption.

**The searches with a target condition (`search-target-feed-cost`, #217).** Until that change one text,
`SEARCH_TARGET_FEED`, checked the words through `t.post_id IN (SELECT p.id FROM posts p WHERE <words>)`. The planner
cannot tell how many posts the words keep, so the custom plan read the texts of every post and the generic one probed a
post by key for every matching target row: `jest` with a kind and direction 408.9 ms, the ten words with the kind (with
or without the direction) about 590 ms, over the gate (`context/changes/search-target-feed-cost/evidence/read-cost-before.md`).
Now there are two texts, each with one way for the planner, chosen in Java by `PostFilter.searchesByWordFirst()`:
`SEARCH_TARGET_FEED_INDEXED` (from the word: `WITH searched AS MATERIALIZED (<SEARCH_INDEXED_ROWS>)`, then the posts with
a target of the kind or direction) when the condition is the kind alone or the direction alone — no `q`, `target` or
dates — and a word has a run for the index; `SEARCH_TARGET_FEED` otherwise (from the targets: the posts of the matching
targets, grouped, then each one's text by its key in a `LATERAL … OFFSET 0`). The first costs as many posts as have the
word, the second as many as the matching targets have; `AS MATERIALIZED` and `OFFSET 0` are the shape, not noise. After
the change `jest` with a kind and direction is 203.8 ms and the slowest routes in the gate are the ten words with the kind
alone (430.1 ms; 407.4 in a second run), `nie` with the kind alone (393.7) and `na` with the kind alone (382.0) — the
table "Przed / po" of `context/changes/search-target-feed-cost/evidence/read-cost-after.md`. Two shapes were measured and
rejected (`research.md` of the change, "Uzupełnienie z planowania"): the trigram pattern written into the subquery (S-56's
fourth text), whose custom plan is unstable — about 112 ms on two databases of the same data, 416 ms on a third, where the
planner went back to every post's text; and an `EXISTS … OFFSET 0` barrier, lost to JIT — the planner multiplies the
subquery's cost by every row of `post_targets`, crosses `jit_above_cost` and compiles for 90–160 ms. That compilation is
why the API's connections run with `jit=off` (`application.properties`): it put `na` with the kind alone over the gate.
Its price, accepted by the owner on 2026-12-16: the generic plan of "Lista, rzadki `target` i tydzień dat" rose from
about 49 to about 82 ms, still near the other `target` routes (`jit=off` is the only change that touches that route;
the cause was not checked with `EXPLAIN`). The rule has a price too: it does not know how wide the kind or the direction
is, so a narrow one alone with a frequent word pays for every post with the word — `nie` with the kind `unknown` went
from 50 to about 399 ms in psql (`reviews/plan-review.md` of the change). No route of the probe measures a narrow kind or
the direction alone; `nie` with `company`, in the gate, costs about the same, because the cost follows the word. A search of many frequent words (ten frequent Polish words
with the kind: about 820 ms in psql; without a target condition about 790 ms) stays over the gate and is no route of the
probe, whose ten words are English (11 % of the posts): #219. When a change of the corpus or the data makes one of these
routes red, measure the shapes with `EXPLAIN` on the probe's database before changing the rule.

The evidence of S-52 and S-57 (`context/archive/2026-12-02-investment-posts-by-default/evidence/feed-scope-cost.md`,
`context/archive/2026-12-07-target-catalog/evidence/targets-cost.md`) came from `FeedScopeCostProbe`; archived and
read-only, a new run never overwrites them.

## Recording, replay and report (plan phase 6)

`src/test/resources/fixtures/llm/models.json` lists the measured configurations (`id`, `role`:
preferred | fallback | reference, provider, model, tier, reasoning effort, prices per billing channel
in USD per 1M tokens, with their sources and date) and `default` — the configuration S-02 uses, set
after the report. A run with `LLM_*` belongs to the configuration with the same provider, model,
tier and reasoning effort; add a configuration there before recording it.

```bash
# one run per configuration; resumes where it stopped (-Dgold.rerecord=true records everything again)
( source ~/.config/szczur-radar/openrouter.env && ./mvnw -Pmeasurement test -Dtest=GoldRecorder )
( source ~/.config/szczur-radar/deepseek.env   && ./mvnw -Pmeasurement test -Dtest=GoldRecorder )
( source ~/.config/szczur-radar/gemini.env     && ./mvnw -Pmeasurement test -Dtest=GoldRecorder )

# report (no model calls)
./mvnw -Pmeasurement test -Dtest=GoldReport \
  -Dreport.out=../context/archive/2026-09-27-assessment-contract-harness/reports/gold-$(date +%F).md
```

Each assessment becomes `fixtures/llm/recordings/<configId>/<post_id>.json`: the raw answer exactly as
returned and the call's metadata (tokens with cache, duration, attempts, tier, flex fallback, prompt
and contract version) and the verdict. Only recordings with the current `PROMPT_VERSION` and
`CONTRACT_VERSION` count; after a prompt or contract change all three configurations are recorded
again. `RecordingsReplayTest` (a plain `*Test`, in CI, no secrets) judges every current recording
again and fails on a changed verdict, and — once `default` is set — requires a current recording of
every gold post for it and every `GoldMetrics` threshold met.

## Scenario days (`ScenarioDaysRecorder`, S-31)

The scenarios answer the pipeline's model calls with real OpenRouter answers
(`scenario/RecordedProvider` on a local `sources/LocalApiServer`), one per post of the sources' fixture days
that goes to the model (`scenario/RecordedDays`: 33 posts — 13 of Wykop, 14 of r/inwestowanie, 6 of r/stocks).
The recorder sends each post's request through the production OpenRouter client in the configuration `luna`
of `models.json` (only the key and `LLM_TIMEOUT` come from `LLM_*`; a `LLM_SERVICE_TIER` in the env file is
ignored) to a local relay that passes it on and keeps the raw answer:

```bash
( source ~/.config/szczur-radar/openrouter.env && ./mvnw -Pmeasurement test -Dtest=ScenarioDaysRecorder )
```

- Each answer goes unchanged into `src/test/resources/fixtures/llm/scenario-days/<post>.json`
  (`wykop-entry-<id>`, `wykop-link-<id>`, `reddit-<id>`), and only when the client returned the model's text
  from it; an answer the validator rejects is a good recording. A failed call (a refusal, the content filter,
  no text, no `choices`, an `error` in a 200, another status) is tried again, up to 3 times; a post still
  without a recording fails the run with its name, and the owner decides (a failed call in a recording would
  feed the refusals' breaker in whatever order the parallel calls end).
- A post with a recording is skipped, so a run resumes; delete a file to record it again.
- Last, it replays every recording through the client and the validator and prints a table: file → `ok` or
  the failure class. Copy it into the directory's `README.md`, with the date.
- Record again (delete the files, run it) when the assessment contract or a source fixture or mapper changes;
  `scenario/RecordedDaysTest` fails on a post without a recording or a recording without a post. A prompt
  change alone needs none: a recording is matched by the user message, which has no system prompt.

## Reddit sample

Measures what production's configuration does with real Reddit posts, for the decision on enabling
Reddit. Unlike the gold set it is not in the CI gate, the run draws nothing, and labels cover only the
posts of the sheet the owner reviewed. Its data lives in the change folder, never under
`src/test/resources`; every path below is relative to `szczur-radar-api/`, and the examples use
`DIR=../context/changes/reddit-quality-and-cost/sample`.

```bash
# 1. Sample: every post of the closed days (Warsaw calendar), no key needed. D-2 is the newest safe day.
./mvnw -Pmeasurement test -Dtest=RedditSampler -Dreddit.days=<d1>,<d2>,… -Dreddit.dir=$DIR
# optional: -Dreddit.subreddits=stocks,ValueInvesting,investing

# 2. Record: production's provider and model only (openrouter, openai/gpt-6-luna). Set
#    LLM_SERVICE_TIER, LLM_REASONING_EFFORT and LLM_TIMEOUT as production has them (unset = unset).
#    Try 5 posts first. It resumes from recordings.jsonl, so run it in the background and just start it again.
( source ~/.config/szczur-radar/openrouter.env && \
  ./mvnw -Pmeasurement test -Dtest=RedditRecorder -Dreddit.dir=$DIR -Dreddit.limit=5 )
( source ~/.config/szczur-radar/openrouter.env && \
  ./mvnw -Pmeasurement test -Dtest=RedditRecorder -Dreddit.dir=$DIR )
# optional: -Dreddit.concurrency=4 -Dreddit.maxUsd=4

# 3. Report (no model calls); needs wykop-usage.json and fails on an incomplete sample
./mvnw -Pmeasurement test -Dtest=RedditReport -Dreddit.dir=$DIR -Dreport.out=<path>/report-$(date +%F).md
# optional: -Dreddit.price=luna

# 4. Sheet for the owner's review (no model calls): freezes the queue in sheet.json
./mvnw -Pmeasurement test -Dtest=RedditSheet -Dreddit.dir=$DIR
# optional: -Dreddit.seed=20261030
```

Then open `context/changes/reddit-quality-and-cost/labeling-reddit.html` in a browser, load `sheet.json`
with „Wczytaj sheet.json”, review for about an hour and save the export as `$DIR/labels.json`. Run step 3
again: the report gains its section on missed targets.

| File in `$DIR` | Written by | Content |
| --- | --- | --- |
| `posts.json` | `RedditSampler` | `[{post_id, day, media, input}]` as the gold set (`post_id` = `reddit-<id>`), sorted by day, subreddit, id |
| `volume.json` | `RedditSampler` | one row per day and subreddit: `day`, `subreddit`, `fetched` (returned + removed + skipped), `removed`, `skipped`, `assessable` |
| `recordings.jsonl` | `RedditRecorder` | one `Recording` per line, one line per try; `configId` = `luna-<tier>` |
| `wykop-usage.json` | a read-only `SELECT` by hand | `[{day, channel, service_tier, flex_fallback, ok, failed, input_tokens, cached_tokens, output_tokens, wykop_posts}]`, one row per day and (`channel`, `service_tier`, `flex_fallback`); no post content |
| `sheet.json` | `RedditSheet` | the review queue: `[{post_id, day, media, input, model: {relevance, targets: [{anchor, direction, hedged}]}}]`, up to 40 posts with a valid assessment, no megathreads, 10 / 15 / 15 (3000+ / 1000–2999 / < 1000) interleaved from the longest |
| `labels.json` | `labeling-reddit.html` | the owner's labels in the `GoldLabels.Label` format, reviewed posts only; optional: without it the report has no section on them |
| `report-notes.md` | by hand | notes a regenerated report must keep, inserted verbatim right before `## Definicje`; optional |

In `wykop-usage.json` `channel` is `null` for calls without an answer, token sums are numbers
(`COALESCE(…, 0)`), and `wykop_posts` is the same in every row of a day.

A **try** is one `Assessor.assess`, one line of `recordings.jsonl`; a post gets up to three, one after
the other, while production spreads them over nights. `attempts` in a line counts transport retries, not
tries. A post with an `ok` line or three lines is finished, and the report fails while any post is not.
The fuse stops new tries past `maxUsd`, counting every line in the file at `luna`'s price for the line's
recorded channel; a higher limit resumes the run.

The report pairs the owner's targets with the model's through `AnchorMatcher`, without aliases, and leaves
"hard" posts out of every denominator. The denominator is the reviewed posts, never the whole sheet, and the
sheet is pre-filled with the model's answer, which can inflate the result; the section says so.

**Anonymization.** The sample goes into a public repository, so the text is anonymized before the
assessment, the one deliberate difference from production's path: `u/nick` and `/u/nick` become
`@nick`, then `WykopGoldSampler.Anonymizer` replaces mentions and authors' nicks with `@uzytkownikN`,
URLs with `<url>` and e-mail addresses with `<email>`. Author, URL and permalink never reach `posts.json`.
Before committing, check the printed bare nicks (an author called like an ordinary word replaces that
word) and that this gives 0, then skim the file for names the rules cannot see:

```bash
grep -cE 'https?://|www\.|(^|[^[:alnum:]])/?u/[A-Za-z0-9_-]{3,}' $DIR/posts.json
```
