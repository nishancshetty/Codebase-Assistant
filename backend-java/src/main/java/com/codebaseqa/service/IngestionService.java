package com.codebaseqa.service;

import com.codebaseqa.model.Chunk;
import com.codebaseqa.model.EmbeddedChunk;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.*;
import java.util.logging.Logger;

/**
 * IngestionService
 *
 * Pipeline:  GitHub URL → git clone → walk files → chunk → embed → ChromaDB
 */
@Service
public class IngestionService {

    private static final Logger log = Logger.getLogger(IngestionService.class.getName());

    private static final Set<String> CODE_EXTENSIONS = Set.of(
            ".py",".js",".ts",".jsx",".tsx",".java",".go",
            ".rs",".cpp",".c",".h",".cs",".rb",".php",
            ".swift",".kt",".scala",".sh",
            ".yaml",".yml",".json",".toml",".md"
    );
    private static final Set<String> IGNORE_DIRS = Set.of(
            ".git","node_modules","__pycache__",".venv","venv",
            "dist","build",".next","target","vendor"
    );

    private final ChunkerService chunker;
    private final EmbedderService embedder;
    private final VectorStoreService vectorStore;
    private final RepoStateService repoState;

    @Value("${app.repos.dir:repos}")
    private String reposDir;

    @org.springframework.beans.factory.annotation.Autowired
    public IngestionService(ChunkerService chunker, EmbedderService embedder,
                            VectorStoreService vectorStore, RepoStateService repoState) {
        this.chunker = chunker;
        this.embedder = embedder;
        this.vectorStore = vectorStore;
        this.repoState = repoState;
    }

    // ── Public API ────────────────────────────────────────────────────────────

    public Map<String, Object> ingestRepo(String repoUrl, String branch) throws Exception {
        String repoId   = md5Short(repoUrl);
        Path   repoPath = Path.of(reposDir, repoId);

        repoState.setStatus(repoId, Map.of(
                "status",       "cloning",
                "repo_url",     repoUrl,
                "repo_id",      repoId,
                "total_chunks", 0
        ));

        // 1. Clone or pull
        try {
            cloneRepo(repoUrl, branch, repoPath);
        } catch (Exception e) {
            try {
                cloneRepo(repoUrl, "master", repoPath);
            } catch (Exception e2) {
                throw new RuntimeException("Could not clone repo: " + e2.getMessage());
            }
        }

        repoState.setStatus(repoId, Map.of(
                "status",       "chunking",
                "repo_url",     repoUrl,
                "repo_id",      repoId,
                "total_chunks", 0
        ));

        // 2. Collect & chunk files
        List<Path> files = collectFiles(repoPath);
        List<Chunk> allChunks = new ArrayList<>();
        for (Path file : files) {
            try {
                String relative = repoPath.relativize(file).toString();
                allChunks.addAll(chunker.chunkFile(file, relative));
            } catch (Exception ignored) {}
        }

        // 3. Embed
        repoState.setStatus(repoId, Map.of(
                "status",       "embedding",
                "repo_url",     repoUrl,
                "repo_id",      repoId,
                "total_chunks", allChunks.size()
        ));
        List<EmbeddedChunk> embedded = embedder.embedChunks(allChunks);

        // 4. Store in ChromaDB
        String collectionId = vectorStore.getOrCreateCollection(repoId);
        vectorStore.addChunks(collectionId, embedded);

        repoState.setStatus(repoId, Map.of(
                "status",       "ready",
                "repo_url",     repoUrl,
                "repo_id",      repoId,
                "total_chunks", allChunks.size(),
                "collection_id", collectionId
        ));

        return Map.of(
                "repo_id",      repoId,
                "message",      "Ingested " + allChunks.size() + " chunks from " + files.size() + " files.",
                "total_chunks", allChunks.size()
        );
    }

    // ── Internal ─────────────────────────────────────────────────────────────

    private void cloneRepo(String url, String branch, Path dest) throws IOException, InterruptedException {
        if (Files.exists(dest) && Files.exists(dest.resolve(".git"))) {
            ProcessBuilder pullPb = new ProcessBuilder("git", "-C", dest.toString(), "pull", "--ff-only");
            pullPb.redirectErrorStream(true);
            Process pullProc = pullPb.start();
            if (pullProc.waitFor() == 0) {
                return;
            }
            deleteDirectory(dest);
        } else if (Files.exists(dest)) {
            deleteDirectory(dest);
        }

        if (dest.getParent() != null) {
            Files.createDirectories(dest.getParent());
        }
        ProcessBuilder pb = new ProcessBuilder("git", "clone", "--depth", "1", "--branch", branch, url, dest.toString());
        pb.redirectErrorStream(true);
        Process p = pb.start();
        int exit = p.waitFor();
        if (exit != 0) {
            String out = new String(p.getInputStream().readAllBytes());
            deleteDirectory(dest);
            throw new IOException("git failed (exit " + exit + "): " + out);
        }
    }

    private void deleteDirectory(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        Files.walkFileTree(dir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.deleteIfExists(file);
                return FileVisitResult.CONTINUE;
            }
            @Override
            public FileVisitResult postVisitDirectory(Path d, IOException exc) throws IOException {
                Files.deleteIfExists(d);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private List<Path> collectFiles(Path root) throws IOException {
        List<Path> result = new ArrayList<>();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                return IGNORE_DIRS.contains(dir.getFileName().toString())
                        ? FileVisitResult.SKIP_SUBTREE
                        : FileVisitResult.CONTINUE;
            }
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                String name = file.getFileName().toString();
                int dot = name.lastIndexOf('.');
                if (dot != -1) {
                    String ext = name.substring(dot).toLowerCase();
                    if (CODE_EXTENSIONS.contains(ext)) result.add(file);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return result;
    }

    private static String md5Short(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] hash = md.digest(input.getBytes());
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) sb.append(String.format("%02x", b));
            return sb.substring(0, 12);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
