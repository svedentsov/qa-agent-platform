package com.svedentsov.qa.agentops.domain.signalcontract.repository;

import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContractValidationResult;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsSignalContractValidationResultRepository extends ReactiveCrudRepository<AgentOpsSignalContractValidationResult, UUID> {

    Flux<AgentOpsSignalContractValidationResult> findByRunIdOrderBySeverityAscFieldPathAsc(UUID runId);
}
