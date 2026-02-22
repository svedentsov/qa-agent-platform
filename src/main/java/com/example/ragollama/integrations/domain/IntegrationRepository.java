package com.example.ragollama.integrations.domain;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface IntegrationRepository extends ReactiveCrudRepository<IntegrationConfig, UUID> {
    Flux<IntegrationConfig> findByType(IntegrationConfig.IntegrationType type);

    /**
     * Найти все интеграции, привязанные к указанной коллекции.
     */
    Flux<IntegrationConfig> findByTargetCollectionId(UUID targetCollectionId);

    /**
     * Найти активные интеграции по типу.
     */
    Flux<IntegrationConfig> findByTypeAndIsActiveTrue(IntegrationConfig.IntegrationType type);

    /**
     * Проверить существование интеграции с указанным именем.
     */
    Mono<Boolean> existsByName(String name);
}
