package com.example.ragollama.agent.testanalysis.domain;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class TestCaseDeduplicatorAgent implements ToolAgent {

    private final TestCaseDeduplicationService deduplicationService;

    @Override
    public String getName() {
        return "test-case-deduplicator";
    }

    @Override
    public String getDescription() {
        return "Находит семантически похожие (дублирующиеся) тест-кейсы в базе знаний.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("testCaseId") && context.payload().containsKey("testCaseContent");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String testCaseId = (String) context.payload().get("testCaseId");
        String testCaseContent = (String) context.payload().get("testCaseContent");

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
