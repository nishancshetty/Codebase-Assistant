package com.codebaseqa.service;

import com.codebaseqa.model.Chunk;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * ChunkerService
 *
 * Splits source files into meaningful units (functions / classes / blocks).
 * Uses regex-guided boundary detection as the primary strategy (a close Java
 * equivalent to the Python tree-sitter + regex fallback approach).
 *
 * Strategy:
 *   1. Detect language from file extension.
 *   2. Walk lines; start a new chunk at every function/class keyword boundary.
 *   3. Cap each chunk at MAX_CHUNK_LINES; minimum MIN_CHUNK_LINES to be kept.
 */
@Service
public class ChunkerService {

    private static final int MAX_CHUNK_LINES = 60;
    private static final int MIN_CHUNK_LINES = 3;

    // ── Language map ────────────────────────────────────────────────────────
    private static final Map<String, String> LANG_MAP = Map.ofEntries(
            Map.entry(".py",    "python"),
            Map.entry(".js",    "javascript"),
            Map.entry(".ts",    "typescript"),
            Map.entry(".jsx",   "javascript"),
            Map.entry(".tsx",   "typescript"),
            Map.entry(".java",  "java"),
            Map.entry(".go",    "go"),
            Map.entry(".rs",    "rust"),
            Map.entry(".cpp",   "cpp"),
            Map.entry(".c",     "c"),
            Map.entry(".cs",    "csharp"),
            Map.entry(".rb",    "ruby"),
            Map.entry(".kt",    "kotlin"),
            Map.entry(".scala", "scala")
    );

    // ── Boundary patterns (function / class declarations) ───────────────────
    private static final List<Pattern> BOUNDARY_PATTERNS = List.of(
            // Python
            Pattern.compile("^\\s*(def |class |async def ).*"),
            // JS / TS
            Pattern.compile("^\\s*(function |class |const .+=.*(=>|\\{)).*"),
            // Java / Kotlin / Go / Rust / C# / Swift
            Pattern.compile("^\\s*(public|private|protected|static|func |fn |def |fun ).*"),
            // Generic: opening of a named block
            Pattern.compile("^\\s*\\w[\\w<>\\[\\],\\s]*(\\(.*\\))\\s*(throws[\\w,\\s]+)?\\{\\s*$")
    );

    // ── Public API ───────────────────────────────────────────────────────────

    /**
     * Chunk one file into a list of {@link Chunk} objects.
     *
     * @param filePath     absolute path to the file
     * @param relativePath path relative to repo root (stored in chunk metadata)
     */
    public List<Chunk> chunkFile(Path filePath, String relativePath) {
        String source;
        try {
            source = Files.readString(filePath, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return List.of();
        }

        String[] lines = source.split("\n", -1);
        if (lines.length == 0) return List.of();

        String ext = extension(filePath.getFileName().toString());
        String language = LANG_MAP.getOrDefault(ext, ext.replace(".", ""));

        return fallbackChunk(lines, relativePath, language);
    }

    // ── Internal ─────────────────────────────────────────────────────────────

    private List<Chunk> fallbackChunk(String[] lines, String filepath, String language) {
        List<Chunk> chunks = new ArrayList<>();
        List<String> current = new ArrayList<>();
        int currentStart = 0;

        for (int i = 0; i < lines.length; i++) {
            boolean isBoundary = isBoundaryLine(lines[i]);
            boolean tooLong    = current.size() >= MAX_CHUNK_LINES;

            if ((isBoundary && !current.isEmpty()) || tooLong) {
                flush(chunks, current, currentStart, i, filepath, language);
                current = new ArrayList<>();
                currentStart = i;
            }
            current.add(lines[i]);
        }
        flush(chunks, current, currentStart, lines.length, filepath, language);
        return chunks;
    }

    private void flush(List<Chunk> out, List<String> lines, int startIdx, int endIdx,
                       String filepath, String language) {
        if (lines.size() < MIN_CHUNK_LINES) return;
        out.add(Chunk.builder()
                .file(filepath)
                .startLine(startIdx + 1)   // 1-based
                .endLine(endIdx)
                .content(String.join("\n", lines))
                .language(language)
                .build());
    }

    private boolean isBoundaryLine(String line) {
        for (Pattern p : BOUNDARY_PATTERNS) {
            if (p.matcher(line).matches()) return true;
        }
        return false;
    }

    private String extension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot == -1 ? "" : filename.substring(dot).toLowerCase();
    }
}
