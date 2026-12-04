"""
Ingestion Service
Clones the repo → parses code → chunks by syntax → embeds → stores in ChromaDB
"""

import os
import re
import asyncio
import hashlib
import shutil
import subprocess
from pathlib import Path
from typing import Optional

from services.chunker import chunk_file
from services.embedder import embed_chunks
from services.vector_store import get_or_create_collection, add_chunks
from services.state import set_repo_status

REPOS_DIR = Path("repos")
REPOS_DIR.mkdir(exist_ok=True)

# File extensions we care about
CODE_EXTENSIONS = {
    ".py", ".js", ".ts", ".jsx", ".tsx", ".java", ".go",
    ".rs", ".cpp", ".c", ".h", ".cs", ".rb", ".php",
    ".swift", ".kt", ".scala", ".sh", ".yaml", ".yml",
    ".json", ".toml", ".md",
}

IGNORE_DIRS = {
    ".git", "node_modules", "__pycache__", ".venv", "venv",
    "dist", "build", ".next", "target", "vendor",
}


def _repo_id_from_url(url: str) -> str:
    """Create a stable short ID from a repo URL."""
    return hashlib.md5(url.encode()).hexdigest()[:12]


def _clone_repo(url: str, branch: str, dest: Path) -> None:
    """Git-clone a repo into dest (or pull if already present)."""
    if dest.exists():
        subprocess.run(
            ["git", "-C", str(dest), "pull", "--ff-only"],
            check=True, capture_output=True
        )
    else:
        subprocess.run(
            ["git", "clone", "--depth", "1", "--branch", branch, url, str(dest)],
            check=True, capture_output=True
        )


def _collect_files(repo_path: Path) -> list[Path]:
    """Walk the repo and collect all code files."""
    files = []
    for root, dirs, fnames in os.walk(repo_path):
        dirs[:] = [d for d in dirs if d not in IGNORE_DIRS]
        for fname in fnames:
            fp = Path(root) / fname
            if fp.suffix in CODE_EXTENSIONS:
                files.append(fp)
    return files


async def ingest_repo(repo_url: str, branch: str = "main") -> dict:
    """Main ingestion pipeline."""
    repo_id = _repo_id_from_url(repo_url)
    repo_path = REPOS_DIR / repo_id

    set_repo_status(repo_id, {
        "status": "cloning",
        "repo_url": repo_url,
        "repo_id": repo_id,
        "total_chunks": 0,
    })

    # 1. Clone
    try:
        _clone_repo(repo_url, branch, repo_path)
    except subprocess.CalledProcessError:
        # Try default branch name
        try:
            _clone_repo(repo_url, "master", repo_path)
        except subprocess.CalledProcessError as e:
            raise RuntimeError(f"Could not clone repo: {e.stderr.decode()}")

    set_repo_status(repo_id, {
        "status": "chunking",
        "repo_url": repo_url,
        "repo_id": repo_id,
        "total_chunks": 0,
    })

    # 2. Collect files & chunk
    files = _collect_files(repo_path)
    all_chunks = []
    for fp in files:
        try:
            relative = str(fp.relative_to(repo_path))
            chunks = chunk_file(fp, relative)
            all_chunks.extend(chunks)
        except Exception:
            continue  # skip unreadable files

    # 3. Embed
    set_repo_status(repo_id, {
        "status": "embedding",
        "repo_url": repo_url,
        "repo_id": repo_id,
        "total_chunks": len(all_chunks),
    })

    embedded = await embed_chunks(all_chunks)

    # 4. Store
    collection = get_or_create_collection(repo_id)
    add_chunks(collection, embedded)

    set_repo_status(repo_id, {
        "status": "ready",
        "repo_url": repo_url,
        "repo_id": repo_id,
        "total_chunks": len(all_chunks),
    })

    return {
        "repo_id": repo_id,
        "message": f"Ingested {len(all_chunks)} chunks from {len(files)} files.",
        "total_chunks": len(all_chunks),
    }
