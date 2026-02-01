package com.example.ragollama.shared.util.code;

import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class CodebaseMappingService {

    public Optional<String> findTestForAppFile(String appFilePath) {
        if (appFilePath == null || !appFilePath.contains("src/main/java")) {
            return Optional.empty();
        }

        String testPath = appFilePath
                .replace("src/main/java", "src/test/java")
                .replace(".java", "Test.java");

        return Optional.of(testPath);
    }
}
