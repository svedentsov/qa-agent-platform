package com.svedentsov.qa.agent.coverage.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.shared.util.code.CodebaseMappingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L2,
        category = AgentCategory.TESTING,
        tags = {"coverage", "gap-analysis", "test-impact"},
        promptTemplateName = "test-coverage-analyzer"
)
@RequiredArgsConstructor
public class TestGapAnalyzerAgent implements ToolAgent {

    private final CodebaseMappingService codebaseMappingService;

    @Override
    public String getName() {
        return "test-gap-analyzer";
    }

    @Override
    public String getDescription() {
        return "Анализирует изменения в Git и находит файлы с исходным кодом, для которых не были обновлены тесты.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("changedFiles");
    }

    @Override
    @SuppressWarnings("unchecked")
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.fromCallable(() -> {
            List<String> changedFiles = (List<String>) context.payload().get("changedFiles");

            List<String> changedSourceFiles = changedFiles.stream()
                    .filter(file -> file.contains("src/main/java"))
                    .toList();

            Set<String> changedTestFiles = changedFiles.stream()
                    .filter(file -> file.contains("src/test/java"))
                    .collect(Collectors.toSet());

            List<String> gaps = changedSourceFiles.stream()
                    .filter(sourceFile -> codebaseMappingService.findTestForAppFile(sourceFile)
                            .map(expectedTestFile -> !changedTestFiles.contains(expectedTestFile))
                            .orElse(true))
                    .distinct()
                    .toList();

            String summary;
            if (gaps.isEmpty()) {
                summary = "Анализ покрытия тестами пройден. Для всех измененных файлов найдены изменения в тестах.";
                log.info(summary);
            } else {
                summary = String.format("Внимание! Обнаружено %d потенциальных пробелов в тестовом покрытии.", gaps.size());
                log.warn("{}. Файлы: {}", summary, gaps);
            }

            return new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    summary,
                    Map.of("untestedSourceFiles", gaps)
            );
        });
    }
}
