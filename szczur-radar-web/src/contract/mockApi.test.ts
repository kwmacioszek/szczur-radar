import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { normalizeWhitespace, WHITE_SPACE } from '../whitespace'
import { installMock, type MockApi, type MockResponse } from './mockApi'
import { FIXED_NOW, MOCK_MODE_VALUES, type MockModes } from './mockModes'
import rules from './rules.json'

// Guard of dev/mock-api.js: the mock is executed without a browser (mockApi.ts) and every route of ROUTES is compared
// with the contract files the API's integration tests pin (see src/contract/rules.test.ts for the rules registry):
//  - keys: each object of the mock has exactly the keys of some contract object on the same path,
//  - types: the JSON type of each value (null included) occurs on that path in one of the record's files,
//  - enums: the values on the paths of ENUMS belong to the set of rules.json `values`.
// A variant the mock needs and no contract file has is added to the file through the API's integration test, not
// excused here.
// Beyond the shape, the behavior table (ROWS) pins how the routes answer: the status and error code of each refusal,
// the session (its rows come from ROUTES), the ids, the page limits, the start of a run; the invariants pin facts
// about the mock's data.

type ValueSet = keyof typeof rules.values

/** A place of a record inside a body: `$` is the body, `.key` a member, `[]` every element of an array. */
type At = string

interface Ref {
  file: string
  at: At
}

interface Check {
  /** Where the checked records sit in the mock's body. */
  at: At
  /** The contract files (and where the same record sits in each) the records are compared with. */
  refs: Ref[]
  /** Paths (relative to a record) whose children are left to another check, e.g. the items of a page. */
  stop?: string[]
  /** Paths (relative to a record) that hold a value of a rules.json set. */
  enums?: Record<string, ValueSet>
}

interface Request {
  method: string
  path: string
  body?: unknown
}

interface Route {
  name: string
  /**
   * The route's request: read once (200) unless `fetch` says otherwise, and the session rows of ROWS (401 without a
   * session; 403 for a user on /api/admin/) unless the route is in PUBLIC_ROUTES.
   */
  request: Request
  /** How the bodies are read when it is more than `request` answering 200 (every page, a start's 202, …). */
  fetch?(api: MockApi): Promise<unknown[]>
  checks: Check[]
}

const contract: Record<string, unknown> = Object.fromEntries(
  Object.entries(import.meta.glob('./*.json', { eager: true, import: 'default' }))
    .map(([path, value]): [string, unknown] => [path.replace('./', ''), value])
    .filter(([file]) => file !== 'rules.json'),
)

/** Contract files without a route in ROUTES, each with the reason. A phase that gives the file a route removes it. */
const NOT_COVERED: Record<string, string> = {}

const RUN_ENUMS: Record<string, ValueSet> = {
  '$.kind': 'runKind',
  '$.status': 'runStatus',
  '$.interruptionCause': 'interruptionCause',
  '$.attentionReasons[]': 'attentionReason',
  '$.sources[]': 'source',
  '$.steps[].step': 'step',
  '$.steps[].status': 'stepStatus',
  '$.sourceResults[].source': 'source',
  '$.sourceResults[].status': 'sourceStatus',
}

const USER_ENUMS: Record<string, ValueSet> = { '$.role': 'role' }

const TARGETS = '$.assessment.output.targets[]'
const POST_ENUMS: Record<string, ValueSet> = {
  '$.source': 'source',
  '$.itemType': 'itemType',
  '$.assessment.resultSource': 'resultSource',
  '$.assessment.output.relevance': 'relevance',
  '$.assessment.output.modifiers[]': 'modifier',
  '$.assessment.output.flags[]': 'flag',
  [`${TARGETS}.kind`]: 'targetKind',
  [`${TARGETS}.anchor.document`]: 'document',
  [`${TARGETS}.anchor.field`]: 'field',
  [`${TARGETS}.stance.direction`]: 'direction',
  [`${TARGETS}.stance.assertiveness`]: 'assertiveness',
  [`${TARGETS}.reference`]: 'reference',
  '$.assessment.output.claims[].evidence.document': 'document',
  '$.assessment.output.claims[].evidence.field': 'field',
  '$.assessment.output.claims[].kind': 'claimKind',
  '$.assessment.output.claims[].attribution': 'attribution',
}

const FAILED_ENUMS: Record<string, ValueSet> = {
  '$.itemType': 'itemType',
  '$.stage': 'postStage',
  '$.lastAttempt.provider': 'provider',
  '$.lastAttempt.failureClass': 'failureClass',
  '$.lastAttempt.violations[].failureClass': 'failureClass',
}

const NOTIFICATION_ENUMS: Record<string, ValueSet> = {
  '$.kind': 'notificationKind',
  '$.run.kind': 'runKind',
  '$.run.status': 'runStatus',
  '$.run.interruptionCause': 'interruptionCause',
  '$.run.attentionReasons[]': 'attentionReason',
}

const runRefs: Ref[] = [
  { file: 'run.json', at: '$' },
  { file: 'runs-page.json', at: '$.items[]' },
]
const startedRefs: Ref[] = [...runRefs, { file: 'started-runs.json', at: '$[]' }]
const postRefs: Ref[] = [
  { file: 'post.json', at: '$' },
  { file: 'posts-page.json', at: '$.items[]' },
]
const notificationRefs: Ref[] = [
  { file: 'notifications.json', at: '$.items[]' },
  { file: 'notifications-without-run.json', at: '$.items[]' },
]

/**
 * All pages of a list route, as the SPA reads them (page by page, from 0, until the total is read); `query` is sent
 * with every page.
 */
async function pages(api: MockApi, path: string, size: number, query = ''): Promise<{ bodies: unknown[]; items: unknown[] }> {
  const bodies: unknown[] = []
  const items: unknown[] = []
  for (let page = 0; ; page++) {
    const response = await api.call('GET', `${path}?page=${page}&size=${size}${query}`)
    expect(response.status, `${path} page ${page}`).toBe(200)
    const body = response.body as { items: unknown[]; total: number }
    bodies.push(body)
    items.push(...body.items)
    if (items.length >= body.total) return { bodies, items }
  }
}

async function answered(api: MockApi, status: number, method: string, path: string, body?: unknown): Promise<unknown> {
  const response = await api.call(method, path, body)
  expect(response.status, `${method} ${path}`).toBe(status)
  return response.body
}

const ok = (api: MockApi, method: string, path: string, body?: unknown) => answered(api, 200, method, path, body)

// The mock's ids (see its header): 00000000-0000-4000-8000-<kind 4 digits><number 8 digits>.
const id = (kind: number, n: number) => `00000000-0000-4000-8000-${String(kind).padStart(4, '0')}${String(n).padStart(8, '0')}`
const RUN_1 = id(1, 1)
const NOTIFICATION_1 = id(2, 1)
/** The one notification that is read from the start. */
const NOTIFICATION_READ = id(2, 6)
const FAILED_1 = id(3, 1)
const FAILED_DEAD = id(3, 3)
const POST_0 = id(4, 0)
const POST_REDDIT = id(4, 2)
const UNKNOWN = id(9, 9)
/**
 * The investment posts of the feed published on 11.10.2026 in Warsaw (posts 78–162, without the prefilter's n % 6 === 4
 * and those not investment related, n % 16 === 7); all 85 of that day.
 */
const INVESTMENT_11_10 = 66
const ADMIN_EMAIL = 'admin@szczur-radar.pl'
const PIPELINE_RUNS = '/api/admin/pipeline-runs'
/** The Warsaw days of the feed's posts (the mock's header): 10.10 has 2, 11.10 85 and 12.10 78. */
const FEED_DAYS = ['2026-10-10', '2026-10-11', '2026-10-12'] as const
const STATEMENT_ENUMS: Record<string, ValueSet> = {
  '$.statements[].source': 'source',
  '$.statements[].itemType': 'itemType',
  '$.statements[].stances[].direction': 'direction',
}

// The days of the start rows are relative to NOW, and the behavior tests pin the clock to it (the mock's "today" is
// read when it is installed), so no midnight in Warsaw falls between the two. FIXED_NOW is the E2E tests' moment too.
const NOW = Date.parse(FIXED_NOW)
const warsawToday = () => new Intl.DateTimeFormat('sv-SE', { timeZone: 'Europe/Warsaw' }).format(NOW)
const dMinus = (n: number) => new Date(Date.parse(`${warsawToday()}T00:00:00Z`) - n * 86_400_000).toISOString().slice(0, 10)

const ROUTES: Route[] = [
  {
    name: 'GET /api/auth/me',
    request: { method: 'GET', path: '/api/auth/me' },
    checks: [{ at: '$', refs: [{ file: 'user.json', at: '$' }], enums: USER_ENUMS }],
  },
  {
    name: 'POST /api/auth/login',
    request: { method: 'POST', path: '/api/auth/login', body: { email: 'jan@example.com', password: 'x' } },
    checks: [{ at: '$', refs: [{ file: 'user.json', at: '$' }], enums: USER_ENUMS }],
  },
  {
    name: 'POST /api/auth/activation/lookup',
    request: { method: 'POST', path: '/api/auth/activation/lookup', body: { token: 'any' } },
    checks: [{ at: '$', refs: [{ file: 'activation-lookup.json', at: '$' }] }],
  },
  {
    name: 'GET /api/freshness (FRESHNESS date, apart and none)',
    request: { method: 'GET', path: '/api/freshness' },
    fetch: async (api) => [
      await ok(api, 'GET', '/api/freshness'),
      await ok(await installMock({ FRESHNESS: 'apart' }), 'GET', '/api/freshness'),
      await ok(await installMock({ FRESHNESS: 'none' }), 'GET', '/api/freshness'),
    ],
    checks: [{ at: '$', refs: [{ file: 'freshness.json', at: '$' }], enums: { '$.sources[].source': 'source' } }],
  },
  {
    name: 'GET /api/admin/pipeline-runs/sources',
    request: { method: 'GET', path: '/api/admin/pipeline-runs/sources' },
    checks: [{ at: '$[]', refs: [{ file: 'sources.json', at: '$[]' }], enums: { '$.source': 'source' } }],
  },
  {
    name: 'GET /api/admin/pipeline-runs/missing-days',
    request: { method: 'GET', path: '/api/admin/pipeline-runs/missing-days' },
    checks: [{ at: '$', refs: [{ file: 'missing-days.json', at: '$' }], enums: { '$.days[].sources[]': 'source' } }],
  },
  {
    name: 'GET /api/admin/assessment-quality (QUALITY data, few, nolang, nochannel and none)',
    request: { method: 'GET', path: '/api/admin/assessment-quality' },
    fetch: async (api) => [
      await ok(api, 'GET', '/api/admin/assessment-quality'),
      await ok(await installMock({ QUALITY: 'few' }), 'GET', '/api/admin/assessment-quality'),
      await ok(await installMock({ QUALITY: 'nolang' }), 'GET', '/api/admin/assessment-quality'),
      await ok(await installMock({ QUALITY: 'nochannel' }), 'GET', '/api/admin/assessment-quality'),
      await ok(await installMock({ QUALITY: 'none' }), 'GET', '/api/admin/assessment-quality'),
    ],
    checks: [
      {
        at: '$',
        refs: [
          { file: 'assessment-quality.json', at: '$' },
          { file: 'assessment-quality-few-attempts.json', at: '$' },
          { file: 'assessment-quality-language-unavailable.json', at: '$' },
          { file: 'assessment-quality-channel-unavailable.json', at: '$' },
        ],
        enums: {
          '$.sources[].source': 'source',
          '$.sources[].status': 'qualityStatus',
          '$.sources[].language.status': 'qualityStatus',
          '$.sources[].channel.status': 'qualityStatus',
          '$.sources[].classes[].failureClass': 'failureClass',
        },
      },
    ],
  },
  {
    name: 'GET /api/admin/pipeline-runs (every page)',
    request: { method: 'GET', path: PIPELINE_RUNS },
    fetch: async (api) => (await pages(api, '/api/admin/pipeline-runs', 20)).bodies,
    checks: [
      { at: '$', refs: [{ file: 'runs-page.json', at: '$' }], stop: ['$.items[]'] },
      { at: '$.items[]', refs: runRefs, enums: RUN_ENUMS },
    ],
  },
  {
    name: 'GET /api/admin/pipeline-runs/{id} (every run of the list)',
    request: { method: 'GET', path: `${PIPELINE_RUNS}/${RUN_1}` },
    fetch: async (api) => {
      const { items } = await pages(api, '/api/admin/pipeline-runs', 20)
      return Promise.all(
        items.map((run) => ok(api, 'GET', `/api/admin/pipeline-runs/${(run as { id: string }).id}`)),
      )
    },
    checks: [{ at: '$', refs: runRefs, enums: RUN_ENUMS }],
  },
  {
    name: 'GET /api/posts (every page of both scopes, in both orders)',
    request: { method: 'GET', path: '/api/posts' },
    fetch: async (api) => [
      ...(await pages(api, '/api/posts', 50)).bodies,
      ...(await pages(api, '/api/posts', 50, '&scope=all')).bodies,
      ...(await pages(api, '/api/posts', 50, '&scope=all&order=oldest')).bodies,
    ],
    checks: [
      {
        at: '$',
        refs: [{ file: 'posts-page.json', at: '$' }],
        stop: ['$.items[]'],
        enums: { '$.scope': 'postScope', '$.order': 'postOrder' },
      },
      { at: '$.items[]', refs: postRefs, enums: POST_ENUMS },
    ],
  },
  {
    name: 'GET /api/posts/{id} (every post of the feed, both scopes)',
    request: { method: 'GET', path: `/api/posts/${POST_0}` },
    fetch: async (api) => {
      const { items } = await pages(api, '/api/posts', 50, '&scope=all')
      return Promise.all(items.map((post) => ok(api, 'GET', `/api/posts/${(post as { id: string }).id}`)))
    },
    checks: [{ at: '$', refs: postRefs, enums: POST_ENUMS }],
  },
  {
    // The feed's posts are in the period 30d of FIXED_NOW alone (the mock's header), so the mock's clock stops there.
    name: 'GET /api/targets (every page of 30d in both scopes and both orders)',
    request: { method: 'GET', path: '/api/targets' },
    fetch: async () => {
      const api = await installMock({ now: FIXED_NOW })
      return [
        ...(await pages(api, '/api/targets', 4, '&period=30d')).bodies,
        ...(await pages(api, '/api/targets', 4, '&period=30d&scope=all&order=name')).bodies,
      ]
    },
    checks: [
      {
        at: '$',
        refs: [{ file: 'targets-page.json', at: '$' }],
        stop: ['$.items[]'],
        enums: { '$.period': 'targetPeriod', '$.order': 'targetOrder', '$.scope': 'postScope' },
      },
      { at: '$.items[]', refs: [{ file: 'targets-page.json', at: '$.items[]' }], enums: { '$.kind': 'targetKind' } },
    ],
  },
  {
    // A card with hedged and unhedged stances (cdr, pko), one post with two stances on the key (pge), the scope all, and
    // a key no post names (the empty card); in 30d of FIXED_NOW, the period that has the feed's posts.
    name: 'GET /api/targets/card (keys with one and two stances, both scopes, a key no post names)',
    request: { method: 'GET', path: '/api/targets/card?key=orlen' },
    fetch: async () => {
      const api = await installMock({ now: FIXED_NOW })
      const card = (query: string) => ok(api, 'GET', `/api/targets/card?period=30d&${query}`)
      return [
        await card('key=orlen'), await card('key=cdr'), await card('key=pko&scope=all'), await card('key=pge'),
        await card('key=%23Zzz'),
      ]
    },
    checks: [
      {
        at: '$',
        refs: [
          { file: 'target-card.json', at: '$' },
          { file: 'target-card-empty.json', at: '$' },
        ],
        enums: {
          '$.period': 'targetPeriod',
          '$.scope': 'postScope',
          '$.kind': 'targetKind',
          '$.statements[].source': 'source',
          '$.statements[].itemType': 'itemType',
          '$.statements[].stances[].direction': 'direction',
        },
      },
    ],
  },
  {
    // Every day of the feed's posts in both scopes, and a day without posts (yesterday of FIXED_NOW).
    name: 'GET /api/targets?day (each day of the feed in both scopes, and a day without posts)',
    request: { method: 'GET', path: '/api/targets?day=2026-10-12' },
    fetch: async () => {
      const api = await installMock({ now: FIXED_NOW })
      const bodies: unknown[] = []
      for (const day of [...FEED_DAYS, dMinus(1)]) {
        bodies.push(...(await pages(api, '/api/targets', 4, `&day=${day}`)).bodies)
        bodies.push(await ok(api, 'GET', `/api/targets?day=${day}&scope=all&order=name`))
      }
      return bodies
    },
    checks: [
      {
        at: '$',
        refs: [
          { file: 'targets-page-day.json', at: '$' },
          { file: 'targets-page.json', at: '$' },
        ],
        stop: ['$.items[]'],
        enums: { '$.period': 'targetPeriod', '$.order': 'targetOrder', '$.scope': 'postScope' },
      },
      {
        at: '$.items[]',
        refs: [
          { file: 'targets-page-day.json', at: '$.items[]' },
          { file: 'targets-page.json', at: '$.items[]' },
        ],
        enums: { '$.kind': 'targetKind' },
      },
    ],
  },
  {
    // A key with one stance (orlen), one post with two stances on the key (pge, 11.10, feed post 101), the scope all,
    // and a key the day's posts do not name.
    name: 'GET /api/targets/card?day (one and two stances, both scopes, a key the day does not name)',
    request: { method: 'GET', path: '/api/targets/card?key=orlen&day=2026-10-12' },
    fetch: async () => {
      const api = await installMock({ now: FIXED_NOW })
      const card = (query: string) => ok(api, 'GET', `/api/targets/card?${query}`)
      return [
        await card('key=orlen&day=2026-10-12'), await card('key=pge&day=2026-10-11'),
        await card('key=cdr&day=2026-10-11&scope=all'), await card(`key=orlen&day=${dMinus(1)}`),
      ]
    },
    checks: [
      {
        at: '$',
        refs: [
          { file: 'target-card-day.json', at: '$' },
          { file: 'target-card.json', at: '$' },
          { file: 'target-card-empty.json', at: '$' },
        ],
        enums: { '$.period': 'targetPeriod', '$.scope': 'postScope', '$.kind': 'targetKind', ...STATEMENT_ENUMS },
      },
    ],
  },
  {
    // Each day of the feed in both scopes, yesterday of FIXED_NOW (no post, an earlier day with some) and a day before
    // every post (no post, no earlier day).
    name: 'GET /api/overview (each day of the feed in both scopes, an empty day with and without an earlier one)',
    request: { method: 'GET', path: '/api/overview?day=2026-10-12' },
    fetch: async () => {
      const api = await installMock({ now: FIXED_NOW })
      const bodies: unknown[] = []
      for (const day of FEED_DAYS) {
        for (const scope of ['investment', 'all']) bodies.push(await ok(api, 'GET', `/api/overview?day=${day}&scope=${scope}`))
      }
      bodies.push(await ok(api, 'GET', '/api/overview'), await ok(api, 'GET', '/api/overview?day=2026-10-09'))
      return bodies
    },
    checks: [
      {
        at: '$',
        refs: [
          { file: 'overview.json', at: '$' },
          { file: 'overview-empty.json', at: '$' },
        ],
        stop: ['$.top[]'],
        enums: { '$.scope': 'postScope', '$.sources[].source': 'source' },
      },
      {
        at: '$.top[]',
        refs: [{ file: 'overview.json', at: '$.top[]' }],
        enums: { '$.kind': 'targetKind', ...STATEMENT_ENUMS },
      },
    ],
  },
  {
    name: 'GET /api/admin/posts/failed',
    request: { method: 'GET', path: '/api/admin/posts/failed' },
    checks: [
      { at: '$', refs: [{ file: 'failed-posts-page.json', at: '$' }], stop: ['$.items[]'] },
      { at: '$.items[]', refs: [{ file: 'failed-posts-page.json', at: '$.items[]' }], enums: FAILED_ENUMS },
    ],
  },
  {
    name: 'POST /api/admin/posts/restore',
    request: { method: 'POST', path: '/api/admin/posts/restore', body: { postIds: [FAILED_DEAD] } },
    checks: [{ at: '$', refs: [{ file: 'restore-result.json', at: '$' }] }],
  },
  {
    name: 'POST /api/admin/pipeline-runs (a range: a retry run first, then the range)',
    request: { method: 'POST', path: PIPELINE_RUNS, body: { from: dMinus(3), to: dMinus(1) } },
    fetch: async (api) => [await answered(api, 202, 'POST', '/api/admin/pipeline-runs', { from: dMinus(3), to: dMinus(1) })],
    checks: [{ at: '$[]', refs: startedRefs, enums: RUN_ENUMS }],
  },
  {
    name: 'POST /api/admin/pipeline-runs (postIds)',
    request: { method: 'POST', path: PIPELINE_RUNS, body: { postIds: [POST_0] } },
    fetch: async (api) => [await answered(api, 202, 'POST', '/api/admin/pipeline-runs', { postIds: [POST_0] })],
    checks: [{ at: '$[]', refs: startedRefs, enums: RUN_ENUMS }],
  },
  {
    name: 'GET /api/admin/pipeline-runs/{id} (every started run)',
    request: { method: 'GET', path: `${PIPELINE_RUNS}/${RUN_1}` },
    fetch: async (api) => {
      const started = (await answered(api, 202, 'POST', '/api/admin/pipeline-runs', { from: dMinus(3), to: dMinus(1) })) as {
        id: string
      }[]
      return Promise.all(started.map((run) => ok(api, 'GET', `/api/admin/pipeline-runs/${run.id}`)))
    },
    checks: [{ at: '$', refs: startedRefs, enums: RUN_ENUMS }],
  },
  {
    name: 'GET /api/admin/pipeline-runs (every page, after a start)',
    request: { method: 'GET', path: PIPELINE_RUNS },
    fetch: async (api) => {
      await answered(api, 202, 'POST', '/api/admin/pipeline-runs', { from: dMinus(3), to: dMinus(1) })
      return (await pages(api, '/api/admin/pipeline-runs', 20)).bodies
    },
    checks: [
      { at: '$', refs: [{ file: 'runs-page.json', at: '$' }], stop: ['$.items[]'] },
      { at: '$.items[]', refs: startedRefs, enums: RUN_ENUMS },
    ],
  },
  {
    name: 'GET /api/admin/notifications',
    request: { method: 'GET', path: '/api/admin/notifications' },
    checks: [
      {
        at: '$',
        refs: [
          { file: 'notifications.json', at: '$' },
          { file: 'notifications-without-run.json', at: '$' },
        ],
        stop: ['$.items[]'],
      },
      { at: '$.items[]', refs: notificationRefs, enums: NOTIFICATION_ENUMS },
    ],
  },
]

// --- walking ---------------------------------------------------------------------------------------------------

type JsonType = 'null' | 'string' | 'number' | 'boolean' | 'object' | 'array'

function typeOf(value: unknown): JsonType {
  if (value === null) return 'null'
  if (Array.isArray(value)) return 'array'
  const t = typeof value
  if (t === 'string' || t === 'number' || t === 'boolean' || t === 'object') return t
  throw new Error(`not a JSON value: ${String(value)}`)
}

/** The nodes `at` names inside `value`: `$` the value, `.key` a member, `[]` each element. */
function nodesAt(value: unknown, at: At): unknown[] {
  let nodes: unknown[] = [value]
  for (const token of at.slice(1).match(/\.[^.[]+|\[\]/g) ?? []) {
    nodes =
      token === '[]'
        ? nodes.flatMap((node) => (Array.isArray(node) ? node : []))
        : nodes.flatMap((node) =>
            typeof node === 'object' && node !== null && token.slice(1) in node
              ? [(node as Record<string, unknown>)[token.slice(1)]]
              : [],
          )
  }
  return nodes
}

interface PathInfo {
  types: Set<JsonType>
  keySets: Set<string>
  values: unknown[]
}

/** Every path under the roots (arrays folded to `[]`) with the types, key sets and values seen on it. */
function collect(roots: unknown[], stop: string[] = []): Map<string, PathInfo> {
  const paths = new Map<string, PathInfo>()
  const visit = (value: unknown, path: string) => {
    const info = paths.get(path) ?? { types: new Set<JsonType>(), keySets: new Set<string>(), values: [] }
    paths.set(path, info)
    info.types.add(typeOf(value))
    info.values.push(value)
    if (stop.includes(path)) return
    if (Array.isArray(value)) value.forEach((element) => visit(element, `${path}[]`))
    else if (typeof value === 'object' && value !== null) {
      info.keySets.add(Object.keys(value).sort().join(','))
      for (const [key, member] of Object.entries(value)) visit(member, `${path}.${key}`)
    }
  }
  roots.forEach((root) => visit(root, '$'))
  return paths
}

function referencePaths(check: Check): Map<string, PathInfo> {
  const roots = check.refs.flatMap((ref) => nodesAt(contract[ref.file], ref.at))
  return collect(roots, check.stop)
}

/** The differences between the mock's records and the contract's, as readable lines (empty = they agree). */
function compare(bodies: unknown[], check: Check): string[] {
  const problems: string[] = []
  const reference = referencePaths(check)
  const mock = collect(
    bodies.flatMap((body) => nodesAt(body, check.at)),
    check.stop,
  )
  if (mock.size === 0) return [`nothing at ${check.at} in the mock's answers`]

  for (const [path, info] of mock) {
    const known = reference.get(path)
    if (!known) {
      problems.push(`${path}: the contract has no such path`)
      continue
    }
    for (const type of info.types) {
      if (!known.types.has(type)) {
        problems.push(`${path}: the mock gives ${type}, the contract only ${[...known.types].join('|')}`)
      }
    }
    for (const keys of info.keySets) {
      if (!known.keySets.has(keys)) {
        problems.push(`${path}: the mock's keys {${keys}} are none of the contract's {${[...known.keySets].join('} {')}}`)
      }
    }
  }

  for (const [path, set] of Object.entries(check.enums ?? {})) {
    const known = reference.get(path)
    if (!known) {
      problems.push(`${path}: an enum entry of the guard names a path no contract file has`)
      continue
    }
    const allowed: readonly string[] = rules.values[set]
    for (const value of mock.get(path)?.values ?? []) {
      if (value !== null && !allowed.includes(value as string)) {
        problems.push(`${path}: "${String(value)}" is not in rules.json values.${set}`)
      }
    }
  }
  return problems
}

// --- tests -----------------------------------------------------------------------------------------------------

describe('dev/mock-api.js against the contract files', () => {
  it('has a route for every contract file (rules.json aside)', () => {
    const covered = new Set(ROUTES.flatMap((route) => route.checks.flatMap((check) => check.refs.map((ref) => ref.file))))
    const uncovered = Object.keys(contract).filter((file) => !covered.has(file) && !(file in NOT_COVERED))
    expect(uncovered, 'contract files with no route in ROUTES (add the route or a reasoned NOT_COVERED entry)').toEqual([])
    for (const file of Object.keys(NOT_COVERED)) {
      expect(file in contract, `NOT_COVERED names ${file}, which is not a contract file`).toBe(true)
      expect(covered.has(file), `${file} has a route now: drop its NOT_COVERED entry`).toBe(false)
    }
  })

  it('names in PUBLIC_ROUTES only requests of ROUTES', () => {
    const requests = new Set(ROUTES.map(({ request }) => `${request.method} ${request.path}`))
    for (const route of PUBLIC_ROUTES) expect(requests.has(route), route).toBe(true)
  })

  it('names only paths that exist in the contract files', () => {
    for (const route of ROUTES) {
      for (const check of route.checks) {
        for (const ref of check.refs) {
          expect(nodesAt(contract[ref.file], ref.at).length, `${route.name}: ${ref.file} at ${ref.at}`).toBeGreaterThan(0)
        }
      }
    }
  })

  it.each(ROUTES.map((route) => [route.name, route] as const))('%s has the contract shape', async (_name, route) => {
    const api = await installMock()
    const { method, path, body } = route.request
    const bodies = route.fetch ? await route.fetch(api) : [await ok(api, method, path, body)]
    expect(bodies.length).toBeGreaterThan(0)
    for (const check of route.checks) expect(compare(bodies, check), `${check.at}`).toEqual([])
  })
})

// --- behavior --------------------------------------------------------------------------------------------------

type Constants = MockModes

interface Row {
  name: string
  constants?: Constants
  method: string
  path: string
  body?: unknown
  status: number
  /** The error code of a refusal (`{"detail": code}`). */
  detail?: string
  /** Calls made first on the same installation, each with the status it answers. */
  given?: (Request & { status: number })[]
}

/** The routes of ROUTES that need no session, like AuthorizationCompletenessIT.PUBLIC_ROUTES (`METHOD path`). */
const PUBLIC_ROUTES = new Set(['POST /api/auth/login', 'POST /api/auth/activation/lookup'])

/** Routes of the mock whose answer is no contract record (raw text, a 204), so ROUTES has no shape for them. */
const ROUTES_WITHOUT_SHAPE: Request[] = [
  { method: 'GET', path: `/api/posts/${POST_0}/raw` },
  { method: 'POST', path: '/api/admin/notifications/read' },
  { method: 'POST', path: `/api/admin/notifications/${NOTIFICATION_1}/read` },
  { method: 'DELETE', path: `/api/admin/notifications/${NOTIFICATION_READ}` },
]

/** The routes behind a session: every request of ROUTES (once per method and path) but the public ones. */
const SESSION_ROUTES: Request[] = [...ROUTES.map((route) => route.request), ...ROUTES_WITHOUT_SHAPE]
  .filter((request, i, all) => all.findIndex((other) => other.method === request.method && other.path === request.path) === i)
  .filter((request) => !PUBLIC_ROUTES.has(`${request.method} ${request.path}`))
const needsAdmin = (request: Request) => request.path.startsWith('/api/admin/')

const manyIds = (n: number) => Array.from({ length: n }, (_, i) => id(4, i))
const START_REFUSALS: [string, unknown][] = [
  ['from after to', { from: dMinus(1), to: dMinus(2) }],
  ['to after today', { from: dMinus(1), to: dMinus(-1) }],
  ['a range of 8 days', { from: dMinus(7), to: dMinus(0) }],
  ['no from', { to: dMinus(1) }],
  ['no to', { from: dMinus(1) }],
  ['an empty request', {}],
  ['a request that is no object', null],
  ['a day that is no date', { from: '2026-13-40', to: dMinus(1) }],
  ['a range with postIds', { from: dMinus(2), to: dMinus(1), postIds: [POST_0] }],
  ['sources with postIds', { sources: ['wykop'], postIds: [POST_0] }],
  ['no postIds', { postIds: [] }],
  ['101 postIds', { postIds: manyIds(101) }],
  ['a null postId', { postIds: [POST_0, null] }],
  ['a postId that is no UUID', { postIds: ['p3'] }],
  ['an unknown source', { from: dMinus(2), to: dMinus(1), sources: ['nope'] }],
  ['a null source', { from: dMinus(2), to: dMinus(1), sources: [null] }],
]

const ROWS: Row[] = [
  // the session
  ...SESSION_ROUTES.map(({ method, path, body }): Row => ({
    name: `anonymous: ${method} ${path}`, constants: { AUTH: 'anonymous' }, method, path, body, status: 401,
    detail: 'not_authenticated',
  })),
  ...SESSION_ROUTES.filter(needsAdmin).map(({ method, path, body }): Row => ({
    name: `user: ${method} ${path}`, constants: { AUTH: 'user' }, method, path, body, status: 403, detail: 'forbidden',
  })),
  ...SESSION_ROUTES.filter((request) => !needsAdmin(request)).map(({ method, path, body }): Row => ({
    name: `user: ${method} ${path} answers`, constants: { AUTH: 'user' }, method, path, body, status: 200,
  })),
  { name: 'login: ok', constants: { LOGIN: 'ok' }, method: 'POST', path: '/api/auth/login', body: { email: ADMIN_EMAIL, password: 'x' }, status: 200 },
  { name: 'login: invalid', constants: { LOGIN: 'invalid' }, method: 'POST', path: '/api/auth/login', body: { email: 'a@b.pl', password: 'x' }, status: 401, detail: 'invalid_credentials' },
  { name: 'login: limited', constants: { LOGIN: 'limited' }, method: 'POST', path: '/api/auth/login', body: { email: 'a@b.pl', password: 'x' }, status: 429, detail: 'too_many_attempts' },
  // Like auth/LoginRequest.java (@NotNull, no @NotBlank): only a missing, null or non-scalar field is a 400.
  ...[
    ['no body', undefined],
    ['no password', { email: 'a@b.pl' }],
    ['no e-mail', { password: 'x' }],
    ['a null e-mail', { email: null, password: 'x' }],
    ['a null password', { email: 'a@b.pl', password: null }],
    ['an object as e-mail', { email: { address: 'a@b.pl' }, password: 'x' }],
    ['an array as password', { email: 'a@b.pl', password: ['x'] }],
  ].map(([what, body]): Row => ({
    name: `login: ${String(what)} is a bad request`, method: 'POST', path: '/api/auth/login', body, status: 400, detail: 'invalid_request',
  })),
  // An empty field reaches the credentials check and matches no account: 401 even in LOGIN 'ok'.
  ...[
    ['an empty e-mail', { email: '', password: 'x' }],
    ['an empty password', { email: 'a@b.pl', password: '' }],
  ].flatMap(([what, body]): Row[] => [
    { name: `login: ${String(what)} is refused as bad credentials`, constants: { LOGIN: 'invalid' }, method: 'POST', path: '/api/auth/login', body, status: 401, detail: 'invalid_credentials' },
    { name: `login: ${String(what)} matches no account`, constants: { LOGIN: 'ok' }, method: 'POST', path: '/api/auth/login', body, status: 401, detail: 'invalid_credentials' },
  ]),
  // A number is read as its text (Jackson), so it is a password like any other.
  { name: 'login: a number as password is refused as bad credentials', constants: { LOGIN: 'invalid' }, method: 'POST', path: '/api/auth/login', body: { email: 'a@b.pl', password: 1 }, status: 401, detail: 'invalid_credentials' },
  { name: 'login: a number as password is no bad request', constants: { LOGIN: 'ok' }, method: 'POST', path: '/api/auth/login', body: { email: 'a@b.pl', password: 1 }, status: 200 },
  { name: 'logout answers 204', method: 'POST', path: '/api/auth/logout', status: 204 },
  { name: 'logout answers 204 without a session', constants: { AUTH: 'anonymous' }, method: 'POST', path: '/api/auth/logout', status: 204 },
  { name: 'activation needs no session', constants: { AUTH: 'anonymous' }, method: 'POST', path: '/api/auth/activation/lookup', body: { token: 'any' }, status: 200 },
  { name: 'activation: the link works in ACTIVATION unavailable', constants: { AUTH: 'anonymous', ACTIVATION: 'unavailable' }, method: 'POST', path: '/api/auth/activation/lookup', body: { token: 'any' }, status: 200 },
  { name: 'activation: setting the password fails in ACTIVATION unavailable', constants: { AUTH: 'anonymous', ACTIVATION: 'unavailable' }, method: 'POST', path: '/api/auth/activation', body: { token: 'any', password: 'a long enough password' }, status: 500, detail: 'internal_error' },

  // the ids
  { name: 'a run id that is no UUID', method: 'GET', path: `${PIPELINE_RUNS}/r-running`, status: 400, detail: 'invalid_request' },
  { name: 'an unknown run', method: 'GET', path: `${PIPELINE_RUNS}/${UNKNOWN}`, status: 404, detail: 'not_found' },
  { name: 'a post id that is no UUID', method: 'GET', path: '/api/posts/feed-5', status: 400, detail: 'invalid_request' },
  { name: 'the raw data of a post id that is no UUID', method: 'GET', path: '/api/posts/feed-5/raw', status: 400, detail: 'invalid_request' },
  { name: 'an unknown post', method: 'GET', path: `/api/posts/${UNKNOWN}`, status: 404, detail: 'post_not_found' },
  { name: 'the raw data of an unknown post', method: 'GET', path: `/api/posts/${UNKNOWN}/raw`, status: 404, detail: 'post_not_found' },
  { name: 'a notification id that is no UUID', method: 'POST', path: '/api/admin/notifications/n-skipped/read', status: 400, detail: 'invalid_request' },
  { name: 'an unknown notification', method: 'POST', path: `/api/admin/notifications/${UNKNOWN}/read`, status: 404, detail: 'not_found' },
  { name: 'a known notification is read', method: 'POST', path: `/api/admin/notifications/${NOTIFICATION_1}/read`, status: 204 },
  { name: 'dismissing a notification id that is no UUID', method: 'DELETE', path: '/api/admin/notifications/n-skipped', status: 400, detail: 'invalid_request' },
  { name: 'dismissing "read", which is no id', method: 'DELETE', path: '/api/admin/notifications/read', status: 400, detail: 'invalid_request' },
  { name: 'dismissing an unknown notification', method: 'DELETE', path: `/api/admin/notifications/${UNKNOWN}`, status: 404, detail: 'not_found' },
  { name: 'dismissing in NOTIFICATIONS none', constants: { NOTIFICATIONS: 'none' }, method: 'DELETE', path: `/api/admin/notifications/${NOTIFICATION_READ}`, status: 404, detail: 'not_found' },
  { name: 'dismissing an unread notification', method: 'DELETE', path: `/api/admin/notifications/${NOTIFICATION_1}`, status: 409, detail: 'notification_unread' },
  { name: 'dismissing in NOTIFICATIONS dismiss-error', constants: { NOTIFICATIONS: 'dismiss-error' }, method: 'DELETE', path: `/api/admin/notifications/${NOTIFICATION_READ}`, status: 500, detail: 'internal_error' },
  { name: 'dismissing a read notification', method: 'DELETE', path: `/api/admin/notifications/${NOTIFICATION_READ}`, status: 204 },
  { name: 'dismissing a dismissed notification', given: [{ method: 'DELETE', path: `/api/admin/notifications/${NOTIFICATION_READ}`, status: 204 }], method: 'DELETE', path: `/api/admin/notifications/${NOTIFICATION_READ}`, status: 204 },
  { name: 'reading a dismissed notification', given: [{ method: 'DELETE', path: `/api/admin/notifications/${NOTIFICATION_READ}`, status: 204 }], method: 'POST', path: `/api/admin/notifications/${NOTIFICATION_READ}/read`, status: 204 },

  // the page limits of the four lists
  ...['/api/posts', PIPELINE_RUNS, '/api/admin/posts/failed', '/api/targets'].flatMap((path) => [
    ...[
      'page=-1', `page=${rules.limits.pageMax + 1}`, 'page=1.5', 'page=abc', 'size=0', `size=${rules.limits.pageMaxSize + 1}`,
      `size=${rules.limits.pageMaxSize * 5}`, 'size=-1', 'size=x',
    ].map(
      (query): Row => ({
        name: `${path}?${query} is a bad request`, method: 'GET', path: `${path}?${query}`, status: 400,
        detail: 'invalid_request',
      }),
    ),
    ...['page=0', `page=${rules.limits.pageMax}`, 'size=1', `size=${rules.limits.pageMaxSize}`, 'page=1&size=2'].map(
      (query): Row => ({
        name: `${path}?${query} is allowed`, method: 'GET', path: `${path}?${query}`, status: 200,
      }),
    ),
  ]),

  // starting a run
  { name: 'start: a range', method: 'POST', path: PIPELINE_RUNS, body: { from: dMinus(3), to: dMinus(1) }, status: 202 },
  { name: 'start: a range of today', method: 'POST', path: PIPELINE_RUNS, body: { from: dMinus(0), to: dMinus(0) }, status: 202 },
  { name: 'start: a range of 7 days', method: 'POST', path: PIPELINE_RUNS, body: { from: dMinus(6), to: dMinus(0) }, status: 202 },
  { name: 'start: a range of one source', method: 'POST', path: PIPELINE_RUNS, body: { from: dMinus(2), to: dMinus(1), sources: ['reddit'] }, status: 202 },
  { name: 'start: posts', method: 'POST', path: PIPELINE_RUNS, body: { postIds: [POST_0, FAILED_1] }, status: 202 },
  { name: 'start: 100 posts', method: 'POST', path: PIPELINE_RUNS, body: { postIds: manyIds(100) }, status: 202 },
  { name: 'start: a dead post', method: 'POST', path: PIPELINE_RUNS, body: { postIds: [POST_0, FAILED_DEAD] }, status: 400, detail: 'post_dead' },
  ...START_REFUSALS.map(([what, body]): Row => ({
    name: `start: ${what}`, method: 'POST', path: PIPELINE_RUNS, body, status: 400, detail: 'invalid_request',
  })),
  { name: 'start: busy', constants: { START: 'busy' }, method: 'POST', path: PIPELINE_RUNS, body: { from: dMinus(3), to: dMinus(1) }, status: 409, detail: 'pipeline_busy' },
  { name: 'start: busy, posts', constants: { START: 'busy' }, method: 'POST', path: PIPELINE_RUNS, body: { postIds: [POST_0] }, status: 409, detail: 'pipeline_busy' },
  { name: 'start: busy outranked by a bad request', constants: { START: 'busy' }, method: 'POST', path: PIPELINE_RUNS, body: {}, status: 400, detail: 'invalid_request' },
  { name: 'start: busy, a dead post', constants: { START: 'busy' }, method: 'POST', path: PIPELINE_RUNS, body: { postIds: [FAILED_DEAD] }, status: 409, detail: 'pipeline_busy' },
  { name: 'start: source not configured', constants: { START: 'not_configured' }, method: 'POST', path: PIPELINE_RUNS, body: { from: dMinus(3), to: dMinus(1) }, status: 503, detail: 'source_not_configured' },
  { name: 'start: posts need no source', constants: { START: 'not_configured' }, method: 'POST', path: PIPELINE_RUNS, body: { postIds: [POST_0] }, status: 202 },
  // The first start is accepted (the mock pretends no run is active); a second one finds its runs queued, like the API.
  { name: 'start: a second range while the first is queued', given: [{ method: 'POST', path: PIPELINE_RUNS, body: { from: dMinus(3), to: dMinus(1) }, status: 202 }], method: 'POST', path: PIPELINE_RUNS, body: { from: dMinus(2), to: dMinus(1) }, status: 409, detail: 'pipeline_busy' },
  { name: 'start: posts while a range is queued', given: [{ method: 'POST', path: PIPELINE_RUNS, body: { from: dMinus(3), to: dMinus(1) }, status: 202 }], method: 'POST', path: PIPELINE_RUNS, body: { postIds: [POST_0] }, status: 409, detail: 'pipeline_busy' },
  { name: 'start: a second posts run while the first is queued', given: [{ method: 'POST', path: PIPELINE_RUNS, body: { postIds: [POST_0] }, status: 202 }], method: 'POST', path: PIPELINE_RUNS, body: { postIds: [FAILED_1] }, status: 409, detail: 'pipeline_busy' },
  { name: 'start: busy outranked by a bad request after a start', given: [{ method: 'POST', path: PIPELINE_RUNS, body: { postIds: [POST_0] }, status: 202 }], method: 'POST', path: PIPELINE_RUNS, body: {}, status: 400, detail: 'invalid_request' },

  // restoring dead posts
  { name: 'restore: a dead post', method: 'POST', path: '/api/admin/posts/restore', body: { postIds: [FAILED_DEAD] }, status: 200 },
  { name: 'restore: an id that is no UUID', method: 'POST', path: '/api/admin/posts/restore', body: { postIds: ['p3'] }, status: 400, detail: 'invalid_request' },
  { name: 'restore: a number as an id', method: 'POST', path: '/api/admin/posts/restore', body: { postIds: [3] }, status: 400, detail: 'invalid_request' },
  { name: 'restore: no ids', method: 'POST', path: '/api/admin/posts/restore', body: { postIds: [] }, status: 400, detail: 'invalid_request' },
  { name: 'restore: no body', method: 'POST', path: '/api/admin/posts/restore', status: 400, detail: 'invalid_request' },
  { name: 'restore: a null id', method: 'POST', path: '/api/admin/posts/restore', body: { postIds: [null] }, status: 400, detail: 'invalid_request' },
  { name: 'restore: 101 ids', method: 'POST', path: '/api/admin/posts/restore', body: { postIds: manyIds(101) }, status: 400, detail: 'invalid_request' },

  // a page past the end of the feed stays a 200 (the API's), the filter keeps its 400
  { name: 'the feed past its end', method: 'GET', path: '/api/posts?page=9', status: 200 },
  { name: 'the feed with an unknown kind', method: 'GET', path: '/api/posts?kind=nope', status: 400, detail: 'invalid_request' },
  // the scope: the contract values or nothing (posts/PostScope through ContractValueBinding)
  { name: 'the feed in the scope investment', method: 'GET', path: '/api/posts?scope=investment', status: 200 },
  { name: 'the feed in the scope all', method: 'GET', path: '/api/posts?scope=all', status: 200 },
  { name: 'the feed with an empty scope', method: 'GET', path: '/api/posts?scope=', status: 200 },
  { name: 'the feed with an unknown scope', method: 'GET', path: '/api/posts?scope=zzz', status: 400, detail: 'invalid_request' },
  { name: 'the feed with a scope\'s constant name', method: 'GET', path: '/api/posts?scope=ALL', status: 400, detail: 'invalid_request' },
  // the order (FR-008): the contract values or nothing (posts/PostOrder through ContractValueBinding); an empty one is
  // the default, as Spring's defaultValue takes it
  ...['order=oldest', 'order=newest', 'order='].map((query): Row => ({
    name: `the feed with ${query} is allowed`, method: 'GET', path: `/api/posts?${query}`, status: 200,
  })),
  ...['order=OLDEST', 'order=zzz'].map((query): Row => ({
    name: `the feed with ${query} is a bad request`, method: 'GET', path: `/api/posts?${query}`,
    status: 400, detail: 'invalid_request',
  })),
  // the days of publication (FR-035): yyyy-MM-dd of a real day, from not after to, like PostController
  { name: 'the feed from a day', method: 'GET', path: '/api/posts?from=2026-10-11', status: 200 },
  { name: 'the feed from a day that is none', method: 'GET', path: '/api/posts?from=2026-13-01', status: 400, detail: 'invalid_request' },
  { name: 'the feed with from after to', method: 'GET', path: '/api/posts?from=2026-10-12&to=2026-10-11', status: 400, detail: 'invalid_request' },

  // the search (FR-036): at most limits.feedSearchMaxWords words and feedQueryMaxLength characters, no NUL, like PostController
  ...['search=zabka', 'search=', 'search=%20%C2%A0%20', 'search=zabka%20orlen', 'search=zabka&q=orlen',
    `search=${Array.from({ length: rules.limits.feedSearchMaxWords }, (_, i) => `w${i}`).join('+')}`,
    `search=${'a'.repeat(rules.limits.feedQueryMaxLength)}`].map((query): Row => ({
    name: `the feed with ${query.slice(0, 20)} is allowed`, method: 'GET', path: `/api/posts?${query}`, status: 200,
  })),
  ...['search=a%00b',
    `search=${Array.from({ length: rules.limits.feedSearchMaxWords + 1 }, (_, i) => `w${i}`).join('+')}`,
    `search=${'a'.repeat(rules.limits.feedQueryMaxLength + 1)}`].map((query): Row => ({
    name: `the feed with ${query.slice(0, 20)} is a bad request`, method: 'GET', path: `/api/posts?${query}`,
    status: 400, detail: 'invalid_request',
  })),

  // a target's key (posts/api/TargetKey): at most limits.targetKeyMaxLength UTF-16 units, no NUL, its key not empty
  ...['target=orlen', 'target=%23ORLEN', 'target=zzz', `target=${'a'.repeat(rules.limits.targetKeyMaxLength)}`,
    'target=orlen&q=orl&direction=bullish'].map((query): Row => ({
    name: `the feed with ${query.slice(0, 24)} is allowed`, method: 'GET', path: `/api/posts?${query}`, status: 200,
  })),
  ...['target=', 'target=%20', 'target=%23', 'target=%23%20%23', 'target=or%00len',
    `target=${'a'.repeat(rules.limits.targetKeyMaxLength + 1)}`].map((query): Row => ({
    name: `the feed with ${query.slice(0, 24)} is a bad request`, method: 'GET', path: `/api/posts?${query}`,
    status: 400, detail: 'invalid_request',
  })),

  // the catalogue's parameters: contract values or nothing (posts/TargetPeriod, TargetOrder and PostScope through
  // ContractValueBinding), q as the feed's
  ...['period=yesterday', 'period=7d', 'period=30d', 'period=', 'order=posts', 'order=name', 'order=', 'scope=all',
    'scope=', `q=${'a'.repeat(rules.limits.feedQueryMaxLength)}`, 'q=%23', 'q=%20'].map((query): Row => ({
    name: `the catalogue with ${query.slice(0, 20)} is allowed`, method: 'GET', path: `/api/targets?${query}`, status: 200,
  })),
  ...['period=today', 'period=7D', 'period=LAST_7_DAYS', 'period=1d', 'order=BULLISH', 'order=POSTS', 'order=bullish',
    'scope=zzz', 'scope=ALL', 'q=a%00b', `q=${'a'.repeat(rules.limits.feedQueryMaxLength + 1)}`].map((query): Row => ({
    name: `the catalogue with ${query.slice(0, 20)} is a bad request`, method: 'GET', path: `/api/targets?${query}`,
    status: 400, detail: 'invalid_request',
  })),
  // the card's parameters: the key is required and, once normalized as a key, not empty and at most 100 characters;
  // period and scope as the catalogue's (posts/api/TargetController.card)
  ...['key=orlen', 'key=%23ORLEN', 'key=%23%20orlen', 'key=usd%2Fpln', 'key=zzz', `key=${'a'.repeat(rules.limits.targetKeyMaxLength)}`,
    'key=orlen&period=yesterday', 'key=orlen&period=7d', 'key=orlen&period=30d', 'key=orlen&period=', 'key=orlen&scope=all',
    'key=orlen&scope='].map((query): Row => ({
    name: `the card with ${query.slice(0, 24)} is allowed`, method: 'GET', path: `/api/targets/card?${query}`, status: 200,
  })),
  ...['', 'period=7d', 'key=', 'key=%20', 'key=%23', 'key=%23%20%23', `key=${'a'.repeat(rules.limits.targetKeyMaxLength + 1)}`,
    'key=orlen&period=today', 'key=orlen&period=7D', 'key=orlen&period=LAST_7_DAYS', 'key=orlen&scope=zzz',
    'key=orlen&scope=ALL'].map((query): Row => ({
    name: `the card with ${query.slice(0, 24) || 'no query'} is a bad request`, method: 'GET',
    path: `/api/targets/card?${query}`, status: 400, detail: 'invalid_request',
  })),
  // one day instead of a period (S-59): a day of publication (posts/api/PublicationDay), never with a period
  ...['day=2026-10-12', 'day=', 'period=&day=2026-10-12', 'day=0001-01-01', 'day=9999-12-31', 'day=2026-10-12&order=name'].flatMap((query): Row[] => [
    { name: `the catalogue with ${query} is allowed`, method: 'GET', path: `/api/targets?${query}`, status: 200 },
    { name: `the card with ${query} is allowed`, method: 'GET', path: `/api/targets/card?key=orlen&${query}`, status: 200 },
  ]),
  ...['period=7d&day=2026-10-12', 'period=yesterday&day=2026-10-19', 'day=2026-13-01', 'day=2026-02-30', 'day=2026-10-1',
    'day=12.10.2026', 'day=0000-10-12', 'day=10000-01-01', 'day=2026-10-12Z', 'day=2026-10-12T00:00'].flatMap((query): Row[] => [
    { name: `the catalogue with ${query} is a bad request`, method: 'GET', path: `/api/targets?${query}`, status: 400, detail: 'invalid_request' },
    { name: `the card with ${query} is a bad request`, method: 'GET', path: `/api/targets/card?key=orlen&${query}`, status: 400, detail: 'invalid_request' },
  ]),

  // the day's overview: a day of publication (yesterday when absent or empty) and a scope as the feed's
  ...['', 'day=2026-10-12', 'day=', 'day=0001-01-01', 'day=9999-12-31', 'day=2026-10-12&scope=all', 'scope=', 'scope=investment'].map((query): Row => ({
    name: `the overview with ${query || 'no query'} is allowed`, method: 'GET', path: `/api/overview?${query}`, status: 200,
  })),
  ...['day=2026-13-01', 'day=2026-02-30', 'day=2026-10-1', 'day=0000-10-12', 'day=10000-01-01', 'day=2026-10-12Z',
    'scope=zzz', 'scope=ALL'].map((query): Row => ({
    name: `the overview with ${query} is a bad request`, method: 'GET', path: `/api/overview?${query}`, status: 400,
    detail: 'invalid_request',
  })),
  { name: 'the overview: a bad request outranks OVERVIEW error', constants: { OVERVIEW: 'error' }, method: 'GET', path: '/api/overview?day=2026-13-01', status: 400, detail: 'invalid_request' },
  { name: 'the overview: a bad request outranks MODE error', constants: { MODE: 'error' }, method: 'GET', path: '/api/overview?scope=zzz', status: 400, detail: 'invalid_request' },
  { name: 'the card: a bad request outranks MODE error', constants: { MODE: 'error' }, method: 'GET', path: '/api/targets/card?key=orlen&period=today', status: 400, detail: 'invalid_request' },
  { name: 'the catalogue: a bad request outranks MODE error', constants: { MODE: 'error' }, method: 'GET', path: '/api/targets?period=today', status: 400, detail: 'invalid_request' },

  // a mode's error answer is the API's unexpected error
  { name: 'the catalogue: MODE error', constants: { MODE: 'error' }, method: 'GET', path: '/api/targets', status: 500, detail: 'internal_error' },
  { name: 'the card: MODE error', constants: { MODE: 'error' }, method: 'GET', path: '/api/targets/card?key=orlen', status: 500, detail: 'internal_error' },
  { name: 'the overview: OVERVIEW error', constants: { OVERVIEW: 'error' }, method: 'GET', path: '/api/overview', status: 500, detail: 'internal_error' },
  { name: 'the overview: MODE error', constants: { MODE: 'error' }, method: 'GET', path: '/api/overview', status: 500, detail: 'internal_error' },
  // OVERVIEW is the overview's alone: the catalogue and the card of its day answer.
  { name: 'the catalogue of a day in OVERVIEW error answers', constants: { OVERVIEW: 'error' }, method: 'GET', path: '/api/targets?day=2026-10-12', status: 200 },
  { name: 'the card of a day in OVERVIEW error answers', constants: { OVERVIEW: 'error' }, method: 'GET', path: '/api/targets/card?key=orlen&day=2026-10-12', status: 200 },
  { name: 'freshness: error', constants: { FRESHNESS: 'error' }, method: 'GET', path: '/api/freshness', status: 500, detail: 'internal_error' },
  { name: 'quality: error', constants: { QUALITY: 'error' }, method: 'GET', path: '/api/admin/assessment-quality', status: 500, detail: 'internal_error' },
]

describe('dev/mock-api.js behaves like the API', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(NOW)
  })
  afterEach(() => {
    vi.useRealTimers()
  })

  it.each(ROWS.map((row) => [row.name, row] as const))(
    '%s',
    async (_name, row) => {
      const api = await installMock(row.constants)
      for (const given of row.given ?? []) await answered(api, given.status, given.method, given.path, given.body)
      const response = await api.call(row.method, row.path, row.body)
      expect(response.status).toBe(row.status)
      if (row.detail !== undefined) expect(response.body).toEqual({ detail: row.detail })
      if (row.status === 429) expect(response.headers['Retry-After']).toMatch(/^\d+$/)
    },
  )

  it('logs in as the account of the e-mail, and /me answers it', async () => {
    const api = await installMock({ AUTH: 'anonymous' })
    expect((await api.call('GET', '/api/auth/me')).status).toBe(401)
    const user = await api.call('POST', '/api/auth/login', { email: 'jan@example.com', password: 'x' })
    expect(user.body).toMatchObject({ email: 'jan@example.com', role: 'user' })
    expect((await api.call('GET', '/api/auth/me')).body).toEqual(user.body)
    expect((await api.call('GET', '/api/admin/notifications')).status).toBe(403)
    const admin = await api.call('POST', '/api/auth/login', { email: ADMIN_EMAIL, password: 'x' })
    expect(admin.body).toMatchObject({ email: ADMIN_EMAIL, role: 'admin' })
    expect((await api.call('GET', '/api/admin/notifications')).status).toBe(200)
  })

  it('a refused login leaves the session as it was', async () => {
    const api = await installMock({ AUTH: 'anonymous', LOGIN: 'invalid' })
    await api.call('POST', '/api/auth/login', { email: ADMIN_EMAIL, password: 'x' })
    expect((await api.call('GET', '/api/auth/me')).status).toBe(401)
  })

  it('a logout ends the session', async () => {
    const api = await installMock()
    expect((await api.call('GET', '/api/auth/me')).status).toBe(200)
    expect((await api.call('POST', '/api/auth/logout')).status).toBe(204)
    const me = await api.call('GET', '/api/auth/me')
    expect(me.status).toBe(401)
    expect(me.body).toEqual({ detail: 'not_authenticated' })
  })

  it('the user\'s /me says role user', async () => {
    const api = await installMock({ AUTH: 'user' })
    expect((await api.call('GET', '/api/auth/me')).body).toMatchObject({ role: 'user' })
  })

  it('the lists answer the page and size asked for, and the defaults of the API', async () => {
    const api = await installMock()
    const defaults: [string, number][] = [
      [PIPELINE_RUNS, 20],
      ['/api/posts', 50],
      ['/api/admin/posts/failed', 50],
      ['/api/targets', 50],
    ]
    for (const [path, size] of defaults) {
      expect(await ok(api, 'GET', path), path).toMatchObject({ page: 0, size })
      expect(await ok(api, 'GET', `${path}?page=1&size=2`), path).toMatchObject({ page: 1, size: 2 })
    }
    const second = (await ok(api, 'GET', '/api/admin/posts/failed?page=1&size=1')) as { items: { id: string }[]; total: number }
    expect(second.items.map((item) => item.id)).toEqual([id(3, 2)])
    expect(second.total).toBe(4)
    const past = (await ok(api, 'GET', '/api/admin/posts/failed?page=3&size=2')) as { items: unknown[] }
    expect(past.items).toEqual([])
  })

  it('the feed is the investment posts by default, every post in the scope all, and counts both', async () => {
    const api = await installMock()
    type FeedPage = {
      items: { id: string; assessment: { resultSource: string; output: { relevance: string } } }[]
      total: number
      scope: string
      scopeCounts: { investment: number; all: number }
    }
    const counts = { investment: 128, all: 165 }
    const byDefault = (await ok(api, 'GET', '/api/posts')) as FeedPage
    expect(byDefault).toMatchObject({ scope: 'investment', total: 128, scopeCounts: counts })
    expect(await ok(api, 'GET', '/api/posts?scope=investment')).toEqual(byDefault)
    const all = (await ok(api, 'GET', '/api/posts?scope=all')) as FeedPage
    expect(all).toMatchObject({ scope: 'all', total: 165, scopeCounts: counts })
    // The first page of all has both hidden kinds, the default scope's pages neither.
    const hidden = (item: FeedPage['items'][number]) =>
      item.assessment.resultSource === 'prefilter' || item.assessment.output.relevance === 'not_investment_related'
    expect(all.items.some((item) => item.assessment.resultSource === 'prefilter')).toBe(true)
    expect(all.items.some((item) => item.assessment.output.relevance === 'not_investment_related')).toBe(true)
    const investment = (await pages(api, '/api/posts', 50)).items as FeedPage['items']
    expect(investment).toHaveLength(128)
    expect(investment.filter(hidden)).toEqual([])
    const every = (await pages(api, '/api/posts', 50, '&scope=all')).items as FeedPage['items']
    expect(every.filter(hidden)).toHaveLength(37)
    expect(every.filter((item) => item.assessment.output.relevance === 'not_investment_related')).toHaveLength(10)
    // A hidden post opens by its link.
    const greeting = every.find((item) => item.assessment.output.relevance === 'not_investment_related')!
    expect(await ok(api, 'GET', `/api/posts/${greeting.id}`)).toEqual(greeting)
  })

  describe('the search of the feed (FR-036)', () => {
    type SearchPage = {
      items: { id: string; title: string | null; body: string | null }[]
      total: number
      scopeCounts: { investment: number; all: number }
    }
    const search = async (api: MockApi, query: string) => (await ok(api, 'GET', `/api/posts?${query}`)) as SearchPage

    it('finds a word with a Polish letter without it, in any case', async () => {
      const api = await installMock()
      const found = await search(api, 'search=zabka')
      expect(found.items.map((item) => item.id)).toEqual([id(4, 150)])
      expect(found).toMatchObject({ total: 1, scopeCounts: { investment: 1, all: 1 } })
      expect((await search(api, 'search=ZABKA')).items).toEqual(found.items)
      expect((await search(api, 'search=%C5%BBabka')).items).toEqual(found.items)
      // A fragment of a word is found as well, with the letter or without it.
      expect((await search(api, 'search=%C5%BCabk')).items).toEqual(found.items)
    })

    it('needs every word, in the title or the body, in any order, and a fragment of a word is enough', async () => {
      const api = await installMock()
      // Post 5's title holds "Orlen", its body "Zarząd" (the title and the body joined by a space).
      const both = await search(api, 'search=orlen+zarzad&scope=all')
      expect(both.items.length).toBeGreaterThan(0)
      expect((await search(api, 'search=zarzad+orlen&scope=all')).items).toEqual(both.items)
      expect((await search(api, 'search=orle+zarz&scope=all')).items).toEqual(both.items)
      expect((await search(api, 'search=orlen+zabka&scope=all')).total).toBe(0)
      // White space of §10 between the words, and at the ends, is no word.
      expect((await search(api, 'search=%C2%A0orlen%C2%A0%0A%20zarzad%20&scope=all')).items).toEqual(both.items)
    })

    it('keeps both scopes\' counts after the search, which differ with the search alone', async () => {
      const api = await installMock()
      // The 10 greetings (not investment related) are the only posts with "dzień dobry".
      for (const scope of ['investment', 'all']) {
        expect(await search(api, `search=dzien+dobry&scope=${scope}`)).toMatchObject({
          total: scope === 'all' ? 10 : 0, scopeCounts: { investment: 0, all: 10 },
        })
      }
      const orlen = await search(api, 'search=orlen&scope=all')
      expect(orlen.scopeCounts).toEqual({ investment: orlen.total, all: orlen.total })
      expect(orlen.total).toBe(24)
    })

    it('is an AND with the other conditions of the feed', async () => {
      const api = await installMock()
      // q=orlen&direction=bullish are 24 posts; the word "zarzad" is in every post of that variant, "zabka" in none of them.
      expect(await search(api, 'search=zarzad&q=orlen&direction=bullish')).toMatchObject({
        total: 24, scopeCounts: { investment: 24, all: 24 },
      })
      expect(await search(api, 'search=zabka&q=orlen')).toMatchObject({
        items: [], total: 0, scopeCounts: { investment: 0, all: 0 },
      })
      // Post 150 was published on 11.10.2026 (Warsaw): the days bound the search too.
      expect((await search(api, 'search=zabka&from=2026-10-11&to=2026-10-11')).total).toBe(1)
      expect((await search(api, 'search=zabka&from=2026-10-12')).total).toBe(0)
    })

    it('takes a blank text for no condition, and ten words but not eleven', async () => {
      const api = await installMock()
      const without = await search(api, 'scope=all')
      expect(await search(api, 'search=&scope=all')).toEqual(without)
      expect(await search(api, 'search=%20%C2%A0%09&scope=all')).toEqual(without)
      const words = (count: number) => Array.from({ length: count }, () => 'orlen').join('+')
      expect((await search(api, `search=${words(rules.limits.feedSearchMaxWords)}&scope=all`)).total).toBe(24)
    })

    it('is nothing in MODE empty', async () => {
      const empty = await installMock({ MODE: 'empty' })
      expect(await search(empty, 'search=zabka&scope=all')).toMatchObject({
        items: [], total: 0, scopeCounts: { investment: 0, all: 0 },
      })
    })
  })

  it('the feed oldest first is the same posts reversed, with the same counts, and echoes its order', async () => {
    const api = await installMock()
    type OrderedPage = { items: { id: string; publishedAt: string }[]; total: number; order: string }
    for (const query of ['', '&scope=all', '&q=orlen&direction=bullish', '&from=2026-10-11&to=2026-10-11']) {
      const newest = await pages(api, '/api/posts', 50, query)
      const oldest = await pages(api, '/api/posts', 50, `${query}&order=oldest`)
      expect(oldest.items, query).toEqual([...newest.items].reverse())
      expect(oldest.bodies.length, query).toBe(newest.bodies.length)
      for (const [index, body] of oldest.bodies.entries()) {
        const { items: _oldestItems, order, ...counts } = body as OrderedPage & Record<string, unknown>
        const { items: _newestItems, order: newestOrder, ...newestCounts } = newest.bodies[index] as OrderedPage &
          Record<string, unknown>
        expect(order, query).toBe('oldest')
        expect(newestOrder, query).toBe('newest')
        // page, size, total, scope and scopeCounts.
        expect(counts, query).toEqual(newestCounts)
      }
    }
    // The oldest first: each post no newer than the next one; an empty order is the default.
    const first = (await ok(api, 'GET', '/api/posts?order=oldest')) as OrderedPage
    const times = first.items.map((item) => Date.parse(item.publishedAt))
    expect(times).toEqual([...times].sort((a, b) => a - b))
    expect(first.items[0].publishedAt.slice(0, 10)).toBe('2026-10-10')
    expect(await ok(api, 'GET', '/api/posts?order=')).toEqual(await ok(api, 'GET', '/api/posts'))
    expect(await ok(api, 'GET', '/api/posts?order=newest')).toEqual(await ok(api, 'GET', '/api/posts'))
  })

  it('the feed\'s filter applies to both counts, and MODE empty counts nothing', async () => {
    const api = await installMock()
    for (const scope of ['investment', 'all']) {
      expect(await ok(api, 'GET', `/api/posts?q=orlen&direction=bullish&scope=${scope}`)).toMatchObject({
        scope, total: 24, scopeCounts: { investment: 24, all: 24 },
      })
      expect(await ok(api, 'GET', `/api/posts?q=zzz&scope=${scope}`)).toMatchObject({
        items: [], total: 0, scopeCounts: { investment: 0, all: 0 },
      })
      expect(await ok(api, 'GET', `/api/posts?page=9&scope=${scope}`)).toMatchObject({
        items: [], scopeCounts: { investment: 128, all: 165 },
      })
    }
  })

  it('the feed\'s target is a target\'s key exactly, normalized as a key, on the same target as q and direction', async () => {
    const api = await installMock()
    type Page = { total: number; items: { assessment: { output: { targets: { anchor: { quote: string }; stance: { direction: string } }[] } } }[] }
    const feed = async (query: string) => (await ok(api, 'GET', `/api/posts?scope=all&size=100&${query}`)) as Page
    const orlen = await feed('target=orlen')
    expect(orlen.total).toBeGreaterThan(0)
    for (const post of orlen.items) expect(post.assessment.output.targets.some((t) => targetKey(t.anchor.quote) === 'orlen')).toBe(true)
    // The key of the parameter is normalized as a key: #ORLEN is orlen.
    expect(await feed('target=%23ORLEN')).toEqual(orlen)
    expect(await feed('target=%20%23%20Orlen%20')).toEqual(orlen)
    // Exactly the key, not a part of it: pk is no key, while q finds PKN and PKO.
    expect((await feed('target=pk')).total).toBe(0)
    expect((await feed('q=pk')).total).toBeGreaterThan(0)
    // AND with q and direction on the same target: the posts of orlen name PKN and a bearish ropa too, in other targets.
    expect(orlen.items.every((post) => post.assessment.output.targets.some((t) => t.stance.direction === 'bearish'))).toBe(true)
    expect(orlen.items.every((post) => post.assessment.output.targets.some((t) => t.anchor.quote === 'PKN'))).toBe(true)
    expect((await feed('target=orlen&direction=bearish')).total).toBe(0)
    expect((await feed('target=orlen&q=pkn')).total).toBe(0)
    expect(await feed('target=orlen&q=orl&direction=bullish')).toEqual(orlen)
    const empty = await installMock({ MODE: 'empty' })
    expect(await ok(empty, 'GET', '/api/posts?scope=all')).toMatchObject({
      items: [], total: 0, scope: 'all', scopeCounts: { investment: 0, all: 0 },
    })
  })

  it('the catalogue is whole Warsaw days ending yesterday, 7d by default, in the scope investment, the most posts first', async () => {
    const api = await installMock()
    expect(await ok(api, 'GET', '/api/targets')).toMatchObject({
      period: '7d', from: dMinus(7), to: dMinus(1), order: 'posts', scope: 'investment', page: 0, size: 50,
    })
    expect(await ok(api, 'GET', '/api/targets?period=yesterday')).toMatchObject({ from: dMinus(1), to: dMinus(1) })
    expect(await ok(api, 'GET', '/api/targets?period=30d')).toMatchObject({ from: dMinus(30), to: dMinus(1) })
    // The feed's posts (10–12.10) are only in 30d: 7d and yesterday have no target and count no post.
    for (const period of ['yesterday', '7d']) {
      expect(await ok(api, 'GET', `/api/targets?period=${period}&scope=all`), period).toMatchObject({
        items: [], total: 0, scopeCounts: { investment: 0, all: 0 },
      })
    }
  })

  it('the catalogue has the same rows in both scopes, counts the period\'s posts of each, and q counts the matching posts', async () => {
    const api = await installMock()
    type TargetsPage = {
      items: { key: string; name: string; posts: number }[]
      total: number
      scopeCounts: { investment: number; all: number }
    }
    const investment = (await ok(api, 'GET', '/api/targets?period=30d')) as TargetsPage
    const all = (await ok(api, 'GET', '/api/targets?period=30d&scope=all')) as TargetsPage
    expect(all.items).toEqual(investment.items)
    expect(investment).toMatchObject({ total: 11, scopeCounts: { investment: 128, all: 165 } })
    expect(all.scopeCounts).toEqual(investment.scopeCounts)
    // The most posts first, a tie by name (Polish), then by key.
    expect(investment.items.map((item) => item.key)).toEqual([
      'banki', 'cdr', 'pko', 'rynek', 'allegro', 'lotos', 'orlen', 'pge', 'pkn', 'ropa', 'xtb',
    ])
    const byName = (await ok(api, 'GET', '/api/targets?period=30d&order=name')) as TargetsPage
    const collator = new Intl.Collator('pl')
    expect(byName.items.map((item) => item.name)).toEqual(investment.items.map((item) => item.name).sort(collator.compare))
    // q is normalized as a key: case and a leading # go.
    for (const scope of ['investment', 'all']) {
      expect(await ok(api, 'GET', `/api/targets?period=30d&scope=${scope}&q=%23%20ORLEN`), scope).toMatchObject({
        items: [{ key: 'orlen', name: 'Orlen', kind: 'company', posts: 24, bullish: 24, bearish: 0, other: 0 }],
        total: 1, scopeCounts: { investment: 24, all: 24 },
      })
      expect(await ok(api, 'GET', `/api/targets?period=30d&scope=${scope}&q=zzz`), scope).toMatchObject({
        items: [], total: 0, scopeCounts: { investment: 0, all: 0 },
      })
    }
    // q of # alone is no condition.
    expect(await ok(api, 'GET', '/api/targets?period=30d&q=%23')).toEqual(investment)
    // A page past the end has no rows and the same total and counts.
    expect(await ok(api, 'GET', '/api/targets?period=30d&page=3&size=4')).toMatchObject({
      items: [], total: 11, scopeCounts: { investment: 128, all: 165 },
    })
  })

  it('the catalogue in MODE empty has no target and counts no post', async () => {
    const empty = await installMock({ MODE: 'empty' })
    for (const scope of ['investment', 'all']) {
      expect(await ok(empty, 'GET', `/api/targets?period=30d&scope=${scope}`), scope).toMatchObject({
        items: [], total: 0, scope, scopeCounts: { investment: 0, all: 0 },
      })
    }
  })

  it('the card of a key no post of the period names is a card of zeros named by its key, not a 404', async () => {
    const api = await installMock()
    const zeros = {
      name: 'zzz', kind: null, scopeCounts: { investment: 0, all: 0 }, posts: 0, bullish: 0, bearish: 0, other: 0, statements: [],
    }
    // 7d, the default, has no post of the feed: even orlen is a card of zeros there.
    expect(await ok(api, 'GET', '/api/targets/card?key=%23ZZZ')).toEqual({
      key: 'zzz', period: '7d', from: dMinus(7), to: dMinus(1), scope: 'investment', ...zeros,
    })
    expect(await ok(api, 'GET', '/api/targets/card?key=orlen&period=yesterday&scope=all')).toEqual({
      key: 'orlen', period: 'yesterday', from: dMinus(1), to: dMinus(1), scope: 'all', ...zeros, name: 'orlen',
    })
    const empty = await installMock({ MODE: 'empty', now: FIXED_NOW })
    expect(await ok(empty, 'GET', '/api/targets/card?key=orlen&period=30d')).toEqual({
      key: 'orlen', period: '30d', from: dMinus(30), to: dMinus(1), scope: 'investment', ...zeros, name: 'orlen',
    })
  })

  it('the card normalizes its key as a key and is the same in both scopes', async () => {
    const api = await installMock({ now: FIXED_NOW })
    const card = (query: string) => ok(api, 'GET', `/api/targets/card?period=30d&${query}`) as Promise<{ scope: string }>
    const orlen = await card('key=orlen')
    expect(orlen).toMatchObject({ key: 'orlen', name: 'Orlen', kind: 'company', posts: 24, bullish: 24, scope: 'investment' })
    expect(await card('key=%23%20ORLEN')).toEqual(orlen)
    expect(await card('key=orlen&scope=all')).toEqual({ ...orlen, scope: 'all' })
    // The key is equal, not contained: pkn has its own card.
    expect(await card('key=pk')).toMatchObject({ posts: 0 })
  })

  describe('one day of the catalogue, the card and the overview (S-59)', () => {
    type Row = { key: string; name: string; kind: string; posts: number; bullish: number; bearish: number; other: number }
    type Statement = { postId: string; publishedAt: string; stances: unknown[] }
    type DayPage = { items: Row[]; total: number; period: string | null; from: string; to: string; scopeCounts: ScopeCounts }
    type ScopeCounts = { investment: number; all: number }
    type Overview = {
      day: string
      scope: string
      scopeCounts: ScopeCounts
      sources: { source: string; posts: number }[]
      targets: number
      stances: number
      bullish: number
      bearish: number
      other: number
      top: (Row & { statements: Statement[] })[]
      earlierDay: string | null
    }
    const SCOPES = ['investment', 'all'] as const
    const overviewOf = (api: MockApi, day: string, scope: string) =>
      ok(api, 'GET', `/api/overview?day=${day}&scope=${scope}`) as Promise<Overview>
    /** Every row of the day's catalogue in the order posts, read page by page as the SPA reads them. */
    const rowsOf = async (api: MockApi, day: string, scope: string) =>
      (await pages(api, '/api/targets', 4, `&day=${day}&scope=${scope}`)).items as Row[]

    it("the catalogue and the card of a day count that Warsaw day's posts, with no period", async () => {
      const api = await installMock({ now: FIXED_NOW })
      const page = (await ok(api, 'GET', '/api/targets?day=2026-10-11&scope=all')) as DayPage
      expect(page).toMatchObject({ period: null, from: '2026-10-11', to: '2026-10-11', scopeCounts: { investment: INVESTMENT_11_10, all: 85 } })
      // The day's counts are the list's of the same day.
      const posts = (await ok(api, 'GET', '/api/posts?from=2026-10-11&to=2026-10-11')) as { scopeCounts: ScopeCounts }
      expect(page.scopeCounts).toEqual(posts.scopeCounts)
      expect(await ok(api, 'GET', '/api/targets/card?key=orlen&day=2026-10-11')).toMatchObject({
        key: 'orlen', period: null, from: '2026-10-11', to: '2026-10-11',
      })
      // The days of the feed add up to its period: each target's posts of the three days are its posts of 30d.
      const month = (await ok(api, 'GET', '/api/targets?period=30d')) as DayPage
      for (const row of month.items) {
        let sum = 0
        for (const day of FEED_DAYS) sum += (await rowsOf(api, day, 'investment')).find((other) => other.key === row.key)?.posts ?? 0
        expect(sum, row.key).toBe(row.posts)
      }
      // Yesterday of FIXED_NOW has no post: no target, no count.
      expect(await ok(api, 'GET', `/api/targets?day=${dMinus(1)}&scope=all`)).toMatchObject({
        items: [], total: 0, period: null, from: dMinus(1), to: dMinus(1), scopeCounts: { investment: 0, all: 0 },
      })
    })

    it("the overview's first targets are the first three rows of the day's catalogue, with the card's newest posts", async () => {
      const api = await installMock({ now: FIXED_NOW })
      for (const day of FEED_DAYS) {
        for (const scope of SCOPES) {
          const overview = await overviewOf(api, day, scope)
          const rows = await rowsOf(api, day, scope)
          expect(overview.top.map(({ statements: _statements, ...row }) => row), `${day} ${scope}`).toEqual(rows.slice(0, 3))
          for (const target of overview.top) {
            const card = (await ok(api, 'GET', `/api/targets/card?key=${encodeURIComponent(target.key)}&day=${day}&scope=${scope}`)) as {
              statements: Statement[]
            }
            expect(target.statements, `${day} ${scope} ${target.key}`).toEqual(card.statements.slice(0, 3))
          }
        }
      }
    })

    it("the overview's sums of the stances are the sums of the day's rows, and its targets their number", async () => {
      const api = await installMock({ now: FIXED_NOW })
      for (const day of [...FEED_DAYS, dMinus(1)]) {
        for (const scope of SCOPES) {
          const overview = await overviewOf(api, day, scope)
          const rows = await rowsOf(api, day, scope)
          const sum = (field: 'posts' | 'bullish' | 'bearish' | 'other') => rows.reduce((total, row) => total + row[field], 0)
          expect(overview.stances, `${day} ${scope}`).toBe(overview.bullish + overview.bearish + overview.other)
          expect(overview, `${day} ${scope}`).toMatchObject({
            targets: rows.length, stances: sum('posts'), bullish: sum('bullish'), bearish: sum('bearish'), other: sum('other'),
          })
        }
      }
    })

    it("the overview's sources add up to its scope's count, which is the day's count of the list", async () => {
      const api = await installMock({ now: FIXED_NOW })
      for (const day of FEED_DAYS) {
        const posts = (await ok(api, 'GET', `/api/posts?from=${day}&to=${day}`)) as { scopeCounts: ScopeCounts }
        for (const scope of SCOPES) {
          const overview = await overviewOf(api, day, scope)
          expect(overview.scopeCounts, `${day} ${scope}`).toEqual(posts.scopeCounts)
          expect(overview.sources.reduce((total, source) => total + source.posts, 0), `${day} ${scope}`).toBe(overview.scopeCounts[scope])
          expect(overview.sources.every((source) => source.posts > 0)).toBe(true)
          expect(overview.sources.map((source) => source.source)).toEqual(['wykop', 'reddit'])
        }
      }
      // The posts out of the investment scope are counted by "Wszystkie" alone: 11.10 has 19 of them.
      expect((await overviewOf(api, '2026-10-11', 'all')).scopeCounts).toEqual({ investment: INVESTMENT_11_10, all: 85 })
    })

    it('the overview of a day without posts points to the latest earlier day with some: 12.10 for yesterday of FIXED_NOW', async () => {
      const api = await installMock({ now: FIXED_NOW })
      // Without a day it is yesterday in Warsaw, 19.10.2026.
      expect(await ok(api, 'GET', '/api/overview')).toEqual({
        day: '2026-10-19', scope: 'investment', scopeCounts: { investment: 0, all: 0 }, sources: [], targets: 0, stances: 0,
        bullish: 0, bearish: 0, other: 0, top: [], earlierDay: '2026-10-12',
      })
      // A day with posts has none, and so has a day before every post.
      for (const day of FEED_DAYS) expect((await overviewOf(api, day, 'all')).earlierDay, day).toBeNull()
      expect((await overviewOf(api, '2026-10-09', 'all')).earlierDay).toBeNull()
      // A day to come points to the feed's last day too; MODE empty has no earlier day.
      expect((await overviewOf(api, '2027-01-01', 'investment')).earlierDay).toBe('2026-10-12')
      const empty = await installMock({ MODE: 'empty', now: FIXED_NOW })
      expect(await ok(empty, 'GET', '/api/overview?day=2026-10-12')).toMatchObject({
        scopeCounts: { investment: 0, all: 0 }, top: [], earlierDay: null,
      })
    })
  })

  describe('the feed\'s days of publication', () => {
    type DayPage = { items: { publishedAt: string }[]; total: number; scopeCounts: { investment: number; all: number } }
    const warsawDay = (instant: string) => new Date(instant).toLocaleDateString('sv-SE', { timeZone: 'Europe/Warsaw' })

    it('one day gives that Warsaw day\'s posts, counted in both scopes', async () => {
      const api = await installMock()
      const every = (await pages(api, '/api/posts', 50, '&scope=all')).items as DayPage['items']
      // Computed from the mock's publishedAt, so the pinned numbers below are the mock's days.
      expect(every.filter((item) => warsawDay(item.publishedAt) === '2026-10-11')).toHaveLength(85)
      for (const scope of ['investment', 'all'] as const) {
        const day = await pages(api, '/api/posts', 50, `&from=2026-10-11&to=2026-10-11&scope=${scope}`)
        const first = day.bodies[0] as DayPage
        expect(first, scope).toMatchObject({ scopeCounts: { investment: INVESTMENT_11_10, all: 85 } })
        expect(first.total, scope).toBe(scope === 'all' ? 85 : INVESTMENT_11_10)
        expect(day.items, scope).toHaveLength(first.total)
        expect(new Set((day.items as DayPage['items']).map((item) => warsawDay(item.publishedAt)))).toEqual(new Set(['2026-10-11']))
      }
    })

    it('from alone and to alone, on the two sides of one day, share every post between them', async () => {
      const api = await installMock()
      for (const scope of ['investment', 'all'] as const) {
        const whole = (await ok(api, 'GET', `/api/posts?scope=${scope}`)) as DayPage
        const later = (await ok(api, 'GET', `/api/posts?from=2026-10-12&scope=${scope}`)) as DayPage
        const earlier = (await ok(api, 'GET', `/api/posts?to=2026-10-11&scope=${scope}`)) as DayPage
        expect(later.total, scope).toBeGreaterThan(0)
        expect(earlier.total, scope).toBeGreaterThan(0)
        expect(later.total + earlier.total, scope).toBe(whole.total)
        expect(later.scopeCounts.all + earlier.scopeCounts.all).toBe(whole.scopeCounts.all)
        expect(later.scopeCounts.investment + earlier.scopeCounts.investment).toBe(whole.scopeCounts.investment)
      }
      const tenth = (await pages(api, '/api/posts', 50, '&to=2026-10-10&scope=all')).items as DayPage['items']
      expect(tenth.map((item) => warsawDay(item.publishedAt))).toEqual(['2026-10-10', '2026-10-10'])
    })

    it('an empty day is no bound, and MODE empty counts nothing', async () => {
      const api = await installMock()
      expect(await ok(api, 'GET', '/api/posts?from=&to=&scope=all')).toEqual(await ok(api, 'GET', '/api/posts?scope=all'))
      const empty = await installMock({ MODE: 'empty' })
      expect(await ok(empty, 'GET', '/api/posts?from=2026-10-11&to=2026-10-11&scope=all')).toMatchObject({
        items: [], total: 0, scopeCounts: { investment: 0, all: 0 },
      })
    })
  })

  it('FAILED many gives 57 failed posts: 50 on page 0 and 7 on page 1, and MODE empty still gives none', async () => {
    const many = await installMock({ FAILED: 'many' })
    const first = (await ok(many, 'GET', '/api/admin/posts/failed')) as { items: { id: string }[]; total: number }
    expect(first.total).toBe(57)
    expect(first.items).toHaveLength(50)
    const second = (await ok(many, 'GET', '/api/admin/posts/failed?page=1')) as { items: { id: string }[]; total: number }
    expect(second.total).toBe(57)
    expect(second.items).toHaveLength(7)
    const ids = [...first.items, ...second.items].map((item) => item.id)
    expect(new Set(ids).size).toBe(57)
    expect(ids.slice(0, 5)).toEqual([1, 2, 3, 4, 5].map((n) => id(3, n)))
    const empty = (await ok(await installMock({ MODE: 'empty', FAILED: 'many' }), 'GET', '/api/admin/posts/failed')) as {
      items: unknown[]
      total: number
    }
    expect(empty).toMatchObject({ items: [], total: 0 })
  })

  it('a dismissed notification is off the list for good, and an unread one stays until it is read', async () => {
    const api = await installMock()
    const listed = async () => {
      const { unread, items } = (await ok(api, 'GET', '/api/admin/notifications')) as { unread: number; items: { id: string }[] }
      return { unread, ids: items.map((item) => item.id) }
    }
    expect(await listed()).toEqual({ unread: 5, ids: [1, 2, 3, 4, 5, 6].map((n) => id(2, n)) })

    await answered(api, 204, 'DELETE', `/api/admin/notifications/${NOTIFICATION_READ}`)
    expect(await listed()).toEqual({ unread: 5, ids: [1, 2, 3, 4, 5].map((n) => id(2, n)) })

    await answered(api, 409, 'DELETE', `/api/admin/notifications/${NOTIFICATION_1}`)
    expect(await listed()).toEqual({ unread: 5, ids: [1, 2, 3, 4, 5].map((n) => id(2, n)) })
    await answered(api, 204, 'POST', `/api/admin/notifications/${NOTIFICATION_1}/read`)
    await answered(api, 204, 'DELETE', `/api/admin/notifications/${NOTIFICATION_1}`)
    expect(await listed()).toEqual({ unread: 4, ids: [2, 3, 4, 5].map((n) => id(2, n)) })

    // Neither marking brings a dismissed one back.
    await answered(api, 204, 'POST', `/api/admin/notifications/${NOTIFICATION_READ}/read`)
    await answered(api, 204, 'POST', '/api/admin/notifications/read')
    expect(await listed()).toEqual({ unread: 0, ids: [2, 3, 4, 5].map((n) => id(2, n)) })
  })

  it('a started range is the newest run, behind a retry run when posts are left', async () => {
    const api = await installMock()
    const created = (await answered(api, 202, 'POST', PIPELINE_RUNS, { from: dMinus(3), to: dMinus(1) })) as {
      id: string
      kind: string
      status: string
      sources: string[]
    }[]
    expect(created.map((run) => [run.kind, run.status])).toEqual([['retry', 'queued'], ['range', 'queued']])
    expect(created[1].sources).toEqual(['wykop', 'reddit'])
    const list = (await ok(api, 'GET', `${PIPELINE_RUNS}?page=0&size=2`)) as { items: { id: string }[]; total: number }
    expect(list.items.map((run) => run.id)).toEqual([created[1].id, created[0].id])
    expect(list.total).toBe(34)
    expect(await ok(api, 'GET', `${PIPELINE_RUNS}/${created[0].id}`)).toEqual(created[0])
  })

  it('a started range takes the sources asked for, and its days are Warsaw days', async () => {
    const api = await installMock()
    const created = (await answered(api, 202, 'POST', PIPELINE_RUNS, {
      from: '2026-01-14', to: '2026-01-14', sources: ['reddit'],
    })) as { kind: string; sources: string[]; rangeFrom: string | null; rangeTo: string | null }[]
    const range = created.find((run) => run.kind === 'range')
    expect(range).toMatchObject({ sources: ['reddit'] })
    expect(range?.rangeFrom).toMatch(/^2026-01-13T23:00:00Z$/)
    expect(range?.rangeTo).toMatch(/^2026-01-14T22:59:59Z$/)
  })

  it('a started posts run names its posts, and a restored post may be started', async () => {
    const api = await installMock()
    await answered(api, 400, 'POST', PIPELINE_RUNS, { postIds: [FAILED_DEAD] })
    await ok(api, 'POST', '/api/admin/posts/restore', { postIds: [FAILED_DEAD] })
    const created = (await answered(api, 202, 'POST', PIPELINE_RUNS, { postIds: [FAILED_DEAD] })) as {
      kind: string
      requestedPostIds: string[]
    }[]
    expect(created).toHaveLength(1)
    expect(created[0]).toMatchObject({ kind: 'posts', requestedPostIds: [FAILED_DEAD] })
  })

  it('the sources are all configured, and the days without data name each source and both', async () => {
    const api = await installMock()
    expect(await ok(api, 'GET', `${PIPELINE_RUNS}/sources`)).toEqual([
      { source: 'wykop', configured: true },
      { source: 'reddit', configured: true },
    ])
    const days = ((await ok(api, 'GET', `${PIPELINE_RUNS}/missing-days`)) as { days: { sources: string[] }[] }).days
    const sets = new Set(days.map((day) => day.sources.join('+')))
    expect([...sets].sort()).toEqual(['reddit', 'wykop', 'wykop+reddit'])
  })
})

// --- the modes and the control ---------------------------------------------------------------------------------

const EVERY_MODE_VALUE = Object.entries(MOCK_MODE_VALUES)
  .flatMap(([key, values]) => values.map((value): [string, string] => [key, value]))

describe('dev/mock-api.js takes its modes as a parameter', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(NOW)
  })
  afterEach(() => {
    vi.useRealTimers()
  })

  it.each([
    ['an unknown mode', { NOPE: 'data' }, /no mode NOPE \(given 'data'\)/],
    ['a mode in lower case', { mode: 'data' }, /no mode mode/],
    ['a value outside its mode', { MODE: 'nope' }, /MODE 'nope' is none of data, loading/],
    ['a value of another mode', { AUTH: 'ok' }, /AUTH 'ok' is none of admin, user, anonymous/],
    ['a now that is no instant', { now: '2026-10-20' }, /now '2026-10-20' is no ISO instant/],
  ])('%s throws', async (_what, modes, message) => {
    await expect(installMock(modes as unknown as MockModes)).rejects.toThrow(message)
  })

  it('has the table of MOCK_MODE_VALUES, keys and values in their order', async () => {
    const { control } = await installMock()
    expect(Object.keys(control.modeValues)).toEqual(Object.keys(MOCK_MODE_VALUES))
    for (const [key, values] of Object.entries(MOCK_MODE_VALUES)) expect(control.modeValues[key], key).toEqual(values)
  })

  it.each(EVERY_MODE_VALUE)('installs with %s %s', async (key, value) => {
    const api = await installMock({ [key]: value } as MockModes)
    expect(api.control.modeValues).toHaveProperty(key)
  })

  it('endSession() ends the session: the routes behind one are 401 until a login starts a new one', async () => {
    const api = await installMock()
    expect((await api.call('GET', '/api/posts')).status).toBe(200)
    api.control.endSession()
    for (const path of ['/api/auth/me', '/api/posts']) {
      const response = await api.call('GET', path)
      expect(response.status, path).toBe(401)
      expect(response.body, path).toEqual({ detail: 'not_authenticated' })
    }
    await ok(api, 'POST', '/api/auth/login', { email: ADMIN_EMAIL, password: 'x' })
    expect(await ok(api, 'GET', '/api/auth/me')).toMatchObject({ email: ADMIN_EMAIL, role: 'admin' })
    expect((await api.call('GET', '/api/posts')).status).toBe(200)
  })

  it('with now, today and the times are that moment\'s, and they stand while the machine\'s clock moves', async () => {
    // 10:30 in Warsaw on 2026-01-14, months away from the machine's (faked) clock.
    const now = '2026-01-14T09:30:00Z'
    const api = await installMock({ now })
    expect(await ok(api, 'GET', `${PIPELINE_RUNS}/missing-days`)).toMatchObject({ from: '2025-12-30', to: '2026-01-12' })
    expect(await ok(api, 'GET', '/api/admin/assessment-quality')).toMatchObject({ from: '2026-01-08', to: '2026-01-14' })
    const lastActivity = async () => ((await ok(api, 'GET', `${PIPELINE_RUNS}/${RUN_1}`)) as { lastActivityAt: string }).lastActivityAt
    expect(Date.parse(await lastActivity())).toBe(Date.parse(now) - 20_000)
    vi.setSystemTime(NOW + 3_600_000)
    expect(Date.parse(await lastActivity())).toBe(Date.parse(now) - 20_000)

    const created = (await answered(api, 202, 'POST', PIPELINE_RUNS, { from: '2026-01-14', to: '2026-01-14' })) as {
      createdAt: string
    }[]
    expect(created.map((run) => Date.parse(run.createdAt))).toEqual(created.map(() => Date.parse(now)))
    await answered(await installMock({ now }), 400, 'POST', PIPELINE_RUNS, { from: '2026-01-14', to: '2026-01-15' })

    await answered(api, 204, 'POST', `/api/admin/notifications/${NOTIFICATION_1}/read`)
    const { items } = (await ok(api, 'GET', '/api/admin/notifications')) as { items: { id: string; readAt: string | null }[] }
    const readAt = items.find((notification) => notification.id === NOTIFICATION_1)?.readAt
    expect(readAt && Date.parse(readAt)).toBe(Date.parse(now))
  })
})

describe('the mock\'s suspended answers wait 60 s (fake clocks)', () => {
  afterEach(() => {
    vi.useRealTimers()
  })

  /** Whether the call has answered after `ms` of fake time. */
  async function answersAfter(api: MockApi, ms: number, method: string, path: string, body?: unknown): Promise<boolean> {
    vi.useFakeTimers()
    let answeredAlready = false
    const pending = api.call(method, path, body).then((response) => {
      answeredAlready = true
      return response
    })
    await vi.advanceTimersByTimeAsync(ms)
    const result = answeredAlready
    await vi.advanceTimersByTimeAsync(60_000)
    await pending
    return result
  }

  /** Asserts the call has no answer after 59 s of fake time and has one at 60 s; returns the answer. */
  async function answersAt60s(api: MockApi, method: string, path: string, body?: unknown): Promise<MockResponse> {
    vi.useFakeTimers()
    let answeredAlready = false
    const pending = api.call(method, path, body).then((response) => {
      answeredAlready = true
      return response
    })
    await vi.advanceTimersByTimeAsync(59_000)
    expect(answeredAlready, `${method} ${path} has no answer after 59 s`).toBe(false)
    await vi.advanceTimersByTimeAsync(1_000)
    expect(answeredAlready, `${method} ${path} has its answer at 60 s`).toBe(true)
    return pending
  }

  it('an admin call in MODE loading is answered at 60 s, not before', async () => {
    const api = await installMock({ MODE: 'loading' })
    expect((await answersAt60s(api, 'GET', `${PIPELINE_RUNS}/sources`)).status).toBe(200)
  })

  it('the feed, a post and its raw data in MODE loading are answered at 60 s, not before', async () => {
    const api = await installMock({ MODE: 'loading' })
    expect((await answersAt60s(api, 'GET', '/api/posts')).status).toBe(200)
    expect((await answersAt60s(api, 'GET', `/api/posts/${POST_0}`)).status).toBe(200)
    expect((await answersAt60s(api, 'GET', `/api/posts/${POST_0}/raw`)).status).toBe(200)
  })

  it('the catalogue in MODE loading is answered at 60 s, not before', async () => {
    const api = await installMock({ MODE: 'loading' })
    expect((await answersAt60s(api, 'GET', '/api/targets')).status).toBe(200)
  })

  it('the card in MODE loading is answered at 60 s, not before', async () => {
    const api = await installMock({ MODE: 'loading' })
    expect((await answersAt60s(api, 'GET', '/api/targets/card?key=orlen')).status).toBe(200)
  })

  it('the overview in OVERVIEW loading is answered at 60 s, not before, and the catalogue of its day at once', async () => {
    const api = await installMock({ OVERVIEW: 'loading' })
    expect((await answersAt60s(api, 'GET', '/api/overview?day=2026-10-12')).status).toBe(200)
    expect(await answersAfter(api, 0, 'GET', '/api/targets?day=2026-10-12')).toBe(true)
  })

  it('the overview in MODE loading is answered at 60 s, not before', async () => {
    const api = await installMock({ MODE: 'loading' })
    expect((await answersAt60s(api, 'GET', '/api/overview')).status).toBe(200)
  })

  it('a later feed page in MODE loading-next is answered at 60 s, page 0 at once', async () => {
    const api = await installMock({ MODE: 'loading-next' })
    expect(await answersAfter(api, 0, 'GET', '/api/posts?page=0')).toBe(true)
    expect((await answersAt60s(api, 'GET', '/api/posts?page=1')).status).toBe(200)
  })

  it('the raw data in MODE raw-loading is answered at 60 s, the post at once', async () => {
    const api = await installMock({ MODE: 'raw-loading' })
    expect(await answersAfter(api, 0, 'GET', `/api/posts/${POST_0}`)).toBe(true)
    expect((await answersAt60s(api, 'GET', `/api/posts/${POST_0}/raw`)).status).toBe(200)
  })

  it('a call without a session or an admin\'s role is refused at once, even in MODE loading', async () => {
    const anonymous = await installMock({ MODE: 'loading', AUTH: 'anonymous' })
    expect(await answersAfter(anonymous, 0, 'GET', `${PIPELINE_RUNS}/sources`)).toBe(true)
    const user = await installMock({ MODE: 'loading', AUTH: 'user' })
    expect(await answersAfter(user, 0, 'GET', `${PIPELINE_RUNS}/sources`)).toBe(true)
  })

  it('the public activation lookup hangs 60 s in ACTIVATION checking, with no session', async () => {
    const api = await installMock({ ACTIVATION: 'checking', AUTH: 'anonymous' })
    expect((await answersAt60s(api, 'POST', '/api/auth/activation/lookup', { token: 'any' })).status).toBe(200)
  })

  it('the public activation hangs 60 s in ACTIVATION sending, with no session', async () => {
    const api = await installMock({ ACTIVATION: 'sending', AUTH: 'anonymous' })
    const body = { token: 'any', password: 'a long enough password' }
    expect((await answersAt60s(api, 'POST', '/api/auth/activation', body)).status).toBe(204)
  })

  it('dispose() ends a suspended call at once without an answer, and no later call is answered', async () => {
    const api = await installMock({ MODE: 'loading' })
    vi.useFakeTimers()
    let outcome: string | undefined
    const pending = api.call('GET', '/api/posts').then(
      () => { outcome = 'answered' },
      (error: Error) => { outcome = error.message },
    )
    await vi.advanceTimersByTimeAsync(0)
    expect(outcome, 'suspended before dispose()').toBeUndefined()
    api.control.dispose()
    await vi.advanceTimersByTimeAsync(0)
    expect(outcome).toBe('the mock did not answer GET /api/posts')
    expect(vi.getTimerCount(), 'its 60 s timer is cleared').toBe(0)
    await pending
    await expect(api.call('GET', '/api/auth/me')).rejects.toThrow('the mock did not answer GET /api/auth/me')
  })
})

// --- invariants of the mock's data -----------------------------------------------------------------------------

/**
 * A target's key as text/AnchorText.normalize makes it (FR-011a): NFC, white space normalized (contract §10), lower
 * case, every leading # taken off (also with white space between them), white space normalized again, then NFC again.
 */
function targetKey(text: string): string {
  const lower = normalizeWhitespace(text.normalize('NFC')).toLowerCase()
  return normalizeWhitespace(lower.replace(new RegExp(`^[#${WHITE_SPACE}]+`), '')).normalize('NFC')
}

describe('the mock\'s data is a state the API produces', () => {
  it.each(['data', 'few', 'nolang', 'nochannel'] as const)('QUALITY %s: each source\'s state follows AssessmentQuality.status from its counts', async (quality) => {
    const failureClasses: readonly string[] = rules.values.failureClass
    const body = (await ok(await installMock({ QUALITY: quality }), 'GET', '/api/admin/assessment-quality')) as {
      minAttempts: number
      minTheses: number
      minTargets: number
      sources: { source: string; attempts: number; failed: number; thresholdPercent: number; status: string
        classes: { failureClass: string; count: number }[]
        language: { theses: number; otherLanguage: number; thresholdPercent: number; status: string } | null
        channel: { targets: number; channelTargets: number; thresholdPercent: number; status: string } | null }[]
    }
    expect(body.sources.length).toBeGreaterThan(0)
    for (const source of body.sources) {
      // failed is the sum of its classes, each with a count, in the order of FailureClass (EnumMap)
      expect(source.classes.reduce((sum, c) => sum + c.count, 0), source.source).toBe(source.failed)
      for (const c of source.classes) expect(c.count, `${source.source} ${c.failureClass}`).toBeGreaterThan(0)
      const order = source.classes.map((c) => failureClasses.indexOf(c.failureClass))
      expect(order, source.source).toEqual([...order].sort((a, b) => a - b))
      const status = source.attempts < body.minAttempts ? 'not_enough_data'
        : source.failed * 100 > source.thresholdPercent * source.attempts ? 'above_threshold' : 'ok'
      expect(source.status, source.source).toBe(status)
      // the language measure: null only when the theses could not be read (QUALITY nolang), else the same rule
      // from its counts and minTheses (AssessmentQuality.languages)
      const { language, channel } = source
      if (quality === 'nolang') {
        expect(language, source.source).toBeNull()
      } else {
        expect(language, source.source).not.toBeNull()
        expect(language!.otherLanguage, source.source).toBeLessThanOrEqual(language!.theses)
        const languageStatus = language!.theses < body.minTheses ? 'not_enough_data'
          : language!.otherLanguage * 100 > language!.thresholdPercent * language!.theses ? 'above_threshold' : 'ok'
        expect(language!.status, `${source.source} language`).toBe(languageStatus)
      }
      // the channel measure: null only when the targets could not be read (QUALITY nochannel), else the same rule
      // from its counts and minTargets (AssessmentQuality.channels)
      if (quality === 'nochannel') {
        expect(channel, source.source).toBeNull()
        continue
      }
      expect(channel, source.source).not.toBeNull()
      expect(channel!.channelTargets, source.source).toBeLessThanOrEqual(channel!.targets)
      const channelStatus = channel!.targets < body.minTargets ? 'not_enough_data'
        : channel!.channelTargets * 100 > channel!.thresholdPercent * channel!.targets ? 'above_threshold' : 'ok'
      expect(channel!.status, `${source.source} channel`).toBe(channelStatus)
    }
  })

  it.each(['investment', 'all'])('the catalogue of 30d in the scope %s: each row\'s posts are its stances\' sum, and the posts of its key in the feed', async (scope) => {
    const api = await installMock({ now: FIXED_NOW })
    const { items } = await pages(api, '/api/targets', 50, `&period=30d&scope=${scope}`)
    const rows = items as { key: string; posts: number; bullish: number; bearish: number; other: number }[]
    expect(rows.length).toBeGreaterThan(0)
    for (const row of rows) {
      expect(row.bullish + row.bearish + row.other, row.key).toBe(row.posts)
      // The feed's q is "contains", so its posts are narrowed to those with a target of exactly this key.
      const feed = (await pages(api, '/api/posts', 50, `&q=${encodeURIComponent(row.key)}&scope=${scope}`)).items as {
        assessment: { output: { targets: { anchor: { quote: string } }[] } }
      }[]
      const named = feed.filter((post) => post.assessment.output.targets.some((t) => targetKey(t.anchor.quote) === row.key))
      expect(named.length, row.key).toBe(row.posts)
    }
  })

  it.each(['investment', 'all'])('the card of each key of the catalogue of 30d in the scope %s is its row, and counts the key\'s posts by a rule of its own', async (scope) => {
    type FeedPost = {
      id: string
      source: string
      channel: string
      itemType: string
      publishedAt: string
      title: string | null
      author: string | null
      assessment: { output: { targets: { anchor: { quote: string }; stance: { direction: string; assertiveness: string | null } }[] } }
    }
    type Card = {
      key: string
      name: string
      kind: string
      from: string
      to: string
      scopeCounts: { investment: number; all: number }
      posts: number
      bullish: number
      bearish: number
      other: number
      statements: (Omit<FeedPost, 'assessment'> & { postId: string; stances: { direction: string; hedged: boolean }[] })[]
    }
    const api = await installMock({ now: FIXED_NOW })
    const rows = (await pages(api, '/api/targets', 50, `&period=30d&scope=${scope}`)).items as {
      key: string; name: string; kind: string; posts: number; bullish: number; bearish: number; other: number
    }[]
    // The rows are the same in both scopes (the posts out of the investment scope have no targets), so one feed serves.
    const feed = (await pages(api, '/api/posts', 50, '&scope=all')).items as FeedPost[]
    let capped = 0
    let twoStances = 0
    for (const row of rows) {
      const card = (await ok(api, 'GET', `/api/targets/card?key=${encodeURIComponent(row.key)}&period=30d&scope=${scope}`)) as Card
      // The card is the row of its key, and its key's posts in both scopes
      expect(card, row.key).toMatchObject({ key: row.key, name: row.name, kind: row.kind, posts: row.posts,
        bullish: row.bullish, bearish: row.bearish, other: row.other, scopeCounts: { investment: row.posts, all: row.posts } })
      // The list of the card's posts ("Wszystkie posty o …": target, the card's days and scope) is the same posts.
      const list = (await ok(api, 'GET',
        `/api/posts?target=${encodeURIComponent(row.key)}&from=${card.from}&to=${card.to}&scope=${scope}`)) as {
        total: number; scopeCounts: { investment: number; all: number }
      }
      expect({ total: list.total, scopeCounts: list.scopeCounts }, `${row.key}: the list of the card's posts`)
        .toEqual({ total: card.posts, scopeCounts: card.scopeCounts })
      // The posts of the key and their stances counted here, by the rule of TargetTally and not by the mock's code: a
      // post is bullish or bearish when every target of the key in it is that direction, otherwise other (any other
      // direction, or targets of the key in different stances).
      const named = feed.filter((post) => post.assessment.output.targets.some((t) => targetKey(t.anchor.quote) === row.key))
      const expected = { posts: named.length, bullish: 0, bearish: 0, other: 0 }
      const targetsOf = (post: FeedPost) => post.assessment.output.targets.filter((t) => targetKey(t.anchor.quote) === row.key)
      for (const post of named) {
        const stances = new Set(targetsOf(post).map((t) => (t.stance.direction === 'bullish' || t.stance.direction === 'bearish' ? t.stance.direction : 'other')))
        const [only] = [...stances]
        expected[stances.size === 1 ? (only as 'bullish' | 'bearish' | 'other') : 'other']++
      }
      expect({ posts: card.posts, bullish: card.bullish, bearish: card.bearish, other: card.other }, `${row.key}: the posts by stance`)
        .toEqual(expected)
      // The statements: the key's newest posts, at most 20, newest first, each as its post and its targets of the key.
      expect(card.statements.length, row.key).toBe(Math.min(20, named.length))
      const newest = [...named].sort((a, b) => (a.publishedAt < b.publishedAt ? 1 : a.publishedAt > b.publishedAt ? -1 : 0)).slice(0, 20)
      expect(card.statements.map((statement) => statement.postId), `${row.key}: newest first`).toEqual(newest.map((post) => post.id))
      for (const [i, statement] of card.statements.entries()) {
        const post = newest[i]
        expect(statement, `${row.key} ${post.id}`).toEqual({
          postId: post.id, source: post.source, channel: post.channel, itemType: post.itemType, publishedAt: post.publishedAt,
          title: post.title, author: post.author,
          // The distinct (direction, hedged) of the key's targets in the order of the assessment
          stances: targetsOf(post)
            .map((t) => ({ direction: t.stance.direction, hedged: t.stance.assertiveness === 'hedged' }))
            .filter((stance, at, all) => all.findIndex((other) => other.direction === stance.direction && other.hedged === stance.hedged) === at),
        })
        if (statement.stances.length === 2) twoStances++
      }
      if (named.length > 20) capped++
    }
    // At least one key has more posts than the card shows, and at least one post names its key in two stances.
    expect(capped).toBeGreaterThan(0)
    expect(twoStances).toBeGreaterThan(0)
    // The post of the feed that names pge twice (mixed, bullish and hedged) counts once, in other, and has two stances.
    const pge = (await ok(api, 'GET', `/api/targets/card?key=pge&period=30d&scope=${scope}`)) as Card
    const both = pge.statements.find((statement) => statement.postId === id(4, 101))
    expect(both?.stances).toEqual([{ direction: 'mixed', hedged: false }, { direction: 'bullish', hedged: true }])
    expect(pge.other).toBe(pge.posts)
    expect(pge.bullish + pge.bearish).toBe(0)
  })

  it('every last attempt carries at least one violation (AssessmentResult refuses none)', async () => {
    const api = await installMock()
    const page = (await ok(api, 'GET', '/api/admin/posts/failed')) as {
      items: { lastAttempt: { violations: unknown[] } | null }[]
    }
    const attempts = page.items.flatMap((item) => (item.lastAttempt ? [item.lastAttempt] : []))
    expect(attempts.length).toBeGreaterThan(0)
    for (const attempt of attempts) expect(attempt.violations.length).toBeGreaterThanOrEqual(1)
  })

  it('a provider error carries the call rule, like the API', async () => {
    const api = await installMock()
    const page = (await ok(api, 'GET', '/api/admin/posts/failed')) as {
      items: { lastAttempt: { failureClass: string; violations: { rule: string; path: string }[] } | null }[]
    }
    for (const item of page.items) {
      if (item.lastAttempt?.failureClass !== 'provider_error') continue
      expect(item.lastAttempt.violations.map(({ rule, path }) => [rule, path])).toEqual([['call', '$']])
    }
  })

  it('a source result ends inside the fetch step of its run', async () => {
    const api = await installMock()
    const { items } = await pages(api, PIPELINE_RUNS, 20)
    let checked = 0
    for (const run of items as {
      id: string
      steps: { step: string; startedAt: string; finishedAt: string | null }[]
      sourceResults: { source: string; finishedAt: string }[]
    }[]) {
      const fetch = run.steps.find((step) => step.step === 'fetch')
      if (!fetch?.finishedAt) continue
      for (const result of run.sourceResults) {
        expect(result.finishedAt >= fetch.startedAt, `${run.id} ${result.source} starts after its fetch`).toBe(true)
        expect(result.finishedAt <= fetch.finishedAt, `${run.id} ${result.source} ends after its fetch`).toBe(true)
        checked++
      }
    }
    expect(checked).toBeGreaterThan(30)
  })

  it('the raw data of a Reddit post names the post\'s channel as its subreddit, a Wykop post\'s is a Wykop entry', async () => {
    const api = await installMock()
    const { items } = await pages(api, '/api/posts', 50)
    let reddit = 0
    let wykop = 0
    for (const post of items as { id: string; source: string; channel: string }[]) {
      const raw = (await ok(api, 'GET', `/api/posts/${post.id}/raw`)) as Record<string, unknown>
      if (post.source === 'reddit') {
        expect(raw.subreddit, post.id).toBe(post.channel)
        expect(raw, post.id).not.toHaveProperty('slug')
        reddit++
      } else {
        expect(raw, post.id).toHaveProperty('slug')
        expect(raw, post.id).not.toHaveProperty('subreddit')
        wykop++
      }
    }
    expect(reddit).toBeGreaterThan(0)
    expect(wykop).toBeGreaterThan(0)
    const first = (await ok(api, 'GET', `/api/posts/${POST_REDDIT}/raw`)) as Record<string, unknown>
    expect(first.permalink).toMatch(/^\/r\//)
  })
})
