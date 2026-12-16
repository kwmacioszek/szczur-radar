// A target's card in a panel over the catalogue (S-58, ui-design.md "Kontrakt dla testów E2E", row `target`): a
// target's name opens it as a modal dialog named by the target, at the target's own address with the catalogue's keys,
// the focus in it and the row selected; its bar has „Cel · <kind> · <period>”, the place „N z M” in the catalogue's
// order with "Poprzedni cel" and "Następny cel", and "Zamknij cel"; the card shows the share of the stances (the image
// „Stanowiska wobec …”), the group "Zakres postów o celu", the heading "Wypowiedzi" with the newest statements, each
// title leading to its post, and "Wszystkie posty o …" leading to the list of the target's posts in the card's days.
// "Zamknij cel", Escape and the browser's "back" close it, the focus back on the row's name.
// The dialog is moved out of the app to the body, so it is found in the page, not in `main`.
import type { Locator, Page } from '@playwright/test'
import { expect, test } from './fixtures.ts'

// dev/mock-api.js (e2e/targets.spec.ts): with the stopped clock (FIXED_NOW, 20.10.2026) only "30 dni" has targets, 11
// of them on one page, the most posts first. "30 dni" are the Warsaw days 20.09–19.10.2026.
const CATALOGUE = '/targets?period=30d'
const BY_POSTS = ['banki', 'CDR', 'PKO', 'rynek', 'Allegro', 'Lotos', 'Orlen', 'PGE', 'PKN', 'ropa', 'XTB']
const TARGETS_30D = BY_POSTS.length
const FROM = '2026-09-20'
const TO = '2026-10-19'
const DAYS = '20.09–19.10.2026'
// "Orlen" (key orlen): 24 investment posts, every one bullish (the link of variant 5); its newest is post 5, a Reddit
// link with the title below. The card shows 20 of them.
const ORLEN = '/targets/orlen?period=30d'
const ORLEN_POSTS = 24
const ORLEN_STANCES = `Stanowiska wobec Orlen: ${ORLEN_POSTS} wzrostowe, 0 spadkowych, 0 pozostałych`
const ORLEN_TITLE = 'Orlen ogłasza buyback za 4 mld zł'
const POST_5 = '/posts/00000000-0000-4000-8000-000400000005'

/** The links of the targets' names: each the header of its row. */
function targetLinks(main: Locator): Locator {
  return main.getByRole('table').getByRole('rowheader').getByRole('link')
}

/** The link of the target named `name` in its row. */
function targetLink(page: Page, name: string): Locator {
  return targetLinks(page.getByRole('main')).filter({ hasText: name })
}

/** The dialog of the target named `name`. */
function targetDialog(page: Page, name: string): Locator {
  return page.getByRole('dialog', { name, exact: true })
}

function cardScopeOption(dialog: Locator, name: string): Locator {
  return dialog.getByRole('group', { name: 'Zakres postów o celu', exact: true }).getByRole('button', { name, exact: true })
}

/** The cells of a target's row: posts, bullish, bearish, other (the share's bar is an image, not text). */
async function rowCounts(page: Page, name: string): Promise<string[]> {
  // `has` is matched inside each row, so its locator starts at the row's header, not at `main`.
  const header = page.getByRole('rowheader').getByRole('link', { name, exact: true })
  const row = page.getByRole('main').getByRole('table').getByRole('row').filter({ has: header })
  return row.getByRole('cell').allTextContents().then((cells) => cells.slice(0, 4))
}

test('klik nazwy celu otwiera kartę w panelu nad katalogiem, z adresem celu, fokusem w panelu i zaznaczonym wierszem', async ({ page }) => {
  await page.goto(CATALOGUE)
  const link = targetLink(page, 'Orlen')

  await link.click()

  const dialog = targetDialog(page, 'Orlen')
  await expect(dialog).toBeVisible()
  await expect(dialog).toHaveAttribute('aria-modal', 'true')
  await expect(page).toHaveURL(ORLEN)
  await expect(dialog.getByRole('heading', { level: 2, name: 'Orlen', exact: true })).toBeFocused()
  await expect(link).toHaveAttribute('aria-current', 'true')
  // The bar: the kind and the period, then the target's place in the catalogue's order (BY_POSTS).
  await expect(dialog.getByText('spółka', { exact: true })).toBeVisible()
  await expect(dialog.getByText('ostatnie 30 dni', { exact: true })).toBeVisible()
  await expect(dialog.getByText(`Cel 7 z ${TARGETS_30D}`, { exact: true })).toBeVisible()
  // The card counts what the catalogue's row counts.
  expect(await rowCounts(page, 'Orlen')).toEqual([String(ORLEN_POSTS), String(ORLEN_POSTS), '0', '0'])
  await expect(dialog.getByRole('img', { name: ORLEN_STANCES, exact: true })).toBeVisible()
  await expect(cardScopeOption(dialog, `Inwestycyjne ${ORLEN_POSTS}`)).toHaveAttribute('aria-pressed', 'true')
  await expect(cardScopeOption(dialog, `Wszystkie ${ORLEN_POSTS}`)).toBeVisible()
  const statements = dialog.getByRole('region', { name: 'Wypowiedzi', exact: true })
  await expect(statements.getByRole('heading', { level: 3, name: 'Wypowiedzi', exact: true })).toBeVisible()
  await expect(statements.getByRole('link', { name: ORLEN_TITLE, exact: true })).toHaveCount(20)
  await expect(statements.getByText(`Pokazano 20 z ${ORLEN_POSTS}`, { exact: true })).toBeVisible()
  // The catalogue stays under the panel, inert: its row takes no focus.
  await expect(page.getByRole('main').getByRole('heading', { level: 1, name: 'Cele', exact: true })).toBeVisible()
  await link.focus()
  await expect(link).not.toBeFocused()
})

test('„Zamknij cel” zamyka kartę, oddaje fokus nazwie celu i wraca do katalogu z tym samym adresem', async ({ page }) => {
  await page.goto(CATALOGUE)
  const link = targetLink(page, 'Orlen')
  await link.click()
  const dialog = targetDialog(page, 'Orlen')
  await expect(dialog).toBeVisible()

  await dialog.getByRole('button', { name: 'Zamknij cel', exact: true }).click()

  await expect(dialog).toHaveCount(0)
  await expect(page).toHaveURL(CATALOGUE)
  await expect(link).toBeFocused()
  await expect(link).not.toHaveAttribute('aria-current', 'true')
})

test('Esc zamyka kartę, oddaje fokus nazwie celu i wraca do katalogu z tym samym adresem', async ({ page }) => {
  await page.goto(CATALOGUE)
  const link = targetLink(page, 'Orlen')
  await link.click()
  const dialog = targetDialog(page, 'Orlen')
  await expect(dialog).toBeVisible()

  await page.keyboard.press('Escape')

  await expect(dialog).toHaveCount(0)
  await expect(page).toHaveURL(CATALOGUE)
  await expect(link).toBeFocused()
})

test('„Następny cel” pokazuje następny cel katalogu z jego adresem i licznikiem, a fokus zostaje na przycisku', async ({ page }) => {
  await page.goto(CATALOGUE)
  await targetLink(page, 'Orlen').click()
  const orlen = targetDialog(page, 'Orlen')
  await expect(orlen.getByText(`Cel 7 z ${TARGETS_30D}`, { exact: true })).toBeVisible()
  // Nothing is announced on opening: the name names the dialog and takes the focus.
  await expect(orlen.getByRole('status')).toHaveText('')

  await orlen.getByRole('button', { name: 'Następny cel', exact: true }).click()

  const dialog = targetDialog(page, 'PGE')
  await expect(dialog).toBeVisible()
  await expect(page).toHaveURL('/targets/pge?period=30d')
  await expect(dialog.getByText(`Cel 8 z ${TARGETS_30D}`, { exact: true })).toBeVisible()
  await expect(dialog.getByRole('button', { name: 'Następny cel', exact: true })).toBeFocused()
  await expect(dialog.getByRole('status')).toHaveText(`Cel 8 z ${TARGETS_30D}: PGE`)
  await expect(targetLink(page, 'PGE')).toHaveAttribute('aria-current', 'true')
  await expect(targetLink(page, 'Orlen')).not.toHaveAttribute('aria-current', 'true')
})

test('na pierwszym celu katalogu „Poprzedni cel” jest wyłączony', async ({ page }) => {
  await page.goto(CATALOGUE)

  await targetLink(page, 'banki').click()

  const dialog = targetDialog(page, 'banki')
  await expect(dialog.getByText(`Cel 1 z ${TARGETS_30D}`, { exact: true })).toBeVisible()
  await expect(dialog.getByRole('button', { name: 'Poprzedni cel', exact: true })).toBeDisabled()
  await expect(dialog.getByRole('button', { name: 'Następny cel', exact: true })).toBeEnabled()
})

test('klik tytułu wypowiedzi otwiera post w panelu nad listą postów z filtrem celu i dni karty', async ({ page }) => {
  await page.goto(ORLEN)
  const dialog = targetDialog(page, 'Orlen')

  // The newest statement first.
  await dialog.getByRole('link', { name: ORLEN_TITLE, exact: true }).first().click()

  await expect(page).toHaveURL(`${POST_5}?target=orlen&from=${FROM}&to=${TO}`)
  await expect(targetDialog(page, 'Orlen')).toHaveCount(0)
  await expect(page.getByRole('dialog', { name: ORLEN_TITLE, exact: true })).toBeVisible()
  const main = page.getByRole('main')
  await expect(main.getByRole('heading', { level: 1, name: 'Posty', exact: true })).toBeVisible()
  await expect(main.getByRole('list', { name: 'Włączone filtry', exact: true }).getByRole('button', { name: /^Usuń filtr: / }))
    .toHaveText(['Cel: orlen', DAYS])
  await expect(page.getByRole('banner').getByRole('link', { name: 'Posty', exact: true })).toHaveAttribute(
    'aria-current',
    'page',
  )
})

test('„Wszystkie posty o …” prowadzi do listy dokładnie tych postów, które liczy karta, ze znacznikiem „Cel”', async ({ page }) => {
  await page.goto(ORLEN)
  const dialog = targetDialog(page, 'Orlen')

  await dialog.getByRole('link', { name: 'Wszystkie posty o Orlen', exact: true }).click()

  await expect(page).toHaveURL(`/posts?target=orlen&from=${FROM}&to=${TO}`)
  await expect(page.getByRole('dialog')).toHaveCount(0)
  const main = page.getByRole('main')
  await expect(main.getByRole('heading', { level: 1, name: 'Posty', exact: true })).toBeVisible()
  await expect(main.getByRole('list', { name: 'Włączone filtry', exact: true }).getByRole('button', { name: /^Usuń filtr: / }))
    .toHaveText(['Cel: orlen', DAYS])
  // The list's target is the card's key exactly: the same posts as the card counted.
  await expect(main.getByRole('group', { name: 'Zakres postów', exact: true })
    .getByRole('button', { name: `Inwestycyjne ${ORLEN_POSTS}`, exact: true })).toHaveAttribute('aria-pressed', 'true')
  // The target has no field of the panel: "Filtry" counts only the range of days.
  await expect(main.getByRole('search', { name: 'Filtr postów', exact: true })
    .getByRole('button', { name: 'Filtry: 1', exact: true })).toBeVisible()
})

test('„Wszystkie” w zakresie postów o celu zapisuje zakres w adresie, a liczby obu zakresów są równe', async ({ page }) => {
  await page.goto(ORLEN)
  const dialog = targetDialog(page, 'Orlen')
  await expect(cardScopeOption(dialog, `Inwestycyjne ${ORLEN_POSTS}`)).toHaveAttribute('aria-pressed', 'true')

  await cardScopeOption(dialog, `Wszystkie ${ORLEN_POSTS}`).click()

  await expect(page).toHaveURL(`${ORLEN}&scope=all`)
  await expect(cardScopeOption(dialog, `Wszystkie ${ORLEN_POSTS}`)).toHaveAttribute('aria-pressed', 'true')
  await expect(cardScopeOption(dialog, `Inwestycyjne ${ORLEN_POSTS}`)).toHaveAttribute('aria-pressed', 'false')
  await expect(dialog.getByRole('img', { name: ORLEN_STANCES, exact: true })).toBeVisible()
  // The catalogue under it follows the address.
  await expect(page.getByRole('main').getByRole('group', { name: 'Zakres postów', exact: true })
    .getByRole('button', { name: 'Wszystkie 165', exact: true })).toHaveAttribute('aria-pressed', 'true')

  // The way to the list keeps the scope.
  await dialog.getByRole('link', { name: 'Wszystkie posty o Orlen', exact: true }).click()

  await expect(page).toHaveURL(`/posts?target=orlen&from=${FROM}&to=${TO}&scope=all`)
  await expect(page.getByRole('main').getByRole('group', { name: 'Zakres postów', exact: true })
    .getByRole('button', { name: `Wszystkie ${ORLEN_POSTS}`, exact: true })).toHaveAttribute('aria-pressed', 'true')
})

test('po zmianie zakresu na karcie „wstecz” przeglądarki nadal zamyka kartę, zamiast wracać do poprzedniego zakresu', async ({ page }) => {
  await page.goto(CATALOGUE)
  const link = targetLink(page, 'Orlen')
  await link.click()
  const dialog = targetDialog(page, 'Orlen')
  await cardScopeOption(dialog, `Wszystkie ${ORLEN_POSTS}`).click()
  await expect(page).toHaveURL(`${ORLEN}&scope=all`)

  await page.goBack()

  await expect(dialog).toHaveCount(0)
  await expect(page).toHaveURL(CATALOGUE)
  await expect(link).toBeFocused()
})

test('po zmianie zakresu na karcie „Zamknij cel” wraca do katalogu w tym zakresie, a „wstecz” nie otwiera karty ponownie', async ({ page }) => {
  await page.goto(CATALOGUE)
  const link = targetLink(page, 'Orlen')
  await link.click()
  const dialog = targetDialog(page, 'Orlen')
  await cardScopeOption(dialog, `Wszystkie ${ORLEN_POSTS}`).click()
  await expect(page).toHaveURL(`${ORLEN}&scope=all`)

  await dialog.getByRole('button', { name: 'Zamknij cel', exact: true }).click()

  await expect(dialog).toHaveCount(0)
  await expect(page).toHaveURL(`${CATALOGUE}&scope=all`)
  await expect(link).toBeFocused()

  await page.goBack()

  await expect(page).toHaveURL(CATALOGUE)
  await expect(page.getByRole('dialog')).toHaveCount(0)
})

test('adres karty z kluczem w innej pisowni przechodzi na klucz katalogu, z zaznaczonym wierszem i miejscem w katalogu', async ({ page }) => {
  await page.goto('/targets/%23ORLEN?period=30d')

  const dialog = targetDialog(page, 'Orlen')
  await expect(dialog.getByRole('img', { name: ORLEN_STANCES, exact: true })).toBeVisible()
  await expect(page).toHaveURL(ORLEN)
  await expect(dialog.getByText(`Cel 7 z ${TARGETS_30D}`, { exact: true })).toBeVisible()
  await expect(targetLink(page, 'Orlen')).toHaveAttribute('aria-current', 'true')
})

test('wejście wprost na adres karty pokazuje katalog pod panelem i kartę z miejscem w katalogu', async ({ page }) => {
  await page.goto(ORLEN)

  const dialog = targetDialog(page, 'Orlen')
  await expect(dialog).toBeVisible()
  await expect(dialog.getByRole('heading', { level: 2, name: 'Orlen', exact: true })).toBeFocused()
  await expect(dialog.getByText(`Cel 7 z ${TARGETS_30D}`, { exact: true })).toBeVisible()
  const main = page.getByRole('main')
  await expect(targetLinks(main)).toHaveText(BY_POSTS)
  await expect(targetLink(page, 'Orlen')).toHaveAttribute('aria-current', 'true')

  await dialog.getByRole('button', { name: 'Zamknij cel', exact: true }).click()

  await expect(page).toHaveURL(CATALOGUE)
  await expect(targetLink(page, 'Orlen')).toBeFocused()
})

test.describe('bez sesji', () => {
  test.use({ modes: { AUTH: 'anonymous' } })

  test('anonimowy link do karty celu prowadzi przez logowanie z powrotem do tej karty', async ({ page }) => {
    await page.goto(ORLEN)

    await expect(page).toHaveURL(/^http:\/\/[^/]+\/login\?redirect=/)
    const main = page.getByRole('main')
    await expect(main.getByRole('heading', { level: 1, name: 'Logowanie' })).toBeVisible()

    await main.getByLabel('E-mail', { exact: true }).fill('jan.kowalski@example.com')
    await main.getByLabel('Hasło', { exact: true }).fill('dowolne-haslo')
    await main.getByRole('button', { name: 'Zaloguj się' }).click()

    await expect(page).toHaveURL(ORLEN)
    await expect(targetDialog(page, 'Orlen')).toBeVisible()
    await expect(main.getByRole('heading', { level: 1, name: 'Cele', exact: true })).toBeVisible()
  })
})

test.describe('wczytywanie', () => {
  test.use({ modes: { MODE: 'loading' } })

  test('karta w trakcie wczytywania pokazuje szkielet w panelu nazwanym kluczem celu', async ({ page }) => {
    await page.goto(ORLEN)

    // The catalogue loads too, so the row's name is not there yet: the key names the dialog.
    const dialog = targetDialog(page, 'orlen')
    await expect(dialog).toBeVisible()
    await expect(dialog.getByText('Wczytywanie…', { exact: true })).toBeVisible()
    await expect(dialog.getByRole('img', { name: /^Stanowiska wobec / })).toHaveCount(0)
    await expect(dialog.getByRole('button', { name: 'Zamknij cel', exact: true })).toBeEnabled()
  })
})

test.describe('błąd', () => {
  test.use({ modes: { MODE: 'error' } })

  test('błąd karty pozwala ponowić to samo żądanie, a panel zostaje nazwany celem', async ({ page }) => {
    await page.goto(ORLEN)
    const dialog = targetDialog(page, 'orlen')
    const alert = dialog.getByRole('alert')
    await expect(alert).toContainText('Nie udało się wczytać celu')

    const retried = page.waitForRequest((request) => {
      const url = new URL(request.url())
      return request.method() === 'GET' && url.pathname === '/api/targets/card'
        && url.searchParams.get('key') === 'orlen' && url.searchParams.get('period') === '30d'
    })
    await alert.getByRole('button', { name: 'Spróbuj ponownie', exact: true }).click()
    await retried

    await expect(dialog.getByRole('alert')).toContainText('Nie udało się wczytać celu')
    await expect(page).toHaveURL(ORLEN)
  })
})

test.describe('na wąskim ekranie', () => {
  test.use({ viewport: { width: 375, height: 812 } })

  test('przy 375 px karta zajmuje całe okno, a „wstecz” przeglądarki zamyka ją i wraca do katalogu', async ({ page }) => {
    await page.goto(CATALOGUE)
    const link = targetLink(page, 'Orlen')
    await link.click()
    const dialog = targetDialog(page, 'Orlen')
    await expect(dialog.getByRole('img', { name: ORLEN_STANCES, exact: true })).toBeVisible()

    // Once it has slid in (it moves only by `transform`, where motion is welcome).
    await expect.poll(() => dialog.boundingBox()).toEqual({ x: 0, y: 0, width: 375, height: 812 })

    await page.goBack()

    await expect(dialog).toHaveCount(0)
    await expect(page).toHaveURL(CATALOGUE)
    await expect(link).toBeFocused()
  })
})

test.describe('na ekranie 320 px', () => {
  test.use({ viewport: { width: 320, height: 640 } })

  test('przy 320 px karta z paskiem, wypowiedziami i stopką mieści się w szerokości ekranu', async ({ page }) => {
    await page.goto(CATALOGUE)
    await targetLink(page, 'Orlen').click()
    const dialog = targetDialog(page, 'Orlen')
    await expect(dialog.getByText(`Pokazano 20 z ${ORLEN_POSTS}`, { exact: true })).toBeVisible()
    // Once it has slid in.
    await expect.poll(() => dialog.boundingBox()).toEqual({ x: 0, y: 0, width: 320, height: 640 })

    for (const name of ['Poprzedni cel', 'Następny cel', 'Zamknij cel']) {
      const box = await dialog.getByRole('button', { name, exact: true }).boundingBox()
      expect(box!.x).toBeGreaterThanOrEqual(0)
      expect(box!.x + box!.width).toBeLessThanOrEqual(320)
    }
    // Nothing in the card is wider than the screen: no horizontal scroll, in the panel or in its scrolling body.
    expect(
      await dialog.evaluate((element) =>
        [element, ...element.querySelectorAll('*')]
          .filter((node) => node === element || ['auto', 'scroll'].includes(getComputedStyle(node).overflowX))
          .every((node) => node.scrollWidth <= node.clientWidth),
      ),
    ).toBe(true)

    await page.goBack()

    await expect(dialog).toHaveCount(0)
    await expect(page).toHaveURL(CATALOGUE)
  })
})
