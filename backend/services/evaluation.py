"""
Evaluation Service
Loads a JSONL test suite and runs each question through the Q&A pipeline,
checking if the expected answer keyword appears in the response.
"""

import json
from pathlib import Path
from services.qa import ask_question
from services.state import get_repo_status

EVAL_DIR = Path("eval_suites")
EVAL_DIR.mkdir(exist_ok=True)


def _load_suite(repo_id: str) -> list[dict]:
    """
    Load evaluation suite from eval_suites/{repo_id}.jsonl
    Each line: {"question": "...", "expected_keyword": "...", "expected_file": "..."}
    Falls back to a built-in demo suite.
    """
    custom = EVAL_DIR / f"{repo_id}.jsonl"
    if custom.exists():
        with open(custom) as f:
            return [json.loads(l) for l in f if l.strip()]

    # Demo fallback suite (generic questions)
    return [
        {
            "question": "Where is the main entry point of the application?",
            "expected_keyword": "main",
            "expected_file": None,
        },
        {
            "question": "How is configuration loaded?",
            "expected_keyword": "config",
            "expected_file": None,
        },
        {
            "question": "Where are environment variables read?",
            "expected_keyword": "env",
            "expected_file": None,
        },
        {
            "question": "How are errors handled in this codebase?",
            "expected_keyword": "error",
            "expected_file": None,
        },
        {
            "question": "Where does authentication happen?",
            "expected_keyword": "auth",
            "expected_file": None,
        },
    ]


def _check_answer(answer_text: str, citations: list, item: dict) -> bool:
    """Return True if the answer satisfies the expected criteria."""
    keyword = item.get("expected_keyword", "").lower()
    expected_file = item.get("expected_file", "")

    keyword_hit = keyword and keyword in answer_text.lower()
    file_hit = (
        not expected_file  # no file constraint
        or any(expected_file in c["file"] for c in citations)
    )
    return keyword_hit and file_hit


async def run_evaluation(repo_id: str) -> dict:
    """Run all evaluation questions and return a scorecard."""
    status = get_repo_status(repo_id)
    if not status or status.get("status") != "ready":
        raise ValueError(f"Repo '{repo_id}' is not ready for evaluation.")

    suite = _load_suite(repo_id)
    details = []
    passed = 0

    for item in suite:
        try:
            result = await ask_question(repo_id, item["question"], top_k=5)
            ok = _check_answer(result["answer"], result["citations"], item)
        except Exception as e:
            ok = False
            result = {"answer": str(e), "citations": []}

        if ok:
            passed += 1

        details.append({
            "question": item["question"],
            "expected_keyword": item.get("expected_keyword", ""),
            "expected_file": item.get("expected_file", ""),
            "answer": result["answer"][:300],
            "citations": [c["file"] for c in result["citations"]],
            "passed": ok,
        })

    total = len(suite)
    score = round(passed / total * 100, 1) if total else 0.0

    return {
        "total": total,
        "passed": passed,
        "score": score,
        "details": details,
    }
