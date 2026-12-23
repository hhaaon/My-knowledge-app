import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { useEffect, useState, type ReactNode } from 'react'
import { api, get, type Matches, type PrincipleSummary } from '../api/api'
import { ErrorNote } from './ErrorNote'

export type Picked = { id: number; title: string }

/** The principles closest to an idea in any of these wordings. It never says that one is the same: that is for the user. */
export function ClosestPrinciples({ texts, except, heading, onPick }: {
  texts: string[]
  /** A principle to leave out. */
  except?: number
  heading: string
  onPick: (p: Picked) => void
}) {
  const wanted = useSettled(JSON.stringify(texts.map((t) => t.trim()).filter(Boolean)))
  const closest = useQuery({
    queryKey: ['matches', except, wanted],
    // The first answer after a while is slow, because the PC has to load the model.
    queryFn: () => api<Matches>('POST', '/matches', { texts: JSON.parse(wanted), except }, 60_000),
    enabled: wanted !== '[]',
    placeholderData: keepPreviousData,
    // Until the PC has prepared every principle, a better one may still turn up.
    refetchInterval: (query) => query.state.data?.waiting ? 5_000 : false,
  })
  if (wanted === '[]') return null
  if (closest.isPending) return <p role="status" className="working">Looking for the same idea in your library.</p>
  if (closest.error) return <ErrorNote error={closest.error} />
  const { byMeaning, waiting, principles } = closest.data
  if (principles.length === 0 && !waiting) {
    return byMeaning ? null : <p className="muted">The search model on your PC is off, and no principle shares words with this idea.</p>
  }
  return (
    <section className="closest" aria-label={heading}>
      <h3>{heading}</h3>
      {!byMeaning && <p className="muted">The search model on your PC is off, so only shared words were compared.</p>}
      {waiting > 0 && (
        <p role="status" className="working">
          {waiting} {waiting === 1 ? 'principle is' : 'principles are'} still being prepared, so a closer one may appear.
        </p>
      )}
      <ul className="list suggestions">
        {principles.map((p) => (
          <li key={p.id}>
            <button type="button" onClick={() => onPick(p)}>
              <strong>{p.title}</strong>
              {p.statement && <span className="clamp">{p.statement}</span>}
              {p.quote && <span className="muted clamp">“{p.quote.text}”{p.quote.person && ` ${p.quote.person}`}</span>}
            </button>
          </li>
        ))}
      </ul>
    </section>
  )
}

/** Choose a principle: from the closest ones, or by searching all of them. */
export function PrinciplePicker({ texts, except, heading, onPick, children }: {
  texts: string[]
  except?: number
  heading: string
  onPick: (p: Picked) => void
  /** Shown last, with what was searched for. */
  children?: (search: string) => ReactNode
}) {
  const [search, setSearch] = useState('')
  const found = useQuery({
    queryKey: ['principles', 'picking', search],
    queryFn: () => get<PrincipleSummary[]>(`/principles?${new URLSearchParams({ q: search })}`),
    placeholderData: keepPreviousData,
  })
  const others = found.data?.filter((p) => p.id !== except)
  return (
    <>
      {!search.trim() && <ClosestPrinciples texts={texts} except={except} heading={heading} onPick={onPick} />}
      <input type="search" aria-label="Search principles" placeholder="Search all your principles"
        value={search} onChange={(e) => setSearch(e.target.value)}
        onKeyDown={(e) => { if (e.key === 'Enter') e.preventDefault() }} />
      <ErrorNote error={found.error} />
      {search.trim() && (
        <ul className="list picks">
          {others?.map((p) => (
            <li key={p.id}>
              <button type="button" onClick={() => onPick(p)}>
                <strong>{p.title}</strong>{p.category && <span className="muted"> · {p.category}</span>}
              </button>
            </li>
          ))}
        </ul>
      )}
      {search.trim() && others?.length === 0 && <p>No matching principle.</p>}
      {children?.(search)}
    </>
  )
}

/** The value once it has stopped changing, so that not every letter typed is a request. */
function useSettled(value: string) {
  const [settled, setSettled] = useState(value)
  useEffect(() => {
    const timer = setTimeout(() => setSettled(value), 700)
    return () => clearTimeout(timer)
  }, [value])
  return settled
}
