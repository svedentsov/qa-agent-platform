package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ProviderLimitProfile;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.ContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.ImprovementPlan;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.AllowedAction;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ContentProjection;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CorpusDetail;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.DetailContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.DetailReviewState;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.DetailSourceState;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.EvaluationTrigger;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.FindingDetail;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.LineageDetail;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.RemediationDetail;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewAction;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewCommand;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewResult;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.RowDetail;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.RowDetailSnapshot;
import com.svedentsov.qa.pushquality.domain.PushUnicodeTextMetrics;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .ManualReviewAction;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .DiagnosticContext;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .Operation;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .Stage;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushRemediationContracts.REMEDIATION_VERSION;

/**
 * Authorized latest/revision-specific row detail and manual-review facade.
 */
@Service
public final class PushRowDetailService {

    private static final String ROW_NOT_FOUND =
            "Push evaluation row not found";
    private static final Set<String> SAFE_TEXT_METADATA_KEYS = Set.of(
            "field",
            "offsetUnit",
            "unit",
            "status",
            "source",
            "taskType",
            "decisionAuthority"
    );

    private final PushProjectScopeAuthorizer authorizer;
    private final PushRunRepositoryPort runs;
    private final PushRowDetailPort details;
    private final PushArtifactStorePort artifacts;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final PushQualityMetricsPort metrics;
    private final PushQualityTelemetryPort telemetry;

    public PushRowDetailService(
            PushProjectScopeAuthorizer authorizer,
            PushRunRepositoryPort runs,
            PushRowDetailPort details,
            PushArtifactStorePort artifacts,
            ObjectMapper objectMapper,
            Clock clock,
            PushQualityMetricsPort metrics,
            PushQualityTelemetryPort telemetry
    ) {
        this.authorizer = authorizer;
        this.runs = runs;
        this.details = details;
        this.artifacts = artifacts;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.metrics = metrics;
        this.telemetry = telemetry;
    }

    public Mono<RowDetail> latest(
            UUID runId,
            UUID rowId
    ) {
        return detail(runId, rowId, null);
    }

    public Mono<RowDetail> revision(
            UUID runId,
            UUID rowId,
            UUID rowEvaluationId
    ) {
        if (rowEvaluationId == null) {
            return Mono.error(notFound());
        }
        return detail(runId, rowId, rowEvaluationId);
    }

    public Mono<ReviewResult> review(
            UUID runId,
            UUID rowId,
            UUID rowEvaluationId,
            long expectedReviewVersion,
            ReviewAction action,
            UUID findingId,
            String reason,
            String manualDraftHash
    ) {
        return authorized(runId)
                .flatMap(scope -> telemetry.observe(
                        Operation.LIFECYCLE_COMMAND,
                        diagnostic(scope, Stage.QUERY),
                        details.review(new ReviewCommand(
                                        scope.run().projectId(),
                                        scope.run().id(),
                                        rowId,
                                        rowEvaluationId,
                                        expectedReviewVersion,
                                        action,
                                        findingId,
                                        reason,
                                        manualDraftHash,
                                        scope.actorId(),
                                        clock.instant()
                                ))
                                .switchIfEmpty(Mono.error(notFound()))
                ))
                .doOnNext(result -> metrics.recordManualReview(
                        ManualReviewAction.valueOf(result.action().name())
                ))
                .onErrorMap(NotFoundException.class, ignored -> notFound());
    }

    private Mono<RowDetail> detail(
            UUID runId,
            UUID rowId,
            UUID rowEvaluationId
    ) {
        if (runId == null || rowId == null) {
            return Mono.error(notFound());
        }
        return authorized(runId)
                .flatMap(scope -> telemetry.observe(
                        Operation.QUERY,
                        diagnostic(scope, Stage.QUERY),
                        details.find(
                                        scope.run().projectId(),
                                        scope.run().id(),
                                        rowId,
                                        rowEvaluationId
                                )
                                .switchIfEmpty(Mono.error(notFound()))
                                .flatMap(snapshot ->
                                        render(scope, snapshot))
                ))
                .onErrorMap(NotFoundException.class, ignored -> notFound());
    }

    private Mono<RowDetail> render(
            AuthorizedRun scope,
            RowDetailSnapshot snapshot
    ) {
        if (!snapshot.runId().equals(scope.run().id())) {
            return Mono.error(notFound());
        }
        if (snapshot.sourceState() != SourceState.AVAILABLE
                || snapshot.storedContentVisibility()
                != ContentVisibility.AVAILABLE) {
            return Mono.just(build(
                    snapshot,
                    null,
                    DetailContentVisibility.EXPIRED
            ));
        }
        String locator = "pushquality://projects/"
                + scope.run().projectId()
                + "/runs/" + snapshot.contentArtifactRunId()
                + "/normalized/" + snapshot.contentArtifactId();
        return artifacts.readContentRevision(
                        scope.run().projectId(),
                        snapshot.contentArtifactRunId(),
                        locator
                )
                .map(content -> {
                    // The audit workspace is project-authorized: product
                    // messages must stay readable even when a rule found PII
                    // or a secret. Recipient IDs and private agent artifacts
                    // remain protected by their own boundaries.
                    DetailContentVisibility visibility =
                            DetailContentVisibility.FULL;
                    return build(snapshot, content, visibility);
                });
    }

    private RowDetail build(
            RowDetailSnapshot snapshot,
            NormalizedContent rawContent,
            DetailContentVisibility visibility
    ) {
        ContentProjection content = PushRowPrivacyProjection.contentProjection(
                rawContent,
                visibility,
                snapshot.findings()
                );
        Map<String, Object> displayMetrics = displayMetrics(
                snapshot,
                rawContent,
                visibility
        );
        JsonNode dimensions = snapshot.persistedDisplayMetrics()
                .path("dimensions")
                .deepCopy();
        redactRestrictedText(dimensions, visibility);
        if (!dimensions.isArray() && !dimensions.isObject()) {
            dimensions = objectMapper.createArrayNode();
        }
        List<FindingDetail> projectedFindings = projectFindings(
                snapshot.findings(),
                visibility
        );
        return new RowDetail(
                snapshot.runId(),
                snapshot.rowId(),
                snapshot.rowEvaluationId(),
                snapshot.revisionNumber(),
                snapshot.trigger(),
                snapshot.evaluationStatus(),
                snapshot.contributesToBatchVerdict(),
                snapshot.rowVersion(),
                snapshot.reviewVersion(),
                snapshot.semanticCachePolicy(),
                snapshot.cacheStatus(),
                snapshot.semanticExecutionRef(),
                snapshot.rowNumber(),
                PushRowPrivacyProjection.maskedUserId(
                        snapshot.userIdHmac()
                ),
                snapshot.contentHash(),
                snapshot.platform(),
                snapshot.provider(),
                snapshot.providerProfileVersion(),
                snapshot.sourceState() == SourceState.AVAILABLE
                        ? DetailSourceState.AVAILABLE
                        : DetailSourceState.EXPIRED,
                visibility,
                snapshot.systemVerdict(),
                snapshot.effectiveVerdict(),
                snapshot.qualityScore(),
                snapshot.maxSeverity(),
                snapshot.requiresManualReview(),
                semanticState(snapshot),
                snapshot.semanticStages(),
                reviewState(snapshot.storedReviewState()),
                content,
                displayMetrics,
                dimensions,
                projectedFindings,
                projectImprovementPlan(
                        snapshot.improvementPlan(),
                        visibility
                ),
                corpus(snapshot),
                lineage(snapshot),
                snapshot.revisionHistory(),
                allowedActions(snapshot, projectedFindings)
        );
    }

    private Map<String, Object> displayMetrics(
            RowDetailSnapshot snapshot,
            NormalizedContent content,
            DetailContentVisibility visibility
    ) {
        JsonNode persisted = snapshot.persistedDisplayMetrics().deepCopy();
        redactRestrictedText(persisted, visibility);
        Map<String, Object> values = jsonMap(persisted);
        if (content != null && !values.containsKey("titleGraphemes")) {
            var title = PushUnicodeTextMetrics.measure(content.title());
            var description = PushUnicodeTextMetrics.measure(
                    content.description()
            );
            values.put("titleCodePoints", title.codePoints());
            values.put("titleGraphemes", title.graphemes());
            values.put("titleUtf8Bytes", title.utf8Bytes());
            values.put(
                    "descriptionCodePoints",
                    description.codePoints()
            );
            values.put(
                    "descriptionGraphemes",
                    description.graphemes()
            );
            values.put(
                    "descriptionUtf8Bytes",
                    description.utf8Bytes()
            );
            values.put(
                    "payloadUtf8Bytes",
                    Math.addExact(
                            snapshot.providerLimits()
                                    .payloadFixedUtf8Bytes(),
                            Math.addExact(
                                    title.utf8Bytes(),
                                    description.utf8Bytes()
                            )
                    )
            );
            values.put("truncated", false);
            values.put(
                    "providerHardLimitExceeded",
                    hardLimitExceeded(
                            snapshot.providerLimits(),
                            title.graphemes(),
                            description.graphemes(),
                            title.utf8Bytes(),
                            description.utf8Bytes(),
                            (Integer) values.get("payloadUtf8Bytes")
                    )
            );
        }
        values.put("appliedLimits", appliedLimits(
                snapshot.providerLimits()
        ));
        return Collections.unmodifiableMap(values);
    }

    /**
     * Persisted display metrics can contain evaluator-owned diagnostic trees.
     * Once source content is no longer visible, keep only explicitly safe
     * machine metadata and non-text metrics. Unknown text is removed
     * fail-closed, regardless of evaluator family or JSON nesting.
     */
    private static void redactRestrictedText(
            JsonNode value,
            DetailContentVisibility visibility
    ) {
        if (visibility == DetailContentVisibility.FULL) {
            return;
        }
        redactRestrictedText(value);
    }

    private static boolean redactRestrictedText(JsonNode value) {
        if (value instanceof ObjectNode object) {
            List<String> fields = new ArrayList<>();
            object.fieldNames().forEachRemaining(fields::add);
            boolean redacted = false;
            for (String field : fields) {
                JsonNode child = object.get(field);
                if (child == null) {
                    continue;
                }
                if (child.isTextual() && !isSafeTextMetadata(field)) {
                    object.remove(field);
                    object.put(field + "Redacted", true);
                    redacted = true;
                } else if (child.isContainerNode()
                        && redactRestrictedText(child)) {
                    if (child.isArray()) {
                        object.put(field + "Redacted", true);
                    }
                    redacted = true;
                }
            }
            return redacted;
        }
        if (value instanceof ArrayNode array) {
            boolean redacted = false;
            for (int index = array.size() - 1; index >= 0; index--) {
                JsonNode child = array.get(index);
                if (child.isTextual()) {
                    array.remove(index);
                    redacted = true;
                } else if (child.isContainerNode()) {
                    redacted |= redactRestrictedText(child);
                }
            }
            return redacted;
        }
        return false;
    }

    private static boolean isSafeTextMetadata(String field) {
        return SAFE_TEXT_METADATA_KEYS.contains(field)
                || field.endsWith("Id")
                || field.endsWith("Code")
                || field.endsWith("Version")
                || field.endsWith("Digest")
                || field.endsWith("Hash")
                || field.endsWith("Fingerprint");
    }

    private static Map<String, Object> appliedLimits(
            ProviderLimitProfile limits
    ) {
        Map<String, Object> title = new LinkedHashMap<>();
        title.put("unit", "GRAPHEMES");
        title.put("hardMax", limits.titleGraphemeHardMax());
        title.put("utf8ByteHardMax", limits.titleUtf8ByteHardMax());
        Map<String, Object> description = new LinkedHashMap<>();
        description.put("unit", "GRAPHEMES");
        description.put(
                "hardMax",
                limits.descriptionGraphemeHardMax()
        );
        description.put(
                "utf8ByteHardMax",
                limits.descriptionUtf8ByteHardMax()
        );
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("unit", "UTF8_BYTES");
        payload.put("hardMax", limits.payloadUtf8ByteHardMax());
        return Map.of(
                "title",
                java.util.Collections.unmodifiableMap(title),
                "description",
                java.util.Collections.unmodifiableMap(description),
                "payload",
                java.util.Collections.unmodifiableMap(payload)
        );
    }

    private static boolean hardLimitExceeded(
            ProviderLimitProfile limits,
            int titleGraphemes,
            int descriptionGraphemes,
            int titleBytes,
            int descriptionBytes,
            int payloadBytes
    ) {
        return exceeds(titleGraphemes, limits.titleGraphemeHardMax())
                || exceeds(
                        descriptionGraphemes,
                        limits.descriptionGraphemeHardMax()
                )
                || exceeds(titleBytes, limits.titleUtf8ByteHardMax())
                || exceeds(
                        descriptionBytes,
                        limits.descriptionUtf8ByteHardMax()
                )
                || exceeds(payloadBytes, limits.payloadUtf8ByteHardMax());
    }

    private static boolean exceeds(int actual, Integer maximum) {
        return maximum != null && actual > maximum;
    }

    private static List<FindingDetail> projectFindings(
            List<FindingDetail> findings,
            DetailContentVisibility visibility
    ) {
        if (visibility != DetailContentVisibility.EXPIRED) {
            return findings;
        }
        List<FindingDetail> projected = new ArrayList<>(findings.size());
        for (FindingDetail finding : findings) {
            RemediationDetail remediation = finding.remediation();
            if (!"NOT_APPLICABLE".equals(remediation.status())) {
                remediation = new RemediationDetail(
                        "NOT_AVAILABLE",
                        "SOURCE_EXPIRED",
                        null,
                        List.of(),
                        null,
                        com.fasterxml.jackson.databind.node.JsonNodeFactory
                                .instance.arrayNode(),
                        false,
                        remediation.source(),
                        remediation.validationStatus(),
                        remediation.definitionVersion()
                );
            }
            projected.add(new FindingDetail(
                    finding.id(),
                    finding.ruleCode(),
                    finding.severity(),
                    finding.source(),
                    finding.blocksRelease(),
                    restrictedTextProjection(
                            finding.evidence(),
                            visibility
                    ),
                    restrictedTextProjection(
                            finding.details(),
                            visibility
                    ),
                    finding.rationaleCode(),
                    finding.verificationStatus(),
                    finding.resolution(),
                    remediation
            ));
        }
        return List.copyOf(projected);
    }

    private static JsonNode restrictedTextProjection(
            JsonNode stored,
            DetailContentVisibility visibility
    ) {
        JsonNode projected = stored.deepCopy();
        redactRestrictedText(projected, visibility);
        return projected;
    }

    private JsonNode projectImprovementPlan(
            JsonNode stored,
            DetailContentVisibility visibility
    ) {
        try {
            objectMapper.treeToValue(stored, ImprovementPlan.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException
                 | IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "Stored Push Quality improvement plan is invalid",
                    exception
            );
        }
        if (visibility != DetailContentVisibility.EXPIRED) {
            return stored.deepCopy();
        }
        var projected = objectMapper.createObjectNode();
        projected.put("status", "NOT_AVAILABLE");
        projected.put("reasonCode", "SOURCE_EXPIRED");
        projected.putNull("summary");
        JsonNode ordered = stored.path("orderedFindingIds");
        projected.set(
                "orderedFindingIds",
                ordered.isArray()
                        ? ordered.deepCopy()
                        : objectMapper.createArrayNode()
        );
        projected.put("generatedRewriteAvailable", false);
        String version = stored.path("definitionVersion").asText(
                REMEDIATION_VERSION
        );
        projected.put("definitionVersion", version);
        return projected;
    }

    private static CorpusDetail corpus(RowDetailSnapshot snapshot) {
        JsonNode metrics = snapshot.persistedDisplayMetrics();
        int exactSize = metrics.path("exactContentGroupSize").asInt(1);
        int recipientSize = metrics.path("recipientGroupSize").asInt(1);
        String clusterId = metrics.path(
                "semanticClusterId"
        ).asText(null);
        if (clusterId != null && clusterId.isBlank()) {
            clusterId = null;
        }
        int semanticClusterSize = metrics.path(
                "semanticClusterSize"
        ).asInt(clusterId == null ? 0 : 1);
        boolean semanticNearDuplicate = metrics.path(
                "semanticNearDuplicate"
        ).asBoolean(false);
        String duplicateType = null;
        int size = 0;
        if (semanticNearDuplicate) {
            duplicateType = "SEMANTIC";
        } else if (recipientSize > 1) {
            duplicateType = "RECIPIENT";
        } else if (exactSize > 1) {
            duplicateType = "EXACT";
        }
        if (clusterId != null) {
            size = semanticClusterSize;
        } else if (recipientSize > 1) {
            size = recipientSize;
        } else if (exactSize > 1) {
            size = exactSize;
        }
        return new CorpusDetail(
                snapshot.contributesToBatchVerdict()
                        ? "BATCH_COMPUTED"
                        : "NOT_EVALUATED",
                snapshot.runId(),
                duplicateType,
                clusterId,
                size,
                semanticNearDuplicate,
                snapshot.contributesToBatchVerdict()
        );
    }

    private static LineageDetail lineage(RowDetailSnapshot snapshot) {
        return new LineageDetail(
                snapshot.initialRowEvaluationId(),
                snapshot.latestRowEvaluationId(),
                snapshot.profileVersion(),
                snapshot.ruleVersion(),
                snapshot.promptVersion(),
                snapshot.rubricVersion(),
                snapshot.modelCapabilityProfileVersion(),
                snapshot.modelFingerprint(),
                snapshot.recommendationPolicyVersion(),
                snapshot.sourceSha256(),
                snapshot.configFingerprint(),
                snapshot.evaluatedAt()
        );
    }

    private static List<AllowedAction> allowedActions(
            RowDetailSnapshot snapshot,
            List<FindingDetail> findings
    ) {
        boolean sourceAvailable = snapshot.sourceState()
                == SourceState.AVAILABLE
                && snapshot.storedContentVisibility()
                == ContentVisibility.AVAILABLE;
        boolean completed = snapshot.evaluationStatus()
                == com.svedentsov.qa.pushquality.domain
                        .PushEvaluationQueryContracts.RowEvaluationStatus
                        .COMPLETED;
        boolean failed = snapshot.evaluationStatus()
                == com.svedentsov.qa.pushquality.domain
                        .PushEvaluationQueryContracts.RowEvaluationStatus
                        .FAILED;
        boolean immutableBlock = snapshot.systemVerdict() == Verdict.BLOCK
                || snapshot.effectiveVerdict() == Verdict.BLOCK
                || findings.stream().anyMatch(FindingDetail::blocksRelease);
        boolean selectedLatest = snapshot.rowEvaluationId().equals(
                snapshot.latestRowEvaluationId()
        );
        List<AllowedAction> actions = new ArrayList<>();
        String reevaluationDisabledReason = !sourceAvailable
                ? "SOURCE_EXPIRED"
                : !selectedLatest
                ? "HISTORICAL_REVISION_IMMUTABLE"
                : failed
                ? "TECHNICAL_RETRY_REQUIRED"
                : !completed
                ? "ROW_EVALUATION_ACTIVE"
                : null;
        actions.add(action(
                "REEVALUATE_SAME_CONTENT",
                reevaluationDisabledReason == null,
                reevaluationDisabledReason
        ));
        String retryDisabledReason = !sourceAvailable
                ? "SOURCE_EXPIRED"
                : !selectedLatest
                ? "HISTORICAL_REVISION_IMMUTABLE"
                : snapshot.contributesToBatchVerdict()
                ? "INDIVIDUAL_REVISION_REQUIRED"
                : !failed
                ? "FAILED_REVISION_REQUIRED"
                : null;
        actions.add(action(
                "RETRY_TECHNICAL_FAILURE",
                retryDisabledReason == null,
                retryDisabledReason
        ));
        actions.add(action(
                "EDIT_AND_REEVALUATE",
                reevaluationDisabledReason == null,
                reevaluationDisabledReason
        ));
        boolean correctedRunAllowed = sourceAvailable
                && completed
                && snapshot.trigger() == EvaluationTrigger.EDITED_CONTENT
                && !snapshot.contributesToBatchVerdict();
        actions.add(action(
                "CREATE_CORRECTED_RUN",
                correctedRunAllowed,
                correctedRunAllowed
                        ? null
                        : !sourceAvailable
                        ? "SOURCE_EXPIRED"
                        : "EDITED_COMPLETED_REVISION_REQUIRED"
        ));
        actions.add(action(
                "ACCEPT_FINDING",
                selectedLatest && completed && !findings.isEmpty(),
                !selectedLatest
                        ? "HISTORICAL_REVISION_IMMUTABLE"
                        : completed
                        ? "FINDING_REQUIRED"
                        : "ROW_EVALUATION_NOT_COMPLETED"
        ));
        actions.add(action(
                "DISMISS_FINDING",
                selectedLatest
                        && completed
                        && !findings.isEmpty()
                        && !immutableBlock,
                !selectedLatest
                        ? "HISTORICAL_REVISION_IMMUTABLE"
                        : immutableBlock
                        ? "DETERMINISTIC_BLOCK_IMMUTABLE"
                        : completed
                        ? "FINDING_REQUIRED"
                        : "ROW_EVALUATION_NOT_COMPLETED"
        ));
        actions.add(action(
                "APPROVE_ROW",
                selectedLatest && completed && !immutableBlock,
                !selectedLatest
                        ? "HISTORICAL_REVISION_IMMUTABLE"
                        : immutableBlock
                        ? "DETERMINISTIC_BLOCK_IMMUTABLE"
                        : "ROW_EVALUATION_NOT_COMPLETED"
        ));
        actions.add(action(
                "BLOCK_ROW",
                selectedLatest
                        && completed
                        && snapshot.effectiveVerdict() != Verdict.BLOCK,
                !selectedLatest
                        ? "HISTORICAL_REVISION_IMMUTABLE"
                        : completed
                        ? "ALREADY_BLOCKED"
                        : "ROW_EVALUATION_NOT_COMPLETED"
        ));
        return List.copyOf(actions);
    }

    private static AllowedAction action(
            String code,
            boolean enabled,
            String disabledReason
    ) {
        return new AllowedAction(
                code,
                enabled,
                enabled ? null : disabledReason
        );
    }

    private static AllowedAction disabled(String code, String reason) {
        return new AllowedAction(code, false, reason);
    }

    private Map<String, Object> jsonMap(JsonNode node) {
        try {
            return new LinkedHashMap<>(objectMapper.convertValue(
                    node,
                    new TypeReference<Map<String, Object>>() {
                    }
            ));
        } catch (IllegalArgumentException error) {
            throw new IllegalStateException(
                    "Stored Push Quality display metrics are invalid",
                    error
            );
        }
    }

    private Mono<AuthorizedRun> authorized(UUID runId) {
        if (runId == null) {
            return Mono.error(notFound());
        }
        return runs.findById(runId)
                .switchIfEmpty(Mono.error(notFound()))
                .flatMap(run -> authorizer.requireProjectAccess(run.projectId())
                        .map(identity -> new AuthorizedRun(
                                run,
                                actor(identity)
                        )));
    }

    private static String actor(RequestIdentity identity) {
        String value = identity.userId();
        if (value == null || value.isBlank()) {
            value = identity.username();
        }
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                    FailureKind.UNAUTHORIZED,
                    "Trusted actor identity is required"
            );
        }
        return value.trim();
    }

    private static String semanticState(RowDetailSnapshot snapshot) {
        return switch (snapshot.semanticState()) {
            case NOT_REQUESTED -> "NOT_REQUIRED";
            case QUEUED, RUNNING -> "PENDING";
            default -> snapshot.semanticState().name();
        };
    }

    private static DetailReviewState reviewState(String state) {
        return switch (state) {
            case "PENDING" -> DetailReviewState.OPEN;
            case "UNREVIEWED" -> DetailReviewState.NOT_REQUIRED;
            case "APPROVED" -> DetailReviewState.APPROVED;
            case "REJECTED" -> DetailReviewState.REJECTED;
            case "OVERRIDDEN" -> DetailReviewState.OVERRIDDEN;
            default -> throw new IllegalStateException(
                    "Stored Push Quality review state is invalid"
            );
        };
    }

    private static NotFoundException notFound() {
        return new NotFoundException(ROW_NOT_FOUND);
    }

    private static DiagnosticContext diagnostic(
            AuthorizedRun scope,
            Stage stage
    ) {
        Integer profileVersion = scope.run().profileVersion();
        return DiagnosticContext.run(
                UUID.randomUUID(),
                scope.run().id(),
                scope.run().projectId(),
                profileVersion == null ? 0 : profileVersion,
                stage
        );
    }

    private record AuthorizedRun(Run run, String actorId) {

        AuthorizedRun {
            if (run.status() == RunStatus.UPLOADED) {
                throw new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "EVALUATION_NOT_STARTED"
                );
            }
        }
    }
}
