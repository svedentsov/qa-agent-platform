package com.example.ragollama.tms.api.controller;

import com.example.ragollama.tms.agent.TmsDuplicateScanAgent;
import com.example.ragollama.tms.agent.skills.DuplicateActionSkill;
import com.example.ragollama.tms.agent.skills.DuplicateDetectionSkill;
import com.example.ragollama.tms.api.dto.DuplicateScanDtos;
import com.example.ragollama.tms.api.dto.DuplicateScanDtos.*;
import com.example.ragollama.tms.application.service.DuplicateScanPersistenceService;
import com.example.ragollama.tms.domain.testcase.entity.DuplicateScanSession;
import com.example.ragollama.tms.domain.testcase.entity.TestCasePair;
import com.example.ragollama.tms.domain.testcase.repository.DuplicateScanSessionRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/**
 * REST API для поиска дубликатов тест-кейсов.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/test-cases/duplicates")
@RequiredArgsConstructor
@Tag(name = "Duplicate Detection", description = "API для поиска и управления дубликатами тест-кейсов")
public class TestCaseDuplicateController {

    private final TmsDuplicateScanAgent duplicateScanAgent;
    private final DuplicateScanPersistenceService persistenceService;
    private final DuplicateDetectionSkill detectionSkill;

    /**
     * Сканировать тест-кейсы на дубликаты.
     */
    @PostMapping("/scan")
    @Operation(summary = "Сканировать тест-кейсы на дубликаты")
    public Mono<DuplicateScanResult> scanForDuplicates(@Valid @RequestBody DuplicateScanRequest request) {
        log.info("Запрос сканирования: {} тест-кейсов, threshold={}", request.testCaseIds().size(), request.similarityThreshold());
        return duplicateScanAgent.scanWithSession(
                request.testCaseIds(),
                request.projectId(),
                request.similarityThreshold(),
                request.includeActions(),
                request.autoApply()
        );
    }

    /**
     * Сканировать с потоковой передачей прогресса (SSE).
     */
    @PostMapping(value = "/scan/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Сканировать с потоковой передачей прогресса")
    public Flux<ScanProgressEvent> scanWithProgress(
            @Valid @RequestBody DuplicateScanRequest request) {

        log.info("Запрос сканирования (stream): {} тест-кейсов", request.testCaseIds().size());

        // Возвращаем поток прогресса + финальный результат
        return detectionSkill.getProgressEvents()
                .mergeWith(duplicateScanAgent.scanWithSession(
                                request.testCaseIds(),
                                request.projectId(),
                                request.similarityThreshold(),
                                request.includeActions(),
                                request.autoApply()
                        )
                        .flatMapMany(result -> {
                            // Отправляем финальное событие
                            ScanProgressEvent finalEvent = new ScanProgressEvent(
                                    result.scanId(),
                                    ScanProgressEvent.ScanStage.COMPLETED,
                                    100,
                                    result.summary(),
                                    null,
                                    result.pairs()
                            );
                            return Flux.just(finalEvent);
                        }));
    }

    /**
     * Применить действие к паре дубликатов.
     */
    @PostMapping("/apply-action")
    @Operation(summary = "Применить действие к паре дубликатов")
    public Mono<DuplicateScanDtos.ActionResult> applyAction(
            @Valid @RequestBody ApplyActionRequest request) {

        log.info("Применение действия {} к паре {} <-> {}",
                request.action(), request.primaryTestCaseId(), request.duplicateTestCaseId());

        DuplicateActionSkill.Context context = DuplicateActionSkill.Context.from(request);

        return persistenceService.getSession(request.sessionId())
                .flatMap(session -> {
                    // Выполняем действие через persistence service
                    return switch (request.action()) {
                        case MERGE -> persistenceService.mergeTestCases(
                                request.primaryTestCaseId(),
                                request.duplicateTestCaseId(),
                                request.reason()
                        ).map(tc -> new DuplicateScanDtos.ActionResult(
                                true,
                                "Тест-кейсы объединены",
                                List.of(request.primaryTestCaseId(), request.duplicateTestCaseId()),
                                request.action()
                        ));

                        case DEPRECATE -> persistenceService.deprecateTestCase(
                                request.duplicateTestCaseId(),
                                request.reason()
                        ).map(tc -> new DuplicateScanDtos.ActionResult(
                                true,
                                "Тест-кейс помечен как устаревший",
                                List.of(request.duplicateTestCaseId()),
                                request.action()
                        ));

                        case LINK_AS_RELATED -> persistenceService.linkAsRelated(
                                request.primaryTestCaseId(),
                                request.duplicateTestCaseId(),
                                session.getProjectId(),
                                request.reason()
                        ).map(pair -> new DuplicateScanDtos.ActionResult(
                                true,
                                "Создана связь между тест-кейсами",
                                List.of(request.primaryTestCaseId(), request.duplicateTestCaseId()),
                                request.action()
                        ));

                        case KEEP_BOTH -> Mono.just(new DuplicateScanDtos.ActionResult(
                                true,
                                "Оба тест-кейса оставлены без изменений",
                                List.of(request.primaryTestCaseId(), request.duplicateTestCaseId()),
                                request.action()
                        ));

                        case NEEDS_REVIEW -> Mono.just(new DuplicateScanDtos.ActionResult(
                                true,
                                "Пара помечена как требующая ручного анализа",
                                List.of(request.primaryTestCaseId(), request.duplicateTestCaseId()),
                                request.action()
                        ));
                    };
                })
                .switchIfEmpty(Mono.just(new DuplicateScanDtos.ActionResult(
                        false,
                        "Сессия не найдена",
                        List.of(),
                        request.action()
                )));
    }

    /**
     * Получить историю сканирований проекта.
     */
    @GetMapping("/history/{projectId}")
    @Operation(summary = "История сканирований проекта")
    public Flux<ScanSession> getScanHistory(
            @Parameter(description = "ID проекта") @PathVariable UUID projectId) {

        return persistenceService.getScanHistory(projectId)
                .map(this::toScanSession);
    }

    /**
     * Получить результаты сессии сканирования.
     */
    @GetMapping("/session/{sessionId}")
    @Operation(summary = "Результаты сессии сканирования")
    public Mono<ScanSession> getSessionResults(
            @Parameter(description = "ID сессии") @PathVariable UUID sessionId) {

        return persistenceService.getSession(sessionId)
                .flatMap(session -> {
                    return persistenceService.getPairsBySession(sessionId)
                            .map(this::toDuplicatePair)
                            .collectList()
                            .map(pairs -> toScanSessionWithPairs(session, pairs));
                });
    }

    /**
     * Получить статистику по проекту.
     */
    @GetMapping("/statistics/{projectId}")
    @Operation(summary = "Статистика сканирований проекта")
    public Mono<DuplicateScanSessionRepository.SessionStatistics> getProjectStatistics(
            @Parameter(description = "ID проекта") @PathVariable UUID projectId) {

        return persistenceService.getProjectStatistics(projectId);
    }

    /**
     * Получить пары дубликатов по сессии.
     */
    @GetMapping("/session/{sessionId}/pairs")
    @Operation(summary = "Пары дубликатов сессии")
    public Flux<DuplicateScanDtos.DuplicatePair> getSessionPairs(
            @Parameter(description = "ID сессии") @PathVariable UUID sessionId) {

        return persistenceService.getPairsBySession(sessionId)
                .map(this::toDuplicatePair);
    }

    // ==================== Mapping Methods ====================

    private ScanSession toScanSession(DuplicateScanSession session) {
        return new ScanSession(
                session.getId(),
                session.getProjectId(),
                session.getScanStatus(),
                session.getTotalScanned() != null ? session.getTotalScanned() : 0,
                session.getDuplicatesFound() != null ? session.getDuplicatesFound() : 0,
                session.getStartedAt(),
                session.getCompletedAt(),
                session.getSimilarityThreshold() != null ? session.getSimilarityThreshold() : 0.7,
                List.of()
        );
    }

    private ScanSession toScanSessionWithPairs(DuplicateScanSession session, List<DuplicateScanDtos.DuplicatePair> pairs) {
        return new ScanSession(
                session.getId(),
                session.getProjectId(),
                session.getScanStatus(),
                session.getTotalScanned() != null ? session.getTotalScanned() : 0,
                session.getDuplicatesFound() != null ? session.getDuplicatesFound() : 0,
                session.getStartedAt(),
                session.getCompletedAt(),
                session.getSimilarityThreshold() != null ? session.getSimilarityThreshold() : 0.7,
                pairs
        );
    }

    private DuplicateScanDtos.DuplicatePair toDuplicatePair(TestCasePair pair) {
        return new DuplicateScanDtos.DuplicatePair(
                pair.getPrimaryTestCaseId(),
                null, // title нужно загрузить отдельно
                pair.getPairedTestCaseId(),
                null,
                pair.getSimilarityScore() != null ? pair.getSimilarityScore() : 0.0,
                pair.getSimilarityCategory(),
                pair.getReason() != null ? List.of(pair.getReason().split("; ")) : List.of(),
                List.of(),
                new DuplicateScanDtos.RecommendedAction(
                        pair.getActionType(),
                        pair.getPrimaryTestCaseId(),
                        pair.getReason(),
                        pair.getSimilarityScore() != null ? pair.getSimilarityScore() : 0.0
                )
        );
    }
}
