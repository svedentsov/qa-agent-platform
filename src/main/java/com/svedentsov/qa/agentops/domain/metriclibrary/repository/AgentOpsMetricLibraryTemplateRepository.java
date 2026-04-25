package com.svedentsov.qa.agentops.domain.metriclibrary.repository;

import com.svedentsov.qa.agentops.domain.metriclibrary.entity.AgentOpsMetricLibraryTemplate;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsMetricLibraryTemplateRepository extends ReactiveCrudRepository<AgentOpsMetricLibraryTemplate, UUID> {

    Flux<AgentOpsMetricLibraryTemplate> findByStatusOrderByRecommendedDescUpdatedAtDesc(String status);

    Mono<AgentOpsMetricLibraryTemplate> findByCode(String code);
}
