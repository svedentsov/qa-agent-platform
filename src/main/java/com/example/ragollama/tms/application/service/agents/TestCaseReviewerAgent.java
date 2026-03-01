package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.support.AgentPromptBuilder;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * L3 Specialist Agent: Выполняет AI-ревью тест-кейса.
 * 
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 * Использует AgentPromptBuilder для построения промптов
 * и AgentResultBuilder для формирования результатов.
 * 
 * @see AbstractLlmAgent
 * @see AgentPromptBuilder
 * @see UnifiedLlmClient
 */
@Slf4j
@Component
@AgentMetadata(
        name = "test-case-reviewer",
        description = "Выполняет AI-ревью тест-кейса: оценивает качество, находит проблемы и даёт рекомендации",
        level = AgentLevel.L3,
        categories = {"TESTING", "REVIEW", "QUALITY"},
        requiresApproval = false
)
public class TestCaseReviewerAgent extends AbstractLlmAgent {

    public static final String TEST_CASE_KEY = "testCase";
    public static final String REQUIREMENTS_KEY = "requirements";

    private final TestCaseRepository testCaseRepository;
    private final AgentPromptBuilder promptBuilder;

    public TestCaseReviewerAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            TestCaseRepository testCaseRepository,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentPromptBuilder promptBuilder) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, promptBuilder);
        this.testCaseRepository = testCaseRepository;
        this.promptBuilder = promptBuilder;
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        UUID testCaseId = extractTestCaseId(context);

        if (testCaseId == null) {
            return Mono.just(AgentResult.failure(getAgentName(), "testCaseId is required"));
        }

        return testCaseRepository.findById(testCaseId)
                .flatMap(this::performReview)
                .switchIfEmpty(Mono.just(AgentResult.failure(getAgentName(),
                        "Test case not found: " + testCaseId)));
    }

    private Mono<AgentResult> performReview(TestCase testCase) {
        // Используем AgentPromptBuilder для построения промпта
        String prompt = promptBuilder.buildReviewPrompt(testCase);

        return executeLlmCall(prompt)
                .map(response -> parseReviewResult(response, testCase))
                .map(review -> resultBuilder(testCase.getId())
                        .testCaseTitle(testCase.getTitle())
                        .analyzedAt()
                        .data("review", review)
                        .metric("qualityScore", review.getOrDefault("qualityScore", 0))
                        .metric("issuesCount", review.getOrDefault("issuesCount", 0))
                        .metric("criticalIssues", review.getOrDefault("criticalIssuesCount", 0))
                        .buildWithTiming());
    }

    private Map<String, Object> parseReviewResult(String response, TestCase testCase) {
        try {
            Map<String, Object> parsed = parseToMap(response);
            parsed.put("testCaseId", testCase.getId().toString());
            return parsed;
        } catch (Exception e) {
            log.error("Failed to parse review result: {}", e.getMessage());
            return Map.of("error", e.getMessage(), "qualityScore", 0);
        }
    }
}