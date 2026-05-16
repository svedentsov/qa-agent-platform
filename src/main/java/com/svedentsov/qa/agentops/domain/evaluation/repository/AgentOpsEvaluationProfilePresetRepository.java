package com.svedentsov.qa.agentops.domain.evaluation.repository;

import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationProfilePreset;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsEvaluationProfilePresetRepository extends ReactiveCrudRepository<AgentOpsEvaluationProfilePreset, UUID> {

    Flux<AgentOpsEvaluationProfilePreset> findByActiveTrueOrderBySortOrderAsc();

    Mono<AgentOpsEvaluationProfilePreset> findByCodeAndActiveTrue(String code);
}
