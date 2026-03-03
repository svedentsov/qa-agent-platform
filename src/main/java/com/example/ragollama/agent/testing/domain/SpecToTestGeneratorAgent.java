package com.example.ragollama.agent.testing.domain;

import com.example.ragollama.agent.AgentCategory;
import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.agent.Toolbox;
import com.example.ragollama.agent.testing.model.GeneratedApiTest;
import com.example.ragollama.agent.testing.tools.SpecToTestConverter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * L2 Tool Agent для генерации API тестов из OpenAPI спецификации.
 */
@Slf4j
@Component
@Toolbox(name = "SpecTestTools", description = "Инструменты для генерации тестов из спецификаций.")
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.TESTING, tags = {"openapi", "test-generation", "restassured", "api-test"})
@RequiredArgsConstructor
public class SpecToTestGeneratorAgent implements ToolAgent {

    public static final String SPEC_KEY = "spec";
    public static final String SPEC_FILE_PATH_KEY = "specFilePath";
    public static final String FRAMEWORK_KEY = "framework";
    public static final String TARGET_PACKAGE_KEY = "targetPackage";

    private final SpecToTestConverter specToTestConverter;

    @Override
    public String getName() {
        return "spec-to-test-generator";
    }

    @Override
    public String getDescription() {
        return "Генерирует Java/RestAssured/JUnit5 код для API-теста на основе OpenAPI спецификации.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(SPEC_KEY) || 
               context.payload().containsKey(SPEC_FILE_PATH_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        String spec = (String) payload.get(SPEC_KEY);
        String specFilePath = (String) payload.get(SPEC_FILE_PATH_KEY);
        String framework = (String) payload.getOrDefault(FRAMEWORK_KEY, "restassured");
        String targetPackage = (String) payload.getOrDefault(TARGET_PACKAGE_KEY, "com.example.tests");

        log.info("SpecToTestGeneratorAgent: генерация тестов из спецификации");

        return specToTestConverter.generateTests(spec, specFilePath, framework, targetPackage)
                .map(tests -> {
                    String summary = String.format("Сгенерировано %d API тестов используя %s",
                            tests.size(), framework);

                    log.info(summary);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "testCount", tests.size(),
                                    "tests", tests,
                                    "framework", framework,
                                    "targetPackage", targetPackage
                            )
                    );
                })
                .onErrorResume(error -> {
                    log.error("Ошибка при генерации тестов: {}", error.getMessage());
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка при генерации тестов: " + error.getMessage(),
                            Map.of("error", error.getMessage())
                    ));
                });
    }
}