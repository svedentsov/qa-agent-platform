package com.svedentsov.qa.agent.buganalysis.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.buganalysis.model.BugReportSummary;
import com.svedentsov.qa.agent.buganalysis.model.EnhancedBugReport;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class BugReportEnhancerAgent implements ToolAgent {

    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "bug-report-enhancer";
    }

    @Override
    public String getDescription() {
        return "Обогащает и структурирует 'сырой' баг-репорт, добавляя контекст и ища дубликаты.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("bugReportSummary") && context.payload().containsKey("isDuplicate");
    }

    @Override
    @SuppressWarnings("unchecked")
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.fromCallable(() -> {
            BugReportSummary summary = convertSummary(context.payload().get("bugReportSummary"));
            boolean isDuplicate = (boolean) context.payload().get("isDuplicate");
            List<String> candidates = (List<String>) context.payload().getOrDefault("candidates", List.of());

            EnhancedBugReport.DuplicateAnalysis duplicateAnalysis =
                    new EnhancedBugReport.DuplicateAnalysis(isDuplicate, candidates);

            EnhancedBugReport finalReport = new EnhancedBugReport(summary, duplicateAnalysis);

            return new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Баг-репорт успешно обогащен и проанализирован.",
                    Map.of("enhancedBugReport", finalReport)
            );
        });
    }

    private BugReportSummary convertSummary(Object rawSummary) {
        try {
            if (rawSummary instanceof BugReportSummary summary) {
                return summary;
            }
            return objectMapper.convertValue(rawSummary, BugReportSummary.class);
        } catch (IllegalArgumentException e) {
            log.error("Ошибка конвертации данных для агента {}: {}", getName(), e.getMessage());
            throw new IllegalArgumentException("Неверный формат данных для 'bugReportSummary'", e);
        }
    }
}
