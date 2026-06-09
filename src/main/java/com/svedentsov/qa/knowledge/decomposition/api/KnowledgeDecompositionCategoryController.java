package com.svedentsov.qa.knowledge.decomposition.api;

import com.svedentsov.qa.knowledge.decomposition.dto.CreateKnowledgeDecompositionCategoryRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionCategoryDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionCategoryMetadataDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionCategorySimulationRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionCategorySimulationResponse;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionCategorySuggestionResponse;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionCategoryValidationResult;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionCategoryVersionHistoryDto;
import com.svedentsov.qa.knowledge.decomposition.dto.ReorderKnowledgeDecompositionCategoriesRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.RollbackKnowledgeDecompositionCategoryRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.SuggestKnowledgeDecompositionCategoryRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.UpdateKnowledgeDecompositionCategoryEnabledRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.UpdateKnowledgeDecompositionCategoryRequest;
import com.svedentsov.qa.knowledge.decomposition.service.KnowledgeDecompositionCategoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/knowledge/decomposition-categories")
@RequiredArgsConstructor
@Tag(name = "Категории декомпозиции знаний", description = "Настраиваемые категории для агентов декомпозиции знаний")
public class KnowledgeDecompositionCategoryController {

    private final KnowledgeDecompositionCategoryService service;

    @GetMapping
    @Operation(summary = "Получить список категорий декомпозиции")
    public Flux<KnowledgeDecompositionCategoryDto> listCategories(
            @RequestParam(required = false) UUID spaceId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(defaultValue = "true") boolean includeDisabled) {

        return service.listCategories(spaceId, projectId, includeDisabled);
    }

    @GetMapping("/metadata")
    @Operation(summary = "Получить справочник допустимых значений для категорий декомпозиции")
    public KnowledgeDecompositionCategoryMetadataDto metadata() {
        return service.metadata();
    }

    @PostMapping("/suggest")
    @Operation(summary = "Предложить новую или улучшенную категорию по реальному тексту")
    public Mono<KnowledgeDecompositionCategorySuggestionResponse> suggest(
            @RequestBody SuggestKnowledgeDecompositionCategoryRequest request) {

        return service.suggest(request);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Получить категорию декомпозиции")
    public Mono<KnowledgeDecompositionCategoryDto> getCategory(@PathVariable UUID id) {
        return service.getCategory(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Создать категорию декомпозиции")
    public Mono<KnowledgeDecompositionCategoryDto> createCategory(
            @Valid @RequestBody CreateKnowledgeDecompositionCategoryRequest request) {

        return service.createCategory(request);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Обновить категорию декомпозиции")
    public Mono<KnowledgeDecompositionCategoryDto> updateCategory(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateKnowledgeDecompositionCategoryRequest request) {

        return service.updateCategory(id, request);
    }

    @PatchMapping("/{id}/enabled")
    @Operation(summary = "Включить или выключить категорию декомпозиции")
    public Mono<KnowledgeDecompositionCategoryDto> updateEnabled(
            @PathVariable UUID id,
            @RequestBody UpdateKnowledgeDecompositionCategoryEnabledRequest request) {

        return service.updateEnabled(id, request == null || Boolean.TRUE.equals(request.enabled()));
    }

    @GetMapping("/{id}/versions")
    @Operation(summary = "Получить историю snapshot-версий категории")
    public Mono<KnowledgeDecompositionCategoryVersionHistoryDto> versionHistory(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "80") int limit) {

        return service.versionHistory(id, limit);
    }

    @PostMapping("/{id}/rollback")
    @Operation(summary = "Откатить категорию к snapshot из запуска декомпозиции")
    public Mono<KnowledgeDecompositionCategoryDto> rollback(
            @PathVariable UUID id,
            @RequestBody RollbackKnowledgeDecompositionCategoryRequest request) {

        return service.rollback(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Удалить категорию декомпозиции")
    public Mono<Void> deleteCategory(@PathVariable UUID id) {
        return service.deleteCategory(id);
    }

    @PostMapping("/reorder")
    @Operation(summary = "Изменить порядок категорий декомпозиции")
    public Flux<KnowledgeDecompositionCategoryDto> reorder(
            @RequestBody ReorderKnowledgeDecompositionCategoriesRequest request) {

        return service.reorder(request);
    }

    @PostMapping("/validate")
    @Operation(summary = "Проверить данные категории декомпозиции")
    public Mono<KnowledgeDecompositionCategoryValidationResult> validate(
            @RequestBody CreateKnowledgeDecompositionCategoryRequest request) {

        return service.validateWithCatalog(request);
    }

    @PostMapping("/simulate")
    @Operation(summary = "Симулировать выбор категории для фрагмента текста")
    public Mono<KnowledgeDecompositionCategorySimulationResponse> simulate(
            @RequestBody KnowledgeDecompositionCategorySimulationRequest request) {

        return service.simulate(request);
    }
}
