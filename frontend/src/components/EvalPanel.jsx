import { useState } from 'react'
import axios from 'axios'

export default function EvalPanel({ repoId }) {
  const [loading, setLoading] = useState(false)
  const [result, setResult]   = useState(null)
  const [error, setError]     = useState('')

  async function runEval() {
    if (!repoId) return
    setLoading(true); setError(''); setResult(null)
    try {
      const { data } = await axios.post('/api/evaluate', { repo_id: repoId })
      setResult(data)
    } catch (e) {
      setError(e?.response?.data?.error || e?.response?.data?.detail || e.message)
    } finally {
      setLoading(false)
    }
  }

  const scoreColor = !result ? 'var(--accent)'
    : result.score >= 70 ? 'var(--green)'
    : result.score >= 40 ? 'var(--yellow)'
    : 'var(--red)'

  return (
    <div className="card">
      <div className="card-header">
        <div className="card-step">📊</div>
        <div className="card-title">Evaluation Dashboard</div>
      </div>

      <p className="eval-desc">
        Runs a suite of test questions against the ingested codebase and measures retrieval accuracy.
        Add custom questions in <code>eval_suites/&lt;repo_id&gt;.jsonl</code>.
      </p>

      <button className="btn btn-primary" onClick={runEval} disabled={!repoId || loading}>
        {loading ? <><span className="spinner" /> Running…</> : '▶ Run Evaluation'}
      </button>

      {!repoId && <div className="text-error" style={{ marginTop: 10 }}>Ingest a repository first.</div>}
      {error && <div className="text-error" style={{ marginTop: 10 }}>⚠ {error}</div>}

      {result && (
        <>
          <div className="score-box" style={{ marginTop: 20 }}>
            <div>
              <div className="score-num" style={{ color: scoreColor }}>{result.score}%</div>
              <div className="score-label">{result.passed} / {result.total} passed</div>
            </div>
            <div className="progress-bar-wrap">
              <div className="progress-bar" style={{ width: `${result.score}%`, background: scoreColor }} />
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
                    <td style={{ color: 'var(--text2)', fontWeight: 600 }}>{i + 1}</td>
                    <td>{row.question}</td>
                    <td><span className="kw-code">{row.expected_keyword}</span></td>
                    <td>
                      {row.citations.length > 0
                        ? row.citations.map((f, j) => <div key={j} style={{ fontFamily: 'JetBrains Mono, monospace', fontSize: 11, color: 'var(--cyan)' }}>{f}</div>)
                        : <span style={{ color: 'var(--text2)' }}>—</span>}
                    </td>
                    <td className="answer-cell">{row.answer}</td>
                    <td className="pass-cell">{row.passed ? '✅' : '❌'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
    </div>
  )
}
