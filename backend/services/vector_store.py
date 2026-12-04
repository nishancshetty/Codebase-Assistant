"""
Vector Store Service
Wraps ChromaDB for storing and querying code embeddings.
Falls back gracefully if ChromaDB isn't installed.
"""

import os
from pathlib import Path

CHROMA_DIR = Path(os.getenv("CHROMA_DIR", "chroma_db"))


def _get_client():
    import chromadb
    return chromadb.PersistentClient(path=str(CHROMA_DIR))


def get_or_create_collection(repo_id: str):
    """Return (or create) a ChromaDB collection for a given repo."""
    client = _get_client()
    return client.get_or_create_collection(
        name=f"repo_{repo_id}",
        metadata={"hnsw:space": "cosine"},
    )


def add_chunks(collection, embedded_chunks: list[dict]) -> None:
    """Upsert chunks into the collection in batches."""
    if not embedded_chunks:
        return

    batch_size = 500
    for i in range(0, len(embedded_chunks), batch_size):
        batch = embedded_chunks[i : i + batch_size]
        collection.upsert(
            ids=[c["id"] for c in batch],
            embeddings=[c["embedding"] for c in batch],
            documents=[c["content"] for c in batch],
            metadatas=[c["metadata"] for c in batch],
        )


def query_collection(collection, query_embedding: list[float], top_k: int = 5) -> list[dict]:
    """
    Semantic search: returns top_k results sorted by similarity.
    Each result: {content, file, start_line, end_line, distance}
    """
    results = collection.query(
        query_embeddings=[query_embedding],
        n_results=top_k,
        include=["documents", "metadatas", "distances"],
    )

    hits = []
    for doc, meta, dist in zip(
        results["documents"][0],
        results["metadatas"][0],
        results["distances"][0],
    ):
        hits.append({
            "content": doc,
            "file": meta.get("file", ""),
            "start_line": meta.get("start_line", 0),
            "end_line": meta.get("end_line", 0),
            "score": round(1 - dist, 4),  # cosine distance → similarity
        })
    return hits


def collection_exists(repo_id: str) -> bool:
    """Check whether a collection for this repo already exists."""
    try:
        client = _get_client()
        client.get_collection(f"repo_{repo_id}")
        return True
    except Exception:
        return False
