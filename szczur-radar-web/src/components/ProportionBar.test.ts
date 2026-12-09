import { enableAutoUnmount, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import ProportionBar from './ProportionBar.vue'

enableAutoUnmount(afterEach)

function mountBar(bullish: number, bearish: number, other: number, target = 'Orlen') {
  return mount(ProportionBar, { props: { bullish, bearish, other, target } })
}

describe('ProportionBar', () => {
  it('is an image described by the target and its three counts', () => {
    const bar = mountBar(33, 17, 11).find('[role="img"]')
    expect(bar.attributes('aria-label')).toBe('Stanowiska wobec Orlen: 33 wzrostowe, 17 spadkowych, 11 pozostałych')
  })

  it.each<[number, number, number, string]>([
    [1, 1, 1, '1 wzrostowe, 1 spadkowe, 1 pozostałe'],
    [2, 3, 4, '2 wzrostowe, 3 spadkowe, 4 pozostałe'],
    [5, 12, 0, '5 wzrostowych, 12 spadkowych, 0 pozostałych'],
    [0, 22, 25, '0 wzrostowych, 22 spadkowe, 25 pozostałych'],
  ])('writes each count in its Polish form (%i, %i, %i)', (bullish, bearish, other, counts) => {
    const bar = mountBar(bullish, bearish, other, 'NVDA').find('[role="img"]')
    expect(bar.attributes('aria-label')).toBe(`Stanowiska wobec NVDA: ${counts}`)
  })

  it('draws a segment per non-zero count in the order bullish, bearish, other, as wide as its count', () => {
    const segments = mountBar(9, 0, 2).findAll('.segment')
    expect(segments.map((segment) => segment.classes())).toEqual([
      ['segment', 'bullish'],
      ['segment', 'other'],
    ])
    expect(segments.map((segment) => segment.attributes('style'))).toEqual(['flex-grow: 9;', 'flex-grow: 2;'])
  })

  it('draws all three segments when every count is above 0', () => {
    const segments = mountBar(14, 5, 4).findAll('.segment')
    expect(segments.map((segment) => segment.classes()[1])).toEqual(['bullish', 'bearish', 'other'])
  })

  it('shows no words beside a bar with stances', () => {
    expect(mountBar(0, 1, 0).text()).toBe('')
  })

  it('has an empty bar and the words „Brak stanowisk” when every count is 0', () => {
    const wrapper = mountBar(0, 0, 0, 'stopy procentowe')
    const bar = wrapper.find('[role="img"]')
    expect(bar.attributes('aria-label')).toBe('Brak stanowisk wobec stopy procentowe')
    expect(bar.classes()).toContain('empty')
    expect(bar.findAll('.segment')).toHaveLength(0)
    expect(wrapper.text()).toBe('Brak stanowisk')
  })
})
