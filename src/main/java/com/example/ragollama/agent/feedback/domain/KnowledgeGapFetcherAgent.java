package com.example.ragollama.agent.feedback.domain;

import com.example.ragollama.agent.AgentCategory;
import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.agent.Toolbox;
import com.example.ragollama.agent.feedback.model.KnowledgeGapReport;
import com.example.ragollama.agent.feedback.tools.KnowledgeGapAnalyzer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L2 Tool Agent для извлечения пробелов в знаниях из БД.
 */
@Slf4j
@Component
@Toolbox(name = "KnowledgeGapTools", description = "Инструменты для анализа пробелов в знаниях.")
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.KNOWLEDGE, tags = {"knowledge-gap", "analysis", "feedback", "rag"})
@RequiredArgsConstructor
public class KnowledgeGapFetcherAgent implements ToolAgent {

    public static final String DOMAIN_KEY = "domain";
    public static final String START_DATE_KEY = "startDate";
    public static final String END_DATE_KEY = "endDate";
    public static final String MIN_OCCURRENCES_KEY = "minOccurrences";

    private final KnowledgeGapAnalyzer knowledgeGapAnalyzer;

    @Override
    public String getName() {
        return "knowledge-gap-fetcher";
    }

    @Override
    public String getDescription() {
        return "Извлекает из базы данных все запросы, на которые система не нашла ответ.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(DOMAIN_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        String domain = (String) payload.get(DOMAIN_KEY);
        String startDateStr = (String) payload.get(START_DATE_KEY);
        String endDateStr = (String) payload.get(END_DATE_KEY);
        Integer minOccurrences = (Integer) payload.getOrDefault(MIN_OCCURRENCES_KEY, 2);

        log.info("KnowledgeGapFetcherAgent: поиск пробелов в знаниях для домена {}", domain);

        return knowledgeGapAnalyzer.analyzeGaps(domain, startDateStr, endDateStr, minOccurrences)
                .map(report -> {
                    String summary = String.format("Найдено %d пробелов в знаниях, топ темы: %s",
                            report.getGaps().size(),
                            String.join(", ", report.getTopMissingTopics().subList(0, 
                                    Math.min(3, report.getTopMissingTopics().size()))));

                    log.info(summary);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "gapCount", report.getGaps().size(),
                                    "gaps", report.getGaps(),
                                    "topMissingTopics", report.getTopMissingTopics(),
                                    "suggestedActions", report.getSuggestedActions(),
                                    "domain", domain != null ? domain : ""
                            )
                    );
                })
                .onErrorResume(error -> {
                    log.error("Ошибка при поиске пробелов: {}", error.getMessage());
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка при поиске пробелов: " + error.getMessage(),
                            Map.of("error", error.getMessage())
                    ));
                });
    }
}