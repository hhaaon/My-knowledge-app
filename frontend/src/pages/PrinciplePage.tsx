import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import Markdown from 'react-markdown'
import { useNavigate, useParams } from 'react-router'
import { api, get, useChange, type Expression, type PrincipleDetail } from '../api/api'
import { ask } from '../components/ask'
import { Connections } from '../components/Connections'
import { WritingHelp } from '../components/WritingHelp'
import { useCategoryColor } from '../components/useCategoryColor'
import { Merge } from '../components/Merge'
import { ErrorNote } from '../components/ErrorNote'
import { ExpressionCard } from '../components/ExpressionCard'
import { ExpressionFields, PrincipleFields } from '../components/Fields'
import { Listen } from '../components/Listen'
import { PicturePanel } from '../components/Picture'
import { expressionDraft, expressionInput, principleDraft, principleInput } from '../components/forms'

export function PrinciplePage() {
  const { id } = useParams()
  const categoryColor = useCategoryColor()
  const navigate = useNavigate()
  const [editing, setEditing] = useState<'principle' | 'merge' | 'new' | number | null>(null)
  const principle = useQuery({ queryKey: ['principle', id], queryFn: () => get<PrincipleDetail>(`/principles/${id}`) })
  const remove = useChange(() => api('DELETE', `/principles/${id}`), () => navigate('/'))
  const removeExpression = useChange((expressionId: number) => api('DELETE', `/expressions/${expressionId}`))

  const p = principle.data
  if (!p) return principle.error ? <ErrorNote error={principle.error} /> : <p>Loading…</p>
  const close = () => setEditing(null)

  return (
    <>
      {editing === 'principle' ? <EditPrinciple principle={p} onClose={close} /> : (
        <section className="principle spine" style={categoryColor(p.category)}>
          <p className="category">{p.category ?? 'No category'}</p>
          <h1>{p.title}</h1>
          {p.statement && <div className="lede markdown"><Markdown>{p.statement}</Markdown></div>}
          {p.tags.length > 0 && <p className="muted tags">{p.tags.map((t) => <span key={t}>#{t}</span>)}</p>}
          <div className="row">
            <Listen of="this principle and everyone’s wording"
              items={[`principle/${p.id}`, ...p.expressions.map((e) => `expression/${e.id}` as const)]} />
            <button onClick={() => setEditing('principle')}>Edit</button>
            <button className="quiet" onClick={() => setEditing('merge')}>Merge</button>
            <button className="quiet" onClick={async () => {
              if (await ask({
                title: `Delete “${p.title}”?`,
                text: `Its ${p.expressions.length === 1 ? 'one version is' : `${p.expressions.length} versions are`} deleted too, and so are people with no other quotes. This cannot be undone.`,
                action: 'Delete',
                danger: true,
              })) remove.mutate(undefined)
            }}>Delete</button>
          </div>
        </section>
      )}
      <ErrorNote error={remove.error ?? removeExpression.error} />
      {editing === 'merge' && <Merge key={`merge-${p.id}`} principle={p} onClose={close} />}
      {editing !== 'principle' && <PicturePanel key={p.id} id={p.id} title={p.title} />}

      <h2>How people put it ({p.expressions.length})</h2>
      {p.expressions.map((e) => editing === e.id
        ? <EditExpression key={e.id} principleId={p.id} expression={e} onClose={close} />
        : (
          <ExpressionCard key={e.id} expression={e}>
            <div className="row tools">
              <Listen quiet of={`the version by ${e.person ?? 'an unnamed person'}`} items={[`expression/${e.id}`]} />
              <button className="quiet" onClick={() => setEditing(e.id)}>Edit</button>
              <button className="quiet" onClick={async () => {
                if (await ask({
                  title: 'Delete this version?',
                  text: e.person ? `If ${e.person} has no other quotes, their page is removed too. This cannot be undone.` : 'This cannot be undone.',
                  action: 'Delete',
                  danger: true,
                })) {
                  removeExpression.mutate(e.id)
                }
              }}>Delete</button>
            </div>
          </ExpressionCard>
        ))}
      {editing === 'new'
        ? <EditExpression principleId={p.id} onClose={close} />
        : <button onClick={() => setEditing('new')}>Add a version</button>}

      <Connections key={p.id} principle={p} />
    </>
  )
}

function EditPrinciple({ principle, onClose }: { principle: PrincipleDetail; onClose: () => void }) {
  const [draft, setDraft] = useState(principleDraft(principle))
  const save = useChange(() => api('PUT', `/principles/${principle.id}`, principleInput(draft)), onClose)
  return (
    <form className="card" onSubmit={(e) => { e.preventDefault(); save.mutate(undefined) }}>
      <WritingHelp draft={draft} onChange={setDraft}
        text={principle.expressions.map((e) => e.text).join('\n\n') || draft.statement} />
      <PrincipleFields draft={draft} onChange={setDraft} />
      <ErrorNote error={save.error} />
      <FormButtons busy={save.isPending} onCancel={onClose} />
    </form>
  )
}

function EditExpression({ principleId, expression, onClose }: {
  principleId: number
  expression?: Expression
  onClose: () => void
}) {
  const [draft, setDraft] = useState(expressionDraft(expression))
  const save = useChange(
    () => expression
      ? api('PUT', `/expressions/${expression.id}`, expressionInput(draft))
      : api('POST', `/principles/${principleId}/expressions`, expressionInput(draft)),
    onClose,
  )
  return (
    <form className="card" onSubmit={(e) => { e.preventDefault(); save.mutate(undefined) }}>
      <ExpressionFields draft={draft} onChange={setDraft} />
      <ErrorNote error={save.error} />
      <FormButtons busy={save.isPending} onCancel={onClose} />
    </form>
  )
}

function FormButtons({ busy, onCancel }: { busy: boolean; onCancel: () => void }) {
  return (
    <div className="row">
      <button className="primary" disabled={busy}>Save</button>
      <button type="button" className="quiet" onClick={onCancel}>Cancel</button>
    </div>
  )
}
