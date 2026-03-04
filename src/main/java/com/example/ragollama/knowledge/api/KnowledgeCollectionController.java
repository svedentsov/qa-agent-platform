package com.example.ragollama.knowledge.api;

import com.example.ragollama.knowledge.dto.AddItemToCollectionRequest;
import com.example.ragollama.knowledge.dto.CreateCollectionRequest;
import com.example.ragollama.knowledge.dto.KnowledgeCollectionDto;
import com.example.ragollama.knowledge.service.KnowledgeCollectionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/knowledge/collections")
@RequiredArgsConstructor
@Tag(name = "Knowledge Collections", description = "Управление коллекциями базы знаний")
public class KnowledgeCollectionController {

    private final KnowledgeCollectionService collectionService;

    @GetMapping
    @Operation(summary = "Получить все коллекции")
    public Flux<KnowledgeCollectionDto> getAllCollections() {
        return collectionService.getAllCollections();
    }

    @GetMapping("/active")
    @Operation(summary = "Получить активные коллекции")
    public Flux<KnowledgeCollectionDto> getActiveCollections() {
        return collectionService.getActiveCollections();
    }

    @GetMapping("/{id}")
    @Operation(summary = "Получить коллекцию по ID")
    public Mono<KnowledgeCollectionDto> getCollection(
            @Parameter(description = "ID коллекции") @PathVariable UUID id) {
        return collectionService.getCollection(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Создать новую коллекцию")
    public Mono<KnowledgeCollectionDto> createCollection(
            @Valid @RequestBody CreateCollectionRequest request) {
        return collectionService.createCollection(request);
    }

    @PostMapping("/quick")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Быстрое создание коллекции с автогенерированным названием")
    public Mono<KnowledgeCollectionDto> createCollectionQuick() {
        return collectionService.createCollectionWithAutoName();
    }

    @PutMapping("/{id}")
    @Operation(summary = "Обновить коллекцию")
    public Mono<KnowledgeCollectionDto> updateCollection(
            @Parameter(description = "ID коллекции") @PathVariable UUID id,
            @Valid @RequestBody CreateCollectionRequest request) {
        return collectionService.updateCollection(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Удалить коллекцию")
    public Mono<Void> deleteCollection(
            @Parameter(description = "ID коллекции") @PathVariable UUID id) {
        return collectionService.deleteCollection(id);
    }

    @PostMapping("/{id}/archive")
    @Operation(summary = "Архивировать коллекцию")
    public Mono<KnowledgeCollectionDto> archiveCollection(
            @Parameter(description = "ID коллекции") @PathVariable UUID id) {
        return collectionService.archiveCollection(id);
    }

    @PostMapping("/{id}/unarchive")
    @Operation(summary = "Разархивировать коллекцию")
    public Mono<KnowledgeCollectionDto> unarchiveCollection(
            @Parameter(description = "ID коллекции") @PathVariable UUID id) {
        return collectionService.unarchiveCollection(id);
    }

    @PostMapping("/{id}/items")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Добавить элемент в коллекцию")
    public Mono<Void> addItemToCollection(
            @Parameter(description = "ID коллекции") @PathVariable UUID id,
            @Valid @RequestBody AddItemToCollectionRequest request) {
        return collectionService.addItemToCollection(id, request);
    }

    @DeleteMapping("/{id}/items/{itemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Удалить элемент из коллекции")
    public Mono<Void> removeItemFromCollection(
            @Parameter(description = "ID коллекции") @PathVariable UUID id,
            @Parameter(description = "ID элемента") @PathVariable UUID itemId,
            @Parameter(description = "Тип элемента") @RequestParam AddItemToCollectionRequest.ItemType type) {
        return collectionService.removeItemFromCollection(id, itemId, type);
    }

    @GetMapping("/{id}/items/check")
    @Operation(summary = "Проверить, находится ли элемент в коллекции")
    public Mono<Boolean> isItemInCollection(
            @Parameter(description = "ID коллекции") @PathVariable UUID id,
            @Parameter(description = "ID элемента") @RequestParam UUID itemId,
            @Parameter(description = "Тип элемента") @RequestParam AddItemToCollectionRequest.ItemType type) {
        return collectionService.isItemInCollection(id, itemId, type);
    }

    @GetMapping("/{id}/pages")
    @Operation(summary = "Получить ID страниц в коллекции")
    public Flux<UUID> getPageIdsByCollection(
            @Parameter(description = "ID коллекции") @PathVariable UUID id) {
        return collectionService.getPageIdsByCollection(id);
    }

    @GetMapping("/{id}/files")
    @Operation(summary = "Получить ID файлов в коллекции")
    public Flux<UUID> getFileIdsByCollection(
            @Parameter(description = "ID коллекции") @PathVariable UUID id) {
        return collectionService.getFileIdsByCollection(id);
    }
}
