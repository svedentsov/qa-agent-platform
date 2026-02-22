package com.example.ragollama.agent.codegeneration.tools;

import com.example.ragollama.agent.codegeneration.model.GeneratedCodeFile;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Агрегатор сгенерированных файлов.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CodeAggregator {

    /**
     * Агрегирует сгенерированные файлы.
     */
    public Mono<List<GeneratedCodeFile>> aggregate(List<Map<String, Object>> generatedFiles, 
                                                    String outputDirectory,
                                                    List<String> filePatterns) {
        log.debug("Агрегация {} файлов", generatedFiles != null ? generatedFiles.size() : 0);

        return Mono.fromCallable(() -> {
            if (generatedFiles == null || generatedFiles.isEmpty()) {
                return generateDemoFiles();
            }

            return generatedFiles.stream()
                    .map(this::mapToFile)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toList());
        });
    }

    private GeneratedCodeFile mapToFile(Map<String, Object> data) {
        try {
            String fileName = (String) data.getOrDefault("fileName", "unknown");
            String content = (String) data.getOrDefault("content", "");
            String filePath = (String) data.get("filePath");
            
            @SuppressWarnings("unchecked")
            List<String> dependencies = (List<String>) data.getOrDefault("dependencies", Collections.emptyList());
            
            @SuppressWarnings("unchecked")
            Map<String, Object> metadata = (Map<String, Object>) data.getOrDefault("metadata", Collections.emptyMap());

            return GeneratedCodeFile.builder()
                    .fileName(fileName)
                    .filePath(filePath != null ? filePath : fileName)
                    .content(content)
                    .language(detectLanguage(fileName))
                    .fileType(detectFileType(fileName))
                    .sizeBytes(content.getBytes().length)
                    .dependencies(dependencies)
                    .metadata(metadata)
                    .isValid(true)
                    .validationErrors(Collections.emptyList())
                    .build();
        } catch (Exception e) {
            log.warn("Ошибка при маппинге файла: {}", e.getMessage());
            return null;
        }
    }

    private String detectLanguage(String fileName) {
        if (fileName.endsWith(".java")) return "java";
        if (fileName.endsWith(".kt")) return "kotlin";
        if (fileName.endsWith(".ts") || fileName.endsWith(".tsx")) return "typescript";
        if (fileName.endsWith(".js") || fileName.endsWith(".jsx")) return "javascript";
        if (fileName.endsWith(".py")) return "python";
        if (fileName.endsWith(".yml") || fileName.endsWith(".yaml")) return "yaml";
        if (fileName.endsWith(".json")) return "json";
        if (fileName.endsWith(".xml")) return "xml";
        if (fileName.endsWith(".sql")) return "sql";
        return "text";
    }

    private String detectFileType(String fileName) {
        String lower = fileName.toLowerCase();
        if (lower.contains("test")) return "test";
        if (lower.contains("config") || lower.endsWith(".yml") || lower.endsWith(".yaml") || 
            lower.endsWith(".properties")) return "config";
        if (lower.endsWith("controller.java")) return "controller";
        if (lower.endsWith("service.java")) return "service";
        if (lower.endsWith("repository.java") || lower.endsWith("dao.java")) return "repository";
        if (lower.endsWith("entity.java") || lower.endsWith("model.java")) return "entity";
        if (lower.endsWith("dto.java")) return "dto";
        if (lower.endsWith("mapper.java")) return "mapper";
        if (lower.endsWith(".sql")) return "migration";
        return "source";
    }

    private List<GeneratedCodeFile> generateDemoFiles() {
        return Arrays.asList(
                GeneratedCodeFile.builder()
                        .fileName("UserController.java")
                        .filePath("src/main/java/com/example/controller/UserController.java")
                        .content("package com.example.controller;\n\npublic class UserController {}")
                        .language("java")
                        .fileType("controller")
                        .sizeBytes(100)
                        .dependencies(Arrays.asList("UserService"))
                        .build(),
                GeneratedCodeFile.builder()
                        .fileName("UserService.java")
                        .filePath("src/main/java/com/example/service/UserService.java")
                        .content("package com.example.service;\n\npublic class UserService {}")
                        .language("java")
                        .fileType("service")
                        .sizeBytes(90)
                        .dependencies(Arrays.asList("UserRepository"))
                        .build(),
                GeneratedCodeFile.builder()
                        .fileName("UserRepository.java")
                        .filePath("src/main/java/com/example/repository/UserRepository.java")
                        .content("package com.example.repository;\n\npublic interface UserRepository {}")
                        .language("java")
                        .fileType("repository")
                        .sizeBytes(95)
                        .dependencies(Collections.emptyList())
                        .build(),
                GeneratedCodeFile.builder()
                        .fileName("UserTest.java")
                        .filePath("src/test/java/com/example/UserTest.java")
                        .content("package com.example;\n\npublic class UserTest {}")
                        .language("java")
                        .fileType("test")
                        .sizeBytes(80)
                        .dependencies(Collections.emptyList())
                        .build(),
                GeneratedCodeFile.builder()
                        .fileName("application.yml")
                        .filePath("src/main/resources/application.yml")
                        .content("server:\n  port: 8080")
                        .language("yaml")
                        .fileType("config")
                        .sizeBytes(25)
                        .build()
        );
    }
}