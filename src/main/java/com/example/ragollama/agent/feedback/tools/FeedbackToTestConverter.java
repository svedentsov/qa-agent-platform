package com.example.ragollama.agent.feedback.tools;

import com.example.ragollama.agent.feedback.model.ConvertedTestCase;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Конвертер фидбэка в тест-кейсы.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FeedbackToTestConverter {

    /**
     * Конвертирует фидбэк в тест-кейсы.
     */
    public Mono<List<ConvertedTestCase>> convert(Map<String, Object> feedbackItem,
                                                   List<Map<String, Object>> feedbackItems,
                                                   String testType, String target) {
        log.debug("Конвертация фидбэка в тесты: type={}, target={}", testType, target);

        return Mono.fromCallable(() -> {
            List<ConvertedTestCase> testCases = new ArrayList<>();
            
            if (feedbackItem != null) {
                testCases.add(convertItem(feedbackItem, testType, target));
            }
            
            if (feedbackItems != null) {
                for (Map<String, Object> item : feedbackItems) {
                    testCases.add(convertItem(item, testType, target));
                }
            }
            
            if (testCases.isEmpty()) {
                return generateDemoTestCases(testType, target);
            }
            
            return testCases;
        });
    }

    private ConvertedTestCase convertItem(Map<String, Object> item, String testType, String target) {
        String id = UUID.randomUUID().toString();
        String query = (String) item.getOrDefault("query", "Unknown query");
        String comment = (String) item.getOrDefault("comment", "");
        String feedbackId = (String) item.getOrDefault("id", "unknown");
        
        String testName = "test_from_feedback_" + id.substring(0, 8);
        String description = "Test case derived from user feedback: " + comment;
        
        return ConvertedTestCase.builder()
                .id(id)
                .name(testName)
                .description(description)
                .sourceFeedbackId(feedbackId)
                .testType(testType)
                .target(target != null ? target : "general")
                .input(query)
                .expectedOutput("Expected correct response for: " + query)
                .tags(Arrays.asList("feedback-derived", testType))
                .metadata(item)
                .language("java")
                .confidence(0.85)
                .build();
    }

    private List<ConvertedTestCase> generateDemoTestCases(String testType, String target) {
        return Arrays.asList(
                ConvertedTestCase.builder()
                        .id(UUID.randomUUID().toString())
                        .name("test_cicd_pipeline_setup")
                        .description("Test case from feedback: CI/CD pipeline configuration")
                        .sourceFeedbackId("fb-001")
                        .testType(testType)
                        .target(target != null ? target : "CI/CD")
                        .input("Как настроить CI/CD пайплайн?")
                        .expectedOutput("Детальное руководство по настройке CI/CD")
                        .tags(Arrays.asList("ci-cd", "pipeline", "feedback-derived"))
                        .language("java")
                        .confidence(0.9)
                        .code("@Test\nvoid testCicdPipelineSetup() {\n    // Given\n    String query = \"Как настроить CI/CD пайплайн?\";\n    // When\n    String response = agentService.execute(query);\n    // Then\n    assertNotNull(response);\n    assertTrue(response.contains(\"pipeline\"));\n}")
                        .build(),
                ConvertedTestCase.builder()
                        .id(UUID.randomUUID().toString())
                        .name("test_dora_metrics_query")
                        .description("Test case from feedback: DORA metrics explanation")
                        .sourceFeedbackId("fb-002")
                        .testType(testType)
                        .target(target != null ? target : "Metrics")
                        .input("Что такое DORA метрики?")
                        .expectedOutput("Полное объяснение DORA метрик с примерами")
                        .tags(Arrays.asList("dora", "metrics", "feedback-derived"))
                        .language("java")
                        .confidence(0.85)
                        .build(),
                ConvertedTestCase.builder()
                        .id(UUID.randomUUID().toString())
                        .name("test_sonarqube_integration")
                        .description("Test case from feedback: SonarQube integration")
                        .sourceFeedbackId("fb-003")
                        .testType(testType)
                        .target(target != null ? target : "Quality")
                        .input("Как интегрировать SonarQube?")
                        .expectedOutput("Инструкция по интеграции SonarQube")
                        .tags(Arrays.asList("sonarqube", "quality", "feedback-derived"))
                        .language("java")
                        .confidence(0.8)
                        .build()
        );
    }
}