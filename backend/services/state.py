"""
In-memory repo state store.
Tracks ingestion status so the frontend can poll progress.
"""

from typing import Optional

_store: dict[str, dict] = {}


def set_repo_status(repo_id: str, data: dict) -> None:
    _store[repo_id] = data


def get_repo_status(repo_id: str) -> Optional[dict]:
    return _store.get(repo_id)


def all_repos() -> dict:
    return dict(_store)
