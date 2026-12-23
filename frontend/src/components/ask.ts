type Question = {
  title: string
  text?: string
  action: string
  danger?: boolean
  /** Asks for a value, starting with this one. */
  value?: string
  /** An empty value is an answer too. */
  optional?: boolean
}
export type Pending = Question & { id: number; answer: (value: string | null) => void }

let show: ((question: Pending) => void) | null = null

/** Called by the DialogHost. */
export const setHost = (host: typeof show) => { show = host }

let lastId = 0

/** Resolves to the entered value (or 'yes'), or to null when cancelled. Empty also gives null, unless optional. */
export const ask = (question: Question) =>
  new Promise<string | null>((answer) => show?.({ ...question, id: ++lastId, answer }))
