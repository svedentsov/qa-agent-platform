package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L2 Tool Agent для поиска дубликатов тест-кейсов.
 * Находит семантически похожие (дублирующиеся) тест-кейсы.
 */
@Slf4j
@Component
@AgentMetadata(
        name = "test-case-deduplicator",
        description = "Находит семантически похожие (дублирующиеся) тест-кейсы в базе знаний.",
        level = AgentLevel.L2,
        categories = {"TESTING", "DEDUPLICATION"},
        requiresApproval = false
)
public class TestCaseDeduplicatorAgent extends TestCaseAgent {

    private final com.example.ragollama.agent.testanalysis.domain.TestCaseDeduplicationService deduplicationService;

    public TestCaseDeduplicatorAgent(
            AgentCollaborationEventService eventService,
            com.example.ragollama.agent.testanalysis.domain.TestCaseDeduplicationService deduplicationService) {
        super(eventService);
        this.deduplicationService = deduplicationService;
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        String testCaseId = (String) context.getInput("testCaseId");
        String testCaseContent = (String) context.getInput("testCaseContent");

        if (testCaseId == null || testCaseContent == null) {
            return Mono.just(AgentResult.failure(getAgentName(), 
                    "testCaseId and testCaseContent are required"));
        }

        return deduplicationService.findDuplicates(testCaseId, testCaseContent)
                .map(duplicates -> {
                    String summary = String.format("Поиск дубликатов для '%s' завершен. Найдено %d подтвержденных дубликатов.",
                            testCaseId, duplicates.size());
                    log.info(summary);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of("duplicates", duplicates)
                    );
                });
    }
}
