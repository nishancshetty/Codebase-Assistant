package com.codebaseqa.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class EvaluationServiceTest {

    static class StubQaService extends QaService {
        private final String fixedAnswer;
        private final List<Map<String, Object>> fixedCitations;

        StubQaService(ObjectMapper mapper, String fixedAnswer, List<Map<String, Object>> fixedCitations) {
            super(new EmbedderService(WebClient.builder().build(), mapper),
                    new VectorStoreService(mapper),
                    new RepoStateService(),
                    WebClient.builder().build(),
                    mapper);
            this.fixedAnswer = fixedAnswer;
            this.fixedCitations = fixedCitations;
        }

        @Override
        public Map<String, Object> askQuestion(String repoId, String question, int topK) {
            return Map.of("repo_id", repoId, "answer", fixedAnswer, "citations", fixedCitations);
        }
    }

    @Test
    void runsBuiltInEvaluationSuiteAndComputesScore() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        RepoStateService repoState = new RepoStateService();
        repoState.setStatus("repo-test", Map.of("status", "ready", "collection_id", "col-1"));

        QaService qaService = new StubQaService(
                mapper,
                "The main entry point uses config and env error auth.",
                List.of(Map.of("file", "App.java"))
        );
        EvaluationService evalService = new EvaluationService(qaService, repoState, new VectorStoreService(mapper), mapper);

        Map<String, Object> result = evalService.runEvaluation("repo-test");
        assertEquals(5, result.get("total"));
        assertEquals(5, result.get("passed"));
        assertEquals(100.0, result.get("score"));
    }

    @Test
    void failsQuestionWhenKeywordMissing() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        RepoStateService repoState = new RepoStateService();
        repoState.setStatus("repo-test", Map.of("status", "ready", "collection_id", "col-1"));

        QaService qaService = new StubQaService(mapper, "Nothing relevant here.", List.of());
        EvaluationService evalService = new EvaluationService(qaService, repoState, new VectorStoreService(mapper), mapper);

        Map<String, Object> result = evalService.runEvaluation("repo-test");
        assertEquals(5, result.get("total"));
        assertEquals(0, result.get("passed"));
        assertEquals(0.0, result.get("score"));
    }
}
