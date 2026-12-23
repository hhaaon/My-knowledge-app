import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import Markdown from 'react-markdown'
import { Link } from 'react-router'
import { get, type DailyQuote as Own, type WorldQuote } from '../api/api'
import { addToOutbox, sendOutbox } from '../api/outbox'
import { ErrorNote } from './ErrorNote'
import { Listen } from './Listen'

/** One quote a day from the library, or from Wikiquote if the user asks or has saved none yet. */
export function DailyQuote() {
  const [wantsWorld, setWantsWorld] = useState(false)
  const own = useQuery({ queryKey: ['daily'], queryFn: async () => (await get<Own | undefined>('/daily')) ?? null })
  const showWorld = wantsWorld || own.data === null
  const world = useQuery({ queryKey: ['daily', 'world'], queryFn: () => get<WorldQuote>('/daily/world'), enabled: showWorld })

  // The library below already says when the PC cannot be reached, and an empty library needs no second message.
  if (!own.data && !world.data) return null
  return (
    <section className="daily" aria-labelledby="daily-title">
      <div className="daily-top">
        <h2 id="daily-title">Quote of the day{showWorld && ', from Wikiquote'}</h2>
        <span>{today()}</span>
      </div>
      {showWorld ? (
        <>
          {world.isFetching && !world.data && <p role="status" className="working">Asking Wikiquote…</p>}
          {!world.data && <ErrorNote error={world.error} />}
          {world.data && <World quote={world.data} />}
        </>
      ) : own.data && (
        <>
          <blockquote className={`markdown ${size(own.data.text)}`}><Markdown disallowedElements={['img']}>{own.data.text}</Markdown></blockquote>
          <p>
            {own.data.personId && <Link className="name" to={`/people/${own.data.personId}`}>{own.data.person}</Link>}
            <span className="muted">From <Link to={`/principles/${own.data.principleId}`}>{own.data.principle}</Link></span>
          </p>
        </>
      )}
      <div className="row tools">
        {!showWorld && own.data && <Listen quiet of="the quote of the day" items={[`expression/${own.data.expressionId}`]} />}
        {own.data && (
          <button className="quiet" onClick={() => setWantsWorld(!wantsWorld)}>
            {showWorld ? 'Back to my library' : 'Discover a new one'}
          </button>
        )}
      </div>
    </section>
  )
}

const today = () => new Date().toLocaleDateString('en', { weekday: 'long', month: 'long', day: 'numeric' })

/** Short quotes are shown larger. */
const size = (text: string) => (text.length <= 140 ? 'short' : '')

function World({ quote: q }: { quote: WorldQuote }) {
  const client = useQueryClient()
  const [saved, setSaved] = useState(false)
  const [error, setError] = useState<Error | null>(null)

  async function save() {
    try {
      addToOutbox({ text: q.text, person: q.person, url: q.url }, q.clientId)
    } catch {
      return setError(new Error('This device could not store the quote.'))
    }
    setSaved(true)
    if (await sendOutbox()) void client.invalidateQueries({ queryKey: ['inbox'] })
  }

  return (
    <>
      <blockquote className={`pre ${size(q.text)}`}>{q.text}</blockquote>
      <p><a className="name" href={q.url} target="_blank" rel="noreferrer">{q.person}</a></p>
      {saved || q.saved
        ? <p role="status" className="muted">Saved. File it from the <Link to="/inbox">Inbox</Link> when you like.</p>
        : <button onClick={() => void save()}>Save to Inbox</button>}
      <ErrorNote error={error} />
    </>
  )
}
