package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ArmOutcomeAggregate;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .BanditPolicy;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .BanditReadinessFacts;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .Experiment;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ExperimentSummary;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OutcomeEvent;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OutcomeSample;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OutcomeType;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PersonalizationAction;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PersonalizationActionSummary;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PersonalizationDecision;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PublishBanditPolicyCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PublishExperimentCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PublishUserContextCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RecordOutcomeCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RecordSendEventCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RegisterActionCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RelevanceObservation;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .SendEvent;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .UserContextSnapshot;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .UserContextSummary;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Persistence boundary for privacy-safe personalization and online evidence.
 */
public interface PushPersonalizationPort {

    Mono<UserContextSnapshot> publishContext(
            PublishUserContextCommand command
    );

    Mono<UserContextSnapshot> findContext(
            UUID projectId,
            UUID contextId
    );

    Flux<UserContextSummary> listContexts(
            UUID projectId,
            int limit
    );

    Mono<PersonalizationAction> registerAction(
            RegisterActionCommand command
    );

    Mono<PersonalizationAction> findAction(
            UUID projectId,
            UUID actionId
    );

    Mono<Map<UUID, PersonalizationAction>> findActions(
            UUID projectId,
            Collection<UUID> actionIds
    );

    Flux<PersonalizationActionSummary> listActions(
            UUID projectId,
            int limit
    );

    Mono<Experiment> publishExperiment(
            PublishExperimentCommand command
    );

    Mono<Experiment> findExperiment(
            UUID projectId,
            UUID experimentId
    );

    Flux<ExperimentSummary> listExperiments(
            UUID projectId,
            int limit
    );

    Mono<PersonalizationDecision> saveDecision(
            PersonalizationDecision decision
    );

    default Mono<PersonalizationDecision> saveDecision(
            PersonalizationDecision decision,
            long operationGeneration,
            String requestFingerprint
    ) {
        if (operationGeneration != 0L) {
            return Mono.error(new UnsupportedOperationException(
                    "Versioned personalization decision is unsupported"
            ));
        }
        return saveDecision(decision);
    }

    Mono<PersonalizationDecision> findDecision(
            UUID projectId,
            UUID decisionId
    );

    Mono<SendEvent> recordSendEvent(
            RecordSendEventCommand command
    );

    Mono<OutcomeEvent> recordOutcome(
            RecordOutcomeCommand command
    );

    Flux<ArmOutcomeAggregate> aggregateOutcomes(
            UUID projectId,
            UUID experimentId,
            OutcomeType outcomeType,
            Instant decidedBefore
    );

    Flux<OutcomeSample> outcomeSamples(
            UUID projectId,
            UUID experimentId,
            OutcomeType outcomeType,
            Instant decidedBefore,
            int limit
    );

    Flux<RelevanceObservation> relevanceObservations(
            UUID projectId,
            UUID experimentId,
            int limit
    );

    Mono<BanditReadinessFacts> banditReadinessFacts(
            UUID projectId,
            UUID experimentId,
            OutcomeType outcomeType,
            Instant decidedBefore
    );

    Mono<BanditPolicy> publishBanditPolicy(
            PublishBanditPolicyCommand command
    );

    Mono<BanditPolicy> findActiveBanditPolicy(
            UUID projectId,
            UUID experimentId
    );
}
