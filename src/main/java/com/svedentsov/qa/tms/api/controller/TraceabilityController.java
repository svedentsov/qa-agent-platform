package com.svedentsov.qa.tms.api.controller;

import com.svedentsov.qa.tms.api.dto.CreateTraceabilityLinkRequest;
import com.svedentsov.qa.tms.api.dto.TraceabilityLinkDto;
import com.svedentsov.qa.tms.application.service.TraceabilityService;
import com.svedentsov.qa.tms.domain.integration.entity.TraceabilityLink;
import com.svedentsov.qa.tms.domain.integration.entity.TraceabilityLink.EntityType;
import com.svedentsov.qa.tms.domain.integration.entity.TraceabilityLink.LinkType;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * REST API контроллер для работы с отслеживанием связей.
 */
@RestController
@RequestMapping("/api/v1/tms/traceability")
@Slf4j
@RequiredArgsConstructor
public class TraceabilityController {

    private final TraceabilityService traceabilityService;
    private final SecurityContextAccessor securityContextAccessor;

    // === Создание связей ===

    /**
     * Создать новую связь
     */
    @PostMapping("/links")
    public Mono<ResponseEntity<TraceabilityLinkDto>> createLink(
            @RequestBody CreateTraceabilityLinkRequest request) {
        return securityContextAccessor.resolveActor(request.createdBy())
                .map(actor -> TraceabilityLink.builder()
                        .sourceEntityType(request.getSourceEntityTypeEnum())
                        .sourceEntityId(request.sourceEntityId())
                        .targetEntityType(request.getTargetEntityTypeEnum())
                        .targetEntityId(request.targetEntityId())
                        .linkType(request.getLinkTypeEnum())
                        .strength(request.strength() != null ? request.strength() : 1.0f)
                        .confidence(request.confidence() != null ? request.confidence() : 1.0f)
                        .isManual(request.isManual() != null ? request.isManual() : true)
                        .createdBy(actor)
                        .validFrom(OffsetDateTime.now())
                        .build())
                .flatMap(traceabilityService::createLink)
                .map(TraceabilityLinkDto::from)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Failed to create traceability link", e);
                    return Mono.just(ResponseEntity.badRequest().build());
                });
    }

    /**
     * Создать связь между тест-кейсом и документом
     */
    @PostMapping("/links/test-case/{testCaseId}/document/{documentId}")
    public Mono<ResponseEntity<TraceabilityLinkDto>> linkTestCaseToDocument(
            @PathVariable UUID testCaseId,
            @PathVariable UUID documentId,
            @RequestParam(defaultValue = "DERIVED_FROM") String linkType,
            @RequestParam(required = false) String createdBy) {
        return securityContextAccessor.resolveActor(createdBy)
                .flatMap(actor -> traceabilityService.linkTestCaseToDocument(
                        testCaseId, documentId, LinkType.valueOf(linkType), actor))
                .map(TraceabilityLinkDto::from)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Failed to link test case to document", e);
                    return Mono.just(ResponseEntity.badRequest().build());
                });
    }

    /**
     * Создать связь между тест-кейсом и страницей базы знаний
     */
    @PostMapping("/links/test-case/{testCaseId}/knowledge-page/{knowledgePageId}")
    public Mono<ResponseEntity<TraceabilityLinkDto>> linkTestCaseToKnowledgePage(
            @PathVariable UUID testCaseId,
            @PathVariable UUID knowledgePageId,
            @RequestParam(defaultValue = "DERIVED_FROM") String linkType,
            @RequestParam(required = false) String createdBy) {
        return securityContextAccessor.resolveActor(createdBy)
                .flatMap(actor -> traceabilityService.linkTestCaseToKnowledgePage(
                        testCaseId, knowledgePageId, LinkType.valueOf(linkType), actor))
                .map(TraceabilityLinkDto::from)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Failed to link test case to knowledge page", e);
                    return Mono.just(ResponseEntity.badRequest().build());
                });
    }

    /**
     * Создать связь между тест-кейсом и загруженным файлом
     */
    @PostMapping("/links/test-case/{testCaseId}/file/{fileId}")
    public Mono<ResponseEntity<TraceabilityLinkDto>> linkTestCaseToFile(
            @PathVariable UUID testCaseId,
            @PathVariable UUID fileId,
            @RequestParam(defaultValue = "DERIVED_FROM") String linkType,
            @RequestParam(required = false) String createdBy) {
        return securityContextAccessor.resolveActor(createdBy)
                .flatMap(actor -> traceabilityService.linkTestCaseToFile(
                        testCaseId, fileId, LinkType.valueOf(linkType), actor))
                .map(TraceabilityLinkDto::from)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Failed to link test case to file", e);
                    return Mono.just(ResponseEntity.badRequest().build());
                });
    }

    // === Получение связей ===

    /**
     * Получить все исходящие связи для сущности
     */
    @GetMapping("/links/outgoing/{entityType}/{entityId}")
    public Flux<TraceabilityLinkDto> getOutgoingLinks(
            @PathVariable String entityType,
            @PathVariable UUID entityId) {
        return traceabilityService.getOutgoingLinks(EntityType.valueOf(entityType), entityId)
                .map(TraceabilityLinkDto::from);
    }

    /**
     * Получить все входящие связи для сущности
     */
    @GetMapping("/links/incoming/{entityType}/{entityId}")
    public Flux<TraceabilityLinkDto> getIncomingLinks(
            @PathVariable String entityType,
            @PathVariable UUID entityId) {
        return traceabilityService.getIncomingLinks(EntityType.valueOf(entityType), entityId)
                .map(TraceabilityLinkDto::from);
    }

    /**
     * Получить все связи для сущности
     */
    @GetMapping("/links/all/{entityType}/{entityId}")
    public Flux<TraceabilityLinkDto> getAllLinks(
            @PathVariable String entityType,
            @PathVariable UUID entityId) {
        return traceabilityService.getAllLinksForEntity(EntityType.valueOf(entityType), entityId)
                .map(TraceabilityLinkDto::from);
    }

    /**
     * Получить связи для тест-кейса с информацией о документах
     */
    @GetMapping("/links/test-case/{testCaseId}")
    public Flux<TraceabilityLinkDto> getTestCaseLinks(@PathVariable UUID testCaseId) {
        return traceabilityService.getTestCaseLinksWithDocuments(testCaseId)
                .map(tuple -> TraceabilityLinkDto.from(tuple.link(), tuple.document()));
    }

    /**
     * Получить связи для требования с информацией о документах.
     */
    @GetMapping("/links/requirement/{requirementId}")
    public Flux<TraceabilityLinkDto> getRequirementLinks(@PathVariable UUID requirementId) {
        return traceabilityService.getRequirementLinksWithDocuments(requirementId)
                .map(tuple -> TraceabilityLinkDto.from(tuple.link(), tuple.document()));
    }

    /**
     * Получить входящие связи для документа (какие тест-кейсы ссылаются)
     */
    @GetMapping("/links/document/{documentId}/incoming")
    public Flux<TraceabilityLinkDto> getDocumentIncomingLinks(@PathVariable UUID documentId) {
        return traceabilityService.getDocumentIncomingLinks(documentId)
                .map(tuple -> TraceabilityLinkDto.from(tuple.link()));
    }

    /**
     * Получить входящие TMS-связи для страницы Knowledge по публичному ID страницы.
     */
    @GetMapping("/links/knowledge-page/{knowledgePageId}")
    public Flux<TraceabilityLinkDto> getKnowledgePageLinks(@PathVariable UUID knowledgePageId) {
        return traceabilityService.getKnowledgePageIncomingLinks(knowledgePageId)
                .map(tuple -> TraceabilityLinkDto.from(tuple.link()));
    }

    /**
     * Получить связи для проекта
     */
    @GetMapping("/links/project/{projectId}")
    public Flux<TraceabilityLinkDto> getProjectLinks(@PathVariable UUID projectId) {
        return traceabilityService.getProjectLinks(projectId)
                .map(TraceabilityLinkDto::from);
    }

    // === Удаление связей ===

    /**
     * Деактивировать связь
     */
    @DeleteMapping("/links/{linkId}")
    public Mono<ResponseEntity<Void>> deactivateLink(
            @PathVariable UUID linkId,
            @RequestParam(required = false) String reason) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(actor -> traceabilityService.deactivateLink(linkId, reason, actor))
                .then(Mono.just(ResponseEntity.noContent().<Void>build()))
                .onErrorResume(e -> {
                    log.error("Failed to deactivate link", e);
                    return Mono.just(ResponseEntity.notFound().build());
                });
    }

    // === Статистика ===

    /**
     * Получить количество связей для сущности
     */
    @GetMapping("/links/count/{entityType}/{entityId}")
    public Mono<TraceabilityService.LinkCount> countLinks(
            @PathVariable String entityType,
            @PathVariable UUID entityId) {
        return traceabilityService.countLinks(EntityType.valueOf(entityType), entityId);
    }

    // === Оценка уверенности ===

    /**
     * Оценить уверенность связи с помощью AI
     */
    @PostMapping("/links/{linkId}/evaluate")
    public Mono<TraceabilityService.LinkConfidenceResult> evaluateLinkConfidence(
            @PathVariable UUID linkId) {
        return traceabilityService.evaluateLinkConfidence(linkId);
    }

    /**
     * Обновить уверенность связи
     */
    @PatchMapping("/links/{linkId}/confidence")
    public Mono<TraceabilityLinkDto> updateLinkConfidence(
            @PathVariable UUID linkId,
            @RequestParam Float confidence,
            @RequestParam(required = false) String reason) {
        if (confidence == null) {
            return reactor.core.publisher.Mono.error(new IllegalArgumentException("Confidence is required"));
        }
        return traceabilityService.updateLinkConfidence(linkId, confidence, reason != null ? reason : "Ручное обновление")
                .map(TraceabilityLinkDto::from);
    }
}
