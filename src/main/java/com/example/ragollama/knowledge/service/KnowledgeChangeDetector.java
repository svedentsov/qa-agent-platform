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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Сервис для детектирования изменений в документации и анализа влияния на тесты.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class KnowledgeChangeDetector {

    private final KnowledgePageRepository knowledgePageRepository;
    private final KnowledgeTestRelationRepository relationRepository;

    /**
     * Анализирует влияние изменений документа на связанные тесты.
     *
     * @param pageId     ID страницы
     * @param newContent новое содержимое
     * @return отчёт о влиянии изменений
     */
    public Mono<ChangeImpactReport> analyzeChangeImpact(UUID pageId, String newContent) {
        log.info("Анализ влияния изменений для документа {}", pageId);

        return knowledgePageRepository.findById(pageId)
                .flatMap(page -> {
                    String oldContent = page.getContent() != null ? page.getContent() : "";

                    // Вычисляем изменения
                    ContentChange change = detectChanges(oldContent, newContent);

                    // Получаем связанные тесты
                    return relationRepository.findByKnowledgePageId(pageId)
                            .collectList()
                            .map(relations -> {
                                // Анализируем, какие тесты могут быть затронуты
                                List<AffectedTest> affectedTests = analyzeAffectedTests(
                                        relations, change, newContent
                                );

                                return ChangeImpactReport.builder()
                                        .pageId(pageId)
                                        .pageTitle(page.getTitle())
                                        .change(change)
                                        .totalLinkedTests(relations.size())
                                        .outdatedTestsCount(affectedTests.size())
                                        .affectedTests(affectedTests)
                                        .needsReview(!affectedTests.isEmpty())
                                        .analyzedAt(OffsetDateTime.now())
                                        .build();
                            });
                })
                .defaultIfEmpty(ChangeImpactReport.empty(pageId));
    }

    /**
     * Определяет изменения между двумя версиями контента.
     *
     * @param oldContent старое содержимое
     * @param newContent новое содержимое
     * @return описание изменений
     */
    public ContentChange detectChanges(String oldContent, String newContent) {
        if (oldContent == null) oldContent = "";
        if (newContent == null) newContent = "";

        String[] oldLines = oldContent.split("\n");
        String[] newLines = newContent.split("\n");

        List<String> added = new ArrayList<>();
        List<String> removed = new ArrayList<>();
        List<String> modified = new ArrayList<>();

        // Простое сравнение по строкам
        java.util.Set<String> oldLinesSet = new java.util.HashSet<>();
        java.util.Set<String> newLinesSet = new java.util.HashSet<>();

        for (String line : oldLines) {
            oldLinesSet.add(line.trim());
        }

        for (String line : newLines) {
            newLinesSet.add(line.trim());
            if (!oldLinesSet.contains(line.trim()) && !line.trim().isEmpty()) {
                added.add(line);
            }
        }

        for (String line : oldLines) {
            if (!newLinesSet.contains(line.trim()) && !line.trim().isEmpty()) {
                removed.add(line);
            }
        }

        // Определяем тип изменения
        ChangeType changeType;
        if (added.isEmpty() && removed.isEmpty()) {
            changeType = ChangeType.NONE;
        } else if (removed.isEmpty()) {
            changeType = ChangeType.ADDITION;
        } else if (added.isEmpty()) {
            changeType = ChangeType.DELETION;
        } else {
            changeType = ChangeType.MODIFICATION;
        }

        return ContentChange.builder()
                .addedLines(added)
                .removedLines(removed)
                .modifiedLines(modified)
                .changeType(changeType)
                .addedCount(added.size())
                .removedCount(removed.size())
                .significance(calculateSignificance(added.size(), removed.size(), oldLines.length))
                .build();
    }

    /**
     * Проверяет, требует ли документ обновления тестов.
     *
     * @param pageId ID страницы
     * @return true, если есть устаревшие тесты
     */
    public Mono<Boolean> needsTestUpdate(UUID pageId) {
        return knowledgePageRepository.findById(pageId)
                .flatMap(page -> {
                    return relationRepository.findByKnowledgePageId(pageId)
                            .filter(relation -> {
                                // Тест устарел, если документ обновлён после создания связи
                                if (page.getUpdatedAt() == null || relation.getCreatedAt() == null) {
                                    return false;
                                }
                                return page.getUpdatedAt().toLocalDateTime().isAfter(relation.getCreatedAt());
                            })
                            .hasElements();
                })
                .defaultIfEmpty(false);
    }

    /**
     * Находит все документы, изменившиеся с указанной даты.
     *
     * @param since дата, с которой проверять изменения
     * @return список изменённых документов
     */
    public Flux<KnowledgePage> findChangedDocuments(OffsetDateTime since) {
        return knowledgePageRepository.findAll()
                .filter(page -> page.getUpdatedAt() != null && page.getUpdatedAt().isAfter(since));
    }

    /**
     * Анализирует, какие тесты затронуты изменениями.
     */
    private List<AffectedTest> analyzeAffectedTests(
            List<KnowledgeTestRelation> relations,
            ContentChange change,
            String newContent
    ) {
        List<AffectedTest> affected = new ArrayList<>();

        for (KnowledgeTestRelation relation : relations) {
            // Оценка влияния на основе типа изменения и типа связи
            AffectedTest.ImpactLevel impactLevel = assessImpactLevel(
                    relation.getRelationType(),
                    change.getSignificance()
            );

            if (impactLevel != AffectedTest.ImpactLevel.NONE) {
                affected.add(AffectedTest.builder()
                        .relationId(relation.getId())
                        .testCaseId(relation.getTestCaseId())
                        .impactLevel(impactLevel)
                        .reason(determineImpactReason(change, relation))
                        .suggestedAction(determineSuggestedAction(impactLevel, relation))
                        .build());
            }
        }

        return affected;
    }

    /**
     * Оценивает уровень влияния.
     */
    private AffectedTest.ImpactLevel assessImpactLevel(String relationType, ChangeSignificance significance) {
        // Критичные изменения для связей типа COVERS
        if ("COVERS".equalsIgnoreCase(relationType)) {
            if (significance == ChangeSignificance.MAJOR) {
                return AffectedTest.ImpactLevel.HIGH;
            } else if (significance == ChangeSignificance.MODERATE) {
                return AffectedTest.ImpactLevel.MEDIUM;
            }
        }

        // Валидация бизнес-правил
        if ("VALIDATES".equalsIgnoreCase(relationType)) {
            if (significance == ChangeSignificance.MAJOR || significance == ChangeSignificance.MODERATE) {
                return AffectedTest.ImpactLevel.MEDIUM;
            }
        }

        // Ссылки менее критичны
        if ("REFERENCES".equalsIgnoreCase(relationType)) {
            if (significance == ChangeSignificance.MAJOR) {
                return AffectedTest.ImpactLevel.LOW;
            }
        }

        return AffectedTest.ImpactLevel.NONE;
    }

    /**
     * Вычисляет значимость изменений.
     */
    private ChangeSignificance calculateSignificance(int added, int removed, int total) {
        int totalChanges = added + removed;
        double changeRatio = total > 0 ? (double) totalChanges / total : 0;

        if (changeRatio > 0.3 || totalChanges > 50) {
            return ChangeSignificance.MAJOR;
        } else if (changeRatio > 0.1 || totalChanges > 10) {
            return ChangeSignificance.MODERATE;
        } else if (totalChanges > 0) {
            return ChangeSignificance.MINOR;
        }
        return ChangeSignificance.NONE;
    }

    /**
     * Определяет причину влияния.
     */
    private String determineImpactReason(ContentChange change, KnowledgeTestRelation relation) {
        StringBuilder reason = new StringBuilder();

        if (!change.getRemovedLines().isEmpty()) {
            reason.append("Удалено ").append(change.getRemovedCount()).append(" строк. ");
        }
        if (!change.getAddedLines().isEmpty()) {
            reason.append("Добавлено ").append(change.getAddedCount()).append(" строк. ");
        }

        reason.append("Тип связи: ").append(relation.getRelationType());

        return reason.toString();
    }

    /**
     * Определяет рекомендуемое действие.
     */
    private String determineSuggestedAction(AffectedTest.ImpactLevel impactLevel, KnowledgeTestRelation relation) {
        return switch (impactLevel) {
            case HIGH -> "Требуется ревью и обновление тест-кейса";
            case MEDIUM -> "Рекомендуется проверка актуальности тест-кейса";
            case LOW -> "Может потребоваться минорная корректировка";
            case NONE -> "Обновление не требуется";
        };
    }

    // === Вспомогательные классы ===

    /**
     * Отчёт о влиянии изменений.
     */
    @lombok.Builder
    @lombok.Data
    public static class ChangeImpactReport {
        private UUID pageId;
        private String pageTitle;
        private ContentChange change;
        private int totalLinkedTests;
        private int outdatedTestsCount;
        private List<AffectedTest> affectedTests;
        private boolean needsReview;
        private OffsetDateTime analyzedAt;

        public static ChangeImpactReport empty(UUID pageId) {
            return ChangeImpactReport.builder()
                    .pageId(pageId)
                    .totalLinkedTests(0)
                    .outdatedTestsCount(0)
                    .affectedTests(List.of())
                    .needsReview(false)
                    .analyzedAt(OffsetDateTime.now())
                    .build();
        }
    }

    /**
     * Описание изменения контента.
     */
    @lombok.Builder
    @lombok.Data
    public static class ContentChange {
        private List<String> addedLines;
        private List<String> removedLines;
        private List<String> modifiedLines;
        private ChangeType changeType;
        private int addedCount;
        private int removedCount;
        private ChangeSignificance significance;
    }

    /**
     * Затронутый тест.
     */
    @lombok.Builder
    @lombok.Data
    public static class AffectedTest {
        private UUID relationId;
        private UUID testCaseId;
        private ImpactLevel impactLevel;
        private String reason;
        private String suggestedAction;

        public enum ImpactLevel {
            HIGH, MEDIUM, LOW, NONE
        }
    }

    /**
     * Тип изменения.
     */
    public enum ChangeType {
        NONE, ADDITION, DELETION, MODIFICATION
    }

    /**
     * Значимость изменения.
     */
    public enum ChangeSignificance {
        NONE, MINOR, MODERATE, MAJOR
    }
}