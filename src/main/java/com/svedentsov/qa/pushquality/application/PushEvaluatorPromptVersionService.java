package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort.EvaluatorPromptArtifactReservation;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort.EvaluatorPromptUpdateReplayQuery;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort.PublishEvaluatorPromptVersionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort.ReserveEvaluatorPromptArtifactCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort.MoveEvaluatorPromptProductionLabelCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort.StoredEvaluatorPromptVersion;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort.StoredEvaluatorPromptDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort.StoredTemplateVersion;
import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.EvaluatorPromptVersionHistory;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.EvaluatorPromptVersionSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.EvaluatorPromptVersionView;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBindingMode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.PromptVersionLabel;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputVariable;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.VersionStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptLintContracts.EvaluatorPromptSlotLintIssue;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROMPT_EDIT;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.CONTRACT_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.evaluatorCode;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

/**
 * Authorized lifecycle for evaluator-owned immutable prompt versions.
 */
@Service
public final class PushEvaluatorPromptVersionService {

    private static final Logger LOGGER = LoggerFactory.getLogger(
        PushEvaluatorPromptVersionService.class
    );

    private static final Pattern ETAG = Pattern.compile(
        "\"push-evaluator-([A-Z][A-Z0-9_]{1,119})-([1-9][0-9]*)\""
    );
    private static final Pattern DEFINITION_ETAG = Pattern.compile(
        "\"push-evaluator-definition-([A-Z][A-Z0-9_]{1,119})"
            + "-([1-9][0-9]*)\""
    );
    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PermissionDecisionService permissions;
    private final PushEvaluatorPromptVersionPort versions;
    private final PushEvaluatorPromptArtifactPort artifacts;
    private final PushEvaluatorPromptCompiler compiler;
    private final Clock clock;
    private PushEvaluatorDefinitionCatalogPort definitionCatalog =
        projectId -> reactor.core.publisher.Flux.empty();
    private PushEvaluatorSeedProvisioner seedProvisioner;
    private PushEvaluatorTemplatePort templatePort;
    private PushProjectDictionaryPort dictionaries;

    @Autowired
    public PushEvaluatorPromptVersionService(
        PushProjectScopeAuthorizer projectAuthorizer,
        PermissionDecisionService permissions,
        PushEvaluatorPromptVersionPort versions,
        PushEvaluatorPromptArtifactPort artifacts,
        PushEvaluatorPromptCompiler compiler,
        Clock clock
    ) {
        this.projectAuthorizer = Objects.requireNonNull(
            projectAuthorizer,
            "projectAuthorizer"
        );
        this.permissions = Objects.requireNonNull(
            permissions,
            "permissions"
        );
        this.versions = Objects.requireNonNull(versions, "versions");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Autowired(required = false)
    void setDefinitionCatalog(
        PushEvaluatorDefinitionCatalogPort definitionCatalog
    ) {
        this.definitionCatalog = Objects.requireNonNull(
            definitionCatalog,
            "definitionCatalog"
        );
    }

    @Autowired(required = false)
    void setSeedProvisioner(PushEvaluatorSeedProvisioner seedProvisioner) {
        this.seedProvisioner = Objects.requireNonNull(
            seedProvisioner,
            "seedProvisioner"
        );
    }

    @Autowired(required = false)
    void setDictionaries(PushProjectDictionaryPort dictionaries) {
        this.dictionaries = Objects.requireNonNull(
            dictionaries,
            "dictionaries"
        );
    }

    @Autowired(required = false)
    void setTemplatePort(PushEvaluatorTemplatePort templatePort) {
        this.templatePort = Objects.requireNonNull(templatePort, "templatePort");
    }

    public Mono<EvaluatorPromptVersionHistory> history(
        UUID projectId,
        String evaluatorCode
    ) {
        String code = evaluatorCode(evaluatorCode);
        return authorizeRead(projectId)
            .then(promptDefinition(projectId, code))
            .flatMap(definition -> versions.findHistory(projectId, code)
                .collectList()
                .flatMap(stored -> stored.isEmpty()
                    ? notFound()
                    : Mono.just(history(
                    projectId,
                    code,
                    definition,
                    stored
                ))))
            .doOnError(error -> LOGGER.warn(
                "Could not read evaluator prompt history for project {} and evaluator {}",
                projectId,
                code,
                error
            ));
    }

    public Mono<EvaluatorPromptVersionView> prompt(
        UUID projectId,
        String evaluatorCode,
        UUID versionId
    ) {
        String code = evaluatorCode(evaluatorCode);
        Objects.requireNonNull(versionId, "versionId");
        return authorizePrompt(projectId)
            .then(versions.findVersion(projectId, code, versionId))
            .flatMap(this::readStored)
            .switchIfEmpty(notFound());
    }

    public Mono<EvaluatorPromptVersionView> update(
        UUID projectId,
        String evaluatorCode,
        UUID baseVersionId,
        String ifMatch,
        String idempotencyKey,
        String promptTemplate,
        ModelBinding modelBinding,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration
    ) {
        return update(
            projectId, evaluatorCode, baseVersionId, ifMatch,
            idempotencyKey, promptTemplate, modelBinding,
            modelConfiguration, runtimeConfiguration, null, true
        );
    }

    private Mono<EvaluatorPromptVersionView> update(
        UUID projectId,
        String evaluatorCode,
        UUID baseVersionId,
        String ifMatch,
        String idempotencyKey,
        String promptTemplate,
        ModelBinding modelBinding,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration,
        UUID sourceTemplateVersionId,
        boolean reconcileSeed
    ) {
        String code = evaluatorCode(evaluatorCode);
        Objects.requireNonNull(baseVersionId, "baseVersionId");
        Objects.requireNonNull(promptTemplate, "promptTemplate");
        Objects.requireNonNull(modelBinding, "modelBinding");
        Objects.requireNonNull(modelConfiguration, "modelConfiguration");
        Objects.requireNonNull(runtimeConfiguration, "runtimeConfiguration");
        long expectedRevision = revision(code, ifMatch);
        String keyHash = idempotencyHash(idempotencyKey);
        Mono<RequestIdentity> authorization = authorizePrompt(projectId);
        if (reconcileSeed) {
            authorization = authorization.flatMap(identity ->
                ensureSeed(projectId).thenReturn(identity));
        }
        return authorization
            .flatMap(identity ->
                resolvePromptRule(projectId, code).flatMap(promptRule -> {
                    if (promptRule.lifecycleState() == LifecycleState.ARCHIVED) {
                        return Mono.error(new PushQualityFailure(
                            FailureKind.CONFLICT,
                            "PUSH_EVALUATOR_ARCHIVED"
                        ));
                    }
                    List<EvaluatorPromptSlotLintIssue> lint = compiler
                        .lint(promptTemplate);
                    if (lint.stream().anyMatch(issue ->
                        issue.severity() == IssueSeverity.ERROR)) {
                        return Mono.error(new PushQualityFailure(
                            FailureKind.UNPROCESSABLE_ENTITY,
                            "PUSH_EVALUATOR_PROMPT_LINT_FAILED"
                        ));
                    }
                    byte[] plaintext = compiler.encode(promptTemplate);
                    String promptDigest = compiler.digest(plaintext);
                    String requestFingerprint = requestFingerprint(
                        projectId,
                        code,
                        baseVersionId,
                        expectedRevision,
                        promptDigest,
                        modelBinding,
                        modelConfiguration,
                        runtimeConfiguration,
                        sourceTemplateVersionId
                    );
                    EvaluatorPromptUpdateReplayQuery replay =
                        new EvaluatorPromptUpdateReplayQuery(
                            projectId,
                            code,
                            keyHash,
                            requestFingerprint
                        );
                    Mono<EvaluatorPromptVersionView> operation = versions
                        .findIdempotentUpdate(replay)
                        .flatMap(this::readStored)
                        .switchIfEmpty(promptDefinition(projectId, code)
                            .flatMap(state -> {
                                if (state.definitionRevision()
                                    != expectedRevision
                                    || !baseVersionId.equals(
                                    state.currentVersionId()
                                )) {
                                    return conflictOrReplay(replay);
                                }
                                return persist(
                                    projectId,
                                    code,
                                    baseVersionId,
                                    expectedRevision,
                                    identity,
                                    plaintext,
                                    promptDigest,
                                    lint,
                                    promptRule,
                                    modelBinding,
                                    modelConfiguration,
                                    runtimeConfiguration,
                                    sourceTemplateVersionId,
                                    keyHash,
                                    requestFingerprint,
                                    replay
                                );
                            }));
                    return operation.doFinally(ignored -> Arrays.fill(
                        plaintext,
                        (byte) 0
                    ));
                }));
    }

    /**
     * Creates the first immutable, fully visible configuration for a project
     * evaluator. There is deliberately no packaged-template fallback: the
     * exact prompt and runtime configuration supplied by the caller become
     * version one.
     */
    public Mono<EvaluatorPromptVersionView> createInitial(
        UUID projectId,
        String evaluatorCode,
        String ifMatch,
        String idempotencyKey,
        String promptTemplate,
        ModelBinding modelBinding,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration
    ) {
        return createInitial(
            projectId, evaluatorCode, ifMatch, idempotencyKey,
            promptTemplate, modelBinding, modelConfiguration,
            runtimeConfiguration, null
        );
    }

    private Mono<EvaluatorPromptVersionView> createInitial(
        UUID projectId,
        String evaluatorCode,
        String ifMatch,
        String idempotencyKey,
        String promptTemplate,
        ModelBinding modelBinding,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration,
        UUID sourceTemplateVersionId
    ) {
        String code = evaluatorCode(evaluatorCode);
        Objects.requireNonNull(promptTemplate, "promptTemplate");
        Objects.requireNonNull(modelBinding, "modelBinding");
        Objects.requireNonNull(modelConfiguration, "modelConfiguration");
        Objects.requireNonNull(runtimeConfiguration, "runtimeConfiguration");
        long expectedDefinitionRevision = definitionRevision(code, ifMatch);
        String keyHash = idempotencyHash(idempotencyKey);
        return authorizePrompt(projectId)
            .flatMap(identity -> ensureSeed(projectId)
                .thenReturn(identity))
            .flatMap(identity -> evaluatorDefinition(projectId, code)
                .flatMap(definition -> {
                    if (definition.definitionRevision()
                        != expectedDefinitionRevision) {
                        return Mono.error(new PushQualityFailure(
                            FailureKind.PRECONDITION_FAILED,
                            "PUSH_EVALUATOR_DEFINITION_CONFLICT"
                        ));
                    }
                    List<EvaluatorPromptSlotLintIssue> lint = compiler
                        .lint(promptTemplate);
                    if (lint.stream().anyMatch(issue ->
                        issue.severity() == IssueSeverity.ERROR)) {
                        return Mono.error(new PushQualityFailure(
                            FailureKind.UNPROCESSABLE_ENTITY,
                            "PUSH_EVALUATOR_PROMPT_LINT_FAILED"
                        ));
                    }
                    if (runtimeConfiguration.mechanism()
                        != ExecutionMechanism.LLM) {
                        return Mono.error(new PushQualityFailure(
                            FailureKind.UNPROCESSABLE_ENTITY,
                            "PUSH_EVALUATOR_INITIAL_CONFIGURATION_INVALID"
                        ));
                    }
                    byte[] plaintext = compiler.encode(
                        promptTemplate
                    );
                    String promptDigest = compiler.digest(plaintext);
                    String requestFingerprint = hash(
                        "CREATE_PUSH_EVALUATOR_PROMPT_V1\n"
                            + projectId + "\n" + code + "\n"
                            + expectedDefinitionRevision + "\n"
                            + definition.familyCode() + "\n"
                            + promptDigest + "\n"
                            + modelBinding.mode() + "\n"
                            + Objects.toString(
                            modelBinding.modelRef(), "-"
                        ) + "\n" + modelBinding.bindingVersion()
                            + "\n" + modelConfiguration
                            .temperature().toPlainString()
                            + "\n" + modelConfiguration
                            .maxOutputTokens() + "\n"
                            + runtimeFingerprint(
                            runtimeConfiguration
                        ) + "\n" + Objects.toString(
                            sourceTemplateVersionId,
                            "-"
                        )
                    );
                    EvaluatorPromptUpdateReplayQuery replay =
                        new EvaluatorPromptUpdateReplayQuery(
                            projectId,
                            code,
                            keyHash,
                            requestFingerprint
                        );
                    Mono<EvaluatorPromptVersionView> operation =
                        versions.findIdempotentUpdate(replay)
                            .flatMap(this::readStored)
                            .switchIfEmpty(Mono.defer(() -> {
                                if (definition.lifecycleState()
                                    != LifecycleState.DRAFT) {
                                    return Mono.error(
                                        new PushQualityFailure(
                                            FailureKind.CONFLICT,
                                            "PUSH_EVALUATOR_INITIAL_VERSION_REQUIRES_DRAFT"
                                        )
                                    );
                                }
                                return Mono.zip(
                                    versions.findDefinition(
                                        projectId,
                                        code
                                    ).hasElement(),
                                    versions.findCurrent(
                                        projectId,
                                        code
                                    ).hasElement()
                                ).flatMap(existing -> {
                                    if (existing.getT1()
                                        || existing.getT2()) {
                                        return Mono.error(
                                            new PushQualityFailure(
                                                FailureKind.CONFLICT,
                                                "PUSH_EVALUATOR_INITIAL_VERSION_EXISTS"
                                            )
                                        );
                                    }
                                    return persist(
                                        projectId,
                                        code,
                                        null,
                                        1,
                                        identity,
                                        plaintext,
                                        promptDigest,
                                        lint,
                                        new PromptRule(
                                            LifecycleState.DRAFT,
                                            definition.familyCode(),
                                            CONFIGURABLE_EVALUATOR_EXECUTE
                                        ),
                                        modelBinding,
                                        modelConfiguration,
                                        runtimeConfiguration,
                                        sourceTemplateVersionId,
                                        keyHash,
                                        requestFingerprint,
                                        replay
                                    );
                                });
                            }));
                    return operation.doFinally(ignored -> Arrays.fill(
                        plaintext,
                        (byte) 0
                    ));
                }));
    }

    /**
     * Creates the next immutable project prompt directly from one exact,
     * production global-template version. Existing project versions and profile
     * bindings remain untouched; provenance is persisted on the new version.
     */
    public Mono<EvaluatorPromptVersionView> importTemplateVersion(
        UUID projectId,
        String evaluatorCode,
        UUID templateVersionId,
        UUID baseVersionId,
        String ifMatch,
        String idempotencyKey
    ) {
        String code = evaluatorCode(evaluatorCode);
        Objects.requireNonNull(templateVersionId, "templateVersionId");
        PushEvaluatorTemplatePort templateStore = templatePort;
        if (templateStore == null) {
            return Mono.error(new IllegalStateException(
                "Evaluator template storage is unavailable"
            ));
        }
        return authorizePrompt(projectId)
            .then(templateStore.findVersion(code, templateVersionId))
            .switchIfEmpty(notFound())
            .flatMap(template -> validateImportTemplate(
                projectId,
                code,
                template
            ).then(baseVersionId == null
                ? createInitial(
                projectId,
                code,
                ifMatch,
                idempotencyKey,
                template.compiledPrompt(),
                new ModelBinding(
                    ModelBindingMode.PROJECT_DEFAULT,
                    null,
                    compiler.protection(
                        CONFIGURABLE_EVALUATOR_EXECUTE
                    ).modelBindingVersion()
                ),
                template.modelConfiguration(),
                template.runtimeConfiguration(),
                template.versionId()
            )
                : versions.findVersion(projectId, code, baseVersionId)
                .switchIfEmpty(notFound())
                .flatMap(base -> importedRuntimeConfiguration(
                        projectId,
                        code,
                        template,
                        base.runtimeConfiguration()
                    )
                    .flatMap(runtime -> update(
                        projectId,
                        code,
                        baseVersionId,
                        ifMatch,
                        idempotencyKey,
                        template.compiledPrompt(),
                        base.modelBinding(),
                        template.modelConfiguration(),
                        runtime,
                        template.versionId(),
                        false
                    )))));
    }

    private Mono<RuntimeConfiguration> importedRuntimeConfiguration(
        UUID projectId,
        String evaluatorCode,
        StoredTemplateVersion template,
        RuntimeConfiguration baseRuntime
    ) {
        RuntimeConfiguration target = template.runtimeConfiguration();
        Set<ReferenceType> requiredTypes = template.content()
            .requiredReferenceTypes();
        if (target.inputs().stream().anyMatch(input ->
            input.source() == InputSource.PROJECT_REFERENCE)) {
            return invalidImportReferences(evaluatorCode);
        }
        List<InputVariable> references = baseRuntime.inputs().stream()
            .filter(input -> input.source() == InputSource.PROJECT_REFERENCE)
            .toList();
        Set<ReferenceType> actualTypes = new HashSet<>();
        if (references.stream().anyMatch(input ->
                !input.required()
                    || !actualTypes.add(input.referenceType()))
            || references.size() != requiredTypes.size()
            || !actualTypes.equals(requiredTypes)) {
            return invalidImportReferences(evaluatorCode);
        }
        if (requiredTypes.isEmpty()) {
            return Mono.just(target);
        }
        if (dictionaries == null) {
            return invalidImportReferences(evaluatorCode);
        }
        return Flux.fromIterable(references)
            .concatMap(reference -> dictionaries.findPublished(
                    projectId,
                    reference.referenceType(),
                    reference.referenceVersionId()
                )
                .filter(version -> projectId.equals(version.projectId())
                    && reference.referenceVersionId().equals(version.id())
                    && reference.referenceType() == version.type()
                    && version.status() == VersionStatus.PUBLISHED)
                .switchIfEmpty(invalidImportReferences(evaluatorCode))
                .thenReturn(reference))
            .collectList()
            .map(exactReferences -> {
                List<InputVariable> inputs = new ArrayList<>(
                    target.inputs()
                );
                inputs.addAll(exactReferences);
                return new RuntimeConfiguration(
                    target.configurationVersion(),
                    target.mechanism(),
                    inputs,
                    target.output(),
                    target.failureAction(),
                    target.applicabilityPolicy()
                );
            });
    }

    private static <T> Mono<T> invalidImportReferences(
        String evaluatorCode
    ) {
        return Mono.error(new PushQualityFailure(
            FailureKind.CONFLICT,
            "PUSH_EVALUATOR_REQUIRED_REFERENCES_UNAVAILABLE:" + evaluatorCode
        ));
    }

    private Mono<Void> validateImportTemplate(
        UUID projectId,
        String evaluatorCode,
        StoredTemplateVersion template
    ) {
        if (!template.production()
            || template.definition().lifecycleState() != LifecycleState.ACTIVE) {
            return Mono.error(new PushQualityFailure(
                FailureKind.CONFLICT,
                "PUSH_EVALUATOR_TEMPLATE_NOT_PRODUCTION"
            ));
        }
        return resolvePromptRule(projectId, evaluatorCode)
            .flatMap(rule -> rule.familyCode().equals(
                template.definition().familyCode()
            ) ? Mono.empty() : Mono.error(new PushQualityFailure(
                FailureKind.CONFLICT,
                "PUSH_EVALUATOR_TEMPLATE_FAMILY_MISMATCH"
            )));
    }

    private Mono<Void> ensureSeed(UUID projectId) {
        return seedProvisioner == null
            ? Mono.empty()
            : seedProvisioner.ensure(projectId);
    }

    public Mono<EvaluatorPromptVersionView> update(
        UUID projectId,
        String evaluatorCode,
        UUID baseVersionId,
        String ifMatch,
        String idempotencyKey,
        String promptTemplate,
        ModelBinding modelBinding
    ) {
        return update(
            projectId,
            evaluatorCode,
            baseVersionId,
            ifMatch,
            idempotencyKey,
            promptTemplate,
            modelBinding,
            ModelConfiguration.DEFAULT,
            RuntimeConfiguration.DEFAULT_LLM
        );
    }

    public Mono<EvaluatorPromptVersionView> update(
        UUID projectId,
        String evaluatorCode,
        UUID baseVersionId,
        String ifMatch,
        String idempotencyKey,
        String promptTemplate,
        ModelBinding modelBinding,
        ModelConfiguration modelConfiguration
    ) {
        return update(
            projectId, evaluatorCode, baseVersionId, ifMatch,
            idempotencyKey, promptTemplate, modelBinding,
            modelConfiguration, RuntimeConfiguration.DEFAULT_LLM
        );
    }

    private Mono<EvaluatorPromptVersionView> persist(
        UUID projectId,
        String evaluatorCode,
        UUID baseVersionId,
        long expectedRevision,
        RequestIdentity identity,
        byte[] plaintext,
        String promptDigest,
        List<EvaluatorPromptSlotLintIssue> lint,
        PromptRule promptRule,
        ModelBinding modelBinding,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration,
        UUID sourceTemplateVersionId,
        String keyHash,
        String requestFingerprint,
        EvaluatorPromptUpdateReplayQuery replay
    ) {
        String actorId = actor(identity);
        return versions.reserve(new ReserveEvaluatorPromptArtifactCommand(
                projectId,
                evaluatorCode,
                promptRule.familyCode(),
                promptRule.taskType(),
                expectedRevision,
                baseVersionId,
                promptDigest,
                plaintext.length,
                UUID.randomUUID(),
                UUID.randomUUID(),
                actorId,
                clock.instant()
            ))
            .flatMap(reservation -> artifacts.store(
                    reservation.coordinate(),
                    plaintext
                )
                .onErrorResume(error -> failReservation(
                    reservation
                ).then(Mono.error(error)))
                .flatMap(stored -> versions.publish(
                        new PublishEvaluatorPromptVersionCommand(
                            reservation,
                            stored,
                            protection(promptRule),
                            lint,
                            modelBinding,
                            modelConfiguration,
                            runtimeConfiguration,
                            sourceTemplateVersionId,
                            actorId,
                            clock.instant(),
                            keyHash,
                            requestFingerprint
                        )
                    )
                    .onErrorResume(error -> cleanup(
                        reservation,
                        stored
                    ).then(Mono.error(error)))
                    .flatMap(version -> {
                        if (!version.artifactId().equals(
                            reservation.artifactId()
                        )) {
                            return cleanup(
                                reservation,
                                stored
                            ).then(readStored(version));
                        }
                        return readStored(version);
                    })))
            .switchIfEmpty(conflictOrReplay(replay));
    }

    private Mono<EvaluatorPromptVersionView> readStored(
        StoredEvaluatorPromptVersion version
    ) {
        return resolvePromptRule(version.projectId(), version.evaluatorCode())
            .flatMap(promptRule -> {
                if (!PushEvaluatorPromptProtectionCompatibility.canRead(
                    version.protection(), protection(promptRule)
                )) {
                    return Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "PUSH_EVALUATOR_PROMPT_COMPILER_UNAVAILABLE"
                    ));
                }
                return artifacts.read(
                        version.coordinate(),
                        version.storedArtifact()
                    )
                    .map(plaintext -> {
                        try {
                            if (!compiler.digest(plaintext).equals(
                                version.promptDigest()
                            )) {
                                throw new IllegalStateException(
                                    "Stored evaluator prompt digest mismatch"
                                );
                            }
                            String promptTemplate = compiler
                                .decode(plaintext);
                            return new EvaluatorPromptVersionView(
                                CONTRACT_VERSION,
                                version.projectId(),
                                version.evaluatorCode(),
                                promptRule.familyCode(),
                                promptRule.taskType(),
                                version.definitionRevision(),
                                version.evaluatorVersionId(),
                                version.version(),
                                version.baseVersionId(),
                                version.sourceTemplateVersionId(),
                                promptTemplate,
                                version.promptDigest(),
                                version.qualityState(),
                                version.lintIssues(),
                                version.protection(),
                                version.modelBinding(),
                                version.modelConfiguration(),
                                version.runtimeConfiguration(),
                                labels(
                                    version.current(),
                                    version.production()
                                ),
                                version.current(),
                                version.createdBy(),
                                version.createdAt()
                            );
                        } finally {
                            Arrays.fill(plaintext, (byte) 0);
                        }
                    });
            });
    }

    private EvaluatorPromptVersionHistory history(
        UUID projectId,
        String evaluatorCode,
        StoredEvaluatorPromptDefinition definition,
        List<StoredEvaluatorPromptVersion> stored
    ) {
        ArrayList<EvaluatorPromptVersionSummary> summaries =
            new ArrayList<>();
        stored.forEach(version -> summaries.add(
            new EvaluatorPromptVersionSummary(
                version.evaluatorVersionId(),
                version.version(),
                version.baseVersionId(),
                version.sourceTemplateVersionId(),
                version.promptDigest(),
                version.qualityState(),
                version.modelBinding(),
                version.modelConfiguration(),
                labels(version.current(), version.production()),
                version.current(),
                version.createdBy(),
                version.createdAt()
            )
        ));
        return new EvaluatorPromptVersionHistory(
            CONTRACT_VERSION,
            projectId,
            evaluatorCode,
            definition.definitionRevision(),
            summaries
        );
    }

    private Mono<PromptRule> resolvePromptRule(
        UUID projectId,
        String evaluatorCode
    ) {
        Mono<com.svedentsov.qa.pushquality.application
            .PushEvaluatorDefinitionPort.StoredEvaluatorDefinition>
            evaluatorDefinition = definitionCatalog.findAll(projectId)
            .filter(definition -> definition.evaluatorCode().equals(
                evaluatorCode
            ))
            .next()
            .switchIfEmpty(notFound());
        return Mono.zip(
                evaluatorDefinition,
                promptDefinition(projectId, evaluatorCode)
            )
            .flatMap(result -> {
                var definition = result.getT1();
                var prompt = result.getT2();
                if (!definition.familyCode().equals(prompt.familyCode())) {
                    return Mono.error(new IllegalStateException(
                        "Evaluator prompt family does not match "
                            + "the stored definition"
                    ));
                }
                return Mono.just(new PromptRule(
                    definition.lifecycleState(),
                    prompt.familyCode(),
                    prompt.taskType()
                ));
            });
    }

    private Mono<com.svedentsov.qa.pushquality.application
        .PushEvaluatorDefinitionPort.StoredEvaluatorDefinition>
    evaluatorDefinition(UUID projectId, String evaluatorCode) {
        return definitionCatalog.findAll(projectId)
            .filter(definition -> definition.evaluatorCode().equals(
                evaluatorCode
            ))
            .next()
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                FailureKind.NOT_FOUND,
                "PUSH_EVALUATOR_NOT_FOUND"
            )));
    }

    private Mono<StoredEvaluatorPromptDefinition> promptDefinition(
        UUID projectId,
        String evaluatorCode
    ) {
        return versions.findDefinition(projectId, evaluatorCode)
            .filter(definition -> definition.currentVersionId() != null
                && definition.productionVersionId() != null)
            .switchIfEmpty(notFound());
    }

    private Mono<RequestIdentity> authorizeRead(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return projectAuthorizer.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(
                    PUSH_QUALITY_PROFILE_READ
                )
                .thenReturn(identity));
    }

    private Mono<RequestIdentity> authorizePrompt(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return projectAuthorizer.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(
                    PUSH_QUALITY_PROMPT_EDIT
                )
                .thenReturn(identity));
    }

    private Mono<EvaluatorPromptVersionView> conflictOrReplay(
        EvaluatorPromptUpdateReplayQuery replay
    ) {
        return versions.findIdempotentUpdate(replay)
            .flatMap(this::readStored)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                FailureKind.PRECONDITION_FAILED,
                "PUSH_EVALUATOR_VERSION_CONFLICT"
            )));
    }

    private Mono<Void> cleanup(
        EvaluatorPromptArtifactReservation reservation,
        PushEvaluatorPromptArtifactPort.StoredEvaluatorPromptArtifact
            stored
    ) {
        return artifacts.delete(reservation.coordinate(), stored)
            .onErrorResume(ignored -> Mono.empty())
            .then(failReservation(reservation));
    }

    private Mono<Void> failReservation(
        EvaluatorPromptArtifactReservation reservation
    ) {
        return versions.failReservation(
                reservation.projectId(),
                reservation.reservationToken(),
                clock.instant()
            )
            .onErrorResume(ignored -> Mono.empty());
    }

    private com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptProtection protection(PromptRule promptRule) {
        return compiler.protection(promptRule.taskType());
    }


    private static long revision(
        String evaluatorCode,
        String ifMatch
    ) {
        return revision(evaluatorCode, ifMatch, ETAG);
    }

    private static long definitionRevision(
        String evaluatorCode,
        String ifMatch
    ) {
        return revision(evaluatorCode, ifMatch, DEFINITION_ETAG);
    }

    private static long revision(
        String evaluatorCode,
        String ifMatch,
        Pattern pattern
    ) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PushQualityFailure(
                FailureKind.PRECONDITION_REQUIRED,
                "PUSH_EVALUATOR_IF_MATCH_REQUIRED"
            );
        }
        Matcher matcher = pattern.matcher(ifMatch.trim());
        if (!matcher.matches() || !matcher.group(1).equals(evaluatorCode)) {
            throw new PushQualityFailure(
                FailureKind.PRECONDITION_FAILED,
                "PUSH_EVALUATOR_IF_MATCH_INVALID"
            );
        }
        try {
            return Long.parseLong(matcher.group(2));
        } catch (NumberFormatException error) {
            throw new PushQualityFailure(
                FailureKind.PRECONDITION_FAILED,
                "PUSH_EVALUATOR_IF_MATCH_INVALID",
                error
            );
        }
    }

    private static String idempotencyHash(String key) {
        if (key == null || key.isBlank()) {
            throw new PushQualityFailure(
                FailureKind.PRECONDITION_REQUIRED,
                "IDEMPOTENCY_KEY_REQUIRED"
            );
        }
        String normalized = key.trim();
        if (normalized.length() < 8 || normalized.length() > 200) {
            throw new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "IDEMPOTENCY_KEY_INVALID"
            );
        }
        return hash(normalized);
    }

    private static String requestFingerprint(
        UUID projectId,
        String evaluatorCode,
        UUID baseVersionId,
        long expectedRevision,
        String promptDigest,
        ModelBinding modelBinding,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration,
        UUID sourceTemplateVersionId
    ) {
        return hash("UPDATE_PUSH_EVALUATOR_PROMPT_V1\n"
            + projectId + "\n"
            + evaluatorCode + "\n"
            + baseVersionId + "\n"
            + expectedRevision + "\n"
            + promptDigest + "\n"
            + modelBinding.mode() + "\n"
            + Objects.toString(modelBinding.modelRef(), "-") + "\n"
            + modelBinding.bindingVersion() + "\n"
            + modelConfiguration.temperature().toPlainString() + "\n"
            + modelConfiguration.maxOutputTokens() + "\n"
            + runtimeFingerprint(runtimeConfiguration) + "\n"
            + Objects.toString(sourceTemplateVersionId, "-"));
    }

    private static String runtimeFingerprint(
        RuntimeConfiguration configuration
    ) {
        return configuration.requestFingerprintMaterial();
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(
                    value.getBytes(StandardCharsets.UTF_8)
                )
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not hash evaluator prompt command",
                error
            );
        }
    }

    private static String actor(RequestIdentity identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId().trim();
        }
        if (identity.username() != null
            && !identity.username().isBlank()) {
            return identity.username().trim();
        }
        return "unknown";
    }

    private static <T> Mono<T> notFound() {
        return Mono.error(new PushQualityFailure(
            FailureKind.NOT_FOUND,
            "PUSH_EVALUATOR_VERSION_NOT_FOUND"
        ));
    }

    private static Set<PromptVersionLabel> labels(
        boolean latest,
        boolean production
    ) {
        EnumSet<PromptVersionLabel> result = EnumSet.noneOf(
            PromptVersionLabel.class
        );
        if (latest) {
            result.add(PromptVersionLabel.LATEST);
        }
        if (production) {
            result.add(PromptVersionLabel.PRODUCTION);
        }
        return Set.copyOf(result);
    }

    public Mono<EvaluatorPromptVersionHistory> moveLabel(
        UUID projectId,
        String evaluatorCode,
        PromptVersionLabel label,
        UUID versionId,
        String ifMatch
    ) {
        String code = evaluatorCode(evaluatorCode);
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(versionId, "versionId");
        long expectedRevision = revision(code, ifMatch);
        if (label != PromptVersionLabel.PRODUCTION) {
            return Mono.error(new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "PUSH_EVALUATOR_LATEST_LABEL_READ_ONLY"
            ));
        }
        return authorizePrompt(projectId)
            .flatMap(identity -> resolvePromptRule(projectId, code)
                .then(promptDefinition(projectId, code))
                .flatMap(state -> {
                    if (state.definitionRevision()
                        != expectedRevision) {
                        return Mono.error(new PushQualityFailure(
                            FailureKind.PRECONDITION_FAILED,
                            "PUSH_EVALUATOR_VERSION_CONFLICT"
                        ));
                    }
                    Mono<Boolean> targetExists = versions.findVersion(
                        projectId,
                        code,
                        versionId
                    ).hasElement();
                    return targetExists.flatMap(exists -> {
                        if (!exists) {
                            return notFound();
                        }
                        if (versionId.equals(
                            state.productionVersionId())) {
                            return history(projectId, code);
                        }
                        return versions.moveProductionLabel(
                                new MoveEvaluatorPromptProductionLabelCommand(
                                    projectId,
                                    code,
                                    expectedRevision,
                                    versionId,
                                    actor(identity),
                                    clock.instant()
                                )
                            )
                            .switchIfEmpty(Mono.error(
                                new PushQualityFailure(
                                    FailureKind.PRECONDITION_FAILED,
                                    "PUSH_EVALUATOR_VERSION_CONFLICT"
                                )
                            ))
                            .then(history(projectId, code));
                    });
                }));
    }

    private record PromptRule(
        LifecycleState lifecycleState,
        String familyCode,
        com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
            .SemanticTaskType taskType
    ) {
    }
}
