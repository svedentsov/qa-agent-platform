package com.example.ragollama.tms.domain.integration.repository;

import com.example.ragollama.tms.domain.integration.entity.JiraSyncRecord;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Репозиторий для работы с записями синхронизации Jira.
 */
@Repository
public interface JiraSyncRecordRepository extends R2dbcRepository<JiraSyncRecord, UUID> {

    /**
     * Находит запись синхронизации по ID тест-кейса.
     */
    Mono<JiraSyncRecord> findByTestCaseId(UUID testCaseId);

    /**
     * Находит запись синхронизации по ключу задачи Jira.
     */
    Mono<JiraSyncRecord> findByJiraIssueKey(String jiraIssueKey);

    /**
     * Находит все записи синхронизации для тест-кейсов проекта.
     */
    Flux<JiraSyncRecord> findAllByProjectKey(String projectKey);

    /**
     * Находит записи по статусу синхронизации.
     */
    Flux<JiraSyncRecord> findAllByLastSyncStatus(JiraSyncRecord.SyncStatus status);

    /**
     * Находит записи с ошибками синхронизации.
     */
    Flux<JiraSyncRecord> findAllByLastSyncStatusAndProjectKey(
            JiraSyncRecord.SyncStatus status,
            String projectKey
    );

    /**
     * Удаляет запись синхронизации по ID тест-кейса.
     */
    Mono<Void> deleteByTestCaseId(UUID testCaseId);

    /**
     * Проверяет существование записи для тест-кейса.
     */
    Mono<Boolean> existsByTestCaseId(UUID testCaseId);
}
