package com.example.ragollama.testcases.domain.repository;

import com.example.ragollama.testcases.domain.entity.AgentIntegrationConfig;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface AgentIntegrationConfigRepository extends ReactiveCrudRepository<AgentIntegrationConfig, UUID> {
    
    Flux<AgentIntegrationConfig> findByProjectId(UUID projectId);
    
    Flux<AgentIntegrationConfig> findByProjectIdAndIntegrationType(UUID projectId, String integrationType);
    
    Mono<AgentIntegrationConfig> findByProjectIdAndIntegrationTypeAndConfigName(
            UUID projectId, String integrationType, String configName);
    
    Mono<Void> deleteByProjectIdAndIntegrationType(UUID projectId, String integrationType);
}
