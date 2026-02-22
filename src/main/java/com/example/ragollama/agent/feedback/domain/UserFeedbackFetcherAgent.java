package com.example.ragollama.agent.feedback.domain;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.feedback.model.UserFeedbackReport;
import com.example.ragollama.agent.feedback.tools.FeedbackDataClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * L2 Tool Agent для сбора негативного фидбэка и пробелов в знаниях из БД.
 */
@Slf4j
@Component
@Toolbox(name = "FeedbackTools", description = "Инструменты для сбора и анализа пользовательского фидбэка.")
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.ANALYTICS, tags = {"feedback", "user-feedback", "data-collection"})
@RequiredArgsConstructor
public class UserFeedbackFetcherAgent implements ToolAgent {

    public static final String START_DATE_KEY = "startDate";
    public static final String END_DATE_KEY = "endDate";
    public static final String FEEDBACK_TYPE_KEY = "feedbackType";
    public static final String MIN_RATING_KEY = "minRating";
    public static final String LIMIT_KEY = "limit";

    private final FeedbackDataClient feedbackDataClient;

    @Override
    public String getName() {
        return "user-feedback-fetcher";
    }

    @Override
    public String getDescription() {
        return "Собирает негативный фидбэк и пробелы в знаниях из базы данных за период.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(START_DATE_KEY) || 
               context.payload().containsKey(FEEDBACK_TYPE_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        String startDateStr = (String) payload.get(START_DATE_KEY);
        String endDateStr = (String) payload.get(END_DATE_KEY);
        String feedbackType = (String) payload.get(FEEDBACK_TYPE_KEY);
        Integer minRating = (Integer) payload.getOrDefault(MIN_RATING_KEY, 3);
        Integer limit = (Integer) payload.getOrDefault(LIMIT_KEY, 100);

        Instant startDate = startDateStr != null ? Instant.parse(startDateStr) : Instant.now().minus(Duration.ofDays(30));
        Instant endDate = endDateStr != null ? Instant.parse(endDateStr) : Instant.now();

        log.info("UserFeedbackFetcherAgent: сбор фидбэка за период {} - {}", startDate, endDate);

        return feedbackDataClient.fetchFeedback(startDate, endDate, feedbackType, minRating, limit)
                .map(report -> {
                    String summary = String.format("Собрано %d отзывов: негативных %d, нейтральных %d, %.1f%% 'пробелов в знаниях'",
                            report.getTotalCount(),
                            report.getNegativeCount(),
                            report.getNeutralCount(),
                            report.getKnowledgeGapRate() * 100);

                    log.info(summary);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "totalCount", report.getTotalCount(),
                                    "negativeCount", report.getNegativeCount(),
                                    "neutralCount", report.getNeutralCount(),
                                    "positiveCount", report.getPositiveCount(),
                                    "averageRating", report.getAverageRating(),
                                    "knowledgeGapRate", report.getKnowledgeGapRate(),
                                    "topIssues", report.getTopIssues(),
                                    "feedbackByCategory", report.getFeedbackByCategory(),
                                    "periodStart", startDate.toString(),
                                    "periodEnd", endDate.toString()
                            )
                    );
                })
                .onErrorResume(error -> {
                    log.error("Ошибка при сборе фидбэка: {}", error.getMessage());
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка при сборе фидбэка: " + error.getMessage(),
                            Map.of("error", error.getMessage())
                    ));
                });
    }
}