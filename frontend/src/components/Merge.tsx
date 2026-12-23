import { useState } from 'react'
import { useNavigate } from 'react-router'
import { api, useChange, type PrincipleDetail } from '../api/api'
import { ErrorNote } from './ErrorNote'
import { PrinciplePicker, type Picked } from './PrinciplePicker'

/** Joins this principle with another that says the same. The user picks the other one and which wording stays. */
export function Merge({ principle, onClose }: { principle: PrincipleDetail; onClose: () => void }) {
  const navigate = useNavigate()
  const [other, setOther] = useState<Picked | null>(null)
  const [staying, setStaying] = useState(principle.id)
  const merge = useChange(
    (going: number) => api('POST', `/principles/${staying}/merge`, { other: going }),
    () => { onClose(); navigate(`/principles/${staying}`, { replace: true }) },
  )
  const texts = [`${principle.title}. ${principle.statement}`, ...principle.expressions.slice(0, 4).map((e) => e.text)]

  return (
    <section className="card merge">
      <h2>Merge with the same idea</h2>
      {!other ? (
        <>
          <p>Which principle says the same as “{principle.title}”?</p>
          <PrinciplePicker texts={texts} except={principle.id} heading="Closest in meaning"
            onPick={(p) => { setOther(p); setStaying(principle.id) }} />
          <button className="quiet" onClick={onClose}>Cancel</button>
        </>
      ) : (
        <>
          <fieldset>
            <legend>Which title and explanation should stay?</legend>
            {[principle, other].map((p) => (
              <label key={p.id} className="choice">
                <input type="radio" name="staying" checked={staying === p.id} onChange={() => setStaying(p.id)} />
                {p.title}
              </label>
            ))}
          </fieldset>
          <p>
            All versions, tags and connections come together. The other title and explanation are kept as a version.
            The principle that stays keeps its own category and picture. This cannot be undone.
          </p>
          <ErrorNote error={merge.error} />
          <div className="row">
            <button className="primary" disabled={merge.isPending}
              onClick={() => merge.mutate(staying === principle.id ? other.id : principle.id)}>Merge the two</button>
            <button disabled={merge.isPending} onClick={() => setOther(null)}>Choose another</button>
            <button className="quiet" disabled={merge.isPending} onClick={onClose}>Cancel</button>
          </div>
        </>
      )}
    </section>
  )
}
