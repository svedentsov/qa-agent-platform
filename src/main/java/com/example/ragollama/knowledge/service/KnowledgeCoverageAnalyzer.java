package com.example.ragollama.knowledge.service;

import com.example.ragollama.knowledge.domain.KnowledgePage;
import com.example.ragollama.knowledge.repository.KnowledgePageRepository;
import com.example.ragollama.knowledge.traceability.KnowledgeTestRelation;
import com.example.ragollama.knowledge.traceability.KnowledgeTestRelationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Сервис для анализа покрытия документации тестами.
 * Вычисляет метрики покрытия, выявляет белые пятна, приоритизирует на основе рисков.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class KnowledgeCoverageAnalyzer {

    private final KnowledgePageRepository knowledgePageRepository;
    private final KnowledgeTestRelationRepository relationRepository;

    /**
     * Вычисляет общее покрытие тестами для всех документов.
     *
     * @return отчёт о покрытии
     */
    public Mono<CoverageReport> calculateOverallCoverage() {
        log.info("Вычисление общего покрытия тестами");

        return Mono.zip(
                knowledgePageRepository.findAll().collectList(),
                relationRepository.findAll().collectList()
        ).map(tuple -> {
            List<KnowledgePage> pages = tuple.getT1();
            List<KnowledgeTestRelation> relations = tuple.getT2();

            return buildCoverageReport(pages, relations, null);
        });
    }

    /**
     * Вычисляет покрытие для коллекции документов.
     *
     * @param collectionId ID коллекции
     * @return отчёт о покрытии
     */
    public Mono<CoverageReport> calculateCollectionCoverage(UUID collectionId) {
        log.info("Вычисление покрытия для коллекции {}", collectionId);

        return Mono.zip(
                knowledgePageRepository.findByCollectionId(collectionId).collectList(),
                relationRepository.findAll().collectList()
        ).map(tuple -> {
            List<KnowledgePage> pages = tuple.getT1();
            List<KnowledgeTestRelation> relations = tuple.getT2();

            return buildCoverageReport(pages, relations, collectionId);
        });
    }

    /**
     * Вычисляет покрытие для конкретного документа.
     *
     * @param pageId ID страницы
     * @return метрики покрытия документа
     */
    public Mono<PageCoverageMetrics> calculatePageCoverage(UUID pageId) {
        return knowledgePageRepository.findById(pageId)
                .flatMap(page -> {
                    return relationRepository.findByKnowledgePageId(pageId)
                            .collectList()
                            .map(relations -> {
                                int totalTests = relations.size();
                                long manualTests = relations.stream()
                                        .filter(r -> !Boolean.TRUE.equals(r.getCreatedByAi()))
                                        .count();
                                long aiTests = relations.stream()
                                        .filter(r -> Boolean.TRUE.equals(r.getCreatedByAi()))
                                        .count();

                                double avgConfidence = relations.stream()
                                        .filter(r -> r.getConfidenceScore() != null)
                                        .mapToDouble(KnowledgeTestRelation::getConfidenceScore)
                                        .average()
                                        .orElse(0.0);

                                // Оценка покрытия на основе количества тестов
                                double coverageScore = calculateCoverageScore(totalTests, page);

                                return PageCoverageMetrics.builder()
                                        .pageId(pageId)
                                        .pageTitle(page.getTitle())
                                        .totalTestCases(totalTests)
                                        .manualTestCases((int) manualTests)
                                        .aiGeneratedTestCases((int) aiTests)
                                        .averageConfidence(avgConfidence)
                                        .coverageScore(coverageScore)
                                        .coverageLevel(determineCoverageLevel(coverageScore))
                                        .lastModified(page.getUpdatedAt())
                                        .analyzedAt(OffsetDateTime.now())
                                        .build();
                            });
                });
    }

    /**
     * Выявляет документы без тестового покрытия (белые пятна).
     *
     * @return список непокрытых документов
     */
    public Flux<CoverageGap> findCoverageGaps() {
        log.info("Поиск непокрытых документов");

        return knowledgePageRepository.findAll()
                .flatMap(page -> {
                    return relationRepository.countByKnowledgePageId(page.getId())
                            .map(count -> {
                                if (count == 0) {
                                    return CoverageGap.builder()
                                            .pageId(page.getId())
                                            .pageTitle(page.getTitle())
                                            .collectionId(page.getCollectionId())
                                            .gapType(GapType.NO_COVERAGE)
                                            .priority(determineGapPriority(page))
                                            .reason("Документ не имеет связанных тест-кейсов")
                                            .suggestedAction("Сгенерировать тест-кейсы из документа")
                                            .build();
                                }
                                return null;
                            });
                })
                .filter(Objects::nonNull);
    }

    /**
     * Выявляет документы с низким покрытием.
     *
     * @param threshold порог покрытия (0.0 - 1.0)
     * @return список документов с низким покрытием
     */
    public Flux<CoverageGap> findLowCoveragePages(double threshold) {
        log.info("Поиск документов с покрытием ниже {}", threshold);

        return knowledgePageRepository.findAll()
                .flatMap(page -> {
                    return calculatePageCoverage(page.getId())
                            .map(metrics -> {
                                if (metrics.getCoverageScore() < threshold) {
                                    return CoverageGap.builder()
                                            .pageId(page.getId())
                                            .pageTitle(page.getTitle())
                                            .collectionId(page.getCollectionId())
                                            .gapType(GapType.LOW_COVERAGE)
                                            .priority(determineGapPriority(page))
                                            .reason(String.format(
                                                    "Низкое покрытие: %.1f%% (порог: %.1f%%)",
                                                    metrics.getCoverageScore() * 100,
                                                    threshold * 100))
                                            .suggestedAction("Добавить дополнительные тест-кейсы")
                                            .currentCoverage(metrics.getCoverageScore())
                                            .build();
                                }
                                return null;
                            });
                })
                .filter(Objects::nonNull);
    }

    /**
     * Приоритизирует документы для генерации тестов на основе рисков.
     *
     * @return приоритизированный список
     */
    public Mono<List<PrioritizedPage>> prioritizeByRisk() {
        log.info("Приоритизация документов по рискам");

        return knowledgePageRepository.findAll()
                .flatMap(page -> {
                    return relationRepository.countByKnowledgePageId(page.getId())
                            .map(testCount -> {
                                int count = testCount.intValue();
                                // Оценка риска на основе факторов
                                double riskScore = calculateRiskScore(page, count);
                                int priority = calculatePriority(riskScore);

                                return PrioritizedPage.builder()
                                        .pageId(page.getId())
                                        .pageTitle(page.getTitle())
                                        .collectionId(page.getCollectionId())
                                        .currentTestCount(count)
                                        .riskScore(riskScore)
                                        .priority(priority)
                                        .riskFactors(identifyRiskFactors(page, count))
                                        .recommendation(generateRecommendation(riskScore, count))
                                        .build();
                            });
                })
                .collectSortedList(Comparator.comparing(PrioritizedPage::getPriority).reversed());
    }

    /**
     * Вычисляет тренды покрытия во времени.
     *
     * @return тренды покрытия
     */
    public Mono<CoverageTrends> calculateCoverageTrends() {
        // Упрощённая реализация - в реальности нужны исторические данные
        return calculateOverallCoverage()
                .map(report -> CoverageTrends.builder()
                        .currentCoverage(report.getOverallCoverage())
                        .pagesAnalyzed(report.getTotalPages())
                        .trendDirection(TrendDirection.STABLE)
                        .recommendations(generateTrendRecommendations(report))
                        .build());
    }

    // === Private methods ===

    private CoverageReport buildCoverageReport(
            List<KnowledgePage> pages,
            List<KnowledgeTestRelation> relations,
            UUID collectionId
    ) {
        // Группируем связи по страницам
        Map<UUID, List<KnowledgeTestRelation>> relationsByPage = relations.stream()
                .collect(Collectors.groupingBy(KnowledgeTestRelation::getKnowledgePageId));

        // Вычисляем метрики для каждой страницы
        List<PageCoverageMetrics> pageMetrics = pages.stream()
                .map(page -> {
                    List<KnowledgeTestRelation> pageRelations = relationsByPage.getOrDefault(
                            page.getId(), List.of()
                    );

                    return PageCoverageMetrics.builder()
                            .pageId(page.getId())
                            .pageTitle(page.getTitle())
                            .totalTestCases(pageRelations.size())
                            .manualTestCases((int) pageRelations.stream()
                                    .filter(r -> !Boolean.TRUE.equals(r.getCreatedByAi()))
                                    .count())
                            .aiGeneratedTestCases((int) pageRelations.stream()
                                    .filter(r -> Boolean.TRUE.equals(r.getCreatedByAi()))
                                    .count())
                            .coverageScore(calculateCoverageScore(pageRelations.size(), page))
                            .coverageLevel(determineCoverageLevel(
                                    calculateCoverageScore(pageRelations.size(), page)))
                            .lastModified(page.getUpdatedAt())
                            .build();
                })
                .toList();

        // Общая статистика
        int totalPages = pages.size();
        int coveredPages = (int) pageMetrics.stream()
                .filter(m -> m.getTotalTestCases() > 0)
                .count();
        int uncoveredPages = totalPages - coveredPages;

        double overallCoverage = totalPages > 0 
                ? (double) coveredPages / totalPages 
                : 0.0;

        double avgTestsPerPage = totalPages > 0
                ? (double) relations.size() / totalPages
                : 0.0;

        // Топ непокрытых
        List<PageCoverageMetrics> topUncovered = pageMetrics.stream()
                .filter(m -> m.getTotalTestCases() == 0)
                .limit(10)
                .toList();

        // Топ с низким покрытием
        List<PageCoverageMetrics> topLowCoverage = pageMetrics.stream()
                .filter(m -> m.getTotalTestCases() > 0 && m.getCoverageScore() < 0.5)
                .sorted(Comparator.comparing(PageCoverageMetrics::getCoverageScore))
                .limit(10)
                .toList();

        return CoverageReport.builder()
                .collectionId(collectionId)
                .totalPages(totalPages)
                .coveredPages(coveredPages)
                .uncoveredPages(uncoveredPages)
                .overallCoverage(overallCoverage)
                .totalTestRelations(relations.size())
                .averageTestsPerPage(avgTestsPerPage)
                .pageMetrics(pageMetrics)
                .topUncoveredPages(topUncovered)
                .topLowCoveragePages(topLowCoverage)
                .analyzedAt(OffsetDateTime.now())
                .build();
    }

    private double calculateCoverageScore(int testCount, KnowledgePage page) {
        // Базовый скоринг на основе количества тестов
        // В реальности можно учитывать: размер документа, сложность, критичность

        double baseScore = Math.min(1.0, testCount / 5.0); // 5 тестов = 100%

        // Бонус для критичных документов
        // Можно добавить анализ содержимого для определения критичности

        return baseScore;
    }

    private CoverageLevel determineCoverageLevel(double coverageScore) {
        if (coverageScore >= 0.8) {
            return CoverageLevel.HIGH;
        } else if (coverageScore >= 0.5) {
            return CoverageLevel.MEDIUM;
        } else if (coverageScore > 0) {
            return CoverageLevel.LOW;
        }
        return CoverageLevel.NONE;
    }

    private int determineGapPriority(KnowledgePage page) {
        // Приоритет на основе размера документа (косвенный показатель важности)
        int contentLength = page.getContent() != null ? page.getContent().length() : 0;

        if (contentLength > 5000) {
            return 3; // Высокий приоритет
        } else if (contentLength > 2000) {
            return 2; // Средний приоритет
        }
        return 1; // Низкий приоритет
    }

    private double calculateRiskScore(KnowledgePage page, int testCount) {
        double risk = 0.0;

        // Фактор отсутствия тестов
        if (testCount == 0) {
            risk += 0.5;
        } else if (testCount < 3) {
            risk += 0.3;
        }

        // Фактор размера документа
        int contentLength = page.getContent() != null ? page.getContent().length() : 0;
        if (contentLength > 5000) {
            risk += 0.3;
        } else if (contentLength > 2000) {
            risk += 0.2;
        }

        // Фактор давности обновления
        if (page.getUpdatedAt() != null) {
            long daysSinceUpdate = java.time.Duration.between(
                    page.getUpdatedAt().toInstant(),
                    OffsetDateTime.now().toInstant()
            ).toDays();

            if (daysSinceUpdate > 90) {
                risk += 0.2;
            } else if (daysSinceUpdate > 30) {
                risk += 0.1;
            }
        }

        return Math.min(1.0, risk);
    }

    private int calculatePriority(double riskScore) {
        if (riskScore >= 0.7) {
            return 3; // Критический
        } else if (riskScore >= 0.4) {
            return 2; // Высокий
        } else if (riskScore >= 0.2) {
            return 1; // Средний
        }
        return 0; // Низкий
    }

    private List<String> identifyRiskFactors(KnowledgePage page, int testCount) {
        List<String> factors = new ArrayList<>();

        if (testCount == 0) {
            factors.add("Отсутствуют тесты");
        } else if (testCount < 3) {
            factors.add("Недостаточное количество тестов");
        }

        int contentLength = page.getContent() != null ? page.getContent().length() : 0;
        if (contentLength > 5000) {
            factors.add("Большой объём документации");
        }

        if (page.getUpdatedAt() != null) {
            long daysSinceUpdate = java.time.Duration.between(
                    page.getUpdatedAt().toInstant(),
                    OffsetDateTime.now().toInstant()
            ).toDays();

            if (daysSinceUpdate > 90) {
                factors.add("Документ не обновлялся более 90 дней");
            }
        }

        return factors;
    }

    private String generateRecommendation(double riskScore, int testCount) {
        if (testCount == 0) {
            return "Требуется генерация тест-кейсов из документа";
        } else if (testCount < 3) {
            return "Рекомендуется добавить дополнительные тест-кейсы";
        } else if (riskScore > 0.3) {
            return "Рекомендуется ревью существующих тестов";
        }
        return "Покрытие достаточное, регулярный ревью рекомендуется";
    }

    private List<String> generateTrendRecommendations(CoverageReport report) {
        List<String> recommendations = new ArrayList<>();

        if (report.getOverallCoverage() < 0.5) {
            recommendations.add("Увеличить покрытие тестами минимум до 50%");
        }

        if (!report.getTopUncoveredPages().isEmpty()) {
            recommendations.add(String.format(
                    "Приоритизировать генерацию тестов для %d непокрытых документов",
                    report.getTopUncoveredPages().size()
            ));
        }

        if (report.getAverageTestsPerPage() < 2) {
            recommendations.add("Увеличить среднее количество тестов на документ");
        }

        return recommendations;
    }

    // === DTO classes ===

    @lombok.Builder
    @lombok.Data
    public static class CoverageReport {
        private UUID collectionId;
        private int totalPages;
        private int coveredPages;
        private int uncoveredPages;
        private double overallCoverage;
        private int totalTestRelations;
        private double averageTestsPerPage;
        private List<PageCoverageMetrics> pageMetrics;
        private List<PageCoverageMetrics> topUncoveredPages;
        private List<PageCoverageMetrics> topLowCoveragePages;
        private OffsetDateTime analyzedAt;
    }

    @lombok.Builder
    @lombok.Data
    public static class PageCoverageMetrics {
        private UUID pageId;
        private String pageTitle;
        private int totalTestCases;
        private int manualTestCases;
        private int aiGeneratedTestCases;
        private double averageConfidence;
        private double coverageScore;
        private CoverageLevel coverageLevel;
        private OffsetDateTime lastModified;
        private OffsetDateTime analyzedAt;
    }

    @lombok.Builder
    @lombok.Data
    public static class CoverageGap {
        private UUID pageId;
        private String pageTitle;
        private UUID collectionId;
        private GapType gapType;
        private int priority;
        private String reason;
        private String suggestedAction;
        private Double currentCoverage;
    }

    @lombok.Builder
    @lombok.Data
    public static class PrioritizedPage {
        private UUID pageId;
        private String pageTitle;
        private UUID collectionId;
        private int currentTestCount;
        private double riskScore;
        private int priority;
        private List<String> riskFactors;
        private String recommendation;
    }

    @lombok.Builder
    @lombok.Data
    public static class CoverageTrends {
        private double currentCoverage;
        private int pagesAnalyzed;
        private TrendDirection trendDirection;
        private List<String> recommendations;
    }

    public enum CoverageLevel {
        NONE, LOW, MEDIUM, HIGH
    }

    public enum GapType {
        NO_COVERAGE, LOW_COVERAGE, OUTDATED_TESTS
    }

    public enum TrendDirection {
        IMPROVING, DECLINING, STABLE
    }
}