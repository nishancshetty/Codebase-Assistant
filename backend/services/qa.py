"""
Q&A Service
Retrieves relevant chunks and uses an LLM to generate a cited answer.
"""

import os
from services.embedder import embed_query
from services.vector_store import get_or_create_collection, query_collection, collection_exists
from services.state import get_repo_status

LLM_PROVIDER = os.getenv("LLM_PROVIDER", "openai")   # "openai" | "local"
OPENAI_MODEL  = os.getenv("OPENAI_LLM_MODEL", "gpt-4o-mini")

SYSTEM_PROMPT = """You are a codebase expert assistant. You will be given excerpts from a codebase
and a question. Answer ONLY based on the provided code excerpts.
Be specific: mention exact file names and line numbers when relevant.
If the answer cannot be determined from the given code, say so clearly.
Format your answer in plain, clear English. Do not make up any code that isn't shown."""


def _build_context(hits: list[dict]) -> str:
    parts = []
    for h in hits:
        header = f"[{h['file']} lines {h['start_line']}-{h['end_line']}]"
        parts.append(f"{header}\n```\n{h['content']}\n```")
    return "\n\n".join(parts)


async def _ask_openai(question: str, context: str) -> str:
    import openai
    client = openai.AsyncOpenAI(api_key=os.environ["OPENAI_API_KEY"])

    messages = [
        {"role": "system", "content": SYSTEM_PROMPT},
        {
            "role": "user",
            "content": f"Code context:\n{context}\n\nQuestion: {question}",
        },
    ]
    resp = await client.chat.completions.create(
        model=OPENAI_MODEL,
        messages=messages,
        temperature=0.1,
        max_tokens=1024,
    )
    return resp.choices[0].message.content.strip()


async def _ask_local(question: str, context: str) -> str:
    """
    Fallback: use a local LLM via Ollama HTTP API.
    Set OLLAMA_MODEL env var (default: llama3).
    """
    import httpx
    model = os.getenv("OLLAMA_MODEL", "llama3")
    prompt = (
        f"{SYSTEM_PROMPT}\n\nCode context:\n{context}\n\nQuestion: {question}\n\nAnswer:"
    )
    async with httpx.AsyncClient(timeout=120) as client:
        resp = await client.post(
            "http://localhost:11434/api/generate",
            json={"model": model, "prompt": prompt, "stream": False},
        )
        return resp.json()["response"].strip()


async def ask_question(repo_id: str, question: str, top_k: int = 5) -> dict:
    """Main Q&A pipeline: embed question → retrieve → generate answer."""

    # Guard: repo must be ingested
    status = get_repo_status(repo_id)
    if not status or status.get("status") != "ready":
        raise ValueError(f"Repo '{repo_id}' is not ingested yet. Please /api/ingest first.")

    # 1. Embed the question
    q_embedding = await embed_query(question)

    # 2. Retrieve top-k chunks
    collection = get_or_create_collection(repo_id)
    hits = query_collection(collection, q_embedding, top_k=top_k)

    # 3. Build context string
    context = _build_context(hits)

    # 4. Generate answer
    if LLM_PROVIDER == "local":
        answer = await _ask_local(question, context)
    else:
        answer = await _ask_openai(question, context)

    # 5. Build citation objects
    citations = [
        {
            "file": h["file"],
            "start_line": h["start_line"],
            "end_line": h["end_line"],
            "snippet": h["content"][:300] + ("..." if len(h["content"]) > 300 else ""),
        }
        for h in hits
    ]

    return {
        "repo_id": repo_id,
        "answer": answer,
        "citations": citations,
    }
