package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/** Applies all deterministic J1 gates and persists the exact preparation snapshot. */
@Service
public final class PrepareRequirementJourneyUseCase {

    private final RequirementJourneyPolicy policy;
    private final RequirementJourneyRepository repository;
    private final RequirementJourneyCodec codec;

    PrepareRequirementJourneyUseCase(
            RequirementJourneyPolicy policy,
            RequirementJourneyRepository repository,
            ObjectMapper objectMapper
    ) {
        this.policy = Objects.requireNonNull(policy, "policy");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.codec = new RequirementJourneyCodec(objectMapper);
    }

    public Mono<RequirementJourneyContracts.PrepareResult> prepare(
            RequirementJourneyContracts.PrepareCommand command
    ) {
        return Mono.defer(() -> {
            RequirementJourneyContracts.PrepareCommand value = Objects.requireNonNull(command, "command");
            RequirementJourneyContracts.PreparationDecision decision = policy.evaluate(value);
            RequirementJourneyCodec.EncodedPreparation encoded = codec.encodePreparation(value, decision);
            return repository.prepare(value, decision, encoded);
        });
    }

    public Mono<RequirementJourneyContracts.PreparedChangeSetSnapshot> findPreparedChangeSet(
            UUID workspaceId,
            UUID journeyId,
            UUID changeSetId,
            RequirementJourneyContracts.Scope scope
    ) {
        return repository.findPreparedChangeSet(
                workspaceId, journeyId, changeSetId, scope);
    }
}
