import { enableAutoUnmount, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import type { PostFilter } from '../api/posts'
import FilterChips from './FilterChips.vue'

function mountChips(filter: PostFilter, attachTo?: HTMLElement) {
  return mount(FilterChips, { props: { filter }, attachTo })
}

enableAutoUnmount(afterEach)

describe('FilterChips', () => {
  it('draws nothing without a filter', () => {
    expect(mountChips({}).find('ul').exists()).toBe(false)
    expect(mountChips({ q: '' }).find('ul').exists()).toBe(false)
  })

  it('is the list "Włączone filtry": a marker per key in the form’s order, then "Wyczyść filtry"', () => {
    const wrapper = mountChips({ direction: 'bullish', kind: 'macro_topic', q: 'Orlen' })
    const list = wrapper.find('ul')
    expect(list.attributes('aria-label')).toBe('Włączone filtry')
    const buttons = list.findAll('li > button')
    expect(buttons.map((button) => button.text())).toEqual([
      'Spółka lub temat: Orlen',
      'Rodzaj: makro i rynek',
      'Stanowisko: wzrostowo',
      'Wyczyść filtry',
    ])
    expect(buttons.map((button) => button.attributes('aria-label'))).toEqual([
      'Usuń filtr: Spółka lub temat: Orlen',
      'Usuń filtr: Rodzaj: makro i rynek',
      'Usuń filtr: Stanowisko: wzrostowo',
      undefined,
    ])
    for (const button of buttons) expect(button.attributes('type')).toBe('button')
    for (const button of buttons.slice(0, 3)) expect(button.find('use').attributes('href')).toBe('#i-x')
  })

  it('draws the range of days as one marker of its own text, after the others', () => {
    const wrapper = mountChips({ to: '2026-10-12', from: '2026-10-11', direction: 'bullish', q: 'orlen' })
    const buttons = wrapper.findAll('li > button')
    expect(buttons.map((button) => button.text())).toEqual([
      'Spółka lub temat: orlen',
      'Stanowisko: wzrostowo',
      '11.10–12.10.2026',
      'Wyczyść filtry',
    ])
    expect(buttons[2]!.attributes('aria-label')).toBe('Usuń filtr: 11.10–12.10.2026')
    expect(buttons[2]!.find('use').attributes('href')).toBe('#i-x')
  })

  it('draws the words of the search as the first marker, "Szukaj: …", and emits search for it', async () => {
    const wrapper = mountChips({ q: 'orlen', from: '2026-10-11', search: 'zabka promocje' })
    const buttons = wrapper.findAll('li > button')
    expect(buttons.map((button) => button.text())).toEqual([
      'Szukaj: zabka promocje',
      'Spółka lub temat: orlen',
      'Od 11.10.2026',
      'Wyczyść filtry',
    ])
    expect(buttons[0]!.attributes('aria-label')).toBe('Usuń filtr: Szukaj: zabka promocje')
    expect(buttons[0]!.find('use').attributes('href')).toBe('#i-x')
    // The search alone is a filter: its marker and "Wyczyść filtry".
    expect(mountChips({ search: 'zabka' }).findAll('li > button').map((button) => button.text())).toEqual([
      'Szukaj: zabka',
      'Wyczyść filtry',
    ])

    await buttons[0]!.trigger('click')
    expect(wrapper.emitted('remove')).toEqual([['search']])
  })

  it('draws a target\'s key as "Cel: …" after the words of the search and before the rest, and emits target for it', async () => {
    const wrapper = mountChips({ direction: 'bullish', q: 'orl', target: 'pkn orlen', search: 'zabka' })
    const buttons = wrapper.findAll('li > button')
    expect(buttons.map((button) => button.text())).toEqual([
      'Szukaj: zabka',
      'Cel: pkn orlen',
      'Spółka lub temat: orl',
      'Stanowisko: wzrostowo',
      'Wyczyść filtry',
    ])
    expect(buttons[1]!.attributes('aria-label')).toBe('Usuń filtr: Cel: pkn orlen')
    expect(buttons[1]!.find('use').attributes('href')).toBe('#i-x')
    // The target alone is a filter: its marker and "Wyczyść filtry".
    expect(mountChips({ target: 'orlen' }).findAll('li > button').map((button) => button.text())).toEqual([
      'Cel: orlen',
      'Wyczyść filtry',
    ])

    await buttons[1]!.trigger('click')
    expect(wrapper.emitted('remove')).toEqual([['target']])
  })

  it('draws the order of the list as the last marker, "Kolejność: od najstarszych", and emits order for it', async () => {
    const wrapper = mountChips({ order: 'oldest', to: '2026-10-12', q: 'orlen', search: 'zabka' })
    const buttons = wrapper.findAll('li > button')
    expect(buttons.map((button) => button.text())).toEqual([
      'Szukaj: zabka',
      'Spółka lub temat: orlen',
      'Do 12.10.2026',
      'Kolejność: od najstarszych',
      'Wyczyść filtry',
    ])
    expect(buttons[3]!.attributes('aria-label')).toBe('Usuń filtr: Kolejność: od najstarszych')
    expect(buttons[3]!.find('use').attributes('href')).toBe('#i-x')
    // The order alone is a marker and "Wyczyść filtry", though it narrows nothing.
    expect(mountChips({ order: 'oldest' }).findAll('li > button').map((button) => button.text())).toEqual([
      'Kolejność: od najstarszych',
      'Wyczyść filtry',
    ])
    // The default order is no key: no marker.
    expect(mountChips({ q: 'orlen' }).text()).not.toContain('Kolejność')

    await buttons[3]!.trigger('click')
    expect(wrapper.emitted('remove')).toEqual([['order']])
  })

  it('names one day, a range across the year and a range open at one end', () => {
    const marker = (filter: PostFilter) => mountChips(filter).findAll('li > button')[0]!.attributes('aria-label')
    expect(marker({ from: '2026-10-11', to: '2026-10-11' })).toBe('Usuń filtr: 11.10.2026')
    expect(marker({ from: '2026-12-28', to: '2027-01-03' })).toBe('Usuń filtr: 28.12.2026–3.01.2027')
    expect(marker({ from: '2026-10-11' })).toBe('Usuń filtr: Od 11.10.2026')
    expect(marker({ to: '2026-10-12' })).toBe('Usuń filtr: Do 12.10.2026')
  })

  it('emits date for the range’s marker: one key for both its days', async () => {
    const wrapper = mountChips({ q: 'orlen', from: '2026-10-11', to: '2026-10-12' })
    await wrapper.find('button[aria-label="Usuń filtr: 11.10–12.10.2026"]').trigger('click')
    expect(wrapper.emitted('remove')).toEqual([['date']])
  })

  it('emits the key of the marker that is taken off, and clear for "Wyczyść filtry"', async () => {
    const wrapper = mountChips({ q: 'cdr', direction: 'bearish' })
    const [target, stance, clear] = wrapper.findAll('li > button')
    await stance!.trigger('click')
    await target!.trigger('click')
    expect(wrapper.emitted('remove')).toEqual([['direction'], ['q']])
    expect(wrapper.emitted('clear')).toBeUndefined()

    await clear!.trigger('click')
    expect(wrapper.emitted('clear')).toHaveLength(1)
  })

  it('puts the focus on the marker of a key, and says when there is none', () => {
    const wrapper = mountChips({ q: 'cdr', kind: 'asset' }, document.body)
    expect(wrapper.vm.focus('kind')).toBe(true)
    expect(document.activeElement?.getAttribute('aria-label')).toBe('Usuń filtr: Rodzaj: aktywo')
    expect(wrapper.vm.focus('direction')).toBe(false)
  })
})
