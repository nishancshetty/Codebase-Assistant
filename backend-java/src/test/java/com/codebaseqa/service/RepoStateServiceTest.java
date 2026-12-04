package com.codebaseqa.service;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RepoStateServiceTest {

    @Test
    void storesAndRetrievesRepoStatus() {
        RepoStateService state = new RepoStateService();
        assertTrue(state.getStatus("abc").isEmpty());

        state.setStatus("abc", Map.of("status", "ready", "total_chunks", 42));
        assertTrue(state.getStatus("abc").isPresent());
        assertEquals("ready", state.getStatus("abc").get().get("status"));
        assertEquals(42, state.getStatus("abc").get().get("total_chunks"));
        assertEquals(1, state.allRepos().size());
    }
}
