import { useMutation, useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { api, get, type NameCount, type Suggestion } from '../api/api'
import { ErrorNote } from './ErrorNote'
import type { PrincipleDraft } from './forms'
import { ReportButton } from './ReportButton'

/** Turns a quote or note into wordings for a principle, with a category and tags. Choosing one only fills in the form. */
export function WritingHelp({ text, draft, onChange }: {
  text: string
  draft: PrincipleDraft
  onChange: (d: PrincipleDraft) => void
}) {
  /** What the form held before the first choice, and what the latest choice put in. */
  const [own, setOwn] = useState<PrincipleDraft | null>(null)
  const [given, setGiven] = useState<PrincipleDraft | null>(null)
  const categories = useQuery({ queryKey: ['categories'], queryFn: () => get<NameCount[]>('/categories') })
  // The first answer after a while is slow, because the PC has to load the model.
  const help = useMutation({
    mutationFn: (varied: boolean) => api<Suggestion[]>('POST', '/suggestions', { text, varied }, 120_000),
  })
  // From a bare link or a word or two, the model only makes things up.
  const hasText = text.replace(/https?:\/\/\S+/g, ' ').trim().split(/\s+/).length >= 3

  function choose(s: Suggestion) {
    if (!own) setOwn(draft)
    const tags = s.tags.join(', ')
    // A category or tags the user entered stay; those from an earlier choice are replaced.
    const free = (field: 'category' | 'tags') => !draft[field].trim() || draft[field] === given?.[field]
    onChange({
      title: s.title,
      statement: s.statement,
      category: free('category') ? s.category : draft.category,
      tags: free('tags') ? tags : draft.tags,
    })
    setGiven({ title: s.title, statement: s.statement, category: s.category, tags })
  }

  function goBack(before: PrincipleDraft) {
    onChange({
      title: before.title,
      statement: before.statement,
      category: draft.category === given?.category ? before.category : draft.category,
      tags: draft.tags === given?.tags ? before.tags : draft.tags,
    })
    setOwn(null)
    setGiven(null)
  }

  const isNew = (category: string) => !categories.data?.some((c) => c.name.toLowerCase() === category.toLowerCase())

  return (
    <div className="help">
      {!help.data && (
        <div className="row">
          <button type="button" disabled={!hasText || help.isPending} onClick={() => help.mutate(false)}>Help me write it</button>
          {!help.isPending && (
            <span className="muted">
              {hasText ? 'Get a wording, a category and tags from the quote.' : 'First write down the quote or idea, in a sentence.'}
            </span>
          )}
        </div>
      )}
      {help.isPending && <p role="status" className="working">Thinking on your PC. This usually takes a few seconds.</p>}
      <ErrorNote error={help.error} />
      {help.data && !help.isPending && (
        <>
          <p>{help.data.length ? 'Choose one, then change it until it sounds like you.' : 'Nothing useful came out. Try again, or write it yourself.'}</p>
          <ul className="list suggestions">
            {help.data.map((s) => (
              <li key={s.title}>
                <button type="button" aria-pressed={draft.title === s.title && draft.statement === s.statement}
                  onClick={() => choose(s)}>
                  <strong>{s.title}</strong>
                  <span>{s.statement}</span>
                  {(s.category || s.tags.length > 0) && (
                    <span className="muted tags">
                      {s.category && <span>{s.category}{isNew(s.category) && ' (new category)'}</span>}
                      {s.tags.map((t) => <span key={t}>#{t}</span>)}
                    </span>
                  )}
                </button>
              </li>
            ))}
          </ul>
          <div className="row">
            <button type="button" className="quiet" disabled={!hasText} onClick={() => help.mutate(true)}>Suggest others</button>
            {own && Object.values(own).some((v) => v.trim()) && (
              <button type="button" className="quiet" onClick={() => goBack(own)}>Back to my words</button>
            )}
            {help.data.length > 0 && (
              <ReportButton key={help.submittedAt} kind="WORDING" sends="the quote and these suggestions"
                content={[text, ...help.data.map((s) => `${s.title}\n${s.statement}\n${[s.category, ...s.tags].filter(Boolean).join(', ')}`)].join('\n\n')} />
            )}
          </div>
          <p className="muted">
            Written by a small AI model on your PC. It can miss the point, so compare it with the quote. A category or tags you entered yourself are kept.
          </p>
        </>
      )}
    </div>
  )
}
