package com.example.ragollama.knowledge.domain;

import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Связующая сущность для привязки интеграционных источников к коллекциям базы знаний.
 * Позволяет отслеживать статус синхронизации данных из внешних систем.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("knowledge_integration_collections")
public class KnowledgeIntegrationCollection {

    @Id
    private UUID id;

    private UUID integrationId;
    private UUID collectionId;

    /**
     * Идентификатор источника в формате ТИП:ПРОСТРАНСТВО:ID
     * Например: "CONFLUENCE:SPACE:12345" или "JIRA:PROJECT:ISSUE-1"
     */
    private String sourceIdentifier;

    /**
     * URL к внешнему ресурсу
     */
    private String externalUrl;

    /**
     * Статус синхронизации: PENDING, SYNCING, SYNCED, FAILED
     */
    private SyncStatus syncStatus;

    /**
     * Время последней успешной синхронизации
     */
    private OffsetDateTime lastSyncedAt;

    /**
     * Сообщение об ошибке (если syncStatus = FAILED)
     */
    private String lastError;

    @CreatedDate
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;

    public enum SyncStatus {
        PENDING,   // Ожидает синхронизации
        SYNCING,   // В процессе синхронизации
        SYNCED,    // Успешно синхронизировано
        FAILED     // Ошибка синхронизации
    }

    /**
     * Отмечает синхронизацию как успешную
     */
    public void markAsSynced() {
        this.syncStatus = SyncStatus.SYNCED;
        this.lastSyncedAt = OffsetDateTime.now();
        this.lastError = null;
    }

    /**
     * Отмечает синхронизацию как failed
     */
    public void markAsFailed(String error) {
        this.syncStatus = SyncStatus.FAILED;
        this.lastError = error;
    }

    /**
     * Отмечает синхронизацию как in progress
     */
    public void markAsSyncing() {
        this.syncStatus = SyncStatus.SYNCING;
    }
}
