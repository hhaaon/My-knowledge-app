import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link } from 'react-router'
import { api, get, useChange, type InboxItem, type InboxStatus } from '../api/api'
import { ErrorNote } from '../components/ErrorNote'

const TABS: [InboxStatus, string][] = [['OPEN', 'To sort'], ['DONE', 'Done'], ['DISCARDED', 'Discarded']]

export function InboxPage() {
  const [status, setStatus] = useState<InboxStatus>('OPEN')
  const items = useQuery({ queryKey: ['inbox', status], queryFn: () => get<InboxItem[]>(`/inbox?status=${status}`) })
  const move = useChange((v: { id: number; status: InboxStatus }) =>
    api('PUT', `/inbox/${v.id}/status`, { status: v.status }))
  return (
    <>
      <div className="heading">
        <h1>Inbox</h1>
        <Link className="button" to="/documents">Read a document</Link>
      </div>
      <div className="chips" role="group" aria-label="Inbox status">
        {TABS.map(([value, label]) => (
          <button key={value} className="chip" aria-pressed={value === status} onClick={() => setStatus(value)}>{label}</button>
        ))}
      </div>
      <ErrorNote error={items.error ?? move.error} />
      {items.data?.length === 0 && (
        <div className="empty">
          <h2>{status === 'OPEN' ? 'Nothing to sort' : 'Nothing here'}</h2>
          {status === 'OPEN' && <p>New ideas you capture wait here until you file them.</p>}
        </div>
      )}
      <ul className="list">
        {items.data?.map((i) => (
          <li key={i.id} className="card">
            <p className="clamp pre captured">{i.text}</p>
            <p className="muted">
              {[new Date(i.createdAt).toLocaleDateString(), i.person, i.source?.title, i.locator, i.url, i.originPath].filter(Boolean).join(' · ')}
            </p>
            <div className="row">
              {status === 'OPEN' ? (
                <>
                  <Link className="button primary" to={`/inbox/${i.id}`}>File</Link>
                  <button className="quiet" onClick={() => move.mutate({ id: i.id, status: 'DISCARDED' })}>Discard</button>
                </>
              ) : <button onClick={() => move.mutate({ id: i.id, status: 'OPEN' })}>Move back to sort</button>}
            </div>
          </li>
        ))}
      </ul>
    </>
  )
}
