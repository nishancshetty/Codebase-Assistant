import { useState } from 'react'
import axios from 'axios'

const STATUS_LABELS = {
  cloning:   { label: 'Cloning…',   cls: 'badge-blue',   dot: true },
  chunking:  { label: 'Chunking…',  cls: 'badge-blue',   dot: true },
  embedding: { label: 'Embedding…', cls: 'badge-yellow',  dot: true },
  ready:     { label: 'Ready',      cls: 'badge-green',  dot: false },
  error:     { label: 'Error',      cls: 'badge-red',    dot: false },
}

export default function IngestPanel({ onIngested, repoId }) {
  const [url, setUrl]         = useState('')
  const [branch, setBranch]   = useState('main')
  const [loading, setLoading] = useState(false)
  const [status, setStatus]   = useState(null)
  const [error, setError]     = useState('')

  async function handleIngest() {
    if (!url.trim()) return
    setLoading(true)
    setError('')
    setStatus({ status: 'cloning' })

    try {
      const { data } = await axios.post('/api/ingest', {
        repo_url: url.trim(),
        branch: branch.trim() || 'main',
      })
      setStatus({ status: 'ready', total_chunks: data.total_chunks })
      onIngested(data.repo_id, url.trim())
    } catch (e) {
      const msg = e?.response?.data?.error || e?.response?.data?.detail || e.message
      setError(msg)
      setStatus({ status: 'error' })
    } finally {
      setLoading(false)
    }
  }

  const badge = status ? STATUS_LABELS[status.status] || STATUS_LABELS.error : null

  return (
    <div className="card">
      <div className="card-header">
        <div className="card-step">1</div>
        <div className="card-title">Connect a Repository</div>
      </div>

      <div className="ingest-row">
        <div className="input-group">
          <div className="input-label">GitHub URL</div>
          <input
            type="url"
            placeholder="https://github.com/owner/repo"
            value={url}
            onChange={e => setUrl(e.target.value)}
            onKeyDown={e => e.key === 'Enter' && !loading && handleIngest()}
            disabled={loading}
          />
        </div>
        <div className="input-group ingest-branch">
          <div className="input-label">Branch</div>
          <input
            type="text"
            placeholder="main"
            value={branch}
            onChange={e => setBranch(e.target.value)}
            disabled={loading}
          />
        </div>
        <button className="btn btn-primary" onClick={handleIngest} disabled={loading || !url.trim()}>
          {loading ? <span className="spinner" /> : '⚡'}
          {loading ? 'Ingesting…' : 'Ingest'}
        </button>
      </div>

      {(badge || error) && (
        <div className="status-row">
          {badge && (
            <span className={`badge ${badge.cls}`}>
              {badge.dot && <span className="badge-dot" />}
              {badge.label}
            </span>
          )}
          {status?.total_chunks > 0 && (
            <span className="status-meta">{status.total_chunks.toLocaleString()} chunks indexed</span>
          )}
          {repoId && <span className="status-meta">ID: <code>{repoId}</code></span>}
          {error && <span className="text-error">⚠ {error}</span>}
        </div>
      )}
    </div>
  )
}
