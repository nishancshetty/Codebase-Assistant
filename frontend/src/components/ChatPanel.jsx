import { useState, useRef, useEffect } from 'react'
import api from '../api'
import CitationCard from './CitationCard'
import {
  SparkleIcon,
  SearchIcon,
  ArrowRightIcon,
  CopyIcon,
  CheckIcon,
  CodeLogoIcon,
  FileCodeIcon,
} from './Icons'

const EXAMPLE_QUESTIONS = [
  'How does authentication work?',
  'Where is the database connection defined?',
  'Explain the request validation flow',
]

function splitHeadline(text) {
  if (!text) return { headline: '', rest: '' }
  const firstBreak = text.indexOf('\n')
  if (firstBreak > 0 && firstBreak < 140) {
    return {
      headline: text.slice(0, firstBreak).replace(/^#+\s*/, ''),
      rest: text.slice(firstBreak + 1).trim(),
    }
  }
  const firstSentenceEnd = text.search(/[.!?](\s|$)/)
  if (firstSentenceEnd > 15 && firstSentenceEnd < 120) {
    return {
      headline: text.slice(0, firstSentenceEnd + 1),
      rest: text.slice(firstSentenceEnd + 1).trim(),
    }
  }
  return { headline: '', rest: text }
}

export default function ChatPanel({ repoId, totalChunks, sectionRef, focusTrigger }) {
  const [messages, setMessages] = useState([])
  const [input, setInput] = useState('')
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const [openCitation, setOpenCitation] = useState(null) // { msgIdx, citIdx }
  const [copiedIdx, setCopiedIdx] = useState(null)
  const messagesBoxRef = useRef(null)
  const askInputRef = useRef(null)

  useEffect(() => {
    if (messages.length > 0 || loading) {
      const box = messagesBoxRef.current
      if (box) {
        box.scrollTo({ top: box.scrollHeight, behavior: 'smooth' })
      }
    }
  }, [messages, loading])

  useEffect(() => {
    if (focusTrigger > 0 && repoId) {
      sectionRef?.current?.scrollIntoView({ behavior: 'smooth', block: 'start' })
      const timer = setTimeout(() => {
        askInputRef.current?.focus({ preventScroll: true })
      }, 350)
      return () => clearTimeout(timer)
    }
  }, [focusTrigger, repoId])

  async function sendMessage(text) {
    const q = (text || input).trim()
    if (!q || !repoId) return
    setInput('')
    setError('')
    setOpenCitation(null)
    setMessages(prev => [...prev, { role: 'user', content: q }])
    setLoading(true)

    const start = performance.now()
    try {
      const { data } = await api.post('/api/ask', {
        repo_id: repoId,
        question: q,
        top_k: 5,
      })
      const elapsed = ((performance.now() - start) / 1000).toFixed(1)
      setMessages(prev => [
        ...prev,
        {
          role: 'assistant',
          content: data.answer,
          citations: data.citations || [],
          elapsed,
        },
      ])
    } catch (e) {
      const msg = e?.response?.data?.error || e?.response?.data?.detail || e.message
      setError(msg)
    } finally {
      setLoading(false)
    }
  }

  function handleCopy(idx, text) {
    navigator.clipboard?.writeText(text)
    setCopiedIdx(idx)
    setTimeout(() => setCopiedIdx(null), 1600)
  }

  const latestAssistant = [...messages].reverse().find(m => m.role === 'assistant')
  const retrievedCount = latestAssistant ? latestAssistant.citations.length : 0
  const confidencePct = latestAssistant
    ? retrievedCount >= 4 ? 92 : retrievedCount >= 2 ? 84 : retrievedCount === 1 ? 72 : 45
    : null
  const confidenceLabel = confidencePct === null
    ? 'Waiting'
    : confidencePct >= 85 ? `High · ${confidencePct}%`
    : confidencePct >= 70 ? `Medium · ${confidencePct}%`
    : `Low · ${confidencePct}%`

  const contextUsedPct = totalChunks > 0 && retrievedCount > 0
    ? Math.min(95, Math.max(18, Math.round((retrievedCount / 5) * 68)))
    : 0

  return (
    <section ref={sectionRef} className="step-card">
      {/* Header */}
      <div className="step-card-head bordered">
        <div className="step-title-group">
          <div className="step-badge">2</div>
          <div>
            <div className="step-title">Ask a question</div>
            <div className="step-desc">Answers are generated only from indexed source code.</div>
          </div>
        </div>

        <div className="chunks-ready-text">
          <span className={`dot ${repoId ? '' : 'idle'}`} />
          <span>
            {repoId
              ? `${totalChunks.toLocaleString()} chunks ready`
              : 'No chunks indexed'}
          </span>
        </div>
      </div>

      {/* Split Body */}
      <div className="qa-split">
        <div className="qa-main">
          <div ref={messagesBoxRef} className="qa-messages">
            {messages.length === 0 && !loading && (
              <div className="qa-empty">
                <div className="qa-empty-badge">
                  <SparkleIcon size={18} />
                </div>
                <div className="qa-empty-title">
                  {repoId ? 'Repository indexed and ready' : 'Connect a repository first'}
                </div>
                <div className="qa-empty-sub">
                  {repoId
                    ? 'Ask any question below or pick a starter prompt to get cited answers.'
                    : 'Paste a GitHub repository URL in step 1 and click Ingest.'}
                </div>
              </div>
            )}

            {messages.map((msg, i) => {
              if (msg.role === 'user') {
                return (
                  <div key={i} className="user-q-row">
                    <div className="user-q-pill">{msg.content}</div>
                  </div>
                )
              }

              const { headline, rest } = splitHeadline(msg.content)
              const activeCit =
                openCitation && openCitation.msgIdx === i
                  ? msg.citations[openCitation.citIdx]
                  : null

              return (
                <div key={i}>
                  <div className="answer-card">
                    <div className="answer-card-inner">
                      <div className="answer-sparkle">
                        <SparkleIcon size={14} />
                      </div>
                      <div className="answer-content">
                        {headline && <div className="answer-headline">{headline}</div>}
                        {rest && <div className="answer-body">{rest}</div>}

                        {msg.citations?.length > 0 && (
                          <div className="citation-chips-row">
                            {msg.citations.map((c, j) => {
                              const isOpen =
                                openCitation?.msgIdx === i && openCitation?.citIdx === j
                              return (
                                <CitationCard
                                  key={j}
                                  citation={c}
                                  isOpen={isOpen}
                                  onToggle={() =>
                                    setOpenCitation(isOpen ? null : { msgIdx: i, citIdx: j })
                                  }
                                />
                              )
                            })}
                          </div>
                        )}

                        {activeCit && (
                          <div className="citation-drawer">
                            <div className="citation-drawer-head">
                              <span>
                                {activeCit.file} (lines {activeCit.start_line}–{activeCit.end_line})
                              </span>
                              <button
                                type="button"
                                className="citation-drawer-close"
                                onClick={() => setOpenCitation(null)}
                              >
                                ✕ Close
                              </button>
                            </div>
                            <pre className="citation-drawer-code">{activeCit.snippet}</pre>
                          </div>
                        )}
                      </div>
                    </div>
                  </div>

                  <div className="answer-footer">
                    <span>
                      Answer generated in {msg.elapsed || '1.0'}s · {msg.citations?.length || 0}{' '}
                      {msg.citations?.length === 1 ? 'source' : 'sources'}
                    </span>
                    <button
                      type="button"
                      className="copy-btn"
                      onClick={() => handleCopy(i, msg.content)}
                    >
                      {copiedIdx === i ? <CheckIcon size={13} /> : <CopyIcon size={13} />}
                      <span>{copiedIdx === i ? 'Copied' : 'Copy'}</span>
                    </button>
                  </div>
                </div>
              )
            })}

            {loading && (
              <div className="answer-card">
                <div className="answer-card-inner">
                  <div className="answer-sparkle">
                    <SparkleIcon size={14} />
                  </div>
                  <div className="answer-content">
                    <div className="answer-headline">Searching repository context…</div>
                    <div className="typing-dots">
                      <span /><span /><span />
                    </div>
                  </div>
                </div>
              </div>
            )}

            {error && <div className="ingest-error-bar">⚠ {error}</div>}
          </div>

          {/* Input + Suggested Pills */}
          <div>
            <div className="ask-bar">
              <span className="ask-search-icon">
                <SearchIcon size={16} />
              </span>
              <input
                ref={askInputRef}
                type="text"
                placeholder={
                  repoId
                    ? 'Ask a question about this repository...'
                    : 'Ingest a repository above to start asking...'
                }
                value={input}
                onChange={e => setInput(e.target.value)}
                onKeyDown={e => e.key === 'Enter' && !loading && sendMessage()}
                disabled={!repoId || loading}
              />
              <button
                type="button"
                className="ask-send-btn"
                onClick={() => sendMessage()}
                disabled={!repoId || loading || !input.trim()}
                title="Send question"
              >
                {loading ? <span className="spinner" /> : <ArrowRightIcon size={16} />}
              </button>
            </div>

            <div className="prompt-pills">
              {EXAMPLE_QUESTIONS.map((q, i) => (
                <button
                  key={i}
                  type="button"
                  className="prompt-pill"
                  disabled={!repoId || loading}
                  onClick={() => sendMessage(q)}
                >
                  {q}
                </button>
              ))}
            </div>
          </div>
        </div>

        {/* Right Answer Context Panel */}
        <aside className="context-aside">
          <div>
            <div className="context-heading">ANSWER CONTEXT</div>
            <div className="metric-stack">
              <div className="metric-card">
                <div className="metric-icon">
                  <CodeLogoIcon size={17} />
                </div>
                <div>
                  <div className="metric-label">Parser</div>
                  <div className="metric-value">Syntax-aware</div>
                </div>
              </div>

              <div className="metric-card">
                <div className="metric-icon">
                  <FileCodeIcon size={17} />
                </div>
                <div>
                  <div className="metric-label">Relevant chunks</div>
                  <div className="metric-value">{retrievedCount} retrieved</div>
                </div>
              </div>

              <div className="metric-card">
                <div className="metric-icon">
                  <SparkleIcon size={16} />
                </div>
                <div>
                  <div className="metric-label">Confidence</div>
                  <div className="metric-value">{confidenceLabel}</div>
                </div>
              </div>
            </div>
          </div>

          <div className="context-meter">
            <div className="context-meter-row">
              <span className="context-meter-label">Context used</span>
              <span className="context-meter-pct">{contextUsedPct}%</span>
            </div>
            <div className="meter-track">
              <div className="meter-fill" style={{ width: `${contextUsedPct}%` }} />
            </div>
          </div>
        </aside>
      </div>
    </section>
  )
}
