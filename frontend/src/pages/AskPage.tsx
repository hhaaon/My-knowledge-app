import { useEffect, useRef, useState, type FormEvent } from 'react'
import Markdown from 'react-markdown'
import { Link } from 'react-router'
import { ReportButton } from '../components/ReportButton'
import { ask, clear, stop, useConversation, type Note, type Turn } from '../components/adviser'

const EXAMPLES = [
  'I keep starting projects and giving up. What should I do?',
  'How can I give better advice to a friend?',
  'Which of my principles are about money?',
]
const INTERNET = 'ask-internet'

export function AskPage() {
  const turns = useConversation()
  const [question, setQuestion] = useState('')
  const [internet, setInternet] = useState(() => localStorage.getItem(INTERNET) !== 'off')
  const last = useRef<HTMLElement>(null)
  const working = turns.some((t) => t.status)
  const count = turns.length
  const shown = useRef(count)
  useEffect(() => {
    if (count > shown.current) last.current?.scrollIntoView({ block: 'start' })
    shown.current = count
  }, [count])

  const send = (text: string) => {
    if (!text.trim() || working) return
    setQuestion('')
    void ask(text.trim(), internet)
  }
  const submit = (e: FormEvent) => { e.preventDefault(); send(question) }

  return (
    <>
      <div className="heading">
        <h1>Ask</h1>
        {count > 0 && <button type="button" onClick={clear}>New conversation</button>}
      </div>
      {count === 0 && <p className="muted">Get advice based on what you have saved. Questions and answers are not stored.</p>}

      {turns.map((t, i) => <Answer key={t.id} turn={t} ref={i === count - 1 ? last : undefined} />)}

      <form className="ask-form" onSubmit={submit}>
        <textarea aria-label="Your question" placeholder={count ? 'Ask a follow-up question…' : 'What is on your mind?'}
          maxLength={2000} value={question} onChange={(e) => setQuestion(e.target.value)}
          onKeyDown={(e) => {
            // On a phone the Enter key is the only way to start a new line.
            if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing && matchMedia('(pointer: fine)').matches) {
              e.preventDefault()
              send(question)
            }
          }} />
        <div className="row">
          <label className="check">
            <input type="checkbox" checked={internet} onChange={(e) => {
              setInternet(e.target.checked)
              localStorage.setItem(INTERNET, e.target.checked ? 'on' : 'off')
            }} />
            Look up facts on the internet
          </label>
          {working ? <button type="button" onClick={stop}>Stop</button>
            : <button className="primary" disabled={!question.trim()}>Ask</button>}
        </div>
      </form>

      {count === 0 && (
        <div className="examples">
          <h2>For example</h2>
          {EXAMPLES.map((e) => <button key={e} type="button" onClick={() => send(e)}>{e}</button>)}
        </div>
      )}
    </>
  )
}

/** The numbers in "[2]" or "[1, 3]" that belong to a note. */
const numbers = (text: string, notes: Note[]) =>
  (text.match(/\d+/g) ?? []).map(Number).filter((n) => notes.some((note) => note.number === n))

function Answer({ turn: t, ref }: { turn: Turn; ref?: React.Ref<HTMLElement> }) {
  /** In the order they appear, so the reader sees 1, 2, 3 instead of the numbers the model was given. */
  const used: number[] = []
  const linked = t.answer.replace(/\s?\[\d+(?:\s*,\s*\d+)*\](?!\()/g, (found) => {
    const valid = numbers(found, t.notes)
    return valid.map((n) => {
      if (!used.includes(n)) used.push(n)
      return ` [${used.indexOf(n) + 1}](#note-${t.id}-${used.indexOf(n) + 1})`
    }).join('')
  })
  const cited = used.map((n, i) => ({ ...t.notes.find((note) => note.number === n)!, number: i + 1 }))
  const ideas = cited.filter((n) => n.principleId)
  const pages = cited.filter((n) => n.url)
  return (
    <section className="turn" ref={ref}>
      <h2>{t.question}</h2>
      {t.answer && (
        <div className="answer markdown">
          <Markdown disallowedElements={['img']} components={{
            // Anything else would be an address the model made up.
            a: ({ href, children }) => href?.startsWith('#note-')
              ? <a className="cite" href={href} aria-label={`Source ${String(children)}`} onClick={(e) => {
                e.preventDefault()
                document.getElementById(href.slice(1))?.scrollIntoView({ block: 'center' })
              }}>{children}</a>
              : <>{children}</>,
          }}>{linked}</Markdown>
        </div>
      )}
      <div role="status">{t.status && <p className="muted working">{t.status}</p>}</div>
      {t.error && <p role="alert" className="error">{t.error}</p>}
      {t.error && <button type="button" onClick={() => void ask(t.question, localStorage.getItem(INTERNET) !== 'off')}>Ask again</button>}
      {t.warning && <p className="muted">{t.warning}</p>}
      {!t.status && t.answer && (
        <>
          {ideas.length > 0 ? <Sources turn={t.id} title="From your library" notes={ideas} />
            : <p className="muted">This answer is not based on your library.</p>}
          {pages.length > 0 && <Sources turn={t.id} title="From the internet" notes={pages} />}
          <p className="muted">
            {t.searched && <>Searched {t.searched}. </>}
            {pages.some((p) => p.url!.includes('wikipedia.org')) && (
              <>Text from Wikipedia under <a href="https://creativecommons.org/licenses/by-sa/4.0/" target="_blank" rel="noreferrer">CC BY-SA 4.0</a>. </>
            )}
            Written by a small AI model on your PC, so check what matters.
          </p>
          <ReportButton kind="ANSWER" content={`${t.question}\n\n${t.answer}`} sends="this question and answer" />
        </>
      )}
    </section>
  )
}

function Sources({ turn, title, notes }: { turn: number; title: string; notes: Note[] }) {
  return (
    <>
      <h3>{title}</h3>
      <ul className="sources">
        {notes.map((n) => (
          <li key={n.number} id={`note-${turn}-${n.number}`}>
            <span className="cite" aria-hidden="true">{n.number}</span>
            <div>
              {n.principleId ? <Link to={`/principles/${n.principleId}`}>{n.title}</Link>
                : <a href={n.url!} target="_blank" rel="noreferrer">{n.title}</a>}
              <p className={n.url ? 'muted clamp' : 'muted'}>{n.text}</p>
            </div>
          </li>
        ))}
      </ul>
    </>
  )
}
