import { useQueryClient } from '@tanstack/react-query'
import { useCallback, useEffect, useState } from 'react'
import { addToOutbox, removeFromOutbox, sendOutbox, useOutbox } from '../api/outbox'

const EMPTY = { text: '', url: '', person: '' }

export function Capture() {
  const [draft, setDraft] = useState(EMPTY)
  const [note, setNote] = useState('')
  const [error, setError] = useState('')
  const client = useQueryClient()
  const pending = useOutbox()
  const waiting = pending.filter((i) => !i.rejected).length

  const send = useCallback(async () => {
    if (await sendOutbox()) {
      setNote('Saved to Inbox')
      void client.invalidateQueries({ queryKey: ['inbox'] })
    }
  }, [client])

  // Send what is waiting when the app opens, comes back to the front, or gets a connection.
  useEffect(() => {
    const resume = () => { if (document.visibilityState === 'visible') void send() }
    resume()
    document.addEventListener('visibilitychange', resume)
    window.addEventListener('online', resume)
    return () => {
      document.removeEventListener('visibilitychange', resume)
      window.removeEventListener('online', resume)
    }
  }, [send])

  useEffect(() => {
    if (!waiting) return
    const timer = setInterval(() => { if (document.visibilityState === 'visible') void send() }, 30_000)
    return () => clearInterval(timer)
  }, [waiting, send])

  function change(patch: Partial<typeof EMPTY>) {
    setNote('')
    setDraft({ ...draft, ...patch })
  }

  function save() {
    try {
      addToOutbox(draft)
    } catch {
      setError('This device could not store the text. Copy it somewhere safe.')
      return
    }
    setError('')
    setNote('')
    setDraft(EMPTY)
    void send()
  }

  const canSave = draft.text.trim() !== '' || draft.url.trim() !== ''
  return (
    <form className="capture" onSubmit={(e) => { e.preventDefault(); if (canSave) save() }}>
      <textarea
        aria-label="Capture an idea"
        placeholder="Capture an idea…"
        rows={2}
        value={draft.text}
        onChange={(e) => change({ text: e.target.value })}
        onKeyDown={(e) => {
          if (e.key === 'Enter' && (e.ctrlKey || e.metaKey)) e.currentTarget.form?.requestSubmit()
        }}
      />
      <div className="row">
        <input type="url" aria-label="Link" placeholder="Link (optional)" value={draft.url}
          onChange={(e) => change({ url: e.target.value })} />
        <input aria-label="Person" placeholder="Person (optional)" list="people" value={draft.person}
          onChange={(e) => change({ person: e.target.value })} />
        <button className="primary" disabled={!canSave} title="Ctrl+Enter">Save</button>
        {note && !waiting && <span role="status">{note}</span>}
      </div>
      {error && <p role="alert" className="error">{error}</p>}
      {waiting > 0 && (
        <div className="pending" role="status">
          {waiting} {waiting === 1 ? 'idea' : 'ideas'} kept on this device until your PC can be reached.{' '}
          <button type="button" onClick={() => void send()}>Send now</button>
        </div>
      )}
      {pending.filter((i) => i.rejected).map((i) => (
        <div key={i.clientId} className="pending">
          <p className="error">Not saved: {i.rejected}</p>
          <p className="clamp">{i.text || i.url}</p>
          <button type="button" disabled={canSave} onClick={() => {
            setDraft({ text: i.text, url: i.url, person: i.person })
            removeFromOutbox(i.clientId)
          }}>Correct it</button>
        </div>
      ))}
    </form>
  )
}
