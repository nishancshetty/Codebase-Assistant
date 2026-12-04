package com.codebaseqa.service;

import com.codebaseqa.model.EmbeddedChunk;
import com.codebaseqa.model.SearchHit;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import okhttp3.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * VectorStoreService — supports two backends:
 *   - "chroma" (default): ChromaDB HTTP REST API (v2)
 *   - "memory": Built-in in-memory cosine similarity store (ideal for Render free tier)
 */
@Service
public class VectorStoreService {

    private static final Logger log = Logger.getLogger(VectorStoreService.class.getName());
    private static final MediaType JSON_MEDIA = MediaType.get("application/json; charset=utf-8");
    private static final int BATCH_SIZE = 500;

    private static final String TENANT   = "default_tenant";
    private static final String DATABASE = "default_database";

    private final ObjectMapper objectMapper;
    private final OkHttpClient http = new OkHttpClient();

    /** In-memory fallback store: collectionId -> (chunkId -> EmbeddedChunk) */
    private final Map<String, Map<String, EmbeddedChunk>> memoryStore = new ConcurrentHashMap<>();

    @Value("${app.vector-store.mode:chroma}")
    private String mode;

    @Value("${app.chroma.base-url:http://localhost:8001}")
    private String chromaBaseUrl;

    @Autowired
    public VectorStoreService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private boolean isMemoryMode() {
        return "memory".equalsIgnoreCase(mode);
    }

    private String base() {
        return chromaBaseUrl + "/api/v2/tenants/" + TENANT + "/databases/" + DATABASE;
    }

    // ── Public API ────────────────────────────────────────────────────────────

    /** Find an existing collection UUID for this repo, or null if not ingested yet. */
    public String findCollectionId(String repoId) {
        String name = "repo_" + repoId;
        if (isMemoryMode()) {
            return memoryStore.containsKey(name) ? name : null;
        }
        return getCollectionId(name);
    }

    /** Ensure a collection exists and return its UUID. */
    public String getOrCreateCollection(String repoId) {
        String name = "repo_" + repoId;
        if (isMemoryMode()) {
            memoryStore.computeIfAbsent(name, k -> new ConcurrentHashMap<>());
            return name;
        }
        try {
            String existing = getCollectionId(name);
            if (existing != null) return existing;

            ObjectNode body = objectMapper.createObjectNode();
            body.put("name", name);
            ObjectNode meta = body.putObject("metadata");
            meta.put("hnsw:space", "cosine");

            String resp = post("/collections", body.toString());
            JsonNode root = objectMapper.readTree(resp);
            return root.get("id").asText();
        } catch (Exception e) {
            throw new RuntimeException("ChromaDB collection error: " + e.getMessage(), e);
        }
    }

    /** Upsert chunks into the collection (batched). */
    public void addChunks(String collectionId, List<EmbeddedChunk> chunks) {
        if (isMemoryMode()) {
            Map<String, EmbeddedChunk> col = memoryStore.computeIfAbsent(collectionId, k -> new ConcurrentHashMap<>());
            for (EmbeddedChunk c : chunks) {
                col.put(c.getId(), c);
            }
            return;
        }
        for (int i = 0; i < chunks.size(); i += BATCH_SIZE) {
            List<EmbeddedChunk> batch = chunks.subList(i, Math.min(i + BATCH_SIZE, chunks.size()));
            upsertBatch(collectionId, batch);
        }
    }

    /** Semantic search — returns top-k hits sorted by cosine similarity. */
    public List<SearchHit> query(String collectionId, float[] queryEmbedding, int topK) {
        if (isMemoryMode()) {
            return queryMemory(collectionId, queryEmbedding, topK);
        }
        try {
            ObjectNode body = objectMapper.createObjectNode();
            ArrayNode qEmb = body.putArray("query_embeddings").addArray();
            for (float v : queryEmbedding) qEmb.add(v);
            body.put("n_results", topK);
            ArrayNode include = body.putArray("include");
            include.add("documents"); include.add("metadatas"); include.add("distances");

            String resp = post("/collections/" + collectionId + "/query", body.toString());
            JsonNode root = objectMapper.readTree(resp);

            JsonNode docs  = root.get("documents").get(0);
            JsonNode metas = root.get("metadatas").get(0);
            JsonNode dists = root.get("distances").get(0);

            List<SearchHit> hits = new ArrayList<>();
            for (int i = 0; i < docs.size(); i++) {
                double dist = dists.get(i).asDouble();
                JsonNode m  = metas.get(i);
                hits.add(SearchHit.builder()
                        .content(docs.get(i).asText())
                        .file(m.get("file").asText())
                        .startLine(m.get("start_line").asInt())
                        .endLine(m.get("end_line").asInt())
                        .score(Math.round((1 - dist) * 10000.0) / 10000.0)
                        .build());
            }
            return hits;
        } catch (Exception e) {
            throw new RuntimeException("ChromaDB query failed: " + e.getMessage(), e);
        }
    }

    // ── In-memory vector search ───────────────────────────────────────────────

    private List<SearchHit> queryMemory(String collectionId, float[] queryEmbedding, int topK) {
        Map<String, EmbeddedChunk> col = memoryStore.get(collectionId);
        if (col == null || col.isEmpty()) return List.of();

        return col.values().stream()
                .map(c -> {
                    double sim = cosineSimilarity(queryEmbedding, c.getEmbedding());
                    return SearchHit.builder()
                            .content(c.getContent())
                            .file(c.getFile())
                            .startLine(c.getStartLine())
                            .endLine(c.getEndLine())
                            .score(Math.round(sim * 10000.0) / 10000.0)
                            .build();
                })
                .sorted(Comparator.comparingDouble(SearchHit::getScore).reversed())
                .limit(Math.max(1, topK))
                .toList();
    }

    private static double cosineSimilarity(float[] a, float[] b) {
        if (a == null || b == null || a.length == 0 || a.length != b.length) return 0.0;
        double dot = 0.0, normA = 0.0, normB = 0.0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        double denom = Math.sqrt(normA) * Math.sqrt(normB);
        return denom == 0.0 ? 0.0 : dot / denom;
    }

    // ── ChromaDB HTTP helpers ─────────────────────────────────────────────────

    private String getCollectionId(String name) {
        try {
            Request req = new Request.Builder()
                    .url(base() + "/collections/" + name)
                    .get().build();
            try (Response resp = http.newCall(req).execute()) {
                if (resp.code() == 404) return null;
                String body = resp.body().string();
                return objectMapper.readTree(body).get("id").asText();
            }
        } catch (Exception e) {
            return null;
        }
    }

    private void upsertBatch(String collectionId, List<EmbeddedChunk> batch) {
        try {
            ObjectNode body = objectMapper.createObjectNode();
            ArrayNode ids  = body.putArray("ids");
            ArrayNode embs = body.putArray("embeddings");
            ArrayNode docs = body.putArray("documents");
            ArrayNode meta = body.putArray("metadatas");

            for (EmbeddedChunk c : batch) {
                ids.add(c.getId());
                docs.add(c.getContent());
                ArrayNode vec = embs.addArray();
                for (float v : c.getEmbedding()) vec.add(v);
                ObjectNode m = meta.addObject();
                m.put("file",       c.getFile());
                m.put("start_line", c.getStartLine());
                m.put("end_line",   c.getEndLine());
                m.put("language",   c.getLanguage());
            }

            post("/collections/" + collectionId + "/upsert", body.toString());
        } catch (Exception e) {
            throw new RuntimeException("ChromaDB upsert failed: " + e.getMessage(), e);
        }
    }

    private String post(String path, String jsonBody) throws Exception {
        RequestBody rb = RequestBody.create(jsonBody, JSON_MEDIA);
        Request req = new Request.Builder()
                .url(base() + path)
                .post(rb).build();
        try (Response resp = http.newCall(req).execute()) {
            String body = resp.body().string();
            if (!resp.isSuccessful()) {
                throw new RuntimeException("ChromaDB HTTP " + resp.code() + ": " + body);
            }
            return body;
        }
    }
}
