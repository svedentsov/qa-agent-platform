package com.example.ragollama.agent.feedback.domain;

import com.example.ragollama.agent.AgentCategory;
import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.agent.Toolbox;
import com.example.ragollama.agent.feedback.model.FeedbackClusterReport;
import com.example.ragollama.agent.feedback.tools.FeedbackClusterer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * L2 Tool Agent для кластеризации фидбэка по темам.
 */
@Slf4j
@Component
@Toolbox(name = "FeedbackAnalysisTools", description = "Инструменты для анализа и кластеризации фидбэка.")
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.ANALYTICS, tags = {"feedback", "clustering", "analysis"})
@RequiredArgsConstructor
public class UserFeedbackClustererAgent implements ToolAgent {

    public static final String FEEDBACK_ITEMS_KEY = "feedbackItems";
    public static final String NUM_CLUSTERS_KEY = "numClusters";
    public static final String MIN_CLUSTER_SIZE_KEY = "minClusterSize";

    private final FeedbackClusterer feedbackClusterer;

    @Override
    public String getName() {
        return "user-feedback-clusterer";
    }

    @Override
    public String getDescription() {
        return "Анализирует и кластеризует сырой пользовательский фидбэк по темам.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(FEEDBACK_ITEMS_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> feedbackItems = (List<Map<String, Object>>) payload.get(FEEDBACK_ITEMS_KEY);
        Integer numClusters = (Integer) payload.getOrDefault(NUM_CLUSTERS_KEY, 5);
        Integer minClusterSize = (Integer) payload.getOrDefault(MIN_CLUSTER_SIZE_KEY, 3);

        log.info("UserFeedbackClustererAgent: кластеризация {} отзывов", 
                feedbackItems != null ? feedbackItems.size() : 0);

        return feedbackClusterer.cluster(feedbackItems, numClusters, minClusterSize)
                .map(report -> {
                    String summary = String.format("Кластеризация завершена: %d кластеров, топ темы: %s",
                            report.getClusters().size(),
                            String.join(", ", report.getTopThemes().subList(0, Math.min(3, report.getTopThemes().size()))));

                    log.info(summary);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "clusterCount", report.getClusters().size(),
                                    "clusters", report.getClusters(),
                                    "topThemes", report.getTopThemes(),
                                    "outliers", report.getOutliers()
                            )
                    );
                })
                .onErrorResume(error -> {
                    log.error("Ошибка при кластеризации: {}", error.getMessage());
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка при кластеризации: " + error.getMessage(),
                            Map.of("error", error.getMessage())
                    ));
                });
    }
}