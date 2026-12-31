// What the visual tests screenshot (F-06), as data: the projects (theme × width), the views with their mock modes and
// the moment each one is ready, the catalogue's sections and the hover and focus states. views.spec.ts and
// kitchen-sink.spec.ts screenshot them, and the baselines guard (baselines.spec.ts) derives the expected files under
// visual/__screenshots__/<project>/ from the same tables and the same enumeration of the catalogue.
// playwright.visual.config.ts builds its projects and its dev server from here.
import { expect, type Locator, type Page } from '@playwright/test'
import type { MockModes } from '../src/contract/mockModes.ts'

/** The four projects: a baseline per view lives in visual/__screenshots__/<name>/. */
export const PROJECTS = [
  { name: 'light-375', colorScheme: 'light', width: 375, height: 812 },
  { name: 'dark-375', colorScheme: 'dark', width: 375, height: 812 },
  { name: 'light-1280', colorScheme: 'light', width: 1280, height: 720 },
  { name: 'dark-1280', colorScheme: 'dark', width: 1280, height: 720 },
] as const

export type ProjectName = (typeof PROJECTS)[number]['name']

/** The 375 px projects: the component catalogue and the states are screenshotted only there (PRD :330). */
export const NARROW_PROJECTS: readonly ProjectName[] = PROJECTS.filter((project) => project.width === 375)
  .map((project) => project.name)

/** The project of the single-project checks (the font guard, the baselines guard). */
export const GUARD_PROJECT: ProjectName = 'light-375'

/** vite dev, for /kitchen-sink (only under import.meta.env.DEV, so not in the production build). */
export const DEV_PORT = Number(process.env.E2E_DEV_PORT ?? 5173)
export const DEV_SERVER_URL = `http://localhost:${DEV_PORT}`

// Ids of dev/mock-api.js (its header): run 3 is the cron's finished night with the failed Reddit source, post 0 the
// first post of the list.
const RUN_3 = '00000000-0000-4000-8000-000100000003'
const POST_0 = '00000000-0000-4000-8000-000400000000'

// The list's first page, one day (2026-10-12): post n is variant n % 6 (e2e/feed.spec.ts), and the default scope leaves
// out the prefilter's variant 4 and the posts not investment related (n % 16 === 7), so the first 6 rows (posts 0–3, 5
// and 6) show every investment variant and the 7th is where the list's screenshot ends.
const POSTS_PAGE = 50
export const POSTS_SHOWN_ROWS = 6

// dev/mock-api.js: of the 165 posts, 24 of variant 5 have the target "Orlen", bullish: 27, less the 3 that are instead
// not investment related (e2e/feed.spec.ts). All 24 are from 11 and 12 October, so the range of those two days keeps
// them, and every one of them has "Zarząd" in its body, so the search "zarzad" keeps them too.
const ORLEN_BULLISH_POSTS = 24

// The scope "Wszystkie" on the same page: post 4 (the 5th row) is the prefilter's and post 7 (the 8th) the first not
// investment related one, so its screenshot ends at the 9th row with both kinds in it.
const POSTS_ALL_SHOWN_ROWS = 8

/** An option of the scope switch by the list's heading, named by its label and count ("Inwestycyjne 128"). */
function feedScopeOption(main: Locator, name: string): Locator {
  return main.getByRole('group', { name: 'Zakres postów', exact: true }).getByRole('button', { name, exact: true })
}

// dev/mock-api.js: with the tests' stopped clock only the period "30 dni" has targets, 11 of them on one page; the
// default "7 dni" has none (e2e/targets.spec.ts).
const TARGETS_30D = 11

/** The links of the catalogue's targets: each the header of its row. */
function targetLinks(main: Locator): Locator {
  return main.getByRole('table').getByRole('rowheader').getByRole('link')
}

// dev/mock-api.js with the stopped clock (FIXED_NOW, 20.10.2026; e2e/overview.spec.ts): yesterday, 19.10, the
// overview's default day, has no posts and 12.10 as its earlier day with posts; 12.10 has 60 investment posts of 78
// (Wykop 36, Reddit 24), 11 targets on one page of the table and 131 stances, the most discussed banki, CDR and PKO
// (13 posts each, all bullish; the name decides).
const OVERVIEW_DAY = '2026-10-12'
const OVERVIEW_TARGETS = 11

/** A region of the day's overview by its heading. */
function overviewRegion(main: Locator, name: string): Locator {
  return main.getByRole('region', { name, exact: true })
}

/** The links of the targets' names in the overview's table: each the header of its row. */
function overviewRowLinks(main: Locator): Locator {
  return overviewRegion(main, 'Wszystkie cele dnia').getByRole('rowheader').getByRole('link')
}

/** The overview's own content of 12.10 is there: the day in words, the counts of the switch and the table's rows. */
async function overviewTableLoaded(main: Locator): Promise<void> {
  await expect(main.getByRole('heading', { level: 1, name: 'Przegląd dnia', exact: true })).toBeVisible()
  await expect(main.getByText('poniedziałek, 12 października 2026', { exact: true })).toBeVisible()
  await expect(overviewRowLinks(main)).toHaveCount(OVERVIEW_TARGETS)
}

/** The rows of the list of posts: each row is one link in an item of its day's list. */
export function postRows(main: Locator): Locator {
  return main.getByRole('listitem').getByRole('link')
}

/** The markers of the applied filter over the list of posts. */
function filterChips(main: Locator): Locator {
  return main.getByRole('list', { name: 'Włączone filtry', exact: true })
}

/** The admin's pages are ready only with the bell's notifications in the header (its count is on the screenshot). */
async function bellLoaded(page: Page): Promise<void> {
  await expect(page.getByRole('banner').getByRole('button', { name: /^Powiadomienia, / })).toBeVisible()
}

/** The bar of the admin panel's parts (S-50). */
function adminParts(page: Page): Locator {
  return page.getByRole('main').getByRole('navigation', { name: 'Panel admina', exact: true })
}

/**
 * The admin panel's pages are ready only with the bar's count of the mock's 4 failed posts, and the focus on the
 * heading, which it takes once the part's first section is read (both are on the screenshot).
 */
async function adminPartsLoaded(page: Page): Promise<void> {
  await expect(adminParts(page).getByRole('link', { name: 'Nieudane posty 4', exact: true })).toBeVisible()
  await expect(page.getByRole('main').getByRole('heading', { level: 1, name: 'Panel admina' })).toBeFocused()
}

/** Every logged-in page is ready only with the date of the data in the bar (it sets the bar's height and its row). */
async function freshnessLoaded(page: Page): Promise<void> {
  await expect(page.getByRole('banner').getByText('Dane:', { exact: true })).toBeVisible()
}

export interface View {
  /** The baseline's file name, without .png. */
  name: string
  /** What breaks when this test is red: the test's name. */
  risk: string
  path: string
  modes: MockModes
  /** Resolves once the view shows all its data: nothing on it changes afterwards. */
  ready: (page: Page) => Promise<void>
  /**
   * Screenshot the page from its top to the top of this row of the list of posts (0-based), not the whole page; past
   * the page's last row, to the top of its pager.
   */
  clipToRow?: number
  /**
   * Screenshot only the window, not the whole page: a panel over the page fills the window (the design's screens are
   * the window's frame), and the page under it, inert and darkened, is the list's own baseline.
   */
  viewportOnly?: true
}

export const VIEWS: readonly View[] = [
  {
    name: 'view-login',
    risk: 'widok logowania nie zmienia wyglądu i nie łamie dostępności',
    path: '/login',
    modes: { AUTH: 'anonymous' },
    ready: async (page) => {
      const main = page.getByRole('main')
      await expect(main.getByRole('heading', { level: 1, name: 'Logowanie', exact: true })).toBeVisible()
      await expect(main.getByLabel('E-mail', { exact: true })).toBeVisible()
      await expect(main.getByLabel('Hasło', { exact: true })).toBeVisible()
    },
  },
  {
    name: 'view-activate',
    risk: 'widok aktywacji konta nie zmienia wyglądu i nie łamie dostępności',
    path: '/activate#token',
    modes: { AUTH: 'anonymous', ACTIVATION: 'valid' },
    ready: async (page) => {
      const main = page.getByRole('main')
      await expect(main.getByText('Ustaw hasło dla jan.kowalski@example.com.')).toBeVisible()
      // The form takes the focus once the link is checked (ActivateView.vue).
      await expect(main.getByLabel('Nowe hasło', { exact: true })).toBeFocused()
      await expect(main.getByLabel('Powtórz hasło', { exact: true })).toBeVisible()
    },
  },
  {
    name: 'view-login-error',
    risk: 'komunikat błędu logowania nie zmienia wyglądu i nie łamie dostępności',
    path: '/login',
    modes: { AUTH: 'anonymous', LOGIN: 'invalid' },
    // Submitted with Enter in the password field, never by a click: the pointer over the button would put its hover
    // into the baseline.
    ready: async (page) => {
      const main = page.getByRole('main')
      await expect(main.getByRole('heading', { level: 1, name: 'Logowanie', exact: true })).toBeVisible()
      await main.getByLabel('E-mail', { exact: true }).fill('jan.kowalski@example.com')
      const password = main.getByLabel('Hasło', { exact: true })
      await password.fill('zle-haslo')
      await password.press('Enter')
      await expect(main.getByRole('alert')).toHaveText('Nieprawidłowy e-mail lub hasło.')
    },
  },
  {
    name: 'view-activate-error',
    risk: 'błąd przy polu hasła aktywacji nie zmienia wyglądu i nie łamie dostępności',
    path: '/activate#token',
    modes: { AUTH: 'anonymous', ACTIVATION: 'valid' },
    // A too short password in both fields, submitted with Enter in the second one (not by a click, see above): the
    // problem is shown at the first field, which takes the focus back.
    ready: async (page) => {
      const main = page.getByRole('main')
      const password = main.getByLabel('Nowe hasło', { exact: true })
      await expect(password).toBeFocused()
      await password.fill('krotkie')
      const repeat = main.getByLabel('Powtórz hasło', { exact: true })
      await repeat.fill('krotkie')
      await repeat.press('Enter')
      await expect(main.getByText('Hasło musi mieć co najmniej 12 znaków.')).toBeVisible()
      await expect(password).toBeFocused()
    },
  },
  {
    name: 'view-overview',
    risk: 'przegląd dnia z klockami liczb, kartami celów dnia i tabelą nie zmienia wyglądu i nie łamie dostępności',
    path: `/?day=${OVERVIEW_DAY}`,
    modes: { AUTH: 'user' },
    // The first entry takes no focus (OverviewView.vue): nothing is focused on the screenshot.
    ready: async (page) => {
      const main = page.getByRole('main')
      await overviewTableLoaded(main)
      await expect(feedScopeOption(main, 'Inwestycyjne 60')).toHaveAttribute('aria-pressed', 'true')
      await expect(feedScopeOption(main, 'Wszystkie 78')).toBeVisible()
      await expect(main.getByRole('definition').first()).toContainText('Wykop 36, Reddit 24')
      await expect(main.getByRole('definition').nth(1)).toContainText('131 stanowisk autorów')
      await expect(overviewRegion(main, 'Najczęściej omawiane').getByRole('heading', { level: 3 })).toHaveText([
        'banki',
        'CDR',
        'PKO',
      ])
      await expect(main.getByRole('button', { name: 'Następny dzień', exact: true })).toBeEnabled()
      await expect(main.getByText('Wczytywanie…', { exact: true })).toHaveCount(0)
      await freshnessLoaded(page)
    },
  },
  {
    name: 'view-overview-empty',
    risk: 'pusty dzień przeglądu z „Pokaż ostatni dzień z danymi” nie zmienia wyglądu i nie łamie dostępności',
    path: '/',
    modes: { AUTH: 'user' },
    // The default day, yesterday (19.10), has no posts: the empty state with the way to 12.10, no table, and "Następny
    // dzień" off on yesterday.
    ready: async (page) => {
      const main = page.getByRole('main')
      await expect(main.getByText('poniedziałek, 19 października 2026', { exact: true })).toBeVisible()
      await expect(main.getByRole('heading', { level: 2, name: 'Brak postów z tego dnia', exact: true })).toBeVisible()
      await expect(main.getByRole('button', { name: 'Pokaż ostatni dzień z danymi', exact: true })).toBeVisible()
      await expect(main.getByRole('button', { name: 'Następny dzień', exact: true })).toBeDisabled()
      await expect(feedScopeOption(main, 'Inwestycyjne 0')).toBeEnabled()
      await freshnessLoaded(page)
    },
  },
  {
    name: 'view-overview-loading',
    risk: 'szkielet ładowania przeglądu dnia nie zmienia wyglądu i nie łamie dostępności',
    path: `/?day=${OVERVIEW_DAY}`,
    modes: { AUTH: 'user', OVERVIEW: 'loading' },
    // Only the overview's answer hangs in this mode: the tiles and the cards of the day are skeletons, the table has its
    // rows.
    ready: async (page) => {
      const main = page.getByRole('main')
      await overviewTableLoaded(main)
      await expect(main.getByRole('term')).toHaveText(['Posty', 'Cele ze stanowiskiem', 'Wzrostowe', 'Spadkowe', 'Pozostałe'])
      await expect(overviewRegion(main, 'Najczęściej omawiane')).toHaveAttribute('aria-busy', 'true')
      // The switch has no counts until the overview is there.
      await expect(feedScopeOption(main, 'Inwestycyjne')).toBeDisabled()
      await expect(feedScopeOption(main, 'Wszystkie')).toBeDisabled()
      await freshnessLoaded(page)
    },
  },
  {
    name: 'view-overview-error',
    risk: 'błąd przeglądu dnia z ponowieniem przy działającej tabeli nie zmienia wyglądu i nie łamie dostępności',
    path: `/?day=${OVERVIEW_DAY}`,
    modes: { AUTH: 'user', OVERVIEW: 'error' },
    ready: async (page) => {
      const main = page.getByRole('main')
      await overviewTableLoaded(main)
      await expect(
        main.getByRole('alert').getByRole('heading', { level: 2, name: 'Nie udało się wczytać przeglądu dnia', exact: true }),
      ).toBeVisible()
      await freshnessLoaded(page)
    },
  },
  {
    name: 'view-overview-target',
    risk: 'karta celu dnia nad przeglądem nie zmienia wyglądu i nie łamie dostępności',
    path: `/day/banki?day=${OVERVIEW_DAY}`,
    modes: { AUTH: 'user' },
    // The card of the day's most discussed target (e2e/overview.spec.ts): the panel over the overview with the row
    // selected. The table under it is loaded too, so the bar has the target's place in it ("1 z 11", "Poprzedni cel"
    // off) and the day, and the panel has the focus on its name.
    ready: async (page) => {
      const dialog = page.getByRole('dialog', { name: 'banki', exact: true })
      await expect(dialog.getByRole('heading', { level: 2, name: 'banki', exact: true })).toBeFocused()
      await expect(dialog.getByRole('img', { name: 'Stanowiska wobec banki: 13 wzrostowych, 0 spadkowych, 0 pozostałych', exact: true }))
        .toBeVisible()
      await expect(dialog.getByText(`Cel 1 z ${OVERVIEW_TARGETS}`, { exact: true })).toBeVisible()
      await expect(dialog.getByRole('button', { name: 'Poprzedni cel', exact: true })).toBeDisabled()
      await expect(dialog.getByText('Pokazano 13 z 13 z tego dnia', { exact: true })).toBeVisible()
      const main = page.getByRole('main')
      await expect(overviewRowLinks(main)).toHaveCount(OVERVIEW_TARGETS)
      await expect(overviewRowLinks(main).filter({ hasText: 'banki' })).toHaveAttribute('aria-current', 'true')
      await freshnessLoaded(page)
    },
    viewportOnly: true,
  },
  {
    name: 'view-posts',
    risk: 'lista postów nie zmienia wyglądu i nie łamie dostępności',
    path: '/posts',
    modes: { AUTH: 'user' },
    ready: async (page) => {
      const main = page.getByRole('main')
      await expect(postRows(main)).toHaveCount(POSTS_PAGE)
      await expect(feedScopeOption(main, 'Inwestycyjne 128')).toHaveAttribute('aria-pressed', 'true')
      await expect(feedScopeOption(main, 'Wszystkie 165')).toBeVisible()
      await freshnessLoaded(page)
    },
    clipToRow: POSTS_SHOWN_ROWS,
  },
  {
    name: 'view-posts-all',
    risk: 'lista wszystkich postów z nieinwestycyjnymi i odsianymi nie zmienia wyglądu i nie łamie dostępności',
    path: '/posts?scope=all',
    modes: { AUTH: 'user' },
    ready: async (page) => {
      const main = page.getByRole('main')
      await expect(postRows(main)).toHaveCount(POSTS_PAGE)
      await expect(feedScopeOption(main, 'Wszystkie 165')).toHaveAttribute('aria-pressed', 'true')
      await expect(feedScopeOption(main, 'Inwestycyjne 128')).toBeVisible()
      // Both kinds left out of the default scope are in the screenshot's rows.
      await expect(postRows(main).nth(4)).toContainText('za mało treści')
      await expect(postRows(main).nth(7)).toContainText('nie inwestycyjny')
      await freshnessLoaded(page)
    },
    clipToRow: POSTS_ALL_SHOWN_ROWS,
  },
  {
    name: 'view-posts-loading',
    risk: 'szkielet ładowania listy nie zmienia wyglądu i nie łamie dostępności',
    path: '/posts',
    modes: { AUTH: 'user', MODE: 'loading' },
    // The skeleton's text for assistive technology: the list's aria-busy has no role to find it by (as in E2E).
    ready: async (page) => {
      const main = page.getByRole('main')
      await expect(main.getByText('Wczytywanie…', { exact: true })).toBeVisible()
      // The switch has no counts until the list is there.
      await expect(feedScopeOption(main, 'Inwestycyjne')).toBeDisabled()
      await expect(feedScopeOption(main, 'Wszystkie')).toBeDisabled()
      await freshnessLoaded(page)
    },
  },
  {
    name: 'view-posts-empty',
    risk: 'pusty wynik filtra listy nie zmienia wyglądu i nie łamie dostępności',
    path: '/posts?q=zzz',
    modes: { AUTH: 'user' },
    ready: async (page) => {
      const main = page.getByRole('main')
      await expect(main.getByRole('heading', { level: 2, name: 'Brak postów dla tych filtrów', exact: true })).toBeVisible()
      await expect(feedScopeOption(main, 'Inwestycyjne 0')).toBeEnabled()
      await expect(
        filterChips(main).getByRole('button', { name: 'Usuń filtr: Spółka lub temat: zzz', exact: true }),
      ).toBeVisible()
      await freshnessLoaded(page)
    },
  },
  {
    name: 'view-posts-filters',
    risk: 'pole wyszukiwania ze słowami i otwarty panel filtrów z zakresem dat, kolejnością i znacznikami nie zmienia wyglądu i nie łamie dostępności',
    path: '/posts?search=zarzad&q=orlen&from=2026-10-11&to=2026-10-12&order=oldest',
    modes: { AUTH: 'user' },
    // The filter in the address (the words of the search, a part of a target typed in "Spółka lub temat" and a range of
    // days, as in the design's prototype, and the order "od najstarszych", S-54), the words in the search field, the
    // markers over the list, and the panel opened by a click on "Filtry: 2" (neither the search nor the order is
    // counted): the pointer then leaves for the window's corner, so no hover is on the screenshot (and a click gives no
    // focus ring).
    ready: async (page) => {
      const main = page.getByRole('main')
      await expect(postRows(main)).toHaveCount(ORLEN_BULLISH_POSTS)
      await expect(feedScopeOption(main, `Inwestycyjne ${ORLEN_BULLISH_POSTS}`)).toBeEnabled()
      await expect(main.getByRole('searchbox', { name: 'Szukaj w postach', exact: true })).toHaveValue('zarzad')
      await expect(filterChips(main).getByRole('button', { name: /^Usuń filtr: / })).toHaveText([
        'Szukaj: zarzad',
        'Spółka lub temat: orlen',
        '11.10–12.10.2026',
        'Kolejność: od najstarszych',
      ])
      await freshnessLoaded(page)
      await waitForFonts(page)
      const toggle = main.getByRole('button', { name: 'Filtry: 2', exact: true })
      await toggle.click()
      await page.mouse.move(0, 0)
      await expect(toggle).toHaveAttribute('aria-expanded', 'true')
      const panel = main.getByRole('group', { name: 'Filtry', exact: true })
      await expect(panel.getByLabel('Spółka lub temat', { exact: true })).toHaveValue('orlen')
      await expect(panel.getByLabel('Od', { exact: true })).toHaveValue('2026-10-11')
      await expect(panel.getByLabel('Do', { exact: true })).toHaveValue('2026-10-12')
      await expect(panel.getByRole('combobox', { name: 'Kolejność', exact: true })).toHaveValue('oldest')
      await expect(panel.getByRole('button', { name: 'Filtruj', exact: true })).toBeVisible()
    },
    viewportOnly: true,
  },
  {
    name: 'view-posts-error',
    risk: 'błąd listy z ponowieniem nie zmienia wyglądu i nie łamie dostępności',
    path: '/posts',
    modes: { AUTH: 'user', MODE: 'error' },
    ready: async (page) => {
      const main = page.getByRole('main')
      await expect(
        main.getByRole('alert').getByRole('heading', { level: 2, name: 'Nie udało się wczytać postów', exact: true }),
      ).toBeVisible()
      await freshnessLoaded(page)
    },
  },
  {
    name: 'view-post',
    risk: 'panel posta nad listą nie zmienia wyglądu i nie łamie dostępności',
    path: `/posts/${POST_0}`,
    modes: { AUTH: 'user' },
    // The post of the list's first row: the panel over the list with the row selected. The list under it is loaded too,
    // so the bar has the post's place in it ("Poprzedni post" off on the first post), and the panel has the focus on its
    // title.
    ready: async (page) => {
      const dialog = page.getByRole('dialog', { name: 'Wpis użytkownika uzytkownik0', exact: true })
      await expect(dialog.getByRole('heading', { level: 2, name: 'Wpis użytkownika uzytkownik0', exact: true })).toBeFocused()
      await expect(dialog.getByRole('heading', { level: 3, name: 'Ocena', exact: true })).toBeVisible()
      await expect(dialog.getByRole('heading', { level: 4, name: 'CDR', exact: true })).toBeVisible()
      await expect(dialog.getByText('Post 1 z 128', { exact: true })).toBeVisible()
      await expect(dialog.getByRole('button', { name: 'Poprzedni post', exact: true })).toBeDisabled()
      const main = page.getByRole('main')
      await expect(postRows(main)).toHaveCount(POSTS_PAGE)
      await expect(postRows(main).first()).toHaveAttribute('aria-current', 'true')
      await freshnessLoaded(page)
    },
    viewportOnly: true,
  },
  {
    name: 'view-targets',
    risk: 'katalog celów z tabelą i paskami proporcji nie zmienia wyglądu i nie łamie dostępności',
    path: '/targets?period=30d',
    modes: { AUTH: 'user' },
    ready: async (page) => {
      const main = page.getByRole('main')
      await expect(targetLinks(main)).toHaveCount(TARGETS_30D)
      await expect(feedScopeOption(main, 'Inwestycyjne 128')).toHaveAttribute('aria-pressed', 'true')
      await expect(feedScopeOption(main, 'Wszystkie 165')).toBeVisible()
      await expect(main.getByText(`${TARGETS_30D} celów w postach z ostatnich 30 dni`, { exact: true })).toBeVisible()
      await freshnessLoaded(page)
    },
  },
  {
    name: 'view-target',
    risk: 'karta celu nad katalogiem nie zmienia wyglądu i nie łamie dostępności',
    path: '/targets/orlen?period=30d',
    modes: { AUTH: 'user' },
    // The card of Orlen (e2e/target.spec.ts): the panel over the catalogue with the row selected. The catalogue under it
    // is loaded too, so the bar has the target's place in it ("7 z 11"), and the panel has the focus on its name.
    ready: async (page) => {
      const dialog = page.getByRole('dialog', { name: 'Orlen', exact: true })
      await expect(dialog.getByRole('heading', { level: 2, name: 'Orlen', exact: true })).toBeFocused()
      await expect(dialog.getByRole('img', { name: 'Stanowiska wobec Orlen: 24 wzrostowe, 0 spadkowych, 0 pozostałych', exact: true }))
        .toBeVisible()
      await expect(dialog.getByText(`Cel 7 z ${TARGETS_30D}`, { exact: true })).toBeVisible()
      await expect(dialog.getByText('Pokazano 20 z 24', { exact: true })).toBeVisible()
      const main = page.getByRole('main')
      await expect(targetLinks(main)).toHaveCount(TARGETS_30D)
      await expect(targetLinks(main).filter({ hasText: 'Orlen' })).toHaveAttribute('aria-current', 'true')
      await freshnessLoaded(page)
    },
    viewportOnly: true,
  },
  {
    name: 'view-targets-empty',
    risk: 'pusty katalog celów domyślnego okresu nie zmienia wyglądu i nie łamie dostępności',
    path: '/targets',
    modes: { AUTH: 'user' },
    ready: async (page) => {
      const main = page.getByRole('main')
      await expect(main.getByRole('heading', { level: 2, name: 'Brak celów w tym okresie', exact: true })).toBeVisible()
      await expect(main.getByRole('button', { name: 'Pokaż 30 dni', exact: true })).toBeVisible()
      await expect(feedScopeOption(main, 'Inwestycyjne 0')).toBeEnabled()
      await freshnessLoaded(page)
    },
  },
  {
    name: 'view-targets-loading',
    risk: 'szkielet ładowania katalogu celów nie zmienia wyglądu i nie łamie dostępności',
    path: '/targets?period=30d',
    modes: { AUTH: 'user', MODE: 'loading' },
    ready: async (page) => {
      const main = page.getByRole('main')
      await expect(main.getByText('Wczytywanie…', { exact: true })).toBeVisible()
      // The switch has no counts until the catalogue is there.
      await expect(feedScopeOption(main, 'Inwestycyjne')).toBeDisabled()
      await expect(feedScopeOption(main, 'Wszystkie')).toBeDisabled()
      await freshnessLoaded(page)
    },
  },
  {
    name: 'view-targets-error',
    risk: 'błąd katalogu celów z ponowieniem nie zmienia wyglądu i nie łamie dostępności',
    path: '/targets?period=30d',
    modes: { AUTH: 'user', MODE: 'error' },
    ready: async (page) => {
      const main = page.getByRole('main')
      await expect(
        main.getByRole('alert').getByRole('heading', { level: 2, name: 'Nie udało się wczytać celów', exact: true }),
      ).toBeVisible()
      await freshnessLoaded(page)
    },
  },
  {
    name: 'view-admin',
    risk: 'część „Przebiegi” panelu admina nie zmienia wyglądu i nie łamie dostępności',
    path: '/admin',
    modes: { AUTH: 'admin' },
    // As e2e/admin.spec.ts: every section of the part with its data, none still loading, and the bar's count.
    ready: async (page) => {
      const main = page.getByRole('main')
      const region = (name: string) => main.getByRole('region', { name, exact: true })
      for (const name of ['Nowy przebieg', 'Dni bez danych', 'Ostatnie przebiegi']) {
        await expect(main.getByRole('heading', { level: 2, name, exact: true })).toBeVisible()
      }
      await expect(region('Nowy przebieg').getByRole('checkbox')).toHaveCount(2)
      await expect(region('Dni bez danych').getByRole('button', { name: /^Wpisz do formularza: / }).first()).toBeVisible()
      await expect(region('Ostatnie przebiegi').getByRole('table')).toBeVisible()
      await expect(region('Ostatnie przebiegi').getByRole('link', { name: /^Szczegóły przebiegu z / })).toHaveCount(20)
      await adminPartsLoaded(page)
      await expect(main.getByText('Wczytywanie…', { exact: true })).toHaveCount(0)
      await bellLoaded(page)
      await freshnessLoaded(page)
    },
  },
  {
    name: 'view-admin-loading',
    risk: 'szkielety sekcji panelu admina nie zmieniają wyglądu i nie łamią dostępności',
    path: '/admin',
    modes: { AUTH: 'admin', MODE: 'loading' },
    // Every admin call hangs in this mode, the bell's and the bar's count too: only the bell's button is there (no
    // count), not `bellLoaded`, and the bar has no count.
    ready: async (page) => {
      const main = page.getByRole('main')
      for (const name of ['Nowy przebieg', 'Dni bez danych', 'Ostatnie przebiegi']) {
        await expect(main.getByRole('region', { name, exact: true })).toHaveAttribute('aria-busy', 'true')
      }
      await expect(main.getByRole('button', { name: 'Odśwież', exact: true })).toBeDisabled()
      await expect(adminParts(page).getByRole('link', { name: 'Nieudane posty', exact: true })).toBeVisible()
      await expect(page.getByRole('banner').getByRole('button', { name: /^Powiadomienia/ })).toBeVisible()
      await freshnessLoaded(page)
    },
  },
  {
    name: 'view-admin-empty',
    risk: 'pusta część „Nieudane posty” panelu admina nie zmienia wyglądu i nie łamie dostępności',
    path: '/admin/posts',
    modes: { AUTH: 'admin', MODE: 'empty' },
    // No failed post: the bar has no count. The heading takes the focus once the list is read: it is on the shot.
    ready: async (page) => {
      const main = page.getByRole('main')
      await expect(main.getByText('Brak nieudanych postów', { exact: true })).toBeVisible()
      await expect(adminParts(page).getByRole('link', { name: 'Nieudane posty', exact: true })).toBeVisible()
      await expect(main.getByRole('heading', { level: 1, name: 'Panel admina' })).toBeFocused()
      await expect(main.getByText('Wczytywanie…', { exact: true })).toHaveCount(0)
      await bellLoaded(page)
      await freshnessLoaded(page)
    },
  },
  {
    name: 'view-admin-error',
    risk: 'błąd części „Jakość ocen” panelu admina nie zmienia wyglądu i nie łamie dostępności',
    path: '/admin/quality',
    modes: { AUTH: 'admin', QUALITY: 'error' },
    ready: async (page) => {
      const main = page.getByRole('main')
      await expect(main.getByRole('region', { name: 'Jakość ocen (7 dni)', exact: true }).getByRole('alert'))
        .toContainText('Nie udało się wczytać jakości ocen')
      await adminPartsLoaded(page)
      await expect(main.getByText('Wczytywanie…', { exact: true })).toHaveCount(0)
      await bellLoaded(page)
      await freshnessLoaded(page)
    },
  },
  {
    name: 'view-admin-quality',
    risk: 'część „Jakość ocen” panelu admina nie zmienia wyglądu i nie łamie dostępności',
    path: '/admin/quality',
    modes: { AUTH: 'admin' },
    ready: async (page) => {
      const main = page.getByRole('main')
      const quality = main.getByRole('region', { name: 'Jakość ocen (7 dni)', exact: true })
      await expect(quality.getByRole('heading', { level: 3 })).toHaveText(['Wykop', 'Reddit'])
      await expect(quality.getByRole('img', { name: /^Nieudane próby oceny: / })).toHaveCount(2)
      await expect(quality.getByRole('img', { name: /^Tezy w innym języku niż post: / })).toHaveCount(2)
      await expect(quality.getByRole('img', { name: /^Kanał jako cel: / })).toHaveCount(2)
      await adminPartsLoaded(page)
      await expect(main.getByText('Wczytywanie…', { exact: true })).toHaveCount(0)
      await bellLoaded(page)
      await freshnessLoaded(page)
    },
  },
  {
    name: 'view-admin-posts',
    risk: 'część „Nieudane posty” panelu admina nie zmienia wyglądu i nie łamie dostępności',
    path: '/admin/posts',
    modes: { AUTH: 'admin' },
    ready: async (page) => {
      const main = page.getByRole('main')
      const failed = main.getByRole('region', { name: 'Nieudane posty', exact: true })
      await expect(failed.getByRole('table')).toBeVisible()
      await expect(failed.getByRole('checkbox')).toHaveCount(4)
      await adminPartsLoaded(page)
      await expect(main.getByText('Wczytywanie…', { exact: true })).toHaveCount(0)
      await bellLoaded(page)
      await freshnessLoaded(page)
    },
  },
  {
    name: 'view-run',
    risk: 'strona przebiegu nie zmienia wyglądu i nie łamie dostępności',
    path: `/admin/runs/${RUN_3}`,
    modes: { AUTH: 'admin' },
    ready: async (page) => {
      const main = page.getByRole('main')
      // Run 3 is the cron's night of 16.10, created at 00:30 UTC (dev/mock-api.js): 02:30 in Warsaw.
      const title = main.getByRole('heading', { level: 1, name: 'Przebieg z 16.10.2026, 02:30', exact: true })
      await expect(title).toBeVisible()
      await expect(main.getByText('Wymaga uwagi:', { exact: true })).toBeVisible()
      await expect(main.getByRole('heading', { level: 2, name: 'Liczniki', exact: true })).toBeVisible()
      await expect(main.getByRole('heading', { level: 2, name: 'Wynik per źródło', exact: true })).toBeVisible()
      await expect(main.getByRole('heading', { level: 2, name: 'Kroki', exact: true })).toBeVisible()
      await bellLoaded(page)
      await freshnessLoaded(page)
    },
  },
]

/** The component catalogue, served by vite dev only. */
export const CATALOG_URL = `${DEV_SERVER_URL}/kitchen-sink`

/** Opens the catalogue (the test's mock answers the router's /api/auth/me) and waits for its heading. */
export async function openCatalog(page: Page): Promise<Locator> {
  await page.goto(CATALOG_URL)
  const main = page.getByRole('main')
  await expect(main.getByRole('heading', { level: 1, name: 'Kitchen sink', exact: true })).toBeVisible()
  return main
}

/**
 * Waits until the fonts the page asked for are loaded (font-display: swap draws a fallback first, whose metrics move
 * content and controls). Call it after the text is visible, before a screenshot, a measurement or a hover or focus.
 */
export async function waitForFonts(page: Page): Promise<void> {
  await page.evaluate(() => document.fonts.ready)
}

/** A section's file name part: lower-case ASCII, Polish letters without their marks, spaces as `-`. */
export function slug(name: string): string {
  const text = name
    .toLowerCase()
    .replaceAll('ł', 'l')
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .replace(/\s+/g, '-')
  if (!/^[a-z0-9-]+$/.test(text)) throw new Error(`nazwa sekcji „${name}” nie daje sluga z małych liter ASCII: „${text}”`)
  return text
}

export interface CatalogSection {
  name: string
  slug: string
  region: Locator
}

/**
 * The catalogue's sections, each a region named by its level-2 heading, in page order. Enumerated by the headings, not
 * by every region: the bell's open panels are regions too („Powiadomienia”), and a post card's heading is a level-2
 * heading inside its article, not a section's. A new section gets its baseline by itself; two sections with one slug
 * are an error (they would share a file).
 */
export async function catalogSections(main: Locator): Promise<CatalogSection[]> {
  const headings = await main.getByRole('heading', { level: 2 }).allTextContents()
  const cardHeadings = await main.getByRole('article').getByRole('heading', { level: 2 }).allTextContents()
  const names = headings.map((heading) => heading.trim())
  for (const cardHeading of cardHeadings) {
    const index = names.indexOf(cardHeading.trim())
    if (index < 0) throw new Error(`nagłówek karty „${cardHeading}” nie jest nagłówkiem poziomu 2 w main`)
    names.splice(index, 1)
  }

  const sections = names.map((name) => ({ name, slug: slug(name), region: main.getByRole('region', { name, exact: true }) }))
  const slugs = sections.map((section) => section.slug)
  const repeated = slugs.filter((value, index) => slugs.indexOf(value) !== index)
  if (repeated.length > 0) throw new Error(`dwie sekcje katalogu mają ten sam slug: ${[...new Set(repeated)].join(', ')}`)
  for (const section of sections) await expect(section.region, `region sekcji „${section.name}”`).toHaveCount(1)
  return sections
}

/** The states a control's style has beside its default one: the pointer over it, the keyboard's focus ring. */
export type ControlState = 'hover' | 'focus'

/** A hover or focus state of a shared control on /kitchen-sink: its baseline is its region's screenshot. */
export interface State {
  /** The baseline's file name, without .png. */
  name: string
  /** What breaks when this test is red: the test's name. */
  risk: string
  /** The catalogue section (its level-2 heading) the control is in. */
  region: string
  /** The control, by role and name, inside its region. */
  control: (region: Locator) => Locator
  state: ControlState
  /** The control is a toggle of the theme: before the screenshot it is pressed exactly in the dark projects. */
  pressedByTheme?: true
}

/**
 * The navigation's link that is not the current one, in the bar of the administrator (the first variant of „Pasek
 * aplikacji”): the four bars of the section share their link names, so the bar is found by its title, not by `nth`.
 */
function navigationLink(region: Locator): Locator {
  return region
    .getByRole('listitem')
    .filter({ hasText: 'Administrator z dzwonkiem' })
    .getByRole('navigation', { name: 'Główna', exact: true })
    .getByRole('link', { name: 'Panel admina', exact: true })
}

/**
 * A part of the admin panel that is not the current one, in the bar whose sample has the count (the first variant of
 * „Części panelu admina”): both bars of the section share their link names, so the bar is found by its title.
 */
function adminPartLink(name: string): (region: Locator) => Locator {
  return (region) =>
    region
      .getByRole('listitem')
      .filter({ hasText: 'Bieżące Przebiegi, licznik nieudanych postów' })
      .getByRole('navigation', { name: 'Panel admina', exact: true })
      .getByRole('link', { name, exact: true })
}

/**
 * The option not chosen in the default switch of „Przełącznik zakresu”: the section's groups share their option names,
 * so the group is found by its own name.
 */
function scopeOption(region: Locator): Locator {
  return region
    .getByRole('group', { name: 'Zakres postów', exact: true })
    .getByRole('button', { name: 'Wszystkie 165', exact: true })
}

/**
 * The button „Szukaj” of the closed filter without a filter (the variant „Zamknięte, bez filtrów” of „Filtry”): every
 * sample of the section has its own, so the sample is found by its title.
 */
function searchButton(region: Locator): Locator {
  return region
    .getByRole('listitem')
    .filter({ hasText: 'Zamknięte, bez filtrów' })
    .getByRole('button', { name: 'Szukaj', exact: true })
}

/**
 * The option not chosen in the working group of „Grupa opcji”: the section's groups share their option names, so the
 * group is found by its own name.
 */
function groupOption(region: Locator): Locator {
  return region.getByRole('group', { name: 'Okres', exact: true }).getByRole('button', { name: '30 dni', exact: true })
}

/**
 * "Usuń" of the first read notification in the open list of „Dzwoneczek”: other samples of the section have the button
 * too, so the sample is found by its title.
 */
function dismissButton(region: Locator): Locator {
  return region
    .getByRole('listitem')
    .filter({ hasText: 'Otwarty z listą' })
    .getByRole('button', { name: 'Usuń powiadomienie: zakres dat, 15.10.2026, 03:30', exact: true })
}

/**
 * A cell of a run's row in the runs table of „Tabela”, in its second column, which is in the frame at 375 px: the
 * pointer over it is over the row, and the frame does not scroll sideways to bring it into view.
 */
function runRowCell(region: Locator): Locator {
  return region
    .getByRole('table', { name: 'Ostatnie przebiegi, od najnowszego', exact: true })
    .getByRole('cell', { name: 'ponowienie resztek', exact: true })
}

// The catalogue gives each control of a state its own accessible name within its region (no `nth`): the primary and the
// plain button, the icon-only one, the link, the e-mail and search fields, the theme toggle and (below) the scope
// switch's option, the option group's option, the button „Szukaj” of the filter, the bar's link, the admin panel's parts
// and a cell of a table's row.
export const STATES: readonly State[] = [
  {
    name: 'state-przycisk-primary-hover',
    risk: 'hover przycisku głównego nie zmienia wyglądu',
    region: 'Przycisk',
    control: (region) => region.getByRole('button', { name: 'Uruchom', exact: true }),
    state: 'hover',
  },
  {
    name: 'state-przycisk-primary-focus',
    risk: 'pierścień fokusu przycisku głównego nie zmienia wyglądu',
    region: 'Przycisk',
    control: (region) => region.getByRole('button', { name: 'Uruchom', exact: true }),
    state: 'focus',
  },
  {
    name: 'state-przycisk-secondary-hover',
    risk: 'hover przycisku zwykłego nie zmienia wyglądu',
    region: 'Przycisk',
    control: (region) => region.getByRole('button', { name: 'Wyczyść filtry', exact: true }),
    state: 'hover',
  },
  {
    name: 'state-przycisk-secondary-focus',
    risk: 'pierścień fokusu przycisku zwykłego nie zmienia wyglądu',
    region: 'Przycisk',
    control: (region) => region.getByRole('button', { name: 'Wyczyść filtry', exact: true }),
    state: 'focus',
  },
  {
    name: 'state-przycisk-icon-hover',
    risk: 'hover przycisku z samą ikoną nie zmienia wyglądu',
    region: 'Przycisk',
    control: (region) => region.getByRole('button', { name: 'Następny post', exact: true }),
    state: 'hover',
  },
  {
    name: 'state-przycisk-icon-focus',
    risk: 'pierścień fokusu przycisku z samą ikoną nie zmienia wyglądu',
    region: 'Przycisk',
    control: (region) => region.getByRole('button', { name: 'Następny post', exact: true }),
    state: 'focus',
  },
  {
    name: 'state-odnosnik-hover',
    risk: 'hover odnośnika (grubsze podkreślenie) nie zmienia wyglądu',
    region: 'Odnośnik',
    control: (region) => region.getByRole('link', { name: 'Wszystkie posty o KGHM', exact: true }),
    state: 'hover',
  },
  {
    name: 'state-odnosnik-focus',
    risk: 'pierścień fokusu odnośnika nie zmienia wyglądu',
    region: 'Odnośnik',
    control: (region) => region.getByRole('link', { name: 'Wszystkie posty o KGHM', exact: true }),
    state: 'focus',
  },
  {
    name: 'state-pola-email-hover',
    risk: 'hover pola tekstowego (ciemniejsza krawędź) nie zmienia wyglądu',
    region: 'Pola',
    control: (region) => region.getByRole('textbox', { name: 'E-mail', exact: true }),
    state: 'hover',
  },
  {
    name: 'state-pola-email-focus',
    risk: 'pierścień fokusu pola tekstowego nie zmienia wyglądu',
    region: 'Pola',
    control: (region) => region.getByRole('textbox', { name: 'E-mail', exact: true }),
    state: 'focus',
  },
  {
    name: 'state-pola-search-focus',
    risk: 'pierścień fokusu pola wyszukiwania nie zmienia wyglądu',
    region: 'Pola',
    control: (region) => region.getByRole('searchbox', { name: 'Puste', exact: true }),
    state: 'focus',
  },
  {
    name: 'state-motyw-hover',
    risk: 'hover przycisku motywu nie zmienia wyglądu',
    region: 'Motyw',
    control: (region) => region.getByRole('button', { name: 'Ciemny motyw', exact: true }),
    state: 'hover',
    pressedByTheme: true,
  },
  {
    name: 'state-motyw-focus',
    risk: 'pierścień fokusu przycisku motywu nie zmienia wyglądu',
    region: 'Motyw',
    control: (region) => region.getByRole('button', { name: 'Ciemny motyw', exact: true }),
    state: 'focus',
    pressedByTheme: true,
  },
  {
    name: 'state-przelacznik-hover',
    risk: 'hover niewybranej opcji przełącznika zakresu nie zmienia wyglądu',
    region: 'Przełącznik zakresu',
    control: scopeOption,
    state: 'hover',
  },
  {
    name: 'state-przelacznik-focus',
    risk: 'pierścień fokusu niewybranej opcji przełącznika zakresu nie zmienia wyglądu',
    region: 'Przełącznik zakresu',
    control: scopeOption,
    state: 'focus',
  },
  {
    name: 'state-grupa-opcji-hover',
    risk: 'hover niewybranej opcji grupy opcji nie zmienia wyglądu',
    region: 'Grupa opcji',
    control: groupOption,
    state: 'hover',
  },
  {
    name: 'state-grupa-opcji-focus',
    risk: 'pierścień fokusu niewybranej opcji grupy opcji nie zmienia wyglądu',
    region: 'Grupa opcji',
    control: groupOption,
    state: 'focus',
  },
  {
    name: 'state-dzwoneczek-usun-hover',
    risk: 'hover „Usuń” przy powiadomieniu nie zmienia wyglądu',
    region: 'Dzwoneczek',
    control: dismissButton,
    state: 'hover',
  },
  {
    name: 'state-dzwoneczek-usun-focus',
    risk: 'pierścień fokusu „Usuń” przy powiadomieniu nie zmienia wyglądu',
    region: 'Dzwoneczek',
    control: dismissButton,
    state: 'focus',
  },
  {
    name: 'state-filtry-przycisk-hover',
    risk: 'hover przycisku „Filtry” nie zmienia wyglądu',
    region: 'Filtry',
    control: (region) => region.getByRole('button', { name: 'Filtry', exact: true }),
    state: 'hover',
  },
  {
    name: 'state-filtry-szukaj-focus',
    risk: 'pierścień fokusu przycisku „Szukaj” obok dużego pola nie zmienia wyglądu',
    region: 'Filtry',
    control: searchButton,
    state: 'focus',
  },
  {
    name: 'state-filtry-znacznik-focus',
    risk: 'pierścień fokusu znacznika filtra nie zmienia wyglądu',
    region: 'Filtry',
    // The target's key from a card, a marker of the kitchen sink's first sample (`twoKeyFilter`), the only "Cel: orlen".
    control: (region) => region.getByRole('button', { name: 'Usuń filtr: Cel: orlen', exact: true }),
    state: 'focus',
  },
  {
    name: 'state-nawigacja-hover',
    risk: 'hover pozycji nawigacji w pasku nie zmienia wyglądu',
    region: 'Pasek aplikacji',
    control: navigationLink,
    state: 'hover',
  },
  {
    name: 'state-nawigacja-focus',
    risk: 'pierścień fokusu pozycji nawigacji w pasku nie zmienia wyglądu',
    region: 'Pasek aplikacji',
    control: navigationLink,
    state: 'focus',
  },
  {
    name: 'state-czesci-panelu-admina-hover',
    risk: 'hover części panelu admina nie zmienia wyglądu',
    region: 'Części panelu admina',
    control: adminPartLink('Jakość ocen'),
    state: 'hover',
  },
  {
    name: 'state-czesci-panelu-admina-focus',
    risk: 'pierścień fokusu części panelu admina z licznikiem nie zmienia wyglądu',
    region: 'Części panelu admina',
    control: adminPartLink('Nieudane posty 7'),
    state: 'focus',
  },
  {
    name: 'state-tabela-wiersz-hover',
    risk: 'hover wiersza tabeli nie zmienia wyglądu',
    region: 'Tabela',
    control: runRowCell,
    state: 'hover',
  },
]
