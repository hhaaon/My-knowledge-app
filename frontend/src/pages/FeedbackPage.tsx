import { useState } from 'react'
import { useLocation } from 'react-router'
import { account } from '../api/account'
import { api, useChange } from '../api/api'
import { ErrorNote } from '../components/ErrorNote'

const KINDS = {
  PROBLEM: { label: 'A problem', question: 'What happened?', hint: 'What did you do, what did you expect, and what happened instead?' },
  SUGGESTION: { label: 'A suggestion', question: 'What would make the app better?', hint: 'What would you like to do, and what is in the way today?' },
}

/** Errors in the app and ideas for it. They go to the owner's account page, like reports about AI results. */
export function FeedbackPage() {
  /** The page they came from, if they used a link in the app. */
  const from = (useLocation().state as { from?: string } | null)?.from
  const [kind, setKind] = useState<keyof typeof KINDS>('PROBLEM')
  const [text, setText] = useState('')
  const details = kind === 'PROBLEM' ? [from && `Page: ${from}`, `Browser: ${navigator.userAgent}`].filter(Boolean).join('\n') : ''
  const send = useChange(() => api('POST', '/reports', { kind, content: details, comment: text }), () => setText(''))

  return (
    <>
      <div className="heading"><h1>Feedback</h1></div>
      {send.isSuccess ? (
        <div className="empty" role="status">
          <h2>Thank you</h2>
          <p>{account()?.owner ? 'It is on your account page.' : 'The owner of the PC can read it now.'}</p>
          <button type="button" onClick={() => send.reset()}>Send something else</button>
        </div>
      ) : (
        <form className="card" onSubmit={(e) => { e.preventDefault(); send.mutate(undefined) }}>
          <div className="chips" role="group" aria-label="Kind of feedback">
            {(Object.keys(KINDS) as (keyof typeof KINDS)[]).map((k) => (
              <button key={k} type="button" className="chip" aria-pressed={k === kind} onClick={() => setKind(k)}>{KINDS[k].label}</button>
            ))}
          </div>
          <label>{KINDS[kind].question}
            <textarea required rows={6} maxLength={5000} placeholder={KINDS[kind].hint} value={text} onChange={(e) => setText(e.target.value)} />
          </label>
          <p className="muted">
            {account()?.owner ? 'It is kept on your account page.' : 'The owner of the PC reads it and sees your name.'}
            {kind === 'PROBLEM' && ` Sent along: ${from ? 'which page you came from and ' : ''}which browser you use. Nothing from your library is sent.`}
          </p>
          <ErrorNote error={send.error} />
          <button className="primary" disabled={!text.trim() || send.isPending}>Send</button>
        </form>
      )}
    </>
  )
}
