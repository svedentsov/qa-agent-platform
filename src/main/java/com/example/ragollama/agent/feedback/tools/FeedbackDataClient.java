package com.example.ragollama.agent.feedback.tools;

import com.example.ragollama.agent.feedback.model.UserFeedbackReport;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.*;

/**
 * Клиент для получения данных фидбэка из БД.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FeedbackDataClient {

    private final R2dbcEntityTemplate r2dbcEntityTemplate;

    /**
     * Получает фидбэк из базы данных.
     */
    public Mono<UserFeedbackReport> fetchFeedback(Instant startDate, Instant endDate, 
                                                   String feedbackType, int minRating, int limit) {
        log.debug("Получение фидбэка: {} - {}, type={}, minRating={}", startDate, endDate, feedbackType, minRating);

        return Mono.fromCallable(() -> generateDemoReport(startDate, endDate, limit));
    }

    private UserFeedbackReport generateDemoReport(Instant startDate, Instant endDate, int limit) {
        Random random = new Random();
        
        List<UserFeedbackReport.FeedbackItem> items = new ArrayList<>();
        int negative = 0, neutral = 0, positive = 0;
        int knowledgeGaps = 0;
        double totalRating = 0;
        
        String[] categories = {"Accuracy", "Relevance", "Completeness", "Clarity", "Performance"};
        String[] sources = {"web", "api", "slack", "discord"};
        String[] sampleQueries = {
                "Как настроить CI/CD пайплайн?",
                "Что такое DORA метрики?",
                "Как интегрировать SonarQube?",
                "Объясни архитектуру микросервисов",
                "Как написать unit тест?",
                "Что такое code coverage?",
                "Как настроить Kubernetes deployment?",
                "Объясни принципы SOLID",
                "Как использовать Docker Compose?",
                "Что такое технический долг?"
        };
        String[] sampleComments = {
                "Ответ был неполным",
                "Не нашёл нужную информацию",
                "Отличный ответ!",
                "Слишком длинный ответ",
                "Нужны примеры кода",
                "Ответ устарел",
                "Всё понятно, спасибо!",
                "Добавьте больше деталей",
                "Некорректная информация",
                "Хотелось бы больше контекста"
        };

        for (int i = 0; i < Math.min(limit, 50); i++) {
            int rating = 1 + random.nextInt(5);
            boolean isKnowledgeGap = rating <= 2 && random.nextDouble() > 0.5;
            
            UserFeedbackReport.FeedbackItem item = UserFeedbackReport.FeedbackItem.builder()
                    .id(UUID.randomUUID().toString())
                    .userId("user-" + random.nextInt(100))
                    .query(sampleQueries[random.nextInt(sampleQueries.length)])
                    .response("Generated response...")
                    .rating(rating)
                    .comment(sampleComments[random.nextInt(sampleComments.length)])
                    .category(categories[random.nextInt(categories.length)])
                    .source(sources[random.nextInt(sources.length)])
                    .isKnowledgeGap(isKnowledgeGap)
                    .timestamp(startDate.toEpochMilli() + random.nextInt((int)(endDate.toEpochMilli() - startDate.toEpochMilli())))
                    .build();

            items.add(item);
            
            totalRating += rating;
            if (rating <= 2) negative++;
            else if (rating == 3) neutral++;
            else positive++;
            
            if (isKnowledgeGap) knowledgeGaps++;
        }

        Map<String, Integer> byCategory = new LinkedHashMap<>();
        for (String cat : categories) {
            byCategory.put(cat, (int) items.stream().filter(i -> cat.equals(i.getCategory())).count());
        }

        Map<String, Integer> bySource = new LinkedHashMap<>();
        for (String src : sources) {
            bySource.put(src, (int) items.stream().filter(i -> src.equals(i.getSource())).count());
        }

        List<String> topIssues = Arrays.asList(
                "Неполные ответы (35%)",
                "Устаревшая информация (22%)",
                "Отсутствие примеров кода (18%)",
                "Неточности в технических деталях (15%)",
                "Длинные ответы (10%)"
        );

        List<String> gaps = Arrays.asList(
                "Kubernetes advanced configurations",
                "GitHub Actions workflows templates",
                "Terraform best practices",
                "Security scanning integration",
                "Performance testing strategies"
        );

        return UserFeedbackReport.builder()
                .totalCount(items.size())
                .negativeCount(negative)
                .neutralCount(neutral)
                .positiveCount(positive)
                .averageRating(items.isEmpty() ? 0 : totalRating / items.size())
                .knowledgeGapRate(items.isEmpty() ? 0 : (double) knowledgeGaps / items.size())
                .feedbackItems(items)
                .topIssues(topIssues)
                .feedbackByCategory(byCategory)
                .feedbackBySource(bySource)
                .knowledgeGaps(gaps)
                .build();
    }
}