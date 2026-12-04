package com.codebaseqa.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;

/**
 * EvaluationService
 *
 * Loads a JSONL test suite from eval_suites/{repo_id}.jsonl and
 * runs each question through the Q&A pipeline, checking for expected keywords.
 *
 * Each JSONL line:
 *   {"question": "...", "expected_keyword": "...", "expected_file": "..."}
 */
@Service
public class EvaluationService {

    private static final Path EVAL_DIR = Path.of("eval_suites");

    private final QaService qaService;
    private final RepoStateService repoState;
    private final VectorStoreService vectorStore;
    private final ObjectMapper objectMapper;

    @org.springframework.beans.factory.annotation.Autowired
    public EvaluationService(QaService qaService, RepoStateService repoState,
                             VectorStoreService vectorStore, ObjectMapper objectMapper) {
        this.qaService = qaService;
        this.repoState = repoState;
        this.vectorStore = vectorStore;
        this.objectMapper = objectMapper;
    }

    // ── Public API ────────────────────────────────────────────────────────────

    public Map<String, Object> runEvaluation(String repoId) throws Exception {
        Optional<Map<String, Object>> statusOpt = repoState.getStatus(repoId);
        if (statusOpt.isPresent()) {
            if (!"ready".equals(statusOpt.get().get("status"))) {
                throw new IllegalArgumentException("Repo '" + repoId + "' is not ready.");
            }
        } else {
            String existing = vectorStore.findCollectionId(repoId);
            if (existing == null) {
                throw new IllegalArgumentException("Repo '" + repoId + "' not found.");
            }
            repoState.setStatus(repoId, Map.of(
                    "status", "ready",
                    "repo_id", repoId,
                    "collection_id", existing
            ));
        }

        List<Map<String, Object>> suite = loadSuite(repoId);
        List<Map<String, Object>> details = new ArrayList<>();
        int passed = 0;

        for (Map<String, Object> item : suite) {
            String question = (String) item.getOrDefault("question", "");
            boolean ok = false;
            Map<String, Object> result = Map.of("answer", "", "citations", List.of());
            try {
                result = qaService.askQuestion(repoId, question, 5);
                ok = checkAnswer((String) result.get("answer"),
                        (List<?>) result.get("citations"), item);
            } catch (Exception e) {
                result = Map.of("answer", e.getMessage(), "citations", List.of());
            }
            if (ok) passed++;

            String answer = (String) result.get("answer");
            List<?> cits  = (List<?>) result.get("citations");

            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("question",         question);
            detail.put("expected_keyword",  item.getOrDefault("expected_keyword", ""));
            detail.put("expected_file",     item.getOrDefault("expected_file",    ""));
            detail.put("answer",            answer.length() > 300 ? answer.substring(0, 300) : answer);
            detail.put("citations",         cits.stream()
                    .map(c -> ((Map<?,?>) c).get("file")).collect(Collectors.toList()));
            detail.put("passed",            ok);
            details.add(detail);
        }

        int total = suite.size();
        double score = total == 0 ? 0.0 : Math.round(passed * 1000.0 / total) / 10.0;

        return Map.of(
                "total",   total,
                "passed",  passed,
                "score",   score,
                "details", details
        );
    }

    // ── Internal ─────────────────────────────────────────────────────────────

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> loadSuite(String repoId) throws Exception {
        Path custom = EVAL_DIR.resolve(repoId + ".jsonl");
        if (Files.exists(custom)) {
            List<Map<String, Object>> suite = new ArrayList<>();
            try (BufferedReader br = Files.newBufferedReader(custom)) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (!line.isBlank()) {
                        suite.add(objectMapper.readValue(line, Map.class));
                    }
                }
            }
            return suite;
        }

        // Built-in demo fallback
        return List.of(
                Map.of("question", "Where is the main entry point of the application?",
                        "expected_keyword", "main", "expected_file", ""),
                Map.of("question", "How is configuration loaded?",
                        "expected_keyword", "config", "expected_file", ""),
                Map.of("question", "Where are environment variables read?",
                        "expected_keyword", "env", "expected_file", ""),
                Map.of("question", "How are errors handled in this codebase?",
                        "expected_keyword", "error", "expected_file", ""),
                Map.of("question", "Where does authentication happen?",
                        "expected_keyword", "auth", "expected_file", "")
        );
    }

    @SuppressWarnings("unchecked")
    private boolean checkAnswer(String answerText, List<?> citations, Map<String, Object> item) {
        String keyword      = ((String) item.getOrDefault("expected_keyword", "")).toLowerCase();
        String expectedFile = (String) item.getOrDefault("expected_file", "");

        boolean keywordHit = !keyword.isEmpty() && answerText.toLowerCase().contains(keyword);
        boolean fileHit    = expectedFile == null || expectedFile.isBlank()
                || citations.stream().anyMatch(c -> {
                    Object f = ((Map<?,?>) c).get("file");
                    return f != null && f.toString().contains(expectedFile);
                });
        return keywordHit && fileHit;
    }
}
