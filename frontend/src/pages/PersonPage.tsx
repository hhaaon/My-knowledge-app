import { useQuery } from '@tanstack/react-query'
import { Link, useParams } from 'react-router'
import { api, get, useChange, type PersonDetail } from '../api/api'
import { ask } from '../components/ask'
import { useCategoryColor } from '../components/useCategoryColor'
import { ErrorNote } from '../components/ErrorNote'
import { ExpressionCard } from '../components/ExpressionCard'
import { Listen } from '../components/Listen'
import { Avatar } from '../components/look'
import { PersonProfile } from '../components/PersonProfile'

export function PersonPage() {
  const { id } = useParams()
  const categoryColor = useCategoryColor()
  const person = useQuery({ queryKey: ['person', id], queryFn: () => get<PersonDetail>(`/people/${id}`) })
  const rename = useChange((name: string) => api('PUT', `/people/${id}`, { name }))
  const p = person.data
  if (!p) return person.error ? <ErrorNote error={person.error} /> : <p>Loading…</p>
  return (
    <>
      <div className="heading person-heading">
        <Avatar name={p.name} large />
        <h1>{p.name}</h1>
        <button className="quiet" onClick={async () => {
          const name = await ask({ title: 'Rename person', action: 'Rename', value: p.name })
          if (name) rename.mutate(name)
        }}>Rename</button>
      </div>
      <ErrorNote error={rename.error} />
      <PersonProfile key={p.id} personId={p.id} name={p.name} />
      <h2>In their words</h2>
      {p.principles.length === 0 && <p>No principles are linked to this person.</p>}
      {p.principles.map((principle) => (
        <section key={principle.id} className="card spine" style={categoryColor(principle.category)}>
          <p className="category">{principle.category ?? 'No category'}</p>
          <h3><Link to={`/principles/${principle.id}`}>{principle.title}</Link></h3>
          {principle.expressions.map((e) => (
            <ExpressionCard key={e.id} expression={e} hidePerson>
              <div className="row tools"><Listen quiet of={`“${principle.title}”`} items={[`expression/${e.id}`]} /></div>
            </ExpressionCard>
          ))}
        </section>
      ))}
    </>
  )
}
