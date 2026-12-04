#!/usr/bin/env python3
"""
Quick smoke test – verifies the backend can start and basic imports work.
Run from the backend/ directory: python test_smoke.py
"""

import sys
import importlib

REQUIRED = [
    "fastapi", "uvicorn", "chromadb", "openai", "pydantic", "httpx"
]

OPTIONAL = [
    ("sentence_transformers", "local embeddings"),
    ("tree_sitter", "tree-sitter chunking"),
    ("tree_sitter_python", "Python AST chunking"),
]

print("── Required dependencies ──")
all_ok = True
for pkg in REQUIRED:
    try:
        importlib.import_module(pkg)
        print(f"  ✅ {pkg}")
    except ImportError:
        print(f"  ❌ {pkg}  ← MISSING")
        all_ok = False

print("\n── Optional dependencies ──")
for pkg, label in OPTIONAL:
    try:
        importlib.import_module(pkg)
        print(f"  ✅ {pkg}  ({label})")
    except ImportError:
        print(f"  ⚠  {pkg}  ({label}) – not installed, fallback will be used")

print()
if all_ok:
    print("All required dependencies are installed. Run: uvicorn main:app --reload")
else:
    print("Install missing packages with: pip install -r requirements.txt")
    sys.exit(1)
