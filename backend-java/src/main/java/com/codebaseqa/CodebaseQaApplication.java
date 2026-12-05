package com.codebaseqa;

import io.github.cdimascio.dotenv.Dotenv;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.nio.file.Files;
import java.nio.file.Path;

@SpringBootApplication
public class CodebaseQaApplication {
    public static void main(String[] args) {
        loadDotenv();
        SpringApplication.run(CodebaseQaApplication.class, args);
    }

    private static void loadDotenv() {
        String dir = Files.exists(Path.of(".env")) ? "."
                : Files.exists(Path.of("backend-java/.env")) ? "backend-java"
                : null;
        if (dir == null) return;

        Dotenv dotenv = Dotenv.configure()
                .directory(dir)
                .ignoreIfMissing()
                .load();
        dotenv.entries().forEach(entry -> {
            String key = entry.getKey();
            if (System.getenv(key) == null && System.getProperty(key) == null) {
                System.setProperty(key, entry.getValue());
            }
        });
    }
}
