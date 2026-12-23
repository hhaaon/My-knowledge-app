import { useSyncExternalStore } from 'react'
import { accountHeader, reportLoggedOut } from '../api/account'

/** A note the answer may point to: a principle in the library, or a page on the internet. */
export type Note = { number: number; principleId: number | null; title: string; text: string; url: string | null }
export type Turn = {
  id: number
  question: string
  answer: string
  notes: Note[]
  /** What the PC is doing now; null when it is finished. */
  status: string | null
  /** Where facts were looked up. */
  searched: string | null
  warning: string | null
  error: string | null
}
type Event = { type: 'status' | 'searched' | 'note' | 'sources' | 'text' | 'done' | 'error'; text: string | null; sources: Note[] | null }

/** Kept only here, so it survives opening a principle and coming back, and is gone when the app is closed. */
let turns: Turn[] = []
let running: AbortController | null = null
let lastId = 0
const listeners = new Set<() => void>()

function set(next: Turn[]) {
  turns = next
  listeners.forEach((l) => l())
}
const change = (id: number, part: Partial<Turn>) => set(turns.map((t) => (t.id === id ? { ...t, ...part } : t)))

export const hasConversation = () => turns.length > 0
export const useConversation = () =>
  useSyncExternalStore((l) => { listeners.add(l); return () => { listeners.delete(l) } }, () => turns)

export function stop() {
  running?.abort()
  running = null
  set(turns.map((t) => (t.status ? { ...t, status: null, warning: t.warning ?? 'Stopped.' } : t)))
}

export function clear() {
  stop()
  set([])
}

export async function ask(question: string, internet: boolean) {
  stop()
  const control = new AbortController()
  running = control
  const earlier = turns.filter((t) => t.answer && !t.error).slice(-3).map((t) => ({ question: t.question, answer: t.answer.slice(0, 4000) }))
  const id = ++lastId
  set([...turns, { id, question, answer: '', notes: [], status: 'Sending your question…', searched: null, warning: null, error: null }])
  const fail = (error: string) => { if (running === control) change(id, { status: null, error }) }

  let answer = ''
  let finished = false
  const handle = (event: Event) => {
    if (running !== control) return
    if (event.type === 'text') change(id, { answer: (answer += event.text ?? ''), status: 'Writing…' })
    else if (event.type === 'status') change(id, { status: event.text })
    else if (event.type === 'searched') change(id, { searched: event.text })
    else if (event.type === 'note') change(id, { warning: event.text })
    else if (event.type === 'sources') change(id, { notes: event.sources ?? [] })
    else {
      finished = true
      if (event.type === 'error') fail(event.text ?? 'No answer.')
      else change(id, { status: null, error: answer.trim() ? null : 'The model gave no answer. Try to ask in another way.' })
    }
  }
  try {
    const response = await fetch('/api/advice', {
      method: 'POST', headers: { ...accountHeader(), 'Content-Type': 'application/json' }, signal: control.signal,
      body: JSON.stringify({ question, earlier, internet }),
    })
    if (response.status === 401) reportLoggedOut()
    if (!response.ok || !response.body) {
      return fail(`No answer (${response.status}). Is the app running on your PC?`)
    }
    const reader = response.body.getReader()
    const decoder = new TextDecoder()
    let rest = ''
    for (;;) {
      const { done, value } = await reader.read()
      if (done) break
      rest += decoder.decode(value, { stream: true })
      const lines = rest.split('\n')
      rest = lines.pop() ?? ''
      for (const line of lines) if (line) handle(JSON.parse(line) as Event)
    }
    if (!finished) fail('The connection to your PC was lost before the answer was complete.')
  } catch {
    if (!control.signal.aborted) {
      fail(answer ? 'The connection to your PC was lost before the answer was complete.'
        : 'Your PC cannot be reached. Check that it is on and the app is running there. If you use Tailscale on this device, check that it is connected.')
    }
  } finally {
    if (running === control) running = null
  }
}
