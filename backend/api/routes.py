"""
API Routes - all HTTP endpoints live here
"""

from fastapi import APIRouter, HTTPException, BackgroundTasks
from pydantic import BaseModel
from typing import Optional
from services.ingestion import ingest_repo
from services.qa import ask_question
from services.evaluation import run_evaluation
from services.state import get_repo_status

router = APIRouter()


# ── Request / Response Models ────────────────────────────────────────────────

class IngestRequest(BaseModel):
    repo_url: str          # e.g. https://github.com/owner/repo
    branch: Optional[str] = "main"

class IngestResponse(BaseModel):
    repo_id: str
    message: str
    total_chunks: int

class QuestionRequest(BaseModel):
    repo_id: str
    question: str
    top_k: Optional[int] = 5

class Citation(BaseModel):
    file: str
    start_line: int
    end_line: int
    snippet: str

class QuestionResponse(BaseModel):
    answer: str
    citations: list[Citation]
    repo_id: str

class EvalRequest(BaseModel):
    repo_id: str

class EvalResult(BaseModel):
    total: int
    passed: int
    score: float
    details: list[dict]


# ── Endpoints ────────────────────────────────────────────────────────────────

@router.post("/ingest", response_model=IngestResponse)
async def ingest(req: IngestRequest, background_tasks: BackgroundTasks):
    """Clone a GitHub repo, chunk it, embed it, and store in vector DB."""
    try:
        result = await ingest_repo(req.repo_url, req.branch)
        return result
    except Exception as e:
        raise HTTPException(status_code=500, detail=str(e))


@router.get("/status/{repo_id}")
async def status(repo_id: str):
    """Check if a repo has been ingested."""
    info = get_repo_status(repo_id)
    if not info:
        raise HTTPException(status_code=404, detail="Repo not found. Please ingest first.")
    return info


@router.post("/ask", response_model=QuestionResponse)
async def ask(req: QuestionRequest):
    """Answer a question about an ingested codebase."""
    try:
        result = await ask_question(req.repo_id, req.question, req.top_k)
        return result
    except ValueError as e:
        raise HTTPException(status_code=404, detail=str(e))
    except Exception as e:
        raise HTTPException(status_code=500, detail=str(e))


@router.post("/evaluate", response_model=EvalResult)
async def evaluate(req: EvalRequest):
    """Run the Q&A evaluation suite on an ingested repo."""
    try:
        result = await run_evaluation(req.repo_id)
        return result
    except ValueError as e:
        raise HTTPException(status_code=404, detail=str(e))
    except Exception as e:
        raise HTTPException(status_code=500, detail=str(e))


@router.get("/health")
async def health():
    return {"status": "ok"}
