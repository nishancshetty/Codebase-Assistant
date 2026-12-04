package com.codebaseqa.service;

import com.codebaseqa.model.Chunk;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ChunkerServiceTest {

    private final ChunkerService chunker = new ChunkerService();

    @TempDir
    Path tempDir;

    @Test
    void chunksJavaFileByFunctionBoundaries() throws Exception {
        String code = """
                package com.example;

                public class Demo {
                    public void firstMethod() {
                        int a = 1;
                        int b = 2;
                        System.out.println(a + b);
                    }

                    public void secondMethod() {
                        int x = 10;
                        int y = 20;
                        System.out.println(x + y);
                    }
                }
                """;
        Path file = tempDir.resolve("Demo.java");
        Files.writeString(file, code);

        List<Chunk> chunks = chunker.chunkFile(file, "src/Demo.java");
        assertFalse(chunks.isEmpty());
        assertEquals("java", chunks.get(0).getLanguage());
        assertEquals("src/Demo.java", chunks.get(0).getFile());
        assertTrue(chunks.stream().anyMatch(c -> c.getContent().contains("firstMethod")));
        assertTrue(chunks.stream().anyMatch(c -> c.getContent().contains("secondMethod")));
        for (Chunk c : chunks) {
            assertTrue(c.getStartLine() >= 1);
            assertTrue(c.getEndLine() >= c.getStartLine());
        }
    }

    @Test
    void splitsLargeFilesAtMaxChunkLines() throws Exception {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 130; i++) {
            sb.append("line ").append(i).append("\n");
        }
        Path file = tempDir.resolve("long.py");
        Files.writeString(file, sb.toString());

        List<Chunk> chunks = chunker.chunkFile(file, "long.py");
        assertEquals(3, chunks.size());
        assertEquals(1, chunks.get(0).getStartLine());
        assertEquals(60, chunks.get(0).getEndLine());
        assertEquals(61, chunks.get(1).getStartLine());
        assertEquals(120, chunks.get(1).getEndLine());
    }

    @Test
    void returnsEmptyForMissingFile() {
        List<Chunk> chunks = chunker.chunkFile(tempDir.resolve("missing.py"), "missing.py");
        assertTrue(chunks.isEmpty());
    }
}
