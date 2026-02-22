package com.example.ragollama.integrations.api;

import com.example.ragollama.integrations.api.dto.IntegrationDto;
import com.example.ragollama.integrations.service.IntegrationCollectionService;
import com.example.ragollama.knowledge.domain.KnowledgeCollection;
import com.example.ragollama.knowledge.domain.KnowledgeIntegrationCollection;
import com.example.ragollama.knowledge.domain.KnowledgePage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Контроллер для управления связями интеграций с коллекциями базы знаний.
 */
@RestController
@RequestMapping("/api/v1/integrations-collections")
@RequiredArgsConstructor
@Tag(name = "Integration Collections", description = "Управление связями интеграций с коллекциями базы знаний")
public class IntegrationCollectionController {

    private final IntegrationCollectionService integrationCollectionService;

    /**
     * Привязать интеграцию к коллекции.
     */
    @PostMapping("/{integrationId}/link/{collectionId}")
    @Operation(summary = "Привязать интеграцию к коллекции",
            description = "При синхронизации данные из интеграции будут автоматически попадать в эту коллекцию")
    public Mono<ResponseEntity<IntegrationDto>> linkIntegrationToCollection(
            @Parameter(description = "ID интеграции") @PathVariable UUID integrationId,
            @Parameter(description = "ID коллекции") @PathVariable UUID collectionId) {
        return integrationCollectionService.linkIntegrationToCollection(integrationId, collectionId)
                .map(config -> ResponseEntity.ok(toDto(config)));
    }

    /**
     * Отвязать интеграцию от коллекции.
     */
    @PostMapping("/{integrationId}/unlink")
    @Operation(summary = "Отвязать интеграцию от коллекции")
    public Mono<ResponseEntity<IntegrationDto>> unlinkIntegrationFromCollection(
            @Parameter(description = "ID интеграции") @PathVariable UUID integrationId) {
        return integrationCollectionService.unlinkIntegrationFromCollection(integrationId)
                .map(config -> ResponseEntity.ok(toDto(config)));
    }

    /**
     * Получить целевую коллекцию для интеграции.
     */
    @GetMapping("/{integrationId}/target-collection")
    @Operation(summary = "Получить целевую коллекцию интеграции")
    public Mono<ResponseEntity<KnowledgeCollection>> getTargetCollection(
            @Parameter(description = "ID интеграции") @PathVariable UUID integrationId) {
        return integrationCollectionService.getTargetCollection(integrationId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    /**
     * Получить все интеграции, привязанные к коллекции.
     */
    @GetMapping("/by-collection/{collectionId}")
    @Operation(summary = "Получить интеграции по коллекции")
    public Flux<IntegrationDto> getIntegrationsByCollection(
            @Parameter(description = "ID коллекции") @PathVariable UUID collectionId) {
        return integrationCollectionService.getIntegrationsByCollection(collectionId)
                .map(this::toDto);
    }

    /**
     * Получить все интеграционные источники для коллекции.
     */
    @GetMapping("/by-collection/{collectionId}/sources")
    @Operation(summary = "Получить интеграционные источники коллекции")
    public Flux<KnowledgeIntegrationCollection> getIntegrationSourcesByCollection(
            @Parameter(description = "ID коллекции") @PathVariable UUID collectionId) {
        return integrationCollectionService.getIntegrationSourcesByCollection(collectionId);
    }

    /**
     * Получить статистику по интеграции в коллекции.
     */
    @GetMapping("/by-collection/{collectionId}/stats")
    @Operation(summary = "Получить статистику интеграции в коллекции")
    public Mono<ResponseEntity<IntegrationCollectionService.IntegrationStats>> getIntegrationStats(
            @Parameter(description = "ID коллекции") @PathVariable UUID collectionId) {
        return integrationCollectionService.getIntegrationStats(collectionId)
                .map(ResponseEntity::ok);
    }

    /**
     * Получить локальную страницу для внешней сущности.
     */
    @GetMapping("/{integrationId}/entity/{entityType}/{entityId}/local-page")
    @Operation(summary = "Получить локальную страницу для внешней сущности")
    public Mono<ResponseEntity<KnowledgePage>> getLocalPageForEntity(
            @Parameter(description = "ID интеграции") @PathVariable UUID integrationId,
            @Parameter(description = "Тип сущности (PAGE, ISSUE, etc.)") @PathVariable String entityType,
            @Parameter(description = "ID сущности во внешней системе") @PathVariable String entityId) {
        return integrationCollectionService.getLocalPageForEntity(integrationId, entityType, entityId)
                .map(page -> ResponseEntity.ok(page))
                .switchIfEmpty(Mono.just(ResponseEntity.notFound().build()));
    }

    /**
     * Проверить, изменился ли контент сущности.
     */
    @GetMapping("/{integrationId}/entity/{entityType}/{entityId}/has-changed")
    @Operation(summary = "Проверить изменение контента сущности")
    public Mono<ResponseEntity<Boolean>> hasContentChanged(
            @Parameter(description = "ID интеграции") @PathVariable UUID integrationId,
            @Parameter(description = "Тип сущности") @PathVariable String entityType,
            @Parameter(description = "ID сущности") @PathVariable String entityId,
            @Parameter(description = "Новый хеш контента") @RequestParam String newHash) {
        return integrationCollectionService.hasContentChanged(integrationId, entityType, entityId, newHash)
                .map(ResponseEntity::ok);
    }

    private IntegrationDto toDto(com.example.ragollama.integrations.domain.IntegrationConfig entity) {
        return new IntegrationDto(
                entity.getId(),
                entity.getName(),
                entity.getType().name(),
                entity.getBaseUrl(),
                entity.getDescription(),
                entity.getAuthMethod().name(),
                entity.getUsername(),
                entity.getEncryptedToken() != null ? "********" : "",
                entity.getSyncFrequency(),
                entity.getMaxArtifacts(),
                entity.getSyncStartDate(),
                entity.getCustomParams() != null ? entity.getCustomParams().asString() : "{}",
                entity.getAccessRoles(),
                entity.isActive(),
                entity.getTargetCollectionId()
        );
    }
}
