# Codebase Q&A Assistant 🔍 — Java / Spring Boot Edition

> Paste a GitHub repo link, ask questions in plain English, get answers with **exact file & line citations**.

---

## What Changed (Python → Java)

| Layer | Python (original) | Java (this version) |
|---|---|---|
| Framework | FastAPI + Uvicorn | **Spring Boot 3 + Tomcat** |
| Language | Python 3.10+ | **Java 21** |
| HTTP client | httpx / openai SDK | **WebClient (WebFlux) + OkHttp** |
| Chunking | tree-sitter + regex | **Regex boundary detection** |
| Vector DB | ChromaDB (embedded) | **ChromaDB via REST API** |
| Build tool | pip / requirements.txt | **Maven (pom.xml)** |
| Config | .env / python-dotenv | **application.properties** |

The **frontend is unchanged** (React 18 + Vite).

---

## Architecture

```
GitHub Repo
     │
     ▼
 git clone ──► File walker ──► ChunkerService (regex)
                                     │
                                     ▼
                               EmbedderService (OpenAI / Ollama)
                                     │
                                     ▼
                              ChromaDB REST API  ◄── VectorStoreService
                                     │
           Question ────────────────►│ Query (cosine similarity)
                                     │
                              Top-5 chunks
                                     │
                              QaService → LLM (GPT-4o-mini / Ollama)
                                     │
                              Answer + Citations
```

---

## Quick Start

### Prerequisites

- **Java 21+** (`java -version`)
- **Maven 3.9+** (`mvn -version`)
- **Node.js 18+** (frontend only)
- **ChromaDB** running as a separate process
- An **OpenAI API key** *or* [Ollama](https://ollama.com) running locally

---

### 1 · Start ChromaDB

ChromaDB must run as a separate HTTP server (the Java backend talks to it via REST).

```bash
pip install chromadb
chroma run --host localhost --port 8001 --path ./chroma_db
```

Or via Docker:

```bash
docker run -p 8001:8000 -v $(pwd)/chroma_db:/chroma/chroma chromadb/chroma
```

---

### 2 · Backend setup

```bash
cd backend-java
```

```bash
cp src/main/resources/application.properties src/main/resources/application.properties
# Edit the file and add your OPENAI_API_KEY
nano src/main/resources/application.properties
```

```bash
mvn clean package -DskipTests
```

```bash
java -jar target/codebase-qa-assistant-1.0.0.jar
```

The API is now running at **http://localhost:8000**

---

### 3 · Frontend setup (unchanged)

```bash
cd frontend
npm install
npm run dev
```

Open **http://localhost:3000** in your browser.

---

### 4 · Use it

1. Paste a GitHub URL and click **Ingest**.
2. Wait for the status badge to show **Ready**.
3. Type any question and press Enter.
4. Click on a citation card to expand the source snippet.

---

## Using a Free / Local LLM (No API Key)

Install [Ollama](https://ollama.com), then:

```bash
ollama pull llama3
ollama pull mxbai-embed-large   # local embeddings
```

Edit `src/main/resources/application.properties`:

```properties
app.llm.provider=local
app.embed.provider=local
app.ollama.model=llama3
app.ollama.embed-model=mxbai-embed-large
```

No OpenAI API key required at all.

---

## Project Structure

```
backend-java/
├── pom.xml
├── eval_suites/
│   └── example.jsonl
└── src/main/java/com/codebaseqa/
    ├── CodebaseQaApplication.java      # Spring Boot entry point
    ├── config/
    │   ├── AppConfig.java              # WebClient + CORS beans
    │   └── JacksonConfig.java          # ObjectMapper bean
    ├── controller/
    │   └── ApiController.java          # All HTTP endpoints (/api/*)
    ├── model/
    │   ├── Chunk.java                  # Source code chunk
    │   ├── EmbeddedChunk.java          # Chunk + embedding vector
    │   └── SearchHit.java              # ChromaDB query result
    └── service/
        ├── IngestionService.java       # clone → chunk → embed → store
        ├── ChunkerService.java         # regex-based code chunker
        ├── EmbedderService.java        # OpenAI / Ollama embeddings
        ├── VectorStoreService.java     # ChromaDB REST client
        ├── QaService.java              # RAG: retrieve + LLM answer
        ├── EvaluationService.java      # benchmark runner
        └── RepoStateService.java       # in-memory repo status store
```

---

## API Reference

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/ingest` | `{"repoUrl":"...","branch":"main"}` → ingest repo |
| `GET`  | `/api/status/{repoId}` | Poll ingestion status |
| `POST` | `/api/ask` | `{"repoId":"...","question":"...","topK":5}` → answer |
| `POST` | `/api/evaluate` | `{"repoId":"..."}` → run eval suite |
| `GET`  | `/api/health` | Liveness check |

---

## Tech Stack

| Layer | Technology |
|---|---|
| Backend | Java 21, Spring Boot 3, Maven |
| Chunking | Regex boundary detection |
| Embeddings | OpenAI `text-embedding-3-small` or Ollama |
| Vector DB | ChromaDB (HTTP REST API) |
| LLM | OpenAI GPT-4o-mini or Ollama (llama3) |
| Frontend | React 18, Vite (unchanged) |
