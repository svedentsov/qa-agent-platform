package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandDomain;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandExtraction;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandIntent;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderToolCallMetadata;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Coordinates trusted retrieval capture, durable append, and grounded final evaluation. */
@Service
public class AgentRuntimeGroundedEvidenceCoordinator {

    public static final String OBSERVATION_COMMITTED_EVIDENCE_IDS = "committedEvidenceIds";

    private static final String FAILURE_NO_RELEVANT_CHUNK = "NO_RELEVANT_CHUNK";
    private static final String FAILURE_UNVALIDATED = "UNVALIDATED_SOURCE_EVIDENCE";
    private static final String FAILURE_CORRELATION = "MISSING_RUNTIME_CORRELATION";
    private static final String FAILURE_LINEAGE = "INVALID_EVIDENCE_LINEAGE";
    private static final String FAILURE_LEDGER = "EVIDENCE_LEDGER_UNAVAILABLE";

    private final AgentWorkflowProperties properties;
    private final EvidenceAppendPort evidenceAppend;
    private final EvidenceQueryPort evidenceQuery;
    private final AgentRuntimeGroundedFinalGate finalGate;

    public AgentRuntimeGroundedEvidenceCoordinator(
            AgentWorkflowProperties properties,
            AgentRuntimeEvidenceLedgerService ledger,
            AgentRuntimeGroundedFinalGate finalGate
    ) {
        this(properties, ledger, ledger, finalGate);
    }

    @Autowired
    AgentRuntimeGroundedEvidenceCoordinator(
            AgentWorkflowProperties properties,
            EvidenceAppendPort evidenceAppend,
            EvidenceQueryPort evidenceQuery,
            AgentRuntimeGroundedFinalGate finalGate
    ) {
        this.properties = Objects.requireNonNull(properties, "properties");
        this.evidenceAppend = Objects.requireNonNull(evidenceAppend, "evidenceAppend");
        this.evidenceQuery = Objects.requireNonNull(evidenceQuery, "evidenceQuery");
        this.finalGate = Objects.requireNonNull(finalGate, "finalGate");
    }

    public AgentRuntimeState prepareExecution(
            AgentRuntimeDecision decision,
            AgentRuntimeState executionState,
            AgentRuntimeCorrelationIds correlation
    ) {
        boolean tmsRetrieval = isTmsRetrievalDecision(decision);
        if ((!groundingCaptureRequired(executionState) && !tmsRetrieval)
                || (!isSourceRetrieval(decision, null) && !tmsRetrieval)) {
            return executionState;
        }
        if (executionState == null || executionState.context() == null
                || correlation == null || correlation.toolCallId() == null) {
            return executionState;
        }
        return AgentRuntimeValidatedEvidenceCollector.attach(executionState, correlation);
    }

    /**
     * TMS observations are always required to cross the durable evidence boundary, independently
     * of the staged global grounding rollout flag. Prepare the collector from the trusted,
     * deterministic decision contract rather than waiting for the observation, which is too late
     * for the TMS adapter to register its authorized snapshot.
     */
    private boolean isTmsRetrievalDecision(AgentRuntimeDecision decision) {
        if (decision == null) {
            return false;
        }
        if (decision.type() == AgentRuntimeDecisionType.DETERMINISTIC_COMMAND) {
            return isDeterministicTmsList(decision);
        }
        if (decision.type() != AgentRuntimeDecisionType.CALL_RAG) {
            return false;
        }
        AgentRuntimeDecisionArgumentsSnapshot arguments =
                AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        String domain = arguments.stringValue("domain");
        String intent = arguments.stringValue("intent");
        String override = arguments.stringValue("policyOverride");
        return "TMS".equalsIgnoreCase(domain)
                || hasText(arguments.stringValue("testCaseId"))
                || hasText(arguments.stringValue("tmsTestCaseId"))
                || hasText(intent) && intent.toLowerCase(Locale.ROOT).contains("test_case")
                || hasText(override) && override.toUpperCase(Locale.ROOT).contains("TMS");
    }

    public Mono<AgentRuntimeObservation> persistObservation(
            AgentRuntimeDecision decision,
            AgentRuntimeState executionState,
            AgentRuntimeObservation observation,
            AgentRuntimeCorrelationIds correlation,
            int iteration
    ) {
        boolean tmsEvidence = isTmsEvidenceObservation(observation);
        if ((!groundingCaptureRequired(executionState) && !tmsEvidence)
                || (!isSourceRetrieval(decision, observation) && !tmsEvidence)
                || observation == null
                || observation.status() != AgentRuntimeObservation.Status.SUCCESS) {
            return Mono.justOrEmpty(observation);
        }
        AgentRuntimeObservation uncommittedObservation = withoutRegistryEvidenceMarker(observation);

        return Mono.defer(() -> {
            AgentRuntimeValidatedEvidenceCollector collector =
                    AgentRuntimeValidatedEvidenceCollector.from(executionState);
            boolean sourceBindingRequiresEvidence =
                    AgentRuntimeGroundedFinalGate.isGroundingRequired(executionState);
            boolean registryTool = isRegistrySourceTool(decision, uncommittedObservation);
            if (correlation == null || correlation.toolCallId() == null) {
                return Mono.just(failureObservation(uncommittedObservation, FAILURE_CORRELATION));
            }
            List<UUID> precommittedEvidenceIds = observationEvidenceIds(uncommittedObservation);
            if (registryTool && !precommittedEvidenceIds.isEmpty()) {
                return evidenceQuery.evidenceForSelection(correlation, precommittedEvidenceIds)
                        .map(records -> validatePrecommittedRegistryEvidence(
                                records,
                                precommittedEvidenceIds,
                                correlation,
                                uncommittedObservation,
                                iteration
                        ))
                        .map(records -> committedObservation(uncommittedObservation, records));
            }
            if (collector == null) {
                return sourceBindingRequiresEvidence || registryTool || tmsEvidence
                        ? Mono.just(failureObservation(uncommittedObservation, FAILURE_UNVALIDATED))
                        : Mono.just(uncommittedObservation);
            }
            List<AgentRuntimeValidatedRetrieval> retrievals = collector.snapshotFor(correlation);
            boolean requiresRegistryEvidence = sourceBindingRequiresEvidence
                    || registryTool
                    || tmsEvidence
                    || !retrievals.isEmpty();
            if (!requiresRegistryEvidence) {
                return Mono.just(uncommittedObservation);
            }
            Integer sourceCount = sourceCount(uncommittedObservation);
            if (sourceCount != null && sourceCount <= 0) {
                if (tmsEvidence && isDeterministicTmsList(decision)
                        && Boolean.TRUE.equals(uncommittedObservation.details().get("terminalAnswer"))) {
                    return Mono.just(terminalNoRelevantTmsObservation(uncommittedObservation));
                }
                return Mono.just(failureObservation(
                        uncommittedObservation,
                        FAILURE_NO_RELEVANT_CHUNK
                ));
            }
            if (retrievals.isEmpty()) {
                return Mono.just(failureObservation(uncommittedObservation, FAILURE_UNVALIDATED));
            }
            List<AgentRuntimeAuthorizedEvidenceAppend> batch = retrievals.stream()
                    .map(retrieval -> authorizedAppend(correlation, iteration, retrieval))
                    .toList();
            return evidenceAppend.appendAuthorizedBatch(batch)
                    .map(records -> validateBatch(records, correlation, retrievals))
                    .map(records -> records.isEmpty()
                            ? failureObservation(uncommittedObservation, FAILURE_UNVALIDATED)
                            : committedObservation(uncommittedObservation, records));
        }).onErrorResume(error -> Mono.just(failureObservation(
                uncommittedObservation,
                error instanceof EvidenceLineageException || error instanceof IllegalArgumentException
                        ? FAILURE_LINEAGE
                        : FAILURE_LEDGER
        )));
    }

    private boolean groundingCaptureRequired(AgentRuntimeState state) {
        return properties.isGroundedFinalGateEnabled()
                || AgentRuntimeGroundedFinalGate.isGroundingRequired(state);
    }

    /**
     * Core Source tools commit evidence at their authorized read boundary before returning the
     * observation. The coordinator must validate and adopt that exact committed manifest instead
     * of requiring the legacy in-memory RAG collector and attempting a second append.
     */
    private List<AgentRuntimeEvidenceRecord> validatePrecommittedRegistryEvidence(
            List<AgentRuntimeEvidenceRecord> records,
            List<UUID> evidenceIds,
            AgentRuntimeCorrelationIds correlation,
            AgentRuntimeObservation observation,
            int iteration
    ) {
        if (records == null) {
            throw new EvidenceLineageException();
        }
        List<AgentRuntimeEvidenceRecord> persisted = new java.util.ArrayList<>(records);
        if (persisted.size() != evidenceIds.size()) {
            throw new EvidenceLineageException();
        }
        SourceCoordinates source = observationSourceCoordinates(observation);
        for (int index = 0; index < persisted.size(); index++) {
            AgentRuntimeEvidenceRecord record = persisted.get(index);
            if (record == null) {
                throw new EvidenceLineageException();
            }
            if (!Objects.equals(record.evidenceId(), evidenceIds.get(index))
                    || !Objects.equals(record.runId(), correlation.runId())
                    || !Objects.equals(record.sessionId(), correlation.sessionId())
                    || !Objects.equals(record.branchId(), correlation.branchId())
                    || !Objects.equals(record.turnId(), correlation.turnId())
                    || !Objects.equals(record.toolCallId(), correlation.toolCallId())
                    || record.iteration() != iteration
                    || !Objects.equals(record.sourceId(), source.sourceId())
                    || !Objects.equals(record.versionId(), source.versionId())
                    || !Objects.equals(record.contentHash(), source.contentHash())) {
                throw new EvidenceLineageException();
            }
        }
        return persisted;
    }

    private List<UUID> observationEvidenceIds(AgentRuntimeObservation observation) {
        Object raw = observation == null || observation.details() == null
                ? null
                : observation.details().get("evidenceIds");
        if (!(raw instanceof Iterable<?> values)) {
            return List.of();
        }
        java.util.ArrayList<UUID> result = new java.util.ArrayList<>();
        java.util.LinkedHashSet<UUID> distinct = new java.util.LinkedHashSet<>();
        for (Object value : values) {
            UUID evidenceId;
            try {
                evidenceId = value instanceof UUID id
                        ? id
                        : UUID.fromString(Objects.toString(value, "").trim());
            } catch (IllegalArgumentException error) {
                throw new EvidenceLineageException();
            }
            if (!distinct.add(evidenceId)) {
                throw new EvidenceLineageException();
            }
            result.add(evidenceId);
        }
        return List.copyOf(result);
    }

    private SourceCoordinates observationSourceCoordinates(AgentRuntimeObservation observation) {
        Object raw = observation == null || observation.details() == null
                ? null
                : observation.details().get("source");
        if (!(raw instanceof Map<?, ?> source)) {
            throw new EvidenceLineageException();
        }
        try {
            UUID sourceId = UUID.fromString(Objects.toString(source.get("sourceId"), "").trim());
            UUID versionId = UUID.fromString(Objects.toString(source.get("versionId"), "").trim());
            String contentHash = Objects.toString(source.get("contentHash"), "").trim().toLowerCase(Locale.ROOT);
            if (!contentHash.matches("^[0-9a-f]{64}$")) {
                throw new EvidenceLineageException();
            }
            return new SourceCoordinates(sourceId, versionId, contentHash);
        } catch (IllegalArgumentException error) {
            throw new EvidenceLineageException();
        }
    }

    public Mono<AgentRuntimeGroundedFinalGate.Verdict> evaluateFinal(AgentRuntimeState state) {
        return evaluateFinal(state, List.of());
    }

    public Mono<AgentRuntimeGroundedFinalGate.Verdict> evaluateFinal(
            AgentRuntimeState state,
            List<UUID> usedEvidenceIds
    ) {
        return finalGate.evaluate(state, usedEvidenceIds);
    }

    /**
     * Resolves the exact raw ledger records eligible for deterministic post-search completion.
     * The raw excerpts remain server-side and are never copied into observations or traces.
     */
    public Mono<List<AgentRuntimeEvidenceRecord>> validatedSourceCompletionEvidence(
            AgentRuntimeState state
    ) {
        AgentRuntimeObservation observation = immediatelyPrecedingValidatedSourceSearch(state);
        AgentRuntimeCorrelationIds correlation = state == null
                ? null
                : AgentRuntimeCorrelationIds.from(state.context());
        if (observation == null || correlation == null) {
            return Mono.just(List.of());
        }
        List<UUID> selected;
        try {
            selected = observationCommittedEvidenceIds(observation);
        } catch (EvidenceLineageException invalidManifest) {
            return Mono.just(List.of());
        }
        if (selected.isEmpty()) {
            return Mono.just(List.of());
        }
        return evidenceQuery.evidenceForSelection(correlation, selected)
                .map(records -> exactRuntimeSelection(records, selected, correlation)
                        ? List.copyOf(records)
                        : List.<AgentRuntimeEvidenceRecord>of())
                .onErrorReturn(List.of());
    }

    private AgentRuntimeObservation immediatelyPrecedingValidatedSourceSearch(
            AgentRuntimeState state
    ) {
        if (state == null || state.observations() == null || state.observations().isEmpty()) {
            return null;
        }
        AgentRuntimeObservation observation = state.observations().getLast();
        if (observation == null
                || observation.status() != AgentRuntimeObservation.Status.SUCCESS
                || observation.capabilityName() == null
                || observation.details() == null
                || !Boolean.TRUE.equals(observation.details().get(
                AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED
        ))) {
            return null;
        }
        String capability = observation.capabilityName().trim().toUpperCase(Locale.ROOT)
                .replace('-', '_').replace('.', '_');
        return capability.equals(AgentRuntimeDecisionType.SOURCE_SEARCH.name())
                ? observation
                : null;
    }

    private List<UUID> observationCommittedEvidenceIds(AgentRuntimeObservation observation) {
        Object raw = observation == null || observation.details() == null
                ? null
                : observation.details().get(OBSERVATION_COMMITTED_EVIDENCE_IDS);
        if (!(raw instanceof Iterable<?> values)) {
            return List.of();
        }
        java.util.ArrayList<UUID> result = new java.util.ArrayList<>();
        java.util.LinkedHashSet<UUID> distinct = new java.util.LinkedHashSet<>();
        for (Object value : values) {
            UUID evidenceId;
            try {
                evidenceId = value instanceof UUID id
                        ? id
                        : UUID.fromString(Objects.toString(value, "").trim());
            } catch (IllegalArgumentException error) {
                throw new EvidenceLineageException();
            }
            if (!distinct.add(evidenceId)) {
                throw new EvidenceLineageException();
            }
            result.add(evidenceId);
        }
        return List.copyOf(result);
    }

    private boolean exactRuntimeSelection(
            List<AgentRuntimeEvidenceRecord> records,
            List<UUID> selected,
            AgentRuntimeCorrelationIds correlation
    ) {
        if (records == null || records.size() != selected.size()) {
            return false;
        }
        for (int index = 0; index < selected.size(); index++) {
            AgentRuntimeEvidenceRecord record = records.get(index);
            if (record == null
                    || !Objects.equals(record.evidenceId(), selected.get(index))
                    || !Objects.equals(record.runId(), correlation.runId())
                    || !Objects.equals(record.sessionId(), correlation.sessionId())
                    || !Objects.equals(record.branchId(), correlation.branchId())
                    || !Objects.equals(record.turnId(), correlation.turnId())) {
                return false;
            }
        }
        return true;
    }

    private AgentRuntimeAuthorizedEvidenceAppend authorizedAppend(
            AgentRuntimeCorrelationIds correlation,
            int iteration,
            AgentRuntimeValidatedRetrieval retrieval
    ) {
        AgentRuntimeEvidenceDraft draft = AgentRuntimeEvidenceDraft.forToolCall(
                correlation,
                iteration,
                retrieval.chunkId(),
                retrieval.excerpt(),
                retrieval.retrievalMethod(),
                retrieval.score(),
                retrieval.metadata()
        );
        return new AgentRuntimeAuthorizedEvidenceAppend(
                retrieval.authorizedSource(),
                draft,
                retrieval.structuredClaims()
        );
    }

    private List<AgentRuntimeEvidenceRecord> validateBatch(
            List<AgentRuntimeEvidenceRecord> records,
            AgentRuntimeCorrelationIds correlation,
            List<AgentRuntimeValidatedRetrieval> retrievals
    ) {
        if (records == null) {
            throw new EvidenceLineageException();
        }
        List<AgentRuntimeEvidenceRecord> persisted = new java.util.ArrayList<>(records);
        if (persisted.size() != retrievals.size()) {
            throw new EvidenceLineageException();
        }
        for (int index = 0; index < persisted.size(); index++) {
            validateRecord(persisted.get(index), correlation, retrievals.get(index));
        }
        return persisted;
    }

    private AgentRuntimeEvidenceRecord validateRecord(
            AgentRuntimeEvidenceRecord record,
            AgentRuntimeCorrelationIds correlation,
            AgentRuntimeValidatedRetrieval retrieval
    ) {
        if (record == null) {
            throw new EvidenceLineageException();
        }
        AgentRuntimeEvidenceRecord persisted = record;
        if (!Objects.equals(persisted.runId(), correlation.runId())
                || !Objects.equals(persisted.sessionId(), correlation.sessionId())
                || !Objects.equals(persisted.branchId(), correlation.branchId())
                || !Objects.equals(persisted.turnId(), correlation.turnId())
                || !Objects.equals(persisted.toolCallId(), correlation.toolCallId())
                || !Objects.equals(persisted.sourceId(), retrieval.authorizedSource().sourceId())
                || !Objects.equals(persisted.versionId(), retrieval.authorizedSource().versionId())
                || !Objects.equals(persisted.contentHash(), retrieval.authorizedSource().contentHash())
                || !Objects.equals(persisted.chunkId(), retrieval.chunkId())) {
            throw new EvidenceLineageException();
        }
        return persisted;
    }

    private AgentRuntimeObservation committedObservation(
            AgentRuntimeObservation source,
            List<AgentRuntimeEvidenceRecord> records
    ) {
        List<String> committedEvidenceIds = records.stream()
                .map(AgentRuntimeEvidenceRecord::evidenceId)
                .distinct()
                .map(UUID::toString)
                .toList();
        Map<String, Object> details = new LinkedHashMap<>(source.details());
        details.put(AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED, true);
        details.put("durableEvidenceCount", committedEvidenceIds.size());
        details.put(OBSERVATION_COMMITTED_EVIDENCE_IDS, committedEvidenceIds);
        return copyObservation(source, details);
    }

    private AgentRuntimeObservation withoutRegistryEvidenceMarker(AgentRuntimeObservation source) {
        if (source.details() == null || (!source.details().containsKey(
                AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED
        ) && !source.details().containsKey("durableEvidenceCount")
                && !source.details().containsKey(OBSERVATION_COMMITTED_EVIDENCE_IDS))) {
            return source;
        }
        Map<String, Object> details = new LinkedHashMap<>(source.details());
        details.remove(AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED);
        details.remove("durableEvidenceCount");
        details.remove(OBSERVATION_COMMITTED_EVIDENCE_IDS);
        return copyObservation(source, details);
    }

    private AgentRuntimeObservation copyObservation(
            AgentRuntimeObservation source,
            Map<String, Object> details
    ) {
        return new AgentRuntimeObservation(
                source.capabilityName(),
                source.status(),
                source.summary(),
                details,
                source.messageRole(),
                source.messageName(),
                source.messageContent(),
                source.plannerMessageContent()
        );
    }

    private boolean isSourceRetrieval(
            AgentRuntimeDecision decision,
            AgentRuntimeObservation observation
    ) {
        if (decision != null && decision.type() == AgentRuntimeDecisionType.CALL_RAG) {
            return true;
        }
        String capability = observation == null ? null : observation.capabilityName();
        if ((capability == null || capability.isBlank()) && decision != null) {
            capability = decision.target();
        }
        if (capability == null || capability.isBlank()) {
            return false;
        }
        String normalized = capability.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace('.', '_');
        return normalized.equals("CALL_RAG")
                || normalized.equals("SOURCE_READ")
                || normalized.equals("SOURCE_SEARCH");
    }

    private boolean isRegistrySourceTool(
            AgentRuntimeDecision decision,
            AgentRuntimeObservation observation
    ) {
        String capability = observation == null ? null : observation.capabilityName();
        if ((capability == null || capability.isBlank()) && decision != null) {
            capability = decision.target();
        }
        if (capability == null || capability.isBlank()) {
            return false;
        }
        String normalized = capability.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace('.', '_');
        return normalized.equals("SOURCE_READ") || normalized.equals("SOURCE_SEARCH");
    }

    private boolean isTmsEvidenceObservation(AgentRuntimeObservation observation) {
        Object evidenceType = observation == null || observation.details() == null
                ? null
                : observation.details().get("evidenceType");
        return evidenceType != null
                && evidenceType.toString().trim().toUpperCase(Locale.ROOT).startsWith("TMS_");
    }

    private boolean isDeterministicTmsList(AgentRuntimeDecision decision) {
        if (decision == null || decision.type() != AgentRuntimeDecisionType.DETERMINISTIC_COMMAND) {
            return false;
        }
        try {
            DeterministicCommandExtraction command = DeterministicCommandExtraction.fromMap(
                    AgentRuntimeDecisionArgumentsSnapshot.from(decision).values()
            );
            return command.domain() == DeterministicCommandDomain.TMS
                    && command.intent() == DeterministicCommandIntent.LIST;
        } catch (RuntimeException invalidCommand) {
            return false;
        }
    }

    private Integer sourceCount(AgentRuntimeObservation observation) {
        Object value = observation.details() == null ? null : observation.details().get("sourceCount");
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Integer.parseInt(value.toString().trim());
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private AgentRuntimeObservation failureObservation(
            AgentRuntimeObservation source,
            String reasonCode
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("groundedEvidenceFailure", true);
        details.put("failureCode", reasonCode);
        details.put("retryable", true);
        Integer sourceCount = sourceCount(source);
        if (sourceCount != null) {
            details.put("sourceCount", Math.max(0, sourceCount));
        }
        copyProviderMetadata(source == null ? null : source.details(), details);
        String capability = source == null ? "SOURCE_EVIDENCE" : source.capabilityName();
        return new AgentRuntimeObservation(
                capability,
                AgentRuntimeObservation.Status.FAILURE,
                "Source evidence could not be durably validated (" + reasonCode + ").",
                details,
                source == null ? "tool" : source.messageRole(),
                source == null ? capability : source.messageName(),
                "Source evidence could not be durably validated (" + reasonCode + ").",
                "Source evidence validation failed with " + reasonCode
                        + ". Retrieve authorized source evidence before FINAL_ANSWER."
        );
    }

    private AgentRuntimeObservation terminalNoRelevantTmsObservation(
            AgentRuntimeObservation source
    ) {
        Map<String, Object> details = new LinkedHashMap<>(source.details());
        details.remove(AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED);
        details.remove("durableEvidenceCount");
        details.remove(OBSERVATION_COMMITTED_EVIDENCE_IDS);
        details.put("groundedEvidenceFailure", true);
        details.put("failureCode", FAILURE_NO_RELEVANT_CHUNK);
        details.put("retryable", false);
        details.put("terminalAnswer", true);
        details.put("terminalAnswerReason", "DETERMINISTIC_TMS_LOOKUP_NO_RESULTS");
        return new AgentRuntimeObservation(
                source.capabilityName(),
                AgentRuntimeObservation.Status.FAILURE,
                source.summary(),
                details,
                source.messageRole(),
                source.messageName(),
                source.messageContent(),
                source.plannerMessageContent()
        );
    }

    private void copyProviderMetadata(Map<String, Object> source, Map<String, Object> target) {
        if (source == null || source.isEmpty()) {
            return;
        }
        copy(source, target, AgentRuntimeProviderToolCallMetadata.PROVIDER_NATIVE_TOOL_CALL);
        copy(source, target, AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_CALL_ID);
        copy(source, target, AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_NAME);
        copy(source, target, AgentRuntimeProviderToolCallMetadata.PROVIDER_RESPONSE_ID);
        copy(source, target, AgentRuntimeProviderToolCallMetadata.PROVIDER_RESPONSE_ITEM_ID);
    }

    private void copy(Map<String, Object> source, Map<String, Object> target, String key) {
        Object value = source.get(key);
        if (value != null) {
            target.put(key, value);
        }
    }

    private static final class EvidenceLineageException extends RuntimeException {
    }

    private record SourceCoordinates(UUID sourceId, UUID versionId, String contentHash) {
    }
}
