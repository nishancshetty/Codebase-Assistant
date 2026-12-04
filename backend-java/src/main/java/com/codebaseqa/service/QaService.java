package com.codebaseqa.service;

import com.codebaseqa.model.SearchHit;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.*;
import java.util.stream.Collectors;

/**
 * QaService
 *
 * Retrieval-Augmented Generation:
 *   1. Embed the question
 *   2. Retrieve top-k similar chunks from ChromaDB
 *   3. Send context + question to LLM
 *   4. Return answer + citations
 */
@Service
public class QaService {

    private static final java.util.logging.Logger log = java.util.logging.Logger.getLogger(QaService.class.getName());

    private final EmbedderService embedder;
    private final VectorStoreService vectorStore;
    private final RepoStateService repoState;
    private final WebClient webClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public QaService(EmbedderService embedder, VectorStoreService vectorStore,
                     RepoStateService repoState, WebClient webClient, ObjectMapper objectMapper) {
        this.embedder = embedder;
        this.vectorStore = vectorStore;
        this.repoState = repoState;
        this.webClient = webClient;
        this.objectMapper = objectMapper;
    }

    @Value("${app.llm.provider:openai}")
    private String llmProvider;

    @Value("${app.openai.api-key:}")
    private String openAiKey;

    @Value("${app.openai.llm-model:gpt-4o-mini}")
    private String openAiModel;

    @Value("${app.ollama.base-url:http://localhost:11434}")
    private String ollamaBaseUrl;

    @Value("${app.ollama.model:llama3}")
    private String ollamaModel;

    @Value("${app.gemini.api-key:}")
    private String geminiApiKey;

    @Value("${app.gemini.base-url:https://generativelanguage.googleapis.com/v1beta}")
    private String geminiBaseUrl;

    @Value("${app.gemini.llm-model:gemini-2.5-flash}")
    private String geminiModel;

    private static final String SYSTEM_PROMPT = """
            You are an expert code assistant. Answer questions about the given codebase.
            Use ONLY the provided code context. Be concise and precise.
            Reference specific files and line numbers when relevant.
            If the context doesn't contain enough information, say so clearly.
            """;

    // ── Public API ────────────────────────────────────────────────────────────

    public Map<String, Object> askQuestion(String repoId, String question, int topK) {
        String collectionId = resolveCollectionId(repoId);

        // 1. Embed question
        float[] qEmbedding = embedder.embedQuery(question);

        // 2. Retrieve top-k chunks
        List<SearchHit> hits = vectorStore.query(collectionId, qEmbedding, topK);

        // 3. Build context
        String context = buildContext(hits);

        // 4. Generate answer
        String answer;
        if ("local".equalsIgnoreCase(llmProvider)) {
            answer = askOllama(question, context);
        } else if ("gemini".equalsIgnoreCase(llmProvider)) {
            answer = askGemini(question, context);
        } else {
            answer = askOpenAi(question, context);
        }

        // 5. Build citation objects
        List<Map<String, Object>> citations = hits.stream().map(h -> {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("file",       h.getFile());
            c.put("start_line", h.getStartLine());
            c.put("end_line",   h.getEndLine());
            String snippet = h.getContent().length() > 300
                    ? h.getContent().substring(0, 300) + "..."
                    : h.getContent();
            c.put("snippet", snippet);
            return c;
        }).collect(Collectors.toList());

        return Map.of(
                "repo_id",   repoId,
                "answer",    answer,
                "citations", citations
        );
    }

    private String resolveCollectionId(String repoId) {
        Optional<Map<String, Object>> statusOpt = repoState.getStatus(repoId);
        if (statusOpt.isPresent()) {
            Map<String, Object> status = statusOpt.get();
            if (!"ready".equals(status.get("status"))) {
                throw new IllegalArgumentException("Repo '" + repoId + "' is still being processed.");
            }
            return (String) status.get("collection_id");
        }
        String existing = vectorStore.findCollectionId(repoId);
        if (existing != null) {
            repoState.setStatus(repoId, Map.of(
                    "status", "ready",
                    "repo_id", repoId,
                    "collection_id", existing
            ));
            return existing;
        }
        throw new IllegalArgumentException(
                "Repo '" + repoId + "' is not ingested yet. Please POST /api/ingest first.");
    }

    // ── Context builder ───────────────────────────────────────────────────────

    private String buildContext(List<SearchHit> hits) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < hits.size(); i++) {
            SearchHit h = hits.get(i);
            sb.append("--- [").append(i + 1).append("] ")
              .append(h.getFile())
              .append(" (lines ").append(h.getStartLine()).append("-").append(h.getEndLine()).append(")\n")
              .append(h.getContent()).append("\n\n");
        }
        return sb.toString();
    }

    // ── OpenAI ────────────────────────────────────────────────────────────────

    private String askOpenAi(String question, String context) {
        try {
            String userMsg = "CODEBASE CONTEXT:\n" + context + "\n\nQUESTION: " + question;

            ObjectNode body = objectMapper.createObjectNode();
            body.put("model", openAiModel);
            body.put("temperature", 0.1);
            ArrayNode messages = body.putArray("messages");
            messages.addObject().put("role", "system").put("content", SYSTEM_PROMPT);
            messages.addObject().put("role", "user").put("content", userMsg);

            String resp = webClient.post()
                    .uri("https://api.openai.com/v1/chat/completions")
                    .header("Authorization", "Bearer " + openAiKey)
                    .header("Content-Type", "application/json")
                    .bodyValue(body.toString())
                    .retrieve()
                    .bodyToMono(String.class)
                    .block();

            JsonNode root = objectMapper.readTree(resp);
            return root.get("choices").get(0).get("message").get("content").asText();
        } catch (Exception e) {
            throw new RuntimeException("OpenAI LLM call failed: " + e.getMessage(), e);
        }
    }

    // ── Ollama ────────────────────────────────────────────────────────────────

    private String askOllama(String question, String context) {
        try {
            String prompt = SYSTEM_PROMPT + "\n\nCODEBASE CONTEXT:\n" + context + "\n\nQUESTION: " + question;

            ObjectNode body = objectMapper.createObjectNode();
            body.put("model", ollamaModel);
            body.put("prompt", prompt);
            body.put("stream", false);

            String resp = webClient.post()
                    .uri(ollamaBaseUrl + "/api/generate")
                    .header("Content-Type", "application/json")
                    .bodyValue(body.toString())
                    .retrieve()
                    .onStatus(status -> status.isError(), clientResp ->
                            clientResp.bodyToMono(String.class).defaultIfEmpty("")
                                    .map(errBody -> new RuntimeException(
                                            "Ollama HTTP " + clientResp.statusCode().value() + ": " + errBody)))
                    .bodyToMono(String.class)
                    .block();

            JsonNode root = objectMapper.readTree(resp);
            return root.get("response").asText();
        } catch (Exception e) {
            throw new RuntimeException("Ollama LLM call failed: " + e.getMessage(), e);
        }
    }

    // ── Gemini ────────────────────────────────────────────────────────────────

    private String askGemini(String question, String context) {
        if (geminiApiKey == null || geminiApiKey.isBlank()) {
            throw new RuntimeException("GEMINI_API_KEY is not set. Create a free key at https://aistudio.google.com/");
        }
        try {
            String userMsg = "CODEBASE CONTEXT:\n" + context + "\n\nQUESTION: " + question;

            ObjectNode body = objectMapper.createObjectNode();
            ObjectNode sysInst = body.putObject("systemInstruction");
            sysInst.putArray("parts").addObject().put("text", SYSTEM_PROMPT);
            ArrayNode contents = body.putArray("contents");
            ObjectNode userContent = contents.addObject();
            userContent.put("role", "user");
            userContent.putArray("parts").addObject().put("text", userMsg);
            body.putObject("generationConfig").put("temperature", 0.1);

            String resp = webClient.post()
                    .uri(geminiBaseUrl + "/models/" + geminiModel + ":generateContent?key=" + geminiApiKey)
                    .header("Content-Type", "application/json")
                    .bodyValue(body.toString())
                    .retrieve()
                    .onStatus(status -> status.isError(), clientResp ->
                            clientResp.bodyToMono(String.class).defaultIfEmpty("")
                                    .map(errBody -> new RuntimeException(
                                            "Gemini HTTP " + clientResp.statusCode().value() + ": " + errBody)))
                    .bodyToMono(String.class)
                    .block();

            JsonNode root = objectMapper.readTree(resp);
            return root.get("candidates").get(0).get("content").get("parts").get(0).get("text").asText();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Gemini LLM call failed: " + e.getMessage(), e);
        }
    }

    // helper: Jackson readTree without checked exception in lambda
    private com.fasterxml.jackson.databind.JsonNode readTree(String json) {
        try { return objectMapper.readTree(json); } catch (Exception e) { throw new RuntimeException(e); }
    }
}
