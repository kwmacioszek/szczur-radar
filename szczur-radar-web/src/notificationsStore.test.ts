import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError } from './api/client'
import {
  type AdminNotification,
  type NotificationList,
  dismissNotification,
  fetchNotifications,
  markAllNotificationsRead,
  markNotificationRead,
} from './api/notifications'
import { clearSession, resetSession, setSession } from './auth/session'
import {
  FRESH_MS,
  dismissNotificationById,
  isAdminPath,
  loadNotifications,
  markAllNotificationsAsRead,
  markNotificationAsRead,
  notifications,
  notificationsState,
  refreshNotifications,
  resetNotifications,
  unreadNotifications,
} from './notificationsStore'

vi.mock('./api/auth', () => ({ fetchMe: vi.fn(), login: vi.fn(), logout: vi.fn() }))
vi.mock('./api/notifications', () => ({
  fetchNotifications: vi.fn(),
  markNotificationRead: vi.fn(),
  markAllNotificationsRead: vi.fn(),
  dismissNotification: vi.fn(),
}))

const ADMIN = { id: '1', email: 'admin@example.com', role: 'admin' } as const

function notification(id: string, readAt: string | null = null): AdminNotification {
  return { id, kind: 'run_attention', createdAt: '2026-10-15T07:00:00Z', readAt, run: null }
}

function list(items: AdminNotification[], unread = items.filter((item) => !item.readAt).length): NotificationList {
  return { unread, items }
}

/** Lets the answers given so far arrive (a real timer: only Date is fake here). */
function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, 0))
}

/** A read whose answer the test gives. */
function pending(): { answer: (value: NotificationList) => void } {
  const control = { answer: (_value: NotificationList) => {} }
  vi.mocked(fetchNotifications).mockReturnValueOnce(new Promise((resolve) => (control.answer = resolve)))
  return control
}

/** A dismissal the test lets the server answer. */
function pendingDismissal(): { answer: () => void } {
  const control = { answer: () => {} }
  vi.mocked(dismissNotification).mockReturnValueOnce(new Promise((resolve) => (control.answer = () => resolve())))
  return control
}

const READ_AT = '2026-10-15T08:00:00Z'

describe('notificationsStore', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] })
    resetSession()
    vi.mocked(fetchNotifications).mockReset().mockResolvedValue(list([notification('a')]))
    vi.mocked(markNotificationRead).mockReset().mockResolvedValue(undefined)
    vi.mocked(markAllNotificationsRead).mockReset().mockResolvedValue(undefined)
    vi.mocked(dismissNotification).mockReset().mockResolvedValue(undefined)
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  it('reads once while a read is under way, then not again while the list is fresh', async () => {
    const read = pending()
    refreshNotifications()
    refreshNotifications()
    expect(notificationsState.value).toBe('loading')
    read.answer(list([notification('a')]))
    await settle()
    expect(notificationsState.value).toBe('loaded')
    expect(unreadNotifications.value).toBe(1)

    vi.advanceTimersByTime(FRESH_MS - 1)
    refreshNotifications()
    expect(fetchNotifications).toHaveBeenCalledTimes(1)

    vi.advanceTimersByTime(1)
    refreshNotifications()
    expect(fetchNotifications).toHaveBeenCalledTimes(2)
  })

  it('reads a list that failed to load again on the next refresh, and keeps a list when a later read fails', async () => {
    vi.mocked(fetchNotifications).mockRejectedValueOnce(new ApiError(500, 'internal_error'))
    await loadNotifications()
    expect(notificationsState.value).toBe('error')

    refreshNotifications()
    await settle()
    expect(notificationsState.value).toBe('loaded')
    expect(fetchNotifications).toHaveBeenCalledTimes(2)

    vi.mocked(fetchNotifications).mockRejectedValueOnce(new ApiError(503, null))
    await loadNotifications()
    expect(notificationsState.value).toBe('loaded')
    expect(notifications.value.map((item) => item.id)).toEqual(['a'])
  })

  it('keeps the latest answer when reads overlap', async () => {
    const older = pending()
    const newer = pending()
    void loadNotifications()
    void loadNotifications()
    newer.answer(list([notification('new')]))
    older.answer(list([notification('old')]))
    await settle()
    expect(notificationsState.value).toBe('loaded')
    expect(notifications.value.map((item) => item.id)).toEqual(['new'])
  })

  it('marks one or every notification read in the list once the server did', async () => {
    vi.mocked(fetchNotifications).mockResolvedValue(list([notification('a'), notification('b'), notification('c')], 7))
    await loadNotifications()

    await markNotificationAsRead('b')
    expect(notifications.value.map((item) => item.readAt !== null)).toEqual([false, true, false])
    expect(unreadNotifications.value).toBe(6)

    vi.mocked(markNotificationRead).mockRejectedValueOnce(new ApiError(500, 'internal_error'))
    await expect(markNotificationAsRead('a')).rejects.toThrow(ApiError)
    expect(unreadNotifications.value).toBe(6)

    await markAllNotificationsAsRead()
    expect(notifications.value.every((item) => item.readAt !== null)).toBe(true)
    expect(unreadNotifications.value).toBe(0)
  })

  it.each([
    ['one', () => markNotificationAsRead('a'), 1, [true, false]],
    ['every', () => markAllNotificationsAsRead(), 0, [true, true]],
  ] as const)(
    'drops a read started before marking %s read, and reads again once it is marked',
    async (_which, mark, unread, read) => {
      vi.mocked(fetchNotifications).mockResolvedValue(list([notification('a'), notification('b')]))
      await loadNotifications()
      const older = pending()
      void loadNotifications()
      const again = pending()

      await mark()
      older.answer(list([notification('a'), notification('b')]))
      await settle()
      expect(unreadNotifications.value).toBe(unread)
      expect(notifications.value.map((item) => item.readAt !== null)).toEqual(read)

      // The dropped read is replaced at once, not only by the next poll.
      expect(fetchNotifications).toHaveBeenCalledTimes(3)
      again.answer(list([notification('new')]))
      await settle()
      expect(notifications.value.map((item) => item.id)).toEqual(['new'])
    },
  )

  it('replaces the read after a dismissal when marking every one read ends during it', async () => {
    const before = [notification('a'), notification('b', READ_AT)]
    vi.mocked(fetchNotifications).mockResolvedValue(list(before))
    await loadNotifications()
    let marked: () => void = () => {}
    vi.mocked(markAllNotificationsRead).mockReturnValueOnce(new Promise((resolve) => (marked = () => resolve())))
    const dismissal = pendingDismissal()
    const dismissing = dismissNotificationById('b')
    const marking = markAllNotificationsAsRead()

    const stale = pending()
    dismissal.answer()
    await dismissing
    pending()
    marked()
    await marking
    expect(unreadNotifications.value).toBe(0)

    // The server took this answer before the mark.
    stale.answer(list([notification('a')]))
    await settle()
    expect(unreadNotifications.value).toBe(0)
    expect(notifications.value.map((item) => item.readAt !== null)).toEqual([true])
    expect(fetchNotifications).toHaveBeenCalledTimes(3)
  })

  it('counts a marked notification once when a read answered meanwhile already shows it read', async () => {
    vi.mocked(fetchNotifications).mockResolvedValue(list([notification('a'), notification('b')], 7))
    await loadNotifications()
    let marked: () => void = () => {}
    vi.mocked(markNotificationRead).mockReturnValueOnce(new Promise((resolve) => (marked = () => resolve())))
    const marking = markNotificationAsRead('a')
    vi.mocked(fetchNotifications).mockResolvedValueOnce(list([notification('a', READ_AT), notification('b')], 6))
    await loadNotifications()

    pending()
    marked()
    await marking
    expect(unreadNotifications.value).toBe(6)
  })

  it('reads the list again after a refused dismissal that dropped a read', async () => {
    vi.mocked(fetchNotifications).mockResolvedValue(list([notification('a', READ_AT), notification('b', READ_AT)]))
    await loadNotifications()
    // The read that fills the list after the first dismissal is still under way when the second one starts.
    pending()
    await dismissNotificationById('a')
    vi.mocked(dismissNotification).mockRejectedValueOnce(new ApiError(500, 'internal_error'))
    vi.mocked(fetchNotifications).mockResolvedValue(list([notification('b', READ_AT), notification('older', READ_AT)]))

    await expect(dismissNotificationById('b')).rejects.toThrow(ApiError)
    await settle()
    expect(notifications.value.map((item) => item.id)).toEqual(['b', 'older'])
  })

  it('forgets the list on a reset and drops an answer or a mark that arrives after it', async () => {
    await loadNotifications()
    const late = pending()
    void loadNotifications()
    let marked: () => void = () => {}
    vi.mocked(markAllNotificationsRead).mockReturnValueOnce(new Promise((resolve) => (marked = () => resolve())))
    const marking = markAllNotificationsAsRead()

    resetNotifications()
    late.answer(list([notification('late')]))
    marked()
    await marking

    expect(notificationsState.value).toBe('loading')
    expect(unreadNotifications.value).toBeNull()
    expect(notifications.value).toEqual([])
    // Not fresh after a reset: the next refresh reads.
    refreshNotifications()
    expect(fetchNotifications).toHaveBeenCalledTimes(3)
  })

  it('takes a dismissed notification off the list, then fills the list from a new read', async () => {
    vi.mocked(fetchNotifications).mockResolvedValue(list([notification('a'), notification('b', READ_AT)], 7))
    await loadNotifications()
    const again = pending()

    await dismissNotificationById('b')
    expect(dismissNotification).toHaveBeenCalledExactlyOnceWith('b')
    expect(notifications.value.map((item) => item.id)).toEqual(['a'])
    expect(unreadNotifications.value).toBe(7)
    expect(fetchNotifications).toHaveBeenCalledTimes(2)

    again.answer(list([notification('a'), notification('older', READ_AT)], 7))
    await settle()
    expect(notifications.value.map((item) => item.id)).toEqual(['a', 'older'])
    expect(unreadNotifications.value).toBe(7)
  })

  it('drops a read started before a dismissal that answers after it', async () => {
    const before = list([notification('a'), notification('b', READ_AT)])
    vi.mocked(fetchNotifications).mockResolvedValue(before)
    await loadNotifications()
    const older = pending()
    void loadNotifications()
    // The read after the dismissal gets no answer here, so it cannot hide what the older one does.
    pending()

    await dismissNotificationById('b')
    older.answer(before)
    await settle()
    expect(fetchNotifications).toHaveBeenCalledTimes(3)
    expect(notifications.value.map((item) => item.id)).toEqual(['a'])
  })

  it('drops a read started before a dismissal that answers while the dismissal is under way', async () => {
    vi.mocked(fetchNotifications).mockResolvedValue(list([notification('a'), notification('b', READ_AT)]))
    await loadNotifications()
    const older = pending()
    void loadNotifications()
    const dismissal = pendingDismissal()
    const dismissing = dismissNotificationById('b')

    older.answer(list([notification('late'), notification('a'), notification('b', READ_AT)]))
    await settle()
    expect(notifications.value.map((item) => item.id)).toEqual(['a', 'b'])
    expect(unreadNotifications.value).toBe(1)

    pending()
    dismissal.answer()
    await dismissing
    expect(notifications.value.map((item) => item.id)).toEqual(['a'])
  })

  it('keeps the list and the count when the server refuses a dismissal', async () => {
    vi.mocked(fetchNotifications).mockResolvedValue(list([notification('a'), notification('b', READ_AT)], 7))
    await loadNotifications()

    vi.mocked(dismissNotification).mockRejectedValueOnce(new ApiError(500, 'internal_error'))
    await expect(dismissNotificationById('b')).rejects.toThrow(ApiError)
    await settle()
    expect(notifications.value.map((item) => item.id)).toEqual(['a', 'b'])
    expect(unreadNotifications.value).toBe(7)
    expect(fetchNotifications).toHaveBeenCalledTimes(1)
  })

  it('changes nothing when a dismissal is answered after a reset', async () => {
    vi.mocked(fetchNotifications).mockResolvedValue(list([notification('b', READ_AT)]))
    await loadNotifications()
    const dismissal = pendingDismissal()
    const dismissing = dismissNotificationById('b')

    resetNotifications()
    // The list read after the reset still has the notification, so taking it off would show.
    await loadNotifications()
    dismissal.answer()
    await dismissing
    await settle()
    expect(notifications.value.map((item) => item.id)).toEqual(['b'])
    expect(fetchNotifications).toHaveBeenCalledTimes(2)
  })

  it('is forgotten when the session ends or another account logs in, not when the same one does', async () => {
    setSession(ADMIN)
    await loadNotifications()
    setSession(ADMIN)
    expect(notifications.value).toHaveLength(1)

    setSession({ id: '2', email: 'other-admin@example.com', role: 'admin' })
    expect(notifications.value).toEqual([])

    await loadNotifications()
    clearSession()
    expect(notifications.value).toEqual([])
    expect(notificationsState.value).toBe('loading')
  })

  it.each([
    ['/admin', true],
    ['/admin/runs/r1', true],
    ['/', false],
    ['/day/orlen', false],
    ['/posts/p1', false],
    ['/administration', false],
  ])('treats %s as an admin page: %s', (path, admin) => {
    expect(isAdminPath(path)).toBe(admin)
  })
})
