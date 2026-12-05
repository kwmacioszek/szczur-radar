// The panel of a post over the list (S-51, ui-design.md "Kontrakt dla testów E2E", row `post`): a row opens it as a
// modal dialog with its own address, the focus in it and the row selected; "Zamknij post", Escape and the browser's
// "back" close it, the focus back on the row and the list's address with its filter and page; Tab stays inside;
// "Surowe dane" shows the source's JSON; a post off the page and an unknown id are read by the panel itself.
// "Poprzedni post" and "Następny post" (S-53) step through the list under the panel, across its pages too, with the
// count "N z M" in the bar; a post off the page on screen has neither.
// The dialog is moved out of the app to the body, so it is found in the page, not in `main`.
import type { Locator, Page } from '@playwright/test'
import { expect, test } from './fixtures.ts'

// dev/mock-api.js: feed post n is 00000000-0000-4000-8000-0004 followed by n as 8 digits; post 0 (variant 0, a Wykop
// entry without a title, by uzytkownik0) is the first row of the first page, about CDR; post 70 (variant 4, the
// prefilter's) is on no page of the default scope, yet its link opens it.
const postPath = (n: number) => `/posts/00000000-0000-4000-8000-0004${String(n).padStart(8, '0')}`
const POST_0_NAME = 'Wpis użytkownika uzytkownik0'
// With the filter "wzrostowo" 80 investment posts match (variants 0, 2 and 5, without the 10 not investment related
// ones): the second page has 30 rows, the first of them post 104, a Reddit post without a title.
const BULLISH_PAGE_1 = '/posts?page=1&direction=bullish'
const BULLISH_PAGE_1_FIRST = 'Post użytkownika uzytkownik104'

// The highlight (S-53, ui-design.md "Cytat w treści"): post 0 quotes its text, post 1 (a link without a body) and post 5
// (the Orlen link, the fifth row: post 4 is not in the default scope) quote their whole title, post 4 is the
// prefilter's (no target, no claim: nothing to highlight), opened by its link.
const HIGHLIGHT = 'Podświetl fragmenty, na których oparto ocenę'
const POST_0_BODY =
  'CDR po wynikach -8% na otwarciu, ktoś jeszcze trzyma? Ja dobieram, bo wycena po spadku wygląda rozsądnie, a guidance na Q4 nie zmieniło się mimo opóźnienia premiery. Zobaczymy, czy rynek to doceni przed świętami, bo historycznie grudzień był dla nich mocny, a sentyment na forum jest teraz fatalny.'
const POST_0_MARKS = [
  'CDR',
  'Ja dobieram',
  'wycena po spadku wygląda rozsądnie',
  'guidance na Q4 nie zmieniło się mimo opóźnienia premiery',
  'rynek',
]
const KNF_TITLE = 'KNF ostrzega przed nowym schematem piramidy finansowej'
const ORLEN_TITLE = 'Orlen ogłasza buyback za 4 mld zł'
const ORLEN_ROW = 4

// The steps (S-53) in the default scope, 128 investment posts on 3 pages: post 63 (a comment) is the last row of the
// first page and post 65 (the Orlen link) the first of the second; post 164 (a Reddit post) ends the list, after
// post 163 (the KNF link). With the filter "wzrostowo" (80 posts, 2 pages) post 102 ends its first page and post 104
// begins the second.
const POST_63_NAME = 'Komentarz użytkownika uzytkownik63'
const BULLISH = '/posts?direction=bullish'
const BULLISH_LAST_OF_PAGE_0 = 49

/** The texts of the `mark` elements in `scope`, in order: a `mark` has no role a locator could find it by. */
function markedTexts(scope: Locator): Promise<(string | null)[]> {
  return scope.evaluate((element) => Array.from(element.getElementsByTagName('mark'), (mark) => mark.textContent))
}

/** The nth row (from 0) of the page of the list on screen. */
function row(page: Page, n: number) {
  return page.getByRole('main').getByRole('listitem').getByRole('link').nth(n)
}

/** The dialog of the post named `name`. */
function postDialog(page: Page, name: string) {
  return page.getByRole('dialog', { name, exact: true })
}

/** The first row of the list on screen. */
function firstRow(page: Page) {
  // The first row's link: the markers of the filter over the list are list items too, without a link.
  return page.getByRole('main').getByRole('listitem').getByRole('link').first()
}

test('klik wiersza otwiera post w panelu nad listą, z jego adresem, fokusem w panelu i zaznaczonym wierszem', async ({ page }) => {
  await page.goto('/posts')
  const row = firstRow(page)

  await row.click()

  const dialog = postDialog(page, POST_0_NAME)
  await expect(dialog).toBeVisible()
  await expect(dialog).toHaveAttribute('aria-modal', 'true')
  await expect(page).toHaveURL(postPath(0))
  await expect(dialog.getByRole('heading', { level: 2, name: POST_0_NAME, exact: true })).toBeFocused()
  await expect(row).toHaveAttribute('aria-current', 'true')
  await expect(dialog.getByRole('heading', { level: 3, name: 'Ocena', exact: true })).toBeVisible()
  await expect(dialog.getByRole('heading', { level: 4, name: 'CDR', exact: true })).toBeVisible()
  await expect(dialog.getByRole('link', { name: 'Otwórz oryginał na wykop.pl (otwiera się w nowej karcie)', exact: true }))
    .toHaveAttribute('target', '_blank')
  // The list stays under the panel, inert: one main and its heading.
  await expect(page.getByRole('main').getByRole('heading', { level: 1, name: 'Posty', exact: true })).toBeVisible()
  // Inert under the panel: its row takes no focus, which stays on the dialog's heading.
  await row.focus()
  await expect(row).not.toBeFocused()
  await expect(dialog.getByRole('heading', { level: 2, name: POST_0_NAME, exact: true })).toBeFocused()
})

test('„Zamknij post” zamyka panel, oddaje fokus wierszowi i wraca do listy z tym samym filtrem i stroną', async ({ page }) => {
  await page.goto(BULLISH_PAGE_1)
  const row = firstRow(page)
  await row.click()
  const dialog = postDialog(page, BULLISH_PAGE_1_FIRST)
  await expect(dialog).toBeVisible()
  await expect(page).toHaveURL(`${postPath(104)}?page=1&direction=bullish`)

  await dialog.getByRole('button', { name: 'Zamknij post', exact: true }).click()

  await expect(dialog).toHaveCount(0)
  await expect(page).toHaveURL(BULLISH_PAGE_1)
  await expect(row).toBeFocused()
  await expect(row).not.toHaveAttribute('aria-current', 'true')
  await expect(page.getByRole('main').getByText('Strona 2 z 2', { exact: true })).toBeVisible()
})

test('Esc zamyka panel, oddaje fokus wierszowi i wraca do listy z tym samym filtrem i stroną', async ({ page }) => {
  await page.goto(BULLISH_PAGE_1)
  const row = firstRow(page)
  await row.click()
  const dialog = postDialog(page, BULLISH_PAGE_1_FIRST)
  await expect(dialog).toBeVisible()

  await page.keyboard.press('Escape')

  await expect(dialog).toHaveCount(0)
  await expect(page).toHaveURL(BULLISH_PAGE_1)
  await expect(row).toBeFocused()
})

test('zamknięcie posta otwartego przy zakresie „Wszystkie” wraca na listę z tym samym zakresem i stroną', async ({ page }) => {
  await page.goto('/posts?scope=all&page=1')
  const main = page.getByRole('main')
  await expect(main.getByText('Strona 2 z 4', { exact: true })).toBeVisible()
  const row = firstRow(page)
  await row.click()
  const dialog = page.getByRole('dialog')
  await expect(dialog).toBeVisible()
  // Post 50, the first of the second page of every post.
  await expect(page).toHaveURL(`${postPath(50)}?scope=all&page=1`)

  await dialog.getByRole('button', { name: 'Zamknij post', exact: true }).click()

  await expect(dialog).toHaveCount(0)
  await expect(page).toHaveURL('/posts?scope=all&page=1')
  await expect(row).toBeFocused()
  await expect(main.getByText('Strona 2 z 4', { exact: true })).toBeVisible()
  await expect(main.getByRole('group', { name: 'Zakres postów', exact: true })
    .getByRole('button', { name: 'Wszystkie 165', exact: true })).toHaveAttribute('aria-pressed', 'true')
})

test('otwarcie i zamknięcie panelu nie przewija listy na górę', async ({ page }) => {
  await page.goto('/posts')
  const row = page.getByRole('main').getByRole('listitem').nth(30).getByRole('link')
  await row.scrollIntoViewIfNeeded()
  const scrolled = await page.evaluate(() => window.scrollY)
  expect(scrolled).toBeGreaterThan(0)

  await row.click()
  const dialog = page.getByRole('dialog')
  await expect(dialog).toBeVisible()
  expect(await page.evaluate(() => window.scrollY)).toBe(scrolled)

  await dialog.getByRole('button', { name: 'Zamknij post', exact: true }).click()

  await expect(dialog).toHaveCount(0)
  await expect(row).toBeFocused()
  await expect.poll(() => page.evaluate(() => window.scrollY)).toBe(scrolled)
})

test('Tab z ostatniego elementu panelu wraca na pierwszy, a Shift+Tab z pierwszego na ostatni', async ({ page }) => {
  await page.goto('/posts')
  await firstRow(page).click()
  const dialog = postDialog(page, POST_0_NAME)
  const close = dialog.getByRole('button', { name: 'Zamknij post', exact: true })
  const raw = dialog.getByRole('button', { name: 'Surowe dane', exact: true })
  await expect(dialog).toBeVisible()

  const next = dialog.getByRole('button', { name: 'Następny post', exact: true })
  await expect(dialog).toBeVisible()

  // The first control is the bar's "Następny post" ("Poprzedni post" is off on the list's first post), the last one
  // "Surowe dane" (its data closed).
  await expect(dialog.getByRole('button', { name: 'Poprzedni post', exact: true })).toBeDisabled()
  await raw.focus()
  await page.keyboard.press('Tab')
  await expect(next).toBeFocused()

  await page.keyboard.press('Shift+Tab')
  await expect(raw).toBeFocused()

  // Opened and closed again, the raw data hides its region: "Surowe dane" is the last control once more.
  await raw.click()
  await expect(dialog.getByRole('region', { name: 'Surowe dane posta', exact: true })).toBeVisible()
  await raw.click()
  await expect(raw).toHaveAttribute('aria-expanded', 'false')
  await page.keyboard.press('Tab')
  await expect(next).toBeFocused()
  await page.keyboard.press('Tab')
  await expect(close).toBeFocused()
})

test('„Surowe dane” rozwijają JSON źródła w regionie „Surowe dane posta”', async ({ page }) => {
  await page.goto('/posts')
  await firstRow(page).click()
  const dialog = postDialog(page, POST_0_NAME)
  const raw = dialog.getByRole('button', { name: 'Surowe dane', exact: true })
  await expect(raw).toHaveAttribute('aria-expanded', 'false')

  await raw.click()

  await expect(raw).toHaveAttribute('aria-expanded', 'true')
  await expect(dialog.getByRole('region', { name: 'Surowe dane posta', exact: true })).toContainText('"slug": "wpis-0"')
})

test.describe('surowe dane w trakcie wczytywania', () => {
  test.use({ modes: { MODE: 'raw-loading' } })

  test('surowe dane w trakcie wczytywania pokazują szkielet', async ({ page }) => {
    await page.goto('/posts')
    await firstRow(page).click()
    const dialog = postDialog(page, POST_0_NAME)

    await dialog.getByRole('button', { name: 'Surowe dane', exact: true }).click()

    await expect(dialog.getByText('Wczytywanie…', { exact: true })).toBeVisible()
    await expect(dialog.getByRole('region', { name: 'Surowe dane posta', exact: true })).toHaveCount(0)
  })
})

test.describe('błąd surowych danych', () => {
  test.use({ modes: { MODE: 'raw-error' } })

  test('błąd surowych danych pozwala je ponowić, a ocena zostaje', async ({ page }) => {
    await page.goto('/posts')
    await firstRow(page).click()
    const dialog = postDialog(page, POST_0_NAME)

    await dialog.getByRole('button', { name: 'Surowe dane', exact: true }).click()

    const alert = dialog.getByRole('alert')
    await expect(alert).toContainText('Nie udało się wczytać danych źródła')
    await expect(alert.getByRole('button', { name: 'Spróbuj ponownie', exact: true })).toBeVisible()
    await expect(dialog.getByRole('heading', { level: 4, name: 'CDR', exact: true })).toBeVisible()
  })
})

test('panel posta podświetla w treści fragmenty, na których oparto ocenę, a cytat z tytułu w nagłówku', async ({ page }) => {
  await page.goto('/posts')
  await row(page, 0).click()
  const dialog = postDialog(page, POST_0_NAME)
  await expect(dialog.getByRole('checkbox', { name: HIGHLIGHT, exact: true })).toBeChecked()
  await expect.poll(() => markedTexts(dialog)).toEqual(POST_0_MARKS)
  // The title made of the type and the author is not the post's text: nothing in it is marked.
  expect(await markedTexts(dialog.getByRole('heading', { level: 2, name: POST_0_NAME, exact: true }))).toEqual([])
  await dialog.getByRole('button', { name: 'Zamknij post', exact: true }).click()
  await expect(dialog).toHaveCount(0)

  await row(page, ORLEN_ROW).click()

  const heading = postDialog(page, ORLEN_TITLE).getByRole('heading', { level: 2, name: ORLEN_TITLE, exact: true })
  await expect(heading).toBeVisible()
  await expect.poll(() => markedTexts(heading)).toEqual([ORLEN_TITLE])
})

test('post bez treści z cytatem z tytułu ma podświetlenie tylko w nagłówku panelu', async ({ page }) => {
  await page.goto('/posts')
  await row(page, 1).click()

  const dialog = postDialog(page, KNF_TITLE)
  const heading = dialog.getByRole('heading', { level: 2, name: KNF_TITLE, exact: true })
  await expect(heading).toBeFocused()
  await expect.poll(() => markedTexts(heading)).toEqual([KNF_TITLE])
  expect(await markedTexts(dialog)).toEqual([KNF_TITLE])
  await expect(dialog.getByRole('checkbox', { name: HIGHLIGHT, exact: true })).toBeChecked()
})

test('odznaczenie podświetlenia zostawia ten sam tekst w tych samych liniach, bez żadnego mark, aż do odświeżenia', async ({ page }) => {
  await page.goto('/posts')
  await row(page, 0).click()
  const dialog = postDialog(page, POST_0_NAME)
  const box = dialog.getByRole('checkbox', { name: HIGHLIGHT, exact: true })
  const body = dialog.getByText(POST_0_BODY, { exact: true })
  await expect.poll(() => markedTexts(dialog)).toEqual(POST_0_MARKS)
  // Its size, not its place: the panel slides in, and the box scrolls into view when clicked. Whole pixels: while the
  // panel slides, its translation leaves fractions of a pixel in the measures.
  const size = async () => {
    const found = await body.boundingBox()
    return found && { width: Math.round(found.width), height: Math.round(found.height) }
  }
  const before = await size()

  await box.uncheck()

  await expect(box).not.toBeChecked()
  await expect.poll(() => markedTexts(dialog)).toEqual([])
  await expect(body).toBeVisible()
  // The same lines: nothing the highlight adds takes room.
  expect(await size()).toEqual(before)

  // The choice is the app's: closed and another post opened, it stays off.
  await dialog.getByRole('button', { name: 'Zamknij post', exact: true }).click()
  await expect(dialog).toHaveCount(0)
  await row(page, ORLEN_ROW).click()
  const orlen = postDialog(page, ORLEN_TITLE)
  await expect(orlen.getByRole('checkbox', { name: HIGHLIGHT, exact: true })).not.toBeChecked()
  expect(await markedTexts(orlen)).toEqual([])

  // A reload starts with the highlight on again.
  await page.reload()
  await expect(postDialog(page, ORLEN_TITLE).getByRole('checkbox', { name: HIGHLIGHT, exact: true })).toBeChecked()
  await expect.poll(() => markedTexts(postDialog(page, ORLEN_TITLE))).not.toEqual([])
})

test('post odsiany bez celów i tez nie ma pola podświetlenia ani podświetlonych fragmentów', async ({ page }) => {
  // On no page of the default scope: its link opens it.
  await page.goto(postPath(4))

  const dialog = postDialog(page, 'Wpis użytkownika uzytkownik4')
  await expect(dialog.getByRole('heading', { level: 3, name: 'Ocena', exact: true })).toBeVisible()
  await expect(dialog.getByRole('checkbox')).toHaveCount(0)
  expect(await markedTexts(dialog)).toEqual([])
})

test('link do posta spoza strony listy otwiera panel, który sam wczytuje post', async ({ page }) => {
  const read = page.waitForResponse((response) => new URL(response.url()).pathname === `/api${postPath(70)}`)
  await page.goto(postPath(70))

  await read
  const dialog = postDialog(page, 'Wpis użytkownika uzytkownik70')
  await expect(dialog).toBeVisible()
  await expect(dialog.getByRole('heading', { level: 2, name: 'Wpis użytkownika uzytkownik70', exact: true })).toBeFocused()
  // The list of the first page under it, without the post's row: none is selected.
  const rows = page.getByRole('main').getByRole('listitem').getByRole('link')
  await expect(rows).toHaveCount(50)
  expect(await rows.evaluateAll((links) => links.filter((link) => link.hasAttribute('aria-current')).length)).toBe(0)

  await dialog.getByRole('button', { name: 'Zamknij post', exact: true }).click()

  await expect(page).toHaveURL('/posts')
  await expect(page.getByRole('main').getByRole('heading', { level: 1, name: 'Posty', exact: true })).toBeFocused()
})

test('„Następny post” pokazuje następny post listy z jego adresem i licznikiem, a fokus zostaje na przycisku', async ({ page }) => {
  await page.goto('/posts')
  await row(page, 0).click()
  const first = postDialog(page, POST_0_NAME)
  await expect(first.getByRole('button', { name: 'Poprzedni post', exact: true })).toBeDisabled()
  await expect(first.getByText('Post 1 z 128', { exact: true })).toBeVisible()
  // Nothing is announced on opening: the title names the dialog and takes the focus.
  await expect(first.getByRole('status')).toHaveText('')

  await first.getByRole('button', { name: 'Następny post', exact: true }).click()

  const dialog = postDialog(page, KNF_TITLE)
  const next = dialog.getByRole('button', { name: 'Następny post', exact: true })
  await expect(dialog).toBeVisible()
  await expect(page).toHaveURL(postPath(1))
  await expect(row(page, 1)).toHaveAttribute('aria-current', 'true')
  await expect(row(page, 0)).not.toHaveAttribute('aria-current', 'true')
  await expect(dialog.getByText('Post 2 z 128', { exact: true })).toBeVisible()
  await expect(next).toBeFocused()
  await expect(dialog.getByRole('status')).toHaveText(`Post 2 z 128: ${KNF_TITLE}`)
  await expect(dialog.getByRole('button', { name: 'Poprzedni post', exact: true })).toBeEnabled()

  // The second Enter goes on.
  await page.keyboard.press('Enter')

  const third = postDialog(page, 'Post użytkownika uzytkownik2')
  await expect(third).toBeVisible()
  await expect(page).toHaveURL(postPath(2))
  await expect(third.getByText('Post 3 z 128', { exact: true })).toBeVisible()
  await expect(third.getByRole('button', { name: 'Następny post', exact: true })).toBeFocused()
  await expect(third.getByRole('status')).toHaveText('Post 3 z 128: Post użytkownika uzytkownik2')
})

test('„Następny post” na ostatnim wierszu strony wczytuje następną stronę pod panelem i pokazuje jej pierwszy post', async ({ page }) => {
  await page.goto('/posts')
  await row(page, 49).click()
  await expect(postDialog(page, POST_63_NAME).getByText('Post 50 z 128', { exact: true })).toBeVisible()

  await postDialog(page, POST_63_NAME).getByRole('button', { name: 'Następny post', exact: true }).click()

  const dialog = postDialog(page, ORLEN_TITLE)
  await expect(dialog).toBeVisible()
  await expect(page).toHaveURL(`${postPath(65)}?page=1`)
  await expect(dialog.getByText('Post 51 z 128', { exact: true })).toBeVisible()
  await expect(dialog.getByRole('button', { name: 'Następny post', exact: true })).toBeFocused()
  // The list under the panel is the second page, its first row selected.
  await expect(page.getByRole('main').getByText('Strona 2 z 3', { exact: true })).toBeVisible()
  await expect(row(page, 0)).toHaveAttribute('aria-current', 'true')

  // And back across the same edge, to the first page's last post, without the page in the address.
  await dialog.getByRole('button', { name: 'Poprzedni post', exact: true }).click()

  await expect(postDialog(page, POST_63_NAME)).toBeVisible()
  await expect(page).toHaveURL(postPath(63))
  await expect(page.getByRole('main').getByText('Strona 1 z 3', { exact: true })).toBeVisible()
  await expect(postDialog(page, POST_63_NAME).getByRole('button', { name: 'Poprzedni post', exact: true })).toBeFocused()
})

test('z filtrem „Następny post” przechodzi przez granicę strony filtra i zostawia filtr w adresie', async ({ page }) => {
  await page.goto(BULLISH)
  await row(page, BULLISH_LAST_OF_PAGE_0).click()
  const last = postDialog(page, 'Wpis użytkownika uzytkownik102')
  await expect(last.getByText('Post 50 z 80', { exact: true })).toBeVisible()

  await last.getByRole('button', { name: 'Następny post', exact: true }).click()

  const dialog = postDialog(page, BULLISH_PAGE_1_FIRST)
  await expect(dialog).toBeVisible()
  await expect(page).toHaveURL(`${postPath(104)}?direction=bullish&page=1`)
  await expect(dialog.getByText('Post 51 z 80', { exact: true })).toBeVisible()
  await expect(page.getByRole('main').getByText('Strona 2 z 2', { exact: true })).toBeVisible()
})

test('na ostatnim poście listy „Następny post” jest wyłączony, a fokus przechodzi na tytuł posta', async ({ page }) => {
  await page.goto('/posts?page=2')
  await row(page, 26).click()
  await expect(postDialog(page, KNF_TITLE).getByText('Post 127 z 128', { exact: true })).toBeVisible()

  await postDialog(page, KNF_TITLE).getByRole('button', { name: 'Następny post', exact: true }).click()

  const name = 'Post użytkownika uzytkownik164'
  const dialog = postDialog(page, name)
  await expect(page).toHaveURL(`${postPath(164)}?page=2`)
  await expect(dialog.getByText('Post 128 z 128', { exact: true })).toBeVisible()
  await expect(dialog.getByRole('button', { name: 'Następny post', exact: true })).toBeDisabled()
  await expect(dialog.getByRole('heading', { level: 2, name, exact: true })).toBeFocused()
  await expect(dialog.getByRole('status')).toHaveText(`Post 128 z 128: ${name}`)
})

test('„Zamknij post” po krokach wraca do listy z tym samym filtrem i stroną, z fokusem na wierszu ostatniego posta', async ({ page }) => {
  await page.goto(BULLISH)
  await row(page, BULLISH_LAST_OF_PAGE_0).click()
  await postDialog(page, 'Wpis użytkownika uzytkownik102').getByRole('button', { name: 'Następny post', exact: true }).click()
  const first = postDialog(page, BULLISH_PAGE_1_FIRST)
  await expect(first).toBeVisible()
  await first.getByRole('button', { name: 'Następny post', exact: true }).click()
  const dialog = postDialog(page, ORLEN_TITLE)
  await expect(dialog.getByText('Post 52 z 80', { exact: true })).toBeVisible()

  await dialog.getByRole('button', { name: 'Zamknij post', exact: true }).click()

  await expect(dialog).toHaveCount(0)
  await expect(page).toHaveURL(`${BULLISH}&page=1`)
  await expect(page.getByRole('main').getByText('Strona 2 z 2', { exact: true })).toBeVisible()
  await expect(row(page, 1)).toBeFocused()
})

test('link do posta spoza strony listy otwiera panel bez licznika, z wyłączonymi przejściami', async ({ page }) => {
  await page.goto(postPath(70))

  const dialog = postDialog(page, 'Wpis użytkownika uzytkownik70')
  await expect(dialog).toBeVisible()
  await expect(page.getByRole('main').getByRole('listitem').getByRole('link')).toHaveCount(50)
  await expect(dialog.getByRole('button', { name: 'Poprzedni post', exact: true })).toBeDisabled()
  await expect(dialog.getByRole('button', { name: 'Następny post', exact: true })).toBeDisabled()
  await expect(dialog.getByText(/^\d+ z \d+$/)).toHaveCount(0)
})

test.describe('następna strona listy w trakcie wczytywania', () => {
  test.use({ modes: { MODE: 'loading-next' } })

  test('krok przez granicę strony w trakcie wczytywania zajmuje przycisk, a panel zostaje na poście', async ({ page }) => {
    await page.goto('/posts')
    await row(page, 49).click()
    const dialog = postDialog(page, POST_63_NAME)
    const next = dialog.getByRole('button', { name: 'Następny post', exact: true })

    await next.click()

    await expect(next).toHaveAttribute('aria-busy', 'true')
    await expect(next).toBeDisabled()
    await expect(dialog).toBeVisible()
    await expect(dialog.getByText('Post 50 z 128', { exact: true })).toBeVisible()
    await expect(page.getByRole('main').getByText('Strona 1 z 3', { exact: true })).toBeVisible()
  })

  test('w trakcie kroku przez granicę strony „Poprzedni post” też jest wyłączony', async ({ page }) => {
    await page.goto('/posts')
    await row(page, 49).click()
    const dialog = postDialog(page, POST_63_NAME)
    const previous = dialog.getByRole('button', { name: 'Poprzedni post', exact: true })
    await expect(previous).toBeEnabled()

    await dialog.getByRole('button', { name: 'Następny post', exact: true }).click()

    await expect(previous).toBeDisabled()
    await expect(previous).not.toHaveAttribute('aria-busy', 'true')
  })
})

test.describe('błąd następnej strony listy', () => {
  test.use({ modes: { MODE: 'error-next' } })

  test('błąd wczytania następnej strony to komunikat w panelu, który zostaje na poście, a lista pod nim bez błędu', async ({ page }) => {
    await page.goto('/posts')
    await row(page, 49).click()
    const dialog = postDialog(page, POST_63_NAME)
    const next = dialog.getByRole('button', { name: 'Następny post', exact: true })

    await next.click()

    await expect(dialog.getByRole('alert')).toHaveText('Nie udało się wczytać następnej strony listy.')
    await expect(dialog).toBeVisible()
    await expect(page).toHaveURL(postPath(63))
    await expect(next).toBeFocused()
    await expect(dialog.getByText('Post 50 z 128', { exact: true })).toBeVisible()
    await expect(page.getByRole('main').getByText('Nie udało się wczytać postów', { exact: true })).toHaveCount(0)
    await expect(page.getByRole('main').getByText('Strona 1 z 3', { exact: true })).toBeVisible()
    await expect(row(page, 49)).toHaveAttribute('aria-current', 'true')
  })
})

test('nieznany id posta mówi w panelu, że nie ma takiego posta', async ({ page }) => {
  await page.goto('/posts/00000000-0000-4000-8000-000499999999')

  const dialog = postDialog(page, 'Nie ma takiego posta')
  await expect(dialog).toBeVisible()
  await expect(dialog.getByText('Post nie istnieje albo nie został jeszcze oceniony.', { exact: true })).toBeVisible()
  await expect(dialog.getByRole('button', { name: 'Zamknij post', exact: true })).toBeVisible()
})

test.describe('na wąskim ekranie', () => {
  test.use({ viewport: { width: 375, height: 812 } })

  test('przy 375 px panel zajmuje całe okno, a „wstecz” przeglądarki zamyka go i wraca do listy', async ({ page }) => {
    await page.goto('/posts?page=1')
    const row = firstRow(page)
    await row.click()
    // Post 65, the first of the second page: the Orlen link of Reddit.
    const dialog = postDialog(page, 'Orlen ogłasza buyback za 4 mld zł')
    await expect(dialog).toBeVisible()

    // Once it has slid in (it moves only by `transform`, where motion is welcome).
    await expect.poll(() => dialog.boundingBox()).toEqual({ x: 0, y: 0, width: 375, height: 812 })

    await page.goBack()

    await expect(dialog).toHaveCount(0)
    await expect(page).toHaveURL('/posts?page=1')
    await expect(row).toBeFocused()
  })

  test('przy 375 px „wstecz” po krokach zamyka panel i wraca na stronę listy, z której go otwarto', async ({ page }) => {
    await page.goto('/posts')
    await row(page, 48).click()
    const opened = postDialog(page, 'Post użytkownika uzytkownik62')
    // Once it has slid in, the bar fits the screen: its last button ends inside it.
    await expect.poll(() => opened.boundingBox()).toEqual({ x: 0, y: 0, width: 375, height: 812 })
    const box = await opened.getByRole('button', { name: 'Zamknij post', exact: true }).boundingBox()
    expect(box!.x + box!.width).toBeLessThanOrEqual(375)

    await opened.getByRole('button', { name: 'Następny post', exact: true }).click()
    await postDialog(page, POST_63_NAME).getByRole('button', { name: 'Następny post', exact: true }).click()
    const dialog = postDialog(page, ORLEN_TITLE)
    await expect(dialog).toBeVisible()
    await expect(page).toHaveURL(`${postPath(65)}?page=1`)

    await page.goBack()

    await expect(dialog).toHaveCount(0)
    await expect(page).toHaveURL('/posts')
    await expect(page.getByRole('main').getByText('Strona 1 z 3', { exact: true })).toBeVisible()
  })
})

test.describe('na ekranie 320 px', () => {
  test.use({ viewport: { width: 320, height: 640 } })

  test('przy 320 px pasek panelu z licznikiem i przejściami mieści się w szerokości ekranu', async ({ page }) => {
    await page.goto('/posts')
    await row(page, 10).click()
    const dialog = postDialog(page, KNF_TITLE)
    await expect(dialog.getByText('Post 11 z 128', { exact: true })).toBeVisible()
    // Once it has slid in.
    await expect.poll(() => dialog.boundingBox()).toEqual({ x: 0, y: 0, width: 320, height: 640 })

    for (const name of ['Poprzedni post', 'Następny post', 'Zamknij post']) {
      const box = await dialog.getByRole('button', { name, exact: true }).boundingBox()
      expect(box!.x).toBeGreaterThanOrEqual(0)
      expect(box!.x + box!.width).toBeLessThanOrEqual(320)
    }
    expect(await dialog.evaluate((element) => element.scrollWidth <= element.clientWidth)).toBe(true)
  })
})
