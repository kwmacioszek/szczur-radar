import { describe, expect, it } from 'vitest'
import { withinOneScreen } from './screens'

type Name = 'overview' | 'overview-target' | 'posts' | 'post' | 'targets' | 'target' | 'admin'

function at(name: Name) {
  return { name }
}

describe('withinOneScreen', () => {
  it.each<[Name, Name]>([
    ['posts', 'post'],
    ['post', 'post'],
    ['targets', 'target'],
    ['target', 'target'],
    ['overview', 'overview-target'],
    ['overview-target', 'overview'],
    ['overview-target', 'overview-target'],
    ['overview', 'overview'],
  ])('keeps %s and %s on one screen', (to, from) => {
    expect(withinOneScreen(at(to), at(from))).toBe(true)
  })

  it.each<[Name, Name]>([
    ['overview-target', 'target'],
    ['overview', 'targets'],
    ['post', 'overview-target'],
    ['overview', 'posts'],
    ['admin', 'overview'],
  ])('tells %s from %s: two screens', (to, from) => {
    expect(withinOneScreen(at(to), at(from))).toBe(false)
  })
})
