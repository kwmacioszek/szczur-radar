// The catalogue of targets (S-57, ui-design.md "Kontrakt dla testów E2E", row `targets`, with the plan's decisions:
// "Wczoraj" instead of "Dziś" and the orders "liczba postów" and "nazwa"): the heading "Cele", the groups "Zakres postów"
// and "Okres", the field "Szukaj celu", the button "Kolejność: …", the table with a link per target and the pager; each
// key of the catalogue in the address. A target's name opens its card over the catalogue with the catalogue's keys
// (S-58); the card itself, and its way to the list of the target's posts, are e2e/target.spec.ts's.
import type { Locator } from '@playwright/test'
import { expect, test } from './fixtures.ts'

// dev/mock-api.js: the feed's posts are from 10–12.10.2026, so with the stopped clock (FIXED_NOW, 20.10.2026) only
// "30 dni" has targets: 11 of them, on one page; "7 dni" (the default) and "Wczoraj" have none. Counted in the default
// scope: 128 investment posts of 165.
const TARGETS_30D = 11
// The most posts first (28 each, then 24 each), equal counts by name in Polish.
const BY_POSTS = ['banki', 'CDR', 'PKO', 'rynek', 'Allegro', 'Lotos', 'Orlen', 'PGE', 'PKN', 'ropa', 'XTB']
const BY_NAME = ['Allegro', 'banki', 'CDR', 'Lotos', 'Orlen', 'PGE', 'PKN', 'PKO', 'ropa', 'rynek', 'XTB']
// "Orlen" (key orlen) is named in 24 posts of the investment scope, the same posts the list finds for target=orlen.
const ORLEN_POSTS = 24

function scopeOption(main: Locator, name: string): Locator {
  return main.getByRole('group', { name: 'Zakres postów', exact: true }).getByRole('button', { name, exact: true })
}

function periodOption(main: Locator, name: string): Locator {
  return main.getByRole('group', { name: 'Okres', exact: true }).getByRole('button', { name, exact: true })
}

/** The links of the targets' names: each the header of its row. */
function targetLinks(main: Locator): Locator {
  return main.getByRole('table').getByRole('rowheader').getByRole('link')
}

test('pozycja „Cele” w nawigacji otwiera katalog z zakresem i okresem', async ({ page }) => {
  await page.goto('/posts')
  const nav = page.getByRole('banner').getByRole('navigation', { name: 'Główna', exact: true })
  const targets = nav.getByRole('link', { name: 'Cele', exact: true })

  await targets.click()

  await expect(page).toHaveURL('/targets')
  const main = page.getByRole('main')
  await expect(main.getByRole('heading', { level: 1, name: 'Cele' })).toBeVisible()
  await expect(targets).toHaveAttribute('aria-current', 'page')
  await expect(nav.getByRole('link', { name: 'Posty', exact: true })).not.toHaveAttribute('aria-current', 'page')
  await expect(main.getByRole('group', { name: 'Zakres postów', exact: true })).toBeVisible()
  await expect(main.getByRole('group', { name: 'Okres', exact: true }).getByRole('button')).toHaveText([
    'Wczoraj',
    '7 dni',
    '30 dni',
  ])
  await expect(main.getByRole('searchbox', { name: 'Szukaj celu', exact: true })).toBeVisible()
  await expect(main.getByRole('button', { name: 'Kolejność: liczba postów', exact: true })).toBeVisible()
})

test('okres bez celów mówi to, a „30 dni” daje tabelę z okresem w adresie', async ({ page }) => {
  await page.goto('/targets')
  const main = page.getByRole('main')
  await expect(periodOption(main, '7 dni')).toHaveAttribute('aria-pressed', 'true')
  await expect(main.getByRole('heading', { level: 2, name: 'Brak celów w tym okresie', exact: true })).toBeVisible()
  await expect(main.getByRole('table')).toHaveCount(0)

  await periodOption(main, '30 dni').click()

  await expect(page).toHaveURL('/targets?period=30d')
  await expect(periodOption(main, '30 dni')).toHaveAttribute('aria-pressed', 'true')
  await expect(main.getByText(`${TARGETS_30D} celów w postach z ostatnich 30 dni`, { exact: true })).toBeVisible()
  const table = main.getByRole('table')
  await expect(table.getByRole('columnheader')).toHaveText(['Cel', 'Posty', 'Wzrostowe', 'Spadkowe', 'Pozostałe', 'Udział'])
  await expect(targetLinks(main)).toHaveText(BY_POSTS)
  await expect(main.getByRole('heading', { level: 1, name: 'Cele' })).toBeFocused()
})

test('pusty okres prowadzi przyciskiem do 30 dni', async ({ page }) => {
  await page.goto('/targets?period=yesterday')
  const main = page.getByRole('main')
  await expect(main.getByRole('heading', { level: 2, name: 'Brak celów w tym okresie', exact: true })).toBeVisible()

  await main.getByRole('button', { name: 'Pokaż 30 dni', exact: true }).click()

  await expect(page).toHaveURL('/targets?period=30d')
  await expect(targetLinks(main)).toHaveCount(TARGETS_30D)
})

test('wpisana nazwa zostawia w tabeli tylko pasujące cele, z nazwą w adresie', async ({ page }) => {
  await page.goto('/targets?period=30d')
  const main = page.getByRole('main')
  await expect(targetLinks(main)).toHaveCount(TARGETS_30D)
  const search = main.getByRole('searchbox', { name: 'Szukaj celu', exact: true })

  await search.fill('orl')

  await expect(page).toHaveURL('/targets?period=30d&q=orl')
  await expect(targetLinks(main)).toHaveText(['Orlen'])
  // The switch counts the posts with a matching target, in both scopes the same.
  await expect(scopeOption(main, `Inwestycyjne ${ORLEN_POSTS}`)).toBeVisible()
  await expect(scopeOption(main, `Wszystkie ${ORLEN_POSTS}`)).toBeVisible()
  await expect(search).toBeFocused()

  await search.fill('zzz')

  await expect(main.getByRole('heading', { level: 2, name: 'Brak celów o tej nazwie', exact: true })).toBeVisible()
  await main.getByRole('button', { name: 'Wyczyść wyszukiwanie', exact: true }).click()

  await expect(page).toHaveURL('/targets?period=30d')
  await expect(search).toHaveValue('')
  await expect(targetLinks(main)).toHaveCount(TARGETS_30D)
})

test('„Kolejność” zmienia porządek wierszy i adres', async ({ page }) => {
  await page.goto('/targets?period=30d')
  const main = page.getByRole('main')
  await expect(targetLinks(main)).toHaveText(BY_POSTS)

  await main.getByRole('button', { name: 'Kolejność: liczba postów', exact: true }).click()

  await expect(page).toHaveURL('/targets?period=30d&order=name')
  await expect(targetLinks(main)).toHaveText(BY_NAME)
  await expect(main.getByRole('button', { name: 'Kolejność: nazwa', exact: true })).toBeVisible()

  await page.goBack()

  await expect(page).toHaveURL('/targets?period=30d')
  await expect(targetLinks(main)).toHaveText(BY_POSTS)
})

// The mock's 11 targets are one page of 50 (no "Poprzednie"/"Następne", whose steps TargetsView.test.ts covers): the
// page in the address is guarded through an old link past the end.
test('strona katalogu za końcem prowadzi do ostatniej strony', async ({ page }) => {
  await page.goto('/targets?period=30d&page=1')
  const main = page.getByRole('main')
  await expect(main.getByRole('heading', { level: 2, name: 'Nie ma strony 2', exact: true })).toBeVisible()

  await main.getByRole('button', { name: 'Przejdź do strony 1', exact: true }).click()

  await expect(page).toHaveURL('/targets?period=30d')
  await expect(targetLinks(main)).toHaveCount(TARGETS_30D)
  // One page: no pager.
  await expect(main.getByRole('navigation', { name: 'Strony', exact: true })).toHaveCount(0)
})

test('klik nazwy celu otwiera jego kartę z kluczami katalogu w adresie', async ({ page }) => {
  await page.goto('/targets?period=30d&order=name')
  const main = page.getByRole('main')

  await targetLinks(main).filter({ hasText: 'Orlen' }).click()

  await expect(page).toHaveURL('/targets/orlen?period=30d&order=name')
  const dialog = page.getByRole('dialog', { name: 'Orlen', exact: true })
  await expect(dialog).toBeVisible()
  // The card counts the posts the catalogue's row counts, its place in the catalogue's order by name.
  await expect(dialog.getByRole('group', { name: 'Zakres postów o celu', exact: true })
    .getByRole('button', { name: `Inwestycyjne ${ORLEN_POSTS}`, exact: true })).toHaveAttribute('aria-pressed', 'true')
  await expect(dialog.getByText(`Cel ${BY_NAME.indexOf('Orlen') + 1} z ${TARGETS_30D}`, { exact: true })).toBeVisible()
  // The catalogue stays under it, the screen is the same: "Cele" stays the current item.
  await expect(main.getByRole('heading', { level: 1, name: 'Cele' })).toBeVisible()
  await expect(page.getByRole('banner').getByRole('link', { name: 'Cele', exact: true })).toHaveAttribute(
    'aria-current',
    'page',
  )
})

test('klik nazwy celu w zakresie „Wszystkie” otwiera kartę w tym zakresie', async ({ page }) => {
  await page.goto('/targets?period=30d&scope=all')
  const main = page.getByRole('main')

  await targetLinks(main).filter({ hasText: 'Orlen' }).click()

  await expect(page).toHaveURL('/targets/orlen?period=30d&scope=all')
  const dialog = page.getByRole('dialog', { name: 'Orlen', exact: true })
  await expect(dialog.getByRole('group', { name: 'Zakres postów o celu', exact: true })
    .getByRole('button', { name: `Wszystkie ${ORLEN_POSTS}`, exact: true })).toHaveAttribute('aria-pressed', 'true')
})

test('„Wszystkie” zostawia tabelę i liczby obu zakresów, z zakresem w adresie', async ({ page }) => {
  await page.goto('/targets?period=30d')
  const main = page.getByRole('main')
  await expect(scopeOption(main, 'Inwestycyjne 128')).toHaveAttribute('aria-pressed', 'true')
  await expect(targetLinks(main)).toHaveText(BY_POSTS)

  await scopeOption(main, 'Wszystkie 165').click()

  await expect(page).toHaveURL('/targets?period=30d&scope=all')
  await expect(scopeOption(main, 'Wszystkie 165')).toHaveAttribute('aria-pressed', 'true')
  await expect(scopeOption(main, 'Inwestycyjne 128')).toHaveAttribute('aria-pressed', 'false')
  // The posts out of the investment scope have no targets: the rows are the same.
  await expect(targetLinks(main)).toHaveText(BY_POSTS)

  await page.reload()

  await expect(scopeOption(main, 'Wszystkie 165')).toHaveAttribute('aria-pressed', 'true')
})

test.describe('wczytywanie', () => {
  test.use({ modes: { MODE: 'loading' } })

  test('katalog w trakcie wczytywania pokazuje szkielet i wyłączony przełącznik', async ({ page }) => {
    await page.goto('/targets?period=30d')
    const main = page.getByRole('main')

    await expect(main.getByText('Wczytywanie…', { exact: true })).toBeVisible()
    await expect(scopeOption(main, 'Inwestycyjne')).toBeDisabled()
    await expect(scopeOption(main, 'Wszystkie')).toBeDisabled()
    await expect(main.getByRole('table')).toHaveCount(0)
  })
})

test.describe('błąd', () => {
  test.use({ modes: { MODE: 'error' } })

  test('błąd katalogu pozwala ponowić to samo żądanie', async ({ page }) => {
    await page.goto('/targets?period=30d&order=name')
    const main = page.getByRole('main')
    const title = main.getByRole('alert').getByRole('heading', { level: 2, name: 'Nie udało się wczytać celów', exact: true })
    await expect(title).toBeVisible()

    const retried = page.waitForRequest((request) => {
      const url = new URL(request.url())
      return request.method() === 'GET' && url.pathname === '/api/targets'
        && url.searchParams.get('period') === '30d' && url.searchParams.get('order') === 'name'
    })
    await main.getByRole('button', { name: 'Spróbuj ponownie', exact: true }).click()
    await retried

    await expect(title).toBeVisible()
    await expect(page).toHaveURL('/targets?period=30d&order=name')
  })
})
