import { useMutation, useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link } from 'react-router'
import { api, get, useChange, type Report } from '../api/api'
import { account, forget, forgetAll } from '../api/account'
import { useOutbox } from '../api/outbox'
import { ask } from '../components/ask'
import { ErrorNote } from '../components/ErrorNote'
import { Avatar } from '../components/look'
import { Notifications } from '../components/Notifications'

type Member = { id: number; name: string; owner: boolean; createdAt: string; seen: string | null }
type AppKey = { id: number; name: string; createdAt: string }

export function AccountPage() {
  const me = account()
  const waiting = useOutbox().length
  const leave = useMutation({
    mutationFn: async () => {
      if (waiting && !await ask({
        title: 'Log out now?', action: 'Log out',
        text: `${waiting} ${waiting === 1 ? 'idea has' : 'ideas have'} not reached the PC yet. They stay on this device and are sent when you log in here again.`,
      })) return
      await api('DELETE', '/session')
      forget()
      location.replace('/')
    },
  })
  if (!me) return null
  return (
    <>
      <div className="heading">
        <div className="person"><Avatar name={me.name} large /><h1>{me.name}</h1></div>
        <button type="button" onClick={() => leave.mutate()}>Log out</button>
      </div>
      <ErrorNote error={leave.error} />
      {me.owner && <People />}
      {me.owner && <Reports />}
      <Password />
      <Apps />
      <section>
        <h2>Feedback</h2>
        <p>Is something broken, or could it be better?</p>
        <Link className="button" to="/feedback">Report a problem or suggest something</Link>
      </section>
      {!me.owner && <Leave />}
    </>
  )
}

function People() {
  const members = useQuery({ queryKey: ['accounts'], queryFn: () => get<Member[]>('/accounts') })
  const link = useMutation({
    mutationFn: async (member: Member | null) =>
      ({ member, ...await api<{ address: string }>('POST', '/accounts/links', { accountId: member?.id ?? null }) }),
  })
  const remove = useChange((id: number) => api('DELETE', `/accounts/${id}`))
  return (
    <section>
      <h2>People</h2>
      <p>Everyone you invite gets a library of their own. In the app nobody sees another person's, not even you. All of them are stored on this PC, and its models answer one person at a time.</p>
      <ErrorNote error={members.error ?? link.error ?? remove.error} />
      {members.data?.map((m) => (
        <div key={m.id} className="connection">
          <div>{m.name}<p>{m.owner ? 'You, the owner' : `Joined ${day(m.createdAt)} · ${m.seen ? `last here ${day(m.seen)}` : 'logged out'}`}</p></div>
          {!m.owner && (
            <div className="row">
              <button type="button" className="quiet" onClick={() => link.mutate(m)}>New password link</button>
              <button type="button" className="quiet" onClick={async () => {
                if (await ask({ title: `Remove ${m.name}?`, action: 'Remove', danger: true, text: 'Everything in their library is deleted for good.' })) remove.mutate(m.id)
              }}>Remove</button>
            </div>
          )}
        </div>
      ))}
      <button type="button" className="primary" disabled={link.isPending} onClick={() => link.mutate(null)}>Invite someone</button>
      {link.data && (
        <div className="help">
          <p>{link.data.member ? `Send this link to ${link.data.member.name}, who can choose a new password with it.` : 'Send this link to one person.'} It works once, within 7 days.</p>
          <Copy label="Link to send" text={link.data.address} />
          <p className="muted">{link.data.address.startsWith('https://')
            ? 'If you opened the app to the internet, the link is all they need. Otherwise they need Tailscale. See "Invite other people" in the user guide.'
            : 'This link only works on this PC, because Tailscale is not connected. See "Use it on your iPhone" in the user guide.'}</p>
        </div>
      )}
    </section>
  )
}

const REPORTED: Record<string, string> = {
  ANSWER: 'Answer from Ask', WORDING: 'Help with wording', CONNECTIONS: 'Suggested connections',
  PICTURE: 'Picture', KEY_POINTS: 'Key points about a person', DOCUMENT_IDEA: 'Idea from a document',
  PROBLEM: 'Problem in the app', SUGGESTION: 'Suggestion',
}

function Reports() {
  const reports = useQuery({ queryKey: ['reports'], queryFn: () => get<Report[]>('/reports') })
  const remove = useChange((id: number) => api('DELETE', `/reports/${id}`))
  return (
    <section>
      <h2>Reports and suggestions</h2>
      <p>What people, you included, sent about the app and about what its AI made.</p>
      <Notifications />
      <ErrorNote error={reports.error ?? remove.error} />
      {reports.data?.length === 0 && <p className="muted">Nothing reported.</p>}
      {reports.data?.map((r) => (
        <div key={r.id} className="connection">
          <div>
            <span className="reported">{r.comment || 'No comment'}</span>
            <p>{REPORTED[r.kind]} · {r.person} · {day(r.createdAt)}</p>
            {r.content && <details><summary>{r.kind === 'PROBLEM' ? 'Where it happened' : 'What was sent'}</summary><p className="reported">{r.content}</p></details>}
          </div>
          <button type="button" className="quiet" onClick={() => remove.mutate(r.id)}>Delete</button>
        </div>
      ))}
    </section>
  )
}

function Password() {
  const [present, setPresent] = useState('')
  const [next, setNext] = useState('')
  const save = useMutation({
    mutationFn: () => api('PUT', '/account/password', { present, next }),
    onSuccess: () => { setPresent(''); setNext('') },
  })
  return (
    <section>
      <h2>Password</h2>
      <form onSubmit={(e) => { e.preventDefault(); save.mutate() }}>
        <input hidden readOnly autoComplete="username" value={account()?.name} />
        <div className="row">
          <label>Present password<input required type="password" autoComplete="current-password" value={present} onChange={(e) => setPresent(e.target.value)} /></label>
          <label>New password (at least 8 characters)<input required minLength={8} maxLength={200} type="password" autoComplete="new-password" value={next} onChange={(e) => setNext(e.target.value)} /></label>
        </div>
        <ErrorNote error={save.error} />
        <div className="row">
          <button disabled={save.isPending}>Change password</button>
          {save.isSuccess && <span role="status">Changed. Your other devices have to log in again.</span>}
        </div>
      </form>
    </section>
  )
}

function Leave() {
  const [password, setPassword] = useState('')
  const leave = useMutation({
    mutationFn: async () => {
      if (!await ask({
        title: 'Delete your account for good?', action: 'Delete everything', danger: true,
        text: 'Your principles, quotes, pictures, documents and inbox are deleted, and nobody can bring them back in the app.',
      })) return
      await api('DELETE', '/account', { password })
      forgetAll()
      location.replace('/')
    },
  })
  return (
    <section>
      <h2>Delete account</h2>
      <p>Deletes your account and your whole library. Other people's libraries are not affected. Backups that the owner of the PC made may still hold a copy.</p>
      <form onSubmit={(e) => { e.preventDefault(); leave.mutate() }}>
        <input hidden readOnly autoComplete="username" value={account()?.name} />
        <label>Your password<input required type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} /></label>
        <ErrorNote error={leave.error} />
        <button className="danger" disabled={leave.isPending}>Delete my account</button>
      </form>
    </section>
  )
}

function Apps() {
  const keys = useQuery({ queryKey: ['app-keys'], queryFn: () => get<AppKey[]>('/account/keys') })
  const create = useChange((name: string) => api<{ key: string }>('POST', '/account/keys', { name }))
  const remove = useChange((id: number) => api('DELETE', `/account/keys/${id}`))
  return (
    <section>
      <h2>Connected apps</h2>
      <p>Another app, such as a book reader or an iPhone shortcut, needs a key to send ideas to your inbox. It can do nothing else with it.</p>
      <ErrorNote error={keys.error ?? create.error ?? remove.error} />
      {keys.data?.map((k) => (
        <div key={k.id} className="connection">
          <div>{k.name}<p>Since {day(k.createdAt)}</p></div>
          <button type="button" className="quiet" onClick={async () => {
            if (await ask({ title: `Disconnect ${k.name}?`, action: 'Disconnect', danger: true, text: 'It can no longer send ideas. Those it sent stay.' })) remove.mutate(k.id)
          }}>Disconnect</button>
        </div>
      ))}
      <button type="button" onClick={async () => {
        const name = await ask({ title: 'Which app is it for?', action: 'Create key', value: '' })
        if (name) create.mutate(name)
      }}>Connect an app</button>
      {create.data && (
        <div className="help">
          <p>Copy the key into the other app now. It is not shown again.</p>
          <Copy label="Key for the app" text={create.data.key} />
        </div>
      )}
    </section>
  )
}

function Copy({ label, text }: { label: string; text: string }) {
  const [copied, setCopied] = useState('')
  return (
    <div className="copy">
      <input readOnly aria-label={label} value={text} onFocus={(e) => e.target.select()} />
      <button type="button" onClick={() => void navigator.clipboard.writeText(text).then(() => setCopied(text), () => {})}>{copied === text ? 'Copied' : 'Copy'}</button>
    </div>
  )
}

const day = (time: string) => new Date(time).toLocaleDateString()
