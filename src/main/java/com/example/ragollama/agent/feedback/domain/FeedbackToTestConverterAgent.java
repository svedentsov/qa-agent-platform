package com.example.ragollama.agent.feedback.domain;

import com.example.ragollama.agent.AgentCategory;
import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.agent.Toolbox;
import com.example.ragollama.agent.feedback.model.ConvertedTestCase;
import com.example.ragollama.agent.feedback.tools.FeedbackToTestConverter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * L2 Tool Agent для конвертации негативного фидбэка в тесты.
 */
@Slf4j
@Component
@Toolbox(name = "TestConversionTools", description = "Инструменты для конвертации фидбэка в тесты.")
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.TESTING, tags = {"feedback", "test-generation", "golden-dataset", "conversion"})
@RequiredArgsConstructor
public class FeedbackToTestConverterAgent implements ToolAgent {

    public static final String FEEDBACK_ITEM_KEY = "feedbackItem";
    public static final String FEEDBACK_ITEMS_KEY = "feedbackItems";
    public static final String TEST_TYPE_KEY = "testType";
    public static final String TARGET_KEY = "target";

    private final FeedbackToTestConverter converter;

    @Override
    public String getName() {
        return "feedback-to-test-converter";
    }

    @Override
    public String getDescription() {
        return "Анализирует негативный фидбэк и создает новый тест для золотого датасета.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(FEEDBACK_ITEM_KEY) || 
               context.payload().containsKey(FEEDBACK_ITEMS_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        
        @SuppressWarnings("unchecked")
        Map<String, Object> feedbackItem = (Map<String, Object>) payload.get(FEEDBACK_ITEM_KEY);
        
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> feedbackItems = (List<Map<String, Object>>) payload.get(FEEDBACK_ITEMS_KEY);
        
        String testType = (String) payload.getOrDefault(TEST_TYPE_KEY, "integration");
        String target = (String) payload.get(TARGET_KEY);

        log.info("FeedbackToTestConverterAgent: конвертация фидбэка в тесты");

        return converter.convert(feedbackItem, feedbackItems, testType, target)
                .map(testCases -> {
                    String summary = String.format("Создано %d тест-кейсов из фидбэка",
                            testCases.size());

                    log.info(summary);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "testCaseCount", testCases.size(),
                                    "testCases", testCases,
                                    "testType", testType
                            )
                    );
                })
                .onErrorResume(error -> {
                    log.error("Ошибка при конвертации: {}", error.getMessage());
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка при конвертации: " + error.getMessage(),
                            Map.of("error", error.getMessage())
                    ));
                });
    }
}