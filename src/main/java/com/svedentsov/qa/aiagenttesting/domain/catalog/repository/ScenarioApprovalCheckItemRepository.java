package com.svedentsov.qa.aiagenttesting.domain.catalog.repository;

import com.svedentsov.qa.aiagenttesting.domain.catalog.entity.ScenarioApprovalCheckItem;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface ScenarioApprovalCheckItemRepository extends R2dbcRepository<ScenarioApprovalCheckItem, UUID> {

    Flux<ScenarioApprovalCheckItem> findByScenarioIdOrderBySortOrderAsc(UUID scenarioId);

    Mono<ScenarioApprovalCheckItem> findByScenarioIdAndItemCode(UUID scenarioId, String itemCode);
}
