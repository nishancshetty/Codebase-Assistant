package com.codebaseqa.controller;

import com.codebaseqa.service.EvaluationService;
import com.codebaseqa.service.IngestionService;
import com.codebaseqa.service.QaService;
import com.codebaseqa.service.RepoStateService;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.logging.Logger;

@RestController
@RequestMapping("/api")
public class ApiController {

    private static final Logger log = Logger.getLogger(ApiController.class.getName());

    private final IngestionService ingestionService;
    private final QaService qaService;
    private final EvaluationService evaluationService;
    private final RepoStateService repoState;

    public ApiController(IngestionService ingestionService, QaService qaService,
                         EvaluationService evaluationService, RepoStateService repoState) {
        this.ingestionService = ingestionService;
        this.qaService = qaService;
        this.evaluationService = evaluationService;
        this.repoState = repoState;
    }

    // ── Request classes with explicit snake_case JSON mapping ─────────────────

    public static class IngestRequest {
        @JsonProperty("repo_url") public String repoUrl;
        @JsonProperty("branch")   public String branch = "main";
    }

    public static class QuestionRequest {
        @JsonProperty("repo_id")  public String repoId;
        @JsonProperty("question") public String question;
        @JsonProperty("top_k")    public int topK = 5;
    }

    public static class EvalRequest {
        @JsonProperty("repo_id") public String repoId;
    }

    // ── Endpoints ─────────────────────────────────────────────────────────────

    @PostMapping("/ingest")
    public ResponseEntity<?> ingest(@RequestBody IngestRequest req) {
        try {
            if (req.repoUrl == null || req.repoUrl.isBlank())
                return ResponseEntity.badRequest().body(Map.of("error", "repo_url is required"));
            Map<String, Object> result = ingestionService.ingestRepo(req.repoUrl, req.branch != null ? req.branch : "main");
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.severe("Ingest failed: " + e.getMessage());
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/status/{repoId}")
    public ResponseEntity<?> status(@PathVariable String repoId) {
        return repoState.getStatus(repoId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/ask")
    public ResponseEntity<?> ask(@RequestBody QuestionRequest req) {
        try {
            if (req.repoId == null || req.question == null)
                return ResponseEntity.badRequest().body(Map.of("error", "repo_id and question are required"));
            Map<String, Object> result = qaService.askQuestion(req.repoId, req.question, req.topK > 0 ? req.topK : 5);
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(404).body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            log.severe("Ask failed: " + e.getMessage());
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/evaluate")
    public ResponseEntity<?> evaluate(@RequestBody EvalRequest req) {
        try {
            if (req.repoId == null)
                return ResponseEntity.badRequest().body(Map.of("error", "repo_id is required"));
            Map<String, Object> result = evaluationService.runEvaluation(req.repoId);
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(404).body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            log.severe("Evaluation failed: " + e.getMessage());
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/health")
    public ResponseEntity<?> health() {
        return ResponseEntity.ok(Map.of("status", "ok"));
    }
}
