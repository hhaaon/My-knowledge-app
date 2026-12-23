import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router'
import { get, type NameCount } from '../api/api'
import { ErrorNote } from '../components/ErrorNote'
import { Avatar } from '../components/look'

export function PeoplePage() {
  const people = useQuery({ queryKey: ['people'], queryFn: () => get<NameCount[]>('/people') })
  return (
    <>
      <h1>People</h1>
      <ErrorNote error={people.error} />
      {people.data?.length === 0 && (
        <div className="empty">
          <h2>Nobody here yet</h2>
          <p>People appear when you name who said something while filing an idea.</p>
          <Link className="button primary" to="/inbox">Go to the Inbox</Link>
        </div>
      )}
      <ul className="grid people">
        {people.data?.map((p) => (
          <li key={p.id} className="card person">
            <Avatar name={p.name} />
            <div>
              <Link className="cover" to={`/people/${p.id}`}>{p.name}</Link>
              <p className="muted">{p.principleCount} {p.principleCount === 1 ? 'principle' : 'principles'}</p>
            </div>
          </li>
        ))}
      </ul>
    </>
  )
}
