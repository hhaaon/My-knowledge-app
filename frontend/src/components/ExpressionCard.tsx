import type { ReactNode } from 'react'
import Markdown from 'react-markdown'
import { Link } from 'react-router'
import type { Expression } from '../api/api'
import { SOURCE_LABELS } from './forms'
import { Avatar } from './look'
import { useSpeech } from './speech'

/** One person's wording. On a person's own page the name is left out. */
export function ExpressionCard({ expression: e, hidePerson, children }: {
  expression: Expression
  hidePerson?: boolean
  children?: ReactNode
}) {
  const { now } = useSpeech()
  return (
    <article className={now === `expression/${e.id}` ? 'voice speaking' : 'voice'}>
      {!hidePerson && <Avatar name={e.person} />}
      <div>
        <div className="quote markdown"><Markdown>{e.text}</Markdown></div>
        <p className="muted">
          {!hidePerson && (e.personId ? <Link className="name" to={`/people/${e.personId}`}>{e.person}</Link> : 'No person')}
          {e.source && (
            <span>
              {SOURCE_LABELS[e.source.type]}{': '}
              {e.source.url
                ? <a href={e.source.url} target="_blank" rel="noreferrer">{e.source.title}</a>
                : e.source.title}
            </span>
          )}
          {e.locator && <span>{e.locator}</span>}
        </p>
        {e.comment && <p className="comment"><strong>My comment</strong> {e.comment}</p>}
        {children}
      </div>
    </article>
  )
}
