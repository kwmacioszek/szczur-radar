// The scope of the list of posts (S-52, FR-007; ui-design.md "Kontrakt dla testów E2E", rows `posts`, `posts-all`,
// `posts-filters` and `state-loading`): the group "Zakres postów" by the heading, "Inwestycyjne N" by default and
// "Wszystkie M" with the posts the model found not investment related and those the prefilter decided; the scope lives
// in the address (`?scope=all`), survives a reload, a filter, its clearing and the pager, and is no filter itself.
import type { Locator } from '@playwright/test'
import { expect, test } from './fixtures.ts'

// dev/mock-api.js: 165 feed posts, 128 of them investment posts. Post n is variant n % 6: variant 4 is the prefilter's
// (a bare URL with "za mało treści", 8 of the first 50 posts), and the posts n % 16 === 7 are not investment related ("nie
// inwestycyjny": posts 7, 23 and 39 of the first 50). The default scope has 3 pages of 50, the scope "Wszystkie" 4.
const NOT_INVESTMENT = 'nie inwestycyjny'
const PREFILTERED = 'za mało treści'
// Variant 2, an investment post, has the flag "za mało treści" too: the prefilter's rows are those of its bare URL.
const PREFILTERED_TEXT = 'https://stooq.pl/q/'
// The filter "Orlen", bullish: 24 posts in both scopes (e2e/feed.spec.ts).
const ORLEN_BULLISH_POSTS = 24

function scopeGroup(main: Locator): Locator {
  return main.getByRole('group', { name: 'Zakres postów', exact: true })
}

function scopeOption(main: Locator, name: string): Locator {
  return scopeGroup(main).getByRole('button', { name, exact: true })
}

/** The rows of the list: each one link in an item of its day's list. */
function rows(main: Locator): Locator {
  return main.getByRole('listitem').getByRole('link')
}

/** The rows of the posts the prefilter decided: "za mało treści" under a bare URL. */
function prefiltered(main: Locator): Locator {
  return rows(main).filter({ hasText: PREFILTERED }).filter({ hasText: PREFILTERED_TEXT })
}

function filterForm(main: Locator): Locator {
  return main.getByRole('search', { name: 'Filtr postów', exact: true })
}

test('lista domyślnie pokazuje tylko posty inwestycyjne, a przełącznik liczby obu zakresów', async ({ page }) => {
  await page.goto('/posts')
  const main = page.getByRole('main')

  await expect(scopeOption(main, 'Inwestycyjne 128')).toHaveAttribute('aria-pressed', 'true')
  await expect(scopeOption(main, 'Wszystkie 165')).toHaveAttribute('aria-pressed', 'false')
  await expect(main.getByText('Strona 1 z 3', { exact: true })).toBeVisible()
  await expect(rows(main)).toHaveCount(50)
  await expect(rows(main).filter({ hasText: NOT_INVESTMENT })).toHaveCount(0)
  await expect(prefiltered(main)).toHaveCount(0)
})

test('„Wszystkie” dokłada posty nieinwestycyjne i odsiane, z zakresem w adresie i tymi samymi liczbami', async ({ page }) => {
  await page.goto('/posts')
  const main = page.getByRole('main')
  await expect(main.getByText('Strona 1 z 3', { exact: true })).toBeVisible()

  await scopeOption(main, 'Wszystkie 165').click()

  await expect(page).toHaveURL('/posts?scope=all')
  await expect(scopeOption(main, 'Wszystkie 165')).toHaveAttribute('aria-pressed', 'true')
  await expect(scopeOption(main, 'Inwestycyjne 128')).toHaveAttribute('aria-pressed', 'false')
  await expect(main.getByText('Strona 1 z 4', { exact: true })).toBeVisible()
  await expect(rows(main).filter({ hasText: NOT_INVESTMENT })).toHaveCount(3)
  await expect(prefiltered(main)).toHaveCount(8)
  // A new view: the focus goes to its title.
  await expect(main.getByRole('heading', { level: 1, name: 'Posty', exact: true })).toBeFocused()
})

test('zakres „Wszystkie” z adresu zostaje po przeładowaniu strony', async ({ page }) => {
  await page.goto('/posts?scope=all')
  const main = page.getByRole('main')
  await expect(scopeOption(main, 'Wszystkie 165')).toHaveAttribute('aria-pressed', 'true')
  await expect(main.getByText('Strona 1 z 4', { exact: true })).toBeVisible()

  await page.reload()

  await expect(page).toHaveURL('/posts?scope=all')
  await expect(scopeOption(main, 'Wszystkie 165')).toHaveAttribute('aria-pressed', 'true')
  await expect(main.getByText('Strona 1 z 4', { exact: true })).toBeVisible()
  await expect(rows(main).filter({ hasText: NOT_INVESTMENT })).toHaveCount(3)
})

test('„Inwestycyjne” z zakresu „Wszystkie” chowa posty nieinwestycyjne i odsiane, a liczby zostają', async ({ page }) => {
  await page.goto('/posts?scope=all')
  const main = page.getByRole('main')
  await expect(prefiltered(main)).toHaveCount(8)

  await scopeOption(main, 'Inwestycyjne 128').click()

  await expect(page).toHaveURL('/posts')
  await expect(scopeOption(main, 'Inwestycyjne 128')).toHaveAttribute('aria-pressed', 'true')
  await expect(scopeOption(main, 'Wszystkie 165')).toHaveAttribute('aria-pressed', 'false')
  await expect(main.getByText('Strona 1 z 3', { exact: true })).toBeVisible()
  await expect(rows(main)).toHaveCount(50)
  await expect(rows(main).filter({ hasText: NOT_INVESTMENT })).toHaveCount(0)
  await expect(prefiltered(main)).toHaveCount(0)
})

test('filtr przy zakresie „Wszystkie” zawęża liczby, a „Wyczyść filtry” zostawia zakres', async ({ page }) => {
  await page.goto('/posts?scope=all')
  const main = page.getByRole('main')
  await expect(scopeOption(main, 'Wszystkie 165')).toHaveAttribute('aria-pressed', 'true')

  await filterForm(main).getByRole('button', { name: 'Filtry', exact: true }).click()
  const panel = filterForm(main).getByRole('group', { name: 'Filtry', exact: true })
  await panel.getByLabel('Spółka lub temat', { exact: true }).fill('orlen')
  await panel.getByRole('combobox', { name: 'Stanowisko', exact: true }).selectOption({ label: 'wzrostowo' })
  await panel.getByRole('button', { name: 'Filtruj', exact: true }).click()

  await expect(page).toHaveURL('/posts?q=orlen&direction=bullish&scope=all')
  await expect(scopeOption(main, `Wszystkie ${ORLEN_BULLISH_POSTS}`)).toHaveAttribute('aria-pressed', 'true')
  await expect(scopeOption(main, `Inwestycyjne ${ORLEN_BULLISH_POSTS}`)).toBeVisible()
  await expect(rows(main)).toHaveCount(ORLEN_BULLISH_POSTS)
  // The scope is no filter: two keys counted, and no marker of its own.
  await expect(filterForm(main).getByRole('button', { name: 'Filtry: 2', exact: true })).toBeVisible()
  const chips = main.getByRole('list', { name: 'Włączone filtry', exact: true })
  await expect(chips.getByRole('button', { name: /^Usuń filtr: / })).toHaveText(['Spółka lub temat: orlen', 'Stanowisko: wzrostowo'])

  await chips.getByRole('button', { name: 'Wyczyść filtry', exact: true }).click()

  await expect(page).toHaveURL('/posts?scope=all')
  await expect(scopeOption(main, 'Wszystkie 165')).toHaveAttribute('aria-pressed', 'true')
  await expect(filterForm(main).getByRole('button', { name: 'Filtry', exact: true })).toBeVisible()
  await expect(chips).toHaveCount(0)
})

test('„Starsze” przy zakresie „Wszystkie” zostawia zakres w adresie', async ({ page }) => {
  await page.goto('/posts?scope=all')
  const main = page.getByRole('main')
  await expect(main.getByText('Strona 1 z 4', { exact: true })).toBeVisible()

  await main.getByRole('button', { name: 'Starsze', exact: true }).click()

  await expect(page).toHaveURL('/posts?scope=all&page=1')
  await expect(main.getByText('Strona 2 z 4', { exact: true })).toBeVisible()
  await expect(scopeOption(main, 'Wszystkie 165')).toHaveAttribute('aria-pressed', 'true')
})

test.describe('ładowanie', () => {
  test.use({ modes: { MODE: 'loading' } })

  test('przełącznik zakresu w trakcie wczytywania listy jest wyłączony i bez liczb', async ({ page }) => {
    await page.goto('/posts')
    const main = page.getByRole('main')
    await expect(main.getByText('Wczytywanie…', { exact: true })).toBeVisible()

    await expect(scopeOption(main, 'Inwestycyjne')).toBeDisabled()
    await expect(scopeOption(main, 'Wszystkie')).toBeDisabled()
    await expect(scopeOption(main, 'Inwestycyjne')).toHaveAttribute('aria-pressed', 'true')
  })
})
