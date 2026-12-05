package com.codebaseqa.service;

import com.codebaseqa.model.SearchHit;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * QaService
 *
 * Retrieval-Augmented Generation:
 *   1. Embed the question
 *   2. Retrieve top-k similar chunks from vector store
 *   3. Send context + question to LLM
 *   4. Return answer + citations
 */
@Service
public class QaService {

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

    @Value("${app.openai.base-url:https://api.openai.com/v1}")
    private String openAiBaseUrl;

    @Value("${app.openai.llm-model:gpt-4o-mini}")
    private String openAiModel;

    @Value("${app.groq.api-key:}")
    private String groqApiKey;

    @Value("${app.groq.base-url:https://api.groq.com/openai/v1}")
    private String groqBaseUrl;

    @Value("${app.groq.model:openai/gpt-oss-20b}")
    private String groqModel;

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

    private long rateLimitBackoffMs = 5000;
    private static final int MAX_CONTEXT_CHUNK_CHARS = 3000;
    private static final java.util.regex.Pattern RETRY_AFTER_SECONDS =
            java.util.regex.Pattern.compile("try again in ([0-9]+(?:\\.[0-9]+)?)s");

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
        String answer = generateAnswer(question, context, hits);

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

    private String generateAnswer(String question, String context, List<SearchHit> hits) {
        String provider = resolveLlmProvider();
        if ("local".equals(provider)) {
            return askOllama(question, context);
        }
        if ("groq".equals(provider)) {
            String key = (groqApiKey != null && !groqApiKey.isBlank()) ? groqApiKey : openAiKey;
            return askGroqWithFallback(question, context, key);
        }
        if ("gemini".equals(provider)) {
            return askGemini(question, context);
        }
        if ("openai".equals(provider)) {
            return askOpenAi(question, context);
        }
        return answerExtractive(question, hits);
    }

    private String resolveLlmProvider() {
        boolean hasGroq = groqApiKey != null && !groqApiKey.isBlank();
        boolean openAiIsGroq = openAiKey != null && openAiKey.startsWith("gsk_");
        boolean validOpenAi = openAiKey != null && !openAiKey.isBlank()
                && !openAiKey.startsWith("sk-your-") && !openAiIsGroq;

        if (!"auto".equalsIgnoreCase(llmProvider)) {
            if ("openai".equalsIgnoreCase(llmProvider) && !validOpenAi) {
                if (hasGroq || openAiIsGroq) return "groq";
                return "extractive";
            }
            return llmProvider.toLowerCase();
        }
        if (hasGroq || openAiIsGroq) return "groq";
        if (geminiApiKey != null && !geminiApiKey.isBlank()) return "gemini";
        if (validOpenAi) return "openai";
        return "extractive";
    }

    private String answerExtractive(String question, List<SearchHit> hits) {
        if (hits == null || hits.isEmpty()) {
            return "No matching code chunks were found in the indexed repository for: " + question;
        }
        StringBuilder sb = new StringBuilder();
        SearchHit top = hits.get(0);
        sb.append("Most relevant implementation found in `")
          .append(top.getFile())
          .append("` (lines ").append(top.getStartLine()).append("–").append(top.getEndLine()).append(").\n\n");
        sb.append("Top matching locations for \"").append(question).append("\":\n");
        int count = Math.min(3, hits.size());
        for (int i = 0; i < count; i++) {
            SearchHit h = hits.get(i);
            String preview = h.getContent().lines()
                    .map(String::trim)
                    .filter(l -> !l.isEmpty())
                    .limit(3)
                    .collect(Collectors.joining(" "));
            if (preview.length() > 160) preview = preview.substring(0, 160) + "...";
            sb.append("- `").append(h.getFile()).append("` (lines ")
              .append(h.getStartLine()).append("–").append(h.getEndLine()).append("): ")
              .append(preview).append("\n");
        }
        sb.append("\nClick any citation chip below to inspect the full source snippet.");
        return sb.toString();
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
            String content = h.getContent();
            if (content.length() > MAX_CONTEXT_CHUNK_CHARS) {
                content = content.substring(0, MAX_CONTEXT_CHUNK_CHARS) + "\n... [truncated]";
            }
            sb.append("--- [").append(i + 1).append("] ")
              .append(h.getFile())
              .append(" (lines ").append(h.getStartLine()).append("-").append(h.getEndLine()).append(")\n")
              .append(content).append("\n\n");
        }
        return sb.toString();
    }

    // ── OpenAI ────────────────────────────────────────────────────────────────

    private String askOpenAi(String question, String context) {
        return askOpenAiCompatible(question, context, openAiBaseUrl, openAiKey, openAiModel, "OpenAI");
    }

    private String askGroqWithFallback(String question, String context, String apiKey) {
        try {
            return askOpenAiCompatible(question, context, groqBaseUrl, apiKey, groqModel, "Groq");
        } catch (RuntimeException e) {
            String msg = e.getMessage() != null ? e.getMessage() : "";
            if (msg.contains("model_not_found") || msg.contains("model_decommissioned") || msg.contains("(404)")) {
                String fallbackModel = discoverGroqChatModel(apiKey, groqModel);
                if (fallbackModel != null) {
                    return askOpenAiCompatible(question, context, groqBaseUrl, apiKey, fallbackModel, "Groq");
                }
            }
            throw e;
        }
    }

    private String discoverGroqChatModel(String apiKey, String failedModel) {
        try {
            String resp = webClient.get()
                    .uri(groqBaseUrl + "/models")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .exchangeToMono(clientResp -> {
                        if (clientResp.statusCode().isError()) {
                            return Mono.<String>empty();
                        }
                        return clientResp.bodyToMono(String.class);
                    })
                    .block();
            if (resp == null || resp.isBlank()) return null;

            JsonNode data = objectMapper.readTree(resp).get("data");
            if (data == null || !data.isArray()) return null;

            List<String> available = new java.util.ArrayList<>();
            for (JsonNode m : data) {
                String id = m.has("id") ? m.get("id").asText() : "";
                boolean active = !m.has("active") || m.get("active").asBoolean(true);
                String lower = id.toLowerCase();
                if (active && !id.isBlank() && !id.equals(failedModel)
                        && !lower.contains("whisper") && !lower.contains("guard") && !lower.contains("orpheus")) {
                    available.add(id);
                }
            }
            for (String preferred : List.of("openai/gpt-oss-20b", "llama-3.3-70b-versatile",
                    "llama-3.1-8b-instant", "openai/gpt-oss-120b", "qwen/qwen3.8-27b")) {
                if (available.contains(preferred)) return preferred;
            }
            return available.isEmpty() ? null : available.get(0);
        } catch (Exception ignored) {
            return null;
        }
    }

    private String askOpenAiCompatible(String question, String context,
                                       String baseUrl, String apiKey, String model, String providerName) {
        try {
            String userMsg = "CODEBASE CONTEXT:\n" + context + "\n\nQUESTION: " + question;

            ObjectNode body = objectMapper.createObjectNode();
            body.put("model", model);
            body.put("temperature", 0.1);
            ArrayNode messages = body.putArray("messages");
            messages.addObject().put("role", "system").put("content", SYSTEM_PROMPT);
            messages.addObject().put("role", "user").put("content", userMsg);

            String resp = postJsonWithRetry(baseUrl + "/chat/completions",
                    body.toString(), "Bearer " + apiKey, providerName);

            JsonNode root = objectMapper.readTree(resp);
            return root.get("choices").get(0).get("message").get("content").asText();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException(providerName + " LLM call failed: " + e.getMessage(), e);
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

            String resp = postJson(ollamaBaseUrl + "/api/generate",
                    body.toString(), null, "Ollama");

            JsonNode root = objectMapper.readTree(resp);
            return root.get("response").asText();
        } catch (RuntimeException e) {
            throw e;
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

            String url = geminiBaseUrl + "/models/" + geminiModel + ":generateContent?key=" + geminiApiKey;
            String resp = postJson(url, body.toString(), null, "Gemini");

            JsonNode root = objectMapper.readTree(resp);
            return root.get("candidates").get(0).get("content").get("parts").get(0).get("text").asText();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Gemini LLM call failed: " + e.getMessage(), e);
        }
    }

    // ── HTTP Helper (explicit Mono<String> return for clean IDE inference) ────

    private String postJsonWithRetry(String url, String jsonBody, String authorizationHeader, String providerName) {
        long backoff = rateLimitBackoffMs;
        int maxAttempts = 4;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                return postJson(url, jsonBody, authorizationHeader, providerName);
            } catch (RuntimeException e) {
                String msg = e.getMessage() != null ? e.getMessage() : "";
                boolean isTransient = msg.contains("(429)") || msg.contains("(503)");
                if (isTransient && attempt < maxAttempts) {
                    long waitMs = backoff;
                    if (rateLimitBackoffMs >= 1000) {
                        java.util.regex.Matcher m = RETRY_AFTER_SECONDS.matcher(msg);
                        if (m.find()) {
                            long parsed = (long) Math.ceil(Double.parseDouble(m.group(1)) * 1000.0) + 1000L;
                            waitMs = Math.min(Math.max(parsed, rateLimitBackoffMs), 20000L);
                        }
                    }
                    try {
                        Thread.sleep(waitMs);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw e;
                    }
                    backoff *= 2;
                } else {
                    throw e;
                }
            }
        }
        throw new RuntimeException(providerName + " LLM call failed after retries");
    }

    private String postJson(String url, String jsonBody, String authorizationHeader, String providerName) {
        WebClient.RequestBodySpec spec = webClient.post()
                .uri(url)
                .contentType(MediaType.APPLICATION_JSON);
        if (authorizationHeader != null) {
            spec = spec.header(HttpHeaders.AUTHORIZATION, authorizationHeader);
        }
        return spec.bodyValue(jsonBody)
                .exchangeToMono(clientResp -> {
                    if (clientResp.statusCode().isError()) {
                        return clientResp.bodyToMono(String.class).defaultIfEmpty("")
                                .flatMap(errBody -> Mono.<String>error(new RuntimeException(
                                        providerName + " LLM call failed (" + clientResp.statusCode().value() + "): " + errBody)));
                    }
                    return clientResp.bodyToMono(String.class);
                })
                .block();
    }
}
