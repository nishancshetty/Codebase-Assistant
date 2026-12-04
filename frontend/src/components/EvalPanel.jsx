import { useState } from 'react'
import axios from 'axios'
import { FlaskEvalIcon } from './Icons'

export default function EvalPanel({ repoId, onEvalCount }) {
  const [loading, setLoading] = useState(false)
  const [result, setResult] = useState(null)
  const [error, setError] = useState('')

  async function runEval() {
    if (!repoId) return
    setLoading(true)
    setError('')
    setResult(null)
    try {
      const { data } = await axios.post('/api/evaluate', { repo_id: repoId })
      setResult(data)
      if (data?.total && onEvalCount) onEvalCount(data.total)
    } catch (e) {
      setError(e?.response?.data?.error || e?.response?.data?.detail || e.message)
    } finally {
      setLoading(false)
    }
  }

  const scoreColor = !result
    ? 'var(--brand)'
    : result.score >= 70
      ? 'var(--green-text)'
      : result.score >= 40
        ? 'var(--amber)'
        : 'var(--red)'

  return (
    <section className="step-card">
      <div className="step-card-head">
        <div className="step-title-group">
          <div className="step-badge">
            <FlaskEvalIcon size={14} />
          </div>
          <div>
            <div className="step-title">Evaluation benchmark</div>
            <div className="step-desc">
              Runs test questions against the indexed repository and checks keyword &amp; file citations.
            </div>
          </div>
        </div>

        <button className="btn-brand" onClick={runEval} disabled={!repoId || loading}>
          {loading ? (
            <>
              <span className="spinner" />
              <span>Running…</span>
            </>
          ) : (
            <span>▶ Run Evaluation</span>
          )}
        </button>
      </div>

      <div className="eval-body">
        {!repoId && (
          <div className="qa-empty">
            <div className="qa-empty-title">No repository indexed</div>
            <div className="qa-empty-sub">
              Ingest a GitHub repository in step 1 to run the evaluation suite.
            </div>
          </div>
        )}

        {error && <div className="ingest-error-bar">⚠ {error}</div>}

        {result && (
          <>
            <div className="score-banner">
              <div>
                <div className="score-big" style={{ color: scoreColor }}>
                  {result.score}%
                </div>
                <div className="score-sub">
                  {result.passed} / {result.total} passed
                </div>
              </div>
              <div className="meter-track" style={{ flex: 1 }}>
                <div
                  className="meter-fill"
                  style={{ width: `${result.score}%`, background: scoreColor }}
                />
              </div>
            </div>

            <div style={{ overflowX: 'auto' }}>
              <table className="eval-table">
                <thead>
                  <tr>
                    <th>#</th>
                    <th>Question</th>
                    <th>Keyword</th>
                    <th>Files cited</th>
                    <th>Answer preview</th>
                    <th style={{ textAlign: 'center' }}>Pass</th>
                  </tr>
                </thead>
                <tbody>
                  {result.details.map((row, i) => (
                    <tr key={i}>
                      <td style={{ color: 'var(--text-muted)', fontWeight: 600 }}>{i + 1}</td>
                      <td>{row.question}</td>
                      <td>
                        <span className="kw-tag">{row.expected_keyword}</span>
                      </td>
                      <td>
                        {row.citations.length > 0 ? (
                          row.citations.map((f, j) => (
                            <div key={j} className="file-mono">
                              {f}
                            </div>
                          ))
                        ) : (
                          <span style={{ color: 'var(--text-muted)' }}>—</span>
                        )}
                      </td>
                      <td style={{ maxWidth: 280, color: 'var(--text-body)', fontSize: 12.5 }}>
                        {row.answer}
                      </td>
                      <td style={{ textAlign: 'center', fontSize: 15 }}>
                        {row.passed ? '✅' : '❌'}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </>
        )}
      </div>
    </section>
  )
}
