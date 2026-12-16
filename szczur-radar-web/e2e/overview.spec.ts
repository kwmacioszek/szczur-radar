// The day's overview, the start screen (S-59, ui-design.md "Kontrakt dla testów E2E", row `overview`): the heading
// „Przegląd dnia” with the day in words, the group „Zakres postów”, the buttons „Poprzedni dzień” and „Następny dzień”
// and the field „Dzień”; the terms „Posty”, „Cele ze stanowiskiem”, „Wzrostowe”, „Spadkowe”, „Pozostałe”; the regions
// „Najczęściej omawiane” (a heading 3 with each target's name) and „Wszystkie cele dnia” (the table). The day, the
// scope and the page are in the address; a target's name opens its card in a dialog over the overview at
// `/day/<key>`, its steps going through the table; a post of a card of the day opens over the list of that target's
// posts from that day.
// dev/mock-api.js with the stopped clock (FIXED_NOW, 20.10.2026): yesterday, 19.10, has no posts (its earlier day with
// posts is 12.10); 12.10 has 60 investment posts of 78 (Wykop 36, Reddit 24), 11 targets on one page, the most posts
// first: banki, CDR, PKO (13 each, the name decides), …; 11.10 has 66 investment posts and CDR first.
import type { Locator, Page } from '@playwright/test'
import { expect, test } from './fixtures.ts'

const DAY = '/?day=2026-10-12'
const BY_POSTS = ['banki', 'CDR', 'PKO', 'rynek', 'Allegro', 'XTB', 'Lotos', 'Orlen', 'PGE', 'PKN', 'ropa']

function main(page: Page): Locator {
  return page.getByRole('main')
}

function region(page: Page, name: string): Locator {
  return main(page).getByRole('region', { name, exact: true })
}

/** The captions of the day's numbers, in order: each a term of their description list, its number the definition. */
const TERMS = ['Posty', 'Cele ze stanowiskiem', 'Wzrostowe', 'Spadkowe', 'Pozostałe']

/** The number of the tile whose caption is `term`, with its explanation. */
function figure(page: Page, term: string): Locator {
  return main(page).getByRole('definition').nth(TERMS.indexOf(term))
}

/** The links of the targets' names in the table: each the header of its row. */
function rowLinks(page: Page): Locator {
  return region(page, 'Wszystkie cele dnia').getByRole('rowheader').getByRole('link')
}

/** The names of the most discussed targets: a heading 3 each, a link to the target's card. */
function topLink(page: Page, name: string): Locator {
  return region(page, 'Najczęściej omawiane').getByRole('heading', { level: 3, name, exact: true }).getByRole('link')
}

function targetDialog(page: Page, name: string): Locator {
  return page.getByRole('dialog', { name, exact: true })
}

test.describe('anonimowy', () => {
  test.use({ modes: { AUTH: 'anonymous' } })

  test('logowanie prowadzi na przegląd dnia, a „Przegląd” jest bieżącą pozycją nawigacji', async ({ page }) => {
    await page.goto('/login')
    await main(page).getByLabel('E-mail', { exact: true }).fill('admin@szczur-radar.pl')
    await main(page).getByLabel('Hasło', { exact: true }).fill('dowolne-haslo')
    await main(page).getByRole('button', { name: 'Zaloguj się' }).click()

    await expect(page).toHaveURL('/')
    await expect(main(page).getByRole('heading', { level: 1, name: 'Przegląd dnia', exact: true })).toBeVisible()
    const nav = page.getByRole('banner').getByRole('navigation', { name: 'Główna', exact: true })
    await expect(nav.getByRole('link')).toHaveText(['Przegląd', 'Posty', 'Cele', 'Panel admina'])
    await expect(nav.getByRole('link', { name: 'Przegląd', exact: true })).toHaveAttribute('aria-current', 'page')
    await expect(nav.getByRole('link', { name: 'Posty', exact: true })).not.toHaveAttribute('aria-current', 'page')
  })

  test('logowanie z ekranu startowego wraca na przegląd dnia', async ({ page }) => {
    await page.goto('/')
    await expect(page).toHaveURL('/login?redirect=/')
    await main(page).getByLabel('E-mail', { exact: true }).fill('admin@szczur-radar.pl')
    await main(page).getByLabel('Hasło', { exact: true }).fill('dowolne-haslo')
    await main(page).getByRole('button', { name: 'Zaloguj się' }).click()

    await expect(page).toHaveURL('/')
    await expect(main(page).getByRole('heading', { level: 1, name: 'Przegląd dnia', exact: true })).toBeVisible()
  })
})

test('zmiana dnia przyciskami i polem zmienia liczby, cele i dzień w adresie', async ({ page }) => {
  await page.goto(DAY)
  await expect(main(page).getByText('poniedziałek, 12 października 2026', { exact: true })).toBeVisible()
  await expect(figure(page, 'Posty')).toContainText('60')
  await expect(figure(page, 'Posty')).toContainText('Wykop 36, Reddit 24')
  await expect(topLink(page, 'banki')).toBeVisible()
  const next = main(page).getByRole('button', { name: 'Następny dzień', exact: true })
  await expect(next).toBeEnabled()

  await main(page).getByRole('button', { name: 'Poprzedni dzień', exact: true }).click()

  await expect(page).toHaveURL('/?day=2026-10-11')
  await expect(main(page).getByText('niedziela, 11 października 2026', { exact: true })).toBeVisible()
  await expect(figure(page, 'Posty')).toContainText('66')
  await expect(region(page, 'Najczęściej omawiane').getByRole('heading', { level: 3 })).toHaveText([
    'CDR',
    'rynek',
    'banki',
  ])
  await expect(main(page).getByLabel('Dzień', { exact: true })).toHaveValue('2026-10-11')
  await expect(main(page).getByRole('heading', { level: 1, name: 'Przegląd dnia' })).toBeFocused()

  await next.click()
  await expect(page).toHaveURL(DAY)
  await expect(figure(page, 'Posty')).toContainText('60')

  const field = main(page).getByLabel('Dzień', { exact: true })
  await field.fill('2026-10-10')

  await expect(page).toHaveURL('/?day=2026-10-10')
  await expect(figure(page, 'Posty')).toContainText('2')
  await expect(rowLinks(page)).toHaveText(['banki', 'PKO'])
  await expect(field).toBeFocused()

  // Yesterday is the latest day: no next one, and the default day has no key in the address.
  await field.fill('2026-10-19')
  await expect(page).toHaveURL('/')
  await expect(next).toBeDisabled()
})

test('„Wszystkie” zwiększa „Posty” o posty nieinwestycyjne, a liczby celów zostają', async ({ page }) => {
  await page.goto(DAY)
  const scope = main(page).getByRole('group', { name: 'Zakres postów', exact: true })
  await expect(scope.getByRole('button', { name: 'Inwestycyjne 60' })).toHaveAttribute('aria-pressed', 'true')
  await expect(figure(page, 'Posty')).toContainText('60')
  await expect(figure(page, 'Cele ze stanowiskiem')).toContainText('11')
  await expect(figure(page, 'Cele ze stanowiskiem')).toContainText('131 stanowisk autorów')

  await scope.getByRole('button', { name: 'Wszystkie 78' }).click()

  await expect(page).toHaveURL(`${DAY}&scope=all`)
  await expect(scope.getByRole('button', { name: 'Wszystkie 78' })).toHaveAttribute('aria-pressed', 'true')
  await expect(figure(page, 'Posty')).toContainText('78')
  await expect(figure(page, 'Posty')).toContainText('Wykop 52, Reddit 26')
  await expect(figure(page, 'Cele ze stanowiskiem')).toContainText('11')
  await expect(figure(page, 'Cele ze stanowiskiem')).toContainText('131 stanowisk autorów')
  await expect(rowLinks(page)).toHaveText(BY_POSTS)
})

test('klik nazwy celu w karcie i w tabeli otwiera kartę dnia z kluczami przeglądu, a „Następny cel” idzie po tabeli', async ({
  page,
}) => {
  await page.goto(`${DAY}&scope=all`)
  await topLink(page, 'banki').click()

  await expect(page).toHaveURL(`/day/banki?day=2026-10-12&scope=all`)
  const dialog = targetDialog(page, 'banki')
  await expect(dialog).toBeVisible()
  await expect(dialog.getByText(`Cel 1 z ${BY_POSTS.length}`, { exact: true })).toBeVisible()
  await expect(rowLinks(page).filter({ hasText: 'banki' })).toHaveAttribute('aria-current', 'true')

  await dialog.getByRole('button', { name: 'Następny cel', exact: true }).click()

  await expect(page).toHaveURL(`/day/cdr?day=2026-10-12&scope=all`)
  await expect(targetDialog(page, 'CDR')).toBeVisible()
  await expect(targetDialog(page, 'CDR').getByText(`Cel 2 z ${BY_POSTS.length}`, { exact: true })).toBeVisible()

  await page.keyboard.press('Escape')
  await expect(page.getByRole('dialog')).toHaveCount(0)
  await expect(page).toHaveURL(`${DAY}&scope=all`)

  await rowLinks(page).filter({ hasText: 'Orlen' }).click()
  await expect(page).toHaveURL(`/day/orlen?day=2026-10-12&scope=all`)
  await expect(targetDialog(page, 'Orlen')).toBeVisible()
  await expect(targetDialog(page, 'Orlen').getByText(`Cel 8 z ${BY_POSTS.length}`, { exact: true })).toBeVisible()
})

test('Esc zamyka kartę i przywraca fokus na odnośnik, którym ją otwarto', async ({ page }) => {
  await page.goto(DAY)

  // From a card of the day: back to its heading's link, though the target has a row too.
  await topLink(page, 'CDR').click()
  await expect(targetDialog(page, 'CDR')).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(page.getByRole('dialog')).toHaveCount(0)
  await expect(topLink(page, 'CDR')).toBeFocused()

  // From the table: back to the name in its row.
  await rowLinks(page).filter({ hasText: 'CDR' }).click()
  await expect(targetDialog(page, 'CDR')).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(page.getByRole('dialog')).toHaveCount(0)
  await expect(rowLinks(page).filter({ hasText: 'CDR' })).toBeFocused()
})

test('klik posta w karcie celu dnia otwiera post nad listą postów tego celu z tego dnia', async ({ page }) => {
  await page.goto(DAY)
  const card = region(page, 'Najczęściej omawiane').getByRole('article').filter({
    has: page.getByRole('heading', { level: 3, name: 'banki', exact: true }),
  })
  const post = card.getByRole('listitem').first().getByRole('link')
  await expect(post).toContainText('Post użytkownika uzytkownik2')

  await post.click()

  await expect(page).toHaveURL(/^http:\/\/[^/]+\/posts\/[0-9a-f-]+\?target=banki&from=2026-10-12&to=2026-10-12$/)
  await expect(page.getByRole('dialog', { name: 'Post użytkownika uzytkownik2', exact: true })).toBeVisible()
  await expect(main(page).getByRole('heading', { level: 1, name: 'Posty', exact: true })).toBeVisible()
  await expect(
    main(page).getByRole('list', { name: 'Włączone filtry', exact: true }).getByRole('button', { name: /^Usuń filtr: / }),
  ).toHaveText(['Cel: banki', '12.10.2026'])
})

test('pusty dzień daje „Pokaż ostatni dzień z danymi”, który przechodzi do 12.10', async ({ page }) => {
  await page.goto('/')
  await expect(main(page).getByRole('heading', { level: 2, name: 'Brak postów z tego dnia', exact: true })).toBeVisible()
  await expect(main(page).getByRole('button', { name: 'Następny dzień', exact: true })).toBeDisabled()

  await main(page).getByRole('button', { name: 'Pokaż ostatni dzień z danymi', exact: true }).click()

  await expect(page).toHaveURL(DAY)
  await expect(figure(page, 'Posty')).toContainText('60')
  await expect(rowLinks(page)).toHaveText(BY_POSTS)
})

test('dzień po wczoraj w polu daje błąd pod polem, a adres się nie zmienia', async ({ page }) => {
  await page.goto(DAY)
  const field = main(page).getByLabel('Dzień', { exact: true })
  await expect(field).toHaveAttribute('max', '2026-10-19')

  await field.fill('2026-10-21')

  await expect(field).toHaveAttribute('aria-invalid', 'true')
  await expect(field).toHaveAccessibleDescription('Wybierz dzień nie późniejszy niż wczoraj.')
  await expect(field).toBeFocused()
  await expect(page).toHaveURL(DAY)
  await expect(figure(page, 'Posty')).toContainText('60')
})

test.describe('przegląd w trakcie wczytywania', () => {
  test.use({ modes: { OVERVIEW: 'loading' } })

  test('ładowanie przeglądu pokazuje szkielet liczb i sekcji, a tabela działa', async ({ page }) => {
    await page.goto(DAY)
    await expect(main(page).getByRole('term')).toHaveText(TERMS)
    const top = region(page, 'Najczęściej omawiane')
    await expect(top).toHaveAttribute('aria-busy', 'true')
    await expect(top.getByText('Wczytywanie…')).toBeAttached()
    await expect(rowLinks(page)).toHaveText(BY_POSTS)
    await expect(main(page).getByRole('group', { name: 'Zakres postów', exact: true }).getByRole('button').first())
      .toBeDisabled()
  })
})

test.describe('przegląd z błędem', () => {
  test.use({ modes: { OVERVIEW: 'error' } })

  test('błąd przeglądu pozwala ponowić to samo żądanie, a tabela działa', async ({ page }) => {
    await page.goto(DAY)
    const title = main(page).getByRole('alert').getByRole('heading', {
      level: 2,
      name: 'Nie udało się wczytać przeglądu dnia',
      exact: true,
    })
    await expect(title).toBeVisible()
    await expect(rowLinks(page)).toHaveText(BY_POSTS)

    const retried = page.waitForRequest((request) => {
      const url = new URL(request.url())
      return request.method() === 'GET' && url.pathname === '/api/overview' && url.searchParams.get('day') === '2026-10-12'
    })
    await main(page).getByRole('button', { name: 'Spróbuj ponownie', exact: true }).click()
    await retried

    await expect(title).toBeVisible()
    await expect(page).toHaveURL(DAY)
  })
})

test.describe('wąski ekran', () => {
  test.use({ viewport: { width: 320, height: 640 } })

  test('przegląd przy 320 px nie przewija się w poziomie', async ({ page }) => {
    await page.goto(DAY)
    await expect(rowLinks(page)).toHaveText(BY_POSTS)
    await expect(topLink(page, 'banki')).toBeVisible()
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(320)
  })
})
