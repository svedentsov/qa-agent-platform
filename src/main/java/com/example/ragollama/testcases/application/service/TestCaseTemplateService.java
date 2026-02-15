package com.example.ragollama.testcases.application.service;

import com.example.ragollama.testcases.api.dto.TestCaseTemplateRequest;
import com.example.ragollama.testcases.api.dto.TestCaseTemplateResponse;
import com.example.ragollama.testcases.domain.entity.TestCase;
import com.example.ragollama.testcases.domain.entity.TestCaseTemplate;
import com.example.ragollama.testcases.domain.repository.TestCaseTemplateRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TestCaseTemplateService {

    private final TestCaseTemplateRepository templateRepository;
    private final ObjectMapper objectMapper;

    public Mono<TestCaseTemplateResponse> createTemplate(TestCaseTemplateRequest request, String createdBy) {
        return templateRepository.existsByName(request.name())
                .flatMap(exists -> {
                    if (Boolean.TRUE.equals(exists)) {
                        return Mono.error(new IllegalArgumentException(
                                "Шаблон с названием '" + request.name() + "' уже существует"));
                    }
                    TestCaseTemplate template = toEntity(request, createdBy);
                    return templateRepository.save(template);
                })
                .map(this::toResponse)
                .doOnSuccess(t -> log.info("Создан шаблон: {} (id={})", t.name(), t.id()));
    }

    public Mono<TestCaseTemplateResponse> getTemplate(UUID id) {
        return templateRepository.findById(id)
                .map(this::toResponse);
    }

    public Flux<TestCaseTemplateResponse> getAllActiveTemplates() {
        return templateRepository.findAllByIsActiveTrue()
                .map(this::toResponse);
    }

    public Flux<TestCaseTemplateResponse> getTemplatesByCategory(TestCaseTemplate.TemplateCategory category) {
        return templateRepository.findAllByCategoryAndIsActiveTrue(category)
                .map(this::toResponse);
    }

    public Flux<TestCaseTemplateResponse> getTemplatesByType(TestCase.TestType type) {
        return templateRepository.findAllByTypeAndIsActiveTrue(type)
                .map(this::toResponse);
    }

    public Mono<TestCaseTemplateResponse> getDefaultTemplateForType(TestCase.TestType type) {
        return templateRepository.findByTypeAndIsDefaultTrueAndIsActiveTrue(type)
                .map(this::toResponse)
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "Шаблон по умолчанию для типа " + type + " не найден")));
    }

    public Mono<TestCaseTemplateResponse> updateTemplate(UUID id, TestCaseTemplateRequest request) {
        return templateRepository.findById(id)
                .flatMap(template -> {
                    template.setName(request.name());
                    template.setDescription(request.description());
                    template.setType(request.type());
                    template.setCategory(request.category());
                    template.setDefaultPriority(request.defaultPriority());

                    // Исправлена запись Json
                    template.setStructureJson(toJson(request.structure()));
                    template.setPromptTemplate(request.promptTemplate());
                    template.setExamplesJson(toJson(request.examples()));
                    template.setTagsJson(toJson(request.tags()));

                    template.setDefault(request.isDefault());
                    template.setActive(request.isActive());
                    template.setUpdatedAt(OffsetDateTime.now()); // Исправлено на OffsetDateTime
                    return templateRepository.save(template);
                })
                .map(this::toResponse)
                .doOnSuccess(t -> log.info("Обновлен шаблон: {}", id));
    }

    public Mono<Void> deactivateTemplate(UUID id) {
        return templateRepository.findById(id)
                .flatMap(template -> {
                    template.setActive(false);
                    return templateRepository.save(template);
                })
                .doOnSuccess(t -> log.info("Деактивирован шаблон: {}", id))
                .then();
    }

    public Mono<String> getPromptForGeneration(UUID templateId, String draftItem, String context) {
        return templateRepository.findById(templateId)
                .map(template -> {
                    String prompt = template.getPromptTemplate();
                    if (prompt == null || prompt.isBlank()) {
                        prompt = getDefaultPrompt(template.getType());
                    }
                    return prompt
                            .replace("{{draftItem}}", draftItem)
                            .replace("{{context}}", context)
                            .replace("{{type}}", template.getType().name())
                            .replace("{{category}}", template.getCategory().name());
                })
                .switchIfEmpty(Mono.just(getDefaultPrompt(TestCase.TestType.POSITIVE)));
    }

    // ... getDefaultPrompt ... (оставляем без изменений)

    private TestCaseTemplate toEntity(TestCaseTemplateRequest request, String createdBy) {
        return TestCaseTemplate.builder()
                .id(UUID.randomUUID())
                .name(request.name())
                .description(request.description())
                .type(request.type())
                .category(request.category())
                .defaultPriority(request.defaultPriority())
                .structureJson(toJson(request.structure())) // Исправлено
                .promptTemplate(request.promptTemplate())
                .examplesJson(toJson(request.examples())) // Исправлено
                .tagsJson(toJson(request.tags())) // Исправлено
                .isDefault(request.isDefault())
                .isActive(request.isActive())
                .createdBy(createdBy)
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .build();
    }

    private TestCaseTemplateResponse toResponse(TestCaseTemplate template) {
        return new TestCaseTemplateResponse(
                template.getId(),
                template.getName(),
                template.getDescription(),
                template.getType(),
                template.getCategory(),
                template.getDefaultPriority(),
                fromJson(template.getStructureJson(), new TypeReference<Map<String, TestCaseTemplateResponse.TemplateSection>>() {}),
                template.getPromptTemplate(),
                fromJson(template.getExamplesJson(), new TypeReference<List<TestCaseTemplateResponse.TemplateExample>>() {}),
                fromJson(template.getTagsJson(), new TypeReference<List<String>>() {}),
                template.isDefault(),
                template.isActive(),
                template.getCreatedBy(),
                template.getCreatedAt() != null ? template.getCreatedAt().toInstant() : null,
                template.getUpdatedAt() != null ? template.getUpdatedAt().toInstant() : null
        );
    }

    private Json toJson(Object value) {
        if (value == null) return null;
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (JsonProcessingException e) {
            log.error("Ошибка сериализации в JSON", e);
            return Json.of("{}");
        }
    }

    private <T> T fromJson(Json json, TypeReference<T> typeReference) {
        if (json == null || json.asString() == null) return null;
        try {
            return objectMapper.readValue(json.asString(), typeReference);
        } catch (JsonProcessingException e) {
            log.error("Ошибка десериализации JSON", e);
            return null;
        }
    }

    private String getDefaultPrompt(TestCase.TestType type) {
        return "Default prompt"; // Placeholder
    }
}
