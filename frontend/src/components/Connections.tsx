import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link } from 'react-router'
import { get, type PrincipleSummary } from '../api/api'
import { ErrorNote } from './ErrorNote'
import { useConnections } from './useConnections'

/** The principles the user connected to this one. */
export function Connections({ principle }: { principle: { id: number; title: string } }) {
  const { connections, error, connect, disconnect } = useConnections()
  const [choosing, setChoosing] = useState(false)
  const [search, setSearch] = useState('')
  const all = useQuery({ queryKey: ['principles', 'all'], queryFn: () => get<PrincipleSummary[]>('/principles') })

  const connected = (connections ?? []).flatMap((c) => {
    if (c.a !== principle.id && c.b !== principle.id) return []
    const other = all.data?.find((p) => p.id === (c.a === principle.id ? c.b : c.a))
    return other ? [{ other, note: c.note }] : []
  })
  const words = search.toLowerCase().trim()
  const choices = all.data?.filter((p) => p.id !== principle.id
    && !connected.some((c) => c.other.id === p.id)
    && `${p.title} ${p.statement}`.toLowerCase().includes(words))

  return (
    <section>
      <div className="heading connections-heading">
        <h2>Connected principles ({connected.length})</h2>
        <Link className="button quiet" to={`/graph?on=principle-${principle.id}`}>See in graph</Link>
      </div>
      <ErrorNote error={error ?? all.error} />
      <ul className="list">
        {connected.map(({ other, note }) => (
          <li key={other.id} className="connection">
            <div>
              <Link to={`/principles/${other.id}`}>{other.title}</Link>
              {note && <p>{note}</p>}
            </div>
            <div className="row">
              <button className="quiet" onClick={() => connect(principle, other)}>{note ? 'Edit reason' : 'Add reason'}</button>
              <button className="quiet" onClick={() => disconnect(principle, other)}>Remove</button>
            </div>
          </li>
        ))}
      </ul>
      {choosing ? (
        <div className="card">
          <input type="search" autoFocus aria-label="Find a principle to connect" placeholder="Find a principle to connect"
            value={search} onChange={(e) => setSearch(e.target.value)} />
          <ul className="list picks">
            {choices?.map((p) => (
              <li key={p.id}>
                <button onClick={() => { setChoosing(false); setSearch(''); void connect(principle, p) }}>
                  <strong>{p.title}</strong>{p.category && <span className="muted"> · {p.category}</span>}
                </button>
              </li>
            ))}
          </ul>
          {choices?.length === 0 && <p>No other principle matches.</p>}
          <button className="quiet" onClick={() => setChoosing(false)}>Cancel</button>
        </div>
      ) : <button onClick={() => setChoosing(true)}>Connect a principle</button>}
    </section>
  )
}
