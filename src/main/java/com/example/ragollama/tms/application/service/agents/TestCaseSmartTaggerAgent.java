package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentCategory;
import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.domain.model.SmartTagsResult;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * L3 Specialist Agent для умного тегирования тест-кейсов.
 * Автоматически определяет релевантные теги на основе содержания.
 * 
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 */
@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L3, 
        category = AgentCategory.TESTING, 
        tags = {"tagging", "test-cases", "categorization", "auto-tagging"},
        categories = {"TESTING", "TAGGING"},
        requiresApproval = false
)
public class TestCaseSmartTaggerAgent extends TestCaseAgent {

    public static final String TEST_CASE_KEY = "testCase";
    public static final String EXISTING_TAGS_KEY = "existingTags";
    public static final String PROJECT_CONTEXT_KEY = "projectContext";

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    public TestCaseSmartTaggerAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil) {
        super(eventService);
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
        this.jsonExtractorUtil = jsonExtractorUtil;
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        @SuppressWarnings("unchecked")
        Map<String, Object> testCase = (Map<String, Object>) context.getInput(TEST_CASE_KEY);

        @SuppressWarnings("unchecked")
        List<String> existingTags = (List<String>) context.getInputOrDefault(EXISTING_TAGS_KEY, List.of());

        String projectContext = (String) context.getInputOrDefault(PROJECT_CONTEXT_KEY, "");

        if (testCase == null) {
            return Mono.just(AgentResult.failure(getAgentName(), "testCase is required"));
        }

        String testCaseId = (String) testCase.get("id");
        log.info("TestCaseSmartTaggerAgent: тегирование '{}'", testCaseId);

        try {
            String testCaseJson = objectMapper.writeValueAsString(testCase);
            String existingTagsJson = objectMapper.writeValueAsString(existingTags);

            return llmClient.callWithTemplateForJson("test-case-smart-tagger", Map.of(
                            "testCase", testCaseJson,
                            "existingTags", existingTagsJson,
                            "projectContext", projectContext
                    ), ModelCapability.FAST_RELIABLE)
                    .map(this::parseLlmResponse)
                    .map(tagsResult -> {
                        log.info("TestCaseSmartTaggerAgent: предложено {} тегов для '{}'",
                                tagsResult.suggestedTags().size(), testCaseId);

                        return new AgentResult(
                                getName(),
                                AgentResult.Status.SUCCESS,
                                String.format("Предложено %d тегов (удалить: %d)",
                                        tagsResult.suggestedTags().size(),
                                        tagsResult.tagsToRemove().size()),
                                Map.of(
                                        "smartTags", tagsResult,
                                        "suggestedCount", tagsResult.suggestedTags().size(),
                                        "suggestedTags", tagsResult.suggestedTags().stream()
                                                .map(SmartTagsResult.TagSuggestion::tag)
                                                .toList()
                                )
                        );
                    });

        } catch (JsonProcessingException e) {
            log.error("TestCaseSmartTaggerAgent: ошибка сериализации", e);
            return Mono.just(AgentResult.failure(getAgentName(), "Ошибка подготовки данных: " + e.getMessage()));
        }
    }

    private SmartTagsResult parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                throw new ProcessingException("LLM вернула пустой JSON-блок");
            }
            return objectMapper.readValue(cleanedJson, SmartTagsResult.class);
        } catch (JsonProcessingException e) {
            log.error("TestCaseSmartTaggerAgent: ошибка парсинга: {}", jsonResponse, e);
            throw new ProcessingException("LLM вернула невалидный JSON", e);
        }
    }
}
