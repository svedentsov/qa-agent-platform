package com.example.ragollama.tms.domain.testcase.repository;

import com.example.ragollama.tms.domain.testcase.entity.TestCaseLabel;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Репозиторий для работы с лейблами тест-кейсов.
 */
@Repository
public interface TestCaseLabelRepository extends R2dbcRepository<TestCaseLabel, UUID> {

    /**
     * Найти все лейблы проекта.
     */
    Flux<TestCaseLabel> findByProjectIdOrderByPriorityAscNameAsc(UUID projectId);

    /**
     * Найти лейбл по имени в проекте.
     */
    Mono<TestCaseLabel> findByProjectIdAndName(UUID projectId, String name);

    /**
     * Проверить существование лейбла.
     */
    Mono<Boolean> existsByProjectIdAndName(UUID projectId, String name);

    /**
     * Удалить лейбл по ID и проекту.
     */
    Mono<Integer> deleteByIdAndProjectId(UUID id, UUID projectId);
}