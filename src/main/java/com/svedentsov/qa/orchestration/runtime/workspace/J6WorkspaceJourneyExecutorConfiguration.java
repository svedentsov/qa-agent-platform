package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.AllowedEnvironmentContext;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.DataSchemaContext;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.PrivacyPolicyContext;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Binding;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ContextReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Result;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataBinder;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.ApprovalClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.AssessCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.CleanupCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.CleanupRecord;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.IssueCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.IssuedDataset;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.LifecycleDecision;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.PreparePlanCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.ProvisionCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.ProvisionedDataset;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.Scope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.TestDataPlan;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataEvidenceVerifier;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataFailureCode;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataJourneyException;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataJourneyRepository;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataJourneyService;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataMaterializer;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataStorage;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataValidator;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RequiredCapability;
import com.svedentsov.qa.orchestration.runtime.workspace.testdata.local.J6LocalTestDataControl;
import com.svedentsov.qa.orchestration.runtime.workspace.testdata.local.J6LocalTestDataControl.CleanupAuthorization;
import com.svedentsov.qa.orchestration.runtime.workspace.testdata.local.J6LocalTestDataControl.VerifiedSpecification;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.DATA_CLEANUP;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.TEST_DATA_ASSESS;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.TEST_DATA_ISSUE;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.TEST_DATA_PLAN;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.TEST_DATA_PROVISION;

/** Подключает пять обязательных шагов J6 к общему выполнению J8. */
@Configuration(proxyBeanMethods = false)
public class J6WorkspaceJourneyExecutorConfiguration {

    @Bean
    @ConditionalOnMissingBean(TestDataHashing.class)
    TestDataHashing j6TestDataHashing(ObjectMapper objectMapper) {
        return new TestDataHashing(objectMapper);
    }

    @Bean
    @ConditionalOnBean({
            TestDataEvidenceVerifier.class,
            TestDataMaterializer.class,
            TestDataValidator.class,
            TestDataStorage.class,
            TestDataBinder.class,
            TestDataJourneyRepository.class,
            TestDataHashing.class
    })
    @ConditionalOnMissingBean(TestDataJourneyService.class)
    TestDataJourneyService j6TestDataJourneyService(
            TestDataEvidenceVerifier evidenceVerifier,
            TestDataMaterializer materializer,
            TestDataValidator validator,
            TestDataStorage storage,
            TestDataBinder binder,
            TestDataJourneyRepository repository,
            TestDataHashing hashing
    ) {
        return new TestDataJourneyService(
                evidenceVerifier, materializer, validator, storage, binder, repository, hashing);
    }

    @Bean
    @ConditionalOnBean({
            WorkspaceJourneyContextArtifactReader.class,
            WorkspaceExecutionArtifactStore.class,
            J6LocalTestDataControl.class
    })
    J6WorkspaceArtifactSupport j6WorkspaceArtifactSupport(
            WorkspaceJourneyContextArtifactReader contextReader,
            WorkspaceExecutionArtifactStore artifactStore,
            J6LocalTestDataControl control,
            ObjectMapper objectMapper,
            TestDataHashing hashing
    ) {
        return new J6WorkspaceArtifactSupport(
                contextReader, artifactStore, control, objectMapper, hashing);
    }

    @Bean
    @ConditionalOnBean({J6WorkspaceArtifactSupport.class, TestDataJourneyService.class})
    WorkspaceJourneyCapabilityContracts.Executor j6PlanExecutor(
            J6WorkspaceArtifactSupport support,
            TestDataJourneyService service
    ) {
        return new J6PlanExecutor(support, service);
    }

    @Bean
    @ConditionalOnBean({J6WorkspaceArtifactSupport.class, TestDataJourneyService.class})
    WorkspaceJourneyCapabilityContracts.Executor j6ProvisionExecutor(
            J6WorkspaceArtifactSupport support,
            TestDataJourneyService service
    ) {
        return new J6ProvisionExecutor(support, service);
    }

    @Bean
    @ConditionalOnBean({J6WorkspaceArtifactSupport.class, TestDataJourneyService.class})
    WorkspaceJourneyCapabilityContracts.Executor j6IssueExecutor(
            J6WorkspaceArtifactSupport support,
            TestDataJourneyService service
    ) {
        return new J6IssueExecutor(support, service);
    }

    @Bean
    @ConditionalOnBean({J6WorkspaceArtifactSupport.class, TestDataJourneyService.class})
    WorkspaceJourneyCapabilityContracts.Executor j6CleanupExecutor(
            J6WorkspaceArtifactSupport support,
            TestDataJourneyService service
    ) {
        return new J6CleanupExecutor(support, service);
    }

    @Bean
    @ConditionalOnBean({J6WorkspaceArtifactSupport.class, TestDataJourneyService.class})
    WorkspaceJourneyCapabilityContracts.Executor j6AssessExecutor(
            J6WorkspaceArtifactSupport support,
            TestDataJourneyService service
    ) {
        return new J6AssessExecutor(support, service);
    }
}

abstract class AbstractJ6Executor implements WorkspaceJourneyCapabilityContracts.Executor {
    final J6WorkspaceArtifactSupport support;
    private final Binding binding;

    AbstractJ6Executor(
            J6WorkspaceArtifactSupport support,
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
            throw failed("J6_EXECUTOR_ARTIFACT_CONTRACT_INVALID");
        }
        String evidenceHash = support.hash(artifacts);
        Map<String, Object> checks = new LinkedHashMap<>();
        command.requiredChecks().forEach(check -> checks.put(check, Map.of(
                "status", "PASSED",
                "evidenceHash", evidenceHash,
                "executorId", binding.executorId())));
        return new Result(summary, artifacts, checks);
    }

    final <T> Mono<T> guarded(Mono<T> work) {
        return work.onErrorMap(error -> {
            if (error instanceof WorkspaceJourneyCapabilityUnavailableException) {
                return error;
            }
            if (error instanceof TestDataJourneyException journey) {
                AgentTaskExecutionHandler.Disposition disposition = switch (journey.code()) {
                    case SOURCE_FORBIDDEN, POLICY_UNKNOWN, POLICY_REJECTED,
                            APPROVAL_REQUIRED, APPROVAL_UNKNOWN,
                            MATERIALIZATION_UNKNOWN, VALIDATION_UNKNOWN,
                            STORAGE_UNKNOWN, BINDING_UNKNOWN,
                            ISSUANCE_UNKNOWN, CLEANUP_UNKNOWN ->
                            AgentTaskExecutionHandler.Disposition.NOT_EVALUATED;
                    default -> AgentTaskExecutionHandler.Disposition.FAILED;
                };
                return new WorkspaceJourneyCapabilityUnavailableException(
                        binding.capabilityId(), "J6_" + journey.code().name(), disposition);
            }
            WorkspaceJourneyCapabilityUnavailableException mapped = failed(
                    "J6_EXECUTION_FAILED");
            mapped.initCause(error);
            return mapped;
        });
    }

    final WorkspaceJourneyCapabilityUnavailableException failed(String code) {
        return new WorkspaceJourneyCapabilityUnavailableException(
                binding.capabilityId(), code, AgentTaskExecutionHandler.Disposition.FAILED);
    }
}

final class J6PlanExecutor extends AbstractJ6Executor {
    private final TestDataJourneyService service;

    J6PlanExecutor(J6WorkspaceArtifactSupport support, TestDataJourneyService service) {
        super(support, TEST_DATA_PLAN, "j6-verified-synthetic-plan-v1");
        this.service = Objects.requireNonNull(service, "service");
    }

    @Override
    public Mono<Result> execute(Command command) {
        Mono<Result> work = support.contexts(command)
                .flatMap(contexts -> support.scope(command)
                        .flatMap(scope -> support.control().stableRequestedAt(command.stepId(), scope)
                                .flatMap(requestedAt -> prepare(command, contexts, scope, requestedAt))));
        return guarded(work);
    }

    private Mono<Result> prepare(
            Command command,
            J6VerifiedContexts contexts,
            Scope scope,
            Instant requestedAt
    ) {
        UUID planId = support.stableUuid("j6-plan", command.workspaceId(), command.runId());
        DataSchemaContext schema = contexts.dataSchema();
        PreparePlanCommand prepare = new PreparePlanCommand(
                planId,
                command.runId(),
                support.stableUuid("j6-policy-verification", planId),
                scope,
                schema.purpose(),
                schema.strategy(),
                schema.sourceClass(),
                schema.sensitivity(),
                schema.sourceSnapshotHash(),
                schema.schemaHash(),
                schema.constraintsHash(),
                schema.requestedRows(),
                schema.deterministicSeed(),
                schema.storageClass(),
                schema.mutationMode(),
                schema.retentionSeconds(),
                contexts.privacyPolicy().policy(),
                support.requester(command),
                "j6-plan-" + command.runId(),
                requestedAt);
        String policyActionHash = support.hashing().policyActionHash(prepare);
        String policyClaimHash = support.hashing().claimHash(prepare.policyClaim());
        VerifiedSpecification specification = new VerifiedSpecification(
                planId, scope, schema, contexts.privacyPolicy(), contexts.allowedEnvironment(),
                contexts.schemaArtifactHash(), contexts.policyArtifactHash(),
                contexts.environmentArtifactHash(), contexts.authorityHash(),
                policyActionHash, policyClaimHash, requestedAt);
        return support.control().registerSpecification(specification)
                .then(service.prepare(prepare))
                .map(plan -> result(command,
                        "Схема, политика приватности и изолированная среда повторно проверены и связаны с планом.",
                        support.artifacts("j6.test-data-plan", new J6PlanArtifact(
                                "j6-test-data-plan-v1", plan, schema,
                                contexts.allowedEnvironment(), contexts.authorityHash()))));
    }
}

final class J6ProvisionExecutor extends AbstractJ6Executor {
    private final TestDataJourneyService service;

    J6ProvisionExecutor(J6WorkspaceArtifactSupport support, TestDataJourneyService service) {
        super(support, TEST_DATA_PROVISION, "j6-postgres-encrypted-provision-v1");
        this.service = Objects.requireNonNull(service, "service");
    }

    @Override
    public Mono<Result> execute(Command command) {
        Mono<Result> work = support.parent(
                        command, "j6.test-data-plan", J6PlanArtifact.class)
                .flatMap(parent -> support.control().stableRequestedAt(
                                command.stepId(), parent.plan().envelope().scope())
                        .flatMap(requestedAt -> {
                            UUID datasetId = support.stableUuid(
                                    "j6-dataset", command.workspaceId(), command.runId());
                            ProvisionCommand provision = new ProvisionCommand(
                                    support.stableUuid("j6-provision-document", command.runId()),
                                    datasetId,
                                    support.stableUuid("j6-materialization-verification", command.runId()),
                                    support.stableUuid("j6-validation-verification", command.runId()),
                                    support.stableUuid("j6-storage-verification", command.runId()),
                                    support.stableUuid("j6-provision-approval-verification", command.runId()),
                                    parent.plan(), Optional.empty(), support.requester(command),
                                    "j6-provision-" + command.runId(), requestedAt);
                            return service.provision(provision).map(created -> result(command,
                                    "Синтетические данные созданы, отдельно проверены и сохранены в PostgreSQL в зашифрованном виде.",
                                    support.artifacts("j6.provision-receipt", new J6ProvisionArtifact(
                                            "j6-provision-receipt-v1", parent, created))));
                        }));
        return guarded(work);
    }
}

final class J6IssueExecutor extends AbstractJ6Executor {
    private final TestDataJourneyService service;

    J6IssueExecutor(J6WorkspaceArtifactSupport support, TestDataJourneyService service) {
        super(support, TEST_DATA_ISSUE, "j6-exact-binding-and-limited-issuance-v1");
        this.service = Objects.requireNonNull(service, "service");
    }

    @Override
    public Mono<Result> execute(Command command) {
        Mono<Result> work = support.parent(
                        command, "j6.provision-receipt", J6ProvisionArtifact.class)
                .flatMap(parent -> support.control().stableRequestedAt(
                                command.stepId(), parent.planArtifact().plan().envelope().scope())
                        .flatMap(requestedAt -> {
                            IssueCommand issue = new IssueCommand(
                                    support.stableUuid("j6-issuance-document", command.runId()),
                                    support.stableUuid("j6-binding-verification", command.runId()),
                                    support.stableUuid("j6-issuance-verification", command.runId()),
                                    parent.planArtifact().plan(), parent.provision(),
                                    parent.planArtifact().dataSchema().bindings(),
                                    support.requester(command), "j6-issue-" + command.runId(), requestedAt);
                            return service.issue(issue).map(issued -> result(command,
                                    "Набор привязан к точному тесту и ограниченно выдан только проверенной среде.",
                                    support.artifacts("j6.issuance-receipt", new J6IssuedArtifact(
                                            "j6-issuance-receipt-v1", parent, issued))));
                        }));
        return guarded(work);
    }
}

final class J6CleanupExecutor extends AbstractJ6Executor {
    private final TestDataJourneyService service;

    J6CleanupExecutor(J6WorkspaceArtifactSupport support, TestDataJourneyService service) {
        super(support, DATA_CLEANUP, "j6-approved-physical-cleanup-v1");
        this.service = Objects.requireNonNull(service, "service");
    }

    @Override
    public Mono<Result> execute(Command command) {
        Mono<Result> work = support.parent(
                        command, "j6.issuance-receipt", J6IssuedArtifact.class)
                .flatMap(parent -> support.control().stableRequestedAt(
                                command.stepId(), parent.plan().envelope().scope())
                        .flatMap(requestedAt -> support.control().authorizeCleanup(
                                        new CleanupAuthorization(
                                                parent.plan(), parent.issued(), support.requester(command),
                                                parent.planArtifact().authorityHash(), requestedAt))
                                .flatMap(approval -> cleanup(command, parent, approval, requestedAt))));
        return guarded(work);
    }

    private Mono<Result> cleanup(
            Command command,
            J6IssuedArtifact parent,
            ApprovalClaim approval,
            Instant requestedAt
    ) {
        CleanupCommand cleanup = new CleanupCommand(
                support.stableUuid("j6-cleanup-document", command.runId()),
                support.stableUuid("j6-cleanup-approval-verification", command.runId()),
                support.stableUuid("j6-cleanup-verification", command.runId()),
                parent.plan(), parent.provision(), parent.issued(), approval,
                parent.provision().storage().retentionJobId(), support.requester(command),
                "j6-cleanup-" + command.runId(), requestedAt);
        return service.cleanup(cleanup).map(cleaned -> result(command,
                "Зашифрованные строки, привязки и разрешения удалены; отсутствие остатков проверено.",
                support.artifacts("j6.cleanup-receipt", new J6CleanupArtifact(
                        "j6-cleanup-receipt-v1", parent, cleaned))));
    }
}

final class J6AssessExecutor extends AbstractJ6Executor {
    private final TestDataJourneyService service;

    J6AssessExecutor(J6WorkspaceArtifactSupport support, TestDataJourneyService service) {
        super(support, TEST_DATA_ASSESS, "j6-complete-lifecycle-gate-v1");
        this.service = Objects.requireNonNull(service, "service");
    }

    @Override
    public Mono<Result> execute(Command command) {
        Mono<Result> work = support.parent(
                        command, "j6.cleanup-receipt", J6CleanupArtifact.class)
                .flatMap(parent -> support.control().stableRequestedAt(
                                command.stepId(), parent.plan().envelope().scope())
                        .flatMap(evaluatedAt -> service.assess(new AssessCommand(
                                support.stableUuid("j6-decision-document", command.runId()),
                                parent.plan(), Optional.of(parent.provision()),
                                Optional.of(parent.issued()), Optional.of(parent.cleanup()),
                                support.requester(command), "j6-assess-" + command.runId(), evaluatedAt)))
                .map(decision -> {
                    if (decision.status()
                            != com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata
                            .TestDataContracts.DecisionStatus.SUCCEEDED) {
                        throw failed("J6_LIFECYCLE_NOT_SUCCEEDED:" + decision.status());
                    }
                    return result(command,
                            "Полный цикл J6 завершён только после подтверждённого физического удаления данных.",
                            support.artifacts("j6.lifecycle-decision", new J6DecisionArtifact(
                                    "j6-lifecycle-decision-v1", parent, decision)));
                }));
        return guarded(work);
    }
}

final class J6WorkspaceArtifactSupport {
    private static final Set<String> OUTER_FIELDS = Set.of(
            "schemaVersion", "artifactType", "summary", "value");

    private final WorkspaceJourneyContextArtifactReader contextReader;
    private final WorkspaceExecutionArtifactStore artifactStore;
    private final J6LocalTestDataControl control;
    private final ObjectMapper mapper;
    private final TestDataHashing hashing;

    J6WorkspaceArtifactSupport(
            WorkspaceJourneyContextArtifactReader contextReader,
            WorkspaceExecutionArtifactStore artifactStore,
            J6LocalTestDataControl control,
            ObjectMapper objectMapper,
            TestDataHashing hashing
    ) {
        this.contextReader = Objects.requireNonNull(contextReader, "contextReader");
        this.artifactStore = Objects.requireNonNull(artifactStore, "artifactStore");
        this.control = Objects.requireNonNull(control, "control");
        this.hashing = Objects.requireNonNull(hashing, "hashing");
        ObjectMapper source = objectMapper == null
                ? new ObjectMapper().findAndRegisterModules() : objectMapper;
        this.mapper = source.copy().findAndRegisterModules()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature())
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    }

    Mono<J6VerifiedContexts> contexts(Command command) {
        ContextReference schemaReference = exactContext(command, "DATA_SCHEMA");
        ContextReference policyReference = exactContext(command, "PRIVACY_POLICY");
        ContextReference environmentReference = exactContext(command, "ALLOWED_ENVIRONMENT");
        return Mono.zip(
                        contextReader.read(command, schemaReference),
                        contextReader.read(command, policyReference),
                        contextReader.read(command, environmentReference))
                .map(tuple -> {
                    DataSchemaContext schema = tuple.getT1().dataSchema();
                    PrivacyPolicyContext policy = tuple.getT2().privacyPolicy();
                    AllowedEnvironmentContext environment = tuple.getT3().allowedEnvironment();
                    if (schema == null || policy == null || environment == null
                            || schema.capturedAt().isAfter(schemaReference.verifiedAt())
                            || policy.capturedAt().isAfter(policyReference.verifiedAt())
                            || environment.validFrom().isAfter(environmentReference.verifiedAt())
                            || !environment.projectId().equals(command.scope().projectId())) {
                        throw new SecurityException("J6_VERIFIED_CONTEXT_PROVENANCE_INVALID");
                    }
                    return new J6VerifiedContexts(
                            schema, policy, environment,
                            schemaReference.contentHash(), policyReference.contentHash(),
                            environmentReference.contentHash(),
                            hash(command.authority().orElseThrow()));
                });
    }

    Mono<Scope> scope(Command command) {
        return control.resolveScope(
                command.workspaceId(), command.scope().tenantId(),
                command.scope().projectId(), command.scope().sessionId());
    }

    <T> Mono<T> parent(Command command, String artifactType, Class<T> type) {
        List<ParentArtifactReference> references = command.parentArtifacts().references().stream()
                .filter(reference -> artifactType.equals(reference.artifactType())).toList();
        if (references.size() != 1 || command.parentArtifacts().references().size() != 1) {
            return Mono.error(new SecurityException(
                    "J6_PARENT_ARTIFACT_NOT_EXACT:" + artifactType));
        }
        ParentArtifactReference reference = references.getFirst();
        return artifactStore.find(reference.artifactId())
                .switchIfEmpty(Mono.error(new SecurityException("J6_PARENT_ARTIFACT_MISSING")))
                .map(stored -> {
                    WorkspaceJourneyParentArtifactProvenance.requireExact(
                            command, reference, stored,
                            "J6_PARENT_ARTIFACT_PROVENANCE_MISMATCH");
                    return decodeParent(stored.payloadJson(), artifactType, type);
                });
    }

    Map<String, Object> artifacts(String key, Object value) {
        @SuppressWarnings("unchecked")
        Map<String, Object> mapped = mapper.convertValue(
                Objects.requireNonNull(value, "artifact value"), LinkedHashMap.class);
        return Map.of(Objects.requireNonNull(key, "artifact key"), mapped);
    }

    String hash(Object value) {
        return hashing.hashCanonical(value);
    }

    UUID stableUuid(Object... coordinates) {
        String canonical = "j6-workspace-id-v1\n" + java.util.Arrays.stream(coordinates)
                .map(value -> Objects.toString(value, "<null>"))
                .reduce("", (left, right) -> left + right + '\u0000');
        return UUID.nameUUIDFromBytes(canonical.getBytes(StandardCharsets.UTF_8));
    }

    String requester(Command command) {
        return "workspace-j6-" + command.runId();
    }

    J6LocalTestDataControl control() {
        return control;
    }

    TestDataHashing hashing() {
        return hashing;
    }

    private ContextReference exactContext(Command command, String kind) {
        List<ContextReference> matches = command.authority()
                .orElseThrow(() -> new SecurityException("J6_AUTHORITY_MISSING"))
                .contextReferences().stream()
                .filter(reference -> kind.equals(reference.kind())).toList();
        if (matches.size() != 1) {
            throw new SecurityException("J6_CONTEXT_REFERENCE_NOT_EXACT:" + kind);
        }
        return matches.getFirst();
    }

    private <T> T decodeParent(String json, String artifactType, Class<T> type) {
        try {
            JsonNode root = mapper.readTree(json);
            if (root == null || !root.isObject() || !fields(root).equals(OUTER_FIELDS)
                    || !"workspace-step-artifact-v1".equals(
                    root.path("schemaVersion").asText())
                    || !artifactType.equals(root.path("artifactType").asText())
                    || !root.path("summary").isTextual()
                    || root.path("summary").asText().isBlank()
                    || !root.path("value").isObject()) {
                throw new SecurityException("J6_PARENT_ARTIFACT_SHAPE_INVALID");
            }
            return mapper.treeToValue(root.path("value"), type);
        } catch (SecurityException error) {
            throw error;
        } catch (Exception error) {
            SecurityException rejected = new SecurityException(
                    "J6_PARENT_ARTIFACT_DECODING_FAILED");
            rejected.initCause(error);
            throw rejected;
        }
    }

    private Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }
}

record J6VerifiedContexts(
        DataSchemaContext dataSchema,
        PrivacyPolicyContext privacyPolicy,
        AllowedEnvironmentContext allowedEnvironment,
        String schemaArtifactHash,
        String policyArtifactHash,
        String environmentArtifactHash,
        String authorityHash
) {
    J6VerifiedContexts {
        Objects.requireNonNull(dataSchema, "dataSchema");
        Objects.requireNonNull(privacyPolicy, "privacyPolicy");
        Objects.requireNonNull(allowedEnvironment, "allowedEnvironment");
        requireHash(schemaArtifactHash, "schemaArtifactHash");
        requireHash(policyArtifactHash, "policyArtifactHash");
        requireHash(environmentArtifactHash, "environmentArtifactHash");
        requireHash(authorityHash, "authorityHash");
    }

    private static void requireHash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("J6_CONTEXT_HASH_INVALID:" + field);
        }
    }
}

record J6PlanArtifact(
        String schemaVersion,
        TestDataPlan plan,
        DataSchemaContext dataSchema,
        AllowedEnvironmentContext allowedEnvironment,
        String authorityHash
) {
    J6PlanArtifact {
        if (!"j6-test-data-plan-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J6_PLAN_ARTIFACT_SCHEMA_INVALID");
        }
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(dataSchema, "dataSchema");
        Objects.requireNonNull(allowedEnvironment, "allowedEnvironment");
        if (authorityHash == null || !authorityHash.matches("[0-9a-f]{64}")
                || !plan.schemaHash().equals(dataSchema.schemaHash())
                || !plan.constraintsHash().equals(dataSchema.constraintsHash())
                || !plan.envelope().scope().projectId().equals(allowedEnvironment.projectId())) {
            throw new IllegalArgumentException("J6_PLAN_ARTIFACT_BINDING_INVALID");
        }
    }
}

record J6ProvisionArtifact(
        String schemaVersion,
        J6PlanArtifact planArtifact,
        ProvisionedDataset provision
) {
    J6ProvisionArtifact {
        if (!"j6-provision-receipt-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J6_PROVISION_ARTIFACT_SCHEMA_INVALID");
        }
        Objects.requireNonNull(planArtifact, "planArtifact");
        Objects.requireNonNull(provision, "provision");
        if (!provision.envelope().planId().equals(planArtifact.plan().envelope().planId())) {
            throw new IllegalArgumentException("J6_PROVISION_ARTIFACT_BINDING_INVALID");
        }
    }
}

record J6IssuedArtifact(
        String schemaVersion,
        J6ProvisionArtifact provisionArtifact,
        IssuedDataset issued
) {
    J6IssuedArtifact {
        if (!"j6-issuance-receipt-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J6_ISSUANCE_ARTIFACT_SCHEMA_INVALID");
        }
        Objects.requireNonNull(provisionArtifact, "provisionArtifact");
        Objects.requireNonNull(issued, "issued");
        if (!issued.datasetId().equals(provisionArtifact.provision().datasetId())) {
            throw new IllegalArgumentException("J6_ISSUANCE_ARTIFACT_BINDING_INVALID");
        }
    }

    J6PlanArtifact planArtifact() {
        return provisionArtifact.planArtifact();
    }

    TestDataPlan plan() {
        return planArtifact().plan();
    }

    ProvisionedDataset provision() {
        return provisionArtifact.provision();
    }
}

record J6CleanupArtifact(
        String schemaVersion,
        J6IssuedArtifact issuedArtifact,
        CleanupRecord cleanup
) {
    J6CleanupArtifact {
        if (!"j6-cleanup-receipt-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J6_CLEANUP_ARTIFACT_SCHEMA_INVALID");
        }
        Objects.requireNonNull(issuedArtifact, "issuedArtifact");
        Objects.requireNonNull(cleanup, "cleanup");
        if (!cleanup.datasetId().equals(issuedArtifact.issued().datasetId())) {
            throw new IllegalArgumentException("J6_CLEANUP_ARTIFACT_BINDING_INVALID");
        }
    }

    TestDataPlan plan() {
        return issuedArtifact.plan();
    }

    ProvisionedDataset provision() {
        return issuedArtifact.provision();
    }

    IssuedDataset issued() {
        return issuedArtifact.issued();
    }
}

record J6DecisionArtifact(
        String schemaVersion,
        J6CleanupArtifact cleanupArtifact,
        LifecycleDecision decision
) {
    J6DecisionArtifact {
        if (!"j6-lifecycle-decision-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J6_DECISION_ARTIFACT_SCHEMA_INVALID");
        }
        Objects.requireNonNull(cleanupArtifact, "cleanupArtifact");
        Objects.requireNonNull(decision, "decision");
        if (!decision.latestDocumentId().equals(
                cleanupArtifact.cleanup().envelope().documentId())) {
            throw new IllegalArgumentException("J6_DECISION_ARTIFACT_BINDING_INVALID");
        }
    }
}
