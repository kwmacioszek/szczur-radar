import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import type { PostFilter } from '../api/posts'
import { MAX_QUERY_LENGTH, MAX_SEARCH_WORDS } from '../feedFilter'
import FeedFilter from './FeedFilter.vue'

/** `attachTo`: in the document, for focus and for a button that submits its form. */
function mountFilter(filter: PostFilter = {}, attachTo?: HTMLElement) {
  return mount(FeedFilter, { props: { filter }, attachTo })
}

type Wrapper = ReturnType<typeof mountFilter>

function toggle(wrapper: Wrapper) {
  return wrapper.find('button[aria-expanded]')
}

function panel(wrapper: Wrapper) {
  return wrapper.find('[role="group"]')
}

function isOpen(wrapper: Wrapper): boolean {
  return (panel(wrapper).element as HTMLElement).style.display !== 'none'
}

/** The panel's fields; the search field stands over the panel, outside it. */
function fields(wrapper: Wrapper) {
  const [kind, direction, order] = wrapper.findAll('select')
  const [from, to] = wrapper.findAll('input[type="date"]')
  return {
    text: panel(wrapper).find('input[type="search"]'),
    kind: kind!,
    direction: direction!,
    from: from!,
    to: to!,
    order: order!,
  }
}

function searchField(wrapper: Wrapper) {
  return wrapper.find('input[aria-label="Szukaj w postach"]')
}

/** Eleven words: one more than the API takes. */
const TOO_MANY_WORDS = Array.from({ length: MAX_SEARCH_WORDS + 1 }, (_, index) => `slowo${index}`).join(' ')

function value(field: ReturnType<Wrapper['find']>): string {
  return (field.element as HTMLInputElement | HTMLSelectElement).value
}

function button(wrapper: Wrapper, name: string) {
  const found = wrapper
    .findAll('button')
    .find((candidate) => candidate.text() === name || candidate.attributes('aria-label') === name)
  if (!found) throw new Error(`no button "${name}"`)
  return found
}

async function openPanel(wrapper: Wrapper): Promise<void> {
  await toggle(wrapper).trigger('click')
}

enableAutoUnmount(afterEach)

describe('FeedFilter', () => {
  it('is a search form with the field "Szukaj w postach", "Szukaj", the button "Filtry" and, right after it, its closed panel', () => {
    const wrapper = mountFilter()
    const form = wrapper.find('form')
    expect(form.attributes('role')).toBe('search')
    expect(form.attributes('aria-label')).toBe('Filtr postów')
    // The form says what is wrong with a field, not the browser's own bubble.
    expect(form.attributes('novalidate')).toBeDefined()
    const search = button(wrapper, 'Szukaj')
    expect([...form.element.children]).toEqual([
      searchField(wrapper).element.closest('.search-field'),
      search.element,
      toggle(wrapper).element,
      panel(wrapper).element,
    ])
    expect(searchField(wrapper).attributes('type')).toBe('search')
    expect(searchField(wrapper).attributes('placeholder')).toBe('Szukaj w tytule i treści')
    expect(searchField(wrapper).attributes('maxlength')).toBe(String(MAX_QUERY_LENGTH))
    // "Szukaj" submits the form; it is as large as "Filtry", next to the large field.
    expect(search.attributes('type')).toBe('submit')
    expect(search.classes()).toContain('large')
    expect(toggle(wrapper).classes()).toContain('large')
    expect(toggle(wrapper).attributes('type')).toBe('button')
    expect(toggle(wrapper).text()).toBe('Filtry')
    expect(toggle(wrapper).find('use').attributes('href')).toBe('#i-list-filter')
    expect(toggle(wrapper).attributes('aria-expanded')).toBe('false')
    expect(toggle(wrapper).attributes('aria-controls')).toBe(panel(wrapper).attributes('id'))
    expect(isOpen(wrapper)).toBe(false)
  })

  it('counts the applied filter’s keys in the button, never an empty one', () => {
    expect(toggle(mountFilter({ q: 'orlen', direction: 'bullish' })).text()).toBe('Filtry: 2')
    // The range is one filter, whether it has one day or two.
    expect(toggle(mountFilter({ q: 'orlen', from: '2026-10-11', to: '2026-10-12' })).text()).toBe('Filtry: 2')
    expect(toggle(mountFilter({ to: '2026-10-12' })).text()).toBe('Filtry: 1')
    expect(toggle(mountFilter({ q: 'orlen', kind: 'company', direction: 'bullish' })).text()).toBe('Filtry: 3')
    expect(toggle(mountFilter({ q: '' })).text()).toBe('Filtry')
    // The search has its own field and its marker: it is no key of the panel.
    expect(toggle(mountFilter({ search: 'zabka' })).text()).toBe('Filtry')
    expect(toggle(mountFilter({ search: 'zabka', q: 'orlen', from: '2026-10-11' })).text()).toBe('Filtry: 2')
  })

  it('never counts the order of the list in the button: it narrows nothing', () => {
    expect(toggle(mountFilter({ order: 'oldest' })).text()).toBe('Filtry')
    expect(toggle(mountFilter({ q: 'orlen', order: 'oldest' })).text()).toBe('Filtry: 1')
    expect(toggle(mountFilter({ search: 'zabka', from: '2026-10-11', direction: 'bullish', order: 'oldest' })).text())
      .toBe('Filtry: 2')
  })

  it('opens a panel named "Filtry" with its heading, the six labelled fields and the buttons', async () => {
    const wrapper = mountFilter()
    await openPanel(wrapper)
    expect(isOpen(wrapper)).toBe(true)
    expect(toggle(wrapper).attributes('aria-expanded')).toBe('true')
    const group = panel(wrapper)
    const title = wrapper.find(`#${group.attributes('aria-labelledby')}`)
    expect(title.text()).toBe('Filtry')
    expect(group.findAll('label').map((label) => label.text())).toEqual([
      'Spółka lub temat',
      'Rodzaj celu',
      'Stanowisko',
      'Od',
      'Do',
      'Kolejność',
    ])
    for (const label of group.findAll('label')) {
      expect(group.find(`#${label.attributes('for')}`).exists()).toBe(true)
    }
    // "Od" and "Do" are the browser's own date fields, with no error before "Filtruj".
    const { from, to } = fields(wrapper)
    for (const day of [from, to]) {
      expect(day.attributes('type')).toBe('date')
      expect(day.attributes('aria-invalid')).toBeUndefined()
      expect(day.attributes('aria-describedby')).toBeUndefined()
    }
    expect(fields(wrapper).text.attributes('maxlength')).toBe(String(MAX_QUERY_LENGTH))
    expect(group.findAll('button').map((candidate) => candidate.attributes('aria-label') ?? candidate.text())).toEqual([
      'Zamknij filtry',
      'Wyczyść filtry',
      'Filtruj',
    ])
    expect(button(wrapper, 'Filtruj').attributes('type')).toBe('submit')
    expect(button(wrapper, 'Wyczyść filtry').attributes('type')).toBe('button')
  })

  it('offers any kind and the six kinds, any stance and the six directions, in Polish', () => {
    const { kind, direction } = fields(mountFilter())
    expect(kind.findAll('option').map((option) => [option.attributes('value'), option.text()])).toEqual([
      ['', 'dowolny'],
      ['company', 'spółka'],
      ['asset', 'aktywo'],
      ['sector', 'sektor'],
      ['macro_topic', 'makro i rynek'],
      ['other', 'inne'],
      ['unknown', 'nieokreślony'],
    ])
    expect(direction.findAll('option').map((option) => [option.attributes('value'), option.text()])).toEqual([
      ['', 'dowolne'],
      ['bullish', 'wzrostowo'],
      ['bearish', 'spadkowo'],
      ['neutral', 'neutralnie'],
      ['mixed', 'mieszanie'],
      ['not_expressed', 'bez stanowiska'],
      ['unclear', 'niejasno'],
    ])
  })

  it('offers the order of the list across the panel’s last row, the newest first by default', () => {
    const { order } = fields(mountFilter())
    expect(order.findAll('option').map((option) => [option.attributes('value'), option.text()])).toEqual([
      ['newest', 'od najnowszych'],
      ['oldest', 'od najstarszych'],
    ])
    expect(value(order)).toBe('newest')
    // The last field takes the whole row, as the text field does (the prototype's `field wide`).
    expect(order.element.closest('.form-field')?.classList.contains('wide')).toBe(true)
  })

  it('applies "od najstarszych" with the rest of the panel as the key order', async () => {
    const wrapper = mountFilter({}, document.body)
    await openPanel(wrapper)
    const { text, order } = fields(wrapper)
    await text.setValue('orlen')
    await order.setValue('oldest')
    await button(wrapper, 'Filtruj').trigger('click')
    expect(wrapper.emitted('apply')).toEqual([[{ q: 'orlen', order: 'oldest' }]])
    expect(isOpen(wrapper)).toBe(false)
  })

  it('applies "od najnowszych" as no key: the default order', async () => {
    const wrapper = mountFilter({ q: 'orlen', order: 'oldest' })
    await openPanel(wrapper)
    const { order } = fields(wrapper)
    expect(value(order)).toBe('oldest')
    await order.setValue('newest')
    await wrapper.find('form').trigger('submit')
    expect(wrapper.emitted('apply')).toEqual([[{ q: 'orlen' }]])
  })

  it('sets the order to the applied one each time the panel opens, dropping a closed draft', async () => {
    const wrapper = mountFilter({ order: 'oldest' })
    await openPanel(wrapper)
    const { order } = fields(wrapper)
    expect(value(order)).toBe('oldest')
    await order.setValue('newest')
    await button(wrapper, 'Zamknij filtry').trigger('click')
    await openPanel(wrapper)
    expect(value(order)).toBe('oldest')

    // Another applied filter without an order sets the field to the default.
    await wrapper.setProps({ filter: { q: 'orlen' } })
    expect(value(order)).toBe('newest')
  })

  it('applies the trimmed text and the chosen values, without empty keys, closes and focuses "Filtry"', async () => {
    const wrapper = mountFilter({}, document.body)
    await openPanel(wrapper)
    const { text, direction } = fields(wrapper)
    await text.setValue('  CDR  ')
    await direction.setValue('bullish')
    await button(wrapper, 'Filtruj').trigger('click')
    expect(wrapper.emitted('apply')).toEqual([[{ q: 'CDR', direction: 'bullish' }]])
    expect(isOpen(wrapper)).toBe(false)
    expect(document.activeElement).toBe(toggle(wrapper).element)
  })

  it('applies the range of days with the other fields', async () => {
    const wrapper = mountFilter()
    await openPanel(wrapper)
    const { text, from, to } = fields(wrapper)
    await text.setValue('orlen')
    await from.setValue('2026-10-11')
    await to.setValue('2026-10-12')
    await wrapper.find('form').trigger('submit')
    expect(wrapper.emitted('apply')).toEqual([[{ q: 'orlen', from: '2026-10-11', to: '2026-10-12' }]])
  })

  it('applies one day as "Od" equal to "Do", and "Od" alone as a range without its end', async () => {
    const wrapper = mountFilter()
    await openPanel(wrapper)
    const { from, to } = fields(wrapper)
    await from.setValue('2026-10-11')
    await to.setValue('2026-10-11')
    await wrapper.find('form').trigger('submit')

    // The panel opens again with the applied filter, here still none.
    await openPanel(wrapper)
    await from.setValue('2026-10-11')
    await wrapper.find('form').trigger('submit')

    expect(wrapper.emitted('apply')).toEqual([[{ from: '2026-10-11', to: '2026-10-11' }], [{ from: '2026-10-11' }]])
  })

  it('applies nothing with "Od" after "Do": the error on "Do", the focus on it, the panel open', async () => {
    const wrapper = mountFilter({ q: 'orlen' }, document.body)
    await openPanel(wrapper)
    const { from, to } = fields(wrapper)
    await from.setValue('2026-10-12')
    await to.setValue('2026-10-11')
    await button(wrapper, 'Filtruj').trigger('click')
    await flushPromises()

    expect(wrapper.emitted('apply')).toBeUndefined()
    expect(isOpen(wrapper)).toBe(true)
    expect(to.attributes('aria-invalid')).toBe('true')
    const error = wrapper.find(`#${to.attributes('aria-describedby')}`)
    expect(error.text()).toBe('„Do” nie może być wcześniej niż „Od”.')
    expect(from.attributes('aria-invalid')).toBeUndefined()
    expect(document.activeElement).toBe(to.element)

    // Another day takes the error off; the pair, no longer reversed, applies.
    await to.setValue('2026-10-13')
    expect(to.attributes('aria-invalid')).toBeUndefined()
    expect(to.attributes('aria-describedby')).toBeUndefined()
    expect(wrapper.text()).not.toContain('nie może być wcześniej')
    await button(wrapper, 'Filtruj').trigger('click')
    expect(wrapper.emitted('apply')).toEqual([[{ q: 'orlen', from: '2026-10-12', to: '2026-10-13' }]])
  })

  it('takes the range’s error off when "Od" changes and when the panel closes', async () => {
    const wrapper = mountFilter()
    await openPanel(wrapper)
    const { from, to } = fields(wrapper)
    await from.setValue('2026-10-12')
    await to.setValue('2026-10-11')
    await wrapper.find('form').trigger('submit')
    await flushPromises()
    expect(to.attributes('aria-invalid')).toBe('true')

    await from.setValue('2026-10-10')
    expect(to.attributes('aria-invalid')).toBeUndefined()

    await from.setValue('2026-10-12')
    await wrapper.find('form').trigger('submit')
    await flushPromises()
    expect(to.attributes('aria-invalid')).toBe('true')
    await button(wrapper, 'Zamknij filtry').trigger('click')
    await openPanel(wrapper)
    expect(to.attributes('aria-invalid')).toBeUndefined()
    expect(wrapper.emitted('apply')).toBeUndefined()
  })

  it('applies nothing with a year past 9999, which the browser’s field takes: the error and the focus on that field', async () => {
    const wrapper = mountFilter({}, document.body)
    await openPanel(wrapper)
    const { from, to } = fields(wrapper)
    await from.setValue('10000-01-01')
    await to.setValue('2026-10-11')
    // The field keeps the value, as Chromium's does: it is a valid date string, only the API refuses its year.
    expect(value(from)).toBe('10000-01-01')
    await button(wrapper, 'Filtruj').trigger('click')
    await flushPromises()

    expect(wrapper.emitted('apply')).toBeUndefined()
    expect(isOpen(wrapper)).toBe(true)
    expect(from.attributes('aria-invalid')).toBe('true')
    expect(wrapper.find(`#${from.attributes('aria-describedby')}`).text()).toBe('Rok nie może być późniejszy niż 9999.')
    expect(to.attributes('aria-invalid')).toBeUndefined()
    expect(document.activeElement).toBe(from.element)

    // Another day takes the error off and applies.
    await from.setValue('2026-10-10')
    expect(from.attributes('aria-invalid')).toBeUndefined()
    await button(wrapper, 'Filtruj').trigger('click')
    expect(wrapper.emitted('apply')).toEqual([[{ from: '2026-10-10', to: '2026-10-11' }]])
  })

  it('puts the year’s error on "Do" alone, a pair being compared only as two days, and on both fields when both are past 9999', async () => {
    const wrapper = mountFilter({}, document.body)
    await openPanel(wrapper)
    const { from, to } = fields(wrapper)
    await from.setValue('2026-10-12')
    await to.setValue('10000-01-01')
    await wrapper.find('form').trigger('submit')
    await flushPromises()
    expect(wrapper.find(`#${to.attributes('aria-describedby')}`).text()).toBe('Rok nie może być późniejszy niż 9999.')
    expect(from.attributes('aria-invalid')).toBeUndefined()
    expect(document.activeElement).toBe(to.element)

    await from.setValue('10000-01-02')
    await wrapper.find('form').trigger('submit')
    await flushPromises()
    expect(from.attributes('aria-invalid')).toBe('true')
    expect(to.attributes('aria-invalid')).toBe('true')
    // The first field in error takes the focus.
    expect(document.activeElement).toBe(from.element)

    // Closing takes both off.
    await button(wrapper, 'Zamknij filtry').trigger('click')
    await openPanel(wrapper)
    expect(from.attributes('aria-invalid')).toBeUndefined()
    expect(to.attributes('aria-invalid')).toBeUndefined()
    expect(wrapper.emitted('apply')).toBeUndefined()
  })

  it('applies nothing with a date typed only in part: "Wpisz pełną datę." and the focus on that field', async () => {
    const wrapper = mountFilter({}, document.body)
    await openPanel(wrapper)
    const { from, to } = fields(wrapper)
    await from.setValue('2026-10-10')
    // A day and a month without the year: the browser's field gives '' and marks its input bad (jsdom never does).
    await to.setValue('')
    let partial = true
    Object.defineProperty(to.element, 'validity', { get: () => ({ badInput: partial }) })
    await button(wrapper, 'Filtruj').trigger('click')
    await flushPromises()

    expect(wrapper.emitted('apply')).toBeUndefined()
    expect(isOpen(wrapper)).toBe(true)
    expect(to.attributes('aria-invalid')).toBe('true')
    expect(wrapper.find(`#${to.attributes('aria-describedby')}`).text()).toBe('Wpisz pełną datę.')
    expect(from.attributes('aria-invalid')).toBeUndefined()
    expect(document.activeElement).toBe(to.element)

    // The whole date takes the error off and applies.
    partial = false
    await to.setValue('2026-10-11')
    expect(to.attributes('aria-invalid')).toBeUndefined()
    await button(wrapper, 'Filtruj').trigger('click')
    expect(wrapper.emitted('apply')).toEqual([[{ from: '2026-10-10', to: '2026-10-11' }]])
  })

  it('applies an empty filter when nothing is chosen', async () => {
    const wrapper = mountFilter()
    await openPanel(wrapper)
    await fields(wrapper).text.setValue('   ')
    await wrapper.find('form').trigger('submit')
    expect(wrapper.emitted('apply')).toEqual([[{}]])
  })

  it('applies on Enter in the text field', async () => {
    const wrapper = mountFilter({}, document.body)
    await openPanel(wrapper)
    const { text, kind } = fields(wrapper)
    await text.setValue('orlen')
    await kind.setValue('macro_topic')
    // A form with a submit button submits on Enter in a text field (implicit submission).
    const submit = button(wrapper, 'Filtruj').element as HTMLButtonElement
    ;(text.element as HTMLInputElement).form!.requestSubmit(submit)
    expect(wrapper.emitted('apply')).toEqual([[{ q: 'orlen', kind: 'macro_topic' }]])
  })

  it('"Wyczyść filtry" emits clear, closes the panel and focuses "Filtry"', async () => {
    const wrapper = mountFilter({ kind: 'asset' }, document.body)
    await openPanel(wrapper)
    await button(wrapper, 'Wyczyść filtry').trigger('click')
    expect(wrapper.emitted('clear')).toHaveLength(1)
    expect(wrapper.emitted('apply')).toBeUndefined()
    expect(isOpen(wrapper)).toBe(false)
    expect(document.activeElement).toBe(toggle(wrapper).element)
  })

  it('closes on Escape without applying and gives the focus back to "Filtry"', async () => {
    const wrapper = mountFilter({}, document.body)
    await openPanel(wrapper)
    const { text } = fields(wrapper)
    await text.setValue('orlen')
    ;(text.element as HTMLInputElement).focus()

    text.element.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
    await wrapper.vm.$nextTick()

    expect(isOpen(wrapper)).toBe(false)
    expect(toggle(wrapper).attributes('aria-expanded')).toBe('false')
    expect(document.activeElement).toBe(toggle(wrapper).element)
    expect(wrapper.emitted('apply')).toBeUndefined()
  })

  it('is dismissed without applying and without taking the focus, nor hearing Escape afterwards', async () => {
    const wrapper = mountFilter({}, document.body)
    await openPanel(wrapper)
    const { text } = fields(wrapper)
    await text.setValue('orlen')
    ;(text.element as HTMLInputElement).focus()

    wrapper.vm.dismiss()
    await wrapper.vm.$nextTick()

    expect(isOpen(wrapper)).toBe(false)
    expect(toggle(wrapper).attributes('aria-expanded')).toBe('false')
    expect(document.activeElement).not.toBe(toggle(wrapper).element)
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
    expect(document.activeElement).not.toBe(toggle(wrapper).element)
    expect(wrapper.emitted('apply')).toBeUndefined()
  })

  it('closes on "Zamknij filtry" without applying and gives the focus back to "Filtry"', async () => {
    const wrapper = mountFilter({}, document.body)
    await openPanel(wrapper)
    await fields(wrapper).text.setValue('orlen')
    await button(wrapper, 'Zamknij filtry').trigger('click')
    expect(isOpen(wrapper)).toBe(false)
    expect(document.activeElement).toBe(toggle(wrapper).element)
    expect(wrapper.emitted('apply')).toBeUndefined()
  })

  it('closes on a click outside the form without applying', async () => {
    const wrapper = mountFilter({}, document.body)
    await openPanel(wrapper)
    await fields(wrapper).text.setValue('orlen')
    document.body.click()
    await wrapper.vm.$nextTick()
    expect(isOpen(wrapper)).toBe(false)
    expect(wrapper.emitted('apply')).toBeUndefined()
    // The click on the page itself left the focus nowhere: it goes back to the button.
    expect(document.activeElement).toBe(toggle(wrapper).element)
  })

  it('stays open on a click inside the panel and hears no Escape once closed', async () => {
    const wrapper = mountFilter({}, document.body)
    await openPanel(wrapper)
    ;(fields(wrapper).text.element as HTMLElement).click()
    await wrapper.vm.$nextTick()
    expect(isOpen(wrapper)).toBe(true)

    await toggle(wrapper).trigger('click')
    expect(isOpen(wrapper)).toBe(false)
    const outside = document.createElement('button')
    document.body.append(outside)
    outside.focus()
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }))
    expect(document.activeElement).toBe(outside)
    outside.remove()
  })

  it('sets the fields to the applied filter each time the panel opens, dropping a closed draft', async () => {
    const wrapper = mountFilter({ q: 'cdr', kind: 'company', from: '2026-10-11' })
    await openPanel(wrapper)
    const { text, kind, direction, from, to } = fields(wrapper)
    expect(value(text)).toBe('cdr')
    expect(value(kind)).toBe('company')
    expect(value(direction)).toBe('')
    expect(value(from)).toBe('2026-10-11')
    expect(value(to)).toBe('')

    await text.setValue('xtb')
    await direction.setValue('bearish')
    await from.setValue('2026-10-01')
    await to.setValue('2026-10-02')
    await button(wrapper, 'Zamknij filtry').trigger('click')
    await openPanel(wrapper)

    expect(value(text)).toBe('cdr')
    expect(value(direction)).toBe('')
    expect(value(from)).toBe('2026-10-11')
    expect(value(to)).toBe('')
  })

  it('fills the fields from the applied filter and follows its changes', async () => {
    const wrapper = mountFilter({ q: 'cdr', kind: 'company', direction: 'bearish' })
    const { text, kind, direction } = fields(wrapper)
    expect((text.element as HTMLInputElement).value).toBe('cdr')
    expect((kind.element as HTMLSelectElement).value).toBe('company')
    expect((direction.element as HTMLSelectElement).value).toBe('bearish')

    await wrapper.setProps({ filter: { q: 'xtb' } })
    expect((text.element as HTMLInputElement).value).toBe('xtb')
    expect((kind.element as HTMLSelectElement).value).toBe('')
    expect((direction.element as HTMLSelectElement).value).toBe('')

    await wrapper.setProps({ filter: { from: '2026-10-11', to: '2026-10-12' } })
    expect(value(fields(wrapper).from)).toBe('2026-10-11')
    expect(value(fields(wrapper).to)).toBe('2026-10-12')

    await wrapper.setProps({ filter: {} })
    expect((text.element as HTMLInputElement).value).toBe('')
    expect(value(fields(wrapper).from)).toBe('')
    expect(value(fields(wrapper).to)).toBe('')
  })

  it('keeps a draft while open when the applied filter is replaced by an equal one', async () => {
    const wrapper = mountFilter({ q: 'cdr' })
    await openPanel(wrapper)
    const { text } = fields(wrapper)
    await text.setValue('xt')
    await wrapper.setProps({ filter: { q: 'cdr' } })
    expect((text.element as HTMLInputElement).value).toBe('xt')
  })

  describe('a target\'s key from a card (target), no field of the panel', () => {
    it('is not counted in the button, and the field "Spółka lub temat" shows only q', async () => {
      expect(toggle(mountFilter({ target: 'orlen' })).text()).toBe('Filtry')
      expect(toggle(mountFilter({ target: 'orlen', q: 'orl', from: '2026-10-11' })).text()).toBe('Filtry: 2')
      const wrapper = mountFilter({ target: 'orlen' })
      await openPanel(wrapper)
      expect(value(fields(wrapper).text)).toBe('')
      expect(value(searchField(wrapper))).toBe('')
    })

    it('stays with the draft when "Filtruj" applies the open panel', async () => {
      const wrapper = mountFilter({ target: 'pkn orlen', q: 'orl', from: '2026-10-11' }, document.body)
      await openPanel(wrapper)
      expect(value(fields(wrapper).text)).toBe('orl')
      await fields(wrapper).text.setValue('')
      await fields(wrapper).direction.setValue('bullish')
      await button(wrapper, 'Filtruj').trigger('click')
      await flushPromises()

      expect(wrapper.emitted('apply')).toEqual([[{ target: 'pkn orlen', direction: 'bullish', from: '2026-10-11' }]])
    })

    it('stays when the words apply with the panel closed', async () => {
      const wrapper = mountFilter({ target: 'orlen', order: 'oldest' }, document.body)
      await searchField(wrapper).setValue('buyback')
      await button(wrapper, 'Szukaj').trigger('click')
      await flushPromises()

      expect(wrapper.emitted('apply')).toEqual([[{ search: 'buyback', target: 'orlen', order: 'oldest' }]])
    })
  })

  describe('the search over the panel', () => {
    it('applies the applied filter with the words on Enter with the panel closed, the focus staying on the field', async () => {
      const wrapper = mountFilter({ q: 'orlen', from: '2026-10-11' }, document.body)
      const search = searchField(wrapper)
      await search.setValue('  zabka  promocje ')
      ;(search.element as HTMLInputElement).focus()
      // Enter in a field is the form's implicit submission.
      ;(search.element as HTMLInputElement).form!.requestSubmit()
      await flushPromises()

      expect(wrapper.emitted('apply')).toEqual([[{ search: 'zabka  promocje', q: 'orlen', from: '2026-10-11' }]])
      expect(isOpen(wrapper)).toBe(false)
      expect(document.activeElement).toBe(search.element)
      // The field shows the words as they were applied.
      expect(value(search)).toBe('zabka  promocje')
    })

    it('applies the words on "Szukaj" with the panel closed, the focus staying on "Szukaj"', async () => {
      const wrapper = mountFilter({ search: 'cdr', kind: 'company' }, document.body)
      await searchField(wrapper).setValue('zabka')
      const search = button(wrapper, 'Szukaj')
      ;(search.element as HTMLButtonElement).focus()
      await search.trigger('click')
      await flushPromises()

      expect(wrapper.emitted('apply')).toEqual([[{ search: 'zabka', kind: 'company' }]])
      expect(document.activeElement).toBe(search.element)
    })

    it('keeps the applied order with the panel closed, not the closed panel’s draft of it', async () => {
      const wrapper = mountFilter({ order: 'oldest' }, document.body)
      await openPanel(wrapper)
      await fields(wrapper).order.setValue('newest')
      await button(wrapper, 'Zamknij filtry').trigger('click')

      await searchField(wrapper).setValue('zabka')
      await button(wrapper, 'Szukaj').trigger('click')
      await flushPromises()

      expect(wrapper.emitted('apply')).toEqual([[{ search: 'zabka', order: 'oldest' }]])
    })

    it('takes the words off with an empty field, the rest of the filter staying', async () => {
      const wrapper = mountFilter({ search: 'zabka', q: 'orlen' })
      expect(value(searchField(wrapper))).toBe('zabka')
      await searchField(wrapper).setValue('   ')
      await wrapper.find('form').trigger('submit')
      expect(wrapper.emitted('apply')).toEqual([[{ q: 'orlen' }]])
    })

    it('leaves out a draft of the closed panel, even with a day it cannot use', async () => {
      const wrapper = mountFilter({ q: 'orlen' }, document.body)
      await openPanel(wrapper)
      const { text, from } = fields(wrapper)
      await text.setValue('kghm')
      await from.setValue('10000-01-01')
      // Escape closes the panel without applying; its draft stays in the hidden fields.
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }))
      await flushPromises()
      expect(isOpen(wrapper)).toBe(false)

      await searchField(wrapper).setValue('zabka')
      await button(wrapper, 'Szukaj').trigger('click')
      await flushPromises()

      expect(wrapper.emitted('apply')).toEqual([[{ search: 'zabka', q: 'orlen' }]])
      expect(from.attributes('aria-invalid')).toBeUndefined()
    })

    it('applies the whole draft with the words when the panel is open, closes it and focuses "Filtry"', async () => {
      const wrapper = mountFilter({ q: 'orlen' }, document.body)
      await searchField(wrapper).setValue('zabka')
      await openPanel(wrapper)
      // Opening the panel keeps the words typed in the field.
      expect(value(searchField(wrapper))).toBe('zabka')
      await fields(wrapper).text.setValue('cdr')
      await fields(wrapper).direction.setValue('bullish')
      await button(wrapper, 'Filtruj').trigger('click')
      await flushPromises()

      expect(wrapper.emitted('apply')).toEqual([[{ search: 'zabka', q: 'cdr', direction: 'bullish' }]])
      expect(isOpen(wrapper)).toBe(false)
      expect(document.activeElement).toBe(toggle(wrapper).element)
    })

    it(`applies nothing with more than ${MAX_SEARCH_WORDS} words: the error under the field and the focus on it, until the field changes`, async () => {
      const wrapper = mountFilter({ q: 'orlen' }, document.body)
      const search = searchField(wrapper)
      await search.setValue(TOO_MANY_WORDS)
      await button(wrapper, 'Szukaj').trigger('click')
      await flushPromises()

      expect(wrapper.emitted('apply')).toBeUndefined()
      expect(search.attributes('aria-invalid')).toBe('true')
      expect(wrapper.find(`#${search.attributes('aria-describedby')}`).text()).toBe('Wpisz najwyżej 10 słów.')
      expect(document.activeElement).toBe(search.element)

      // Another text takes the error off; ten words apply.
      const ten = TOO_MANY_WORDS.split(' ').slice(0, MAX_SEARCH_WORDS).join(' ')
      await search.setValue(ten)
      expect(search.attributes('aria-invalid')).toBeUndefined()
      expect(search.attributes('aria-describedby')).toBeUndefined()
      await wrapper.find('form').trigger('submit')
      expect(wrapper.emitted('apply')).toEqual([[{ search: ten, q: 'orlen' }]])
    })

    it(`applies nothing from the open panel with more than ${MAX_SEARCH_WORDS} words: the panel stays open, the focus on the field`, async () => {
      const wrapper = mountFilter({}, document.body)
      await openPanel(wrapper)
      await fields(wrapper).text.setValue('orlen')
      await searchField(wrapper).setValue(TOO_MANY_WORDS)
      await button(wrapper, 'Filtruj').trigger('click')
      await flushPromises()

      expect(wrapper.emitted('apply')).toBeUndefined()
      expect(isOpen(wrapper)).toBe(true)
      expect(searchField(wrapper).attributes('aria-invalid')).toBe('true')
      expect(document.activeElement).toBe(searchField(wrapper).element)
    })

    it('follows the applied filter: a marker taken off or the filter cleared empties the field', async () => {
      const wrapper = mountFilter({ search: 'zabka', q: 'orlen' })
      expect(value(searchField(wrapper))).toBe('zabka')
      await wrapper.setProps({ filter: { q: 'orlen' } })
      expect(value(searchField(wrapper))).toBe('')
      await wrapper.setProps({ filter: { search: 'cdr' } })
      expect(value(searchField(wrapper))).toBe('cdr')
      await wrapper.setProps({ filter: {} })
      expect(value(searchField(wrapper))).toBe('')
    })

    it('"Wyczyść filtry" empties the field, also of words not applied yet', async () => {
      const wrapper = mountFilter({}, document.body)
      await searchField(wrapper).setValue('zabka')
      await openPanel(wrapper)
      await button(wrapper, 'Wyczyść filtry').trigger('click')
      expect(wrapper.emitted('clear')).toHaveLength(1)
      expect(value(searchField(wrapper))).toBe('')
    })
  })
})
