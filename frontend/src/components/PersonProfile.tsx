import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import Markdown from 'react-markdown'
import { api, get, useChange, type Candidate, type Profile } from '../api/api'
import { ask } from './ask'
import { ErrorNote } from './ErrorNote'
import { Listen } from './Listen'
import { ReportButton } from './ReportButton'

/** What Wikipedia says about a person, kept visibly apart from the user's own notes. */
export function PersonProfile({ personId, name }: { personId: number; name: string }) {
  const [choosing, setChoosing] = useState(false)
  const path = `/people/${personId}/profile`
  const profile = useQuery({
    queryKey: ['profile', personId],
    queryFn: () => get<Profile>(path),
    refetchInterval: (query) => (query.state.data?.status === 'RUNNING' ? 3000 : false),
  })
  const candidates = useQuery({
    queryKey: ['candidates', personId, name],
    queryFn: () => get<Candidate[]>(`${path}/candidates`),
    enabled: choosing,
  })
  const start = useChange((title: string) => api('POST', path, { title }), () => setChoosing(false))
  const remove = useChange(() => api('DELETE', path))

  const p = profile.data
  if (!p) return <ErrorNote error={profile.error} />
  const running = p.status === 'RUNNING'

  return (
    <section className="card profile">
      <h2>Who is this?</h2>
      {p.status === 'NONE' && !choosing && <p>Look {name} up on Wikipedia and check their quotes.</p>}
      {p.summary && (
        <div className="markdown">
          <Markdown
            disallowedElements={['img']}
            components={{ a: ({ href, children }) => <a href={href} target="_blank" rel="noreferrer">{children}</a> }}
          >{p.summary}</Markdown>
        </div>
      )}
      {running && (
        <p role="status" className="working">
          {p.summary ? 'Picking out the key points on your PC. ' : 'Reading about this person. '}
          This can take a few minutes, and you can leave this page.
        </p>
      )}
      {p.error && <p role="alert" className="error">{p.error}</p>}
      <ErrorNote error={start.error ?? remove.error} />

      {!running && choosing && (
        <>
          <p>Which one is {name}?</p>
          {candidates.isFetching && <p>Searching Wikipedia…</p>}
          <ErrorNote error={candidates.error} />
          {candidates.data?.length === 0 && <p>Wikipedia has nobody by this name.</p>}
          <ul className="list picks">
            {candidates.data?.map((c) => (
              <li key={c.title}>
                <button disabled={start.isPending} onClick={() => start.mutate(c.title)}>
                  <strong>{c.title}</strong>{c.description && <span className="muted"> · {c.description}</span>}
                </button>
              </li>
            ))}
          </ul>
          <div className="row">
            <a className="button" target="_blank" rel="noreferrer"
              href={`https://duckduckgo.com/?${new URLSearchParams({ q: `"${name}"` })}`}>Not listed: search the web</a>
            <button className="quiet" onClick={() => setChoosing(false)}>Cancel</button>
          </div>
        </>
      )}
      {!running && !choosing && (
        <div className="row">
          <button className={p.summary ? undefined : 'primary'} onClick={() => setChoosing(true)}>
            {p.summary ? 'Research again' : 'Research this person'}
          </button>
          {p.summary && <Listen of={`the profile of ${name}`} items={[`profile/${personId}`]} />}
          {p.summary?.includes('### Key points') && <ReportButton key={p.updatedAt} kind="KEY_POINTS" content={`${name}\n\n${p.summary}`} sends="this profile" />}
          {p.summary && (
            <button className="quiet" onClick={async () => {
              if (await ask({ title: 'Remove this profile?', text: 'Your own notes are kept.', action: 'Remove', danger: true })) {
                remove.mutate(undefined)
              }
            }}>Remove profile</button>
          )}
        </div>
      )}
    </section>
  )
}
