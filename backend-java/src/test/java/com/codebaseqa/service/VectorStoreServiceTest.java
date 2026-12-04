package com.codebaseqa.service;

import com.codebaseqa.model.EmbeddedChunk;
import com.codebaseqa.model.SearchHit;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VectorStoreServiceTest {

    private VectorStoreService store;

    @BeforeEach
    void setUp() {
        store = new VectorStoreService(new ObjectMapper());
        ReflectionTestUtils.setField(store, "mode", "memory");
    }

    @Test
    void storesAndRanksChunksByCosineSimilarityInMemory() {
        assertNull(store.findCollectionId("repo1"));

        String colId = store.getOrCreateCollection("repo1");
        assertNotNull(colId);
        assertEquals(colId, store.findCollectionId("repo1"));

        store.addChunks(colId, List.of(
                EmbeddedChunk.builder()
                        .id("c1")
                        .file("Auth.java")
                        .startLine(1)
                        .endLine(10)
                        .content("login()")
                        .language("java")
                        .embedding(new float[]{1.0f, 0.0f})
                        .build(),
                EmbeddedChunk.builder()
                        .id("c2")
                        .file("Db.java")
                        .startLine(1)
                        .endLine(10)
                        .content("connect()")
                        .language("java")
                        .embedding(new float[]{0.0f, 1.0f})
                        .build()
        ));

        List<SearchHit> hits = store.query(colId, new float[]{0.9f, 0.1f}, 2);
        assertEquals(2, hits.size());
        assertEquals("Auth.java", hits.get(0).getFile());
        assertTrue(hits.get(0).getScore() > hits.get(1).getScore());
    }

    @Test
    void autoModeFallsBackToMemoryWhenChromaUnreachable() {
        VectorStoreService autoStore = new VectorStoreService(new ObjectMapper());
        ReflectionTestUtils.setField(autoStore, "mode", "auto");
        ReflectionTestUtils.setField(autoStore, "chromaBaseUrl", "http://127.0.0.1:19999");

        String colId = autoStore.getOrCreateCollection("repoAuto");
        autoStore.addChunks(colId, List.of(
                EmbeddedChunk.builder()
                        .id("c1")
                        .file("Main.java")
                        .startLine(1)
                        .endLine(5)
                        .content("main()")
                        .language("java")
                        .embedding(new float[]{1.0f, 0.0f})
                        .build()
        ));

        List<SearchHit> hits = autoStore.query(colId, new float[]{1.0f, 0.0f}, 1);
        assertEquals(1, hits.size());
        assertEquals("Main.java", hits.get(0).getFile());
    }
}
