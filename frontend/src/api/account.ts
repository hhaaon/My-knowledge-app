/** Who is logged in on this device. Kept on it, so that the app also opens when the PC cannot be reached. */
export type Account = { id: number; name: string; owner: boolean }

const KEY = 'account'
const read = (): Account | null => JSON.parse(localStorage.getItem(KEY) ?? 'null')
let current = read()

export const account = () => current

/** Names the account this page belongs to; the server refuses if another one has logged in since. */
export const accountHeader = (): Record<string, string> => (current ? { 'X-Account': String(current.id) } : {})

export const outboxKey = () => `outbox-${current?.id ?? 'none'}`

/** Call with what the server says. Another person's page starts afresh, so that nothing of the last one stays on it. */
export function remember(next: Account) {
  const before = current
  current = next
  localStorage.setItem(KEY, JSON.stringify(next))
  // Ideas waiting on this device since before there were accounts.
  const old = localStorage.getItem('outbox')
  if (old) {
    localStorage.setItem(outboxKey(), JSON.stringify([...JSON.parse(localStorage.getItem(outboxKey()) ?? '[]'), ...JSON.parse(old)]))
    localStorage.removeItem('outbox')
  }
  if (old || (before && before.id !== next.id)) location.reload()
}

/** After the account was deleted: also the ideas that were still waiting on this device. */
export function forgetAll() {
  localStorage.removeItem(outboxKey())
  forget()
}

export function forget() {
  current = null
  localStorage.removeItem(KEY)
}

let loggedOut: () => void = () => {}
/** Called when the server no longer knows this device. */
export const onLoggedOut = (callback: () => void) => { loggedOut = callback }
export const reportLoggedOut = () => loggedOut()
