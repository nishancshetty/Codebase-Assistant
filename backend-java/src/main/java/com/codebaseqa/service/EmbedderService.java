package com.codebaseqa.service;

import com.codebaseqa.model.Chunk;
import com.codebaseqa.model.EmbeddedChunk;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

    /** Dimension for built-in hashed code embedding vectors. */
    private static final int BUILTIN_DIM = 512;
    private static final Pattern TOKEN_PATTERN = Pattern.compile("[A-Za-z0-9_]+");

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

        String provider = resolveEmbedProvider();
        if ("builtin".equals(provider)) {
            return embedBatchBuiltin(texts);
        }

        List<float[]> all = new ArrayList<>();
        int total = texts.size();
        int batchNum = 0;

        for (int i = 0; i < total; i += BATCH_SIZE) {
            List<String> batch = texts.subList(i, Math.min(i + BATCH_SIZE, total));
            batchNum++;
            log.info("Embedding batch " + batchNum + " (" + batch.size() + " texts, " + i + "/" + total + " done)");

            List<float[]> result = embedBatchWithRetry(batch, provider);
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
        boolean includePath = "builtin".equals(resolveEmbedProvider());
        List<String> texts = chunks.stream()
                .map(c -> includePath ? (c.getFile() + "\n" + c.getContent()) : c.getContent())
                .toList();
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

    private List<float[]> embedBatchWithRetry(List<String> batch, String provider) {
        long backoff = INITIAL_BACKOFF_MS;
        for (int attempt = 1; attempt <= MAX_RETRIES; attempt++) {
            try {
                if ("local".equals(provider)) {
                    return embedBatchOllama(batch);
                }
                if ("gemini".equals(provider)) {
                    return embedBatchGemini(batch);
                }
                if ("openai".equals(provider)) {
                    return embedBatchOpenAi(batch);
                }
                return embedBatchBuiltin(batch);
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

            String json = postJson("https://api.openai.com/v1/embeddings",
                    body.toString(), "Bearer " + openAiKey);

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

            String json = postJson(geminiBaseUrl + "/models/" + model + ":batchEmbedContents?key=" + geminiApiKey,
                    body.toString(), null);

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

    // ── Built-in Zero-Key Code Embedder (Hashed Sublinear TF + Bigrams) ─────

    private String resolveEmbedProvider() {
        boolean validOpenAi = openAiKey != null && !openAiKey.isBlank()
                && !openAiKey.startsWith("sk-your-") && !openAiKey.startsWith("gsk_");
        if ("auto".equalsIgnoreCase(embedProvider)) {
            if (geminiApiKey != null && !geminiApiKey.isBlank()) return "gemini";
            if (validOpenAi) return "openai";
            return "builtin";
        }
        if ("local".equalsIgnoreCase(embedProvider)) return "local";
        if ("gemini".equalsIgnoreCase(embedProvider)) return "gemini";
        if ("openai".equalsIgnoreCase(embedProvider)) {
            return validOpenAi ? "openai" : "builtin";
        }
        return "builtin";
    }

    private List<float[]> embedBatchBuiltin(List<String> texts) {
        List<float[]> results = new ArrayList<>(texts.size());
        for (String text : texts) {
            results.add(hashEmbed(text));
        }
        return results;
    }

    private float[] hashEmbed(String text) {
        float[] vec = new float[BUILTIN_DIM];
        if (text == null || text.isBlank()) return vec;

        List<String> tokens = tokenizeCode(text);
        if (tokens.isEmpty()) return vec;

        Map<String, Double> weights = new HashMap<>();
        for (int i = 0; i < tokens.size(); i++) {
            String tok = tokens.get(i);
            weights.merge(tok, 1.0, Double::sum);
            if (i + 1 < tokens.size()) {
                weights.merge(tok + "_" + tokens.get(i + 1), 0.5, Double::sum);
            }
        }

        for (Map.Entry<String, Double> entry : weights.entrySet()) {
            String key = entry.getKey();
            double tf = 1.0 + Math.log(entry.getValue());
            int h = fnv1a32(key);
            int idx = Math.floorMod(h, BUILTIN_DIM);
            float sign = ((h >>> 31) == 0) ? 1.0f : -1.0f;
            vec[idx] += sign * (float) tf;
        }

        double normSq = 0.0;
        for (float v : vec) normSq += v * v;
        if (normSq > 0.0) {
            float invNorm = (float) (1.0 / Math.sqrt(normSq));
            for (int i = 0; i < vec.length; i++) vec[i] *= invNorm;
        }
        return vec;
    }

    private static List<String> tokenizeCode(String text) {
        List<String> tokens = new ArrayList<>();
        Matcher m = TOKEN_PATTERN.matcher(text);
        while (m.find()) {
            String raw = m.group();
            String lower = raw.toLowerCase(Locale.ROOT);
            if (lower.length() >= 2) {
                tokens.add(lower);
            }
            // Split camelCase / snake_case parts for stronger code identifier matching
            String[] parts = raw.split("(?<=[a-z0-9])(?=[A-Z])|_");
            if (parts.length > 1) {
                for (String p : parts) {
                    String pl = p.toLowerCase(Locale.ROOT);
                    if (pl.length() >= 2 && !pl.equals(lower)) {
                        tokens.add(pl);
                    }
                }
            }
        }
        return tokens;
    }

    private static int fnv1a32(String s) {
        int hash = 0x811c9dc5;
        for (int i = 0; i < s.length(); i++) {
            hash ^= s.charAt(i);
            hash *= 0x01000193;
        }
        return hash;
    }

    // ── Util ──────────────────────────────────────────────────────────────────

    private String postJson(String url, String jsonBody, String authorizationHeader) {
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
                                        clientResp.statusCode().value() + " Error: " + errBody)));
                    }
                    return clientResp.bodyToMono(String.class);
                })
                .block();
    }

    private void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
    }
}
