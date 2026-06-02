package com.svedentsov.qa.knowledge.api;

import com.svedentsov.qa.knowledge.dto.CreateSpaceRequest;
import com.svedentsov.qa.knowledge.dto.KnowledgeSpaceDto;
import com.svedentsov.qa.knowledge.service.KnowledgeSpaceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/knowledge/spaces")
@RequiredArgsConstructor
@Tag(name = "Knowledge Spaces", description = "Управление пространствами базы знаний")
public class KnowledgeSpaceController {

    private final KnowledgeSpaceService spaceService;

    @GetMapping
    @Operation(summary = "Получить все пространства")
    public Flux<KnowledgeSpaceDto> getAllSpaces() {
        return spaceService.getAllSpaces();
    }

    @GetMapping("/active")
    @Operation(summary = "Получить активные пространства")
    public Flux<KnowledgeSpaceDto> getActiveSpaces() {
        return spaceService.getActiveSpaces();
    }

    @GetMapping("/{id}")
    @Operation(summary = "Получить пространство по ID")
    public Mono<KnowledgeSpaceDto> getSpace(
            @Parameter(description = "ID пространства") @PathVariable UUID id) {
        return spaceService.getSpace(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Создать новое пространство")
    public Mono<KnowledgeSpaceDto> createSpace(
            @Valid @RequestBody CreateSpaceRequest request) {
        return spaceService.createSpace(request);
    }

    @PostMapping("/quick")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Быстрое создание пространства с автогенерированным названием")
    public Mono<KnowledgeSpaceDto> createSpaceQuick() {
        return spaceService.createSpaceWithAutoName();
    }

    @PutMapping("/{id}")
    @Operation(summary = "Обновить пространство")
    public Mono<KnowledgeSpaceDto> updateSpace(
            @Parameter(description = "ID пространства") @PathVariable UUID id,
            @Valid @RequestBody CreateSpaceRequest request) {
        return spaceService.updateSpace(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Удалить пространство")
    public Mono<Void> deleteSpace(
            @Parameter(description = "ID пространства") @PathVariable UUID id) {
        return spaceService.deleteSpace(id);
    }

    @PostMapping("/{id}/archive")
    @Operation(summary = "Архивировать пространство")
    public Mono<KnowledgeSpaceDto> archiveSpace(
            @Parameter(description = "ID пространства") @PathVariable UUID id) {
        return spaceService.archiveSpace(id);
    }

    @PostMapping("/{id}/unarchive")
    @Operation(summary = "Разархивировать пространство")
    public Mono<KnowledgeSpaceDto> unarchiveSpace(
            @Parameter(description = "ID пространства") @PathVariable UUID id) {
        return spaceService.unarchiveSpace(id);
    }

    @GetMapping("/{id}/pages")
    @Operation(summary = "Получить ID страниц в пространстве")
    public Flux<UUID> getPageIdsBySpace(
            @Parameter(description = "ID пространства") @PathVariable UUID id) {
        return spaceService.getPageIdsBySpace(id);
    }

    @GetMapping("/{id}/files")
    @Operation(summary = "Получить ID файлов в пространстве")
    public Flux<UUID> getFileIdsBySpace(
            @Parameter(description = "ID пространства") @PathVariable UUID id) {
        return spaceService.getFileIdsBySpace(id);
    }
}
