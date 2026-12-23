import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { useRef, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { api, get, useChange, type InboxItem, type InboxStatus, type PrincipleSummary } from '../api/api'
import { ErrorNote } from '../components/ErrorNote'
import { ExpressionFields, PrincipleFields } from '../components/Fields'
import { WritingHelp } from '../components/WritingHelp'
import { expressionDraft, expressionInput, guessSourceType, principleDraft, principleInput } from '../components/forms'

type Filed = { principleId: number; title: string }

export function FileItemPage() {
  const { id } = useParams()
  const item = useQuery({ queryKey: ['inbox-item', id], queryFn: () => get<InboxItem>(`/inbox/${id}`) })
  if (!item.data) return item.error ? <ErrorNote error={item.error} /> : <p>Loading…</p>
  // The key gives every item its own fresh form.
  return <FileItem key={item.data.id} item={item.data} />
}

function FileItem({ item }: { item: InboxItem }) {
  const navigate = useNavigate()
  const original = useRef<HTMLTextAreaElement>(null)
  const [target, setTarget] = useState<{ id: number; title: string } | 'new' | null>(null)
  const [search, setSearch] = useState('')
  const [principle, setPrinciple] = useState({ ...principleDraft(), ...item.principle })
  const [expression, setExpression] = useState({
    ...expressionDraft({
      text: item.text, person: item.person, comment: item.comment, source: item.source, locator: item.locator,
    }),
    ...(!item.source && { sourceUrl: item.url ?? '', sourceType: guessSourceType(item.url) }),
  })

  const open = useQuery({ queryKey: ['inbox', 'OPEN'], queryFn: () => get<InboxItem[]>('/inbox?status=OPEN') })
  const matches = useQuery({
    queryKey: ['principles', 'filing', search],
    queryFn: () => get<PrincipleSummary[]>(`/principles?${new URLSearchParams({ q: search })}`),
    placeholderData: keepPreviousData,
  })

  function next() {
    const others = open.data?.filter((i) => i.id !== item.id) ?? []
    const following = others.find((i) => i.id < item.id) ?? others[0]
    navigate(following ? `/inbox/${following.id}` : '/inbox')
  }

  const file = useChange(
    (markDone: boolean) => api<Filed>('POST', `/inbox/${item.id}/file`, {
      ...(target === 'new' ? { newPrinciple: principleInput(principle) } : { principleId: target?.id }),
      expression: expressionInput(expression),
      markDone,
    }),
    (_, markDone) => {
      if (markDone) return next()
      // Ready for another idea from the same note; person and source usually stay the same.
      setTarget(null)
      setPrinciple(principleDraft())
      setExpression({ ...expression, text: '', comment: '', locator: '' })
    },
  )
  const setStatus = useChange((status: InboxStatus) => api('PUT', `/inbox/${item.id}/status`, { status }), next)
  const busy = file.isPending || setStatus.isPending

  return (
    <>
      <h1>File this idea</h1>
      <div className="columns">
        <section className="captured-side">
          <h2>What you captured</h2>
          <textarea ref={original} className="original" readOnly aria-label="Captured text" value={item.text} />
          <p className="muted">
            {item.originPath}{' '}
            {item.url && <a href={item.url} target="_blank" rel="noreferrer">{item.url}</a>}
          </p>
          <button onClick={() => {
            const box = original.current!
            const selected = box.value.slice(box.selectionStart, box.selectionEnd)
            if (selected.trim()) setExpression({ ...expression, text: selected })
          }}>Use only the selected text</button>
          <p className="muted">For a note with several ideas, select one, file it, then repeat.</p>
        </section>

        <form className="card" onSubmit={(e) => {
          e.preventDefault()
          const button = (e.nativeEvent as SubmitEvent).submitter as HTMLButtonElement | null
          file.mutate(button?.value !== 'more')
        }}>
          <h2>Which principle is it?</h2>
          {target === null ? (
            <>
              {item.principle && <p>Proposed: <strong>{item.principle.title}</strong>. Check first if you already have it.</p>}
              <input type="search" aria-label="Search principles" placeholder="Search your principles"
                value={search} onChange={(e) => setSearch(e.target.value)}
                onKeyDown={(e) => { if (e.key === 'Enter') e.preventDefault() }} />
              <ErrorNote error={matches.error} />
              <ul className="list picks">
                {matches.data?.map((p) => (
                  <li key={p.id}>
                    <button type="button" onClick={() => setTarget(p)}>
                      <strong>{p.title}</strong>{p.category && <span className="muted"> · {p.category}</span>}
                    </button>
                  </li>
                ))}
              </ul>
              {matches.data?.length === 0 && <p>No matching principle.</p>}
              <button type="button" onClick={() => {
                setPrinciple({ ...principle, title: principle.title || search })
                setTarget('new')
              }}>It is a new principle</button>
            </>
          ) : (
            <>
              {target === 'new'
                ? (
                  <>
                    <WritingHelp text={expression.text} draft={principle} onChange={setPrinciple} />
                    <PrincipleFields draft={principle} onChange={setPrinciple} />
                  </>
                )
                : <p className="chosen">{target.title}</p>}
              <button type="button" onClick={() => setTarget(null)}>Choose another</button>
            </>
          )}

          <h2>Who said it, and where?</h2>
          <ExpressionFields draft={expression} onChange={setExpression} />

          <ErrorNote error={file.error ?? setStatus.error} />
          {file.data && !file.isPending && (
            <p role="status">Filed under <Link to={`/principles/${file.data.principleId}`}>{file.data.title}</Link>.</p>
          )}
          <div className="row">
            <button className="primary" value="done" disabled={!target || busy}>File and finish</button>
            <button value="more" disabled={!target || busy}>File, then add another idea</button>
            <button type="button" className="quiet" disabled={busy} onClick={() => setStatus.mutate('DONE')}>Mark done</button>
            <button type="button" className="quiet" disabled={busy} onClick={() => setStatus.mutate('DISCARDED')}>Discard</button>
          </div>
        </form>
      </div>
    </>
  )
}
