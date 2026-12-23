import { useMutation, useQuery } from '@tanstack/react-query'
import { useState, type ReactNode } from 'react'
import { api } from '../api/api'
import { account } from '../api/account'
import { ErrorNote } from '../components/ErrorNote'

export type Session = { setup: boolean; here: boolean; account: { id: number; name: string; owner: boolean } | null }

/** A fresh start, so that nothing of whoever was here before stays on the page. */
const enter = () => location.replace('/')

export function LoginPage({ session }: { session: Session }) {
  if (session.setup && !session.here) {
    return (
      <Frame title="Almost there">
        <p>The app now has accounts. Open it on the PC first and choose your name and password there. Then log in here.</p>
        <button type="button" className="primary" onClick={enter}>Try again</button>
      </Frame>
    )
  }
  if (session.setup) {
    return (
      <Frame title="Create your account">
        <p>You are the owner of this library. Everything already in it stays yours. You can invite other people later, and each gets a library of their own.</p>
        <Credentials action="Create account" fresh send={(name, password) => api('POST', '/session/setup', { name, password })} />
      </Frame>
    )
  }
  return (
    <Frame title="Log in">
      <Credentials action="Log in" send={(name, password) => api('POST', '/session', { name, password })} />
      <details>
        <summary>Forgot your password?</summary>
        <p className="muted">Ask the owner of the PC for a new link. If you are the owner, close the app on the PC and start it once with <code>start.cmd -ResetPassword</code>.</p>
      </details>
    </Frame>
  )
}

/** Opened from a link that works once: an invitation, or a new password for an account. */
export function JoinPage() {
  const token = location.hash.slice(1)
  const link = useQuery({
    queryKey: ['link', token], queryFn: () => api<{ name: string }>('POST', '/session/link', { token }), refetchOnWindowFocus: false,
  })
  const here = account()
  if (!link.data) {
    return (
      <Frame title="Your link">
        {link.isPending ? <p>Checking…</p> : <><ErrorNote error={link.error} /><button type="button" onClick={enter}>Open the app</button></>}
      </Frame>
    )
  }
  const { name } = link.data
  return (
    <Frame title={name ? `New password for ${name}` : 'Welcome'}>
      <p>{name ? 'All your devices will have to log in again.'
        : 'This is a private library for ideas worth keeping. Yours is separate: other people do not see it in the app. It is stored on the PC of the person who invited you.'}</p>
      {here && here.name !== name && <p className="muted">This device is logged in as {here.name}. It will change to {name || 'the new account'}.</p>}
      <Credentials action={name ? 'Save password' : 'Create account'} fresh known={name}
        send={(n, password) => api('POST', '/session/join', { token, name: n, password })} />
    </Frame>
  )
}

function Frame({ title, children }: { title: string; children: ReactNode }) {
  return (
    <main className="door">
      <p className="brand"><img src="/favicon.svg" alt="" />Knowledge</p>
      <h1>{title}</h1>
      {children}
    </main>
  )
}

function Credentials({ action, fresh, known, send }: {
  action: string; fresh?: boolean; known?: string; send: (name: string, password: string) => Promise<void>
}) {
  const [name, setName] = useState(known ?? '')
  const [password, setPassword] = useState('')
  const [shown, setShown] = useState(false)
  const go = useMutation({ mutationFn: () => send(name, password), onSuccess: enter })
  return (
    <form onSubmit={(e) => { e.preventDefault(); go.mutate() }}>
      <label>Name
        <input required maxLength={60} autoComplete="username" autoCapitalize="words" readOnly={!!known} value={name} onChange={(e) => setName(e.target.value)} />
      </label>
      <label>Password{fresh && ' (at least 8 characters)'}
        <input required minLength={fresh ? 8 : undefined} maxLength={200} type={shown ? 'text' : 'password'}
          autoComplete={fresh ? 'new-password' : 'current-password'} value={password} onChange={(e) => setPassword(e.target.value)} />
      </label>
      <label className="check"><input type="checkbox" checked={shown} onChange={(e) => setShown(e.target.checked)} />Show password</label>
      <ErrorNote error={go.error} />
      <button className="primary" disabled={go.isPending || go.isSuccess}>{action}</button>
    </form>
  )
}
