package com.codebaseqa.service;

import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * RepoStateService
 *
 * In-memory store tracking ingestion status per repo ID.
 * Thread-safe — ingestion runs in a background thread pool.
 */
@Service
public class RepoStateService {

    private final Map<String, Map<String, Object>> store = new ConcurrentHashMap<>();

    public void setStatus(String repoId, Map<String, Object> data) {
        store.put(repoId, new ConcurrentHashMap<>(data));
    }

    public Optional<Map<String, Object>> getStatus(String repoId) {
        return Optional.ofNullable(store.get(repoId));
    }

    public Map<String, Map<String, Object>> allRepos() {
        return Map.copyOf(store);
    }
}
