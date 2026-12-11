import { enableAutoUnmount, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import SearchField from './SearchField.vue'

type Props = { label: string; placeholder?: string; maxlength?: number; error?: string | null; modelValue?: string }

function mountField(props: Props, attachTo?: HTMLElement) {
  return mount(SearchField, { props, attachTo })
}

enableAutoUnmount(afterEach)

describe('SearchField', () => {
  it('is a search field named by its label, with its placeholder, its limit and the search icon before it', () => {
    const wrapper = mountField({ label: 'Szukaj w postach', placeholder: 'Szukaj w tytule i treści', maxlength: 100 })
    const input = wrapper.find('input')
    expect(input.attributes('type')).toBe('search')
    expect(input.attributes('aria-label')).toBe('Szukaj w postach')
    expect(input.attributes('placeholder')).toBe('Szukaj w tytule i treści')
    expect(input.attributes('maxlength')).toBe('100')
    // No visible label: the placeholder does not replace the name.
    expect(wrapper.find('label').exists()).toBe(false)
    const icon = wrapper.find('.input-wrap svg')
    expect(icon.find('use').attributes('href')).toBe('#i-search')
    expect(icon.attributes('aria-hidden')).toBe('true')
    expect(icon.element.nextElementSibling).toBe(input.element)
  })

  it('shows its value and emits what is typed (v-model)', async () => {
    const wrapper = mountField({ label: 'Szukaj w postach', modelValue: 'zabka' })
    expect((wrapper.find('input').element as HTMLInputElement).value).toBe('zabka')
    await wrapper.find('input').setValue('zabka promocje')
    expect(wrapper.emitted('update:modelValue')).toEqual([['zabka promocje']])
  })

  it('has no description and is not invalid without an error, its live region there but empty', () => {
    const wrapper = mountField({ label: 'Szukaj w postach', error: null })
    const input = wrapper.find('input')
    expect(input.attributes('aria-describedby')).toBeUndefined()
    expect(input.attributes('aria-invalid')).toBeUndefined()
    const region = wrapper.find('[aria-live="polite"]')
    expect(region.exists()).toBe(true)
    expect(region.text()).toBe('')
  })

  it('shows the error with its icon under the field, which it describes and marks invalid', () => {
    const wrapper = mountField({ label: 'Szukaj w postach', error: 'Wpisz najwyżej 10 słów.' })
    const input = wrapper.find('input')
    const error = wrapper.find('[aria-live="polite"] p')
    expect(error.text()).toBe('Wpisz najwyżej 10 słów.')
    expect(error.find('use').attributes('href')).toBe('#i-circle-alert')
    expect(error.attributes('role')).toBeUndefined()
    expect(input.attributes('aria-invalid')).toBe('true')
    expect(input.attributes('aria-describedby')).toBe(error.attributes('id'))
  })

  it('announces an error in the region that was there before it, and takes it off with the error', async () => {
    const wrapper = mountField({ label: 'Szukaj w postach' })
    const region = wrapper.find('[aria-live="polite"]').element
    await wrapper.setProps({ error: 'Wpisz najwyżej 10 słów.' })
    expect(wrapper.find('[aria-live="polite"]').element).toBe(region)
    expect(region.textContent?.trim()).toBe('Wpisz najwyżej 10 słów.')
    await wrapper.setProps({ error: null })
    expect(region.textContent?.trim()).toBe('')
    expect(wrapper.find('input').attributes('aria-invalid')).toBeUndefined()
  })

  it('puts the focus on the field', () => {
    const wrapper = mountField({ label: 'Szukaj w postach' }, document.body)
    wrapper.vm.focus()
    expect(document.activeElement).toBe(wrapper.find('input').element)
  })
})
