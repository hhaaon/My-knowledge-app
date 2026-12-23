import { useSyncExternalStore } from 'react'
import { outboxKey } from './account'
import { api, ApiError, type InboxItem } from './api'

/**
 * Captures are stored on this device first and removed only once the server confirms them.
 * Each account has its own, so that nobody else's login on this device sends them.
 * The clientId lets the server ignore a repeat when its first answer got lost.
 */
export type Capture = { text: string; url: string; person: string }
export type Pending = Capture & { clientId: string; rejected?: string }

const listeners = new Set<() => void>()
let cachedRaw: string | null = null
let cached: Pending[] = []
let sending: Promise<number> | null = null

function read(): Pending[] {
  const raw = localStorage.getItem(outboxKey())
  if (raw !== cachedRaw) {
    cachedRaw = raw
    cached = raw ? JSON.parse(raw) : []
  }
  return cached
}

function write(items: Pending[]) {
  localStorage.setItem(outboxKey(), JSON.stringify(items))
  listeners.forEach((notify) => notify())
}

function subscribe(notify: () => void) {
  listeners.add(notify)
  window.addEventListener('storage', notify)
  return () => {
    listeners.delete(notify)
    window.removeEventListener('storage', notify)
  }
}

export const useOutbox = () => useSyncExternalStore(subscribe, read)

/** Throws if the device cannot store it; the caller must then keep the text on screen. */
export const addToOutbox = (capture: Capture, clientId: string = crypto.randomUUID()) =>
  write([...read().filter((i) => i.clientId !== clientId), { ...capture, clientId }])

export const removeFromOutbox = (clientId: string) => write(read().filter((i) => i.clientId !== clientId))

/** Sends everything waiting and returns how many were stored. Stops at the first connection problem. */
export function sendOutbox(): Promise<number> {
  sending ??= sendAll().finally(() => { sending = null })
  return sending
}

async function sendAll() {
  let sent = 0
  for (;;) {
    const item = read().find((i) => !i.rejected)
    if (!item) return sent
    try {
      const saved = await api<InboxItem | undefined>('POST', '/inbox', item)
      if (!saved?.id) return sent
      removeFromOutbox(item.clientId)
      sent++
    } catch (e) {
      if (!(e instanceof ApiError && e.status === 400)) return sent
      // Trying again would not help: the user has to change it.
      write(read().map((i) => (i.clientId === item.clientId ? { ...i, rejected: e.message } : i)))
    }
  }
}
