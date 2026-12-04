import { FileCodeIcon, ExternalLinkIcon } from './Icons'

export default function CitationCard({ citation, isOpen, onToggle }) {
  return (
    <button
      type="button"
      className={`citation-chip ${isOpen ? 'open' : ''}`}
      onClick={onToggle}
      title="Click to inspect source snippet"
    >
      <span className="citation-chip-icon">
        <FileCodeIcon size={13} />
      </span>
      <span className="citation-chip-file">{citation.file}</span>
      <span className="citation-chip-lines">
        {citation.start_line}–{citation.end_line}
      </span>
      <span className="citation-chip-ext">
        <ExternalLinkIcon size={11} />
      </span>
    </button>
  )
}
