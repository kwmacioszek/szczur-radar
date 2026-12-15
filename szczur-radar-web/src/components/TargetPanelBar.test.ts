import { type VueWrapper, enableAutoUnmount, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import type { PanelPosition } from '../panelSteps'
import TargetPanelBar from './TargetPanelBar.vue'

enableAutoUnmount(afterEach)

const at = (number: number, total: number): PanelPosition => ({
  number,
  total,
  hasPrevious: number > 1,
  hasNext: number < total,
})

function mountBar(props: Partial<InstanceType<typeof TargetPanelBar>['$props']> = {}) {
  return mount(TargetPanelBar, { props: { kind: 'company', range: { period: '7d' }, ...props }, attachTo: document.body })
}

function button(wrapper: VueWrapper, name: string) {
  const found = wrapper.findAll('button').find((candidate) => candidate.attributes('aria-label') === name)
  if (!found) throw new Error(`no button "${name}"`)
  return found
}

describe('TargetPanelBar', () => {
  it('says „Cel”, the kind and the period of the catalogue', () => {
    expect(mountBar().get('.meta').findAll('span').map((part) => part.text())).toEqual([
      'Cel',
      'spółka',
      'ostatnie 7 dni',
    ])
    expect(
      mountBar({ kind: 'macro_topic', range: { period: 'yesterday' } })
        .get('.meta')
        .findAll('span')
        .map((part) => part.text()),
    ).toEqual(['Cel', 'makro i rynek', 'wczoraj'])
  })

  it('says the day in the place of the period for a card over the day\'s overview', () => {
    expect(mountBar({ range: { day: '2026-10-12' } }).get('.meta').findAll('span').map((part) => part.text())).toEqual([
      'Cel',
      'spółka',
      '12.10.2026',
    ])
    expect(mountBar({ range: { day: '2026-10-01' } }).get('.meta').text()).toContain('1.10.2026')
  })

  it('leaves the kind out when none is known (a card no post of the period names)', () => {
    expect(mountBar({ kind: null, range: { period: '30d' } }).get('.meta').findAll('span').map((part) => part.text())).toEqual([
      'Cel',
      'ostatnie 30 dni',
    ])
  })

  it('shows the place in the catalogue with its subject for a screen reader, and its steps by the place', () => {
    const wrapper = mountBar({ position: at(7, 11) })
    expect(wrapper.get('.position').text()).toBe('Cel 7 z 11')
    expect(wrapper.get('.position .visually-hidden').text()).toBe('Cel')
    expect(button(wrapper, 'Poprzedni cel').attributes('disabled')).toBeUndefined()
    expect(button(wrapper, 'Następny cel').attributes('disabled')).toBeUndefined()
    button(wrapper, 'Zamknij cel')

    const first = mountBar({ position: at(1, 11) })
    expect(button(first, 'Poprzedni cel').attributes('disabled')).toBeDefined()
    const last = mountBar({ position: at(11, 11) })
    expect(button(last, 'Następny cel').attributes('disabled')).toBeDefined()
  })

  it('has no count and both steps off for a target off the page on screen', () => {
    const wrapper = mountBar()
    expect(wrapper.find('.position').exists()).toBe(false)
    expect(button(wrapper, 'Poprzedni cel').attributes('disabled')).toBeDefined()
    expect(button(wrapper, 'Następny cel').attributes('disabled')).toBeDefined()
  })

  it('makes the pressed step busy and both off while its page loads', () => {
    const wrapper = mountBar({ position: at(50, 120), stepping: 'next' })
    expect(button(wrapper, 'Następny cel').attributes('aria-busy')).toBe('true')
    expect(button(wrapper, 'Następny cel').attributes('disabled')).toBeDefined()
    expect(button(wrapper, 'Poprzedni cel').attributes('aria-busy')).toBeUndefined()
    expect(button(wrapper, 'Poprzedni cel').attributes('disabled')).toBeDefined()
  })

  it.each([
    ['next', 'Nie udało się wczytać następnej strony katalogu.'],
    ['previous', 'Nie udało się wczytać poprzedniej strony katalogu.'],
  ] as const)('says that the %s page of the catalogue failed', (direction, text) => {
    expect(mountBar({ position: at(50, 120), stepError: direction }).get('[role="alert"]').text()).toBe(text)
  })

  it('asks for a step and for closing', async () => {
    const wrapper = mountBar({ position: at(7, 11) })
    await button(wrapper, 'Poprzedni cel').trigger('click')
    await button(wrapper, 'Następny cel').trigger('click')
    await button(wrapper, 'Zamknij cel').trigger('click')
    expect(Object.keys(wrapper.emitted())).toEqual(expect.arrayContaining(['previous', 'next', 'close']))
  })

  it('puts the focus on a step that is on, and says false for one that is off', () => {
    const wrapper = mountBar({ position: at(1, 11) })
    expect(wrapper.vm.focusStep('next')).toBe(true)
    expect(document.activeElement).toBe(button(wrapper, 'Następny cel').element)
    expect(wrapper.vm.focusStep('previous')).toBe(false)
  })
})
