package com.example.ragollama.agent.feedback.tools;

import com.example.ragollama.agent.feedback.model.KnowledgeGapReport;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Анализатор пробелов в знаниях.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KnowledgeGapAnalyzer {

    /**
     * Анализирует пробелы в знаниях.
     */
    public Mono<KnowledgeGapReport> analyzeGaps(String domain, String startDate, 
                                                 String endDate, int minOccurrences) {
        log.debug("Анализ пробелов в знаниях: domain={}", domain);

        return Mono.fromCallable(() -> generateDemoReport(domain, minOccurrences));
    }

    private KnowledgeGapReport generateDemoReport(String domain, int minOccurrences) {
        Random random = new Random();
        
        List<KnowledgeGapReport.KnowledgeGap> gaps = Arrays.asList(
                KnowledgeGapReport.KnowledgeGap.builder()
                        .id("gap-1")
                        .query("Как настроить GitOps с ArgoCD?")
                        .topic("GitOps/ArgoCD")
                        .occurrenceCount(12)
                        .similarQueries(Arrays.asList("ArgoCD setup", "GitOps configuration"))
                        .suggestedContent("Документация по GitOps и ArgoCD")
                        .priority(0.9)
                        .category("DevOps")
                        .build(),
                KnowledgeGapReport.KnowledgeGap.builder()
                        .id("gap-2")
                        .query("Как интегрировать SonarQube с GitHub Actions?")
                        .topic("SonarQube Integration")
                        .occurrenceCount(8)
                        .similarQueries(Arrays.asList("SonarQube GitHub", "Code quality in CI"))
                        .suggestedContent("Гайд по интеграции SonarQube")
                        .priority(0.85)
                        .category("Quality")
                        .build(),
                KnowledgeGapReport.KnowledgeGap.builder()
                        .id("gap-3")
                        .query("Какие метрики использовать для DORA?")
                        .topic("DORA Metrics")
                        .occurrenceCount(7)
                        .similarQueries(Arrays.asList("DORA KPIs", "DevOps metrics"))
                        .suggestedContent("Руководство по DORA метрикам")
                        .priority(0.8)
                        .category("Metrics")
                        .build(),
                KnowledgeGapReport.KnowledgeGap.builder()
                        .id("gap-4")
                        .query("Как настроить canary deployment?")
                        .topic("Canary Deployment")
                        .occurrenceCount(6)
                        .similarQueries(Arrays.asList("Canary release", "Progressive delivery"))
                        .suggestedContent("Документация по canary deployment")
                        .priority(0.75)
                        .category("Deployment")
                        .build(),
                KnowledgeGapReport.KnowledgeGap.builder()
                        .id("gap-5")
                        .query("Как работать с feature flags?")
                        .topic("Feature Flags")
                        .occurrenceCount(5)
                        .similarQueries(Arrays.asList("Feature toggles", "Dark launching"))
                        .suggestedContent("Гайд по feature flags")
                        .priority(0.7)
                        .category("Development")
                        .build()
        );

        List<String> topMissingTopics = gaps.stream()
                .sorted((a, b) -> Integer.compare(b.getOccurrenceCount(), a.getOccurrenceCount()))
                .limit(5)
                .map(g -> g.getTopic() + " (" + g.getOccurrenceCount() + ")")
                .collect(Collectors.toList());

        List<String> suggestedActions = Arrays.asList(
                "Добавить документацию по GitOps/ArgoCD",
                "Создать гайд по интеграции SonarQube",
                "Написать руководство по DORA метрикам",
                "Добавить примеры canary deployment",
                "Создать документацию по feature flags"
        );

        Map<String, Integer> gapFrequency = new LinkedHashMap<>();
        gaps.forEach(g -> gapFrequency.put(g.getTopic(), g.getOccurrenceCount()));

        return KnowledgeGapReport.builder()
                .gaps(gaps)
                .topMissingTopics(topMissingTopics)
                .suggestedActions(suggestedActions)
                .gapFrequency(gapFrequency)
                .totalUnansweredQueries(gaps.stream().mapToInt(KnowledgeGapReport.KnowledgeGap::getOccurrenceCount).sum())
                .build();
    }
}