package com.example.ragollama.integrations.domain;

import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Состояние синхронизации сущностей из внешних интеграций.
 * Используется для отслеживания изменений и принятия решений о CREATE/UPDATE/DELETE.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("integration_sync_states")
public class IntegrationSyncState {

    @Id
    private UUID id;

    private UUID integrationId;

    /**
     * Тип сущности: PAGE, ISSUE, DOCUMENT, COMMENT и т.д.
     */
    private String entityType;

    /**
     * ID сущности во внешней системе
     */
    private String entityId;

    /**
     * SHA-256 хеш контента для определения изменений
     */
    private String entityHash;

    /**
     * Ссылка на локальную страницу в knowledge_pages
     */
    private UUID localPageId;

    /**
     * Время последней синхронизации
     */
    private OffsetDateTime lastSyncedAt;

    /**
     * Действие при синхронизации: CREATE, UPDATE, DELETE, NOOP
     */
    private SyncAction syncAction;

    @CreatedDate
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;

    public enum SyncAction {
        CREATE,  // Создать новую запись
        UPDATE,  // Обновить существующую
        DELETE,  // Удалить (маркер для очистки)
        NOOP     // Без изменений
    }

    /**
     * Проверяет, изменился ли контент сущности
     */
    public boolean hasContentChanged(String newHash) {
        if (this.entityHash == null) {
            return newHash != null;
        }
        return !this.entityHash.equals(newHash);
    }

    /**
     * Обновляет состояние после успешной синхронизации
     */
    public void updateSyncState(String newHash, UUID localPageId, SyncAction action) {
        this.entityHash = newHash;
        this.localPageId = localPageId;
        this.syncAction = action;
        this.lastSyncedAt = OffsetDateTime.now();
    }
}
