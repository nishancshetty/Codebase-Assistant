import { useState, useEffect, useRef } from 'react'
import api from '../api'
import { GitHubMarkIcon, GitBranchIcon, CheckIcon } from './Icons'

const STATUS_META = {
  cloning:   { label: 'Cloning repository…', cls: 'working' },
  chunking:  { label: 'Chunking source…',    cls: 'working' },
  embedding: { label: 'Generating vectors…', cls: 'working' },
  ready:     { label: 'Indexed just now',    cls: 'ready'   },
  error:     { label: 'Ingestion failed',    cls: 'error'   },
}

function formatAgo(ts) {
  if (!ts) return 'Indexed'
  const mins = Math.floor((Date.now() - ts) / 60000)
  if (mins < 1) return 'Indexed just now'
  if (mins === 1) return 'Indexed 1m ago'
  return `Indexed ${mins}m ago`
}

export default function IngestPanel({ activeRepo, onIngested, sectionRef, focusOnMount }) {
  const [url, setUrl] = useState(activeRepo?.repoUrl || '')
  const [branch, setBranch] = useState(activeRepo?.branch || 'main')
  const [loading, setLoading] = useState(false)
  const [status, setStatus] = useState(activeRepo ? { status: 'ready', indexedAt: activeRepo.indexedAt } : null)
  const [error, setError] = useState('')
  const urlInputRef = useRef(null)

  useEffect(() => {
    if (focusOnMount) {
      urlInputRef.current?.focus({ preventScroll: true })
    }
  }, [focusOnMount])

  useEffect(() => {
    if (activeRepo) {
      setUrl(activeRepo.repoUrl || '')
      setBranch(activeRepo.branch || 'main')
      setStatus({ status: 'ready', indexedAt: activeRepo.indexedAt })
      setError('')
    } else {
      setStatus(null)
    }
  }, [activeRepo?.repoId])

  async function handleIngest() {
    const trimmed = url.trim()
    if (!trimmed) return
    const normalizedUrl = trimmed.startsWith('http://') || trimmed.startsWith('https://')
      ? trimmed
      : `https://${trimmed}`

    setLoading(true)
    setError('')
    setStatus({ status: 'cloning' })

    try {
      const { data } = await api.post('/api/ingest', {
        repo_url: normalizedUrl,
        branch: branch.trim() || 'main',
      })
      const indexedAt = Date.now()
      setUrl(normalizedUrl)
      setStatus({ status: 'ready', indexedAt })
      onIngested({
        repoId: data.repo_id,
        repoUrl: normalizedUrl,
        branch: branch.trim() || 'main',
        totalChunks: data.total_chunks,
        indexedAt,
      })
    } catch (e) {
      const msg = e?.response?.data?.error || e?.response?.data?.detail || e.message
      setError(msg)
      setStatus({ status: 'error' })
    } finally {
      setLoading(false)
    }
  }

  const meta = status ? STATUS_META[status.status] || STATUS_META.error : null
  const pillText = status?.status === 'ready' ? formatAgo(status.indexedAt) : meta?.label
  const isAlreadyIndexed = Boolean(activeRepo && activeRepo.repoUrl === url.trim() && status?.status === 'ready')

  return (
    <section ref={sectionRef} className="step-card">
      <div className="step-card-head">
        <div className="step-title-group">
          <div className="step-badge">1</div>
          <div>
            <div className="step-title">Repository source</div>
            <div className="step-desc">Connect a public or private GitHub repository.</div>
          </div>
        </div>

        {meta && (
          <span className={`status-pill ${meta.cls}`}>
            {status.status === 'ready' && <CheckIcon size={13} />}
            {loading && <span className="spinner dark" />}
            <span>{pillText}</span>
          </span>
        )}
      </div>

      <div className="ingest-body">
        <div className="ingest-grid">
          <div className="field-col grow">
            <label className="field-label">GITHUB REPOSITORY</label>
            <div className="input-box">
              <span className="input-box-icon">
                <GitHubMarkIcon size={16} />
              </span>
              <input
                ref={urlInputRef}
                type="url"
                placeholder="https://github.com/owner/repository"
                value={url}
                onChange={e => setUrl(e.target.value)}
                onKeyDown={e => e.key === 'Enter' && !loading && handleIngest()}
                disabled={loading}
              />
            </div>
          </div>

          <div className="field-col branch">
            <label className="field-label">BRANCH</label>
            <div className="input-box">
              <span className="input-box-icon">
                <GitBranchIcon size={15} />
              </span>
              <input
                type="text"
                placeholder="main"
                value={branch}
                onChange={e => setBranch(e.target.value)}
                onKeyDown={e => e.key === 'Enter' && !loading && handleIngest()}
                disabled={loading}
              />
            </div>
          </div>

          <button
            className="btn-brand"
            onClick={handleIngest}
            disabled={loading || !url.trim()}
          >
            {loading ? (
              <>
                <span className="spinner" />
                <span>Indexing…</span>
              </>
            ) : isAlreadyIndexed ? (
              <>
                <CheckIcon size={15} />
                <span>Re-index</span>
              </>
            ) : (
              <span>Ingest</span>
            )}
          </button>
        </div>

        {error && <div className="ingest-error-bar">⚠ {error}</div>}
      </div>
    </section>
  )
}
