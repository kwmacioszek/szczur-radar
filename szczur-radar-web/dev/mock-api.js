/*
 * Mock /api/* for screenshots of /admin, a run (/admin/runs/:id), the list of posts (/posts), a post in its panel over
 * the list (/posts/:id), the catalogue of targets (/api/targets), a target's card (/api/targets/card), the day's
 * overview (/api/overview) and /activate
 * without a running API (playwright-cli run-code), kept for /10x-ui changes and the browser tests. The file is one expression, the function `async (page, modes = {}) => control` (no export, no
 * trailing semicolon, no code outside it): `playwright-cli run-code`, the guard (src/contract/mockApi.ts) and the E2E
 * fixture all evaluate this text.
 * The modes are the keys of `modes`: MODE, NOTIFICATIONS, AUTH, LOGIN, START, ACTIVATION, FRESHNESS, MISSING, QUALITY,
 * FAILED and OVERVIEW, each with the values below; MODE_VALUES lists them, the first value of each key its default (what
 * `playwright-cli run-code`, which passes `page` alone, gets). An unknown key or a value outside its list throws
 * before any route is registered; src/contract/mockModes.ts (MOCK_MODE_VALUES) is the same table for TypeScript, and
 * the guard compares the two both ways.
 * `modes.now` (an ISO instant, e.g. '2026-10-20T10:00:00Z', optional) stops the mock's clock at that moment: today in
 * Warsaw (the days without data, the quality window, the latest day a run may take), run 1's times, a notification's
 * readAt and a started run's createdAt are read from it. Without it the clock is the machine's, as it runs.
 * The control it returns:
 *   endSession()  ends the session as if it expired on the server: every later call of a route behind a session is
 *                 401 not_authenticated, and a login (the form) starts a new one,
 *   dispose()     ends every suspended answer without answering it; after it the mock never fulfills a route (the E2E
 *                 fixture calls it when its test is over, before the page closes),
 *   modeValues    MODE_VALUES, for the guard.
 * Ids are UUIDs like the API's (a malformed id in a path is 400 invalid_request, an unknown one 404): the 5th group
 * is a kind and a number, 00000000-0000-4000-8000-<kind 4 digits><number 8 digits> — kind 0001 a run, 0002 a
 * notification, 0003 a failed post, 0004 a feed post (number from 0), 0005 an account. Below, <run N> is
 * 00000000-0000-4000-8000-0001 followed by N as 8 digits (run 1 = 00000000-0000-4000-8000-000100000001).
 * MODE: 'data'         runs + failed posts; the feed has 165 posts, 128 of them investment posts (the default scope: 3
 *                      pages of 50; the scope all: 4), each with its page and raw data,
 *       'loading'      admin calls (the notification bell's too), /api/posts, /api/posts/:id (with /raw),
 *                      /api/targets, /api/targets/card and /api/overview hang 60 s,
 *       'error'        admin calls (the bell's too), /api/posts, /api/posts/:id (with /raw), /api/targets,
 *                      /api/targets/card and /api/overview answer 500,
 *       'empty'        no runs, no failed posts, the feed's total is 0, every post id and run id is 404, the catalogue of
 *                      targets has no target and counts no post, every card is a card of zeros,
 *       'loading-next' feed page 0 answers, later pages hang 60 s (admin as in 'data'),
 *       'error-next'   feed page 0 answers, later pages answer 500 (admin as in 'data'),
 *       'raw-loading'  /api/posts/:id/raw hangs 60 s (the rest as in 'data'),
 *       'raw-error'    /api/posts/:id/raw answers 500 (the rest as in 'data').
 * FRESHNESS (independent of MODE), the date of the data in the shell's app bar
 * — /api/freshness answers like pipeline/api/FreshnessController.java:
 *       'date'  { sources: [wykop, reddit] }, both 2026-10-13T03:12:00Z (05:12 in Warsaw), the default,
 *       'apart' both sources, Reddit older: 2026-10-11T03:12:00Z (a night it failed or gave no post since),
 *       'wykop' Wykop alone: the one source with an update, as on production until S-28,
 *       'none'  { sources: [] }: no update yet,
 *       'error' 500; every other route answers as MODE says.
 * MISSING (the "Dni bez danych" section of /admin; MODE 'loading' and 'error' apply first), like
 * /api/admin/pipeline-runs/missing-days of pipeline/api/PipelineRunController.java, relative to today in Warsaw (D):
 *       'gaps'  the window D-15…D-2 with Wykop missing D-9…D-7 and D-4, Reddit D-8, D-5 and D-4, the default,
 *       'none'  the window and no day,
 *       'error' 500.
 * QUALITY (the "Jakość ocen (7 dni)" section of /admin; MODE 'loading' and 'error' apply first), like
 * /api/admin/assessment-quality of posts/api/AssessmentQualityController.java, the window D-6…D:
 *       'data'   failed attempts: Wykop ok (2.6 % of 3134 attempts against 5 %), Reddit above its threshold (27.4 % of
 *                598 against 25 %); theses in another language: Wykop ok (0.3 % of 3476 against 2 %), Reddit above its
 *                threshold (31.0 % of 2857 against 30 %); targets naming the channel: Wykop ok (0.1 % of 4100 against
 *                1 %), Reddit ok (0.5 % of 2400 against 2 %); the default,
 *       'few'    Wykop as in 'data', Reddit with 46 attempts, 120 theses and 230 targets: fewer than minAttempts,
 *                minTheses and minTargets, no threshold checked,
 *       'nolang' as 'data', but the theses could not be read: every source's language is null,
 *       'nochannel' as 'data', but the targets could not be read: every source's channel is null,
 *       'none'   the window and no source (no attempt in it),
 *       'error'  500.
 * OVERVIEW (the day's overview, /api/overview; MODE 'loading' and 'error' apply first; a bad request is a 400 before
 * either), the overview alone — the catalogue and the card of its day answer as MODE says:
 *       'data'    the overview of the day asked for, the default (a day without data needs no mode: yesterday of the
 *                 tests' now, 19.10.2026, is one, and its earlierDay is 12.10.2026),
 *       'loading' it hangs 60 s,
 *       'error'   500.
 * FAILED (the failed posts, /api/admin/posts/failed; MODE 'empty' gives no post whatever FAILED says, 'loading' and 'error'
 * apply first):
 *       'data' the 4 failed posts below, the default,
 *       'many' 57 of them, two pages of 50: the 4 and 53 more of stage failed (failed posts 5–57, older than the 4,
 *              Wykop's and Reddit's in turn).
 * Runs (/api/admin/pipeline-runs?page&size, 32 in all: "Pokaż starsze" has a second page of 20; page 0…21474836,
 * size 1…100, else 400 invalid_request) answer like
 * pipeline/api/PipelineRunController.java, the newest first; a run that needs attention has its reason codes in
 * attentionReasons, along the API's rule (pipeline/run/PipelineRun.attentionReasons). Every range run has
 * sourceResults (each source's status, fetched, skipped, error) and the counters sourcesFailed / sourcesEmpty;
 * unless said otherwise its one source, Wykop, succeeded:
 *       run 1, running: an admin's range, assessing now (19 of 41, 4 in flight, last activity 20 s ago),
 *       run 2, source-empty: an admin's range of Wykop and Reddit, partial: Reddit answered without a post
 *                  (fetched 0; ['source_empty'], "reddit gave no post to store (fetched 0, skipped 0)"); Wykop's
 *                  posts assessed,
 *       run 3, source-failed: the cron's night of Wykop and Reddit, partial: Reddit threw after its attempts
 *                  (['source_failed'], its row's error "RedditApiException: … answered HTTP 503 …", the run's
 *                  "reddit failed: …"); Wykop's posts stored and assessed,
 *       run 4, skipped: an admin's range, succeeded with 3 skipped elements (needs attention: a warning, ['skipped']),
 *       run 5, deploy: the cron's night, interrupted by a new deployment (['interrupted']: a warning), its assess step
 *                  interrupted,
 *       run 6, lost: an admin's range, interrupted `lost`: its instance was lost mid-assess, and the cron's start request
 *                  at 00:30 — the first start request after PIPELINE_STALL_TIMEOUT (39 min) without activity —
 *                  cleaned it up, its assess step interrupted,
 *       run 7, empty: an admin's range of today just after midnight, failed: its source gave no post (fetched 0, its
 *                  fetch step failed, "NoPostsFetchedException: wykop gave no post to store (fetched 0, skipped 0)";
 *                  Wykop's result empty),
 *       run 8, stalled: the cron's night, failed: "no progress for 39m 00s: the run was stopped" (the watchdog),
 *       run 9, dead: the cron's night, partial with 1 dead post (needs attention: ['dead_posts']),
 *       run 10, ok: the cron's night, succeeded; runs 11–32 older nights, some partial with failed posts only.
 *   /api/admin/pipeline-runs/<id> is that run (e.g. /admin/runs/00000000-0000-4000-8000-000100000001, the running
 *   one); a malformed id is 400 invalid_request, any other id 404 {"detail":"not_found"}.
 * POST /api/admin/pipeline-runs answers like PipelineRunController.start by START (the request is validated first:
 *   a range from/to up to today in Warsaw, at most 7 days, optional sources, or 1–100 postIds, never both; else 400
 *   invalid_request): 'accepted' pretends the pipeline has no active run, although run 1 on the list is running:
 *   202 with the new queued runs — a range run, after a retry run while a post is left to retry; postIds → a posts
 *   run, but a dead post among them is 400 post_dead (the new runs head the list and stay queued until the mock is
 *   installed again). A second start (a range or postIds) while a run of an earlier start is queued is refused like
 *   the API refuses it: 409 pipeline_busy, no new run. 'busy' 409 pipeline_busy at once, 'not_configured' 503
 *   source_not_configured (a range only; postIds as in 'accepted').
 * NOTIFICATIONS (the bell; MODE 'loading' and 'error' apply first), like notifications/api/NotificationController.java:
 *       'unread' 5 unread (notifications 1–5, about runs 3, 4, 5, 7, 8) and 1 read (6, about run 9), the
 *                default; a read one stays read until the mock is installed again
 *                (POST /api/admin/notifications/<notification N>/read and …/notifications/read → 204; a malformed id 400);
 *                DELETE /api/admin/notifications/<notification N> dismisses a read one: 204, also when repeated, and it is
 *                off the list until the mock is installed again; an unread one is 409 notification_unread and stays, an
 *                unknown one 404 not_found, a malformed id 400,
 *       'none'   no notifications (unread 0; reading or dismissing one is 404 not_found),
 *       'error'  500,
 *       'dismiss-error' the list of 'unread', but dismissing a read one is 500 and it stays.
 * Failed posts (/api/admin/posts/failed?page&size, like posts/api/FailedPostController.java; failed posts 1 and 2
 * failed, 3 dead, 4 on hold, each attempt with its violations; posts 1 and 3 are Wykop's, channel gielda, posts 2 and 4
 * Reddit's, channel stocks). POST /api/admin/posts/restore {postIds} answers like posts/api/DeadPostController.java: each named post that is
 * still dead becomes stored with no attempts and leaves the list, {restored: N}; 1–100 post UUIDs or 400 invalid_request.
 * A restored post stays restored until the mock is installed again; MODE 'loading' and 'error' apply first.
 * /api/posts answers like posts/api/PostController.java: page, size, total, scope, order and scopeCounts; a page past the end
 * (e.g. /posts?page=9) is 200 with items [] and the real counts. The scope (FR-007): no scope (or an empty one) is
 * 'investment', which leaves out the 27 posts the prefilter decided (n % 6 === 4) and the 10 the model found not
 * investment related (n % 16 === 7: "Dzień dobry, kawa i wykresy na dziś…", no targets or claims); 'all' is every
 * post; any other value is 400 invalid_request. total counts the scope's posts after the filter, scopeCounts
 * { investment, all } both scopes' after the same filter (128 and 165 without one). The order (FR-008, posts/PostOrder):
 * no order (or an empty one) is 'newest', the newest first; 'oldest' is the same posts the other way round, the oldest
 * first (no two posts have the same publishedAt); the counts are the same in both, the answer echoes it, any other
 * value (OLDEST too) is 400 invalid_request. E.g. /posts?order=oldest (the first day 10.10.2026). /api/posts/<feed post N> (N from
 * 0 to 164, either scope, e.g. post 5 =
 * 00000000-0000-4000-8000-000400000005) is the feed's post N, a malformed id is 400 invalid_request, any other id
 * 404 {"detail":"post_not_found"}; its /raw is indented JSON text shaped like a Wykop entry, and for a Reddit post
 * like an element of Arctic Shift's `data` (cut to its main fields). Each post has source and channel (without its prefix): every third one (n % 3 === 2)
 * is Reddit's, channel stocks, ValueInvesting or investing in turn, with a https://www.reddit.com/r/<channel>/… address;
 * the rest are Wykop's, channel gielda.
 * AUTH, the session at the start, kept like the API: 'admin' (/api/auth/me → the admin), 'user' (role user: every
 *   /api/admin/ route is 403 forbidden) or 'anonymous' (no session: every route but login, logout, activation and
 *   health is 401 not_authenticated), for the public /activate and /login. The session then follows the calls.
 * LOGIN, POST /api/auth/login {email, password} (like auth/LoginRequest.java: both required — a missing or null one,
 *   an object or an array is 400 invalid_request; a number is read as its text, like Jackson, and an empty one is
 *   no bad request: it is 401 invalid_credentials in every mode but 'limited', as no account matches it): 'ok' 200 with the account and
 *   a session (admin@szczur-radar.pl is the admin, any other e-mail a user), 'invalid' 401 invalid_credentials,
 *   'limited' 429 too_many_attempts with Retry-After. POST /api/auth/logout → 204 and no session.
 * START: 'accepted', 'busy' or 'not_configured', see POST /api/admin/pipeline-runs above.
 * ACTIVATION (/activate#<any token>; the token is not checked): 'valid' (lookup → e-mail, activation → 204, then
 *   /login with the "password set" notice), 'invalid' (both → 400 activation_link_invalid), 'policy' (activation →
 *   400 password_policy), 'checking' (lookup hangs 60 s), 'sending' (activation hangs 60 s), 'error' (both → 500),
 *   'unavailable' (lookup → e-mail, activation → 500: the link works, setting the password fails).
 *   Client-side validation errors need no mode: submit a short or mismatched password.
 * The filter (FR-011a) has the API's meaning: q, kind and direction keep the posts with one target meeting every
 * given condition — its quote contains q (Polish lower case, q stripped of the contract §10 white space, blank = no
 * condition), its kind, its stance's direction (an empty kind or direction = no condition); total and scopeCounts
 * count them; an unknown kind or direction, or a q over 100 characters or with a NUL, is 400 invalid_request.
 * E.g. /posts?q=orlen&direction=bullish (24 posts in both scopes), /posts?kind=macro_topic, and an empty filter
 * result: /posts?q=zzz. target (a target's key, as a card's links send it) keeps the posts with one target whose key
 * (AnchorText.normalize of its quote, as targetKey below) equals the key of target, on the same target as q, kind and
 * direction: exactly, so /posts?target=orlen holds the posts the card of orlen counts, /posts?target=%23ORLEN the same
 * ones, /posts?target=pk none (while q=pk finds PKN and PKO); a target over 400 UTF-16 units, with a NUL, or whose key
 * is empty (target=, target=%23) is 400 invalid_request. search (FR-036) is the words of the search in the title and
 * body, with the API's meaning (posts/PostFilter.searchWords, posts/PostRepository): the text normalized by the contract §10 white space set and
 * split at the spaces, and every word a fragment of the post's title and body joined by a space, both with the case
 * and the Polish letters folded (lower case, then the map searchFold of rules.json: "zabka" finds "Żabka", "dzien"
 * "Dzień"), AND with every other condition; blank = no condition; more than 10 words, a text over 100 characters or
 * with a NUL is 400 invalid_request. E.g. /posts?search=zabka (1 post, in both scopes: feed post 150, whose text
 * ends with a sentence about Żabka; published 11.10.2026), /posts?search=dzien (no investment post, the 10
 * greetings in the scope all).
 * from and to (FR-035) are days of publication in the Warsaw calendar (yyyy-MM-dd, a real day,
 * a year 0001–9999), both inclusive, each optional (an empty one = no bound): publishedAt from the start of from to the
 * start of the day after to, before total and scopeCounts are counted; any other day, or from after to, is 400
 * invalid_request. The posts' Warsaw days: 12.10.2026 (78 posts), 11.10 (85) and 10.10 (2), e.g.
 * /posts?from=2026-10-11&to=2026-10-11, /posts?to=2026-10-10. In 'empty' mode total and both counts are 0 with or
 * without a filter.
 * /api/targets?period&scope&q&order&page&size answers like posts/api/TargetController.java (S-57), computed from the
 * feed's posts above: the period is whole Warsaw days ending yesterday, from today of the mock's clock (yesterday D-1,
 * 7d D-7…D-1 — the default —, 30d D-30…D-1), a post in it by its publishedAt; the scope as /api/posts has it (the
 * rows are the same in both: the posts out of the investment scope have no targets); the targets grouped by their key,
 * the anchor text as text/AnchorText.normalize makes it (NFC, white space normalized, lower case, leading # taken off),
 * each post once per key, in one stance (bullish, bearish, other: every other direction, or targets of one post and key
 * in different stances); the name the most frequent form, the kind the most frequent kind; q keeps the keys containing
 * it normalized as a key (blank or # alone: no condition); order posts (the most posts first — the default —, then by
 * name in Polish, then by key) or name; page and size as the other lists, a page past the end with no items and the
 * same total; scopeCounts the posts of the period in each scope, with q those with a matching target (equal). An
 * unknown period, scope or order (a constant's name such as LAST_7_DAYS too), a q over 100 characters or with a NUL,
 * or a bad page or size is 400 invalid_request. The feed's posts are from 10–12.10.2026 (Warsaw), so with the tests'
 * now (2026-10-20T10:00:00Z) only 30d has data: 11 targets, e.g. orlen with 24 posts; yesterday and 7d are empty.
 * /api/targets/card?key&period&scope answers like posts/api/TargetController.card (S-58), from the same tally as the
 * catalogue (a card is one row of it): key required, normalized as a key (#ORLEN is orlen; at most 100 characters
 * after, not empty), period and scope as the catalogue's (the same card in both scopes); the key's row with the key's
 * posts in both scopeCounts, and its statements: the 20 newest posts of the key, newest first (publishedAt, then the id),
 * each with the author's different stances on the key in the order of the assessment's targets — { direction, hedged }
 * with hedged the target's assertiveness 'hedged'. A key no post names is a card of zeros, named by the key, kind null,
 * no statements (not a 404); a missing or empty key, or one empty or over 100 characters once normalized, or an unknown
 * period or scope is 400 invalid_request, before any mode. Feed post 101 names PGE twice (mixed, and bullish hedged): the
 * one post in the data with two stances on a key — the card of pge has two stances on it, and it counts once, in other.
 * Both take day (S-59) instead of period: one Warsaw day, yyyy-MM-dd, a real day of a year 0001–9999 (an empty one is
 * none), whose posts they count as the period's; period is then null and from = to = day. Both given, or a day that is
 * none, is 400 invalid_request. E.g. /api/targets?day=2026-10-12 (78 posts of the feed, 60 investment ones) or
 * /api/targets/card?key=orlen&day=2026-10-11; a day without posts (19.10.2026, yesterday of the tests' now) has no target.
 * /api/overview?day&scope answers like posts/api/OverviewController.java (S-59), from the same tally as the catalogue of
 * that day: day as the catalogue's (yesterday in Warsaw when absent or empty), scope as /api/posts has it; scopeCounts the
 * day's posts in both scopes, sources the posts of each source in the scope (a source with one, Wykop before Reddit; they
 * add up to the scope's count), targets the rows of /api/targets?day, stances, bullish, bearish and other the sums of
 * their posts and stances (stances = bullish + bearish + other = the sum of the rows' posts), top the first 3 rows of
 * /api/targets?day (order posts) each with its 3 newest posts as the card gives them, and earlierDay, only for a day
 * without a post of either scope, the latest earlier Warsaw day with one (else null: the overview of 19.10.2026 has
 * 2026-10-12). A day that is none or an unknown scope is 400 invalid_request.
 * Only paths starting with /api/ are mocked — a '**\/api/**' glob would also catch Vite's /src/api/*.ts modules.
 * failureClass values are the API's FailureClass (agents/assessor/validation/FailureClass.java), lower case.
 * The app bar of the shell shows "Przegląd" (/, the day's overview, the start screen), "Posty" and "Cele" (/targets, the
 * catalogue of targets) to every account; with AUTH 'admin' also "Panel admina" and the notification bell, on every
 * logged-in view.
 * /kitchen-sink needs no mock: dev only, no session, fixed data.
 *
 *   cd szczur-radar-web && npx vite --port 5173 --strictPort &
 *   cd <repo root>   # playwright-cli open reads .playwright/cli.config.json (Chromium) from the cwd; the file is
 *                    # in git, so a git worktree has it too
 *   playwright-cli open && playwright-cli resize 1280 900
 *   playwright-cli run-code --filename=szczur-radar-web/dev/mock-api.js   # the default modes
 *   # another mode: the same text called with its modes (installing again replaces the routes and starts afresh)
 *   playwright-cli run-code "async page => ($(cat szczur-radar-web/dev/mock-api.js))(page, { MODE: 'error' })"
 *   playwright-cli goto http://localhost:5173/admin   # the list: http://localhost:5173/posts (?page=N, from 0);
 *                                                    # a run: http://localhost:5173/admin/runs/00000000-0000-4000-8000-000100000001;
 *                                                    # a post in its panel: http://localhost:5173/posts/00000000-0000-4000-8000-000400000005
 *                                                    # (a Reddit one: post 2, …000400000002);
 *                                                    # the catalogue of targets with data: http://localhost:5173/targets?period=30d;
 *                                                    # /activate#token with { AUTH: 'anonymous' }
 *   playwright-cli set-color-scheme light|dark && playwright-cli screenshot --full-page --filename=<png>
 */
async (page, modes = {}) => {
  // The modes and their values, the first one the default (src/contract/mockModes.ts has the same table).
  const MODE_VALUES = {
    MODE: ['data', 'loading', 'error', 'empty', 'loading-next', 'error-next', 'raw-loading', 'raw-error'],
    NOTIFICATIONS: ['unread', 'none', 'error', 'dismiss-error'],
    AUTH: ['admin', 'user', 'anonymous'],
    LOGIN: ['ok', 'invalid', 'limited'],
    START: ['accepted', 'busy', 'not_configured'],
    ACTIVATION: ['valid', 'invalid', 'policy', 'checking', 'sending', 'error', 'unavailable'],
    FRESHNESS: ['date', 'apart', 'wykop', 'none', 'error'],
    MISSING: ['gaps', 'none', 'error'],
    QUALITY: ['data', 'few', 'nolang', 'nochannel', 'none', 'error'],
    FAILED: ['data', 'many'],
    OVERVIEW: ['data', 'loading', 'error'],
  }
  // An unknown key or value throws before any route is registered, so a typo never runs the default in silence.
  const INSTANT = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d{1,3})?(Z|[+-]\d{2}:\d{2})$/
  for (const [key, value] of Object.entries(modes ?? {})) {
    if (value === undefined) continue
    if (key === 'now') {
      if (typeof value !== 'string' || !INSTANT.test(value) || Number.isNaN(Date.parse(value))) {
        throw new Error(`dev/mock-api.js: now '${String(value)}' is no ISO instant (e.g. '2026-10-20T10:00:00Z')`)
      }
    } else if (!Object.hasOwn(MODE_VALUES, key)) {
      throw new Error(`dev/mock-api.js: no mode ${key} (given '${String(value)}'); the modes: ${Object.keys(MODE_VALUES).join(', ')}`)
    } else if (!MODE_VALUES[key].includes(value)) {
      throw new Error(`dev/mock-api.js: ${key} '${String(value)}' is none of ${MODE_VALUES[key].join(', ')}`)
    }
  }
  const mode = (key) => modes?.[key] ?? MODE_VALUES[key][0]
  const MODE = mode('MODE')
  const NOTIFICATIONS = mode('NOTIFICATIONS')
  const AUTH = mode('AUTH')
  const LOGIN = mode('LOGIN')
  const START = mode('START')
  const ACTIVATION = mode('ACTIVATION')
  const FRESHNESS = mode('FRESHNESS')
  const MISSING = mode('MISSING')
  const QUALITY = mode('QUALITY')
  const FAILED = mode('FAILED')
  const OVERVIEW = mode('OVERVIEW')
  // The mock's one clock: stopped at modes.now when given, else the machine's.
  const fixedNow = modes?.now === undefined ? null : Date.parse(modes.now)
  const clock = () => fixedNow ?? Date.now()
  // Runs as pipeline/api/PipelineRunController.java answers them: range instants (Warsaw days), steps with their
  // statuses, progress counters. Built per request, so the running run's times stay "a moment ago".
  const MIN = 60000
  // Ids are UUIDs like the API's, readable by their kind (the 5th group's first 4 digits) and number: 1 a run,
  // 2 a notification, 3 a failed post, 4 a feed post, 5 an account.
  const uuid = (kind, n) => `00000000-0000-4000-8000-${String(kind).padStart(4, '0')}${String(n).padStart(8, '0')}`
  const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i
  // The runs by key, in the order of their numbers (run 1 is the first key): the named ones, then 22 older nights.
  const olderDay = (n) => new Date(Date.UTC(2026, 9, 11 - n)).toISOString().slice(0, 10)
  const RUN_KEYS = ['running', 'source-empty', 'source-failed', 'skipped', 'deploy', 'lost', 'empty', 'stalled', 'dead',
    'ok', ...Array.from({ length: 22 }, (_, n) => olderDay(n))]
  const runId = (key) => uuid(1, RUN_KEYS.indexOf(key) + 1)
  const ago = (ms) => new Date(clock() - ms).toISOString()
  const step = (name, status, startedAt, finishedAt, itemsIn, itemsOut, error = null) =>
    ({ step: name, status, startedAt, finishedAt, itemsIn, itemsOut, error })
  // A night's steps from 00:30 UTC of `day` (YYYY-MM-DD) with `posts` to assess; `assess` ends with `last`.
  const night = (day, posts, last = 'succeeded', error = null) => [
    step('fetch', 'succeeded', `${day}T00:30:02Z`, `${day}T00:30:40Z`, null, 470),
    step('store', 'succeeded', `${day}T00:30:40Z`, `${day}T00:30:44Z`, 470, posts),
    step('select', 'succeeded', `${day}T00:30:44Z`, `${day}T00:30:44Z`, posts, posts),
    step('assess', last, `${day}T00:30:44Z`, `${day}T00:52:10Z`, posts, last === 'succeeded' ? posts : null, error),
    ...(last === 'succeeded' ? [step('summarize', 'succeeded', `${day}T00:52:10Z`, `${day}T00:52:10Z`, null, null)] : []),
  ]
  // One source's result of a range run, as PipelineRunController's SourceResultView: `succeeded` (gave a post),
  // `empty` (no post) or `failed` (threw; only then an error).
  const sourceResult = (source, status, fetched, skipped, finishedAt, error = null) =>
    ({ source, status, fetched, skipped, error, finishedAt })
  // The cron's run of the night of `day`: D-2…D-1 in Warsaw (22:00 UTC of D-3 to 21:59:59 UTC of D-1, summer time).
  // Without sourceResults in `o`, its one source (Wykop) gave the run's fetched and skipped: succeeded, or empty
  // when every fetched element was skipped.
  const nightly = (key, day, o) => {
    const d = new Date(`${day}T00:00:00Z`)
    const back = (days) => new Date(d.getTime() - days * 24 * 60 * MIN).toISOString().slice(0, 10)
    const r = {
      id: runId(key), kind: 'range', status: 'succeeded', interruptionCause: null, needsAttention: false, attentionReasons: [],
      scheduled: true,
      rangeFrom: `${back(3)}T22:00:00Z`, rangeTo: `${back(1)}T21:59:59Z`, sources: ['wykop'], requestedPostIds: null,
      createdAt: `${day}T00:30:00Z`, startedAt: `${day}T00:30:01Z`, finishedAt: `${day}T00:52:10Z`,
      lastActivityAt: `${day}T00:52:10Z`, fetched: 470, newPosts: 400, assessedOk: 400, assessedFailed: 0,
      processingErrors: 0, dead: 0, skipped: 0, sourcesFailed: 0, sourcesEmpty: 0, llmRetries: 9, flexFallbacks: 2,
      inFlight: 0, error: null, steps: night(day, 400), ...o,
    }
    if (o?.sourceResults) return r
    const fetchEnd = r.steps.find((s) => s.step === 'fetch')?.finishedAt ?? r.startedAt
    const status = r.fetched > r.skipped ? 'succeeded' : 'empty'
    return { ...r, sourcesEmpty: status === 'empty' ? 1 : 0,
      sourceResults: [sourceResult('wykop', status, r.fetched, r.skipped, fetchEnd)] }
  }
  const allRuns = () => [
    // An admin's range run, assessing now: 19 of 41 done, 4 in flight.
    {
      ...nightly('running', '2026-10-15', { scheduled: false, status: 'running', fetched: 270, newPosts: 41,
        assessedOk: 17, assessedFailed: 2, llmRetries: 3, flexFallbacks: 1, inFlight: 4 }),
      createdAt: ago(12 * MIN), startedAt: ago(12 * MIN), finishedAt: null, lastActivityAt: ago(20 * 1000),
      steps: [
        step('fetch', 'succeeded', ago(12 * MIN), ago(11.5 * MIN), null, 270),
        step('store', 'succeeded', ago(11.5 * MIN), ago(11.4 * MIN), 270, 41),
        step('select', 'succeeded', ago(11.4 * MIN), ago(11.4 * MIN), 41, 41),
        step('assess', 'running', ago(11.4 * MIN), null, 41, null),
      ],
      sourceResults: [sourceResult('wykop', 'succeeded', 270, 0, ago(11.5 * MIN))],
    },
    // An admin's range of Wykop and Reddit: Reddit answered, but without a post; Wykop's posts were assessed.
    nightly('source-empty', '2026-10-16', { scheduled: false, status: 'partial', needsAttention: true,
      attentionReasons: ['source_empty'], sources: ['wykop', 'reddit'], sourcesEmpty: 1,
      rangeFrom: '2026-10-14T22:00:00Z', rangeTo: '2026-10-15T21:59:59Z', createdAt: '2026-10-16T08:00:00Z',
      startedAt: '2026-10-16T08:00:01Z', finishedAt: '2026-10-16T08:21:40Z', lastActivityAt: '2026-10-16T08:21:40Z',
      error: 'reddit gave no post to store (fetched 0, skipped 0)',
      steps: [
        step('fetch', 'succeeded', '2026-10-16T08:00:02Z', '2026-10-16T08:00:51Z', null, 470),
        step('store', 'succeeded', '2026-10-16T08:00:51Z', '2026-10-16T08:00:55Z', 470, 400),
        step('select', 'succeeded', '2026-10-16T08:00:55Z', '2026-10-16T08:00:55Z', 400, 400),
        step('assess', 'succeeded', '2026-10-16T08:00:55Z', '2026-10-16T08:21:40Z', 400, 400),
        step('summarize', 'succeeded', '2026-10-16T08:21:40Z', '2026-10-16T08:21:40Z', null, null),
      ],
      sourceResults: [
        sourceResult('wykop', 'succeeded', 470, 0, '2026-10-16T08:00:40Z'),
        sourceResult('reddit', 'empty', 0, 0, '2026-10-16T08:00:51Z'),
      ] }),
    // The cron's night of Wykop and Reddit: Reddit threw after its attempts; Wykop's posts were stored and assessed.
    nightly('source-failed', '2026-10-16', { status: 'partial', needsAttention: true,
      attentionReasons: ['source_failed'], sources: ['wykop', 'reddit'], sourcesFailed: 1,
      error: 'reddit failed: RedditApiException: Reddit GET /r/inwestowanie/new answered HTTP 503: upstream'
        + ' connect error after 3 attempts',
      sourceResults: [
        sourceResult('wykop', 'succeeded', 470, 0, '2026-10-16T00:30:40Z'),
        sourceResult('reddit', 'failed', 0, 0, '2026-10-16T00:30:39Z', 'RedditApiException: Reddit GET'
          + ' /r/inwestowanie/new answered HTTP 503: upstream connect error after 3 attempts'),
      ] }),
    // An admin's range whose source skipped 3 elements (unexpected shape or not mappable): succeeded, a warning.
    nightly('skipped', '2026-10-15', { scheduled: false, needsAttention: true, attentionReasons: ['skipped'],
      skipped: 3, newPosts: 397, assessedOk: 397, createdAt: '2026-10-15T07:00:00Z', startedAt: '2026-10-15T07:00:01Z',
      finishedAt: '2026-10-15T07:21:30Z', lastActivityAt: '2026-10-15T07:21:30Z', steps: [
        step('fetch', 'succeeded', '2026-10-15T07:00:02Z', '2026-10-15T07:00:40Z', null, 470),
        step('store', 'succeeded', '2026-10-15T07:00:40Z', '2026-10-15T07:00:44Z', 467, 397),
        step('select', 'succeeded', '2026-10-15T07:00:44Z', '2026-10-15T07:00:44Z', 397, 397),
        step('assess', 'succeeded', '2026-10-15T07:00:44Z', '2026-10-15T07:21:30Z', 397, 397),
        step('summarize', 'succeeded', '2026-10-15T07:21:30Z', '2026-10-15T07:21:30Z', null, null),
      ] }),
    nightly('deploy', '2026-10-15', { status: 'interrupted', interruptionCause: 'deploy', needsAttention: true,
      attentionReasons: ['interrupted'], finishedAt: '2026-10-15T00:41:10Z', lastActivityAt: '2026-10-15T00:41:02Z',
      assessedOk: 212, assessedFailed: 3,
      error: 'interrupted: a new deployment took over',
      steps: night('2026-10-15', 400).slice(0, 3).concat(
        step('assess', 'interrupted', '2026-10-15T00:30:44Z', '2026-10-15T00:41:10Z', 400, null)) }),
    // An admin's range of 14.10 (Warsaw) whose instance was lost while assessing; the cron's start request at 00:30
    // found it without activity for over 39 min and interrupted it `lost`.
    nightly('lost', '2026-10-14', { scheduled: false, status: 'interrupted', interruptionCause: 'lost',
      needsAttention: true, attentionReasons: ['interrupted'], rangeFrom: '2026-10-13T22:00:00Z',
      rangeTo: '2026-10-14T21:59:59Z', createdAt: '2026-10-14T23:00:00Z', startedAt: '2026-10-14T23:00:01Z',
      finishedAt: '2026-10-15T00:30:00Z',
      lastActivityAt: '2026-10-14T23:08:30Z', assessedOk: 97, assessedFailed: 1,
      error: 'interrupted: the instance running it was lost without closing it',
      steps: [
        step('fetch', 'succeeded', '2026-10-14T23:00:02Z', '2026-10-14T23:00:40Z', null, 470),
        step('store', 'succeeded', '2026-10-14T23:00:40Z', '2026-10-14T23:00:44Z', 470, 400),
        step('select', 'succeeded', '2026-10-14T23:00:44Z', '2026-10-14T23:00:44Z', 400, 400),
        step('assess', 'interrupted', '2026-10-14T23:00:44Z', '2026-10-15T00:30:00Z', 400, null),
      ] }),
    // An admin's range of 15.10 (Warsaw) started 10 minutes after its midnight: the source gave no post.
    nightly('empty', '2026-10-15', { scheduled: false, status: 'failed', needsAttention: true,
      attentionReasons: ['failed'],
      rangeFrom: '2026-10-14T22:00:00Z', rangeTo: '2026-10-15T21:59:59Z', createdAt: '2026-10-14T22:10:00Z',
      startedAt: '2026-10-14T22:10:01Z', finishedAt: '2026-10-14T22:10:03Z', lastActivityAt: '2026-10-14T22:10:03Z',
      fetched: 0, skipped: 0, newPosts: 0, assessedOk: 0, llmRetries: 0, flexFallbacks: 0,
      error: 'NoPostsFetchedException: wykop gave no post to store (fetched 0, skipped 0)',
      steps: [step('fetch', 'failed', '2026-10-14T22:10:01Z', '2026-10-14T22:10:03Z', null, null,
        'wykop gave no post to store (fetched 0, skipped 0)')] }),
    nightly('stalled', '2026-10-14', { status: 'failed', needsAttention: true, attentionReasons: ['failed'],
      finishedAt: '2026-10-14T01:20:31Z', lastActivityAt: '2026-10-14T00:41:31Z', assessedOk: 160, assessedFailed: 1,
      error: 'no progress for 39m 00s: the run was stopped',
      steps: night('2026-10-14', 400, 'failed', 'no progress for 39m 00s: the run was stopped') }),
    nightly('dead', '2026-10-13', { status: 'partial', needsAttention: true, attentionReasons: ['dead_posts'],
      assessedOk: 462, assessedFailed: 7, dead: 1, newPosts: 469, steps: night('2026-10-13', 469) }),
    nightly('ok', '2026-10-12'),
    // Older nights: 22 more, so the list has a second page ("Pokaż starsze"); every third one partial without a
    // dead post (nothing to attend to).
    ...Array.from({ length: 22 }, (_, n) => {
      const day = olderDay(n)
      return nightly(day, day, n % 3 === 0 ? { status: 'partial', assessedOk: 393, assessedFailed: 7 } : {})
    }),
  ]
  // Notifications as notifications/api/NotificationController.java answers them, about the runs above; reading one
  // (or all) and dismissing a read one are kept until the mock is installed again.
  const readIds = new Set()
  const deletedIds = new Set()
  const notifiedRun = (r) => ({ id: r.id, kind: r.kind, status: r.status, interruptionCause: r.interruptionCause,
    attentionReasons: r.attentionReasons, finishedAt: r.finishedAt, assessedFailed: r.assessedFailed, dead: r.dead,
    processingErrors: r.processingErrors, skipped: r.skipped, error: r.error })
  const allNotifications = () => {
    const byId = Object.fromEntries(allRuns().map((r) => [r.id, r]))
    const about = (key) => notifiedRun(byId[runId(key)])
    return [
      { id: uuid(2, 1), createdAt: '2026-10-16T00:52:11Z', readAt: null, run: about('source-failed') },
      { id: uuid(2, 2), createdAt: '2026-10-15T07:21:31Z', readAt: null, run: about('skipped') },
      { id: uuid(2, 3), createdAt: '2026-10-15T00:41:12Z', readAt: null, run: about('deploy') },
      { id: uuid(2, 4), createdAt: '2026-10-14T22:10:04Z', readAt: null, run: about('empty') },
      { id: uuid(2, 5), createdAt: '2026-10-14T01:20:31Z', readAt: null, run: about('stalled') },
      { id: uuid(2, 6), createdAt: '2026-10-13T00:52:11Z', readAt: '2026-10-13T06:10:00Z', run: about('dead') },
    ].map((n) => ({ kind: 'run_attention', ...n, readAt: n.readAt ?? (readIds.has(n.id) ? new Date(clock()).toISOString() : null) }))
  }
  // Failed posts as posts/api/FailedPostController.java answers them, newest first (ids 1–4): p1 failed, p2 failed with a single
  // provider outage counted as a technical error (both reasons), p3 dead, p4 stored on hold (three technical errors
  // in a row, no stored attempt; its long error is cut in the row, whole in its title).
  const violation = (failureClass, rule, path, message) => ({ failureClass, rule, path, message })
  const noTechnical = { technicalFailures: 0, lastTechnicalError: null, onHold: false }
  const FAILED_FIRST = [
    { id: uuid(3, 1), source: 'wykop', channel: 'gielda', itemType: 'post', publishedAt: '2026-10-08T12:00:00Z', title: null, body: 'CDR po wynikach -8% na otwarciu, ktoś jeszcze trzyma? Ja dobieram, bo wycena po spadku wygląda rozsądnie, a guidance na Q4 nie zmieniło się mimo opóźnienia premiery.', webUrl: 'https://wykop.pl/wpis/1', stage: 'failed', assessmentAttempts: 1, lastAttempt: { failureClass: 'schema_violation', violations: [violation('schema_violation', 'schema:required', '$.claims[0]', "required property 'evidence' not found")], assessedAt: '2026-10-09T05:02:00Z', provider: 'openrouter', model: 'luna' }, ...noTechnical },
    { id: uuid(3, 2), source: 'reddit', channel: 'stocks', itemType: 'link', publishedAt: '2026-10-08T09:00:00Z', title: 'KNF ostrzega przed nowym schematem piramidy finansowej', body: null, webUrl: 'https://www.reddit.com/r/stocks/comments/2/', stage: 'failed', assessmentAttempts: 2, lastAttempt: { failureClass: 'provider_error', violations: [violation('provider_error', 'call', '$', 'openrouter: HTTP 503 Service Unavailable, failed after 3 attempts')], assessedAt: '2026-10-09T05:02:00Z', provider: 'openrouter', model: 'luna' }, technicalFailures: 1, lastTechnicalError: 'LlmUnavailableException: openrouter: HTTP 503 Service Unavailable, failed after 3 attempts', onHold: false },
    { id: uuid(3, 3), source: 'wykop', channel: 'gielda', itemType: 'post', publishedAt: '2026-10-07T18:00:00Z', title: null, body: 'Kupiłem PKO, zobaczymy', webUrl: 'https://wykop.pl/wpis/3', stage: 'dead', assessmentAttempts: 3, lastAttempt: { failureClass: 'fabricated_evidence', violations: [violation('fabricated_evidence', 'D6', '$.claims[0].evidence.quote', 'quote is not a fragment of item.body')], assessedAt: '2026-10-09T05:02:00Z', provider: 'openrouter', model: 'luna' }, ...noTechnical },
    { id: uuid(3, 4), source: 'reddit', channel: 'stocks', itemType: 'comment', publishedAt: '2026-10-07T09:00:00Z', title: null, body: 'Ten wykres XTB to klasyczna głowa z ramionami, ja bym uważał.', webUrl: 'https://www.reddit.com/r/stocks/comments/4/_/c4/', stage: 'stored', assessmentAttempts: 0, lastAttempt: null, technicalFailures: 3, lastTechnicalError: 'IllegalStateException: the parent post of comment 81234567 is missing from the source payload, so the comment cannot be mapped to AssessmentInputV1 without its context', onHold: true },
  ]
  // FAILED 'many': 53 more failed posts (ids 5–57), each 17 minutes older than the one before, Wykop's and Reddit's in
  // turn (their addresses as the feed's, `feedOrigin`), every one with a schema violation on its single attempt.
  const FAILED_MORE = Array.from({ length: 53 }, (_, i) => {
    const n = i + 5
    const reddit = n % 2 === 0
    return {
      id: uuid(3, n), source: reddit ? 'reddit' : 'wykop', channel: reddit ? 'stocks' : 'gielda', itemType: 'post',
      publishedAt: new Date(Date.UTC(2026, 9, 7, 9, 0) - i * 17 * MIN - 17 * MIN).toISOString(), title: null,
      body: `Wpis ${n}: spółka po wynikach, ocena nie przeszła walidacji.`,
      webUrl: reddit ? `https://www.reddit.com/r/stocks/comments/${n}/` : `https://wykop.pl/wpis/${n}`,
      stage: 'failed', assessmentAttempts: 1,
      lastAttempt: { failureClass: 'schema_violation', violations: [violation('schema_violation', 'schema:required', '$.claims[0]', "required property 'evidence' not found")], assessedAt: '2026-10-09T05:02:00Z', provider: 'openrouter', model: 'luna' },
      ...noTechnical,
    }
  })
  const failed = FAILED === 'many' ? [...FAILED_FIRST, ...FAILED_MORE] : FAILED_FIRST
  // The feed: post n is variant n % 6 — a long text (cut at 200 characters), a link without a body, a short post,
  // a comment with two targets, a bare URL without spaces (no content: the prefilter's output) and a link with five
  // (a card shows a link's title, so its body is seen only on the post's page). The targets cover four kinds:
  // company, macro_topic (rynek), asset (ropa) and sector (banki). Every 16th from post 7 (n % 16 === 7, never a
  // prefiltered one) is instead a greeting the model found not investment related. Both kinds are out of the default
  // scope: 165 posts, 128 investment ones.
  const FEED_TOTAL = 165
  const isNotInvestment = (n) => n % 16 === 7
  const NOT_INVESTMENT_TEXT = { itemType: 'post', title: null, body: 'Dzień dobry, kawa i wykresy na dziś. Miłego dnia wszystkim na parkiecie!' }
  const NOT_INVESTMENT_ASSESSMENT = { relevance: 'not_investment_related', targets: [], claims: [], flags: [] }
  const feedTexts = [
    { itemType: 'post', title: null, body: 'CDR po wynikach -8% na otwarciu, ktoś jeszcze trzyma? Ja dobieram, bo wycena po spadku wygląda rozsądnie, a guidance na Q4 nie zmieniło się mimo opóźnienia premiery. Zobaczymy, czy rynek to doceni przed świętami, bo historycznie grudzień był dla nich mocny, a sentyment na forum jest teraz fatalny.' },
    { itemType: 'link', title: 'KNF ostrzega przed nowym schematem piramidy finansowej', body: null },
    { itemType: 'post', title: null, body: 'Kupiłem PKO, zobaczymy, banki i tak zarobią na stopach' },
    { itemType: 'comment', title: null, body: 'Ten wykres XTB to klasyczna głowa z ramionami, ja bym uważał. Allegro też słabo.' },
    { itemType: 'post', title: null, body: 'https://stooq.pl/q/?s=cdr&c=1d&t=l&a=lg&b=0&d=20261012&f=20261012&l=0&z=1&i=1&n=1&r=1' },
    { itemType: 'link', title: 'Orlen ogłasza buyback za 4 mld zł', body: 'Zarząd rekomenduje skup akcji własnych, ropa tanieje.\nDla Orlenu to dobra wiadomość, PKN wyceniam bez zmian, Lotos to już historia, a PGE ma swoje plusy i minusy.\nRynek i tak żyje teraz tylko stopami.' },
  ]
  const target = (id, quote, direction, assertiveness, claimIds = [], kind = 'company') => ({
    id, kind, anchor: { document: 'item', field: 'body', quote },
    stance: { direction, assertiveness, claim_ids: claimIds }, reference: 'explicit',
  })
  const claim = (id, kind, attribution, targetIds, quote, statement, field = 'body') => ({
    id, kind, attribution, target_ids: targetIds, evidence: { document: 'item', field, quote }, statement,
  })
  // Contract V2 §7.2: assertiveness is null for mixed, unclear and not_expressed; a bullish, bearish, neutral or
  // mixed stance rests on 1–4 claims (claim_ids), at least one of them the author's; not_expressed rests on none.
  // Every claim in claim_ids has the target in its target_ids. Quotes are verbatim fragments of the post.
  const feedAssessments = [
    {
      relevance: 'investment_related',
      targets: [target('t1', 'CDR', 'bullish', 'hedged', ['c1', 'c2']), target('t2', 'rynek', 'unclear', null, [], 'macro_topic')],
      claims: [
        claim('c1', 'trade_action', 'author', ['t1'], 'Ja dobieram', 'Autor dokupuje akcje CDR po spadku.'),
        claim('c2', 'investment_thesis', 'author', ['t1'], 'wycena po spadku wygląda rozsądnie', 'Wycena CDR po spadku jest rozsądna.'),
        claim('c3', 'factual_claim', 'author', ['t1'], 'guidance na Q4 nie zmieniło się mimo opóźnienia premiery', 'Prognoza CDR na Q4 nie zmieniła się mimo opóźnienia premiery.'),
      ],
      flags: [],
    },
    {
      relevance: 'investment_related',
      targets: [],
      claims: [claim('c1', 'factual_claim', 'reported', [], 'KNF ostrzega przed nowym schematem piramidy finansowej', 'KNF ostrzega przed nowym schematem piramidy finansowej.', 'title')],
      flags: ['missing_context'],
    },
    {
      relevance: 'investment_related',
      targets: [target('t1', 'PKO', 'bullish', 'unhedged', ['c1']), target('t2', 'banki', 'bullish', 'hedged', ['c2'], 'sector')],
      claims: [
        claim('c1', 'trade_action', 'author', ['t1'], 'Kupiłem PKO', 'Autor kupił akcje PKO.'),
        claim('c2', 'opinion', 'author', ['t2'], 'banki i tak zarobią na stopach', 'Banki i tak zarobią na stopach procentowych.'),
      ],
      flags: ['insufficient_content'],
    },
    {
      relevance: 'investment_related',
      targets: [target('t1', 'XTB', 'bearish', 'hedged', ['c1']), target('t2', 'Allegro', 'bearish', 'unhedged', ['c2'])],
      claims: [
        claim('c1', 'investment_thesis', 'author', ['t1'], 'Ten wykres XTB to klasyczna głowa z ramionami', 'Wykres XTB tworzy formację głowy z ramionami.'),
        claim('c2', 'opinion', 'author', ['t2'], 'Allegro też słabo', 'Allegro radzi sobie słabo.'),
      ],
      flags: ['possible_sarcasm', 'missing_context'],
    },
    null, // the prefilter: no content, decided without the model
    {
      relevance: 'investment_related',
      targets: [
        target('t1', 'Orlen', 'bullish', 'unhedged', ['c1', 'c2']),
        target('t2', 'PKN', 'neutral', 'unhedged', ['c2']),
        target('t3', 'Lotos', 'not_expressed', null),
        target('t4', 'PGE', 'mixed', null, ['c3']),
        target('t5', 'ropa', 'bearish', 'unhedged', ['c5'], 'asset'),
      ],
      claims: [
        claim('c1', 'factual_claim', 'author', ['t1'], 'Orlen ogłasza buyback za 4 mld zł', 'Orlen ogłosił skup akcji własnych za 4 mld zł.', 'title'),
        // One claim about two targets.
        claim('c2', 'investment_thesis', 'author', ['t1', 't2'], 'Dla Orlenu to dobra wiadomość, PKN wyceniam bez zmian', 'Skup akcji to dobra wiadomość dla Orlenu, a wycena PKN się nie zmienia.'),
        claim('c3', 'opinion', 'author', ['t4'], 'PGE ma swoje plusy i minusy', 'PGE ma zarówno zalety, jak i wady.'),
        // A general claim: no target.
        claim('c4', 'opinion', 'author', [], 'Rynek i tak żyje teraz tylko stopami', 'Rynek reaguje teraz wyłącznie na stopy procentowe.'),
        claim('c5', 'factual_claim', 'author', ['t5'], 'ropa tanieje', 'Ropa tanieje.'),
      ],
      flags: [],
    },
  ]
  // One post of variant 5 (post 101) also names PGE bullish and hedged, besides the mixed PGE every post of the variant
  // has: one key with two different stances in one post, so the post counts once in the bucket `other` (the pair is no
  // single stance) and its card statement has two stances. The catalogue's rows do not change (PGE's posts are all
  // `other` already); the card's tests count such a post by an independent rule.
  const TWO_STANCES_POST = 101
  const withSecondPge = (assessment) => ({
    ...assessment,
    targets: [...assessment.targets, target('t6', 'PGE', 'bullish', 'hedged', ['c6'])],
    claims: [...assessment.claims, claim('c6', 'opinion', 'author', ['t6'], 'PGE ma swoje plusy i minusy', 'Autor widzi w PGE więcej plusów niż minusów.')],
  })
  // Where post n came from: every third is Reddit's, so its variants are a post and a link, what Reddit gives.
  const REDDIT_CHANNELS = ['stocks', 'ValueInvesting', 'investing']
  const feedOrigin = (n) => {
    if (n % 3 !== 2) return { source: 'wykop', channel: 'gielda', webUrl: `https://wykop.pl/wpis/${n}` }
    const channel = REDDIT_CHANNELS[Math.floor(n / 3) % REDDIT_CHANNELS.length]
    return { source: 'reddit', channel, webUrl: `https://www.reddit.com/r/${channel}/comments/${n}/` }
  }
  // Post 150 (variant 0) ends with a sentence about a word with a Polish letter, for the search ("zabka" finds it): the
  // sentence comes after the 200 characters the list's card shows, and the assessment's quotes stay verbatim.
  const SEARCH_POST = 150
  const feedText = (n) => {
    if (isNotInvestment(n)) return NOT_INVESTMENT_TEXT
    const text = feedTexts[n % feedTexts.length]
    return n === SEARCH_POST ? { ...text, body: `${text.body} Żabka dorzuciła do tego promocje na dwa tygodnie.` } : text
  }
  const feedItem = (n) => {
    const k = n % feedTexts.length
    const assessment = isNotInvestment(n) ? NOT_INVESTMENT_ASSESSMENT
      : n === TWO_STANCES_POST ? withSecondPge(feedAssessments[k]) : feedAssessments[k]
    return {
      id: uuid(4, n), ...feedOrigin(n), ...feedText(n), author: `uzytkownik${n}`,
      publishedAt: new Date(Date.UTC(2026, 9, 12, 20, 0) - n * 17 * 60000).toISOString(),
      assessment: assessment
        ? { output: { modifiers: [], ...assessment }, resultSource: 'model', assessedAt: '2026-10-12T21:00:00Z' }
        : { output: { relevance: 'unclear', modifiers: [], targets: [], claims: [], flags: ['insufficient_content'] }, resultSource: 'prefilter', assessedAt: '2026-10-12T21:00:00Z' },
    }
  }
  // The stored source item of post n, indented like the API's /raw answer: a Wykop entry (src/test/resources/fixtures/
  // wykop/entry.json of the API) for Wykop's post, one element of Arctic Shift's `data` (fixtures/reddit/, cut to its
  // main fields) for Reddit's.
  const feedRaw = (n) => {
    const item = feedItem(n)
    if (item.source === 'reddit') {
      const permalink = `/r/${item.channel}/comments/${n}/`
      return JSON.stringify({
        id: `1x${String(n).padStart(5, '0')}`, name: `t3_1x${String(n).padStart(5, '0')}`, author: item.author,
        subreddit: item.channel, subreddit_name_prefixed: `r/${item.channel}`, title: item.title ?? '',
        selftext: item.body ?? '', permalink, url: `https://www.reddit.com${permalink}`, is_self: true, over_18: false,
        score: 6, num_comments: 10, created_utc: Math.floor(Date.parse(item.publishedAt) / 1000),
      }, null, 2)
    }
    return JSON.stringify({
      id: 81230000 + n, slug: `wpis-${n}`,
      author: { username: item.author, gender: null, company: false, avatar: '<url>', status: 'active', color: 'orange', verified: false },
      created_at: item.publishedAt.slice(0, 19).replace('T', ' '),
      title: item.title, content: item.body,
      media: { photo: null, embed: null, photos: [], survey: null },
      tags: ['gielda', 'inwestycje'], votes: { up: 12, down: 1, users: [] },
      comments: { items: [], count: 3 }, resource: item.itemType === 'link' ? 'link' : 'entry', status: 'visible',
    }, null, 2)
  }
  const KINDS = ['company', 'asset', 'sector', 'macro_topic', 'other', 'unknown']
  const DIRECTIONS = ['bullish', 'bearish', 'neutral', 'mixed', 'not_expressed', 'unclear']
  const SCOPES = ['investment', 'all']
  const POST_ORDERS = ['newest', 'oldest']
  // The folding of the search, as in the API's search_fold (V18): lower case, then the Polish letters without their marks
  // (lower and upper case alike, for a database whose lower() leaves the capitals); a copy of searchFold of
  // src/contract/rules.json, which the guard keeps equal. At most 10 words (limits.feedSearchMaxWords).
  const SEARCH_FOLD_FROM = 'ąćęłńóśźżĄĆĘŁŃÓŚŹŻ'
  const SEARCH_FOLD_TO = 'acelnoszzacelnoszz'
  const MAX_SEARCH_WORDS = 10
  const searchFold = (text) => [...text.toLowerCase()]
    .map((char) => { const at = SEARCH_FOLD_FROM.indexOf(char); return at < 0 ? char : SEARCH_FOLD_TO[at] })
    .join('')
  // The white space of contract-v2.md §10, as a regex class body (src/whitespace.ts, text/Whitespace.java).
  const WS = '\\t-\\r\\x1C-\\x20\\x85\\xA0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000'
  // One target meets every given condition, as in posts/PostRepository.java (null = no condition): its key equals
  // target (post_targets.target_key, a key already normalized), its quote contains q.
  const matches = (item, target, q, kind, direction) => item.assessment.output.targets.some((t) =>
    (target === null || targetKey(t.anchor.quote) === target)
    && (q === null || t.anchor.quote.toLocaleLowerCase('pl').includes(q))
    && (kind === null || t.kind === kind)
    && (direction === null || t.stance.direction === direction))
  // The words of the search: the text normalized by §10 and split at the spaces (PostFilter.searchWords); none when blank.
  const searchWords = (text) => {
    const normalized = normalizeWhitespace(text)
    return normalized === '' ? [] : normalized.split(' ')
  }
  // The post holds every word as a fragment of its title and body joined by a space, folded (search_text of V18).
  const holdsWords = (item, words) => {
    const haystack = searchFold(`${item.title ?? ''} ${item.body ?? ''}`)
    return words.every((word) => haystack.includes(searchFold(word)))
  }
  // The session, as the API keeps it: who is signed in now (AUTH sets the start; login and logout change it).
  const ADMIN_EMAIL = 'admin@szczur-radar.pl'
  const account = (email) => ({ id: uuid(5, email === ADMIN_EMAIL ? 1 : 2), email, role: email === ADMIN_EMAIL ? 'admin' : 'user' })
  let session = AUTH === 'anonymous' ? null : account(AUTH === 'user' ? 'user@szczur-radar.pl' : ADMIN_EMAIL)
  // Days without data, relative to today in Warsaw: D-n as YYYY-MM-DD (counted on UTC midnights, so no clock change
  // shifts a day).
  const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Europe/Warsaw' }).format(new Date(clock()))
  const dMinus = (n) => new Date(Date.parse(`${today}T00:00:00Z`) - n * 24 * 60 * MIN).toISOString().slice(0, 10)
  const SOURCES = ['wykop', 'reddit']
  const missingDays = () => ({
    from: dMinus(15), to: dMinus(2),
    days: MISSING === 'none' ? [] : [[9, ['wykop']], [8, SOURCES], [7, ['wykop']], [5, ['reddit']], [4, SOURCES]]
      .map(([n, sources]) => ({ day: dMinus(n), sources })),
  })
  // The quality window by QUALITY: counts per source, the state as the API computes it.
  const WYKOP_QUALITY = { source: 'wykop', attempts: 3134, failed: 82, classes: [
    { failureClass: 'schema_violation', count: 10 }, { failureClass: 'invalid_reference', count: 4 },
    { failureClass: 'fabricated_evidence', count: 62 }, { failureClass: 'domain_invariant_violation', count: 6 },
  ], thresholdPercent: 5, status: 'ok',
  language: { theses: 3476, otherLanguage: 11, thresholdPercent: 2, status: 'ok' },
  channel: { targets: 4100, channelTargets: 4, thresholdPercent: 1, status: 'ok' } }
  const REDDIT_QUALITY = { source: 'reddit', attempts: 598, failed: 164, classes: [
    { failureClass: 'provider_error', count: 3 }, { failureClass: 'schema_violation', count: 80 },
    { failureClass: 'fabricated_evidence', count: 72 }, { failureClass: 'domain_invariant_violation', count: 9 },
  ], thresholdPercent: 25, status: 'above_threshold',
  language: { theses: 2857, otherLanguage: 886, thresholdPercent: 30, status: 'above_threshold' },
  channel: { targets: 2400, channelTargets: 11, thresholdPercent: 2, status: 'ok' } }
  const QUALITY_SOURCES = {
    data: [WYKOP_QUALITY, REDDIT_QUALITY],
    few: [WYKOP_QUALITY, { source: 'reddit', attempts: 46, failed: 7, classes: [
      { failureClass: 'schema_violation', count: 4 }, { failureClass: 'fabricated_evidence', count: 3 },
    ], thresholdPercent: 25, status: 'not_enough_data',
    language: { theses: 120, otherLanguage: 21, thresholdPercent: 30, status: 'not_enough_data' },
    channel: { targets: 230, channelTargets: 2, thresholdPercent: 2, status: 'not_enough_data' } }],
    nolang: [WYKOP_QUALITY, REDDIT_QUALITY].map((source) => ({ ...source, language: null })),
    nochannel: [WYKOP_QUALITY, REDDIT_QUALITY].map((source) => ({ ...source, channel: null })),
    none: [],
  }
  const assessmentQuality = () => ({ from: dMinus(6), to: today, windowDays: 7, minAttempts: 100, minTheses: 500,
    minTargets: 500, sources: QUALITY_SOURCES[QUALITY] })
  // The sources of /api/freshness by FRESHNESS, in the API's order.
  const WYKOP_UPDATE = { source: 'wykop', lastUpdatedAt: '2026-10-13T03:12:00Z' }
  const FRESHNESS_SOURCES = {
    date: [WYKOP_UPDATE, { source: 'reddit', lastUpdatedAt: '2026-10-13T03:12:00Z' }],
    apart: [WYKOP_UPDATE, { source: 'reddit', lastUpdatedAt: '2026-10-11T03:12:00Z' }],
    wykop: [WYKOP_UPDATE],
    none: [],
  }
  // A suspended answer waits 60 s, or until dispose() ends it; after dispose() no route is fulfilled, and a fulfill
  // that fails because the page is closed is ignored (the test that opened it is over).
  let disposed = false
  const suspended = new Set()
  const hang = () => new Promise((resolve) => {
    if (disposed) return resolve()
    const end = () => {
      clearTimeout(timer)
      suspended.delete(end)
      resolve()
    }
    const timer = setTimeout(end, 60000)
    suspended.add(end)
  })
  const dispose = () => {
    disposed = true
    for (const end of [...suspended]) end()
  }
  const fulfill = async (route, options) => {
    if (disposed) return
    try {
      await route.fulfill(options)
    } catch (error) {
      if (!disposed && !(page.isClosed?.() ?? false)) throw error
    }
  }
  const json = (route, body, status = 200) => fulfill(route, { status, contentType: 'application/json', body: JSON.stringify(body) })
  const invalid = (route) => json(route, { detail: 'invalid_request' }, 400)
  // `page` and `size` as the API reads them (PageLimits): whole numbers, page 0…MAX_PAGE, size 1…100, an absent or
  // empty one is the default; null = a 400 invalid_request.
  const pageParams = (url, defaultSize) => {
    const read = (name, fallback) => {
      const raw = url.searchParams.get(name)
      return raw === null || raw === '' ? fallback : /^[+-]?\d+$/.test(raw) ? Number(raw) : NaN
    }
    const pageNumber = read('page', 0)
    const size = read('size', defaultSize)
    if (!(pageNumber >= 0) || pageNumber > 21474836 || !(size >= 1 && size <= 100)) return null
    return { pageNumber, size }
  }
  // Runs started by POST /api/admin/pipeline-runs, newest first; they stay until the mock is installed again.
  const started = []
  // The days of a range as Warsaw calendar days: the instant its first day starts and its last day ends (to - 1 s).
  const warsawOffset = (ms) => Date.parse(new Date(ms).toLocaleString('sv-SE', { timeZone: 'Europe/Warsaw' }).replace(' ', 'T') + 'Z') - ms
  const warsawStart = (day) => {
    const utc = Date.parse(`${day}T00:00:00Z`)
    return utc - warsawOffset(utc - warsawOffset(utc))
  }
  const wholeSecond = (ms) => new Date(ms).toISOString().replace('.000Z', 'Z')
  const queuedRun = (kind, o = {}) => ({
    id: uuid(1, 1000 + started.length), kind, status: 'queued', interruptionCause: null, needsAttention: false,
    attentionReasons: [], scheduled: false, rangeFrom: null, rangeTo: null, sources: [], requestedPostIds: null,
    createdAt: new Date(clock()).toISOString(), startedAt: null, finishedAt: null, lastActivityAt: null, fetched: 0,
    newPosts: 0, assessedOk: 0, assessedFailed: 0, processingErrors: 0, dead: 0, skipped: 0, sourcesFailed: 0,
    sourcesEmpty: 0, llmRetries: 0, flexFallbacks: 0, inFlight: 0, error: null, steps: [], sourceResults: [], ...o,
  })
  const runs = () => [...started, ...(MODE === 'empty' ? [] : allRuns())]
  // The request body as PipelineRunController.StartRequest reads and validates it: a range (from, to, optional
  // sources) or 1–100 postIds, never both; null = a 400 invalid_request.
  const isDay = (v) => typeof v === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(v) && !Number.isNaN(Date.parse(`${v}T00:00:00Z`))
    && new Date(`${v}T00:00:00Z`).toISOString().startsWith(v)
  // A day of publication as posts/api/PublicationDay reads it: yyyy-MM-dd, a real day, a year 0001–9999 (the feed's from
  // and to, the catalogue's, the card's and the overview's day).
  const publicationDay = (v) => isDay(v) && !v.startsWith('0000')
  // The day after `day` (yyyy-MM-dd), on the calendar.
  const dayAfter = (day) => new Date(Date.parse(`${day}T00:00:00Z`) + 24 * 60 * MIN).toISOString().slice(0, 10)
  // The Warsaw day of an instant (ms).
  const warsawDayOf = (ms) => new Intl.DateTimeFormat('sv-SE', { timeZone: 'Europe/Warsaw' }).format(new Date(ms))
  const readStart = (body) => {
    if (typeof body !== 'object' || body === null || Array.isArray(body)) return null
    const { from = null, to = null, sources = null, postIds = null } = body
    if ((from !== null && !isDay(from)) || (to !== null && !isDay(to))) return null
    if (sources !== null && (!Array.isArray(sources) || sources.some((s) => !SOURCES.includes(s)))) return null
    if (postIds !== null && (!Array.isArray(postIds) || postIds.some((id) => typeof id !== 'string' || !UUID.test(id)))) return null
    if (postIds !== null) {
      return from === null && to === null && sources === null && postIds.length >= 1 && postIds.length <= 100
        ? { postIds } : null
    }
    if (from === null || to === null || from > to || to > today) return null
    if ((Date.parse(`${to}T00:00:00Z`) - Date.parse(`${from}T00:00:00Z`)) / (24 * 60 * MIN) >= 7) return null
    return { from, to, sources: sources ?? [] }
  }
  // The catalogue of targets, like posts/api/TargetController.java with posts/TargetCatalog.java and
  // posts/TargetTally.java, computed from the feed's posts.
  const PERIOD_DAYS = { yesterday: 1, '7d': 7, '30d': 30 }
  const ORDERS = ['posts', 'name']
  // Whitespace.normalize: every white space character a space, runs of them one, both ends trimmed.
  const normalizeWhitespace = (text) => text.replace(new RegExp(`[${WS}]+`, 'g'), ' ').replace(/^ | $/g, '')
  // Whitespace.strip: no white space at both ends, the inside as it is.
  const stripWhitespace = (text) => text.replace(new RegExp(`^[${WS}]+|[${WS}]+$`, 'g'), '')
  // AnchorText.normalize, the key of a target: NFC, white space normalized, lower case, every leading # taken off
  // (also with white space between them), white space normalized again, then NFC again (lower case may undo it).
  const targetKey = (text) => normalizeWhitespace(normalizeWhitespace(text.normalize('NFC')).toLowerCase()
    .replace(new RegExp(`^[#${WS}]+`), '')).normalize('NFC')
  // TargetTally's three stances of a pair (post, key); two targets of one post with one key in different ones: other.
  const stanceOf = (direction) => (direction === 'bullish' || direction === 'bearish' ? direction : 'other')
  const byCodeUnits = (a, b) => (a < b ? -1 : a > b ? 1 : 0)
  const polish = new Intl.Collator('pl')
  // The most frequent entry of a Map of counts; on a tie the first by `tie`.
  const mostFrequent = (counts, tie) => [...counts.entries()]
    .sort(([a, m], [b, n]) => n - m || tie(a, b))[0][0]
  // The days a catalogue or a card counts, like TargetController.days: `day` alone (one Warsaw day, period null), or the
  // period (7d when neither is given) ending yesterday; an absent or empty one is none. null = a 400 invalid_request: an
  // unknown period, a day that is no day of publication, or both.
  const rangeOf = (url) => {
    const period = url.searchParams.get('period') || null
    const day = url.searchParams.get('day') || null
    if (period !== null && !Object.hasOwn(PERIOD_DAYS, period)) return null
    if (day !== null) return period === null && publicationDay(day) ? { period: null, from: day, to: day } : null
    const applied = period ?? '7d'
    return { period: applied, from: dMinus(PERIOD_DAYS[applied]), to: dMinus(1) }
  }
  // Every post of the feed (none in MODE empty).
  const feedPosts = () => Array.from({ length: MODE === 'empty' ? 0 : FEED_TOTAL }, (_, n) => feedItem(n))
  // The feed's posts published in the Warsaw days [from, to], both included: [start of from, start of the day after to).
  const postsOfDays = (from, to) => {
    const start = warsawStart(from)
    // The day after 9999-12-31 has no yyyy-MM-dd: no post is past it.
    const until = to === '9999-12-31' ? Infinity : warsawStart(dayAfter(to))
    return feedPosts().filter((item) => Date.parse(item.publishedAt) >= start && Date.parse(item.publishedAt) < until)
  }
  // Like posts/PostRepository.INVESTMENT: neither the prefilter's nor not investment related.
  const isInvestment = (item) => item.assessment.resultSource !== 'prefilter'
    && item.assessment.output.relevance !== 'not_investment_related'
  // The posts of a range of days and their targets grouped by key, shared by the catalogue, the card and the overview (so
  // a card is a row of the catalogue, and the overview's first targets its first rows). `byKey`: each key's posts
  // (id → the post's stance on it), its forms and kinds, and its posts' items, in the order the keys came.
  const rangeTally = ({ from, to }, scope) => {
    const posts = postsOfDays(from, to)
    const investment = posts.filter(isInvestment)
    const byKey = new Map()
    for (const item of scope === 'all' ? posts : investment) {
      for (const t of item.assessment.output.targets) {
        const key = targetKey(t.anchor.quote)
        if (key === '') continue
        const entry = byKey.get(key) ?? { stances: new Map(), forms: new Map(), kinds: new Map(), items: new Map() }
        byKey.set(key, entry)
        const stance = stanceOf(t.stance.direction)
        const before = entry.stances.get(item.id)
        entry.stances.set(item.id, before === undefined || before === stance ? stance : 'other')
        entry.items.set(item.id, item)
        const form = stripWhitespace(t.anchor.quote)
        entry.forms.set(form, (entry.forms.get(form) ?? 0) + 1)
        entry.kinds.set(t.kind, (entry.kinds.get(t.kind) ?? 0) + 1)
      }
    }
    return { posts, investment, byKey }
  }
  // A key's row: its most frequent form and kind, its posts by their stance (posts = bullish + bearish + other).
  const targetRow = (key, entry) => {
    const count = (stance) => [...entry.stances.values()].filter((s) => s === stance).length
    return {
      key, name: mostFrequent(entry.forms, byCodeUnits),
      kind: mostFrequent(entry.kinds, (a, b) => KINDS.indexOf(a) - KINDS.indexOf(b)),
      posts: entry.stances.size, bullish: count('bullish'), bearish: count('bearish'), other: count('other'),
    }
  }
  // The rows in an order of TargetOrder: posts (the most posts first, then by name in Polish, then by key) or name.
  const byName = (a, b) => polish.compare(a.name, b.name) || byCodeUnits(a.key, b.key)
  const ordered = (rows, order) => [...rows].sort(order === 'name' ? byName : (a, b) => b.posts - a.posts || byName(a, b))
  // A key's newest posts (at most `limit`), newest first (publishedAt, then the id, both descending), each with the
  // author's different stances on the key in the order of the assessment's targets: a direction and whether it is hedged
  // (its assertiveness), as a card and the overview give them.
  const statementsOf = (key, entry, limit) => {
    const stancesOf = (item) => {
      const seen = new Set()
      return item.assessment.output.targets.filter((t) => targetKey(t.anchor.quote) === key)
        .map((t) => ({ direction: t.stance.direction, hedged: t.stance.assertiveness === 'hedged' }))
        .filter((s) => !seen.has(`${s.direction}/${s.hedged}`) && seen.add(`${s.direction}/${s.hedged}`))
    }
    return [...entry.items.values()].sort((a, b) => byCodeUnits(b.publishedAt, a.publishedAt) || byCodeUnits(b.id, a.id))
      .slice(0, limit)
      .map((item) => ({
        postId: item.id, source: item.source, channel: item.channel, itemType: item.itemType,
        publishedAt: item.publishedAt, title: item.title, author: item.author, stances: stancesOf(item),
      }))
  }
  const catalogue = (url) => {
    const params = pageParams(url, 50)
    // Like the API: an absent or empty period, day, scope or order is none (the period's and the order's default), any
    // other value a contract value.
    const range = rangeOf(url)
    const scope = url.searchParams.get('scope') || 'investment'
    const order = url.searchParams.get('order') || 'posts'
    const rawQ = url.searchParams.get('q')
    if (params === null || range === null || !SCOPES.includes(scope) || !ORDERS.includes(order)
      || (rawQ !== null && (rawQ.length > 100 || rawQ.includes('\0')))) return null
    const { pageNumber, size } = params
    const { posts, investment, byKey } = rangeTally(range, scope)
    const rows = [...byKey.entries()].map(([key, entry]) => targetRow(key, entry))
    // q: a key matches when it contains q normalized as a key; nothing left of it is no condition.
    const needle = rawQ === null ? '' : targetKey(rawQ)
    const named = needle === '' ? rows : rows.filter((row) => row.key.includes(needle))
    const sorted = ordered(named, order)
    // The counts of both scopes: the posts of the days; with q, the posts with a matching target, equal in both.
    const matching = new Set(needle === '' ? [] : named.flatMap((row) => [...byKey.get(row.key).stances.keys()]))
    const scopeCounts = needle === '' ? { investment: investment.length, all: posts.length }
      : { investment: matching.size, all: matching.size }
    return {
      items: sorted.slice(pageNumber * size, (pageNumber + 1) * size), page: pageNumber, size, total: sorted.length,
      period: range.period, from: range.from, to: range.to, order, scope, scopeCounts,
    }
  }
  // A target's card, like posts/api/TargetController.card with TargetCatalog.card: one key of the catalogue's tally —
  // its row, the key's posts in each scope (equal), and its newest posts (CARD_STATEMENTS). A key no post names is a card
  // of zeros named by the key, without a kind; null = a 400 invalid_request.
  const CARD_STATEMENTS = 20
  const card = (url) => {
    const range = rangeOf(url)
    const scope = url.searchParams.get('scope') || 'investment'
    const rawKey = url.searchParams.get('key')
    if (rawKey === null || rawKey.length > 400 || range === null || !SCOPES.includes(scope)) return null
    const key = targetKey(rawKey)
    if (key === '') return null
    const { byKey } = rangeTally(range, scope)
    const entry = byKey.get(key)
    const common = { key, period: range.period, from: range.from, to: range.to, scope }
    if (entry === undefined) {
      return { ...common, name: key, kind: null, scopeCounts: { investment: 0, all: 0 }, posts: 0, bullish: 0, bearish: 0,
        other: 0, statements: [] }
    }
    const { name, kind, posts, bullish, bearish, other } = targetRow(key, entry)
    return {
      ...common, name, kind, scopeCounts: { investment: posts, all: posts }, posts, bullish, bearish, other,
      statements: statementsOf(key, entry, CARD_STATEMENTS),
    }
  }
  // The day's overview, like posts/api/OverviewController with TargetCatalog.day: one Warsaw day (yesterday when not
  // given) from the same tally as the catalogue of that day — its posts in both scopes and of each source in the scope
  // (a source with a post, in the order of SOURCES), its targets and the sums of their stances, its first TOP_TARGETS
  // rows in the order posts with their TOP_STATEMENTS newest posts, and for a day without a post of either scope the
  // latest earlier Warsaw day with one (else null). null = a 400 invalid_request: a day that is no day of publication, or
  // an unknown scope.
  const TOP_TARGETS = 3
  const TOP_STATEMENTS = 3
  const overview = (url) => {
    const rawDay = url.searchParams.get('day') || null
    const scope = url.searchParams.get('scope') || 'investment'
    if ((rawDay !== null && !publicationDay(rawDay)) || !SCOPES.includes(scope)) return null
    const day = rawDay ?? dMinus(1)
    const { posts, investment, byKey } = rangeTally({ from: day, to: day }, scope)
    const rows = ordered([...byKey.entries()].map(([key, entry]) => targetRow(key, entry)), 'posts')
    const scoped = scope === 'all' ? posts : investment
    const sum = (field) => rows.reduce((total, row) => total + row[field], 0)
    // Like PostRepository.findLatestPublishedBefore: the latest post (every post of the feed has its facts) before the
    // day's start, as a Warsaw day.
    const before = warsawStart(day)
    const earlier = posts.length > 0 ? [] : feedPosts().map((item) => Date.parse(item.publishedAt)).filter((at) => at < before)
    return {
      day, scope, scopeCounts: { investment: investment.length, all: posts.length },
      sources: SOURCES.map((source) => ({ source, posts: scoped.filter((item) => item.source === source).length }))
        .filter((source) => source.posts > 0),
      targets: rows.length, stances: sum('posts'), bullish: sum('bullish'), bearish: sum('bearish'), other: sum('other'),
      top: rows.slice(0, TOP_TARGETS)
        .map((row) => ({ ...row, statements: statementsOf(row.key, byKey.get(row.key), TOP_STATEMENTS) })),
      earlierDay: earlier.length === 0 ? null : warsawDayOf(Math.max(...earlier)),
    }
  }
  await page.unrouteAll().catch(() => {})
  await page.route((u) => u.pathname.startsWith('/api/'), async (route) => {
    // After dispose() nothing is answered: the test that installed the mock is over.
    if (disposed) return
    const url = new URL(route.request().url())
    const p = url.pathname
    const method = route.request().method()
    if (p === '/api/auth/login') {
      const body = route.request().postDataJSON()
      // Like LoginRequest (@NotNull String): missing, null or not a scalar is a 400; a number becomes its text.
      const missing = (v) => v === undefined || v === null || typeof v === 'object'
      if (typeof body !== 'object' || body === null || Array.isArray(body) || missing(body.email) || missing(body.password)) {
        return invalid(route)
      }
      if (LOGIN === 'limited') {
        return fulfill(route, { status: 429, contentType: 'application/json', headers: { 'Retry-After': '60' },
          body: JSON.stringify({ detail: 'too_many_attempts' }) })
      }
      const email = String(body.email).trim().toLowerCase()
      // No account has an empty e-mail or an empty password, so the API refuses them in every mode but 'limited'.
      if (LOGIN === 'invalid' || email === '' || String(body.password) === '') {
        return json(route, { detail: 'invalid_credentials' }, 401)
      }
      session = account(email)
      return json(route, session)
    }
    if (p === '/api/auth/logout') {
      session = null
      return fulfill(route, { status: 204 })
    }
    if (p.startsWith('/api/auth/activation')) {
      const lookup = p === '/api/auth/activation/lookup'
      if (ACTIVATION === 'checking' && lookup) await hang()
      if (ACTIVATION === 'sending' && !lookup) await hang()
      if (ACTIVATION === 'error') return json(route, { detail: 'internal_error' }, 500)
      if (ACTIVATION === 'invalid') return json(route, { detail: 'activation_link_invalid' }, 400)
      if (lookup) return json(route, { email: 'jan.kowalski@example.com' })
      if (ACTIVATION === 'policy') return json(route, { detail: 'password_policy' }, 400)
      if (ACTIVATION === 'unavailable') return json(route, { detail: 'internal_error' }, 500)
      return fulfill(route, { status: 204 })
    }
    // Like the API (deny by default): every other route needs a session, /api/admin/ an admin's.
    if (!['/api/health', '/api/ready', '/api/deploy-safety'].includes(p)) {
      if (session === null) return json(route, { detail: 'not_authenticated' }, 401)
      if (p.startsWith('/api/admin/') && session.role !== 'admin') return json(route, { detail: 'forbidden' }, 403)
    }
    if (p === '/api/auth/me') return json(route, session)
    if (MODE === 'loading' && p.startsWith('/api/admin')) await hang()
    if (MODE === 'error' && p.startsWith('/api/admin')) return json(route, { detail: 'internal_error' }, 500)
    if (p === '/api/admin/pipeline-runs/sources') return json(route, SOURCES.map((source) => ({ source, configured: true })))
    if (p === '/api/admin/pipeline-runs/missing-days') {
      return MISSING === 'error' ? json(route, { detail: 'internal_error' }, 500) : json(route, missingDays())
    }
    if (p === '/api/admin/assessment-quality' && method === 'GET') {
      return QUALITY === 'error' ? json(route, { detail: 'internal_error' }, 500) : json(route, assessmentQuality())
    }
    if (p === '/api/admin/pipeline-runs' && method === 'GET') {
      const params = pageParams(url, 20)
      if (params === null) return invalid(route)
      const { pageNumber, size } = params
      const all = runs()
      return json(route, { items: all.slice(pageNumber * size, (pageNumber + 1) * size), page: pageNumber, size, total: all.length })
    }
    if (p === '/api/admin/pipeline-runs' && method === 'POST') {
      // Like PipelineRunController.start: the request is validated first, then the service refuses (busy, a dead
      // post, a source not configured) or queues the runs.
      const request = readStart(route.request().postDataJSON())
      if (request === null) return invalid(route)
      if (START === 'busy') return json(route, { detail: 'pipeline_busy' }, 409)
      if (START === 'not_configured' && request.postIds === undefined) return json(route, { detail: 'source_not_configured' }, 503)
      // Like PipelineRunService.queue: a run of an earlier start is still queued, so the pipeline is busy.
      if (started.some((run) => run.status === 'queued')) return json(route, { detail: 'pipeline_busy' }, 409)
      if (request.postIds !== undefined) {
        if (failed.some((post) => post.stage === 'dead' && request.postIds.includes(post.id))) {
          return json(route, { detail: 'post_dead' }, 400)
        }
        started.unshift(queuedRun('posts', { requestedPostIds: request.postIds }))
        return json(route, [started[0]], 202)
      }
      // Leftovers (failed posts, or stored ones not on hold) get a retry run before the range.
      const retry = failed.some((post) => post.stage === 'failed' || (post.stage === 'stored' && !post.onHold))
        ? queuedRun('retry') : null
      if (retry) started.unshift(retry)
      const nextDay = new Date(Date.parse(`${request.to}T00:00:00Z`) + 24 * 60 * MIN).toISOString().slice(0, 10)
      const range = queuedRun('range', { rangeFrom: wholeSecond(warsawStart(request.from)),
        rangeTo: wholeSecond(warsawStart(nextDay) - 1000), sources: request.sources.length === 0 ? SOURCES : request.sources })
      started.unshift(range)
      return json(route, retry ? [retry, range] : [range], 202)
    }
    const runPath = p.match(/^\/api\/admin\/pipeline-runs\/([^/]+)$/)
    if (runPath) {
      const id = decodeURIComponent(runPath[1])
      if (!UUID.test(id)) return invalid(route)
      const found = runs().find((r) => r.id === id)
      return found ? json(route, found) : json(route, { detail: 'not_found' }, 404)
    }
    if (p === '/api/admin/notifications') {
      if (NOTIFICATIONS === 'error') return json(route, { detail: 'internal_error' }, 500)
      const items = NOTIFICATIONS === 'none' ? [] : allNotifications().filter((n) => !deletedIds.has(n.id))
      return json(route, { unread: items.filter((n) => !n.readAt).length, items })
    }
    if (p === '/api/admin/notifications/read' && method === 'POST') {
      allNotifications().forEach((n) => readIds.add(n.id))
      return fulfill(route, { status: 204 })
    }
    const readPath = p.match(/^\/api\/admin\/notifications\/([^/]+)\/read$/)
    if (readPath) {
      const id = decodeURIComponent(readPath[1])
      if (!UUID.test(id)) return invalid(route)
      if (NOTIFICATIONS === 'none' || !allNotifications().some((n) => n.id === id)) return json(route, { detail: 'not_found' }, 404)
      readIds.add(id)
      return fulfill(route, { status: 204 })
    }
    const notificationPath = p.match(/^\/api\/admin\/notifications\/([^/]+)$/)
    if (notificationPath && method === 'DELETE') {
      const id = decodeURIComponent(notificationPath[1])
      if (!UUID.test(id)) return invalid(route)
      if (deletedIds.has(id)) return fulfill(route, { status: 204 })
      const found = NOTIFICATIONS === 'none' ? undefined : allNotifications().find((n) => n.id === id)
      if (!found) return json(route, { detail: 'not_found' }, 404)
      if (!found.readAt) return json(route, { detail: 'notification_unread' }, 409)
      if (NOTIFICATIONS === 'dismiss-error') return json(route, { detail: 'internal_error' }, 500)
      deletedIds.add(id)
      return fulfill(route, { status: 204 })
    }
    if (p === '/api/admin/posts/failed') {
      const params = pageParams(url, 50)
      if (params === null) return invalid(route)
      const { pageNumber, size } = params
      // Like the API: a stored post is on the list only while it is on hold (a restored one is not).
      const all = MODE === 'empty' ? [] : failed.filter((post) => post.stage !== 'stored' || post.onHold)
      return json(route, { items: all.slice(pageNumber * size, (pageNumber + 1) * size), page: pageNumber, size, total: all.length })
    }
    if (p === '/api/admin/posts/restore' && method === 'POST') {
      // Like posts/api/DeadPostController.java: each named post that is still dead becomes stored with no attempts.
      const ids = route.request().postDataJSON()?.postIds
      if (!Array.isArray(ids) || ids.length === 0 || ids.length > 100
        || ids.some((id) => typeof id !== 'string' || !UUID.test(id))) {
        return invalid(route)
      }
      const dead = MODE === 'empty' ? [] : failed.filter((post) => post.stage === 'dead' && ids.includes(post.id))
      // Its attempts stay, as in the API: lastAttempt is kept.
      dead.forEach((post) => Object.assign(post, { stage: 'stored', assessmentAttempts: 0 }))
      return json(route, { restored: dead.length })
    }
    if (p === '/api/freshness') {
      if (FRESHNESS === 'error') return json(route, { detail: 'internal_error' }, 500)
      return json(route, { sources: FRESHNESS_SOURCES[FRESHNESS] })
    }
    if (p === '/api/posts') {
      const params = pageParams(url, 50)
      // Like the API (PageLimits.MAX_PAGE): a page above it is a 400, never a page past the end.
      if (params === null) return invalid(route)
      const { pageNumber, size } = params
      const later = pageNumber > 0
      if (MODE === 'loading' || (MODE === 'loading-next' && later)) await hang()
      if (MODE === 'error' || (MODE === 'error-next' && later)) return json(route, { detail: 'internal_error' }, 500)
      const rawQ = url.searchParams.get('q')
      // Like the API (posts/api/TargetKey): target is at most 400 UTF-16 units, without a NUL, and its key not empty.
      const rawTarget = url.searchParams.get('target')
      // Like the API: search has q's limits (100 characters, no NUL) and at most 10 words; blank is no condition.
      const rawSearch = url.searchParams.get('search')
      // Like the API: an empty kind or direction is no condition; q loses the contract §10 white space at both ends.
      const kind = url.searchParams.get('kind') || null
      const direction = url.searchParams.get('direction') || null
      // Like the API: no scope (or an empty one) is the default.
      const scope = url.searchParams.get('scope') || 'investment'
      // Like the API: no order (or an empty one) is the default, any other value a contract value; the answer echoes it.
      const order = url.searchParams.get('order') || 'newest'
      // Like the API: an empty day is no bound; a day is yyyy-MM-dd of a year 0001–9999, and from comes before to.
      const from = url.searchParams.get('from') || null
      const to = url.searchParams.get('to') || null
      if ((kind !== null && !KINDS.includes(kind)) || (direction !== null && !DIRECTIONS.includes(direction))
        || (rawQ !== null && (rawQ.length > 100 || rawQ.includes('\0'))) || !SCOPES.includes(scope)
        || (rawTarget !== null && (rawTarget.length > 400 || rawTarget.includes('\0') || targetKey(rawTarget) === ''))
        || !POST_ORDERS.includes(order)
        || (rawSearch !== null && (rawSearch.length > 100 || rawSearch.includes('\0')
          || searchWords(rawSearch).length > MAX_SEARCH_WORDS))
        || (from !== null && !publicationDay(from)) || (to !== null && !publicationDay(to))
        || (from !== null && to !== null && from > to)) {
        return invalid(route)
      }
      const words = rawSearch === null ? [] : searchWords(rawSearch)
      const stripped = rawQ === null ? '' : stripWhitespace(rawQ)
      const q = stripped === '' ? null : stripped.toLocaleLowerCase('pl')
      const target = rawTarget === null ? null : targetKey(rawTarget)
      const all = []
      for (let n = 0; n < (MODE === 'empty' ? 0 : FEED_TOTAL); n++) all.push(feedItem(n))
      // Like the API's PostController: the days' bounds in the Warsaw calendar, [start of from, start of the day after to).
      const after = from === null ? null : warsawStart(from)
      // The day after 9999-12-31 has no yyyy-MM-dd: it is past every post, so no bound.
      const before = to === null || to === '9999-12-31' ? null
        : warsawStart(dayAfter(to))
      const published = after === null && before === null ? all : all.filter((item) => {
        const at = Date.parse(item.publishedAt)
        return (after === null || at >= after) && (before === null || at < before)
      })
      const targeted = target === null && q === null && kind === null && direction === null ? published
        : published.filter((item) => matches(item, target, q, kind, direction))
      const filtered = words.length === 0 ? targeted : targeted.filter((item) => holdsWords(item, words))
      // Like posts/PostRepository.INVESTMENT: neither the prefilter's nor not investment related.
      const investment = filtered.filter((item) => item.assessment.resultSource !== 'prefilter'
        && item.assessment.output.relevance !== 'not_investment_related')
      const scoped = scope === 'all' ? filtered : investment
      // Like posts/PostRepository: the posts are built newest first, each at its own time, so the oldest first is the
      // same posts reversed (published_at ASC, id ASC), after the filters and before the page is cut.
      const ordered = order === 'oldest' ? [...scoped].reverse() : scoped
      const items = ordered.slice(pageNumber * size, (pageNumber + 1) * size)
      return json(route, {
        items, page: pageNumber, size, total: scoped.length, scope, order,
        scopeCounts: { investment: investment.length, all: filtered.length },
      })
    }
    if (p === '/api/overview') {
      // Like the API: a bad parameter is a 400 at once, before any mode; MODE loading and error apply first, then OVERVIEW.
      const body = overview(url)
      if (body === null) return invalid(route)
      if (MODE === 'loading' || OVERVIEW === 'loading') await hang()
      if (MODE === 'error' || OVERVIEW === 'error') return json(route, { detail: 'internal_error' }, 500)
      return json(route, body)
    }
    if (p === '/api/targets' || p === '/api/targets/card') {
      // Like the API: a bad parameter is a 400 at once, before the controller (and before any mode).
      const body = p === '/api/targets' ? catalogue(url) : card(url)
      if (body === null) return invalid(route)
      if (MODE === 'loading') await hang()
      if (MODE === 'error') return json(route, { detail: 'internal_error' }, 500)
      return json(route, body)
    }
    const detail = p.match(/^\/api\/posts\/([^/]+)(\/raw)?$/)
    if (detail) {
      const raw = detail[2] !== undefined
      const id = decodeURIComponent(detail[1])
      if (!UUID.test(id)) return invalid(route)
      if (MODE === 'loading' || (MODE === 'raw-loading' && raw)) await hang()
      if (MODE === 'error' || (MODE === 'raw-error' && raw)) return json(route, { detail: 'internal_error' }, 500)
      const n = id.startsWith(uuid(4, 0).slice(0, 28)) ? Number(id.slice(28)) : NaN
      if (MODE === 'empty' || !(n < FEED_TOTAL)) return json(route, { detail: 'post_not_found' }, 404)
      return raw ? fulfill(route, { status: 200, contentType: 'application/json', body: feedRaw(n) }) : json(route, feedItem(n))
    }
    return json(route, { detail: 'not_found' }, 404)
  })
  // The session ends as when it expires on the server: the next call behind a session is a 401, a login starts anew.
  const endSession = () => {
    session = null
  }
  return { endSession, dispose, modeValues: MODE_VALUES }
}
