import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { api, get, useChange, type InboxItem, type NameCount, type PrincipleDetail, type PrincipleSummary } from '../api/api'
import { ask } from '../components/ask'
import { useCategoryColor } from '../components/useCategoryColor'
import { DailyQuote } from '../components/DailyQuote'
import { ErrorNote } from '../components/ErrorNote'
import { PrincipleFields } from '../components/Fields'
import { ClosestPrinciples, type Picked } from '../components/PrinciplePicker'
import { WritingHelp } from '../components/WritingHelp'
import { expressionDraft, expressionInput, principleDraft, principleInput } from '../components/forms'
import { Avatar } from '../components/look'
import { AccountLink } from '../components/AccountLink'
import { FeedbackLink } from '../components/FeedbackLink'
import { MusicButton } from '../components/Music'
import { PictureCover } from '../components/Picture'

export function LibraryPage() {
  const [params, setParams] = useSearchParams()
  const categoryColor = useCategoryColor()
  const q = params.get('q') ?? ''
  const tag = params.get('tag') ?? ''
  const categoryId = Number(params.get('category')) || 0
  const query = new URLSearchParams({ q, tag, categoryId: String(categoryId) }).toString()

  const principles = useQuery({
    queryKey: ['principles', query],
    queryFn: () => get<PrincipleSummary[]>(`/principles?${query}`),
    placeholderData: keepPreviousData,
  })
  const categories = useQuery({ queryKey: ['categories'], queryFn: () => get<NameCount[]>('/categories') })
  const tags = useQuery({ queryKey: ['tags'], queryFn: () => get<NameCount[]>('/tags') })
  const [adding, setAdding] = useState(false)
  const category = categories.data?.find((c) => c.id === categoryId)

  const rename = useChange((name: string) => api('PUT', `/categories/${categoryId}`, { name }))
  const remove = useChange(() => api('DELETE', `/categories/${categoryId}`), () => filter('category', ''))

  function filter(name: string, value: string) {
    setParams((old) => {
      if (value) old.set(name, value)
      else old.delete(name)
      return old
    }, { replace: name === 'q' })
  }

  const chip = (label: string, active: boolean, onClick: () => void, count?: number) => (
    <button key={label} className="chip" aria-pressed={active} onClick={onClick}
      style={count === undefined ? undefined : categoryColor(label)}>
      {count !== undefined && <span className="dot" />}{label}{count !== undefined && <span className="count">{count}</span>}
    </button>
  )

  return (
    <>
      <div className="heading">
        <h1>Library</h1>
        <MusicButton phone /><AccountLink phone />
        <button aria-expanded={adding} aria-label={adding ? 'Close' : 'New principle'} onClick={() => setAdding(!adding)}>{adding ? 'Close' : <>New<span className="wide"> principle</span></>}</button>
      </div>
      {adding && <NewPrinciple />}
      {!adding && !q && !tag && !categoryId && <DailyQuote />}
      <input type="search" aria-label="Search the library" placeholder="Search principles and their wordings"
        value={q} onChange={(e) => filter('q', e.target.value)} />
      <div className="chips" role="group" aria-label="Categories">
        {chip('All', !categoryId, () => filter('category', ''))}
        {categories.data?.map((c) =>
          chip(c.name, c.id === categoryId, () => filter('category', String(c.id)), c.principleCount))}
      </div>
      {!!tags.data?.some((t) => t.principleCount) && (
        <div className="chips" role="group" aria-label="Tags">
          {tags.data.filter((t) => t.principleCount || t.name === tag).map((t) =>
            chip(`#${t.name}`, t.name === tag, () => filter('tag', t.name === tag ? '' : t.name)))}
        </div>
      )}
      {category && (
        <div className="row">
          <button className="quiet" onClick={async () => {
            const name = await ask({ title: 'Rename category', action: 'Rename', value: category.name })
            if (name) rename.mutate(name)
          }}>Rename {category.name}</button>
          <button className="quiet" onClick={async () => {
            if (await ask({
              title: `Delete the category ${category.name}?`,
              text: 'Its principles are kept without a category.',
              action: 'Delete',
              danger: true,
            })) remove.mutate(undefined)
          }}>Delete category</button>
        </div>
      )}
      <ErrorNote error={principles.error ?? categories.error ?? rename.error ?? remove.error} />
      {principles.data?.length === 0 && (
        <div className="empty">
          {q || tag || categoryId ? (
            <>
              <h2>Nothing matches</h2>
              <p>Try fewer words, or look in all categories.</p>
              <button onClick={() => setParams({})}>Show everything</button>
            </>
          ) : (
            <>
              <h2>Your library starts with one idea</h2>
              <p>Capture something you heard or read, then file it from the Inbox. Every idea is kept once, with everyone who said it.</p>
              <Link className="button primary" to="/inbox">Go to the Inbox</Link>
            </>
          )}
        </div>
      )}
      <ul className="grid">
        {principles.data?.map((p) => (
          <li key={p.id} className="card spine" style={categoryColor(p.category)}>
            <PictureCover id={p.id} />
            <p className="category">{p.category ?? 'No category'}</p>
            <h2><Link className="cover" to={`/principles/${p.id}`}>{p.title}</Link></h2>
            {p.statement && <p className="clamp">{p.statement}</p>}
            <div className="voices">
              {p.people.length > 0 && (
                <span className="avatars">{p.people.slice(0, 4).map((name) => <Avatar key={name} name={name} />)}</span>
              )}
              <span className="muted">{p.expressionCount} {p.expressionCount === 1 ? 'version' : 'versions'}</span>
            </div>
          </li>
        ))}
      </ul>
      <FeedbackLink phone />
    </>
  )
}

function NewPrinciple() {
  const [draft, setDraft] = useState(principleDraft())
  const [quote, setQuote] = useState('')
  const [person, setPerson] = useState('')
  /** One they already have, which gets this wording instead. */
  const [existing, setExisting] = useState<Picked | null>(null)
  const [clientId] = useState(() => crypto.randomUUID())
  const navigate = useNavigate()
  const own = [draft.title, draft.statement].map((t) => t.trim()).filter(Boolean).join('\n\n')
  const create = useChange(async () => {
    const wording = quote.trim() || (existing ? own : '')
    if (!wording) return (await api<PrincipleDetail>('POST', '/principles', principleInput(draft))).id
    // Through the Inbox: principle and quote are then saved together, and if that fails the quote is not lost.
    const item = await api<InboxItem>('POST', '/inbox', { text: wording, person, clientId })
    const filed = await api<{ principleId: number }>('POST', `/inbox/${item.id}/file`, {
      ...(existing ? { principleId: existing.id } : { newPrinciple: principleInput(draft) }),
      expression: expressionInput(expressionDraft({ text: wording, person })),
      markDone: true,
    })
    return filed.principleId
  }, (id) => navigate(`/principles/${id}`))
  return (
    <form className="card" onSubmit={(e) => { e.preventDefault(); create.mutate(undefined) }}>
      <label>Quote or note it comes from (optional)
        <textarea rows={3} value={quote} onChange={(e) => setQuote(e.target.value)} />
      </label>
      {quote.trim() && (
        <label>Who said it (optional)
          <input value={person} onChange={(e) => setPerson(e.target.value)} />
        </label>
      )}
      {existing ? (
        <>
          <p>{quote.trim() ? 'The quote' : 'Your wording'} is added as another version of:</p>
          <p className="chosen">{existing.title}</p>
        </>
      ) : (
        <>
          <WritingHelp text={quote} draft={draft} onChange={setDraft} />
          <PrincipleFields draft={draft} onChange={setDraft} />
          <ClosestPrinciples texts={[quote, own]} heading="Do you already have it?" onPick={setExisting} />
        </>
      )}
      <ErrorNote error={create.error} />
      <div className="row">
        <button className="primary" disabled={create.isPending}>{existing ? 'Add to this principle' : 'Create principle'}</button>
        {existing && <button type="button" className="quiet" onClick={() => setExisting(null)}>It is a new principle</button>}
      </div>
    </form>
  )
}
