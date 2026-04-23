package com.svedentsov.qa.agentops.domain.metrics.repository;

import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsDashboardPreset;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsDashboardPresetRepository extends ReactiveCrudRepository<AgentOpsDashboardPreset, UUID> {

    Flux<AgentOpsDashboardPreset> findByUserIdOrderByUpdatedAtDesc(String userId);

    Mono<AgentOpsDashboardPreset> findByIdAndUserId(UUID id, String userId);

    Mono<Integer> deleteByIdAndUserId(UUID id, String userId);

    @Query("UPDATE agentops_dashboard_presets SET is_default = false WHERE user_id = :userId")
    Mono<Integer> clearDefaultForUser(String userId);
}
