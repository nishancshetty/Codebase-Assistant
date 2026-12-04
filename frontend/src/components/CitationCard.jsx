import { useState } from 'react'

export default function CitationCard({ citation }) {
  const [open, setOpen] = useState(false)

  return (
    <div className="citation-card">
      <div className={`citation-header ${open ? 'open' : ''}`} onClick={() => setOpen(o => !o)}>
        <div>
          <span className="citation-file">{citation.file}</span>
          <span className="citation-lines">lines {citation.start_line}–{citation.end_line}</span>
        </div>
        <span className={`citation-toggle ${open ? 'open' : ''}`}>▼</span>
      </div>
      {open && <pre className="citation-snippet">{citation.snippet}</pre>}
    </div>
  )
}
