<div align="center">

# 🔍 Codebase Q&A Assistant

**Paste a GitHub repo, ask questions in plain English, and get answers with exact file and line citations.**

[![Live Demo](https://img.shields.io/badge/Live%20Demo-Vercel-black?style=for-the-badge&logo=vercel)](https://codebase-assistant-lmm7.vercel.app)
![Python](https://img.shields.io/badge/Python-3.10+-3776AB?style=for-the-badge&logo=python&logoColor=white)
![FastAPI](https://img.shields.io/badge/FastAPI-009688?style=for-the-badge&logo=fastapi&logoColor=white)
![React](https://img.shields.io/badge/React-18-61DAFB?style=for-the-badge&logo=react&logoColor=black)
![ChromaDB](https://img.shields.io/badge/ChromaDB-Vector%20Store-FF6F00?style=for-the-badge)

[Live Demo](https://codebase-assistant-lmm7.vercel.app) · [Features](#-features) · [Architecture](#-architecture) · [Quick Start](#-quick-start) · [Evaluation](#-evaluation-dashboard)

</div>

---

## 📸 Screenshots

### Assistant: ask questions about any repository
![Assistant view](docs/screenshots/assistant.png)

### Cited answers with expandable source snippets
![Cited answer](docs/screenshots/cited-answer.png)

### Evaluation: benchmark your retrieval quality
| Benchmark suite | Results (5/5 passed) |
| :---: | :---: |
| ![Evaluation view](docs/screenshots/evaluation.png) | ![Evaluation results](docs/screenshots/evaluation-results.png) |

---

## ✨ Features

| Feature | Description |
| --- | --- |
| 📎 **Cited answers** | Every answer links to the exact file and line range it came from |
| 🌳 **Syntax-aware chunking** | Tree-sitter splits code at function and class boundaries instead of arbitrary character limits |
| 🧪 **Evaluation dashboard** | Runs a benchmark of test questions and shows a live pass/fail score |
| 🧠 **RAG pipeline** | The LLM only answers from code it actually retrieved, which reduces hallucination |
| 🏠 **Local-first option** | Run fully offline with Ollama and sentence-transformers, no API key needed |
| 🎯 **Confidence and context panel** | See how many chunks were retrieved, the confidence score, and context used per answer |

---

## 🏗 Architecture

```
GitHub Repo
     │
     ▼
 git clone ──► File walker ──► Chunker (tree-sitter / regex fallback)
                                     │
                                     ▼
                               Embedder (OpenAI / local)
                                     │
                                     ▼
                              ChromaDB (vector store)
                                     │
           Question ────────────────►│ Query (cosine similarity)
                                     │
                              Top-5 chunks
                                     │
                              LLM (GPT-4o-mini / Ollama)
                                     │
                              Answer + Citations
```

---

## 🚀 Quick Start

### Prerequisites

- Python 3.10+
- Node.js 18+
- An OpenAI API key **or** [Ollama](https://ollama.com) running locally

### 1. Backend

```bash
cd backend

# Create and activate a virtual environment
python -m venv .venv
source .venv/bin/activate        # Windows: .venv\Scripts\activate

# Install dependencies
pip install -r requirements.txt

# Configure environment
cp .env.example .env
# Edit .env and add your OPENAI_API_KEY

# Start the API server
uvicorn main:app --reload --port 8000
```

API: **http://localhost:8000** · Swagger docs: **http://localhost:8000/docs**

### 2. Frontend

```bash
cd frontend
npm install
npm run dev
```

Open **http://localhost:3000** in your browser.

### 3. Use it

1. Paste a GitHub URL (e.g. `https://github.com/tiangolo/fastapi`) and click **Ingest**.
2. Wait for the status badge to show **Ready** (about 30 seconds for a typical repo).
3. Ask any question and press Enter.
4. Click a citation card to expand the source snippet.

---

## 🦙 Using a Free / Local LLM (No API Key)

Install [Ollama](https://ollama.com), then:

```bash
ollama pull llama3
```

Edit `backend/.env`:

```env
LLM_PROVIDER=local
EMBED_PROVIDER=local        # uses sentence-transformers, no key needed
OLLAMA_MODEL=llama3
```

---

## 🧪 Evaluation Dashboard

The Evaluation tab runs test questions against your indexed repository and checks that each answer contains the **expected keyword** and cites the **expected file**.

Create `backend/eval_suites/<repo_id>.jsonl`, where each line is:

```json
{"question": "Where is the database connection defined?", "expected_keyword": "db", "expected_file": "db.py"}
```

Then click **Run Evaluation**.

> 💡 The repo ID is shown in the UI after ingestion (a 12-character hex string).

---

## 🛠 Tech Stack

| Layer | Technology |
| --- | --- |
| Backend | Python, FastAPI, Uvicorn |
| Chunking | tree-sitter with regex fallback |
| Embeddings | OpenAI `text-embedding-3-small` or `sentence-transformers` |
| Vector DB | ChromaDB (persistent, local) |
| LLM | OpenAI GPT-4o-mini or Ollama (llama3) |
| Frontend | React 18, Vite |
| Deployment | Vercel (frontend), Render (backend), Docker |

---

## 📁 Project Structure

```
Codebase-Assistant/
├── backend/
│   ├── main.py                  # FastAPI entrypoint
│   ├── requirements.txt
│   ├── .env.example
│   ├── api/
│   │   └── routes.py            # HTTP endpoints
│   ├── services/
│   │   ├── ingestion.py         # clone → chunk → embed → store
│   │   ├── chunker.py           # tree-sitter + regex chunker
│   │   ├── embedder.py          # OpenAI / local embeddings
│   │   ├── vector_store.py      # ChromaDB wrapper
│   │   ├── qa.py                # retrieve + LLM answer
│   │   ├── evaluation.py        # benchmark runner
│   │   └── state.py             # in-memory repo status
│   └── eval_suites/
│       └── example.jsonl        # example evaluation questions
├── frontend/
│   └── src/
│       ├── App.jsx
│       └── components/
│           ├── IngestPanel.jsx  # repo URL input + status
│           ├── ChatPanel.jsx    # chat UI + citations
│           ├── CitationCard.jsx # expandable source snippet
│           └── EvalPanel.jsx    # evaluation dashboard
├── Dockerfile
├── render.yaml
└── vercel.json
```

---

## 🗺 Roadmap

- [ ] Multi-repository chat
- [ ] Hybrid search (keyword + vector)
- [ ] Streaming responses
- [ ] Support for more languages in the tree-sitter chunker

---

## 👤 Author

**Nishan C Shetty**
[GitHub](https://github.com/nishancshetty)

---

<div align="center">

If you found this useful, consider giving it a ⭐

</div>

Screenshot setup: create docs/screenshots/ in your repo and rename your files like this:

Your upload	Rename to
Screenshot 10:52:04 (Assistant home)	assistant.png
Screenshot 10:54:29 (cited answer)	cited-answer.png
Screenshot 10:52:12 (Evaluation page)	evaluation.png
Screenshot 10:55:08 (5/5 passed)	evaluation-results.png
