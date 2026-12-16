// Smoke of the list of posts (F-05): the list under /posts in the frames of its days, its filter under the button
// "Filtry" and in the address with its markers over the list (S-51), its range of days of publication (S-55), the search
// in the title and body in the field "Szukaj w postach" (S-56), the order of the list in the panel's field "Kolejność"
// with its marker (S-54), the pager and the list's states (the shared loading, empty and error states of S-48).
import type { Locator } from '@playwright/test'
import { expect, test } from './fixtures.ts'

const ORLEN_TITLE = 'Orlen ogłasza buyback za 4 mld zł'
// dev/mock-api.js: of the 165 feed posts (128 in the default scope), post n is variant n % 6, and only variant 5 (the
// Orlen link) has a target whose quote holds "orlen" — "Orlen", bullish: 27 posts, less the 3 that are instead not
// investment related (n % 16 === 7), so 24, all on the first page of 50.
const ORLEN_BULLISH_POSTS = 24

// dev/mock-api.js by Warsaw day of publication (post n 17 min before the previous one, from 22:00 on 12 October):
// posts 0–77 on the 12th, 78–162 on Sunday the 11th, 163–164 on Saturday the 10th. Sunday has 85 posts, 66 of them in
// the default scope; Saturday 2, both in it. Of the 24 Orlen posts (all bullish) 13 are from Sunday, none from Saturday.
const SUNDAY_POSTS = { investment: 66, all: 85 }
const SATURDAY_POSTS = 2
const ORLEN_SUNDAY_POSTS = 13

// dev/mock-api.js (its header): post 150, the only one with "Żabka" (in a sentence at the end of its body, past what the
// row shows), is of variant 0, whose target is "CDR": the 28 posts of that variant (n % 6 === 0, all in the default
// scope) are the target filter "cdr", and the search "zabka" leaves post 150 alone. Every Orlen post has "Zarząd" in its
// body.
const SEARCH_POST = '00000000-0000-4000-8000-000400000150'
const CDR_POSTS = 28

// dev/mock-api.js, the order "od najstarszych" (S-54): the same 128 posts of the default scope the other way round, from
// post 164 (Saturday the 10th, 23:32) on. The first page ends with post 101 (an Orlen link, Sunday 17:23) and the second
// begins with post 99 (a Wykop comment, Sunday 17:57). Of the Orlen posts the oldest is post 161, Sunday 00:23.
const OLDEST_LAST_OF_PAGE_0 = ORLEN_TITLE
const OLDEST_FIRST_OF_PAGE_1 = 'Komentarz użytkownika uzytkownik99'
const OLDEST_FIRST_OF_PAGE_1_PATH = '/posts/00000000-0000-4000-8000-000400000099'

/** The form "Filtr postów": its button "Filtry" and, once opened, its panel. */
function filterForm(main: Locator): Locator {
  return main.getByRole('search', { name: 'Filtr postów', exact: true })
}

function filterPanel(main: Locator): Locator {
  return filterForm(main).getByRole('group', { name: 'Filtry', exact: true })
}

/** The large field of the search over the list, in the form "Filtr postów". */
function searchField(main: Locator): Locator {
  return filterForm(main).getByRole('searchbox', { name: 'Szukaj w postach', exact: true })
}

/**
 * An option of the scope switch by the heading, named by its label and count ("Inwestycyjne 128"): the counts of the
 * list on screen (the status line under the filter is only for a screen reader).
 */
function scopeOption(main: Locator, name: string): Locator {
  return main.getByRole('group', { name: 'Zakres postów', exact: true }).getByRole('button', { name, exact: true })
}

/** The markers of the applied filter over the list; "Wyczyść filtry" is also in the panel and the empty result. */
function filterChips(main: Locator): Locator {
  return main.getByRole('list', { name: 'Włączone filtry', exact: true })
}

/** The rows of the list: each row is one link in an item of its day's list (the markers are buttons). */
function postRows(main: Locator): Locator {
  return main.getByRole('listitem').getByRole('link')
}

/** The headings of the days of the page on screen, in their order (the page's own heading is level 1). */
function dayHeadings(main: Locator): Locator {
  return main.getByRole('heading', { level: 2 })
}

/** The field "Kolejność" in the filter's panel. */
function orderField(main: Locator): Locator {
  return filterPanel(main).getByRole('combobox', { name: 'Kolejność', exact: true })
}

test('filtr po celu i stanowisku trafia do adresu i zawęża listę', async ({ page }) => {
  await page.goto('/posts')
  const main = page.getByRole('main')
  await expect(scopeOption(main, 'Inwestycyjne 128')).toHaveAttribute('aria-pressed', 'true')
  await expect(filterChips(main)).toHaveCount(0)

  const toggle = filterForm(main).getByRole('button', { name: 'Filtry', exact: true })
  await expect(toggle).toHaveAttribute('aria-expanded', 'false')
  await toggle.click()
  await expect(toggle).toHaveAttribute('aria-expanded', 'true')
  const panel = filterPanel(main)
  await panel.getByLabel('Spółka lub temat', { exact: true }).fill('orlen')
  await panel.getByRole('combobox', { name: 'Stanowisko', exact: true }).selectOption({ label: 'wzrostowo' })
  await panel.getByRole('button', { name: 'Filtruj', exact: true }).click()

  await expect(page).toHaveURL('/posts?q=orlen&direction=bullish')
  await expect(panel).toBeHidden()
  await expect(filterForm(main).getByRole('button', { name: 'Filtry: 2', exact: true })).toBeVisible()
  await expect(filterChips(main).getByRole('button', { name: /^Usuń filtr: / })).toHaveText([
    'Spółka lub temat: orlen',
    'Stanowisko: wzrostowo',
  ])
  // The counts of both scopes narrowed by the filter: a target's condition leaves out no post of the default scope.
  await expect(scopeOption(main, `Inwestycyjne ${ORLEN_BULLISH_POSTS}`)).toBeVisible()
  await expect(scopeOption(main, `Wszystkie ${ORLEN_BULLISH_POSTS}`)).toBeVisible()
  // Each row is one link in an item of its day's list.
  const rows = main.getByRole('listitem').getByRole('link')
  await expect(rows).toHaveCount(ORLEN_BULLISH_POSTS)
  await expect(rows).toContainText(Array(ORLEN_BULLISH_POSTS).fill(ORLEN_TITLE))
})

test('znacznik zdejmuje tylko swój filtr z adresu i z listy znaczników', async ({ page }) => {
  await page.goto('/posts?q=orlen&kind=company&direction=bullish')
  const main = page.getByRole('main')
  const chips = filterChips(main).getByRole('button', { name: /^Usuń filtr: / })
  await expect(chips).toHaveText(['Spółka lub temat: orlen', 'Rodzaj: spółka', 'Stanowisko: wzrostowo'])

  await filterChips(main).getByRole('button', { name: 'Usuń filtr: Rodzaj: spółka', exact: true }).click()

  await expect(page).toHaveURL('/posts?q=orlen&direction=bullish')
  await expect(chips).toHaveText(['Spółka lub temat: orlen', 'Stanowisko: wzrostowo'])
  await expect(filterForm(main).getByRole('button', { name: 'Filtry: 2', exact: true })).toBeVisible()
  await expect(scopeOption(main, `Inwestycyjne ${ORLEN_BULLISH_POSTS}`)).toBeVisible()
  // The focus stays in the row: on the marker that followed the removed one.
  await expect(filterChips(main).getByRole('button', { name: 'Usuń filtr: Stanowisko: wzrostowo', exact: true }))
    .toBeFocused()
})

test('Esc zamyka panel filtrów bez stosowania i oddaje fokus przyciskowi „Filtry”', async ({ page }) => {
  await page.goto('/posts?q=orlen')
  const main = page.getByRole('main')
  const toggle = filterForm(main).getByRole('button', { name: 'Filtry: 1', exact: true })
  await toggle.click()
  const panel = filterPanel(main)
  const text = panel.getByLabel('Spółka lub temat', { exact: true })
  await expect(text).toHaveValue('orlen')
  await text.fill('kghm')

  await text.press('Escape')

  await expect(panel).toBeHidden()
  await expect(toggle).toHaveAttribute('aria-expanded', 'false')
  await expect(toggle).toBeFocused()
  await expect(page).toHaveURL('/posts?q=orlen')
  // The draft is gone: the panel opens again with the applied filter.
  await toggle.press('Enter')
  await expect(text).toHaveValue('orlen')
})

// The list's address is /posts since S-51; / is the day's overview since S-59, with keys of its own (no redirect of the
// old address: plan "What We're NOT Doing").
test('stary adres listy /?q=orlen&direction=bullish prowadzi na przegląd wczoraj, a nieznane klucze ani go nie psują, ani nie zmieniają dnia', async ({
  page,
}) => {
  await page.goto('/?q=orlen&direction=bullish')
  const main = page.getByRole('main')

  await expect(main.getByRole('heading', { level: 1, name: 'Przegląd dnia', exact: true })).toBeVisible()
  // Yesterday of the tests' clock (FIXED_NOW, 20.10.2026), a day without posts in the mock.
  await expect(main.getByText('poniedziałek, 19 października 2026', { exact: true })).toBeVisible()
  await expect(main.getByLabel('Dzień', { exact: true })).toHaveValue('2026-10-19')
  await expect(main.getByRole('heading', { level: 2, name: 'Brak postów z tego dnia', exact: true })).toBeVisible()
  await expect(page).toHaveURL('/?q=orlen&direction=bullish')
})

test('zakres dat trafia do adresu, zawęża listę i stoi jako jeden znacznik', async ({ page }) => {
  await page.goto('/posts')
  const main = page.getByRole('main')
  await expect(scopeOption(main, 'Inwestycyjne 128')).toBeVisible()

  await filterForm(main).getByRole('button', { name: 'Filtry', exact: true }).click()
  const panel = filterPanel(main)
  await panel.getByLabel('Od', { exact: true }).fill('2026-10-11')
  await panel.getByLabel('Do', { exact: true }).fill('2026-10-11')
  await panel.getByRole('button', { name: 'Filtruj', exact: true }).click()

  await expect(page).toHaveURL('/posts?from=2026-10-11&to=2026-10-11')
  await expect(panel).toBeHidden()
  // Both days are one filter: one in the button's count, one marker.
  await expect(filterForm(main).getByRole('button', { name: 'Filtry: 1', exact: true })).toBeVisible()
  await expect(filterChips(main).getByRole('button', { name: /^Usuń filtr: / })).toHaveText(['11.10.2026'])
  await expect(filterChips(main).getByRole('button', { name: 'Usuń filtr: 11.10.2026', exact: true })).toBeVisible()
  // The counts of both scopes are that day's, and every row of the first page stands under its one heading.
  await expect(scopeOption(main, `Inwestycyjne ${SUNDAY_POSTS.investment}`)).toBeVisible()
  await expect(scopeOption(main, `Wszystkie ${SUNDAY_POSTS.all}`)).toBeVisible()
  const sunday = main.getByRole('region', { name: 'Niedziela, 11 października', exact: true })
  await expect(sunday.getByRole('listitem')).toHaveCount(50)
  await expect(postRows(main)).toHaveCount(50)
  await expect(main.getByText('Strona 1 z 2', { exact: true })).toBeVisible()
})

test('„Od” późniejsze niż „Do” pokazuje błąd pola i nie zmienia adresu', async ({ page }) => {
  await page.goto('/posts?q=orlen')
  const main = page.getByRole('main')
  await filterForm(main).getByRole('button', { name: 'Filtry: 1', exact: true }).click()
  const panel = filterPanel(main)
  const to = panel.getByLabel('Do', { exact: true })
  await panel.getByLabel('Od', { exact: true }).fill('2026-10-12')
  await to.fill('2026-10-11')
  await expect(to).not.toHaveAttribute('aria-invalid')

  await panel.getByRole('button', { name: 'Filtruj', exact: true }).click()

  await expect(to).toHaveAttribute('aria-invalid', 'true')
  await expect(to).toHaveAccessibleDescription('„Do” nie może być wcześniej niż „Od”.')
  await expect(to).toBeFocused()
  await expect(panel).toBeVisible()
  await expect(page).toHaveURL('/posts?q=orlen')
  await expect(filterChips(main).getByRole('button', { name: /^Usuń filtr: / })).toHaveText(['Spółka lub temat: orlen'])

  // Another day takes the error off.
  await to.fill('2026-10-13')
  await expect(to).not.toHaveAttribute('aria-invalid')
})

test('rok dłuższy niż cztery cyfry w „Od” pokazuje błąd pola i nie zmienia adresu', async ({ page }) => {
  await page.goto('/posts?q=orlen')
  const main = page.getByRole('main')
  await filterForm(main).getByRole('button', { name: 'Filtry: 1', exact: true }).click()
  const panel = filterPanel(main)
  const from = panel.getByLabel('Od', { exact: true })
  // Typed as a user types it, from the field's first part (day and month 01, so their order does not matter): `fill`
  // takes only a yyyy-MM-dd value, and Chromium's field takes a year of up to six digits, so its value becomes
  // 10000-01-01.
  await from.focus()
  await from.pressSequentially('010110000')
  await expect(from).toHaveValue('10000-01-01')

  await panel.getByRole('button', { name: 'Filtruj', exact: true }).click()

  await expect(from).toHaveAttribute('aria-invalid', 'true')
  await expect(from).toHaveAccessibleDescription('Rok nie może być późniejszy niż 9999.')
  await expect(from).toBeFocused()
  await expect(panel).toBeVisible()
  await expect(page).toHaveURL('/posts?q=orlen')
  await expect(filterChips(main).getByRole('button', { name: /^Usuń filtr: / })).toHaveText(['Spółka lub temat: orlen'])
})

test('data wpisana w części w „Od” pokazuje błąd pola zamiast dymka przeglądarki i nie zmienia adresu', async ({ page }) => {
  await page.goto('/posts?q=orlen')
  const main = page.getByRole('main')
  await filterForm(main).getByRole('button', { name: 'Filtry: 1', exact: true }).click()
  const panel = filterPanel(main)
  const from = panel.getByLabel('Od', { exact: true })
  // Day and month 01 without the year: Chromium's field then has no value and its input is bad.
  await from.focus()
  await from.pressSequentially('0101')
  await expect(from).toHaveValue('')
  expect(await from.evaluate((field: HTMLInputElement) => field.validity.badInput)).toBe(true)

  await panel.getByRole('button', { name: 'Filtruj', exact: true }).click()

  await expect(from).toHaveAttribute('aria-invalid', 'true')
  await expect(from).toHaveAccessibleDescription('Wpisz pełną datę.')
  await expect(from).toBeFocused()
  await expect(panel).toBeVisible()
  await expect(page).toHaveURL('/posts?q=orlen')
  await expect(filterChips(main).getByRole('button', { name: /^Usuń filtr: / })).toHaveText(['Spółka lub temat: orlen'])
})

test('znacznik zakresu zdejmuje obie daty, a reszta filtra zostaje', async ({ page }) => {
  await page.goto('/posts?q=orlen&from=2026-10-10&to=2026-10-11')
  const main = page.getByRole('main')
  const chips = filterChips(main).getByRole('button', { name: /^Usuń filtr: / })
  await expect(chips).toHaveText(['Spółka lub temat: orlen', '10.10–11.10.2026'])
  await expect(filterForm(main).getByRole('button', { name: 'Filtry: 2', exact: true })).toBeVisible()
  await expect(scopeOption(main, `Inwestycyjne ${ORLEN_SUNDAY_POSTS}`)).toBeVisible()
  await expect(postRows(main)).toHaveCount(ORLEN_SUNDAY_POSTS)

  await filterChips(main).getByRole('button', { name: 'Usuń filtr: 10.10–11.10.2026', exact: true }).click()

  await expect(page).toHaveURL('/posts?q=orlen')
  await expect(chips).toHaveText(['Spółka lub temat: orlen'])
  // The range was the last marker: the focus goes to the button "Filtry".
  await expect(filterForm(main).getByRole('button', { name: 'Filtry: 1', exact: true })).toBeFocused()
  await expect(scopeOption(main, `Inwestycyjne ${ORLEN_BULLISH_POSTS}`)).toBeVisible()
  await expect(postRows(main)).toHaveCount(ORLEN_BULLISH_POSTS)
})

// Not "Od" alone on the 12th: the first page without a filter has only rows of the 12th too, so it would not tell the
// filter from none.
test('samo „Do” zawęża listę do tego dnia', async ({ page }) => {
  await page.goto('/posts')
  const main = page.getByRole('main')
  await expect(scopeOption(main, 'Inwestycyjne 128')).toBeVisible()

  await filterForm(main).getByRole('button', { name: 'Filtry', exact: true }).click()
  const panel = filterPanel(main)
  await panel.getByLabel('Do', { exact: true }).fill('2026-10-10')
  await panel.getByRole('button', { name: 'Filtruj', exact: true }).click()

  await expect(page).toHaveURL('/posts?to=2026-10-10')
  await expect(filterChips(main).getByRole('button', { name: /^Usuń filtr: / })).toHaveText(['Do 10.10.2026'])
  await expect(scopeOption(main, `Inwestycyjne ${SATURDAY_POSTS}`)).toBeVisible()
  await expect(scopeOption(main, `Wszystkie ${SATURDAY_POSTS}`)).toBeVisible()
  const saturday = main.getByRole('region', { name: 'Sobota, 10 października', exact: true })
  await expect(saturday.getByRole('listitem')).toHaveCount(SATURDAY_POSTS)
  await expect(postRows(main)).toHaveCount(SATURDAY_POSTS)
})

// dev/mock-api.js: post n is published 17 min before the previous one, from 2026-10-12, 22:00 in Warsaw. The second
// page of the default scope (its posts 50–99, without the prefiltered and the not investment related ones: posts
// 65–129) runs from 03:35 on 12 October to 09:44 on the 11th: its first 10 rows are Monday's, the last one at 00:11,
// the other 40 Sunday's, the first one at 23:54.
test('wiersze stoją pod nagłówkiem swojego dnia', async ({ page }) => {
  await page.goto('/posts?page=1')
  const main = page.getByRole('main')
  await expect(main.getByText('Strona 2 z 3', { exact: true })).toBeVisible()

  const monday = main.getByRole('region', { name: 'Poniedziałek, 12 października', exact: true })
  const sunday = main.getByRole('region', { name: 'Niedziela, 11 października', exact: true })
  await expect(monday.getByRole('heading', { level: 2 })).toHaveText('Poniedziałek, 12 października')
  await expect(monday.getByRole('listitem')).toHaveCount(10)
  await expect(sunday.getByRole('listitem')).toHaveCount(40)
  // Midnight in Warsaw is the border: the last row of Monday and the first of Sunday.
  await expect(monday.getByRole('listitem').last().getByRole('time')).toHaveText('00:11')
  await expect(sunday.getByRole('listitem').first().getByRole('time')).toHaveText('23:54')
  // Every row of the page is in a day: no row outside the two.
  await expect(main.getByRole('listitem')).toHaveCount(50)
})

test('słowa wpisane bez polskich znaków znajdują post, trafiają do adresu i stoją jako znacznik', async ({ page }) => {
  await page.goto('/posts')
  const main = page.getByRole('main')
  await expect(scopeOption(main, 'Inwestycyjne 128')).toBeVisible()
  const field = searchField(main)
  await expect(field).toHaveAttribute('placeholder', 'Szukaj w tytule i treści')

  await field.fill('zabka')
  await field.press('Enter')

  await expect(page).toHaveURL('/posts?search=zabka')
  await expect(scopeOption(main, 'Inwestycyjne 1')).toBeVisible()
  await expect(scopeOption(main, 'Wszystkie 1')).toBeVisible()
  await expect(postRows(main)).toHaveCount(1)
  await expect(postRows(main)).toHaveAttribute('href', `/posts/${SEARCH_POST}?search=zabka`)
  await expect(filterChips(main).getByRole('button', { name: /^Usuń filtr: / })).toHaveText(['Szukaj: zabka'])
  await expect(filterChips(main).getByRole('button', { name: 'Usuń filtr: Szukaj: zabka', exact: true })).toBeVisible()
  // The search is no key of the panel: the button has no number.
  await expect(filterForm(main).getByRole('button', { name: 'Filtry', exact: true })).toBeVisible()
  // The focus stays in the field, not on "Filtry".
  await expect(field).toBeFocused()

  // The post holds the word with its Polish letter.
  await postRows(main).click()
  await expect(page.getByRole('dialog')).toContainText('Żabka dorzuciła do tego promocje na dwa tygodnie.')
})

test('przycisk „Szukaj” łączy słowa z filtrem celu', async ({ page }) => {
  await page.goto('/posts?q=cdr')
  const main = page.getByRole('main')
  await expect(scopeOption(main, `Inwestycyjne ${CDR_POSTS}`)).toBeVisible()
  await expect(postRows(main)).toHaveCount(CDR_POSTS)

  await searchField(main).fill('zabka')
  const search = filterForm(main).getByRole('button', { name: 'Szukaj', exact: true })
  await search.click()

  await expect(page).toHaveURL('/posts?search=zabka&q=cdr')
  await expect(filterForm(main).getByRole('button', { name: 'Filtry: 1', exact: true })).toBeVisible()
  await expect(filterChips(main).getByRole('button', { name: /^Usuń filtr: / })).toHaveText(['Szukaj: zabka', 'Spółka lub temat: cdr'])
  // Both conditions narrow both scopes' counts: the target's posts with the word.
  await expect(scopeOption(main, 'Inwestycyjne 1')).toBeVisible()
  await expect(scopeOption(main, 'Wszystkie 1')).toBeVisible()
  await expect(postRows(main)).toHaveCount(1)
  await expect(search).toBeFocused()
})

test('ponad 10 słów pokazuje błąd pod polem i nie zmienia adresu', async ({ page }) => {
  await page.goto('/posts?q=orlen')
  const main = page.getByRole('main')
  await expect(postRows(main)).toHaveCount(ORLEN_BULLISH_POSTS)
  const field = searchField(main)
  const words = ['orlen', 'pko', 'kghm', 'cdr', 'xtb', 'pzu', 'pge', 'lpp', 'dino', 'alior', 'mbank']
  await field.fill(words.join(' '))
  await expect(field).not.toHaveAttribute('aria-invalid')

  await field.press('Enter')

  await expect(field).toHaveAttribute('aria-invalid', 'true')
  await expect(field).toHaveAccessibleDescription('Wpisz najwyżej 10 słów.')
  await expect(field).toBeFocused()
  await expect(page).toHaveURL('/posts?q=orlen')
  await expect(filterChips(main).getByRole('button', { name: /^Usuń filtr: / })).toHaveText(['Spółka lub temat: orlen'])
  await expect(postRows(main)).toHaveCount(ORLEN_BULLISH_POSTS)

  // Another text takes the error off.
  await field.fill(words.slice(0, 10).join(' '))
  await expect(field).not.toHaveAttribute('aria-invalid')
})

test('znacznik wyszukiwania zdejmuje tylko słowa, a „Wyczyść filtry” czyści pole i adres', async ({ page }) => {
  await page.goto('/posts?search=zarzad&q=orlen')
  const main = page.getByRole('main')
  const field = searchField(main)
  const chips = filterChips(main).getByRole('button', { name: /^Usuń filtr: / })
  await expect(field).toHaveValue('zarzad')
  await expect(chips).toHaveText(['Szukaj: zarzad', 'Spółka lub temat: orlen'])
  await expect(postRows(main)).toHaveCount(ORLEN_BULLISH_POSTS)

  await filterChips(main).getByRole('button', { name: 'Usuń filtr: Szukaj: zarzad', exact: true }).click()

  await expect(page).toHaveURL('/posts?q=orlen')
  await expect(field).toHaveValue('')
  await expect(chips).toHaveText(['Spółka lub temat: orlen'])
  await expect(filterChips(main).getByRole('button', { name: 'Usuń filtr: Spółka lub temat: orlen', exact: true })).toBeFocused()

  await field.fill('zarzad')
  await field.press('Enter')
  await expect(page).toHaveURL('/posts?search=zarzad&q=orlen')
  await expect(chips).toHaveText(['Szukaj: zarzad', 'Spółka lub temat: orlen'])

  await filterChips(main).getByRole('button', { name: 'Wyczyść filtry', exact: true }).click()

  await expect(page).toHaveURL('/posts')
  await expect(field).toHaveValue('')
  await expect(filterChips(main)).toHaveCount(0)
  await expect(scopeOption(main, 'Inwestycyjne 128')).toBeVisible()
})

test('kolejność „od najstarszych” trafia do adresu i odwraca listę, a jej znacznik wraca do najnowszych', async ({ page }) => {
  await page.goto('/posts')
  const main = page.getByRole('main')
  await expect(scopeOption(main, 'Inwestycyjne 128')).toBeVisible()
  await expect(dayHeadings(main).first()).toHaveText('Poniedziałek, 12 października')

  await filterForm(main).getByRole('button', { name: 'Filtry', exact: true }).click()
  await expect(orderField(main)).toHaveValue('newest')
  await orderField(main).selectOption({ label: 'od najstarszych' })
  await filterPanel(main).getByRole('button', { name: 'Filtruj', exact: true }).click()

  await expect(page).toHaveURL('/posts?order=oldest')
  await expect(filterPanel(main)).toBeHidden()
  // The order narrows nothing: no number in the button, the same counts in the switch; but it has its marker.
  await expect(filterForm(main).getByRole('button', { name: 'Filtry', exact: true })).toBeVisible()
  await expect(scopeOption(main, 'Inwestycyjne 128')).toBeVisible()
  await expect(scopeOption(main, 'Wszystkie 165')).toBeVisible()
  await expect(filterChips(main).getByRole('button', { name: /^Usuń filtr: / })).toHaveText(['Kolejność: od najstarszych'])
  // The oldest day on top, its oldest post first.
  await expect(dayHeadings(main).first()).toHaveText('Sobota, 10 października')
  await expect(postRows(main).first().getByRole('time')).toHaveText('23:32')
  await expect(postRows(main)).toHaveCount(50)

  await filterChips(main).getByRole('button', { name: 'Usuń filtr: Kolejność: od najstarszych', exact: true }).click()

  await expect(page).toHaveURL('/posts')
  await expect(filterChips(main)).toHaveCount(0)
  await expect(dayHeadings(main).first()).toHaveText('Poniedziałek, 12 października')
  // The order was the last marker: the focus goes to the button "Filtry".
  await expect(filterForm(main).getByRole('button', { name: 'Filtry', exact: true })).toBeFocused()
})

test('kolejność zostaje po przeładowaniu obok innego filtra, a „Wyczyść filtry” zdejmuje obie', async ({ page }) => {
  await page.goto('/posts?q=orlen&order=oldest')
  const main = page.getByRole('main')
  await expect(postRows(main)).toHaveCount(ORLEN_BULLISH_POSTS)

  await page.reload()

  await expect(page).toHaveURL('/posts?q=orlen&order=oldest')
  await expect(postRows(main)).toHaveCount(ORLEN_BULLISH_POSTS)
  await expect(filterChips(main).getByRole('button', { name: /^Usuń filtr: / })).toHaveText([
    'Spółka lub temat: orlen',
    'Kolejność: od najstarszych',
  ])
  // The oldest Orlen post is Sunday's, just after midnight: no Orlen post is Saturday's.
  await expect(dayHeadings(main).first()).toHaveText('Niedziela, 11 października')
  await expect(postRows(main).first().getByRole('time')).toHaveText('00:23')
  await filterForm(main).getByRole('button', { name: 'Filtry: 1', exact: true }).click()
  await expect(filterPanel(main).getByLabel('Spółka lub temat', { exact: true })).toHaveValue('orlen')
  await expect(orderField(main)).toHaveValue('oldest')

  await filterPanel(main).getByRole('button', { name: 'Wyczyść filtry', exact: true }).click()

  await expect(page).toHaveURL('/posts')
  await expect(filterChips(main)).toHaveCount(0)
  await expect(scopeOption(main, 'Inwestycyjne 128')).toBeVisible()
  await expect(dayHeadings(main).first()).toHaveText('Poniedziałek, 12 października')
  await filterForm(main).getByRole('button', { name: 'Filtry', exact: true }).click()
  await expect(orderField(main)).toHaveValue('newest')
})

test('przy kolejności od najstarszych „Następny post” przechodzi przez granicę strony w tym porządku', async ({ page }) => {
  await page.goto('/posts?order=oldest')
  const main = page.getByRole('main')
  await expect(main.getByText('Strona 1 z 3', { exact: true })).toBeVisible()
  await postRows(main).nth(49).click()
  const last = page.getByRole('dialog', { name: OLDEST_LAST_OF_PAGE_0, exact: true })
  await expect(last.getByText('Post 50 z 128', { exact: true })).toBeVisible()

  await last.getByRole('button', { name: 'Następny post', exact: true }).click()

  // The next post of the list in its order: the oldest of the second page, which loads under the panel.
  const dialog = page.getByRole('dialog', { name: OLDEST_FIRST_OF_PAGE_1, exact: true })
  await expect(dialog).toBeVisible()
  await expect(page).toHaveURL(`${OLDEST_FIRST_OF_PAGE_1_PATH}?order=oldest&page=1`)
  await expect(dialog.getByText('Post 51 z 128', { exact: true })).toBeVisible()
  await expect(dialog.getByRole('status')).toHaveText(`Post 51 z 128: ${OLDEST_FIRST_OF_PAGE_1}`)
  await expect(main.getByText('Strona 2 z 3', { exact: true })).toBeVisible()
  await expect(postRows(main).first()).toHaveAttribute('aria-current', 'true')
})

test('ręczny link z nieznaną kolejnością pokazuje listę od najnowszych bez znacznika', async ({ page }) => {
  await page.goto('/posts?order=zzz')
  const main = page.getByRole('main')

  await expect(scopeOption(main, 'Inwestycyjne 128')).toBeVisible()
  await expect(postRows(main)).toHaveCount(50)
  await expect(dayHeadings(main).first()).toHaveText('Poniedziałek, 12 października')
  await expect(filterChips(main)).toHaveCount(0)
  await expect(filterForm(main).getByRole('button', { name: 'Filtry', exact: true })).toBeVisible()
})

test('stronicowanie od najstarszych mówi o czasie: „Nowsze” prowadzi dalej, a „Starsze” wraca', async ({ page }) => {
  await page.goto('/posts?order=oldest')
  const main = page.getByRole('main')
  const pager = main.getByRole('navigation', { name: 'Strony', exact: true })
  await expect(pager.getByText('Strona 1 z 3', { exact: true })).toBeVisible()
  // The first page has the oldest posts: nothing is older.
  await expect(pager.getByRole('button', { name: 'Starsze', exact: true })).toBeDisabled()
  const lastOfFirst = await postRows(main).last().getByRole('time').getAttribute('datetime')

  await pager.getByRole('button', { name: 'Nowsze', exact: true }).click()

  await expect(page).toHaveURL('/posts?order=oldest&page=1')
  await expect(pager.getByText('Strona 2 z 3', { exact: true })).toBeVisible()
  const firstOfSecond = await postRows(main).first().getByRole('time').getAttribute('datetime')
  expect(Date.parse(firstOfSecond!)).toBeGreaterThan(Date.parse(lastOfFirst!))

  await pager.getByRole('button', { name: 'Starsze', exact: true }).click()

  await expect(page).toHaveURL('/posts?order=oldest')
  await expect(pager.getByText('Strona 1 z 3', { exact: true })).toBeVisible()
  await expect(dayHeadings(main).first()).toHaveText('Sobota, 10 października')
})

test.describe('na najwęższym ekranie', () => {
  test.use({ viewport: { width: 320, height: 640 } })

  test('lista przy 320 px nie przewija się w poziomie', async ({ page }) => {
    await page.goto('/posts')
    const main = page.getByRole('main')
    await expect(main.getByRole('listitem').getByRole('link')).toHaveCount(50)
    await expect(page.getByRole('banner').getByText('Dane:', { exact: true })).toBeVisible()
    await page.evaluate(() => document.fonts.ready)

    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(320)
  })

  test('lista wszystkich postów przy 320 px nie przewija się w poziomie', async ({ page }) => {
    await page.goto('/posts?scope=all')
    const main = page.getByRole('main')
    await expect(main.getByRole('listitem').getByRole('link')).toHaveCount(50)
    await expect(scopeOption(main, 'Wszystkie 165')).toHaveAttribute('aria-pressed', 'true')
    await expect(page.getByRole('banner').getByText('Dane:', { exact: true })).toBeVisible()
    await page.evaluate(() => document.fonts.ready)

    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(320)
  })

  test('pole wyszukiwania przy 320 px zajmuje cały wiersz, a przyciski stoją pod nim', async ({ page }) => {
    await page.goto('/posts?search=zabka')
    const main = page.getByRole('main')
    await expect(postRows(main)).toHaveCount(1)
    await expect(page.getByRole('banner').getByText('Dane:', { exact: true })).toBeVisible()
    await page.evaluate(() => document.fonts.ready)

    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(320)
    const form = await filterForm(main).boundingBox()
    const field = await searchField(main).boundingBox()
    const search = await filterForm(main).getByRole('button', { name: 'Szukaj', exact: true }).boundingBox()
    const filters = await filterForm(main).getByRole('button', { name: 'Filtry', exact: true }).boundingBox()
    for (const box of [form, field, search, filters]) expect(box).not.toBeNull()
    // The field spans the form's whole width.
    expect(Math.abs(field!.x - form!.x)).toBeLessThanOrEqual(1)
    expect(Math.abs(field!.width - form!.width)).toBeLessThanOrEqual(1)
    // Both buttons stand in one row under it, from its start, inside the screen.
    for (const button of [search!, filters!]) {
      expect(button.y).toBeGreaterThanOrEqual(field!.y + field!.height)
      expect(button.x + button.width).toBeLessThanOrEqual(320)
    }
    expect(Math.abs(search!.x - form!.x)).toBeLessThanOrEqual(1)
    expect(filters!.y).toBe(search!.y)
    expect(filters!.x).toBeGreaterThan(search!.x + search!.width)
  })

  test('otwarty panel z datami przy 320 px nie przewija się w poziomie', async ({ page }) => {
    await page.goto('/posts?q=orlen&from=2026-10-11&to=2026-10-12')
    const main = page.getByRole('main')
    await expect(postRows(main)).toHaveCount(ORLEN_BULLISH_POSTS)
    await expect(page.getByRole('banner').getByText('Dane:', { exact: true })).toBeVisible()

    await filterForm(main).getByRole('button', { name: 'Filtry: 2', exact: true }).click()
    const panel = filterPanel(main)
    await expect(panel.getByLabel('Od', { exact: true })).toHaveValue('2026-10-11')
    await expect(panel.getByLabel('Do', { exact: true })).toHaveValue('2026-10-12')
    await page.evaluate(() => document.fonts.ready)

    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(320)
    // The panel clips its content (overflow: hidden), so a field too wide would be cut off without any page scroll:
    // the panel and both day fields must end inside the screen.
    for (const box of [
      await panel.boundingBox(),
      await panel.getByLabel('Od', { exact: true }).boundingBox(),
      await panel.getByLabel('Do', { exact: true }).boundingBox(),
    ]) {
      expect(box).not.toBeNull()
      expect(box!.x + box!.width).toBeLessThanOrEqual(320)
    }
  })

  test('otwarty panel z kolejnością przy 320 px nie przewija się w poziomie', async ({ page }) => {
    await page.goto('/posts?q=orlen&order=oldest')
    const main = page.getByRole('main')
    await expect(postRows(main)).toHaveCount(ORLEN_BULLISH_POSTS)
    await expect(filterChips(main).getByRole('button', { name: /^Usuń filtr: / })).toHaveText([
      'Spółka lub temat: orlen',
      'Kolejność: od najstarszych',
    ])
    await expect(page.getByRole('banner').getByText('Dane:', { exact: true })).toBeVisible()

    await filterForm(main).getByRole('button', { name: 'Filtry: 1', exact: true }).click()
    await expect(orderField(main)).toHaveValue('oldest')
    await page.evaluate(() => document.fonts.ready)

    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(320)
    // The panel clips its content: the panel and the order's field must end inside the screen.
    for (const box of [await filterPanel(main).boundingBox(), await orderField(main).boundingBox()]) {
      expect(box).not.toBeNull()
      expect(box!.x + box!.width).toBeLessThanOrEqual(320)
    }
  })
})

test('filtr bez wyników pozwala wrócić do pełnej listy', async ({ page }) => {
  await page.goto('/posts?q=zzz&direction=bullish')
  const main = page.getByRole('main')
  await expect(scopeOption(main, 'Inwestycyjne 0')).toBeVisible()
  const empty = main.getByRole('region', { name: 'Brak postów dla tych filtrów', exact: true })
  await expect(empty.getByRole('heading', { level: 2, name: 'Brak postów dla tych filtrów', exact: true })).toBeVisible()
  // The markers stand over the empty result.
  await expect(filterChips(main).getByRole('button', { name: /^Usuń filtr: / })).toHaveText([
    'Spółka lub temat: zzz',
    'Stanowisko: wzrostowo',
  ])

  // "Wyczyść filtry" is also in the markers and the panel: this is the empty result's.
  await empty.getByRole('button', { name: 'Wyczyść filtry', exact: true }).click()

  await expect(scopeOption(main, 'Inwestycyjne 128')).toBeVisible()
  await expect(page).toHaveURL('/posts')
  await expect(filterChips(main)).toHaveCount(0)
  await expect(main.getByRole('listitem').getByRole('link')).toHaveCount(50)
})

test('„Wyczyść filtry” w znacznikach wraca do pełnej listy', async ({ page }) => {
  await page.goto('/posts?q=zzz')
  const main = page.getByRole('main')
  await expect(scopeOption(main, 'Inwestycyjne 0')).toBeVisible()

  await filterChips(main).getByRole('button', { name: 'Wyczyść filtry', exact: true }).click()

  await expect(scopeOption(main, 'Inwestycyjne 128')).toBeVisible()
  await expect(page).toHaveURL('/posts')
  await expect(filterChips(main)).toHaveCount(0)
  await expect(filterForm(main).getByRole('button', { name: 'Filtry', exact: true })).toBeFocused()
})

test('przejście na starszą stronę zmienia adres i stronę', async ({ page }) => {
  await page.goto('/posts')
  const main = page.getByRole('main')
  await expect(main.getByText('Strona 1 z 3')).toBeVisible()

  await main.getByRole('button', { name: 'Starsze' }).click()

  await expect(page).toHaveURL('/posts?page=1')
  await expect(main.getByText('Strona 2 z 3')).toBeVisible()
})

test.describe('ładowanie', () => {
  test.use({ modes: { MODE: 'loading' } })

  test('ładowanie listy jest widoczne', async ({ page }) => {
    await page.goto('/posts')

    // The skeleton's text for assistive technology; the list's aria-busy has no role to find it by (FeedView.test.ts).
    await expect(page.getByRole('main').getByText('Wczytywanie…', { exact: true })).toBeVisible()
  })
})

test.describe('błąd', () => {
  test.use({ modes: { MODE: 'error' } })

  test('błąd listy pozwala ponowić wczytanie', async ({ page }) => {
    await page.goto('/posts')
    const main = page.getByRole('main')
    const title = main.getByRole('alert').getByRole('heading', { level: 2, name: 'Nie udało się wczytać postów', exact: true })
    await expect(title).toBeVisible()

    // The retry's own answer, not just its request: the alert below is the one the retry rendered.
    const retried = page.waitForResponse((response) =>
      response.request().method() === 'GET' && new URL(response.url()).pathname === '/api/posts'
      && response.status() === 500)
    await main.getByRole('button', { name: 'Spróbuj ponownie' }).click()
    await retried

    await expect(title).toBeVisible()
  })
})

test.describe('pusto', () => {
  test.use({ modes: { MODE: 'empty' } })

  test('pusta lista mówi, kiedy pojawią się posty', async ({ page }) => {
    await page.goto('/posts')
    const main = page.getByRole('main')

    await expect(main.getByRole('heading', { level: 2, name: 'Brak ocenionych postów', exact: true })).toBeVisible()
    await expect(main.getByText('Pojawią się po najbliższej aktualizacji danych.', { exact: true })).toBeVisible()
  })
})
