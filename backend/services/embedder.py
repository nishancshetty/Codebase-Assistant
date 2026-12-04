"""
Embedder Service
Converts text chunks into vector embeddings.
Supports: OpenAI, Sentence-Transformers (local/offline).
"""

import os
import asyncio
from typing import Any
from services.chunker import Chunk


EMBED_PROVIDER = os.getenv("EMBED_PROVIDER", "openai")  # "openai" | "local"
OPENAI_MODEL   = os.getenv("OPENAI_EMBED_MODEL", "text-embedding-3-small")
LOCAL_MODEL    = os.getenv("LOCAL_EMBED_MODEL", "all-MiniLM-L6-v2")

_local_model = None   # lazy-loaded sentence-transformer


def _get_local_model():
    global _local_model
    if _local_model is None:
        from sentence_transformers import SentenceTransformer
        _local_model = SentenceTransformer(LOCAL_MODEL)
    return _local_model


async def _embed_openai(texts: list[str]) -> list[list[float]]:
    import openai
    client = openai.AsyncOpenAI(api_key=os.environ["OPENAI_API_KEY"])

    # OpenAI allows up to 2048 inputs per call; batch just in case
    batch_size = 500
    results: list[list[float]] = []
    for i in range(0, len(texts), batch_size):
        batch = texts[i : i + batch_size]
        resp = await client.embeddings.create(input=batch, model=OPENAI_MODEL)
        results.extend([d.embedding for d in resp.data])
    return results


async def _embed_local(texts: list[str]) -> list[list[float]]:
    loop = asyncio.get_event_loop()
    model = _get_local_model()
    embeddings = await loop.run_in_executor(
        None, lambda: model.encode(texts, show_progress_bar=False).tolist()
    )
    return embeddings


async def embed_texts(texts: list[str]) -> list[list[float]]:
    """Embed a list of raw strings and return float vectors."""
    if not texts:
        return []
    if EMBED_PROVIDER == "local":
        return await _embed_local(texts)
    return await _embed_openai(texts)


async def embed_chunks(chunks: list[Chunk]) -> list[dict]:
    """
    Embed each chunk's content and return a list of dicts ready
    for the vector store: {id, content, embedding, metadata}.
    """
    texts = [c.content for c in chunks]
    vectors = await embed_texts(texts)

    embedded = []
    for i, (chunk, vector) in enumerate(zip(chunks, vectors)):
        embedded.append({
            "id": f"{chunk.file}:{chunk.start_line}:{chunk.end_line}:{i}",
            "content": chunk.content,
            "embedding": vector,
            "metadata": {
                "file": chunk.file,
                "start_line": chunk.start_line,
                "end_line": chunk.end_line,
                "language": chunk.language,
            },
        })
    return embedded


async def embed_query(query: str) -> list[float]:
    """Embed a single query string."""
    vectors = await embed_texts([query])
    return vectors[0]
