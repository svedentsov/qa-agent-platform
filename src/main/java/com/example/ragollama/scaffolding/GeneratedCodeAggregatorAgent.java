package com.example.ragollama.scaffolding;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.scaffolding.dto.GeneratedFile;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Простой агент-агрегатор, который собирает все сгенерированные фрагменты
 * кода из контекста и преобразует их в единый, структурированный список
 * для передачи в `AutonomousDeveloperAgent`.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GeneratedCodeAggregatorAgent implements ToolAgent {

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
        return true; // Агент является служебным и может обработать любой контекст
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.fromCallable(() -> {
            List<GeneratedFile> allFiles = new ArrayList<>();
            Map<String, Object> payload = context.payload();

            // Извлекаем артефакты от каждого L3-агента-генератора
            if (payload.get("dto_code") instanceof String code)
                allFiles.add(new GeneratedFile("src/main/java/com/example/ragollama/dto/GeneratedDto.java", code));
            if (payload.get("controller_code") instanceof String code)
                allFiles.add(new GeneratedFile("src/main/java/com/example/ragollama/api/GeneratedController.java", code));
            if (payload.get("entity_code") instanceof String code)
                allFiles.add(new GeneratedFile("src/main/java/com/example/ragollama/domain/GeneratedEntity.java", code));
            if (payload.get("migration_sql") instanceof String code)
                allFiles.add(new GeneratedFile("src/main/resources/db/migration/V100__Generated_Migration.sql", code));
            if (payload.get("service_code") instanceof String code)
                allFiles.add(new GeneratedFile("src/main/java/com/example/ragollama/service/GeneratedService.java", code));
            if (payload.get("test_class_code") instanceof String code)
                allFiles.add(new GeneratedFile("src/test/java/com/example/ragollama/GeneratedTest.java", code));

            if (payload.get("generated_files") instanceof Map<?, ?> filesMap) {
                filesMap.forEach((fileName, content) -> {
                    if (fileName instanceof String && content instanceof String) {
                        allFiles.add(new GeneratedFile("src/main/resources/frontend/src/generated/" + fileName, (String) content));
                    }
                });
            }

            log.info("Агрегировано {} сгенерированных файлов.", allFiles.size());

            return new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Все сгенерированные файлы успешно собраны.",
                    Map.of("generated_files", allFiles)
            );
        });
    }
}
