package com.example.ragollama.integrations.domain;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface IntegrationRepository extends ReactiveCrudRepository<IntegrationConfig, UUID> {
    Flux<IntegrationConfig> findByType(IntegrationConfig.IntegrationType type);
}
