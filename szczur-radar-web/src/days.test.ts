import { describe, expect, it } from 'vitest'
import { FIXED_NOW } from './contract/mockModes'
import { shiftDay, warsawDay, warsawYesterday } from './days'

describe('the days of the Warsaw calendar', () => {
  it('gives the Warsaw day of an instant, not the UTC one', () => {
    expect(warsawDay(new Date('2026-10-19T21:59:59Z'))).toBe('2026-10-19')
    expect(warsawDay(new Date('2026-10-19T22:00:00Z'))).toBe('2026-10-20')
  })

  it('counts days on the calendar, across a month, a year and the clock changes', () => {
    expect(shiftDay('2026-10-20', -1)).toBe('2026-10-19')
    expect(shiftDay('2026-10-31', 1)).toBe('2026-11-01')
    expect(shiftDay('2027-01-01', -1)).toBe('2026-12-31')
    // 25.10.2026 has 25 hours and 29.03.2026 has 23 in Warsaw.
    expect(shiftDay('2026-10-25', 1)).toBe('2026-10-26')
    expect(shiftDay('2026-03-29', -1)).toBe('2026-03-28')
    expect(shiftDay('2026-10-12', -7)).toBe('2026-10-05')
  })

  it("gives yesterday in Warsaw: the tests' moment is 20.10.2026, and just after midnight in Warsaw it is the day before", () => {
    expect(warsawYesterday(new Date(FIXED_NOW))).toBe('2026-10-19')
    expect(warsawYesterday(new Date('2026-10-19T22:30:00Z'))).toBe('2026-10-19')
    expect(warsawYesterday(new Date('2026-10-19T21:30:00Z'))).toBe('2026-10-18')
  })
})
