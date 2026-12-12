import { enableAutoUnmount, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import type { TargetPeriod } from '../api/targets'
import OptionGroup, { type GroupOption } from './OptionGroup.vue'

enableAutoUnmount(afterEach)

const PERIODS: GroupOption<TargetPeriod>[] = [
  { value: 'yesterday', label: 'Wczoraj' },
  { value: '7d', label: '7 dni' },
  { value: '30d', label: '30 dni' },
]

function mountGroup(props: { modelValue?: TargetPeriod; disabled?: boolean } = {}) {
  return mount(OptionGroup, { props: { modelValue: '7d', options: PERIODS, label: 'Okres', ...props } })
}

describe('OptionGroup', () => {
  it('is a group named by `label`, with a toggle button per option in their order', () => {
    const wrapper = mountGroup()
    expect(wrapper.attributes('role')).toBe('group')
    expect(wrapper.attributes('aria-label')).toBe('Okres')
    const buttons = wrapper.findAll('button')
    expect(buttons.map((button) => button.text())).toEqual(['Wczoraj', '7 dni', '30 dni'])
    expect(buttons.map((button) => button.attributes('type'))).toEqual(['button', 'button', 'button'])
  })

  it.each<[TargetPeriod, string[]]>([
    ['yesterday', ['true', 'false', 'false']],
    ['7d', ['false', 'true', 'false']],
    ['30d', ['false', 'false', 'true']],
  ])('presses only the chosen option (%s)', (modelValue, pressed) => {
    const buttons = mountGroup({ modelValue }).findAll('button')
    expect(buttons.map((button) => button.attributes('aria-pressed'))).toEqual(pressed)
  })

  it('emits the value of another option when it is clicked', async () => {
    const wrapper = mountGroup()
    await wrapper.findAll('button')[2].trigger('click')
    await wrapper.findAll('button')[0].trigger('click')
    expect(wrapper.emitted('update:modelValue')).toEqual([['30d'], ['yesterday']])
  })

  it('emits nothing when the chosen option is clicked', async () => {
    const wrapper = mountGroup()
    await wrapper.findAll('button')[1].trigger('click')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
  })

  it('disables every option and emits nothing when disabled, keeping the chosen one pressed', async () => {
    const wrapper = mountGroup({ disabled: true })
    const buttons = wrapper.findAll('button')
    expect(buttons.map((button) => button.attributes('disabled'))).toEqual(['', '', ''])
    expect(buttons.map((button) => button.attributes('aria-pressed'))).toEqual(['false', 'true', 'false'])
    await buttons[0].trigger('click')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
  })

  it('leaves every option enabled by default', () => {
    expect(mountGroup().findAll('button').map((button) => button.attributes('disabled'))).toEqual([
      undefined,
      undefined,
      undefined,
    ])
  })

  it('shows an option\'s count after its label, and nothing for an option without one', () => {
    const wrapper = mount(OptionGroup, {
      props: {
        modelValue: 'a',
        label: 'Zakres',
        options: [
          { value: 'a', label: 'Pierwsza', count: 128 },
          { value: 'b', label: 'Druga', count: 0 },
          { value: 'c', label: 'Trzecia', count: null },
          { value: 'd', label: 'Czwarta' },
        ],
      },
    })
    expect(wrapper.findAll('button').map((button) => button.text())).toEqual([
      'Pierwsza 128',
      'Druga 0',
      'Trzecia',
      'Czwarta',
    ])
  })
})
