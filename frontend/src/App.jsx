import { useState, useEffect, useRef } from 'react'
import api from './api'
import IngestPanel from './components/IngestPanel'
import ChatPanel from './components/ChatPanel'
import EvalPanel from './components/EvalPanel'
import {
  CodeLogoIcon,
  ChatIcon,
  GridIcon,
  RepoFolderIcon,
  GitHubMarkIcon,
  HelpIcon,
  SettingsIcon,
  FlaskEvalIcon,
  CheckIcon,
} from './components/Icons'

const STORAGE_KEY = 'codebase_qa_repos_v1'

function shortRepoName(url) {
  if (!url) return 'No repo connected'
  const cleaned = url.replace(/\.git$/, '').replace(/\/+$/, '')
  const parts = cleaned.split('/')
  return parts[parts.length - 1] || cleaned
}

export default function App() {
  const [tab, setTab] = useState('chat') // 'chat' | 'eval' | 'repos'
  const [apiConnected, setApiConnected] = useState(true)
  const [popover, setPopover] = useState(null) // 'help' | 'settings' | null

  const [repos, setRepos] = useState(() => {
    try {
      const raw = localStorage.getItem(STORAGE_KEY)
      return raw ? JSON.parse(raw) : []
    } catch {
      return []
    }
  })

  const [activeRepo, setActiveRepo] = useState(() => {
    try {
      const raw = localStorage.getItem(STORAGE_KEY)
      const list = raw ? JSON.parse(raw) : []
      return list[0] || null
    } catch {
      return null
    }
  })

  const [evalCount, setEvalCount] = useState(5)
  const [focusChatTick, setFocusChatTick] = useState(0)
  const ingestSectionRef = useRef(null)
  const chatSectionRef = useRef(null)

  useEffect(() => {
    window.scrollTo({ top: 0, behavior: 'auto' })
  }, [])

  useEffect(() => {
    if (!activeRepo?.repoId) return
    let mounted = true
    api.get(`/api/status/${activeRepo.repoId}`, { timeout: 3000 })
      .then(res => {
        if (mounted && res?.data?.status !== 'ready') {
          setActiveRepo(null)
        }
      })
      .catch(err => {
        if (mounted && err?.response?.status === 404) {
          setActiveRepo(null)
        }
      })
    return () => { mounted = false }
  }, [])

  useEffect(() => {
    let mounted = true
    async function checkHealth() {
      try {
        const res = await api.get('/api/health', { timeout: 3000 })
        if (mounted) setApiConnected(res?.data?.status === 'ok')
      } catch {
        if (mounted) setApiConnected(false)
      }
    }
    checkHealth()
    const timer = setInterval(checkHealth, 15000)
    return () => {
      mounted = false
      clearInterval(timer)
    }
  }, [])

  function handleIngested(info) {
    // info: { repoId, repoUrl, branch, totalChunks, indexedAt }
    setActiveRepo(info)
    setRepos(prev => {
      const filtered = prev.filter(r => r.repoId !== info.repoId)
      const next = [info, ...filtered].slice(0, 10)
      try {
        localStorage.setItem(STORAGE_KEY, JSON.stringify(next))
      } catch {
        // ignore storage quota errors
      }
      return next
    })
    setTab('chat')
    setFocusChatTick(t => t + 1)
  }

  function selectRepo(repo) {
    setActiveRepo(repo)
    setTab('chat')
    setFocusChatTick(t => t + 1)
  }

  const pageMeta = {
    chat: {
      eyebrow: 'CODEBASE Q&A',
      title: 'Ask your codebase',
      subtitle: 'Get precise answers grounded in your repository, with file and line citations.',
    },
    eval: {
      eyebrow: 'BENCHMARK SUITE',
      title: 'Evaluate retrieval',
      subtitle: 'Run automated Q&A checks against your indexed repository and inspect cited files.',
    },
    repos: {
      eyebrow: 'WORKSPACE',
      title: 'Repositories',
      subtitle: 'Switch between previously indexed GitHub repositories or connect a new one.',
    },
  }[tab]

  return (
    <div className="shell">
      {/* Top Header */}
      <header className="topbar">
        <div className="brand-lockup" onClick={() => setTab('chat')}>
          <div className="brand-icon">
            <CodeLogoIcon size={18} />
          </div>
          <div className="brand-text">
            <span className="brand-name">Codebase</span>
            <span className="brand-sub">INTELLIGENCE</span>
          </div>
        </div>

        <div className="topbar-actions">
          <button
            className="icon-btn"
            title="How it works"
            onClick={() => setPopover(p => (p === 'help' ? null : 'help'))}
          >
            <HelpIcon size={17} />
          </button>
          <button
            className="icon-btn"
            title="Runtime settings"
            onClick={() => setPopover(p => (p === 'settings' ? null : 'settings'))}
          >
            <SettingsIcon size={17} />
          </button>

          <div className="api-pill">
            <span className={`api-dot ${apiConnected ? '' : 'offline'}`} />
            <span>{apiConnected ? 'API connected' : 'API offline'}</span>
          </div>

          {popover === 'help' && (
            <div className="popover">
              <div className="popover-title">How Codebase Intelligence works</div>
              <div className="popover-body">
                1. Enter a public GitHub URL and click <strong>Ingest</strong>.<br />
                2. Source files are cloned, split at function/class boundaries, and embedded into ChromaDB.<br />
                3. Ask questions in plain English to get answers with expandable file &amp; line citations.
              </div>
            </div>
          )}

          {popover === 'settings' && (
            <div className="popover">
              <div className="popover-title">Backend Configuration</div>
              <div className="popover-row">
                <span>API Server</span>
                <code>localhost:8000</code>
              </div>
              <div className="popover-row">
                <span>Vector Store</span>
                <code>ChromaDB (8001)</code>
              </div>
              <div className="popover-row">
                <span>LLM / Embeds</span>
                <code>Ollama / OpenAI</code>
              </div>
              <div className="popover-row">
                <span>Status</span>
                <code>{apiConnected ? 'Connected' : 'Disconnected'}</code>
              </div>
            </div>
          )}
        </div>
      </header>

      {/* Main Split Body */}
      <div className="workspace-body">
        {/* Left Sidebar */}
        <aside className="sidebar">
          <div>
            <nav className="sidebar-nav">
              <button
                className={`side-item ${tab === 'chat' ? 'active' : ''}`}
                onClick={() => setTab('chat')}
              >
                <span className="side-item-left">
                  <ChatIcon size={16} />
                  <span>Assistant</span>
                </span>
              </button>

              <button
                className={`side-item ${tab === 'eval' ? 'active' : ''}`}
                onClick={() => setTab('eval')}
              >
                <span className="side-item-left">
                  <GridIcon size={16} />
                  <span>Evaluation</span>
                </span>
                <span className="side-count">{evalCount}</span>
              </button>

              <button
                className={`side-item ${tab === 'repos' ? 'active' : ''}`}
                onClick={() => setTab('repos')}
              >
                <span className="side-item-left">
                  <RepoFolderIcon size={16} />
                  <span>Repositories</span>
                </span>
              </button>
            </nav>

            <div className="sidebar-section-label">WORKSPACE</div>
            <div className="workspace-card">
              <div className="workspace-card-top">
                <GitHubMarkIcon size={15} />
                <span className="workspace-repo-name">
                  {activeRepo ? shortRepoName(activeRepo.repoUrl) : 'No repository'}
                </span>
              </div>
              <div className="workspace-card-meta">
                <span>
                  {activeRepo?.totalChunks
                    ? `${activeRepo.totalChunks.toLocaleString()} chunks`
                    : '0 chunks'}
                </span>
                {activeRepo ? (
                  <span className="ready-inline">
                    <span className="dot" />
                    Ready
                  </span>
                ) : (
                  <span className="idle-inline">Idle</span>
                )}
              </div>
            </div>
          </div>
        </aside>

        {/* Main Workspace */}
        <main className="main-content">
          <div className="page-header">
            <div>
              <div className="eyebrow">
                <span className="eyebrow-dash" />
                <span>{pageMeta.eyebrow}</span>
              </div>
              <h1 className="page-title">{pageMeta.title}</h1>
              <p className="page-subtitle">{pageMeta.subtitle}</p>
            </div>

            <div className="segmented">
              <button
                className={`seg-btn ${tab === 'chat' ? 'active' : ''}`}
                onClick={() => setTab('chat')}
              >
                <ChatIcon size={14} />
                <span>Assistant</span>
              </button>
              <button
                className={`seg-btn ${tab === 'eval' ? 'active' : ''}`}
                onClick={() => setTab('eval')}
              >
                <FlaskEvalIcon size={14} />
                <span>Evaluation</span>
              </button>
            </div>
          </div>

          {tab === 'repos' ? (
            <div className="step-card">
              <div className="step-card-head">
                <div className="step-title-group">
                  <div className="step-badge">
                    <RepoFolderIcon size={14} />
                  </div>
                  <div>
                    <div className="step-title">Connected repositories</div>
                    <div className="step-desc">
                      Select an indexed repository to ask questions or run evaluation.
                    </div>
                  </div>
                </div>
              </div>

              <div className="repo-list">
                {repos.length === 0 ? (
                  <div className="qa-empty">
                    <div className="qa-empty-title">No repositories indexed yet</div>
                    <div className="qa-empty-sub">
                      Switch to Assistant and paste a GitHub repository URL to index it.
                    </div>
                  </div>
                ) : (
                  repos.map(r => {
                    const isActive = activeRepo?.repoId === r.repoId
                    return (
                      <div key={r.repoId} className={`repo-row ${isActive ? 'active' : ''}`}>
                        <div>
                          <div className="repo-row-url">{r.repoUrl}</div>
                          <div className="repo-row-meta">
                            Branch: <strong>{r.branch || 'main'}</strong> ·{' '}
                            {r.totalChunks?.toLocaleString()} chunks · ID: <code>{r.repoId}</code>
                          </div>
                        </div>
                        <button className="btn-brand" onClick={() => selectRepo(r)}>
                          {isActive ? (
                            <>
                              <CheckIcon size={14} />
                              <span>Active</span>
                            </>
                          ) : (
                            <span>Open</span>
                          )}
                        </button>
                      </div>
                    )
                  })
                )}
              </div>
            </div>
          ) : (
            <>
              <IngestPanel
                activeRepo={activeRepo}
                onIngested={handleIngested}
                sectionRef={ingestSectionRef}
                focusOnMount={tab === 'chat' && focusChatTick === 0}
              />

              {tab === 'chat' && (
                <ChatPanel
                  repoId={activeRepo?.repoId || null}
                  repoUrl={activeRepo?.repoUrl || ''}
                  totalChunks={activeRepo?.totalChunks || 0}
                  sectionRef={chatSectionRef}
                  focusTrigger={focusChatTick}
                />
              )}

              {tab === 'eval' && (
                <EvalPanel
                  repoId={activeRepo?.repoId || null}
                  onEvalCount={setEvalCount}
                />
              )}
            </>
          )}
        </main>
      </div>
    </div>
  )
}
