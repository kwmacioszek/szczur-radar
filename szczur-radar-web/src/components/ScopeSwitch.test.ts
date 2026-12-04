import { enableAutoUnmount, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import type { PostScope, ScopeCounts } from '../api/posts'
import ScopeSwitch from './ScopeSwitch.vue'

enableAutoUnmount(afterEach)

const COUNTS: ScopeCounts = { investment: 128, all: 165 }

function mountSwitch(props: { modelValue?: PostScope; counts?: ScopeCounts | null; label?: string; disabled?: boolean } = {}) {
  return mount(ScopeSwitch, { props: { modelValue: 'investment', counts: COUNTS, ...props } })
}

describe('ScopeSwitch', () => {
  it('is a group named „Zakres postów” by default, with two toggle buttons named by label and count', () => {
    const wrapper = mountSwitch()
    expect(wrapper.attributes('role')).toBe('group')
    expect(wrapper.attributes('aria-label')).toBe('Zakres postów')
    const buttons = wrapper.findAll('button')
    expect(buttons.map((button) => button.text())).toEqual(['Inwestycyjne 128', 'Wszystkie 165'])
    expect(buttons.map((button) => button.attributes('type'))).toEqual(['button', 'button'])
    expect(buttons.map((button) => button.find('.scope-count').text())).toEqual(['128', '165'])
  })

  it.each<[PostScope, string[]]>([
    ['investment', ['true', 'false']],
    ['all', ['false', 'true']],
  ])('presses only the chosen scope (%s)', (modelValue, pressed) => {
    const buttons = mountSwitch({ modelValue }).findAll('button')
    expect(buttons.map((button) => button.attributes('aria-pressed'))).toEqual(pressed)
  })

  it('emits the other scope when its option is clicked', async () => {
    const wrapper = mountSwitch()
    await wrapper.findAll('button')[1].trigger('click')
    expect(wrapper.emitted('update:modelValue')).toEqual([['all']])
  })

  it('emits nothing when the chosen option is clicked', async () => {
    const wrapper = mountSwitch({ modelValue: 'all' })
    await wrapper.findAll('button')[1].trigger('click')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
  })

  it.each<[string, { counts?: ScopeCounts | null; disabled?: boolean }]>([
    ['without counts', { counts: null }],
    ['when disabled', { disabled: true }],
  ])('disables both options and shows no number %s', async (_case, props) => {
    const wrapper = mountSwitch(props)
    const buttons = wrapper.findAll('button')
    expect(buttons.map((button) => button.attributes('disabled'))).toEqual(['', ''])
    expect(buttons.map((button) => button.text())).toEqual(['Inwestycyjne', 'Wszystkie'])
    expect(wrapper.find('.scope-count').exists()).toBe(false)
    expect(buttons.map((button) => button.attributes('aria-pressed'))).toEqual(['true', 'false'])
    await buttons[1].trigger('click')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
  })

  it('shows counts of 0 and stays usable', async () => {
    const wrapper = mountSwitch({ counts: { investment: 0, all: 0 } })
    const buttons = wrapper.findAll('button')
    expect(buttons.map((button) => button.text())).toEqual(['Inwestycyjne 0', 'Wszystkie 0'])
    expect(buttons.map((button) => button.attributes('disabled'))).toEqual([undefined, undefined])
    await buttons[1].trigger('click')
    expect(wrapper.emitted('update:modelValue')).toEqual([['all']])
  })

  it('takes the group name from `label`', () => {
    expect(mountSwitch({ label: 'Zakres postów o celu' }).attributes('aria-label')).toBe('Zakres postów o celu')
  })
})
