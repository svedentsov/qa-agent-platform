package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * L2 Tool Agent для генерации чек-листов.
 * Генерирует чек-лист для ручного тестирования по описанию функциональности.
 * 
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 */
@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L2,
        categories = {"TESTING", "CHECKLIST"},
        requiresApproval = false
)
public class ChecklistGeneratorAgent extends TestCaseAgent {

    public static final String FEATURE_DESCRIPTION_KEY = "featureDescription";

    private final UnifiedLlmClient llmClient;

    public ChecklistGeneratorAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient) {
        super(eventService);
        this.llmClient = llmClient;
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        String featureDescription = (String) context.getInput(FEATURE_DESCRIPTION_KEY);
        
        if (featureDescription == null || featureDescription.isBlank()) {
            return Mono.just(AgentResult.failure(getAgentName(), "featureDescription is required"));
        }
        
        return llmClient.callWithTemplate("checklist-generator", Map.of("feature_description", featureDescription), ModelCapability.BALANCED)
                .map(llmResponse -> {
                    List<String> checklistItems = parseToList(llmResponse);
                    String summary = "Чек-лист успешно сгенерирован. Найдено " + checklistItems.size() + " пунктов для проверки.";
                    log.info("ChecklistGeneratorAgent: сгенерирован чек-лист из {} пунктов.", checklistItems.size());

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of("checklist", checklistItems)
                    );
                });
    }

    private List<String> parseToList(String llmResponse) {
        if (llmResponse == null || llmResponse.isBlank()) {
            return List.of();
        }
        return Arrays.stream(llmResponse.split("\n"))
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .collect(Collectors.toList());
    }
}
