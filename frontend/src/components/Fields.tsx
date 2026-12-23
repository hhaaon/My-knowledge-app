import { useQuery } from '@tanstack/react-query'
import { get, type NameCount, type Source, type SourceType } from '../api/api'
import { SOURCE_LABELS, type ExpressionDraft, type PrincipleDraft } from './forms'

export function PrincipleFields({ draft, onChange }: { draft: PrincipleDraft; onChange: (d: PrincipleDraft) => void }) {
  const categories = useQuery({ queryKey: ['categories'], queryFn: () => get<NameCount[]>('/categories') })
  return (
    <>
      <label>Principle
        <input required value={draft.title} onChange={(e) => onChange({ ...draft, title: e.target.value })} />
      </label>
      <label>In my words
        <textarea rows={3} value={draft.statement}
          onChange={(e) => onChange({ ...draft, statement: e.target.value })} />
      </label>
      <div className="row">
        <label>Category
          <input list="categories" value={draft.category}
            onChange={(e) => onChange({ ...draft, category: e.target.value })} />
        </label>
        <label>Tags, separated by commas
          <input value={draft.tags} onChange={(e) => onChange({ ...draft, tags: e.target.value })} />
        </label>
      </div>
      <datalist id="categories">{categories.data?.map((c) => <option key={c.id} value={c.name} />)}</datalist>
    </>
  )
}

export function ExpressionFields({ draft, onChange }: { draft: ExpressionDraft; onChange: (d: ExpressionDraft) => void }) {
  const people = useQuery({ queryKey: ['people'], queryFn: () => get<NameCount[]>('/people') })
  const sources = useQuery({ queryKey: ['sources'], queryFn: () => get<Source[]>('/sources') })

  function changeSourceTitle(title: string) {
    // Choosing a known source fills in the rest, so it is reused and not added a second time.
    const known = sources.data?.find((s) => s.title === title)
    onChange(known
      ? { ...draft, sourceTitle: title, sourceType: known.type, sourceUrl: known.url ?? '' }
      : { ...draft, sourceTitle: title })
  }

  return (
    <>
      <label>Their wording
        <textarea required rows={5} value={draft.text} onChange={(e) => onChange({ ...draft, text: e.target.value })} />
      </label>
      <div className="row">
        <label>Person
          <input list="people" value={draft.person} onChange={(e) => onChange({ ...draft, person: e.target.value })} />
        </label>
        <label>Source type
          <select value={draft.sourceType}
            onChange={(e) => onChange({ ...draft, sourceType: e.target.value as SourceType })}>
            {Object.entries(SOURCE_LABELS).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select>
        </label>
        <label>Source title
          <input list="sources" value={draft.sourceTitle} onChange={(e) => changeSourceTitle(e.target.value)} />
        </label>
      </div>
      <div className="row">
        <label>Source link
          <input type="url" value={draft.sourceUrl} onChange={(e) => onChange({ ...draft, sourceUrl: e.target.value })} />
        </label>
        <label>Page or time
          <input value={draft.locator} onChange={(e) => onChange({ ...draft, locator: e.target.value })} />
        </label>
      </div>
      <label>My comment
        <input value={draft.comment} onChange={(e) => onChange({ ...draft, comment: e.target.value })} />
      </label>
      <datalist id="people">{people.data?.map((p) => <option key={p.id} value={p.name} />)}</datalist>
      <datalist id="sources">{sources.data?.map((s) => <option key={`${s.type} ${s.title} ${s.url}`} value={s.title} />)}</datalist>
    </>
  )
}
