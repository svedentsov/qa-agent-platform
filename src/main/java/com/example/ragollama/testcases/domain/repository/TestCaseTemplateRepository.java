package com.example.ragollama.testcases.domain.repository;

import com.example.ragollama.testcases.domain.entity.TestCase;
import com.example.ragollama.testcases.domain.entity.TestCaseTemplate;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Репозиторий для работы с шаблонами тест-кейсов.
 */
@Repository
public interface TestCaseTemplateRepository extends R2dbcRepository<TestCaseTemplate, UUID> {

    /**
     * Находит все активные шаблоны.
     */
    Flux<TestCaseTemplate> findAllByIsActiveTrue();

    /**
     * Находит шаблоны по категории.
     */
    Flux<TestCaseTemplate> findAllByCategoryAndIsActiveTrue(TestCaseTemplate.TemplateCategory category);

    /**
     * Находит шаблоны по типу теста.
     */
    Flux<TestCaseTemplate> findAllByTypeAndIsActiveTrue(TestCase.TestType type);

    /**
     * Находит шаблон по умолчанию для типа теста.
     */
    Mono<TestCaseTemplate> findByTypeAndIsDefaultTrueAndIsActiveTrue(TestCase.TestType type);

    /**
     * Находит шаблон по умолчанию для категории.
     */
    Mono<TestCaseTemplate> findByCategoryAndIsDefaultTrueAndIsActiveTrue(TestCaseTemplate.TemplateCategory category);

    /**
     * Находит шаблон по имени.
     */
    Mono<TestCaseTemplate> findByNameAndIsActiveTrue(String name);

    /**
     * Проверяет существование шаблона с таким именем.
     */
    Mono<Boolean> existsByName(String name);
}
