package com.codebaseqa.service;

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

import static org.junit.jupiter.api.Assertions.*;

class EmbedderServiceTest {

    private HttpServer server;
    private EmbedderService embedder;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/models/gemini-embedding-001:batchEmbedContents", exchange -> {
            byte[] bytes = "{\"embeddings\":[{\"values\":[0.25,0.75]}]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        embedder = new EmbedderService(WebClient.builder().build(), new ObjectMapper());
        ReflectionTestUtils.setField(embedder, "embedProvider", "gemini");
        ReflectionTestUtils.setField(embedder, "geminiApiKey", "test-key");
        ReflectionTestUtils.setField(embedder, "geminiBaseUrl", "http://localhost:" + server.getAddress().getPort());
        ReflectionTestUtils.setField(embedder, "geminiEmbedModel", "gemini-embedding-001");
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void embedsTextsWithGeminiBatchEndpoint() {
        List<float[]> vectors = embedder.embedTexts(List.of("hello world"));
        assertEquals(1, vectors.size());
        assertArrayEquals(new float[]{0.25f, 0.75f}, vectors.get(0), 0.0001f);
    }
}
