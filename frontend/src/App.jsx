import { useState } from 'react'
import IngestPanel from './components/IngestPanel'
import ChatPanel from './components/ChatPanel'
import EvalPanel from './components/EvalPanel'

export default function App() {
  const [tab, setTab] = useState('chat')
  const [repoId, setRepoId] = useState(null)
  const [repoUrl, setRepoUrl] = useState('')

  return (
    <div className="app">
      <header className="header">
        <div className="header-logo">
          <div className="logo-icon">🔍</div>
          <span className="logo-text">Codebase</span>
          <span className="logo-sub">Q&A</span>
        </div>
        <nav className="nav">
          <button className={`nav-btn ${tab === 'chat' ? 'active' : ''}`} onClick={() => setTab('chat')}>
            💬 Chat
          </button>
          <button className={`nav-btn ${tab === 'eval' ? 'active' : ''}`} onClick={() => setTab('eval')}>
            📊 Evaluation
          </button>
        </nav>
      </header>

      <main className="main">
        <IngestPanel onIngested={(id, url) => { setRepoId(id); setRepoUrl(url) }} repoId={repoId} />
        {tab === 'chat' && <ChatPanel repoId={repoId} repoUrl={repoUrl} />}
        {tab === 'eval' && <EvalPanel repoId={repoId} />}
      </main>
    </div>
  )
}
