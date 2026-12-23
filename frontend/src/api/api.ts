import { useMutation, useQueryClient } from '@tanstack/react-query'
import { accountHeader, reportLoggedOut } from './account'

export type NameCount = { id: number; name: string; principleCount: number }
export type SourceType = 'BOOK' | 'VIDEO' | 'COURSE' | 'X_POST' | 'ARTICLE' | 'OTHER'
export type Source = { type: SourceType; title: string; url: string | null }
export type Expression = {
  id: number
  text: string
  comment: string | null
  personId: number | null
  person: string | null
  source: Source | null
  locator: string | null
}
export type PrincipleSummary = {
  id: number
  title: string
  statement: string
  category: string | null
  tags: string[]
  people: string[]
  expressionCount: number
}
export type PrincipleDetail = Omit<PrincipleSummary, 'people' | 'expressionCount'> & { expressions: Expression[] }
/** Principles close to an idea, best first. The quote is the wording that comes closest, if it is not the principle's own. */
export type Matches = {
  /** False when the search model is off and only words were compared. */
  byMeaning: boolean
  /** How many are too new to be compared yet. */
  waiting: number
  principles: { id: number; title: string; statement: string; quote: { text: string; person: string | null } | null }[]
}
/** Made by the user between two principles; a and b are in no particular order. */
export type Connection = { a: number; b: number; note: string }
export type PersonDetail = {
  id: number
  name: string
  principles: { id: number; title: string; category: string | null; expressions: Expression[] }[]
}
export type Profile = {
  status: 'NONE' | 'RUNNING' | 'DONE' | 'FAILED'
  summary: string | null
  error: string | null
  updatedAt: string | null
}
export type Candidate = { title: string; description: string }
export type InboxStatus = 'OPEN' | 'DONE' | 'DISCARDED'
export type InboxItem = {
  id: number
  text: string
  url: string | null
  person: string | null
  status: InboxStatus
  originPath: string | null
  createdAt: string
  /** Sent along by another app, such as a book reader. */
  comment: string | null
  source: Source | null
  locator: string | null
  principle: { title: string; statement: string } | null
}
/** A book or other file the app looks through. read counts sections, whether or not that worked. */
export type DocumentSummary = {
  id: number
  title: string
  author: string | null
  type: SourceType
  /** PREPARING: the table of contents is being made. CHOOSING: the user has to choose what to read. */
  status: 'PREPARING' | 'CHOOSING' | 'READING' | 'DONE'
  sections: number
  read: number
  failed: number
  ideas: number
  kept: number
  createdAt: string
}
export type DocumentIdea = {
  id: number
  title: string
  statement: string
  /** The document's own words. */
  passage: string
  locator: string | null
  /** Its place among the main ideas. */
  main: number | null
  /** The earlier idea that says the same. */
  sameAs: number | null
  kept: boolean
  /** Whether the passage can be shown where it stands. Earlier versions did not keep the text. */
  inText: boolean
}
export type DocumentDetail = {
  document: DocumentSummary
  ideas: DocumentIdea[]
  problem: string | null
  minutesLeft: number | null
  /** Where the chapters come from; null without chapters. */
  contents: 'FILE' | 'HEADINGS' | 'MODEL' | null
  chapters: DocumentChapter[]
}
export type DocumentChapter = { number: number; title: string; place: string | null; status: 'OPEN' | 'READING' | 'DONE' }
export type PrincipleInput = { title: string; statement: string; category: string; tags: string[] }
/** The version is part of the picture's address and changes with every new one. */
export type Pictures = {
  available: boolean
  drawing: number | null
  pictures: { principleId: number; status: 'WAITING' | 'DONE' | 'FAILED' | 'REMOVED'; version: number | null; error: string | null }[]
}
export type DailyQuote = {
  expressionId: number
  text: string
  personId: number | null
  person: string | null
  principleId: number
  principle: string
}
/** From Wikiquote. The clientId is always the same for the same quote. */
export type WorldQuote = { text: string; person: string; url: string; clientId: string; saved: boolean }
export type Suggestion = { title: string; statement: string; category: string; tags: string[] }
export type ExpressionInput = {
  text: string
  comment: string
  person: string
  source: Source | null
  locator: string
}

export class ApiError extends Error {
  readonly status: number
  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

export async function api<T = void>(method: string, path: string, body?: unknown, timeout = 15_000): Promise<T> {
  let response: Response
  try {
    response = await fetch(`/api${path}`, {
      method,
      headers: {
        ...accountHeader(),
        ...(body === undefined ? {} : { 'Content-Type': body instanceof File ? 'application/x-document' : 'application/json' }),
      },
      body: body === undefined || body instanceof File ? body : JSON.stringify(body),
      // A sleeping PC never answers, so do not wait forever.
      signal: AbortSignal.timeout(timeout),
    })
  } catch {
    throw new Error('Your PC cannot be reached. Check that it is on and the app is running there. If you use Tailscale on this device, check that it is connected.')
  }
  const text = await response.text().catch(() => '')
  if (response.status === 401) reportLoggedOut()
  if (!response.ok) {
    let detail: string | undefined
    try {
      detail = JSON.parse(text).detail
    } catch {
      // Not JSON: the backend itself did not answer.
    }
    throw new ApiError(response.status, detail ?? `Request failed (${response.status}). Is the app running on your PC?`)
  }
  return (text ? JSON.parse(text) : undefined) as T
}

/** A bad AI result that somebody reported to the owner. */
export type Report = { id: number; person: string; kind: string; content: string; comment: string; createdAt: string }

export const get = <T>(path: string) => api<T>('GET', path)

/** Runs a change, then refreshes everything on screen, since most changes show up in several lists. */
export function useChange<V, R>(change: (value: V) => Promise<R>, onSuccess?: (result: R, value: V) => void) {
  const client = useQueryClient()
  return useMutation({
    mutationFn: change,
    onSuccess: (result, value) => {
      onSuccess?.(result, value)
      void client.invalidateQueries()
    },
  })
}
