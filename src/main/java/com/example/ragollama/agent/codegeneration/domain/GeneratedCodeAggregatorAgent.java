package com.example.ragollama.agent.codegeneration.domain;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.codegeneration.model.GeneratedCodeFile;
import com.example.ragollama.agent.codegeneration.tools.CodeAggregator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * L2 Tool Agent для агрегации сгенерированных файлов.
 * Собирает все сгенерированные файлы в единый список для дальнейшей обработки.
 */
@Slf4j
@Component
@Toolbox(name = "CodeAggregationTools", description = "Инструменты для агрегации сгенерированного кода.")
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.CODE_GENERATION, tags = {"code-aggregation", "code-generation", "files"})
@RequiredArgsConstructor
public class GeneratedCodeAggregatorAgent implements ToolAgent {

    public static final String GENERATED_FILES_KEY = "generatedFiles";
    public static final String OUTPUT_DIRECTORY_KEY = "outputDirectory";
    public static final String FILE_PATTERNS_KEY = "filePatterns";

    private final CodeAggregator codeAggregator;

    @Override
    public String getName() {
        return "generated-code-aggregator";
    }

    @Override
    public String getDescription() {
        return "Собирает все сгенерированные файлы в единый список для дальнейшей обработки.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(GENERATED_FILES_KEY) || 
               context.payload().containsKey(OUTPUT_DIRECTORY_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> generatedFiles = (List<Map<String, Object>>) payload.get(GENERATED_FILES_KEY);
        String outputDirectory = (String) payload.get(OUTPUT_DIRECTORY_KEY);
        
        @SuppressWarnings("unchecked")
        List<String> filePatterns = (List<String>) payload.getOrDefault(FILE_PATTERNS_KEY, List.of("*.java"));

        log.info("GeneratedCodeAggregatorAgent: агрегация {} файлов", 
                generatedFiles != null ? generatedFiles.size() : 0);

        return codeAggregator.aggregate(generatedFiles, outputDirectory, filePatterns)
                .map(files -> {
                    String summary = String.format("Агрегировано %d файлов: %d Java, %d конфигураций, %d тестов",
                            files.size(),
                            files.stream().filter(f -> f.getFileName().endsWith(".java")).count(),
                            files.stream().filter(f -> f.getFileName().endsWith(".yml") || 
                                    f.getFileName().endsWith(".yaml") || 
                                    f.getFileName().endsWith(".properties")).count(),
                            files.stream().filter(f -> f.getFileName().contains("Test")).count());

                    log.info(summary);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "totalFiles", files.size(),
                                    "files", files,
                                    "outputDirectory", outputDirectory != null ? outputDirectory : ""
                            )
                    );
                })
                .onErrorResume(error -> {
                    log.error("Ошибка при агрегации файлов: {}", error.getMessage());
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка при агрегации файлов: " + error.getMessage(),
                            Map.of("error", error.getMessage())
                    ));
                });
    }
}