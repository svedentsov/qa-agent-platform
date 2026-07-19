package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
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
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Scope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.AffectedTestResolverPort;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.ImpactRegressionJourneyService;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.AffectedTestSet;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.ChangeImpact;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.CiExecutionCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.DiffSnapshot;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.PrepareCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.RegressionAssessment;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.ScmDiffRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.ServerCiApprovalClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.VerifiedCiReceipt;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionCiGateway;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionImpactAnalyzerPort;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionIntegrity;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionScmPort;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RequiredCapability;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.CI_RUN;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.DIFF_READ;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.IMPACT_ANALYSIS;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.REGRESSION_PLAN;

/** Registers the four durable J2 steps only when their real production dependencies exist. */
@Configuration(proxyBeanMethods = false)
public class J2WorkspaceJourneyExecutorConfiguration {

    @Bean
    @ConditionalOnBean({WorkspaceJourneyContextArtifactReader.class, WorkspaceExecutionArtifactStore.class})
    J2WorkspaceArtifactSupport j2WorkspaceArtifactSupport(
            WorkspaceJourneyContextArtifactReader contextReader,
            WorkspaceExecutionArtifactStore artifactStore,
            ObjectMapper objectMapper
    ) {
        return new J2WorkspaceArtifactSupport(contextReader, artifactStore, objectMapper);
    }

    @Bean
    @ConditionalOnBean({J2WorkspaceArtifactSupport.class, RegressionScmPort.class})
    WorkspaceJourneyCapabilityContracts.Executor j2DiffExecutor(
            J2WorkspaceArtifactSupport support, RegressionScmPort scm
    ) {
        return new J2DiffExecutor(support, scm);
    }

    @Bean
    @ConditionalOnBean({J2WorkspaceArtifactSupport.class, RegressionImpactAnalyzerPort.class,
            AffectedTestResolverPort.class})
    WorkspaceJourneyCapabilityContracts.Executor j2ImpactExecutor(
            J2WorkspaceArtifactSupport support,
            RegressionImpactAnalyzerPort impact,
            AffectedTestResolverPort tests
    ) {
        return new J2ImpactExecutor(support, impact, tests);
    }

    @Bean
    @ConditionalOnBean({J2WorkspaceArtifactSupport.class, ImpactRegressionJourneyService.class})
    WorkspaceJourneyCapabilityContracts.Executor j2PlanExecutor(
            J2WorkspaceArtifactSupport support, ImpactRegressionJourneyService service
    ) {
        return new J2PlanExecutor(support, service);
    }

    @Bean
    @ConditionalOnBean({J2WorkspaceArtifactSupport.class, ImpactRegressionJourneyService.class,
            RegressionCiGateway.class, J2RegressionCiApprovalBoundary.class})
    WorkspaceJourneyCapabilityContracts.Executor j2CiExecutor(
            J2WorkspaceArtifactSupport support,
            ImpactRegressionJourneyService service,
            RegressionCiGateway ciGateway,
            J2RegressionCiApprovalBoundary approvalBoundary
    ) {
        return new J2CiExecutor(support, service, ciGateway, approvalBoundary);
    }
}

/** Exact post-plan user approval boundary. Its production adapter owns pause/resume semantics. */
interface J2RegressionCiApprovalBoundary {

    Mono<ServerCiApprovalClaim> authorize(AuthorizationCommand command);

    record AuthorizationCommand(
            UUID workspaceId,
            UUID runId,
            UUID ciStepId,
            UUID ciRequestId,
            String ciIdempotencyKey,
            Scope scope,
            String scopeHash,
            RegressionAssessment assessment,
            String ciConfigurationHash
    ) {
        public AuthorizationCommand {
            Objects.requireNonNull(workspaceId, "workspaceId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(ciStepId, "ciStepId");
            Objects.requireNonNull(ciRequestId, "ciRequestId");
            if (ciIdempotencyKey == null || ciIdempotencyKey.isBlank()
                    || ciIdempotencyKey.length() > 160) {
                throw new IllegalArgumentException("J2_CI_APPROVAL_IDEMPOTENCY_KEY_INVALID");
            }
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(assessment, "assessment");
            if (!workspaceId.equals(assessment.workspaceId())
                    || !runId.equals(assessment.journeyId())) {
                throw new IllegalArgumentException("J2_CI_APPROVAL_ASSESSMENT_BINDING_INVALID");
            }
            if (scopeHash == null || !scopeHash.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("J2_CI_APPROVAL_SCOPE_HASH_INVALID");
            }
            if (ciConfigurationHash == null || !ciConfigurationHash.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("J2_CI_APPROVAL_CONFIGURATION_HASH_INVALID");
            }
        }
    }
}

abstract class AbstractJ2Executor implements WorkspaceJourneyCapabilityContracts.Executor {
    final J2WorkspaceArtifactSupport support;
    private final Binding binding;

    AbstractJ2Executor(J2WorkspaceArtifactSupport support, RequiredCapability capability, String id) {
        this.support = Objects.requireNonNull(support, "support");
        this.binding = new Binding(capability.id(), capability.version(), capability.type(), id);
    }

    @Override public final Binding binding() { return binding; }

    final Result result(Command command, String summary, Map<String, Object> artifacts) {
        if (!artifacts.keySet().equals(new LinkedHashSet<>(command.expectedArtifacts()))) {
            throw failed("J2_EXECUTOR_ARTIFACT_CONTRACT_INVALID");
        }
        String evidenceHash = support.hash(artifacts);
        Map<String, Object> checks = new LinkedHashMap<>();
        command.requiredChecks().forEach(check -> checks.put(check, Map.of(
                "status", "PASSED", "evidenceHash", evidenceHash,
                "executorId", binding.executorId())));
        return new Result(summary, artifacts, checks);
    }

    final WorkspaceJourneyCapabilityUnavailableException failed(String code) {
        return new WorkspaceJourneyCapabilityUnavailableException(
                binding.capabilityId(), code, AgentTaskExecutionHandler.Disposition.FAILED);
    }

    final WorkspaceJourneyCapabilityUnavailableException notEvaluated(String code) {
        return new WorkspaceJourneyCapabilityUnavailableException(
                binding.capabilityId(), code, AgentTaskExecutionHandler.Disposition.NOT_EVALUATED);
    }
}

final class J2DiffExecutor extends AbstractJ2Executor {
    private final RegressionScmPort scm;

    J2DiffExecutor(J2WorkspaceArtifactSupport support, RegressionScmPort scm) {
        super(support, DIFF_READ, "j2-exact-git-diff-v1");
        this.scm = Objects.requireNonNull(scm, "scm");
    }

    @Override public Mono<Result> execute(Command command) {
        return support.changeSet(command).flatMap(context -> scm.freeze(new ScmDiffRequest(
                        command.workspaceId(), context.repositoryId(), context.baseRef(),
                        context.baseCommit(), context.headRef(), context.headCommit(),
                        context.evidenceHash(), context.observedAt()))
                .switchIfEmpty(Mono.error(failed("J2_SCM_SNAPSHOT_MISSING")))
                .map(diff -> {
                    support.requireDiff(command, context, diff);
                    return result(command, "Exact Git commits and their diff were frozen.",
                            support.artifacts("j2.resolved-diff",
                                    new J2ResolvedDiffArtifact(
                                            "j2-resolved-diff-v1", context.evidenceHash(), diff)));
                }));
    }
}

final class J2ImpactExecutor extends AbstractJ2Executor {
    private final RegressionImpactAnalyzerPort impactAnalyzer;
    private final AffectedTestResolverPort testResolver;

    J2ImpactExecutor(
            J2WorkspaceArtifactSupport support,
            RegressionImpactAnalyzerPort impactAnalyzer,
            AffectedTestResolverPort testResolver
    ) {
        super(support, IMPACT_ANALYSIS, "j2-impact-and-test-mapping-v1");
        this.impactAnalyzer = Objects.requireNonNull(impactAnalyzer, "impactAnalyzer");
        this.testResolver = Objects.requireNonNull(testResolver, "testResolver");
    }

    @Override public Mono<Result> execute(Command command) {
        return support.parent(command, "j2.resolved-diff", J2ResolvedDiffArtifact.class)
                .flatMap(source -> impactAnalyzer.analyze(source.diff())
                        .switchIfEmpty(Mono.error(failed("J2_CHANGE_IMPACT_MISSING")))
                        .flatMap(impact -> testResolver.resolve(source.diff(), impact)
                                .switchIfEmpty(Mono.error(failed("J2_AFFECTED_TEST_SET_MISSING")))
                                .map(tests -> {
                                    support.requireImpact(source.diff(), impact, tests);
                                    return result(command,
                                            "Changed areas and existing affected tests were linked.",
                                            support.artifacts(
                                                    "j2.change-impact", new J2ImpactArtifact(
                                                            "j2-change-impact-v1", source.contextEvidenceHash(),
                                                            source.diff(), impact),
                                                    "j2.affected-test-set", new J2AffectedTestsArtifact(
                                                            "j2-affected-test-set-v1", tests)));
                                })));
    }
}

final class J2PlanExecutor extends AbstractJ2Executor {
    private final ImpactRegressionJourneyService service;

    J2PlanExecutor(J2WorkspaceArtifactSupport support, ImpactRegressionJourneyService service) {
        super(support, REGRESSION_PLAN, "j2-regression-plan-v1");
        this.service = Objects.requireNonNull(service, "service");
    }

    @Override public Mono<Result> execute(Command command) {
        return Mono.zip(
                support.parent(command, "j2.change-impact", J2ImpactArtifact.class),
                support.parent(command, "j2.affected-test-set", J2AffectedTestsArtifact.class)
        ).flatMap(tuple -> {
            J2ImpactArtifact impact = tuple.getT1();
            AffectedTestSet tests = tuple.getT2().tests();
            PrepareCommand prepare = new PrepareCommand(
                    command.runId(), command.workspaceId(), impact.diff().repositoryId(),
                    impact.diff().base().ref(), impact.diff().base().commitHash(),
                    impact.diff().head().ref(), impact.diff().head().commitHash(),
                    impact.contextEvidenceHash(), "j2-plan-" + command.stepId(),
                    impact.diff().observedAt());
            return service.prepareVerified(prepare, impact.diff(), impact.impact(), tests);
        }).map(assessment -> {
            RegressionIntegrity.requireAssessment(assessment);
            String summary = assessment.plan().status() == RegressionContracts.PlanStatus.READY
                    ? "A reproducible prioritized regression plan was persisted."
                    : "Regression plan is NOT_EVALUATED: " + assessment.plan().reasonCode();
            return result(command, summary,
                    support.artifacts("j2.regression-plan",
                            new J2PlanArtifact("j2-regression-plan-v1", assessment)));
        });
    }
}

final class J2CiExecutor extends AbstractJ2Executor {
    private final ImpactRegressionJourneyService service;
    private final RegressionCiGateway ciGateway;
    private final J2RegressionCiApprovalBoundary approvalBoundary;

    J2CiExecutor(
            J2WorkspaceArtifactSupport support,
            ImpactRegressionJourneyService service,
            RegressionCiGateway ciGateway,
            J2RegressionCiApprovalBoundary approvalBoundary
    ) {
        super(support, CI_RUN, "j2-local-gradle-ci-v1");
        this.service = Objects.requireNonNull(service, "service");
        this.ciGateway = Objects.requireNonNull(ciGateway, "ciGateway");
        this.approvalBoundary = Objects.requireNonNull(approvalBoundary, "approvalBoundary");
    }

    @Override public Mono<Result> execute(Command command) {
        return support.parent(command, "j2.regression-plan", J2PlanArtifact.class)
                .flatMap(plan -> {
                    RegressionAssessment assessment = plan.assessment();
                    RegressionIntegrity.requireAssessment(assessment);
                    if (assessment.plan().status() != RegressionContracts.PlanStatus.READY) {
                        throw notEvaluated(assessment.plan().reasonCode());
                    }
                    String scopeHash = command.authority()
                            .orElseThrow(() -> new SecurityException(
                                    "J2_CI_APPROVAL_AUTHORITY_MISSING"))
                            .scopeHash();
                    String configurationHash = ciGateway.configurationHash();
                    UUID ciRequestId = support.stableUuid(
                            command.runId(), command.stepId(), "ci-request");
                    String ciIdempotencyKey = "j2-ci-" + command.stepId();
                    var approvalRequest = new J2RegressionCiApprovalBoundary.AuthorizationCommand(
                            command.workspaceId(), command.runId(), command.stepId(), ciRequestId,
                            ciIdempotencyKey, command.scope(), scopeHash, assessment, configurationHash);
                    Mono<ServerCiApprovalClaim> authorization = approvalBoundary.authorize(approvalRequest);
                    if (authorization == null) {
                        return Mono.error(failed("J2_CI_APPROVAL_BOUNDARY_INVALID"));
                    }
                    return authorization
                            .switchIfEmpty(Mono.error(failed("J2_CI_APPROVAL_MISSING")))
                            .flatMap(claim -> {
                                Instant requestedAt = claim.approvedAt().isAfter(assessment.createdAt())
                                        ? claim.approvedAt() : assessment.createdAt();
                                CiExecutionCommand execute = new CiExecutionCommand(
                                        assessment.journeyId(),
                                        ciRequestId,
                                        support.stableUuid(command.runId(), command.stepId(), "ci-receipt"),
                                        command.stepId(), ciIdempotencyKey, scopeHash, configurationHash,
                                        assessment, claim, requestedAt);
                                return service.executeCi(execute);
                            });
                }).map(receipt -> {
                    RegressionIntegrity.requireCiReceipt(receipt);
                    if (receipt.outcome() != RegressionContracts.CiOutcome.SUCCEEDED
                            || receipt.exitCode() != 0) {
                        throw failed("J2_CI_RUN_NOT_SUCCESSFUL");
                    }
                    return result(command, "The exact selected test set was executed and verified.",
                            support.artifacts("j2.ci-run-receipt",
                                    new J2CiReceiptArtifact("j2-ci-run-receipt-v1", receipt)));
                });
    }
}

final class J2WorkspaceArtifactSupport {
    private static final Set<String> OUTER_FIELDS = Set.of(
            "schemaVersion", "artifactType", "summary", "value");
    private final WorkspaceJourneyContextArtifactReader contextReader;
    private final WorkspaceExecutionArtifactStore artifactStore;
    private final ObjectMapper mapper;

    J2WorkspaceArtifactSupport(
            WorkspaceJourneyContextArtifactReader contextReader,
            WorkspaceExecutionArtifactStore artifactStore,
            ObjectMapper objectMapper
    ) {
        this.contextReader = Objects.requireNonNull(contextReader, "contextReader");
        this.artifactStore = Objects.requireNonNull(artifactStore, "artifactStore");
        ObjectMapper source = objectMapper == null
                ? new ObjectMapper().findAndRegisterModules() : objectMapper;
        this.mapper = source.copy().findAndRegisterModules()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature())
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    }

    Mono<WorkspaceJourneyChangeSetContext> changeSet(Command command) {
        List<ContextReference> references = command.authority()
                .orElseThrow(() -> new SecurityException("J2_CHANGE_SET_AUTHORITY_MISSING"))
                .contextReferences().stream()
                .filter(reference -> "CHANGE_SET".equals(reference.kind())).toList();
        if (references.size() != 1) {
            return Mono.error(new SecurityException("J2_CHANGE_SET_REFERENCE_NOT_EXACT"));
        }
        return contextReader.read(command, references.getFirst()).map(validated -> {
            if (validated.changeSet() == null) {
                throw new SecurityException("J2_CHANGE_SET_PAYLOAD_MISSING");
            }
            return validated.changeSet();
        });
    }

    <T> Mono<T> parent(Command command, String artifactType, Class<T> type) {
        List<ParentArtifactReference> references = command.parentArtifacts().references().stream()
                .filter(reference -> artifactType.equals(reference.artifactType())).toList();
        if (references.size() != 1) {
            return Mono.error(new SecurityException("J2_PARENT_ARTIFACT_NOT_EXACT:" + artifactType));
        }
        ParentArtifactReference reference = references.getFirst();
        return artifactStore.find(reference.artifactId())
                .switchIfEmpty(Mono.error(new SecurityException("J2_PARENT_ARTIFACT_MISSING")))
                .map(stored -> {
                WorkspaceJourneyParentArtifactProvenance.requireExact(
                        command, reference, stored,
                        "J2_PARENT_ARTIFACT_PROVENANCE_MISMATCH");
                    return decode(stored.payloadJson(), artifactType, type);
                });
    }

    private <T> T decode(String json, String artifactType, Class<T> type) {
        try {
            JsonNode root = mapper.readTree(json);
            if (root == null || !root.isObject() || !fields(root).equals(OUTER_FIELDS)
                    || !"workspace-step-artifact-v1".equals(root.path("schemaVersion").asText())
                    || !artifactType.equals(root.path("artifactType").asText())
                    || !root.path("summary").isTextual() || root.path("summary").asText().isBlank()
                    || !root.path("value").isObject()) {
                throw new SecurityException("J2_PARENT_ARTIFACT_SHAPE_INVALID");
            }
            return mapper.treeToValue(root.path("value"), type);
        } catch (SecurityException error) {
            throw error;
        } catch (Exception error) {
            SecurityException rejected = new SecurityException("J2_PARENT_ARTIFACT_DECODING_FAILED");
            rejected.initCause(error);
            throw rejected;
        }
    }

    void requireDiff(
            Command command,
            WorkspaceJourneyChangeSetContext context,
            DiffSnapshot diff
    ) {
        if (!RegressionHashing.diffSnapshotHash(diff).equals(diff.snapshotHash())
                || !diff.workspaceId().equals(command.workspaceId())
                || !diff.repositoryId().equals(context.repositoryId())
                || !diff.base().ref().equals(context.baseRef())
                || !diff.base().commitHash().equals(context.baseCommit())
                || !diff.head().ref().equals(context.headRef())
                || !diff.head().commitHash().equals(context.headCommit())
                || diff.observedAt().isBefore(context.observedAt())
                || diff.evidence().stream().noneMatch(evidence -> evidence.verified()
                    && evidence.kind() == RegressionContracts.EvidenceKind.SCM_DIFF
                    && evidence.contentHash().equals(diff.diffHash()))
                || diff.evidence().stream().noneMatch(evidence -> evidence.verified()
                    && evidence.kind() == RegressionContracts.EvidenceKind.SCM_DIFF
                    && evidence.contentHash().equals(context.evidenceHash()))) {
            throw new SecurityException("J2_DIFF_CONTEXT_BINDING_INVALID");
        }
    }

    void requireImpact(DiffSnapshot diff, ChangeImpact impact, AffectedTestSet tests) {
        if (!RegressionHashing.diffSnapshotHash(diff).equals(diff.snapshotHash())
                || !impact.diffSnapshotHash().equals(diff.snapshotHash())
                || !RegressionHashing.impactHash(impact).equals(impact.impactHash())
                || !tests.diffSnapshotHash().equals(diff.snapshotHash())
                || !tests.impactHash().equals(impact.impactHash())
                || !RegressionHashing.affectedTestSetHash(tests).equals(tests.testSetHash())) {
            throw new SecurityException("J2_IMPACT_ARTIFACT_INTEGRITY_INVALID");
        }
        Set<String> changedPaths = diff.changedFiles().stream()
                .map(RegressionContracts.ChangedFile::path).collect(java.util.stream.Collectors.toSet());
        if (impact.targets().stream().flatMap(target -> target.changedPaths().stream())
                    .anyMatch(path -> !changedPaths.contains(path))
                || impact.unknownAreas().stream().flatMap(area -> area.changedPaths().stream())
                    .anyMatch(path -> !changedPaths.contains(path))) {
            throw new SecurityException("J2_IMPACT_PATH_OUTSIDE_DIFF");
        }
        Set<String> targetIds = impact.targets().stream().map(RegressionContracts.ImpactTarget::targetId)
                .collect(java.util.stream.Collectors.toSet());
        if (tests.tests().stream().flatMap(test -> test.impactTargetIds().stream())
                .anyMatch(id -> !targetIds.contains(id))) {
            throw new SecurityException("J2_AFFECTED_TEST_TARGET_UNKNOWN");
        }
    }

    Map<String, Object> artifacts(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (pairs == null || pairs.length == 0 || pairs.length % 2 != 0) {
            throw new IllegalArgumentException("J2 artifact pairs are invalid");
        }
        for (int index = 0; index < pairs.length; index += 2) {
            String key = Objects.toString(pairs[index], "");
            @SuppressWarnings("unchecked")
            Map<String, Object> value = mapper.convertValue(
                    Objects.requireNonNull(pairs[index + 1], "artifact value"), LinkedHashMap.class);
            if (result.put(key, value) != null) throw new IllegalArgumentException("J2 artifact duplicated");
        }
        return Map.copyOf(result);
    }

    String hash(Object value) {
        try {
            return sha256(mapper.writeValueAsBytes(value));
        } catch (Exception error) {
            throw new IllegalArgumentException("J2 evidence encoding failed", error);
        }
    }

    UUID stableUuid(Object... coordinates) {
        String canonical = "j2-deterministic-id-v1\n" + java.util.Arrays.stream(coordinates)
                .map(value -> Objects.toString(value, "<null>"))
                .reduce("", (left, right) -> left + right + '\0');
        return UUID.nameUUIDFromBytes(canonical.getBytes(StandardCharsets.UTF_8));
    }

    private Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }

    private String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}

record J2ResolvedDiffArtifact(String schemaVersion, String contextEvidenceHash, DiffSnapshot diff) {
    J2ResolvedDiffArtifact {
        if (!"j2-resolved-diff-v1".equals(schemaVersion)) throw new IllegalArgumentException("J2_DIFF_SCHEMA_INVALID");
        if (contextEvidenceHash == null || !contextEvidenceHash.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("J2_CONTEXT_EVIDENCE_HASH_INVALID");
        Objects.requireNonNull(diff, "diff");
    }
}

record J2ImpactArtifact(
        String schemaVersion,
        String contextEvidenceHash,
        DiffSnapshot diff,
        ChangeImpact impact
) {
    J2ImpactArtifact {
        if (!"j2-change-impact-v1".equals(schemaVersion)) throw new IllegalArgumentException("J2_IMPACT_SCHEMA_INVALID");
        if (contextEvidenceHash == null || !contextEvidenceHash.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("J2_CONTEXT_EVIDENCE_HASH_INVALID");
        Objects.requireNonNull(diff, "diff");
        Objects.requireNonNull(impact, "impact");
    }
}

record J2AffectedTestsArtifact(String schemaVersion, AffectedTestSet tests) {
    J2AffectedTestsArtifact {
        if (!"j2-affected-test-set-v1".equals(schemaVersion)) throw new IllegalArgumentException("J2_TEST_SET_SCHEMA_INVALID");
        Objects.requireNonNull(tests, "tests");
    }
}

record J2PlanArtifact(String schemaVersion, RegressionAssessment assessment) {
    J2PlanArtifact {
        if (!"j2-regression-plan-v1".equals(schemaVersion)) throw new IllegalArgumentException("J2_PLAN_SCHEMA_INVALID");
        Objects.requireNonNull(assessment, "assessment");
    }
}

record J2CiReceiptArtifact(String schemaVersion, VerifiedCiReceipt receipt) {
    J2CiReceiptArtifact {
        if (!"j2-ci-run-receipt-v1".equals(schemaVersion)) throw new IllegalArgumentException("J2_CI_RECEIPT_SCHEMA_INVALID");
        Objects.requireNonNull(receipt, "receipt");
    }
}
