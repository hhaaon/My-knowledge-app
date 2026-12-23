import { useEffect, useId } from 'react'
import { read, stop, useSpeech, type Speech } from './speech'

/** Reads the given texts aloud, one after another, and becomes a stop button meanwhile. */
export function Listen({ items, of, quiet }: { items: Speech[]; of: string; quiet?: boolean }) {
  const id = useId()
  const { owner, now, loading, note } = useSpeech()
  const mine = owner === id
  const reading = mine && now !== null
  // Leaving the page takes the stop button away, so the voice stops too.
  useEffect(() => () => { if (mine) stop() }, [mine])
  return (
    <>
      <button type="button" className={quiet ? 'quiet listen' : 'listen'}
        aria-label={reading ? 'Stop reading' : `Listen to ${of}`}
        onClick={() => (reading ? stop() : read(id, items))}>
        <svg className="icon" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor"
          strokeWidth="1.7" strokeLinejoin="round" strokeLinecap="round">
          <path d={reading ? 'M7 7h10v10H7z' : 'M4 9.5h3.5L12 5.5v13L7.5 14.5H4zM15.5 9a4 4 0 0 1 0 6M18 6.5a8 8 0 0 1 0 11'} />
        </svg>
        {reading ? (loading ? 'Preparing…' : 'Stop') : 'Listen'}
      </button>
      {mine && note && <span role="status" className="muted">{note}</span>}
    </>
  )
}
