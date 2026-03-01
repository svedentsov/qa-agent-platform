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
import com.example.ragollama.tms.domain.model.GeneratedTestCase;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L3 Specialist Agent для дизайна тест-кейсов.
 * Генерирует позитивный 'happy path' тест на основе требований.
 * 
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 */
@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L3, 
        category = AgentCategory.TESTING, 
        tags = {"test-design", "happy-path", "test-generation", "requirements"},
        categories = {"TESTING", "DESIGN"},
        requiresApproval = false
)
public class TestDesignerAgent extends TestCaseAgent {

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    public TestDesignerAgent(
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
        String requirements = (String) context.getInput("requirementsText");
        
        if (requirements == null || requirements.isBlank()) {
            return Mono.just(AgentResult.failure(getAgentName(), "requirementsText is required"));
        }
        
        return llmClient.callWithTemplateForJson("test-designer", Map.of("requirements", requirements), ModelCapability.BALANCED)
                .map(this::parseLlmResponse)
                .map(testCase -> {
                    log.info("TestDesignerAgent успешно сгенерировал позитивный тест: {}", testCase.testName());
                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            "Позитивный тест успешно сгенерирован.",
                            Map.of("initialTestCase", testCase)
                    );
                });
    }

    private GeneratedTestCase parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, GeneratedTestCase.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("TestDesignerAgent LLM вернул невалидный JSON.", e);
        }
    }
}
