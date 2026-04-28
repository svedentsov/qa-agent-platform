package com.svedentsov.qa.prompt.application.service;

import com.svedentsov.qa.prompt.application.dto.UserPromptCreateRequest;
import com.svedentsov.qa.prompt.application.dto.UserPromptResponse;
import com.svedentsov.qa.prompt.application.dto.UserPromptUpdateRequest;
import com.svedentsov.qa.prompt.application.mapper.UserPromptMapper;
import com.svedentsov.qa.prompt.domain.entity.UserPrompt;
import com.svedentsov.qa.prompt.domain.model.PromptVariable;
import com.svedentsov.qa.prompt.domain.repository.PromptCategoryRepository;
import com.svedentsov.qa.prompt.domain.repository.UserPromptRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Сервис для управления пользовательскими промптами.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserPromptService {

    private final UserPromptRepository promptRepository;
    private final PromptCategoryRepository categoryRepository;
    private final UserPromptMapper mapper;

    private static final Pattern VARIABLE_PATTERN = Pattern.compile("\\{\\{([^}]+)}}");

    /**
     * Получает все промпты пользователя.
     */
    public Flux<UserPromptResponse> getAllPrompts(String userId) {
        return promptRepository.findVisibleByUserIdOrderByUpdatedAtDesc(userId)
                .flatMap(this::enrichWithCategory);
    }

    /**
     * Получает промпты по категории.
     */
    public Flux<UserPromptResponse> getPromptsByCategory(String userId, UUID categoryId) {
        return promptRepository.findVisibleByUserIdAndCategoryIdOrderByUpdatedAtDesc(userId, categoryId)
                .flatMap(this::enrichWithCategory);
    }

    /**
     * Получает промпт по ID.
     */
    public Mono<UserPromptResponse> getPromptById(UUID id, String userId) {
        return promptRepository.findReadableByIdAndUserId(id, userId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Промпт не найден")))
                .flatMap(this::enrichWithCategory);
    }

    /**
     * Получает промпт по имени.
     */
    public Mono<UserPromptResponse> getPromptByName(String name, String userId) {
        return promptRepository.findReadableByUserIdAndName(userId, name)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Промпт не найден: " + name)))
                .flatMap(this::enrichWithCategory);
    }

    /**
     * Создаёт новый промпт.
     */
    public Mono<UserPromptResponse> createPrompt(UserPromptCreateRequest request, String userId) {
        return validateCategory(request.categoryId(), userId)
                .then(Mono.defer(() -> {
                    UserPrompt prompt = mapper.toEntity(request, userId);
                    if (request.variables() == null || request.variables().isEmpty()) {
                        prompt.setVariablesJson(mapper.toJson(extractPromptVariables(request.content())));
                    }
                    return promptRepository.save(prompt);
                }))
                .flatMap(this::enrichWithCategory);
    }

    /**
     * Обновляет промпт.
     */
    public Mono<UserPromptResponse> updatePrompt(UUID id, UserPromptUpdateRequest request, String userId) {
        return promptRepository.findByIdAndUserId(id, userId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Промпт не найден")))
                .flatMap(prompt -> validateCategoryForUpdate(request, userId)
                        .then(Mono.defer(() -> {
                            if (request.name() != null) {
                                prompt.setName(request.name());
                            }
                            if (request.description() != null) {
                                prompt.setDescription(request.description());
                            }
                            if (Boolean.TRUE.equals(request.clearCategory())) {
                                prompt.setCategoryId(null);
                            } else if (request.categoryId() != null) {
                                prompt.setCategoryId(request.categoryId());
                            }
                            if (request.content() != null) {
                                prompt.setContent(request.content());
                            }
                            if (request.variables() != null) {
                                prompt.setVariablesJson(mapper.toJson(request.variables()));
                            } else if (request.content() != null) {
                                prompt.setVariablesJson(mapper.toJson(extractPromptVariables(request.content())));
                            }
                            return promptRepository.save(prompt);
                        })))
                .flatMap(this::enrichWithCategory);
    }

    /**
     * Удаляет промпт.
     */
    public Mono<Void> deletePrompt(UUID id, String userId) {
        return promptRepository.findByIdAndUserId(id, userId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Промпт не найден")))
                .flatMap(prompt -> promptRepository.delete(prompt));
    }

    /**
     * Ищет промпты по названию.
     */
    public Flux<UserPromptResponse> searchPrompts(String userId, String query) {
        return promptRepository.searchVisibleByUserId(userId, query)
                .flatMap(this::enrichWithCategory);
    }

    /**
     * Получает популярные промпты пользователя.
     */
    public Flux<UserPromptResponse> getPopularPrompts(String userId) {
        return promptRepository.findTop10VisibleByUserIdOrderByUsageCountDesc(userId)
                .flatMap(this::enrichWithCategory);
    }

    /**
     * Рендерит промпт с переменными.
     */
    public Mono<String> renderPrompt(UUID id, String userId, Map<String, Object> variables) {
        return promptRepository.findReadableByIdAndUserId(id, userId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Промпт не найден")))
                .map(prompt -> renderContent(prompt.getContent(), variables));
    }

    /**
     * Увеличивает счётчик использования промпта.
     */
    public Mono<Void> incrementUsage(UUID id, String userId) {
        return promptRepository.findReadableByIdAndUserId(id, userId)
                .flatMap(prompt -> {
                    prompt.incrementUsage();
                    return promptRepository.save(prompt);
                })
                .then();
    }

    /**
     * Извлекает переменные из содержимого промпта.
     */
    public List<String> extractVariables(String content) {
        if (content == null || content.isBlank()) {
            return List.of();
        }
        return VARIABLE_PATTERN.matcher(content)
                .results()
                .map(m -> m.group(1).trim())
                .distinct()
                .toList();
    }

    /**
     * Извлекает переменные из содержимого и приводит их к базовой схеме для UI.
     */
    private List<PromptVariable> extractPromptVariables(String content) {
        return extractVariables(content).stream()
                .map(name -> PromptVariable.required(name, null, PromptVariable.VariableType.STRING))
                .toList();
    }

    /**
     * Валидирует переменные промпта.
     */
    public Mono<List<PromptVariable>> validateVariables(UUID id, String userId, Map<String, Object> values) {
        return promptRepository.findReadableByIdAndUserId(id, userId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Промпт не найден")))
                .map(prompt -> {
                    List<PromptVariable> variables = mapper.parseVariables(prompt.getVariablesJson());
                    List<String> missingRequired = variables.stream()
                            .filter(v -> v.isRequired() && !values.containsKey(v.getName()))
                            .map(PromptVariable::getName)
                            .toList();
                    
                    if (!missingRequired.isEmpty()) {
                        throw new IllegalArgumentException(
                                "Отсутствуют обязательные переменные: " + String.join(", ", missingRequired));
                    }
                    return variables;
                });
    }

    /**
     * Рендерит содержимое промпта с подстановкой переменных.
     */
    private String renderContent(String content, Map<String, Object> variables) {
        if (content == null || variables == null || variables.isEmpty()) {
            return content;
        }

        StringBuffer result = new StringBuffer();
        Matcher matcher = VARIABLE_PATTERN.matcher(content);

        while (matcher.find()) {
            String varName = matcher.group(1).trim();
            Object value = variables.get(varName);
            String replacement = value != null ? value.toString() : matcher.group(0);
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(result);

        return result.toString();
    }

    /**
     * Обогащает ответ информацией о категории.
     */
    private Mono<UserPromptResponse> enrichWithCategory(UserPrompt prompt) {
        if (prompt.getCategoryId() == null) {
            return Mono.just(mapper.toResponse(prompt));
        }
        return categoryRepository.findById(prompt.getCategoryId())
                .map(category -> mapper.toResponse(prompt, category))
                .defaultIfEmpty(mapper.toResponse(prompt));
    }

    /**
     * Валидирует существование категории.
     */
    private Mono<Void> validateCategory(UUID categoryId, String userId) {
        if (categoryId == null) {
            return Mono.empty();
        }
        return categoryRepository.findById(categoryId)
                .filter(cat -> Boolean.TRUE.equals(cat.getIsSystem()) || userId.equals(cat.getUserId()))
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Категория не найдена или недоступна")))
                .then();
    }

    /**
     * Проверяет категорию при обновлении промпта.
     */
    private Mono<Void> validateCategoryForUpdate(UserPromptUpdateRequest request, String userId) {
        if (Boolean.TRUE.equals(request.clearCategory())) {
            return Mono.empty();
        }
        return validateCategory(request.categoryId(), userId);
    }
}
