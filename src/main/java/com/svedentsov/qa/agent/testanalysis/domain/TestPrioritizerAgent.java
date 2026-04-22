package com.svedentsov.qa.agent.testanalysis.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.rag.domain.TestCaseService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L3,
        category = AgentCategory.TESTING,
        tags = {"prioritization", "ci-cd", "test-selection"},
        promptTemplateName = "test-case-prioritizer"
)
@RequiredArgsConstructor
public class TestPrioritizerAgent implements ToolAgent {

    public static final String GIT_DIFF_CONTENT_KEY = "gitDiffContent";
    private final TestCaseService testCaseService;

    @Override
    public String getName() {
        return "test-prioritizer";
    }

    @Override
    public String getDescription() {
        return "Анализирует git diff и приоритизирует тесты для запуска в CI/CD с помощью семантического поиска.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(GIT_DIFF_CONTENT_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String diffContent = (String) context.payload().get(GIT_DIFF_CONTENT_KEY);
        if (diffContent == null || diffContent.isBlank()) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Изменения в коде не найдены, приоритизация тестов не требуется.",
                    Map.of("prioritizedTests", List.of())
            ));
        }

        return testCaseService.findRelevantTestCases(diffContent)
                .map(foundDocuments -> {
                    List<String> testNames = foundDocuments.stream()
                            .map(doc -> doc.getMetadata().get("source").toString())
                            .distinct()
                            .toList();

                    String summary = "Приоритизация завершена. Найдено " + testNames.size() + " релевантных тестов.";
                    log.info(summary + " Тесты: {}", testNames);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of("prioritizedTests", testNames)
                    );
                });
    }
}
