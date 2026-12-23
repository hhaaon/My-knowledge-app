import { useQuery } from '@tanstack/react-query'
import { useRef } from 'react'
import { Link, useNavigate } from 'react-router'
import { api, get, useChange, type DocumentSummary } from '../api/api'
import { ErrorNote } from '../components/ErrorNote'

const TEN_MINUTES = 600_000

export function DocumentsPage() {
  const navigate = useNavigate()
  const picker = useRef<HTMLInputElement>(null)
  const documents = useQuery({
    queryKey: ['documents'],
    queryFn: () => get<DocumentSummary[]>('/documents'),
    refetchInterval: (query) => (query.state.data?.some((d) => d.status === 'READING' || d.status === 'PREPARING') ? 5000 : false),
  })
  const add = useChange(
    (file: File) => api<{ id: number }>('POST', `/documents?${new URLSearchParams({ name: file.name })}`, file, TEN_MINUTES),
    ({ id }) => navigate(`/documents/${id}`),
  )
  return (
    <>
      <div className="heading">
        <h1>Documents</h1>
        <button className="primary" disabled={add.isPending} onClick={() => picker.current!.click()}>Choose a file</button>
      </div>
      <p>
        Choose chapters or the whole file, and the app lists the principles in it, each with the passage it comes from. You
        choose which ones go to your <Link to="/inbox">Inbox</Link>. Everything stays on your PC.
      </p>
      <p className="muted">PDF, EPUB, Word, text or Markdown. Scanned pages and Kindle files cannot be read.</p>
      <input ref={picker} type="file" hidden accept=".pdf,.epub,.docx,.txt,.md,.markdown" onChange={(e) => {
        const file = e.target.files?.[0]
        // Emptied, or choosing the same file again would do nothing.
        e.target.value = ''
        if (file) add.mutate(file)
      }} />
      {add.isPending && <p role="status" className="working">Opening {add.variables.name}…</p>}
      <ErrorNote error={add.error ?? documents.error} />
      <ul className="list">
        {documents.data?.map((d) => (
          <li key={d.id} className="card">
            <h3><Link className="cover" to={`/documents/${d.id}`}>{d.title}</Link></h3>
            <p className="muted">
              {[
                d.author,
                d.status === 'PREPARING' && 'Making a table of contents',
                d.status === 'CHOOSING' && 'Waiting for you to choose chapters',
                d.status === 'READING' && `Reading, ${Math.floor((d.read / d.sections) * 100)}%`,
                (d.status === 'READING' || d.status === 'DONE') && `${d.ideas} ${d.ideas === 1 ? 'idea' : 'ideas'}`,
                d.kept > 0 && `${d.kept} sent to the inbox`,
              ].filter(Boolean).join(' · ')}
            </p>
          </li>
        ))}
      </ul>
    </>
  )
}
