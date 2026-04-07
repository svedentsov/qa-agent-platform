package com.svedentsov.rag.prompt.application.service;

import com.svedentsov.rag.prompt.application.dto.PromptCategoryRequest;
import com.svedentsov.rag.prompt.application.dto.PromptCategoryResponse;
import com.svedentsov.rag.prompt.application.mapper.PromptCategoryMapper;
import com.svedentsov.rag.prompt.domain.entity.PromptCategory;
import com.svedentsov.rag.prompt.domain.model.SystemCategory;
import com.svedentsov.rag.prompt.domain.repository.PromptCategoryRepository;
import com.svedentsov.rag.prompt.domain.repository.UserPromptRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Сервис для управления категориями промптов.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PromptCategoryService {

    private final PromptCategoryRepository categoryRepository;
    private final UserPromptRepository promptRepository;
    private final PromptCategoryMapper mapper;

    /**
     * Инициализирует системные категории при первом запуске.
     */
    @PostConstruct
    public void initSystemCategories() {
        categoryRepository.findByIsSystemTrueOrderBySortOrderAsc()
                .collectList()
                .flatMapIterable(categories -> categories)
                .hasElements()
                .flatMapMany(hasCategories -> {
                    if (Boolean.TRUE.equals(hasCategories)) {
                        log.debug("System categories already initialized");
                        return Flux.empty();
                    }
                    log.info("Initializing system categories");
                    return Flux.just(SystemCategory.values())
                            .flatMap(sysCat -> {
                                PromptCategory category = PromptCategory.createSystem(
                                        sysCat.getDisplayName(),
                                        sysCat.getCode(),
                                        sysCat.getDescription(),
                                        sysCat.getIcon(),
                                        sysCat.getColor(),
                                        sysCat.getSortOrder()
                                );
                                return categoryRepository.save(category);
                            });
                })
                .subscribe(
                        c -> log.debug("Created system category: {}", c.getName()),
                        e -> log.error("Failed to initialize system categories", e),
                        () -> log.info("System categories initialization completed")
                );
    }

    /**
     * Получает все доступные категории для пользователя.
     */
    public Flux<PromptCategoryResponse> getAllCategories(String userId) {
        return categoryRepository.findByUserIdOrIsSystemTrueOrderBySortOrderAsc(userId)
                .flatMap(category -> 
                        promptRepository.countByUserId(userId)
                                .map(count -> mapper.toResponse(category, count))
                );
    }

    /**
     * Получает категорию по ID.
     */
    public Mono<PromptCategoryResponse> getCategoryById(UUID id, String userId) {
        return categoryRepository.findById(id)
                .filter(category -> isAccessibleByUser(category, userId))
                .map(mapper::toResponse);
    }

    /**
     * Создаёт пользовательскую категорию.
     */
    public Mono<PromptCategoryResponse> createCategory(PromptCategoryRequest request, String userId) {
        PromptCategory category = mapper.toEntity(request, userId);
        return categoryRepository.save(category)
                .map(mapper::toResponse);
    }

    /**
     * Обновляет категорию.
     */
    public Mono<PromptCategoryResponse> updateCategory(UUID id, PromptCategoryRequest request, String userId) {
        return categoryRepository.findByIdAndUserId(id, userId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Категория не найдена или недоступна")))
                .flatMap(category -> {
                    mapper.updateEntity(category, request);
                    return categoryRepository.save(category);
                })
                .map(mapper::toResponse);
    }

    /**
     * Удаляет категорию.
     */
    public Mono<Void> deleteCategory(UUID id, String userId) {
        return categoryRepository.findByIdAndUserId(id, userId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Категория не найдена или недоступна")))
                .filter(PromptCategory::canBeDeleted)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Системную категорию нельзя удалить")))
                .flatMap(category -> categoryRepository.delete(category));
    }

    /**
     * Проверяет доступность категории для пользователя.
     */
    private boolean isAccessibleByUser(PromptCategory category, String userId) {
        return Boolean.TRUE.equals(category.getIsSystem()) || userId.equals(category.getUserId());
    }
}