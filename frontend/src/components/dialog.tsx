import { useEffect, useRef, useState } from 'react'
import { setHost, type Pending } from './ask'

/** Placed once in the app; shows whatever ask() was called with. */
export function DialogHost() {
  const [question, setQuestion] = useState<Pending | null>(null)
  useEffect(() => {
    setHost(setQuestion)
    return () => setHost(null)
  }, [])
  return question && <Dialog key={question.id} question={question} onDone={() => setQuestion(null)} />
}

function Dialog({ question: q, onDone }: { question: Pending; onDone: () => void }) {
  const [value, setValue] = useState(q.value ?? 'yes')
  const dialog = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    if (!dialog.current!.open) dialog.current!.showModal()
  }, [])
  return (
    <dialog ref={dialog} aria-labelledby="dialog-title" onClose={(e) => {
      q.answer(e.currentTarget.returnValue === 'ok' ? value.trim() || (q.optional ? '' : null) : null)
      onDone()
    }}>
      <form method="dialog">
        <h2 id="dialog-title">{q.title}</h2>
        {q.text && <p>{q.text}</p>}
        {q.value !== undefined && (
          <input autoFocus required={!q.optional} aria-labelledby="dialog-title" value={value} onChange={(e) => setValue(e.target.value)} />
        )}
        <div className="row end">
          <button value="cancel" formNoValidate type="button" onClick={() => dialog.current!.close('cancel')}>Cancel</button>
          <button value="ok" className={q.danger ? 'danger' : 'primary'}>{q.action}</button>
        </div>
      </form>
    </dialog>
  )
}
