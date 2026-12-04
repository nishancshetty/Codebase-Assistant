import { useState, useRef, useEffect } from 'react'
import axios from 'axios'
import CitationCard from './CitationCard'

const EXAMPLE_QUESTIONS = [
  'Where is the main entry point?',
  'How does authentication work?',
  'Where are environment variables loaded?',
  'How are errors handled?',
  'What database is used?',
]

export default function ChatPanel({ repoId }) {
  const [messages, setMessages] = useState([])
  const [input, setInput]       = useState('')
  const [loading, setLoading]   = useState(false)
  const [error, setError]       = useState('')
  const bottomRef = useRef(null)

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: 'smooth' })
  }, [messages, loading])

  async function sendMessage(text) {
    const q = (text || input).trim()
    if (!q || !repoId) return
    setInput('')
    setError('')
    setMessages(prev => [...prev, { role: 'user', content: q, citations: [] }])
    setLoading(true)
    try {
      const { data } = await axios.post('/api/ask', { repo_id: repoId, question: q, top_k: 5 })
      setMessages(prev => [...prev, { role: 'assistant', content: data.answer, citations: data.citations }])
    } catch (e) {
      const msg = e?.response?.data?.error || e?.response?.data?.detail || e.message
      setError(msg)
    } finally {
      setLoading(false)
    }
  }

  function handleKey(e) {
    if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); sendMessage() }
  }

  return (
    <div className="card">
      <div className="card-header">
        <div className="card-step">2</div>
        <div className="card-title">Ask Questions</div>
      </div>

      <div className="chat-window">
        {messages.length === 0 && !loading && (
          <div className="empty-chat">
            <div className="empty-icon">💬</div>
            <div className="empty-title">{repoId ? 'Ready to answer questions' : 'Ingest a repository first'}</div>
            <div className="empty-sub">{repoId ? 'Ask anything about the codebase' : 'Connect a GitHub repo above to get started'}</div>
          </div>
        )}

        {messages.map((msg, i) => (
          <div key={i} className={`msg msg-${msg.role}`}>
            <div className="msg-meta">{msg.role === 'user' ? 'You' : '🤖 Assistant'}</div>
            <div className="bubble">{msg.content}</div>
            {msg.citations?.length > 0 && (
              <div className="citations">
                <div className="citation-label">📎 {msg.citations.length} source{msg.citations.length > 1 ? 's' : ''}</div>
                {msg.citations.map((c, j) => <CitationCard key={j} citation={c} />)}
              </div>
            )}
          </div>
        ))}

        {loading && (
          <div className="msg msg-assistant">
            <div className="msg-meta">🤖 Assistant</div>
            <div className="typing">
              <span /><span /><span />
            </div>
          </div>
        )}

        {error && <div className="text-error">⚠ {error}</div>}
        <div ref={bottomRef} />
      </div>

      <div className="ask-row">
        <textarea
          placeholder={repoId ? 'Ask a question about the codebase… (Enter to send)' : 'Ingest a repo first'}
          value={input}
          onChange={e => setInput(e.target.value)}
          onKeyDown={handleKey}
          disabled={!repoId || loading}
          rows={1}
        />
        <button className="btn btn-primary" onClick={() => sendMessage()} disabled={!repoId || loading || !input.trim()}>
          {loading ? <span className="spinner" /> : '→'}
        </button>
      </div>

      {repoId && messages.length === 0 && (
        <div className="example-pills">
          {EXAMPLE_QUESTIONS.map((q, i) => (
            <button key={i} className="btn btn-pill" onClick={() => sendMessage(q)}>{q}</button>
          ))}
        </div>
      )}
    </div>
  )
}
