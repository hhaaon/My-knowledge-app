import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect } from 'react'
import { NavLink, Route, Routes, useLocation } from 'react-router'
import { account, onLoggedOut, remember } from './api/account'
import { get, type InboxItem } from './api/api'
import { AccountLink } from './components/AccountLink'
import { FeedbackLink } from './components/FeedbackLink'
import { Capture } from './components/Capture'
import { DialogHost } from './components/dialog'
import { ErrorNote } from './components/ErrorNote'
import { Icon } from './components/look'
import { MusicButton, NowPlaying } from './components/Music'
import { AccountPage } from './pages/AccountPage'
import { AskPage } from './pages/AskPage'
import { DocumentPage } from './pages/DocumentPage'
import { DocumentsPage } from './pages/DocumentsPage'
import { FileItemPage } from './pages/FileItemPage'
import { FeedbackPage } from './pages/FeedbackPage'
import { GraphPage } from './pages/GraphPage'
import { InboxPage } from './pages/InboxPage'
import { LibraryPage } from './pages/LibraryPage'
import { JoinPage, LoginPage, type Session } from './pages/LoginPage'
import { PeoplePage } from './pages/PeoplePage'
import { PersonPage } from './pages/PersonPage'
import { PrinciplePage } from './pages/PrinciplePage'

async function loadSession() {
  const session = await get<Session>('/session')
  if (session.account) remember(session.account)
  return session
}

/** Shows the library to whoever is logged in. */
export default function App() {
  const client = useQueryClient()
  const { pathname } = useLocation()
  const session = useQuery({ queryKey: ['session'], queryFn: loadSession })
  useEffect(() => onLoggedOut(() => void client.invalidateQueries({ queryKey: ['session'] })), [client])
  if (pathname === '/join') return <JoinPage />
  // Until the PC answers, and when it does not, the last account on this device: ideas can always be captured.
  if (session.data ? session.data.account : account()) return <Library />
  if (session.data) return <LoginPage session={session.data} />
  if (session.isPending) return null
  return <main className="door"><ErrorNote error={session.error} /><button type="button" onClick={() => void session.refetch()}>Try again</button></main>
}

function Library() {
  const open = useQuery({ queryKey: ['inbox', 'OPEN'], queryFn: () => get<InboxItem[]>('/inbox?status=OPEN') })
  return (
    <div className="app">
      <header>
        <p className="brand"><img src="/favicon.svg" alt="" />Knowledge</p>
        <nav>
          <NavLink to="/" end><Icon name="library" />Library</NavLink>
          <NavLink to="/people"><Icon name="people" />People</NavLink>
          <NavLink to="/graph"><Icon name="graph" />Graph</NavLink>
          <NavLink to="/ask"><Icon name="ask" />Ask</NavLink>
          <NavLink to="/inbox">
            <Icon name="inbox" />Inbox {!!open.data?.length && <span className="badge">{open.data.length}</span>}
          </NavLink>
        </nav>
        <Capture />
        <MusicButton />
        <NowPlaying />
        <FeedbackLink />
        <AccountLink />
      </header>
      <main>
        <Routes>
          <Route path="/" element={<LibraryPage />} />
          <Route path="/principles/:id" element={<PrinciplePage />} />
          <Route path="/people" element={<PeoplePage />} />
          <Route path="/people/:id" element={<PersonPage />} />
          <Route path="/graph" element={<GraphPage />} />
          <Route path="/ask" element={<AskPage />} />
          <Route path="/inbox" element={<InboxPage />} />
          <Route path="/inbox/:id" element={<FileItemPage />} />
          <Route path="/documents" element={<DocumentsPage />} />
          <Route path="/documents/:id" element={<DocumentPage />} />
          <Route path="/account" element={<AccountPage />} />
          <Route path="/feedback" element={<FeedbackPage />} />
          <Route path="*" element={<p>Page not found.</p>} />
        </Routes>
      </main>
      <DialogHost />
    </div>
  )
}
