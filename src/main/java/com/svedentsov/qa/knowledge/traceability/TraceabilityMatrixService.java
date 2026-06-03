package com.svedentsov.qa.knowledge.traceability;

import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.traceability.dto.TraceabilityMatrixDto;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Сервис для построения матрицы прослеживаемости между документами и тест-кейсами
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TraceabilityMatrixService {

    private final KnowledgeTestRelationRepository relationRepository;
    private final KnowledgePageRepository knowledgePageRepository;
    private final TestCaseRepository testCaseRepository;

    /**
     * Построить полную матрицу прослеживаемости
     */
    public Mono<TraceabilityMatrixDto> buildMatrix() {
        return Mono.zip(
                knowledgePageRepository.findTraceabilityCandidatePages().collectList(),
                testCaseRepository.findAll().collectList(),
                relationRepository.findAll().collectList()
        ).map(tuple -> {
            List<KnowledgePage> pages = tuple.getT1();
            List<TestCase> testCases = tuple.getT2();
            List<KnowledgeTestRelation> relations = tuple.getT3();

            return buildMatrixDto(pages, testCases, relations);
        });
    }

    /**
     * Построить матрицу для конкретного проекта
     */
    public Mono<TraceabilityMatrixDto> buildMatrixForProject(UUID projectId) {
        return Mono.zip(
                knowledgePageRepository.findTraceabilityCandidatePages().collectList(),
                testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId).collectList(),
                relationRepository.findAll().collectList()
        ).map(tuple -> {
            List<KnowledgePage> pages = tuple.getT1();
            List<TestCase> testCases = tuple.getT2();
            List<KnowledgeTestRelation> relations = tuple.getT3();

            // Фильтруем связи только для тест-кейсов проекта
            Set<UUID> testCaseIds = testCases.stream()
                    .map(TestCase::getId)
                    .collect(Collectors.toSet());

            List<KnowledgeTestRelation> filteredRelations = relations.stream()
                    .filter(r -> testCaseIds.contains(r.getTestCaseId()))
                    .collect(Collectors.toList());

            // Фильтруем страницы, которые имеют связи с тестами проекта
            Set<UUID> pageIdsWithRelations = filteredRelations.stream()
                    .map(KnowledgeTestRelation::getKnowledgePageId)
                    .collect(Collectors.toSet());

            List<KnowledgePage> relevantPages = pages.stream()
                    .filter(p -> pageIdsWithRelations.contains(p.getId()))
                    .collect(Collectors.toList());

            return buildMatrixDto(relevantPages, testCases, filteredRelations);
        });
    }

    private TraceabilityMatrixDto buildMatrixDto(
            List<KnowledgePage> pages,
            List<TestCase> testCases,
            List<KnowledgeTestRelation> relations
    ) {
        // Строим строки для документов
        List<TraceabilityMatrixDto.KnowledgePageRow> pageRows = pages.stream()
                .map(page -> {
                    int linkedCount = (int) relations.stream()
                            .filter(r -> r.getKnowledgePageId().equals(page.getId()))
                            .map(KnowledgeTestRelation::getTestCaseId)
                            .distinct()
                            .count();

                    double coverage = testCases.isEmpty() ? 0 :
                            (double) linkedCount / testCases.size() * 100;

                    return TraceabilityMatrixDto.KnowledgePageRow.builder()
                            .id(page.getId())
                            .title(page.getTitle())
                            .requirementType(page.getRequirementType())
                            .requirementPriority(page.getRequirementPriority())
                            .classificationConfidence(page.getClassificationConfidence())
                            .linkedTestCasesCount(linkedCount)
                            .coveragePercentage(Math.round(coverage * 100.0) / 100.0)
                            .lastModified(toLocalDateTime(page.getUpdatedAt()))
                            .build();
                })
                .collect(Collectors.toList());

        // Строим столбцы для тест-кейсов
        List<TraceabilityMatrixDto.TestCaseColumn> testCaseColumns = testCases.stream()
                .map(tc -> TraceabilityMatrixDto.TestCaseColumn.builder()
                        .id(tc.getId())
                        .title(tc.getTitle())
                        .status(tc.getStatus() != null ? tc.getStatus().name() : "DRAFT")
                        .priority(tc.getPriority() != null ? tc.getPriority().name() : "MEDIUM")
                        .projectId(tc.getProjectId() != null ? tc.getProjectId().toString() : null)
                        .lastModified(toLocalDateTime(tc.getUpdatedAt()))
                        .build())
                .collect(Collectors.toList());

        // Строим матрицу связей
        Map<UUID, Map<UUID, TraceabilityMatrixDto.LinkInfo>> linksMatrix = new HashMap<>();

        for (KnowledgeTestRelation relation : relations) {
            UUID pageId = relation.getKnowledgePageId();
            UUID testCaseId = relation.getTestCaseId();

            linksMatrix.computeIfAbsent(pageId, k -> new HashMap<>())
                    .put(testCaseId, TraceabilityMatrixDto.LinkInfo.builder()
                            .relationId(relation.getId())
                            .relationType(relation.getRelationType())
                            .confidenceScore(relation.getConfidenceScore())
                            .createdByAi(relation.getCreatedByAi())
                            .createdAt(relation.getCreatedAt())
                            .build());
        }

        // Вычисляем статистику
        int totalPages = pages.size();
        int totalTestCases = testCases.size();
        int totalLinks = relations.size();

        double avgCoverage = pageRows.isEmpty() ? 0 :
                pageRows.stream()
                        .mapToDouble(TraceabilityMatrixDto.KnowledgePageRow::getCoveragePercentage)
                        .average()
                        .orElse(0);

        int pagesWithoutTests = (int) pageRows.stream()
                .filter(p -> p.getLinkedTestCasesCount() == 0)
                .count();

        // Тесты без связей
        Set<UUID> testCasesWithLinks = relations.stream()
                .map(KnowledgeTestRelation::getTestCaseId)
                .collect(Collectors.toSet());

        int orphanTests = (int) testCases.stream()
                .filter(tc -> !testCasesWithLinks.contains(tc.getId()))
                .count();

        TraceabilityMatrixDto.MatrixStatistics statistics = TraceabilityMatrixDto.MatrixStatistics.builder()
                .totalKnowledgePages(totalPages)
                .totalTestCases(totalTestCases)
                .totalLinks(totalLinks)
                .averageCoverage(Math.round(avgCoverage * 100.0) / 100.0)
                .pagesWithoutTests(pagesWithoutTests)
                .orphanTests(orphanTests)
                .build();

        return TraceabilityMatrixDto.builder()
                .knowledgePages(pageRows)
                .testCases(testCaseColumns)
                .links(linksMatrix)
                .statistics(statistics)
                .build();
    }

    /**
     * Конвертировать OffsetDateTime в LocalDateTime
     */
    private LocalDateTime toLocalDateTime(OffsetDateTime offsetDateTime) {
        return offsetDateTime != null ? offsetDateTime.toLocalDateTime() : null;
    }
}
