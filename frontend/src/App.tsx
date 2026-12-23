import { useQuery } from '@tanstack/react-query'
import { NavLink, Route, Routes } from 'react-router'
import { get, type InboxItem } from './api/api'
import { Capture } from './components/Capture'
import { DialogHost } from './components/dialog'
import { Icon } from './components/look'
import { MusicButton, NowPlaying } from './components/Music'
import { AskPage } from './pages/AskPage'
import { DocumentPage } from './pages/DocumentPage'
import { DocumentsPage } from './pages/DocumentsPage'
import { FileItemPage } from './pages/FileItemPage'
import { GraphPage } from './pages/GraphPage'
import { InboxPage } from './pages/InboxPage'
import { LibraryPage } from './pages/LibraryPage'
import { PeoplePage } from './pages/PeoplePage'
import { PersonPage } from './pages/PersonPage'
import { PrinciplePage } from './pages/PrinciplePage'

export default function App() {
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
          <Route path="*" element={<p>Page not found.</p>} />
        </Routes>
      </main>
      <DialogHost />
    </div>
  )
}
