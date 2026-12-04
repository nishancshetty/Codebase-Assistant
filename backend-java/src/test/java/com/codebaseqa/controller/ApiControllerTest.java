package com.codebaseqa.controller;

import com.codebaseqa.service.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ApiControllerTest {

    private MockMvc mockMvc;
    private RepoStateService repoState;

    @BeforeEach
    void setUp() {
        ObjectMapper mapper = new ObjectMapper();
        EmbedderService embedder = new EmbedderService(WebClient.builder().build(), mapper);
        VectorStoreService vectorStore = new VectorStoreService(mapper);
        repoState = new RepoStateService();

        IngestionService ingestionService = new IngestionService(new ChunkerService(), embedder, vectorStore, repoState) {
            @Override
            public Map<String, Object> ingestRepo(String repoUrl, String branch) {
                return Map.of("repo_id", "abc123", "message", "ok", "total_chunks", 10);
            }
        };

        QaService qaService = new QaService(embedder, vectorStore, repoState, WebClient.builder().build(), mapper) {
            @Override
            public Map<String, Object> askQuestion(String repoId, String question, int topK) {
                return Map.of("repo_id", repoId, "answer", "It works well.", "citations", List.of());
            }
        };

        EvaluationService evaluationService = new EvaluationService(qaService, repoState, vectorStore, mapper) {
            @Override
            public Map<String, Object> runEvaluation(String repoId) {
                return Map.of("total", 1, "passed", 1, "score", 100.0, "details", List.of());
            }
        };

        ApiController controller = new ApiController(ingestionService, qaService, evaluationService, repoState);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void healthEndpointReturnsOk() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));
    }

    @Test
    void ingestAcceptsSnakeCasePayload() throws Exception {
        mockMvc.perform(post("/api/ingest")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"repo_url\":\"https://github.com/org/repo\",\"branch\":\"main\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repo_id").value("abc123"))
                .andExpect(jsonPath("$.total_chunks").value(10));
    }

    @Test
    void ingestRejectsBlankRepoUrl() throws Exception {
        mockMvc.perform(post("/api/ingest")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"repo_url\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void askAcceptsSnakeCasePayload() throws Exception {
        mockMvc.perform(post("/api/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"repo_id\":\"abc123\",\"question\":\"How does it work?\",\"top_k\":5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("It works well."));
    }

    @Test
    void statusReturns404WhenMissing() throws Exception {
        mockMvc.perform(get("/api/status/missing"))
                .andExpect(status().isNotFound());
    }
}
