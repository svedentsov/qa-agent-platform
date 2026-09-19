package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Binding;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ContextReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Result;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseEvidenceSelectionRegistry;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseEvidenceSelectionRegistry.RegisteredSelection;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseEvidenceSelectionRegistry.RegistrationCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseGateApprovalCoordinator;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseGateApprovalCoordinator.ReviewRegistration;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseGateApprovalCoordinator.ReviewRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseGateService;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseIntegrity;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleasePublicationGateway;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleasePublicationGateway.PublicationReceipt;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RequiredCapability;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseGatePolicy.POLICY_VERSION;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.RELEASE_DECISION;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.RELEASE_EVIDENCE;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.RELEASE_PUBLISH;

/** Registers all three J7 capabilities only with the production ledger and approval boundaries. */
@Configuration(proxyBeanMethods = false)
public class J7WorkspaceJourneyExecutorConfiguration {

    @Bean
    @ConditionalOnBean({
        WorkspaceJourneyContextArtifactReader.class,
        WorkspaceExecutionArtifactStore.class,
        ReleaseEvidenceSelectionRegistry.class
    })
    J7WorkspaceArtifactSupport j7WorkspaceArtifactSupport(
        WorkspaceJourneyContextArtifactReader contextReader,
        WorkspaceExecutionArtifactStore artifactStore,
        ObjectMapper objectMapper
    ) {
        return new J7WorkspaceArtifactSupport(contextReader, artifactStore, objectMapper);
    }

    @Bean
    @ConditionalOnBean({
        J7WorkspaceArtifactSupport.class,
        ReleaseEvidenceSelectionRegistry.class,
        ReleaseGateService.class
    })
    WorkspaceJourneyCapabilityContracts.Executor j7EvidenceExecutor(
        J7WorkspaceArtifactSupport support,
        ReleaseEvidenceSelectionRegistry selections,
        ReleaseGateService releaseGateService,
        ReleaseHashing hashing
    ) {
        return new J7EvidenceExecutor(support, selections, releaseGateService, hashing);
    }

    @Bean
    @ConditionalOnBean({
        J7WorkspaceArtifactSupport.class,
        ReleaseGateApprovalCoordinator.class
    })
    WorkspaceJourneyCapabilityContracts.Executor j7DecisionExecutor(
        J7WorkspaceArtifactSupport support,
        ReleaseGateApprovalCoordinator approvals,
        ReleaseHashing hashing
    ) {
        return new J7DecisionExecutor(support, approvals, hashing);
    }

    @Bean
    @ConditionalOnBean({
        J7WorkspaceArtifactSupport.class,
        ReleaseGateService.class,
        ReleaseGateApprovalCoordinator.class,
        ReleasePublicationGateway.class
    })
    WorkspaceJourneyCapabilityContracts.Executor j7PublicationExecutor(
        J7WorkspaceArtifactSupport support,
        ReleaseGateService releaseGateService,
        ReleaseGateApprovalCoordinator approvals,
        ReleasePublicationGateway publicationGateway,
        ReleaseHashing hashing
    ) {
        return new J7PublicationExecutor(
            support, releaseGateService, approvals, publicationGateway, hashing);
    }
}

abstract class AbstractJ7Executor implements WorkspaceJourneyCapabilityContracts.Executor {
    final J7WorkspaceArtifactSupport support;
    private final Binding binding;

    AbstractJ7Executor(
        J7WorkspaceArtifactSupport support,
        RequiredCapability capability,
        String executorId
    ) {
        this.support = Objects.requireNonNull(support, "support");
        this.binding = new Binding(
            capability.id(), capability.version(), capability.type(), executorId);
    }

    @Override
    public final Binding binding() {
        return binding;
    }

    final Result result(Command command, String summary, Map<String, Object> artifacts) {
        if (!artifacts.keySet().equals(new LinkedHashSet<>(command.expectedArtifacts()))) {
            throw failed("J7_EXECUTOR_ARTIFACT_CONTRACT_INVALID");
        }
        String evidenceHash = support.hash(artifacts);
        Map<String, Object> checks = new LinkedHashMap<>();
        command.requiredChecks().forEach(check -> checks.put(check, Map.of(
            "status", "PASSED",
            "evidenceHash", evidenceHash,
            "executorId", binding.executorId())));
        return new Result(summary, artifacts, checks);
    }

    final WorkspaceJourneyCapabilityUnavailableException blocked(String code) {
        return new WorkspaceJourneyCapabilityUnavailableException(
            binding.capabilityId(), code, AgentTaskExecutionHandler.Disposition.BLOCKED);
    }

    final WorkspaceJourneyCapabilityUnavailableException notEvaluated(String code) {
        return new WorkspaceJourneyCapabilityUnavailableException(
            binding.capabilityId(), code, AgentTaskExecutionHandler.Disposition.NOT_EVALUATED);
    }

    final WorkspaceJourneyCapabilityUnavailableException failed(String code) {
        return new WorkspaceJourneyCapabilityUnavailableException(
            binding.capabilityId(), code, AgentTaskExecutionHandler.Disposition.FAILED);
    }
}

final class J7EvidenceExecutor extends AbstractJ7Executor {
    private final ReleaseEvidenceSelectionRegistry selections;
    private final ReleaseGateService releaseGateService;
    private final ReleaseHashing hashing;
    private final ReleaseIntegrity integrity;

    J7EvidenceExecutor(
        J7WorkspaceArtifactSupport support,
        ReleaseEvidenceSelectionRegistry selections,
        ReleaseGateService releaseGateService,
        ReleaseHashing hashing
    ) {
        super(support, RELEASE_EVIDENCE, "j7-release-evidence-ledger-v1");
        this.selections = Objects.requireNonNull(selections, "selections");
        this.releaseGateService = Objects.requireNonNull(releaseGateService, "releaseGateService");
        this.hashing = Objects.requireNonNull(hashing, "hashing");
        this.integrity = new ReleaseIntegrity(hashing);
    }

    @Override
    public Mono<Result> execute(Command command) {
        return switch (command.stepKey()) {
            case "release-scope" -> register(command);
            case "evidence-snapshot" -> assess(command);
            case "contradictions-and-waivers" -> contradictions(command);
            default -> Mono.error(failed("J7_EVIDENCE_STEP_UNSUPPORTED"));
        };
    }

    private Mono<Result> register(Command command) {
        return Mono.zip(
            support.context(command, "RELEASE_CANDIDATE"),
            support.context(command, "QUALITY_EVIDENCE")
        ).flatMap(tuple -> {
            J7ReleaseCandidateContext candidate = support.candidate(tuple.getT1().payload());
            J7QualityEvidenceContext evidence = support.evidence(tuple.getT2().payload());
            UUID selectionId = support.stableUuid(
                "selection", command.workspaceId(), candidate.releaseId(),
                candidate.releaseVersion(), candidate.candidateId(), candidate.environment(),
                candidate.sourceRevision(), candidate.asOf(),
                tuple.getT1().reference().contentHash(), tuple.getT2().reference().contentHash());
            return selections.register(new RegistrationCommand(
                selectionId, command.workspaceId(), command.runId(), command.stepId(),
                command.scope().tenantId(), command.scope().projectId(), command.scope().sessionId(),
                candidate.releaseId(), candidate.releaseVersion(), candidate.candidateId(),
                candidate.environment(), candidate.sourceRevision(), candidate.asOf(),
                tuple.getT1().reference().artifactId(), tuple.getT1().reference().contentHash(),
                tuple.getT2().reference().artifactId(), tuple.getT2().reference().contentHash(),
                evidence.sourceRunIds()));
        }).map(selection -> result(
            command,
            "Точный кандидат выпуска и пять завершённых поддерживаемых запусков закреплены неизменяемо.",
            support.artifacts(
                "j7.release-scope", new J7SelectionArtifact(
                    "j7-release-selection-artifact-v1", selection))));
    }

    private Mono<Result> assess(Command command) {
        return support.parent(command, "j7.release-scope", J7SelectionArtifact.class)
            .flatMap(artifact -> {
                RegisteredSelection selection = artifact.selection();
                UUID snapshotId = support.stableUuid(
                    "snapshot", selection.selectionId(), selection.selectionHash(),
                    selection.asOf(), POLICY_VERSION);
                UUID decisionId = support.stableUuid(
                    "decision", snapshotId, selection.selectionHash(), POLICY_VERSION);
                return releaseGateService.assess(new AssessCommand(
                    snapshotId, decisionId, selection.scope(),
                    selection.asOf(), POLICY_VERSION));
            })
            .map(assessment -> {
                integrity.requireAssessment(assessment);
                return result(
                    command,
                    "Неизменяемый снимок доказательств собран; автоматический итог: "
                        + assessment.decision().outcome() + ".",
                    support.artifacts(
                        "j7.evidence-package", new J7AssessmentArtifact(
                            "j7-release-assessment-artifact-v1", assessment)));
            });
    }

    private Mono<Result> contradictions(Command command) {
        return support.parent(command, "j7.evidence-package", J7AssessmentArtifact.class)
            .map(artifact -> {
                ReleaseGateAssessment assessment = artifact.assessment();
                integrity.requireAssessment(assessment);
                List<String> issueCodes = assessment.snapshot().issues().stream()
                    .map(issue -> issue.stableKey()).toList();
                List<String> contradictions = assessment.snapshot().contradictions().stream()
                    .map(value -> value.stableKey()).toList();
                J7ContradictionArtifact output = new J7ContradictionArtifact(
                    "j7-release-contradictions-artifact-v1", assessment,
                    issueCodes, contradictions,
                    assessment.decision().waivableBlockingSignalIds());
                return result(
                    command,
                    "Проверены пропуски, неизвестные значения и противоречия; они не скрыты разрешением.",
                    support.artifacts("j7.contradictions-and-waivers", output));
            });
    }
}

final class J7DecisionExecutor extends AbstractJ7Executor {
    private final ReleaseGateApprovalCoordinator approvals;
    private final ReleaseIntegrity integrity;

    J7DecisionExecutor(
        J7WorkspaceArtifactSupport support,
        ReleaseGateApprovalCoordinator approvals,
        ReleaseHashing hashing
    ) {
        super(support, RELEASE_DECISION, "j7-deterministic-decision-v1");
        this.approvals = Objects.requireNonNull(approvals, "approvals");
        this.integrity = new ReleaseIntegrity(Objects.requireNonNull(hashing, "hashing"));
    }

    @Override
    public Mono<Result> execute(Command command) {
        return support.parent(
                command, "j7.contradictions-and-waivers", J7ContradictionArtifact.class)
            .flatMap(artifact -> {
                ReleaseGateAssessment assessment = artifact.assessment();
                integrity.requireAssessment(assessment);
                UUID requestId = support.stableUuid(
                    "review-request", assessment.decision().decisionId(),
                    assessment.decision().decisionHash());
                UUID reviewId = support.stableUuid(
                    "review", assessment.decision().decisionId(),
                    assessment.snapshot().snapshotHash());
                return approvals.register(new ReviewRegistration(
                    requestId, reviewId, command.runId(), command.stepId(), assessment))
                    .map(request -> new J7DecisionArtifact(
                        "j7-release-decision-artifact-v1", assessment, request));
            })
            .map(artifact -> result(
                command,
                "Решение " + artifact.assessment().decision().outcome()
                    + " сохранено отдельно от запроса обзора QA lead.",
                support.artifacts("j7.release-decision", artifact)));
    }
}

final class J7PublicationExecutor extends AbstractJ7Executor {
    private final ReleaseGateService releaseGateService;
    private final ReleaseGateApprovalCoordinator approvals;
    private final ReleasePublicationGateway publicationGateway;
    private final ReleaseIntegrity integrity;

    J7PublicationExecutor(
        J7WorkspaceArtifactSupport support,
        ReleaseGateService releaseGateService,
        ReleaseGateApprovalCoordinator approvals,
        ReleasePublicationGateway publicationGateway,
        ReleaseHashing hashing
    ) {
        super(support, RELEASE_PUBLISH, "j7-local-release-publication-v1");
        this.releaseGateService = Objects.requireNonNull(releaseGateService, "releaseGateService");
        this.approvals = Objects.requireNonNull(approvals, "approvals");
        this.publicationGateway = Objects.requireNonNull(publicationGateway, "publicationGateway");
        this.integrity = new ReleaseIntegrity(Objects.requireNonNull(hashing, "hashing"));
    }

    @Override
    public Mono<Result> execute(Command command) {
        return support.parent(command, "j7.release-decision", J7DecisionArtifact.class)
            .flatMap(artifact -> publish(command, artifact))
            .map(published -> result(
                command,
                "Подтверждённый итог " + published.assessment().decision().outcome()
                    + " опубликован как статус; разрешение выпуска: "
                    + published.receipt().releaseAuthorized() + ".",
                support.artifacts(
                    "j7.gate-publication-receipt", new J7PublicationArtifact(
                        "j7-release-publication-artifact-v1",
                        published.assessment(), published.review(), published.receipt()))));
    }

    private Mono<J7Published> publish(Command command, J7DecisionArtifact artifact) {
        ReleaseGateAssessment assessment = artifact.assessment();
        integrity.requireAssessment(assessment);
        return approvals.find(artifact.reviewRequest().requestId())
            .switchIfEmpty(Mono.error(blocked("J7_QA_LEAD_REVIEW_MISSING")))
            .flatMap(view -> switch (view.state()) {
                case PENDING -> Mono.<DecisionReviewClaim>error(
                    new WorkspaceJourneyApprovalPauseException(
                        ReleaseGateApprovalCoordinator.FLOW_ID,
                        artifact.reviewRequest().requestId(),
                        "J7_QA_LEAD_REVIEW_PENDING",
                        AgentTaskExecutionHandler.Disposition.BLOCKED));
                case EXPIRED -> Mono.<DecisionReviewClaim>error(
                    notEvaluated("J7_QA_LEAD_REVIEW_EXPIRED"));
                case REJECTED -> Mono.<DecisionReviewClaim>error(
                    failed("J7_QA_LEAD_REVIEW_REJECTED"));
                case ACKNOWLEDGED -> approvals.approvedClaim(assessment);
            })
            .flatMap(claim -> releaseGateService.review(assessment, claim))
            .flatMap(review -> publicationGateway.publish(assessment, review)
                .map(receipt -> new J7Published(assessment, review, receipt)));
    }
}

final class J7WorkspaceArtifactSupport {
    private static final Set<String> WRAPPER_FIELDS = Set.of(
        "schemaVersion", "artifactType", "summary", "value");
    private static final Set<String> CANDIDATE_FIELDS = Set.of(
        "schemaVersion", "releaseId", "releaseVersion", "candidateId",
        "environment", "sourceRevision", "asOf");
    private static final Set<String> EVIDENCE_FIELDS = Set.of(
        "schemaVersion", "sourceRuns");
    private static final Set<String> SOURCE_RUN_FIELDS = Set.of("source", "runId");

    private final WorkspaceJourneyContextArtifactReader contextReader;
    private final WorkspaceExecutionArtifactStore artifactStore;
    private final ObjectMapper mapper;

    J7WorkspaceArtifactSupport(
        WorkspaceJourneyContextArtifactReader contextReader,
        WorkspaceExecutionArtifactStore artifactStore,
        ObjectMapper objectMapper
    ) {
        this.contextReader = Objects.requireNonNull(contextReader, "contextReader");
        this.artifactStore = Objects.requireNonNull(artifactStore, "artifactStore");
        this.mapper = Objects.requireNonNull(objectMapper, "objectMapper")
            .copy().findAndRegisterModules()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature())
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    }

    Mono<J7Context> context(Command command, String kind) {
        ContextReference reference = exactContextReference(command, kind);
        return contextReader.read(command, reference)
            .map(validated -> new J7Context(reference, validated.payload()));
    }

    J7ReleaseCandidateContext candidate(JsonNode payload) {
        if (payload == null || !payload.isObject() || !fields(payload).equals(CANDIDATE_FIELDS)
            || !"qa-context-release-candidate-v1".equals(payload.path("schemaVersion").asText())) {
            throw new SecurityException("J7_RELEASE_CANDIDATE_CONTEXT_SHAPE_INVALID");
        }
        try {
            return new J7ReleaseCandidateContext(
                payload.path("schemaVersion").asText(),
                requiredText(payload, "releaseId"),
                requiredText(payload, "releaseVersion"),
                requiredText(payload, "candidateId"),
                requiredText(payload, "environment"),
                requiredText(payload, "sourceRevision"),
                Instant.parse(requiredText(payload, "asOf")));
        } catch (SecurityException error) {
            throw error;
        } catch (Exception error) {
            throw new SecurityException("J7_RELEASE_CANDIDATE_CONTEXT_INVALID", error);
        }
    }

    J7QualityEvidenceContext evidence(JsonNode payload) {
        if (payload == null || !payload.isObject() || !fields(payload).equals(EVIDENCE_FIELDS)
            || !"qa-context-quality-evidence-v1".equals(payload.path("schemaVersion").asText())
            || !payload.path("sourceRuns").isArray()
            || payload.path("sourceRuns").size() != JourneySource.values().length) {
            throw new SecurityException("J7_QUALITY_EVIDENCE_CONTEXT_SHAPE_INVALID");
        }
        Map<JourneySource, UUID> runs = new EnumMap<>(JourneySource.class);
        for (JsonNode item : payload.path("sourceRuns")) {
            if (!item.isObject() || !fields(item).equals(SOURCE_RUN_FIELDS)) {
                throw new SecurityException("J7_QUALITY_EVIDENCE_SOURCE_RUN_INVALID");
            }
            JourneySource source;
            UUID runId;
            try {
                source = JourneySource.valueOf(requiredText(item, "source"));
                runId = UUID.fromString(requiredText(item, "runId"));
            } catch (Exception error) {
                throw new SecurityException("J7_QUALITY_EVIDENCE_SOURCE_RUN_INVALID", error);
            }
            if (runs.put(source, runId) != null) {
                throw new SecurityException("J7_QUALITY_EVIDENCE_SOURCE_DUPLICATED");
            }
        }
        return new J7QualityEvidenceContext(
            payload.path("schemaVersion").asText(), runs);
    }

    <T> Mono<T> parent(Command command, String artifactType, Class<T> type) {
        List<ParentArtifactReference> references = command.parentArtifacts().references().stream()
            .filter(reference -> artifactType.equals(reference.artifactType())).toList();
        if (references.size() != 1) {
            return Mono.error(new SecurityException(
                "J7_PARENT_ARTIFACT_NOT_EXACT:" + artifactType));
        }
        ParentArtifactReference reference = references.getFirst();
        return artifactStore.find(reference.artifactId())
            .switchIfEmpty(Mono.error(new SecurityException("J7_PARENT_ARTIFACT_MISSING")))
            .map(stored -> {
                WorkspaceJourneyParentArtifactProvenance.requireExact(
                    command, reference, stored, "J7_PARENT_ARTIFACT_PROVENANCE_MISMATCH");
                return decode(stored.payloadJson(), artifactType, type);
            });
    }

    Map<String, Object> artifacts(Object... pairs) {
        if (pairs == null || pairs.length == 0 || pairs.length % 2 != 0) {
            throw new IllegalArgumentException("J7_ARTIFACT_PAIRS_INVALID");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index < pairs.length; index += 2) {
            String key = Objects.toString(pairs[index], "");
            @SuppressWarnings("unchecked")
            Map<String, Object> value = mapper.convertValue(
                Objects.requireNonNull(pairs[index + 1], "artifact value"),
                LinkedHashMap.class);
            if (result.put(key, value) != null) {
                throw new IllegalArgumentException("J7_ARTIFACT_DUPLICATED");
            }
        }
        return Map.copyOf(result);
    }

    String hash(Object value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(mapper.writeValueAsBytes(value)));
        } catch (Exception error) {
            throw new IllegalArgumentException("J7_EVIDENCE_ENCODING_FAILED", error);
        }
    }

    UUID stableUuid(Object... coordinates) {
        StringBuilder canonical = new StringBuilder("j7-deterministic-id-v1\n");
        for (Object coordinate : coordinates) canonical.append(coordinate).append('\0');
        return UUID.nameUUIDFromBytes(canonical.toString().getBytes(StandardCharsets.UTF_8));
    }

    private ContextReference exactContextReference(Command command, String kind) {
        List<ContextReference> references = command.authority()
            .orElseThrow(() -> new SecurityException("J7_CONTEXT_AUTHORITY_MISSING"))
            .contextReferences().stream()
            .filter(reference -> kind.equals(reference.kind())).toList();
        if (references.size() != 1) {
            throw new SecurityException("J7_CONTEXT_REFERENCE_NOT_EXACT:" + kind);
        }
        return references.getFirst();
    }

    private <T> T decode(String json, String artifactType, Class<T> type) {
        try {
            JsonNode root = mapper.readTree(json);
            if (root == null || !root.isObject() || !fields(root).equals(WRAPPER_FIELDS)
                || !"workspace-step-artifact-v1".equals(root.path("schemaVersion").asText())
                || !artifactType.equals(root.path("artifactType").asText())
                || !root.path("summary").isTextual() || root.path("summary").asText().isBlank()
                || !root.path("value").isObject()) {
                throw new SecurityException("J7_PARENT_ARTIFACT_SHAPE_INVALID");
            }
            return mapper.treeToValue(root.path("value"), type);
        } catch (SecurityException error) {
            throw error;
        } catch (Exception error) {
            throw new SecurityException("J7_PARENT_ARTIFACT_DECODING_FAILED", error);
        }
    }

    private String requiredText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            throw new SecurityException("J7_CONTEXT_FIELD_INVALID:" + field);
        }
        return value.asText().trim();
    }

    private Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }
}

record J7Context(ContextReference reference, JsonNode payload) {
    J7Context {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(payload, "payload");
    }
}

record J7ReleaseCandidateContext(
    String schemaVersion,
    String releaseId,
    String releaseVersion,
    String candidateId,
    String environment,
    String sourceRevision,
    Instant asOf
) {
    J7ReleaseCandidateContext {
        if (!"qa-context-release-candidate-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J7_RELEASE_CANDIDATE_SCHEMA_INVALID");
        }
        sourceRevision = sourceRevision.toLowerCase(java.util.Locale.ROOT);
        if (!sourceRevision.matches("(?:[0-9a-f]{40}|[0-9a-f]{64})")) {
            throw new IllegalArgumentException("J7_RELEASE_SOURCE_REVISION_INVALID");
        }
        Objects.requireNonNull(asOf, "asOf");
    }
}

record J7QualityEvidenceContext(
    String schemaVersion,
    Map<JourneySource, UUID> sourceRunIds
) {
    J7QualityEvidenceContext {
        if (!"qa-context-quality-evidence-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J7_QUALITY_EVIDENCE_SCHEMA_INVALID");
        }
        Map<JourneySource, UUID> runs = new EnumMap<>(JourneySource.class);
        if (sourceRunIds != null) runs.putAll(sourceRunIds);
        if (!runs.keySet().equals(Set.of(JourneySource.values()))
            || new HashSet<>(runs.values()).size() != JourneySource.values().length) {
            throw new IllegalArgumentException("J7_QUALITY_EVIDENCE_RUN_SET_INVALID");
        }
        sourceRunIds = Map.copyOf(runs);
    }
}

record J7SelectionArtifact(String schemaVersion, RegisteredSelection selection) {
    J7SelectionArtifact {
        if (!"j7-release-selection-artifact-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J7_SELECTION_ARTIFACT_SCHEMA_INVALID");
        }
        Objects.requireNonNull(selection, "selection");
    }
}

record J7AssessmentArtifact(String schemaVersion, ReleaseGateAssessment assessment) {
    J7AssessmentArtifact {
        if (!"j7-release-assessment-artifact-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J7_ASSESSMENT_ARTIFACT_SCHEMA_INVALID");
        }
        Objects.requireNonNull(assessment, "assessment");
    }
}

record J7ContradictionArtifact(
    String schemaVersion,
    ReleaseGateAssessment assessment,
    List<String> issueKeys,
    List<String> contradictionKeys,
    List<String> waivableSignalIds
) {
    J7ContradictionArtifact {
        if (!"j7-release-contradictions-artifact-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J7_CONTRADICTION_ARTIFACT_SCHEMA_INVALID");
        }
        Objects.requireNonNull(assessment, "assessment");
        issueKeys = List.copyOf(issueKeys == null ? List.of() : issueKeys);
        contradictionKeys = List.copyOf(contradictionKeys == null ? List.of() : contradictionKeys);
        waivableSignalIds = List.copyOf(waivableSignalIds == null ? List.of() : waivableSignalIds);
    }
}

record J7DecisionArtifact(
    String schemaVersion,
    ReleaseGateAssessment assessment,
    ReviewRequest reviewRequest
) {
    J7DecisionArtifact {
        if (!"j7-release-decision-artifact-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J7_DECISION_ARTIFACT_SCHEMA_INVALID");
        }
        Objects.requireNonNull(assessment, "assessment");
        Objects.requireNonNull(reviewRequest, "reviewRequest");
        if (!reviewRequest.decisionId().equals(assessment.decision().decisionId())) {
            throw new IllegalArgumentException("J7_DECISION_REVIEW_BINDING_INVALID");
        }
    }
}

record J7PublicationArtifact(
    String schemaVersion,
    ReleaseGateAssessment assessment,
    VerifiedDecisionReview review,
    PublicationReceipt receipt
) {
    J7PublicationArtifact {
        if (!"j7-release-publication-artifact-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J7_PUBLICATION_ARTIFACT_SCHEMA_INVALID");
        }
        Objects.requireNonNull(assessment, "assessment");
        Objects.requireNonNull(review, "review");
        Objects.requireNonNull(receipt, "receipt");
        if (!receipt.decisionId().equals(assessment.decision().decisionId())
            || !receipt.reviewId().equals(review.claim().reviewId())
            || receipt.outcome() != assessment.decision().outcome()
            || receipt.releaseAuthorized()
                != (assessment.decision().outcome() == ReleaseOutcome.GO)) {
            throw new IllegalArgumentException("J7_PUBLICATION_ARTIFACT_BINDING_INVALID");
        }
    }
}

record J7Published(
    ReleaseGateAssessment assessment,
    VerifiedDecisionReview review,
    PublicationReceipt receipt
) {
}
