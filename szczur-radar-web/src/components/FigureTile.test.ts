import { enableAutoUnmount, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import FigureTile from './FigureTile.vue'

enableAutoUnmount(afterEach)

/** The tile in the description list its caller gives. */
function mountTile(props: InstanceType<typeof FigureTile>['$props']) {
  return mount({ components: { FigureTile }, template: '<dl><FigureTile v-bind="props" /></dl>', data: () => ({ props }) })
}

describe('FigureTile', () => {
  it('is one item of a description list: the caption as its term, the number and its explanation as its definition', () => {
    const tile = mountTile({ label: 'Posty', value: 128, sub: 'Wykop 96, Reddit 32' })
    const item = tile.get('dl > div')
    expect(item.findAll(':scope > *').map((child) => child.element.tagName)).toEqual(['DT', 'DD'])
    expect(item.get('dt').text()).toBe('Posty')
    expect(item.get('dd .num').text()).toBe('128')
    expect(item.get('dd .sub').text()).toBe('Wykop 96, Reddit 32')
  })

  it('writes a count as a count, with a space every three digits from five digits, and a text as it is', () => {
    expect(mountTile({ label: 'Posty', value: 3134 }).get('.num').text()).toBe('3134')
    expect(mountTile({ label: 'Posty', value: 12345 }).get('.num').text()).toBe('12 345')
    expect(mountTile({ label: 'Wzrostowe', value: '<1%', tone: 'bullish' }).get('.num').text()).toBe('<1%')
  })

  it('gives a share the colour of its stance, and bullish and bearish also their marks', () => {
    const up = mountTile({ label: 'Wzrostowe', value: '45%', sub: '74 stanowiska', tone: 'bullish' })
    expect(up.get('dl > div').classes()).toContain('bullish')
    expect(up.get('.num use').attributes('href')).toBe('#s-up')
    expect(up.get('.num svg').attributes('aria-hidden')).toBe('true')
    const down = mountTile({ label: 'Spadkowe', value: '23%', tone: 'bearish' })
    expect(down.get('dl > div').classes()).toContain('bearish')
    expect(down.get('.num use').attributes('href')).toBe('#s-down')
    const rest = mountTile({ label: 'Pozostałe', value: '32%', tone: 'other' })
    expect(rest.get('dl > div').classes()).toContain('other')
    expect(rest.find('.num svg').exists()).toBe(false)
  })

  it('shows an en dash and the explanation from its caller without a value, with no tone or mark', () => {
    const tile = mountTile({ label: 'Wzrostowe', value: null, sub: 'brak stanowisk', tone: 'bullish' })
    expect(tile.get('dd').text()).toBe('–brak stanowisk')
    expect(tile.get('.num').text()).toBe('–')
    expect(tile.get('dl > div').classes()).not.toContain('bullish')
    expect(tile.find('.num svg').exists()).toBe(false)
  })

  it('has no explanation when none is given', () => {
    expect(mountTile({ label: 'Posty', value: 0 }).find('.sub').exists()).toBe(false)
  })

  it('is busy with a skeleton in the place of its number while loading, its caption kept', () => {
    const tile = mountTile({ label: 'Posty', value: 128, sub: 'Wykop 96', loading: true })
    expect(tile.get('dl > div').attributes('aria-busy')).toBe('true')
    expect(tile.get('dt').text()).toBe('Posty')
    expect(tile.find('.skeleton').exists()).toBe(true)
    expect(tile.find('.num').exists()).toBe(false)
    expect(tile.find('.sub').exists()).toBe(false)
    expect(mountTile({ label: 'Posty', value: 128 }).get('dl > div').attributes('aria-busy')).toBeUndefined()
  })
})
