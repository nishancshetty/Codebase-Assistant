"""
Chunker Service
Splits source files into meaningful units (functions / classes / blocks)
using tree-sitter where available, falling back to line-window chunking.
"""

import re
from pathlib import Path
from dataclasses import dataclass, field
from typing import Optional


@dataclass
class Chunk:
    file: str
    start_line: int
    end_line: int
    content: str
    language: str = ""
    metadata: dict = field(default_factory=dict)


# Language → tree-sitter grammar package name
LANG_MAP = {
    ".py": "python",
    ".js": "javascript",
    ".ts": "typescript",
    ".jsx": "javascript",
    ".tsx": "typescript",
    ".java": "java",
    ".go": "go",
    ".rs": "rust",
    ".cpp": "cpp",
    ".c": "c",
    ".cs": "c_sharp",
    ".rb": "ruby",
}

# Fallback: regex patterns for function / class boundaries
FUNCTION_PATTERNS = [
    re.compile(r"^(def |class |async def )", re.MULTILINE),   # Python
    re.compile(r"^(function |class |const .+=.*(=>|\{))", re.MULTILINE),  # JS/TS
    re.compile(r"^(public|private|protected|static|func |fn )", re.MULTILINE),  # misc
]

MAX_CHUNK_LINES = 60
MIN_CHUNK_LINES = 3


def _try_treesitter_chunk(source: str, language: str, filepath: str) -> Optional[list[Chunk]]:
    """Attempt tree-sitter based chunking; return None if unavailable."""
    try:
        from tree_sitter import Language, Parser
        import tree_sitter_python as tspython

        lang_mods = {
            "python": "tree_sitter_python",
        }
        if language not in lang_mods:
            return None

        mod = __import__(lang_mods[language], fromlist=["language"])
        LANG = Language(mod.language())
        parser = Parser(LANG)

        tree = parser.parse(bytes(source, "utf-8"))
        lines = source.splitlines()
        chunks = []

        def walk(node):
            if node.type in (
                "function_definition", "async_function_definition",
                "class_definition", "decorated_definition",
                "method_definition", "arrow_function", "function_declaration",
            ):
                start = node.start_point[0]
                end = node.end_point[0]
                if end - start >= MIN_CHUNK_LINES:
                    snippet = "\n".join(lines[start:end + 1])
                    chunks.append(Chunk(
                        file=filepath,
                        start_line=start + 1,
                        end_line=end + 1,
                        content=snippet,
                        language=language,
                    ))
                return  # don't recurse into found node
            for child in node.children:
                walk(child)

        walk(tree.root_node)
        return chunks if chunks else None

    except (ImportError, Exception):
        return None


def _fallback_chunk(lines: list[str], filepath: str, language: str) -> list[Chunk]:
    """
    Regex-guided chunking: start a new chunk at every function/class keyword,
    capped at MAX_CHUNK_LINES. Remaining lines become fixed-window chunks.
    """
    chunks = []
    current_start = 0
    current_lines: list[str] = []

    def flush(end_idx: int):
        nonlocal current_lines, current_start
        if len(current_lines) >= MIN_CHUNK_LINES:
            chunks.append(Chunk(
                file=filepath,
                start_line=current_start + 1,
                end_line=end_idx,
                content="\n".join(current_lines),
                language=language,
            ))
        current_lines = []

    for i, line in enumerate(lines):
        is_boundary = any(p.match(line.lstrip()) for p in FUNCTION_PATTERNS)
        if (is_boundary and current_lines) or len(current_lines) >= MAX_CHUNK_LINES:
            flush(i)
            current_start = i
        current_lines.append(line)

    flush(len(lines))
    return chunks


def chunk_file(filepath: Path, relative_path: str) -> list[Chunk]:
    """Public entry point: chunk one file."""
    try:
        source = filepath.read_text(encoding="utf-8", errors="replace")
    except Exception:
        return []

    lines = source.splitlines()
    if not lines:
        return []

    ext = filepath.suffix.lower()
    language = LANG_MAP.get(ext, ext.lstrip("."))

    # Try tree-sitter first
    ts_chunks = _try_treesitter_chunk(source, language, relative_path)
    if ts_chunks:
        return ts_chunks

    # Fallback
    return _fallback_chunk(lines, relative_path, language)
