package com.codebaseqa.service;

import com.codebaseqa.model.SearchHit;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class QaServiceTest {

    private HttpServer mockOllama;
    private final AtomicInteger statusCode = new AtomicInteger(200);
    private final AtomicReference<String> responseBody = new AtomicReference<>("{\"response\":\"ok\"}");

    private final ObjectMapper mapper = new ObjectMapper();
    private RepoStateService repoState;
    private StubVectorStore vectorStore;
    private StubEmbedder embedder;
    private QaService qaService;

    static class StubEmbedder extends EmbedderService {
        StubEmbedder(ObjectMapper mapper) {
            super(WebClient.builder().build(), mapper);
        }
        @Override
        public float[] embedQuery(String query) {
            return new float[]{0.1f, 0.2f};
        }
    }

    static class StubVectorStore extends VectorStoreService {
        String foundCollectionId = null;
        List<SearchHit> hitsToReturn = List.of();

        StubVectorStore(ObjectMapper mapper) {
            super(mapper);
        }
        @Override
        public String findCollectionId(String repoId) {
            return foundCollectionId;
        }
        @Override
        public List<SearchHit> query(String collectionId, float[] queryEmbedding, int topK) {
            return hitsToReturn;
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        mockOllama = HttpServer.create(new InetSocketAddress(0), 0);
        mockOllama.createContext("/api/generate", exchange -> {
            byte[] bytes = responseBody.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(statusCode.get(), bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        mockOllama.createContext("/models/gemini-2.5-flash:generateContent", exchange -> {
            byte[] bytes = responseBody.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(statusCode.get(), bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        mockOllama.start();

        embedder = new StubEmbedder(mapper);
        vectorStore = new StubVectorStore(mapper);
        repoState = new RepoStateService();

        qaService = new QaService(
                embedder,
                vectorStore,
                repoState,
                WebClient.builder().build(),
                mapper
        );
        ReflectionTestUtils.setField(qaService, "llmProvider", "local");
        ReflectionTestUtils.setField(qaService, "ollamaBaseUrl",
                "http://localhost:" + mockOllama.getAddress().getPort());
        ReflectionTestUtils.setField(qaService, "ollamaModel", "qwen2.5-coder:1.5b");
    }

    @AfterEach
    void tearDown() {
        mockOllama.stop(0);
    }

    @Test
    void asksOllamaAndReturnsCitations() {
        repoState.setStatus("repo123", Map.of(
                "status", "ready",
                "collection_id", "col-1"
        ));
        vectorStore.hitsToReturn = List.of(
                SearchHit.builder()
                        .file("src/Main.java")
                        .startLine(10)
                        .endLine(20)
                        .content("public static void main(String[] args) {}")
                        .score(0.95)
                        .build()
        );
        statusCode.set(200);
        responseBody.set("{\"response\":\"Entry point is in src/Main.java lines 10-20.\"}");

        Map<String, Object> result = qaService.askQuestion("repo123", "Where is main?", 5);
        assertEquals("repo123", result.get("repo_id"));
        assertEquals("Entry point is in src/Main.java lines 10-20.", result.get("answer"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> citations = (List<Map<String, Object>>) result.get("citations");
        assertEquals(1, citations.size());
        assertEquals("src/Main.java", citations.get(0).get("file"));
        assertEquals(10, citations.get(0).get("start_line"));
    }

    @Test
    void recoversCollectionFromChromaWhenStateEmpty() {
        vectorStore.foundCollectionId = "col-restored";
        vectorStore.hitsToReturn = List.of();
        statusCode.set(200);
        responseBody.set("{\"response\":\"No context found.\"}");

        Map<String, Object> result = qaService.askQuestion("repo123", "Hi?", 3);
        assertEquals("No context found.", result.get("answer"));
        assertTrue(repoState.getStatus("repo123").isPresent());
    }

    @Test
    void surfacesOllama404ErrorDetails() {
        repoState.setStatus("repo123", Map.of("status", "ready", "collection_id", "col-1"));
        statusCode.set(404);
        responseBody.set("{\"error\":\"model 'missing' not found\"}");

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> qaService.askQuestion("repo123", "q", 5));
        assertTrue(ex.getMessage().contains("404"));
        assertTrue(ex.getMessage().contains("missing"));
    }

    @Test
    void asksGeminiAndReturnsAnswer() {
        repoState.setStatus("repo123", Map.of("status", "ready", "collection_id", "col-1"));
        vectorStore.hitsToReturn = List.of();
        ReflectionTestUtils.setField(qaService, "llmProvider", "gemini");
        ReflectionTestUtils.setField(qaService, "geminiApiKey", "test-key");
        ReflectionTestUtils.setField(qaService, "geminiBaseUrl",
                "http://localhost:" + mockOllama.getAddress().getPort());
        ReflectionTestUtils.setField(qaService, "geminiModel", "gemini-2.5-flash");
        statusCode.set(200);
        responseBody.set("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Gemini answer.\"}]}}]}");

        Map<String, Object> result = qaService.askQuestion("repo123", "Explain", 5);
        assertEquals("Gemini answer.", result.get("answer"));
    }

    @Test
    void throwsIllegalArgumentWhenRepoNotFound() {
        vectorStore.foundCollectionId = null;
        assertThrows(IllegalArgumentException.class,
                () -> qaService.askQuestion("unknown", "Where?", 5));
    }
}
