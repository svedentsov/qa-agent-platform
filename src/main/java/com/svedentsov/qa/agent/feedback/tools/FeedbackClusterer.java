package com.svedentsov.qa.agent.feedback.tools;

import com.svedentsov.qa.agent.feedback.model.FeedbackClusterReport;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Кластеризатор фидбэка.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FeedbackClusterer {

    /**
     * Кластеризует отзывы по темам.
     */
    public Mono<FeedbackClusterReport> cluster(List<Map<String, Object>> feedbackItems,
                                               int numClusters, int minClusterSize) {
        log.debug("Кластеризация {} отзывов в {} кластеров",
                feedbackItems != null ? feedbackItems.size() : 0, numClusters);

        return Mono.fromCallable(() -> {
            if (feedbackItems == null || feedbackItems.isEmpty()) {
                return FeedbackClusterReport.builder()
                        .clusters(List.of())
                        .topThemes(List.of())
                        .outliers(List.of())
                        .totalItems(0)
                        .build();
            }
            return performClustering(feedbackItems, numClusters, minClusterSize);
        });
    }

    private FeedbackClusterReport performClustering(List<Map<String, Object>> items,
                                                    int numClusters, int minClusterSize) {
        // Упрощённая кластеризация по ключевым словам
        Map<String, List<Map<String, Object>>> keywordGroups = new HashMap<>();

        String[][] topicKeywords = {
                {"refund", "refunds", "chargeback", "return"},
                {"payment", "payments", "card", "authorization", "3ds", "3-d secure", "checkout", "money", "captured"},
                {"mobile", "button", "screen", "ux", "ui"},
                {"ci", "cd", "pipeline", "deployment", "build"},
                {"test", "testing", "coverage", "unit", "integration"},
                {"security", "vulnerability", "scan", "auth"},
                {"performance", "slow", "latency", "optimization"},
                {"documentation", "docs", "example", "tutorial"},
                {"api", "endpoint", "rest", "graphql"},
                {"code", "quality", "refactor", "clean"},
                {"error", "bug", "issue", "problem"}
        };

        String[] topicLabels = {
                "Refunds",
                "Payments",
                "Mobile UX",
                "CI/CD Pipeline",
                "Testing",
                "Security",
                "Performance",
                "Documentation",
                "API",
                "Code Quality",
                "Errors & Bugs"
        };
        Map<String, List<String>> keywordsByLabel = new HashMap<>();
        for (int i = 0; i < topicLabels.length; i++) {
            keywordsByLabel.put(topicLabels[i], Arrays.asList(topicKeywords[i]));
        }

        for (Map<String, Object> item : items) {
            String text = feedbackText(item);

            boolean grouped = false;
            for (int i = 0; i < topicKeywords.length; i++) {
                for (String keyword : topicKeywords[i]) {
                    if (text.contains(keyword)) {
                        keywordGroups.computeIfAbsent(topicLabels[i], k -> new ArrayList<>()).add(item);
                        grouped = true;
                        break;
                    }
                }
                if (grouped) break;
            }

            if (!grouped) {
                keywordGroups.computeIfAbsent("Other", k -> new ArrayList<>()).add(item);
            }
        }

        List<FeedbackClusterReport.FeedbackCluster> clusters = new ArrayList<>();
        List<String> outliers = new ArrayList<>();

        int clusterId = 1;
        for (Map.Entry<String, List<Map<String, Object>>> entry : keywordGroups.entrySet()) {
            String label = entry.getKey();
            List<Map<String, Object>> clusterItems = entry.getValue();

            if (clusterItems.size() < minClusterSize) {
                outliers.add(label + " (" + clusterItems.size() + " items)");
                continue;
            }

            double avgRating = clusterItems.stream()
                    .mapToDouble(i -> ((Number) i.getOrDefault("rating", 3)).doubleValue())
                    .average()
                    .orElse(3.0);

            List<String> samples = clusterItems.stream()
                    .limit(3)
                    .map(this::sampleText)
                    .filter(c -> c != null && !c.isEmpty())
                    .collect(Collectors.toList());

            clusters.add(FeedbackClusterReport.FeedbackCluster.builder()
                    .id("cluster-" + clusterId++)
                    .label(label)
                    .description("Кластер отзывов по теме: " + label)
                    .keywords(keywordsByLabel.getOrDefault(label, List.of()))
                    .itemCount(clusterItems.size())
                    .avgRating(avgRating)
                    .sentiment(avgRating > 3 ? 0.5 + (avgRating - 3) * 0.25 : avgRating / 6.0)
                    .sampleFeedback(samples)
                    .build());
        }

        // Сортируем по размеру
        clusters.sort((a, b) -> Integer.compare(b.getItemCount(), a.getItemCount()));

        List<String> topThemes = clusters.stream()
                .limit(5)
                .map(c -> c.getLabel() + " (" + c.getItemCount() + ")")
                .collect(Collectors.toList());

        return FeedbackClusterReport.builder()
                .clusters(clusters.stream().limit(numClusters).collect(Collectors.toList()))
                .topThemes(topThemes)
                .outliers(outliers)
                .totalItems(items.size())
                .build();
    }

    private String feedbackText(Map<String, Object> item) {
        return List.of("query", "comment", "text", "message", "feedback", "title", "category").stream()
                .map(key -> String.valueOf(item.getOrDefault(key, "")))
                .filter(value -> value != null && !value.isBlank() && !"null".equalsIgnoreCase(value))
                .collect(Collectors.joining(" "))
                .toLowerCase(Locale.ROOT);
    }

    private String sampleText(Map<String, Object> item) {
        return List.of("comment", "text", "message", "feedback", "query").stream()
                .map(key -> String.valueOf(item.getOrDefault(key, "")))
                .filter(value -> value != null && !value.isBlank() && !"null".equalsIgnoreCase(value))
                .findFirst()
                .orElse("");
    }

    private FeedbackClusterReport generateDemoClusterReport() {
        List<FeedbackClusterReport.FeedbackCluster> clusters = Arrays.asList(
                FeedbackClusterReport.FeedbackCluster.builder()
                        .id("cluster-1")
                        .label("CI/CD Pipeline")
                        .description("Вопросы о настройке и использовании CI/CD")
                        .keywords(Arrays.asList("pipeline", "deployment", "build", "ci", "cd"))
                        .itemCount(15)
                        .avgRating(3.2)
                        .sentiment(0.45)
                        .sampleFeedback(Arrays.asList("Как настроить пайплайн?", "Deployment не работает"))
                        .build(),
                FeedbackClusterReport.FeedbackCluster.builder()
                        .id("cluster-2")
                        .label("Testing")
                        .description("Вопросы о тестировании")
                        .keywords(Arrays.asList("test", "coverage", "unit", "integration"))
                        .itemCount(12)
                        .avgRating(2.8)
                        .sentiment(0.35)
                        .sampleFeedback(Arrays.asList("Нужны примеры тестов", "Coverage не считается"))
                        .build(),
                FeedbackClusterReport.FeedbackCluster.builder()
                        .id("cluster-3")
                        .label("Documentation")
                        .description("Запросы на улучшение документации")
                        .keywords(Arrays.asList("docs", "documentation", "example", "tutorial"))
                        .itemCount(10)
                        .avgRating(2.5)
                        .sentiment(0.30)
                        .sampleFeedback(Arrays.asList("Нет документации", "Добавьте примеры"))
                        .build(),
                FeedbackClusterReport.FeedbackCluster.builder()
                        .id("cluster-4")
                        .label("Performance")
                        .description("Проблемы с производительностью")
                        .keywords(Arrays.asList("slow", "performance", "latency", "optimization"))
                        .itemCount(8)
                        .avgRating(2.2)
                        .sentiment(0.25)
                        .sampleFeedback(Arrays.asList("Очень медленно", "Timeout errors"))
                        .build(),
                FeedbackClusterReport.FeedbackCluster.builder()
                        .id("cluster-5")
                        .label("API")
                        .description("Вопросы по API")
                        .keywords(Arrays.asList("api", "endpoint", "rest", "request"))
                        .itemCount(6)
                        .avgRating(3.5)
                        .sentiment(0.55)
                        .sampleFeedback(Arrays.asList("Какой endpoint использовать?", "API возвращает ошибки"))
                        .build()
        );

        return FeedbackClusterReport.builder()
                .clusters(clusters)
                .topThemes(Arrays.asList("CI/CD Pipeline (15)", "Testing (12)", "Documentation (10)",
                        "Performance (8)", "API (6)"))
                .outliers(Arrays.asList("Security (2)", "Infrastructure (1)"))
                .totalItems(51)
                .build();
    }
}
