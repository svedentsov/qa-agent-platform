package com.example.ragollama.knowledge.traceability.api;

import com.example.ragollama.knowledge.service.KnowledgeCoverageAnalyzer;
import com.example.ragollama.knowledge.traceability.AutoTraceabilityService;
import com.example.ragollama.knowledge.traceability.KnowledgeTestRelation;
import com.example.ragollama.knowledge.traceability.KnowledgeTraceabilityService;
import com.example.ragollama.knowledge.traceability.TraceabilityMatrixService;
import com.example.ragollama.knowledge.traceability.dto.TraceabilityMatrixDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * REST контроллер для управления связями между документами базы знаний и тест-кейсами
 */
@RestController
@RequestMapping("/api/v1/knowledge/traceability")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Knowledge Traceability", description = "Управление связями между документами знаний и тест-кейсами")
public class KnowledgeTraceabilityController {

    private final KnowledgeTraceabilityService traceabilityService;
    private final TraceabilityMatrixService matrixService;
    private final AutoTraceabilityService autoTraceabilityService;
    private final KnowledgeCoverageAnalyzer coverageAnalyzer;

    /**
     * Создать связь между документом знаний и тест-кейсом
     */
    @PostMapping("/relations")
    @Operation(summary = "Создать связь", description = "Создать связь между документом знаний и тест-кейсом")
    public Mono<ResponseEntity<KnowledgeTestRelation>> createRelation(
            @RequestParam UUID knowledgePageId,
            @RequestParam UUID testCaseId,
            @RequestParam(required = false, defaultValue = "covers") String relationType) {
        
        return traceabilityService.createRelation(knowledgePageId, testCaseId, relationType)
                .map(relation -> ResponseEntity.status(HttpStatus.CREATED).body(relation));
    }

    /**
     * Получить все связи для документа знаний
     */
    @GetMapping("/knowledge/{knowledgePageId}/relations")
    @Operation(summary = "Получить связи документа", description = "Получить все связи для конкретного документа знаний")
    public Flux<KnowledgeTestRelation> getRelationsForKnowledgePage(
            @Parameter(description = "ID документа знаний") @PathVariable UUID knowledgePageId) {
        return traceabilityService.getRelationsForKnowledgePage(knowledgePageId);
    }

    /**
     * Получить все связи для тест-кейса
     */
    @GetMapping("/testcase/{testCaseId}/relations")
    @Operation(summary = "Получить связи тест-кейса", description = "Получить все связи для конкретного тест-кейса")
    public Flux<KnowledgeTestRelation> getRelationsForTestCase(
            @Parameter(description = "ID тест-кейса") @PathVariable UUID testCaseId) {
        return traceabilityService.getRelationsForTestCase(testCaseId);
    }

    /**
     * Удалить связь
     */
    @DeleteMapping("/relations/{relationId}")
    @Operation(summary = "Удалить связь", description = "Удалить связь по ID")
    public Mono<ResponseEntity<Void>> deleteRelation(
            @Parameter(description = "ID связи") @PathVariable UUID relationId) {
        return traceabilityService.deleteRelation(relationId)
                .thenReturn(ResponseEntity.noContent().build());
    }

    /**
     * Удалить связь между документом и тест-кейсом
     */
    @DeleteMapping("/relations")
    @Operation(summary = "Удалить связь между сущностями", description = "Удалить связь между документом знаний и тест-кейсом")
    public Mono<ResponseEntity<Void>> deleteRelationBetween(
            @RequestParam UUID knowledgePageId,
            @RequestParam UUID testCaseId) {
        return traceabilityService.deleteRelationBetween(knowledgePageId, testCaseId)
                .thenReturn(ResponseEntity.noContent().build());
    }

    /**
     * Получить количество тест-кейсов для документа
     */
    @GetMapping("/knowledge/{knowledgePageId}/testcase-count")
    @Operation(summary = "Получить количество тест-кейсов", description = "Получить количество связанных тест-кейсов для документа")
    public Mono<ResponseEntity<Long>> getTestCaseCount(
            @Parameter(description = "ID документа знаний") @PathVariable UUID knowledgePageId) {
        return traceabilityService.getTestCaseCountForKnowledgePage(knowledgePageId)
                .map(count -> ResponseEntity.ok(count));
    }

    /**
     * Связать тест-кейс с документом (после генерации)
     */
    @PostMapping("/link")
    @Operation(summary = "Связать тест-кейс", description = "Создать связь покрытия между документом и тест-кейсом")
    public Mono<ResponseEntity<KnowledgeTestRelation>> linkTestCase(
            @RequestParam UUID knowledgePageId,
            @RequestParam UUID testCaseId) {
        return traceabilityService.linkTestCaseToKnowledgePage(knowledgePageId, testCaseId)
                .map(relation -> ResponseEntity.status(HttpStatus.CREATED).body(relation));
    }

    /**
     * Обновить связь
     */
    @PatchMapping("/relations/{relationId}")
    @Operation(summary = "Обновить связь", description = "Обновить параметры связи")
    public Mono<ResponseEntity<KnowledgeTestRelation>> updateRelation(
            @Parameter(description = "ID связи") @PathVariable UUID relationId,
            @RequestParam(required = false) String relationType,
            @RequestParam(required = false) Float confidenceScore) {
        return traceabilityService.updateRelation(relationId, relationType, confidenceScore)
                .map(relation -> ResponseEntity.ok(relation));
    }

    /**
     * Получить связанные тест-кейсы с полной информацией
     */
    @GetMapping("/knowledge/{knowledgePageId}/testcases")
    @Operation(summary = "Получить связанные тест-кейсы", description = "Получить полную информацию о связанных тест-кейсах")
    public Flux<KnowledgeTestRelation> getLinkedTestCases(
            @Parameter(description = "ID документа знаний") @PathVariable UUID knowledgePageId) {
        return traceabilityService.getRelationsForKnowledgePage(knowledgePageId);
    }

    // === Матрица прослеживаемости ===

    /**
     * Получить полную матрицу прослеживаемости
     */
    @GetMapping("/matrix")
    @Operation(summary = "Получить матрицу прослеживаемости", description = "Получить полную матрицу связей между документами и тест-кейсами")
    public Mono<TraceabilityMatrixDto> getTraceabilityMatrix() {
        return matrixService.buildMatrix();
    }

    /**
     * Получить матрицу прослеживаемости для проекта
     */
    @GetMapping("/matrix/project/{projectId}")
    @Operation(summary = "Получить матрицу для проекта", description = "Получить матрицу связей для конкретного проекта")
    public Mono<TraceabilityMatrixDto> getTraceabilityMatrixForProject(
            @Parameter(description = "ID проекта") @PathVariable UUID projectId) {
        return matrixService.buildMatrixForProject(projectId);
    }

    // === Автоматическое связывание (AI) ===

    /**
     * Автоматически связать документ с тест-кейсами
     */
    @PostMapping("/auto-link/knowledge/{knowledgePageId}")
    @Operation(summary = "Автоматическое связывание документа", 
               description = "AI анализирует документ и автоматически создаёт связи с релевантными тест-кейсами")
    public Flux<KnowledgeTestRelation> autoLinkKnowledgePage(
            @Parameter(description = "ID документа знаний") @PathVariable UUID knowledgePageId,
            @RequestParam(required = false) UUID projectId) {
        return autoTraceabilityService.autoLinkKnowledgePageToTestCases(knowledgePageId, projectId);
    }

    /**
     * Массовое автоматическое связывание всех непокрытых документов
     */
    @PostMapping("/auto-link/all")
    @Operation(summary = "Массовое автоматическое связывание", 
               description = "AI анализирует все непокрытые документы и создаёт связи с тест-кейсами")
    public Mono<ResponseEntity<Integer>> autoLinkAllUncoveredPages(
            @RequestParam(required = false) UUID projectId) {
        return autoTraceabilityService.autoLinkAllUncoveredPages(projectId)
                .map(count -> ResponseEntity.ok(count));
    }

    // === Анализ покрытия ===

    /**
     * Получить статистику покрытия документа
     */
    @GetMapping("/knowledge/{knowledgePageId}/coverage-stats")
    @Operation(summary = "Статистика покрытия документа", 
               description = "Получить метрики покрытия документа тест-кейсами")
    public Mono<KnowledgeCoverageAnalyzer.PageCoverageMetrics> getCoverageStats(
            @Parameter(description = "ID документа знаний") @PathVariable UUID knowledgePageId) {
        return coverageAnalyzer.calculatePageCoverage(knowledgePageId);
    }

    /**
     * Получить общий отчёт о покрытии
     */
    @GetMapping("/coverage/report")
    @Operation(summary = "Общий отчёт о покрытии", 
               description = "Получить полный отчёт о покрытии всех документов тестами")
    public Mono<KnowledgeCoverageAnalyzer.CoverageReport> getCoverageReport() {
        return coverageAnalyzer.calculateOverallCoverage();
    }

    /**
     * Получить отчёт о покрытии для коллекции
     */
    @GetMapping("/coverage/collection/{collectionId}")
    @Operation(summary = "Отчёт о покрытии коллекции", 
               description = "Получить отчёт о покрытии документов в коллекции")
    public Mono<KnowledgeCoverageAnalyzer.CoverageReport> getCollectionCoverageReport(
            @Parameter(description = "ID коллекции") @PathVariable UUID collectionId) {
        return coverageAnalyzer.calculateCollectionCoverage(collectionId);
    }

    /**
     * Найти непокрытые документы
     */
    @GetMapping("/coverage/gaps")
    @Operation(summary = "Непокрытые документы", 
               description = "Найти документы без тестового покрытия")
    public Flux<KnowledgeCoverageAnalyzer.CoverageGap> findCoverageGaps() {
        return coverageAnalyzer.findCoverageGaps();
    }

    /**
     * Приоритизация документов по рискам
     */
    @GetMapping("/coverage/priorities")
    @Operation(summary = "Приоритизация по рискам", 
               description = "Получить приоритизированный список документов для генерации тестов")
    public Mono<java.util.List<KnowledgeCoverageAnalyzer.PrioritizedPage>> prioritizeByRisk() {
        return coverageAnalyzer.prioritizeByRisk();
    }
}
