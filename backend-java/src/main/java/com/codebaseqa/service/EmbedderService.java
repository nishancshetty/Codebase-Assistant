package com.codebaseqa.service;

import com.codebaseqa.model.Chunk;
import com.codebaseqa.model.EmbeddedChunk;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * EmbedderService
 *
 * Converts text into float vectors using either:
 *   - OpenAI  (text-embedding-3-small)
 *   - Ollama  (local, no key needed)
 *
 * Includes automatic retry with exponential backoff for 429 rate-limit errors.
 */
@Service
public class EmbedderService {

    private static final Logger log = Logger.getLogger(EmbedderService.class.getName());

    /** Send at most 20 texts per OpenAI request to stay well under TPM limits. */
    private static final int BATCH_SIZE = 20;

    /** Max retries on 429 / server errors. */
    private static final int MAX_RETRIES = 5;

    /** Initial back-off in ms; doubles each retry. */
    private static final long INITIAL_BACKOFF_MS = 2000;

    /** Pause between batches (ms) to avoid bursting the rate limit. */
    private static final long INTER_BATCH_DELAY_MS = 500;

    private final WebClient webClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public EmbedderService(WebClient webClient, ObjectMapper objectMapper) {
        this.webClient = webClient;
        this.objectMapper = objectMapper;
    }

    @Value("${app.embed.provider:openai}")
    private String embedProvider;

    @Value("${app.openai.api-key:}")
    private String openAiKey;

    @Value("${app.openai.embed-model:text-embedding-3-small}")
    private String openAiEmbedModel;

    @Value("${app.ollama.base-url:http://localhost:11434}")
    private String ollamaBaseUrl;

    @Value("${app.ollama.embed-model:mxbai-embed-large}")
    private String ollamaEmbedModel;

    @Value("${app.gemini.api-key:}")
    private String geminiApiKey;

    @Value("${app.gemini.base-url:https://generativelanguage.googleapis.com/v1beta}")
    private String geminiBaseUrl;

    @Value("${app.gemini.embed-model:gemini-embedding-001}")
    private String geminiEmbedModel;

    // ── Public API ────────────────────────────────────────────────────────────

    /** Embed a list of raw strings → list of float vectors. */
    public List<float[]> embedTexts(List<String> texts) {
        if (texts.isEmpty()) return List.of();

        List<float[]> all = new ArrayList<>();
        int total = texts.size();
        int batchNum = 0;

        for (int i = 0; i < total; i += BATCH_SIZE) {
            List<String> batch = texts.subList(i, Math.min(i + BATCH_SIZE, total));
            batchNum++;
            log.info("Embedding batch " + batchNum + " (" + batch.size() + " texts, " + i + "/" + total + " done)");

            List<float[]> result = embedBatchWithRetry(batch);
            all.addAll(result);

            // small pause between batches to respect rate limits
            if (i + BATCH_SIZE < total) {
                sleep(INTER_BATCH_DELAY_MS);
            }
        }
        return all;
    }

    /** Embed a single query string. */
    public float[] embedQuery(String query) {
        return embedTexts(List.of(query)).get(0);
    }

    /** Embed chunks and return EmbeddedChunk list. */
    public List<EmbeddedChunk> embedChunks(List<Chunk> chunks) {
        List<String> texts = chunks.stream().map(Chunk::getContent).toList();
        List<float[]> vectors = embedTexts(texts);
        List<EmbeddedChunk> result = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            Chunk c = chunks.get(i);
            result.add(EmbeddedChunk.builder()
                    .id(c.getFile() + ":" + c.getStartLine() + ":" + c.getEndLine() + ":" + i)
                    .content(c.getContent())
                    .embedding(vectors.get(i))
                    .file(c.getFile())
                    .startLine(c.getStartLine())
                    .endLine(c.getEndLine())
                    .language(c.getLanguage())
                    .build());
        }
        return result;
    }

    // ── Retry wrapper ─────────────────────────────────────────────────────────

    private List<float[]> embedBatchWithRetry(List<String> batch) {
        long backoff = INITIAL_BACKOFF_MS;
        for (int attempt = 1; attempt <= MAX_RETRIES; attempt++) {
            try {
                if ("local".equalsIgnoreCase(embedProvider)) {
                    return embedBatchOllama(batch);
                }
                if ("gemini".equalsIgnoreCase(embedProvider)) {
                    return embedBatchGemini(batch);
                }
                return embedBatchOpenAi(batch);
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : "";
                boolean isQuotaExhausted = msg.contains("credit_balance_exhausted")
                        || msg.contains("insufficient_quota")
                        || msg.contains("no credits");
                boolean isRateLimit = msg.contains("429") && !isQuotaExhausted;
                boolean isServerErr = msg.contains("500") || msg.contains("503");

                if (isQuotaExhausted) {
                    // No point retrying — account has no credits
                    throw new RuntimeException(
                        "OpenAI account has no credits. Add credits at https://platform.openai.com/settings/organization/billing "
                        + "or switch to Ollama by setting app.embed.provider=local in application.properties", e);
                }

                if ((isRateLimit || isServerErr) && attempt < MAX_RETRIES) {
                    log.warning("Attempt " + attempt + " failed. Retrying in " + backoff + "ms…");
                    sleep(backoff);
                    backoff *= 2;
                } else {
                    throw new RuntimeException("Embedding failed after " + attempt + " attempt(s): " + msg, e);
                }
            }
        }
        throw new RuntimeException("Embedding failed after " + MAX_RETRIES + " retries");
    }

    // ── OpenAI ────────────────────────────────────────────────────────────────

    private List<float[]> embedBatchOpenAi(List<String> texts) {
        try {
            ObjectNode body = objectMapper.createObjectNode();
            body.put("model", openAiEmbedModel);
            ArrayNode inputArr = body.putArray("input");
            texts.forEach(inputArr::add);

            String json = webClient.post()
                    .uri("https://api.openai.com/v1/embeddings")
                    .header("Authorization", "Bearer " + openAiKey)
                    .header("Content-Type", "application/json")
                    .bodyValue(body.toString())
                    .retrieve()
                    .onStatus(status -> status.value() == 429, resp ->
                            resp.bodyToMono(String.class).map(b ->
                                    new RuntimeException("429 Too Many Requests: " + b)))
                    .onStatus(status -> status.is5xxServerError(), resp ->
                            resp.bodyToMono(String.class).map(b ->
                                    new RuntimeException(resp.statusCode().value() + " Server Error: " + b)))
                    .bodyToMono(String.class)
                    .block();

            JsonNode root = objectMapper.readTree(json);
            JsonNode data = root.get("data");
            List<float[]> results = new ArrayList<>();
            for (JsonNode item : data) {
                JsonNode embNode = item.get("embedding");
                float[] vec = new float[embNode.size()];
                for (int i = 0; i < embNode.size(); i++) vec[i] = (float) embNode.get(i).asDouble();
                results.add(vec);
            }
            return results;
        } catch (RuntimeException e) {
            throw e; // re-throw for retry logic
        } catch (Exception e) {
            throw new RuntimeException(e.getMessage(), e);
        }
    }

    // ── Ollama ────────────────────────────────────────────────────────────────
    // Uses the /api/embed endpoint (works for both old and new Ollama versions)

    private List<float[]> embedBatchOllama(List<String> texts) {
        try {
            // /api/embed supports a list of inputs in one call
            ObjectNode body = objectMapper.createObjectNode();
            body.put("model", ollamaEmbedModel);
            ArrayNode inputArr = body.putArray("input");
            texts.forEach(inputArr::add);

            String json = webClient.post()
                    .uri(ollamaBaseUrl + "/api/embed")
                    .header("Content-Type", "application/json")
                    .bodyValue(body.toString())
                    .retrieve()
                    .bodyToMono(String.class)
                    .block();

            JsonNode root = objectMapper.readTree(json);

            // Response is {"embeddings": [[...], [...]]}
            JsonNode embeddings = root.get("embeddings");
            List<float[]> results = new ArrayList<>();
            for (JsonNode embNode : embeddings) {
                float[] vec = new float[embNode.size()];
                for (int i = 0; i < embNode.size(); i++) vec[i] = (float) embNode.get(i).asDouble();
                results.add(vec);
            }
            return results;
        } catch (Exception e) {
            throw new RuntimeException("Ollama embedding failed: " + e.getMessage(), e);
        }
    }

    // ── Gemini ────────────────────────────────────────────────────────────────

    private List<float[]> embedBatchGemini(List<String> texts) {
        if (geminiApiKey == null || geminiApiKey.isBlank()) {
            throw new RuntimeException("GEMINI_API_KEY is not set. Create a free key at https://aistudio.google.com/");
        }
        try {
            return callGeminiBatchEmbed(texts, geminiEmbedModel);
        } catch (RuntimeException e) {
            // Fallback between gemini-embedding-001 and text-embedding-004 if one is 404
            String msg = e.getMessage() != null ? e.getMessage() : "";
            if (msg.contains("404")) {
                String fallback = "gemini-embedding-001".equals(geminiEmbedModel)
                        ? "text-embedding-004"
                        : "gemini-embedding-001";
                return callGeminiBatchEmbed(texts, fallback);
            }
            throw e;
        }
    }

    private List<float[]> callGeminiBatchEmbed(List<String> texts, String model) {
        try {
            ObjectNode body = objectMapper.createObjectNode();
            ArrayNode requests = body.putArray("requests");
            for (String text : texts) {
                ObjectNode req = requests.addObject();
                req.put("model", "models/" + model);
                ObjectNode content = req.putObject("content");
                content.putArray("parts").addObject().put("text", text);
            }

            String json = webClient.post()
                    .uri(geminiBaseUrl + "/models/" + model + ":batchEmbedContents?key=" + geminiApiKey)
                    .header("Content-Type", "application/json")
                    .bodyValue(body.toString())
                    .retrieve()
                    .onStatus(status -> status.isError(), resp ->
                            resp.bodyToMono(String.class).defaultIfEmpty("")
                                    .map(b -> new RuntimeException(resp.statusCode().value() + " Gemini Embed Error: " + b)))
                    .bodyToMono(String.class)
                    .block();

            JsonNode root = objectMapper.readTree(json);
            JsonNode embeddings = root.get("embeddings");
            List<float[]> results = new ArrayList<>();
            for (JsonNode item : embeddings) {
                JsonNode values = item.get("values");
                float[] vec = new float[values.size()];
                for (int i = 0; i < values.size(); i++) vec[i] = (float) values.get(i).asDouble();
                results.add(vec);
            }
            return results;
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Gemini embedding failed: " + e.getMessage(), e);
        }
    }

    // ── Util ──────────────────────────────────────────────────────────────────

    private void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
    }
}
