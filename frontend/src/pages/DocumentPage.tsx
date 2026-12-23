import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { api, get, useChange, type DocumentChapter, type DocumentDetail, type DocumentIdea, type DocumentSummary, type SourceType } from '../api/api'
import { ask } from '../components/ask'
import { ErrorNote } from '../components/ErrorNote'
import { ReportButton } from '../components/ReportButton'
import { SOURCE_LABELS } from '../components/forms'

export function DocumentPage() {
  const { id } = useParams()
  const detail = useQuery({
    queryKey: ['document', id],
    queryFn: () => get<DocumentDetail>(`/documents/${id}`),
    refetchInterval: (query) => {
      const status = query.state.data?.document.status
      return status === 'PREPARING' ? 1500 : status === 'READING' ? 3000 : false
    },
  })
  if (!detail.data) return detail.error ? <ErrorNote error={detail.error} /> : <p>Loading…</p>
  return <Found key={id} detail={detail.data} />
}

function Found({ detail: { document: d, ideas, problem, minutesLeft, contents, chapters } }: { detail: DocumentDetail }) {
  const navigate = useNavigate()
  const [chosen, setChosen] = useState<ReadonlySet<number>>(new Set())
  const keep = useChange((ids: number[]) => api<{ count: number }>('POST', `/documents/${d.id}/inbox`, { ideas: ids }),
    () => setChosen(new Set()))
  const retry = useChange(() => api('POST', `/documents/${d.id}/retry`))
  const remove = useChange(() => api('DELETE', `/documents/${d.id}`), () => navigate('/documents'))

  const read = useChange((numbers: number[] | null) => api('POST', `/documents/${d.id}/read`, { chapters: numbers }))
  const reading = d.status === 'READING'
  const picker = <ChapterPicker chapters={chapters} contents={contents} busy={read.isPending} onRead={(numbers) => read.mutate(numbers)} />
  const open = chapters.filter((c) => c.status === 'OPEN').length
  const different = ideas.filter((i) => i.sameAs === null)
  const main = different.filter((i) => i.main !== null).sort((a, b) => a.main! - b.main!)
  const others = different.filter((i) => i.main === null)
  const list = (shown: DocumentIdea[]) => (
    <ul className="list">
      {shown.map((i) => (
        <Idea key={i.id} documentId={d.id} idea={i} again={ideas.filter((o) => o.sameAs === i.id)} chosen={chosen.has(i.id)} onChoose={(on) => {
          const next = new Set(chosen)
          if (on) next.add(i.id)
          else next.delete(i.id)
          setChosen(next)
        }} />
      ))}
    </ul>
  )

  return (
    <>
      <p><Link to="/documents">Documents</Link></p>
      <h1>{d.title}</h1>
      <About document={d} />

      {d.status === 'PREPARING' && (
        <section className="card" aria-label="Table of contents">
          <p role="status" className={problem ? undefined : 'working'}>
            {problem ? `Paused: ${problem} It continues by itself.` : 'This file has no table of contents, so the app is making one…'}
          </p>
          <button disabled={read.isPending} onClick={() => read.mutate(null)}>Do not wait, read the whole document</button>
        </section>
      )}
      {d.status === 'CHOOSING' && <section className="card" aria-label="Chapters"><h2>What should the app read?</h2>{picker}</section>}

      {reading && (
        <section className="card" aria-label="Progress">
          <p role="status" className={problem ? undefined : 'working'}>
            {problem ? `Paused: ${problem} It continues by itself.`
              : d.read < d.sections ? `Reading section ${d.read + 1} of ${d.sections}. ${
                minutesLeft ? `About ${minutesLeft} ${minutesLeft === 1 ? 'minute' : 'minutes'} left. ` : ''}You can leave this page.`
              : 'Choosing the main ideas…'}
          </p>
          <progress max={d.sections} value={d.read} aria-label="Sections read" />
        </section>
      )}
      {d.failed > 0 && (
        <p className="row">
          {d.failed} of {d.sections} sections could not be read, so ideas may be missing.
          <button disabled={retry.isPending} onClick={() => retry.mutate(undefined)}>Try them again</button>
        </p>
      )}

      {open > 0 && d.status !== 'CHOOSING' && (
        <details className="card">
          <summary>Read more chapters ({open} not read)</summary>
          {picker}
        </details>
      )}

      {d.status === 'DONE' && different.length === 0 && (
        <div className="empty">
          <h2>No principles found</h2>
          <p>{open > 0 ? 'These chapters' : 'This document'} may tell facts or a story, without general ideas. The app can also miss some.</p>
        </div>
      )}
      {main.length > 0 && <><h2>Main ideas</h2>{list(main)}</>}
      {others.length > 0 && (main.length > 0
        ? <details><summary>{others.length} more, in reading order</summary>{list(others)}</details>
        : <><h2>{reading ? 'Found so far' : 'Ideas'}</h2>{list(others)}</>)}

      <ErrorNote error={read.error ?? keep.error ?? retry.error ?? remove.error} />
      {keep.data && chosen.size === 0 && (
        <p role="status">{keep.data.count} sent to your <Link to="/inbox">Inbox</Link>.</p>
      )}
      {chosen.size > 0 && (
        <div className="card selection row">
          <button className="primary" disabled={keep.isPending} onClick={() => keep.mutate([...chosen])}>
            Send {chosen.size} to the inbox
          </button>
          <button className="quiet" onClick={() => setChosen(new Set())}>Clear</button>
        </div>
      )}
      <p>
        <button className="quiet" onClick={async () => {
          if (await ask({
            title: 'Remove this document?', text: 'Its text and its list of ideas go too. What you sent to the inbox is kept.',
            action: 'Remove', danger: true,
          })) remove.mutate(undefined)
        }}>Remove document</button>
      </p>
    </>
  )
}

const FROM = {
  FILE: null,
  HEADINGS: 'Made from the headings in the text.',
  MODEL: 'This document has no chapters of its own. The model on your PC divided it and chose these titles.',
}

function ChapterPicker({ chapters, contents, busy, onRead }: {
  chapters: DocumentChapter[]; contents: DocumentDetail['contents']; busy: boolean; onRead: (numbers: number[] | null) => void
}) {
  const [picked, setPicked] = useState<ReadonlySet<number>>(new Set())
  // Without those that are being read since they were picked.
  const chosen = chapters.filter((c) => c.status === 'OPEN' && picked.has(c.number)).map((c) => c.number)
  const untouched = chapters.every((c) => c.status === 'OPEN')
  const whole = untouched ? 'Read the whole document' : 'Read all the rest'
  if (chapters.length === 1) return <button className="primary" disabled={busy} onClick={() => onRead(null)}>{whole}</button>
  return (
    <>
      {contents && FROM[contents] && <p className="muted">{FROM[contents]}</p>}
      <ul className="chapters">
        {chapters.map((c) => (
          <li key={c.number}>
            <label>
              <input type="checkbox" checked={c.status !== 'OPEN' || picked.has(c.number)} disabled={c.status !== 'OPEN'} onChange={(e) => {
                const next = new Set(picked)
                if (e.target.checked) next.add(c.number)
                else next.delete(c.number)
                setPicked(next)
              }} />
              <span>
                {c.title}
                {(c.status !== 'OPEN' || c.place?.startsWith('PDF')) && (
                  <span className="muted"> · {c.status === 'DONE' ? 'read' : c.status === 'READING' ? 'being read' : c.place!.replace('PDF p.', 'PDF page')}</span>
                )}
              </span>
            </label>
          </li>
        ))}
      </ul>
      <div className="row">
        <button className="primary" disabled={busy || chosen.length === 0} onClick={() => onRead(chosen)}>
          {chosen.length === 0 ? 'Read chosen chapters' : `Read ${chosen.length} ${chosen.length === 1 ? 'chapter' : 'chapters'}`}
        </button>
        <button disabled={busy} onClick={() => onRead(null)}>{whole}</button>
      </div>
    </>
  )
}

/** Goes along to the inbox with every idea. Saved when a field is left. */
function About({ document: d }: { document: DocumentSummary }) {
  const [draft, setDraft] = useState({ title: d.title, author: d.author ?? '', type: d.type })
  const save = useChange((about: typeof draft) => api('PUT', `/documents/${d.id}`, about))
  function saveIfChanged(about: typeof draft) {
    if (about.title.trim() && (about.title !== d.title || about.author !== (d.author ?? '') || about.type !== d.type)) save.mutate(about)
  }
  return (
    <>
      <div className="row about" onBlur={() => saveIfChanged(draft)}>
        <label>Title
          <input value={draft.title} onChange={(e) => setDraft({ ...draft, title: e.target.value })} />
        </label>
        <label>Author
          <input value={draft.author} onChange={(e) => setDraft({ ...draft, author: e.target.value })} />
        </label>
        <label>Type
          <select value={draft.type} onChange={(e) => setDraft({ ...draft, type: e.target.value as SourceType })}>
            {Object.entries(SOURCE_LABELS).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select>
        </label>
      </div>
      <ErrorNote error={save.error} />
    </>
  )
}

function Idea({ documentId, idea: i, again, chosen, onChoose }: {
  documentId: number; idea: DocumentIdea; again: DocumentIdea[]; chosen: boolean; onChoose: (on: boolean) => void
}) {
  return (
    <li className="card idea">
      <input id={`idea-${i.id}`} type="checkbox" checked={chosen || i.kept} disabled={i.kept} onChange={(e) => onChoose(e.target.checked)} />
      <div>
        <h3><label htmlFor={`idea-${i.id}`}>{i.title}</label></h3>
        <p>{i.statement}</p>
        <Passage documentId={documentId} idea={i} />
        <ReportButton kind="DOCUMENT_IDEA" content={`${i.title}\n${i.statement}\n\n“${i.passage}”`} sends="this idea and its passage" />
        {i.kept && <p className="muted">Sent to the inbox</p>}
        {again.length > 0 && (
          <details className="muted">
            <summary>Said again {again.length === 1 ? 'once' : `${again.length} times`}</summary>
            {again.map((o) => <Passage key={o.id} documentId={documentId} idea={o} />)}
          </details>
        )}
      </div>
    </li>
  )
}

/** The document's own words and where they stand, to check the idea against. */
function Passage({ documentId, idea: i }: { documentId: number; idea: DocumentIdea }) {
  const [open, setOpen] = useState(false)
  const around = useQuery({
    queryKey: ['document', documentId, 'text', i.id],
    queryFn: () => get<{ before: string; after: string }>(`/documents/${documentId}/ideas/${i.id}/text`),
    enabled: open,
  })
  const place = i.locator?.replace(/^PDF p\. (\d+)$/, 'PDF page $1')
  return (
    <>
      <blockquote>{i.passage}</blockquote>
      {i.inText ? (
        <details className="reference" onToggle={(e) => setOpen(e.currentTarget.open)}>
          <summary>{place ? `${place} · see it in the text` : 'See it in the text'}</summary>
          {around.data
            ? <p className="around">{around.data.before}<mark>{i.passage}</mark>{around.data.after}</p>
            : around.error ? <ErrorNote error={around.error} /> : <p>Loading…</p>}
        </details>
      ) : place && <p className="muted">{place}</p>}
    </>
  )
}
