package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.EvaluationCommand;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.Outcome;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.RemediationOutcome;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.RemediationOutcomeState;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.VerificationOutcome;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.VerificationOutcomeState;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialResultValidator.ValidatedInitialStages;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticReductionService.ReductionBatch;
import com.svedentsov.qa.pushquality.application
        .PushSemanticOllamaCapabilityProbe.CapabilityDecision;
import com.svedentsov.qa.pushquality.application
        .PushSemanticOllamaCapabilityProbe.ProbeMismatch;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.CalibrationProfileKey;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationRegistry.BundleDecision;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticCacheCoordinator.CacheCompletion;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfilePromptRunLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationMetadata;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .GatingMode;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticCompletion;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ProfileEvaluationResult;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ReferenceEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .VerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.EnumMap;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain
        .PushRemediationContracts.REMEDIATION_VERSION;

/**
 * Fail-closed bridge from deterministic row evaluation into the pinned local
 * semantic runtime.
 *
 * <p>Initial candidates, fresh verification and bounded remediation use
 * separate private batches. Only the deterministic reducer can mint finding
 * authority, and only backend-templated remediation can reach persistence.
 * Exact task-profile reports are resolved from the backend calibration
 * registry. Missing, expired or degraded coverage remains advisory; only a
 * complete calibrated five-task bundle can enable automatic gating.</p>
 */
@Component
public final class PushRowSemanticWorkflowFacade {

    public static final String INITIAL_PROMPT_SET_VERSION =
            "push-semantic-initial-prompts-v1";
    public static final String CALIBRATION_PROFILE_VERSION =
            "gpt-oss-20b-ru-v16";
    public static final String REFERENCE_SNAPSHOT_VERSION =
            "content-only-v1";
    public static final String CALIBRATION_TAXONOMY_VERSION =
            "push-semantic-output-taxonomy-v1";
    public static final String RUNTIME_UNAVAILABLE =
            "SEMANTIC_INITIAL_RUNTIME_UNAVAILABLE";
    public static final String CAPABILITY_MISMATCH =
            "SEMANTIC_INITIAL_CAPABILITY_MISMATCH";
    public static final String PINNED_CONFIG_UNAVAILABLE =
            "PINNED_SEMANTIC_CONFIG_UNAVAILABLE";
    public static final String INITIAL_RESULT_REJECTED =
            "SEMANTIC_INITIAL_RESULT_REJECTED";
    public static final String VERIFICATION_RESULT_REJECTED =
            "SEMANTIC_VERIFICATION_RESULT_REJECTED";
    public static final String REMEDIATION_RESULT_REJECTED =
            "SEMANTIC_REMEDIATION_RESULT_REJECTED";
    public static final String FINDING_PERSISTENCE_FAILED =
            "SEMANTIC_FINDING_PERSISTENCE_FAILED";

    private static final String HASH_PATTERN = "[0-9a-f]{64}";

    private final PushRowSemanticInitialEvaluationService initial;
    private final PushRowSemanticInitialResultValidator initialResults;
    private final PushSemanticCandidateExtractor candidates;
    private final PushRowSemanticVerificationResultValidator
            verificationResults;
    private final PushRowSemanticReductionService reductions;
    private final PushRowSemanticRemediationResultValidator
            remediationResults;
    private final PushSemanticCalibrationRegistry calibrationRegistry;
    private final PushRowSemanticFindingPersistenceService persistence;
    private final PushSemanticOllamaCapabilityProbe capabilities;
    private final PushSemanticTaskContractRegistry contracts;
    private final PushRowSemanticCacheCoordinator semanticCache;

    @Autowired
    public PushRowSemanticWorkflowFacade(
            PushRowSemanticInitialEvaluationService initial,
            PushRowSemanticInitialResultValidator initialResults,
            PushSemanticCandidateExtractor candidates,
            PushRowSemanticVerificationResultValidator
                    verificationResults,
            PushRowSemanticReductionService reductions,
            PushRowSemanticRemediationResultValidator
                    remediationResults,
            PushSemanticCalibrationRegistry calibrationRegistry,
            PushRowSemanticFindingPersistenceService persistence,
            PushSemanticOllamaCapabilityProbe capabilities,
            PushSemanticTaskContractRegistry contracts,
            PushRowSemanticCacheCoordinator semanticCache
    ) {
        this.initial = Objects.requireNonNull(initial, "initial");
        this.initialResults = Objects.requireNonNull(
                initialResults,
                "initialResults"
        );
        this.candidates = Objects.requireNonNull(candidates, "candidates");
        this.verificationResults = Objects.requireNonNull(
                verificationResults,
                "verificationResults"
        );
        this.reductions = Objects.requireNonNull(
                reductions,
                "reductions"
        );
        this.remediationResults = Objects.requireNonNull(
                remediationResults,
                "remediationResults"
        );
        this.calibrationRegistry = Objects.requireNonNull(
                calibrationRegistry,
                "calibrationRegistry"
        );
        this.persistence = Objects.requireNonNull(
                persistence,
                "persistence"
        );
        this.capabilities = Objects.requireNonNull(
                capabilities,
                "capabilities"
        );
        this.contracts = Objects.requireNonNull(contracts, "contracts");
        this.semanticCache = Objects.requireNonNull(
                semanticCache,
                "semanticCache"
        );
    }

    public PushRowSemanticWorkflowFacade(
            PushRowSemanticInitialEvaluationService initial,
            PushRowSemanticInitialResultValidator initialResults,
            PushSemanticCandidateExtractor candidates,
            PushRowSemanticVerificationResultValidator
                    verificationResults,
            PushRowSemanticReductionService reductions,
            PushRowSemanticRemediationResultValidator
                    remediationResults,
            PushSemanticCalibrationRegistry calibrationRegistry,
            PushRowSemanticFindingPersistenceService persistence,
            PushSemanticOllamaCapabilityProbe capabilities,
            PushSemanticTaskContractRegistry contracts
    ) {
        this.initial = Objects.requireNonNull(initial, "initial");
        this.initialResults = Objects.requireNonNull(
                initialResults,
                "initialResults"
        );
        this.candidates = Objects.requireNonNull(candidates, "candidates");
        this.verificationResults = Objects.requireNonNull(
                verificationResults,
                "verificationResults"
        );
        this.reductions = Objects.requireNonNull(
                reductions,
                "reductions"
        );
        this.remediationResults = Objects.requireNonNull(
                remediationResults,
                "remediationResults"
        );
        this.calibrationRegistry = Objects.requireNonNull(
                calibrationRegistry,
                "calibrationRegistry"
        );
        this.persistence = Objects.requireNonNull(
                persistence,
                "persistence"
        );
        this.capabilities = Objects.requireNonNull(
                capabilities,
                "capabilities"
        );
        this.contracts = Objects.requireNonNull(contracts, "contracts");
        this.semanticCache = null;
    }

    public Mono<SemanticCompletion> evaluate(
            ClaimedJob job,
            NormalizedContent content,
            List<RuleFinding> deterministicFindings
    ) {
        return evaluate(
                PushSemanticEvaluationRequest.forRowRevision(job),
                content,
                deterministicFindings
        );
    }

    public Mono<SemanticCompletion> evaluate(
            ClaimedJob job,
            NormalizedContent content,
            List<RuleFinding> deterministicFindings,
            List<ReferenceEvidence> referenceEvidence
    ) {
        return evaluate(
                PushSemanticEvaluationRequest.forRowRevision(job),
                content,
                deterministicFindings,
                referenceEvidence
        );
    }

    public Mono<SemanticCompletion> evaluate(
            PushSemanticEvaluationRequest request,
            NormalizedContent content,
            List<RuleFinding> deterministicFindings
    ) {
        return evaluate(
                request,
                content,
                deterministicFindings,
                List.of()
        );
    }

    public Mono<SemanticCompletion> evaluate(
            PushSemanticEvaluationRequest request,
            NormalizedContent content,
            List<RuleFinding> deterministicFindings,
            List<ReferenceEvidence> referenceEvidence
    ) {
        return evaluate(
                request,
                content,
                deterministicFindings,
                referenceEvidence,
                PushSemanticPlanningBudget.startAt(
                        java.time.Instant.now()
                )
        );
    }

    public Mono<SemanticCompletion> evaluate(
            PushSemanticEvaluationRequest request,
            NormalizedContent content,
            List<RuleFinding> deterministicFindings,
            List<ReferenceEvidence> referenceEvidence,
            PushSemanticPlanningBudget budget
    ) {
        PushSemanticEvaluationRequest requiredJob =
                Objects.requireNonNull(request, "request");
        NormalizedContent requiredContent = Objects.requireNonNull(
                content,
                "content"
        );
        List<RuleFinding> findings = List.copyOf(
                Objects.requireNonNull(
                        deterministicFindings,
                        "deterministicFindings"
                )
        );
        List<ReferenceEvidence> references = List.copyOf(
                referenceEvidence == null
                        ? List.of()
                        : referenceEvidence
        );
        PushSemanticPlanningBudget requiredBudget =
                Objects.requireNonNull(budget, "budget");
        if (!supportedPinnedConfiguration(requiredJob)) {
            return Mono.just(unavailable(
                    supportedCapabilityProfile(requiredJob),
                    requiredJob.modelFingerprint(),
                    PINNED_CONFIG_UNAVAILABLE,
                    defaultCacheStatus(requiredJob)
            ));
        }
        return Mono.defer(capabilities::probe)
                .flatMap(decision -> evaluateCompatible(
                        requiredJob,
                        requiredContent,
                        findings,
                        references,
                        decision,
                        requiredBudget
                ))
                .onErrorReturn(unavailable(
                        PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
                        null,
                        RUNTIME_UNAVAILABLE,
                        defaultCacheStatus(requiredJob)
                ));
    }

    private Mono<SemanticCompletion> evaluateCompatible(
            PushSemanticEvaluationRequest job,
            NormalizedContent content,
            List<RuleFinding> findings,
            List<ReferenceEvidence> referenceEvidence,
            CapabilityDecision decision,
            PushSemanticPlanningBudget budget
    ) {
        if (decision == null
                || !decision.compatible()
                || decision.runtimeFingerprint() == null
                || !decision.runtimeFingerprint().matches(HASH_PATTERN)) {
            String failureCode = decision != null
                    && decision.mismatches().contains(
                    ProbeMismatch.PROBE_UNAVAILABLE
            )
                    ? RUNTIME_UNAVAILABLE
                    : CAPABILITY_MISMATCH;
            return Mono.just(unavailable(
                    job.modelCapabilityProfileVersion(),
                    job.modelFingerprint(),
                    failureCode,
                    defaultCacheStatus(job)
            ));
        }
        if (!job.modelCapabilityProfileVersion().equals(
                decision.profileVersion()
        )
                || !job.modelFingerprint().equals(
                decision.runtimeFingerprint()
        )) {
            return Mono.just(unavailable(
                    job.modelCapabilityProfileVersion(),
                    job.modelFingerprint(),
                    PINNED_CONFIG_UNAVAILABLE,
                    defaultCacheStatus(job)
            ));
        }
        Map<SemanticTaskType, PushSemanticBatchVersions> versions =
                versions(job);
        SemanticContentItem item = new SemanticContentItem(
                job.rowEvaluationId().toString(),
                job.contentHash(),
                job.locale(),
                job.campaignType(),
                job.platformProfileVersion(),
                content.title(),
                content.description(),
                PushSemanticDeterministicSignalEnricher.enrich(
                        deterministicSignals(findings),
                        job.locale(),
                        content.title(),
                        content.description()
                ),
                referenceEvidence
        );
        EvaluationCommand command = new EvaluationCommand(
                job.projectId(),
                job.sourceRunId(),
                job.rowEvaluationId(),
                job.approvalId(),
                job.configFingerprint(),
                item,
                versions,
                job.retentionDeadline(),
                job.semanticCachePolicy(),
                job.evaluationSubjectType(),
                job.evaluationSubjectId()
        );
        return initial.evaluate(command, budget)
                .flatMap(outcome -> validateInitial(
                        job,
                        command,
                        outcome,
                        budget
                ))
                .onErrorReturn(unavailable(
                        decision.profileVersion(),
                        decision.runtimeFingerprint(),
                        RUNTIME_UNAVAILABLE,
                        defaultCacheStatus(job)
                ));
    }

    private Mono<SemanticCompletion> validateInitial(
            PushSemanticEvaluationRequest job,
            EvaluationCommand command,
            Outcome outcome,
            PushSemanticPlanningBudget budget
    ) {
        if (outcome.state()
                != PushRowSemanticInitialEvaluationService
                .OutcomeState.UNTRUSTED_CANDIDATES_READY) {
            return Mono.just(completion(job, outcome));
        }
        return initialResults.validate(command, outcome)
                .flatMap(validated -> {
                    var extracted = candidates.extract(
                            command.item(),
                            validated
                    );
                    return initial.verifyCandidates(
                                    command,
                                    extracted,
                                    budget
                            )
                            .flatMap(verification ->
                                    validateVerification(
                                            job,
                                            command,
                                            validated,
                                            extracted,
                                            verification,
                                            budget
                                    ));
                })
                .onErrorReturn(unavailable(
                        job.modelCapabilityProfileVersion(),
                        job.modelFingerprint(),
                        INITIAL_RESULT_REJECTED,
                        defaultCacheStatus(job)
                ));
    }

    private Mono<SemanticCompletion> validateVerification(
            PushSemanticEvaluationRequest job,
            EvaluationCommand command,
            ValidatedInitialStages initialStages,
            List<VerificationCandidate> candidatesToVerify,
            VerificationOutcome outcome,
            PushSemanticPlanningBudget budget
    ) {
        if (outcome.state()
                != VerificationOutcomeState.VERIFIED_OUTPUTS_READY) {
            return Mono.just(completion(job, outcome));
        }
        return verificationResults.validate(
                        command,
                        candidatesToVerify,
                        outcome
                )
                .flatMap(verified -> calibrationDecision(job, command)
                        .flatMap(calibration -> {
                            ReductionBatch reduced = reductions.reduce(
                                    initialStages,
                                    verified,
                                    candidatesToVerify,
                                    calibration.gatingMode(),
                                    !command.item()
                                            .referenceEvidence()
                                            .isEmpty()
                            );
                            return initial.planRemediation(
                                            command,
                                            reduced.accepted(),
                                            budget
                                    )
                                    .flatMap(remediation ->
                                            validateRemediation(
                                                    job,
                                                    command,
                                                    initialStages,
                                                    verified,
                                                    reduced,
                                                    remediation,
                                                    calibration
                                            ));
                        }))
                .onErrorReturn(unavailable(
                        job.modelCapabilityProfileVersion(),
                        job.modelFingerprint(),
                        VERIFICATION_RESULT_REJECTED,
                        defaultCacheStatus(job)
                ));
    }

    private Mono<SemanticCompletion> validateRemediation(
            PushSemanticEvaluationRequest job,
            EvaluationCommand command,
            ValidatedInitialStages initialStages,
            PushRowSemanticVerificationResultValidator
                    .ValidatedVerificationStages verificationStages,
            ReductionBatch reduced,
            RemediationOutcome outcome,
            BundleDecision calibration
    ) {
        if (outcome.state()
                != RemediationOutcomeState.REMEDIATION_OUTPUTS_READY) {
            return Mono.just(completion(job, outcome));
        }
        return remediationResults.validate(
                        command,
                        reduced.accepted(),
                        outcome
                )
                  .flatMap(validated -> {
                      List<ProfileEvaluationResult> profileEvaluations =
                              PushProfileEvaluationResultProjector.project(
                                      job.profileRuntime(),
                                      command,
                                      initialStages,
                                      verificationStages,
                                      reduced,
                                      validated
                              );
                      return persistence.persist(
                                  job,
                                  command,
                                  initialStages,
                                  verificationStages,
                                  reduced,
                                  validated,
                                  calibration.receipt()
                              )
                              .flatMap(persisted -> cacheCompletion(
                                              job,
                                              command,
                                              initialStages,
                                              verificationStages,
                                              validated
                                      )
                                      .map(cacheStatus -> completed(
                                              job,
                                              outcome,
                                              persisted
                                                      .acceptedFindingCount(),
                                              calibration.receipt(),
                                              cacheStatus,
                                              profileEvaluations
                                      )));
                  })
                  .onErrorResume(
                          PushRowSemanticFindingPersistenceService
                                  .PersistenceFailure.class,
                          failure -> Mono.just(unavailable(
                                  job.modelCapabilityProfileVersion(),
                                  job.modelFingerprint(),
                                  failure.failureCode(),
                                  defaultCacheStatus(job)
                          ))
                  )
                  .onErrorReturn(unavailable(
                          job.modelCapabilityProfileVersion(),
                          job.modelFingerprint(),
                        FINDING_PERSISTENCE_FAILED,
                        defaultCacheStatus(job)
                ));
    }

    private Mono<CacheStatus> cacheCompletion(
            PushSemanticEvaluationRequest job,
            EvaluationCommand command,
            ValidatedInitialStages initialStages,
            PushRowSemanticVerificationResultValidator
                    .ValidatedVerificationStages verificationStages,
            PushRowSemanticRemediationResultValidator
                    .ValidatedRemediationStages remediationStages
    ) {
        if (semanticCache == null) {
            return Mono.just(defaultCacheStatus(job));
        }
        return Mono.fromSupplier(() -> semanticCache.admitCompleted(
                        command,
                        initialStages,
                        verificationStages,
                        remediationStages
                ))
                .map(CacheCompletion::cacheStatus)
                .onErrorReturn(defaultCacheStatus(job));
    }

    Map<SemanticTaskType, PushSemanticBatchVersions> versions(
            PushSemanticEvaluationRequest job
    ) {
        ProfileRuntimeSnapshot profile = job.profileRuntime();
        if (profile != null && profile.managed()) {
            return profileVersions(job, profile);
        }
        EnumMap<SemanticTaskType, PushSemanticBatchVersions> versions =
                new EnumMap<>(SemanticTaskType.class);
        for (SemanticTaskType taskType : SemanticTaskType.values()) {
            var contract = contracts.require(taskType);
            /*
             * The rubric digest binds prompt version, system instruction and
             * task schema contract. Reusing it as the prompt digest is a
             * conservative over-binding until prompts receive a separate
             * canonical artifact registry.
             */
            String promptDigest = contract.rubric().rubricDigest();
            versions.put(taskType, new PushSemanticBatchVersions(
                    "push-content-v" + job.profileVersion(),
                    contract.rubric().promptVersion(),
                    promptDigest,
                    contract.rubric().rubricVersion(),
                    contract.rubric().rubricDigest(),
                    contract.outputSchema().outputContractVersion(),
                    contract.outputSchema().schemaDigest(),
                    job.modelCapabilityProfileVersion(),
                    job.modelFingerprint(),
                    job.calibrationProfileVersion(),
                    job.recommendationPolicyVersion(),
                    PushSemanticBatchSanitizer.VERSION,
                    REFERENCE_SNAPSHOT_VERSION
            ));
        }
        return Map.copyOf(versions);
    }

    private Map<SemanticTaskType, PushSemanticBatchVersions> profileVersions(
            PushSemanticEvaluationRequest job,
            ProfileRuntimeSnapshot profile
    ) {
        if (profile.profileVersion() != job.profileVersion()) {
            throw new IllegalStateException(
                    "Profile runtime lineage does not match semantic job"
            );
        }
        EnumMap<SemanticTaskType, PushSemanticBatchVersions> versions =
                new EnumMap<>(SemanticTaskType.class);
        for (ProfilePromptRunLineage lineage : profile.prompts()) {
            var prompt = lineage.prompt();
            var protection = prompt.protection();
            versions.put(prompt.taskType(), new PushSemanticBatchVersions(
                    "profile:" + profile.profileId()
                            + ":v" + profile.profileVersion(),
                    prompt.versionBinding(),
                    prompt.promptDigest(),
                    protection.rubricVersion(),
                    protection.rubricDigest(),
                    protection.outputSchemaVersion(),
                    protection.outputSchemaDigest(),
                    job.modelCapabilityProfileVersion(),
                    job.modelFingerprint(),
                    profile.calibrationBundleVersion(),
                    job.recommendationPolicyVersion(),
                    PushSemanticBatchSanitizer.VERSION,
                    REFERENCE_SNAPSHOT_VERSION
            ));
        }
        if (versions.size() != SemanticTaskType.values().length) {
            throw new IllegalStateException(
                    "Profile runtime task versions are incomplete"
            );
        }
        return Map.copyOf(versions);
    }

    private Mono<BundleDecision> calibrationDecision(
            PushSemanticEvaluationRequest job,
            EvaluationCommand command
    ) {
        ProfileRuntimeSnapshot profile = job.profileRuntime();
        if (profile == null || !profile.managed()) {
            return calibrationRegistry.resolveAll(
                    calibrationProfiles(job, command)
            );
        }
        return Mono.fromSupplier(() -> profileCalibrationDecision(
                job,
                command,
                profile
        ));
    }

    private static BundleDecision profileCalibrationDecision(
            PushSemanticEvaluationRequest job,
            EvaluationCommand command,
            ProfileRuntimeSnapshot profile
    ) {
        EnumMap<SemanticTaskType,
                PushSemanticCalibrationRegistry.RegistryDecision> decisions =
                new EnumMap<>(SemanticTaskType.class);
        String bundleVersion = profile.calibrationBundleVersion();
        for (ProfilePromptRunLineage lineage : profile.prompts()) {
            SemanticTaskType taskType = lineage.prompt().taskType();
            PushSemanticBatchVersions versions =
                    command.taskVersions().get(taskType);
            boolean calibrated = lineage.qualityStateAtStart()
                    == com.svedentsov.qa.pushquality.domain
                    .PushProfilePromptContracts.PromptQualityState
                    .CALIBRATED;
            CalibrationStatus status = calibrated
                    ? CalibrationStatus.CALIBRATED
                    : CalibrationStatus.UNCALIBRATED;
            BigDecimal reliability = calibrated
                    ? lineage.calibratedReliability()
                    : null;
            CalibrationProfileKey key = new CalibrationProfileKey(
                    bundleVersion,
                    job.modelFingerprint(),
                    job.locale(),
                    taskType,
                    versions.rubricVersion(),
                    CALIBRATION_TAXONOMY_VERSION
            );
            PushSemanticCalibrationReceipt receipt =
                    new PushSemanticCalibrationReceipt(
                            new CalibrationMetadata(
                                    status,
                                    reliability,
                                    bundleVersion
                            )
                    );
            decisions.put(
                    taskType,
                    new PushSemanticCalibrationRegistry.RegistryDecision(
                            key,
                            receipt,
                            calibrated && profile.automaticGateEligible()
                                    ? GatingMode.AUTOMATIC_GATE_ELIGIBLE
                                    : GatingMode.ADVISORY_ONLY,
                            calibrated
                                    ? PushSemanticCalibrationRegistry
                                    .DecisionReason.CURRENT
                                    : PushSemanticCalibrationRegistry
                                    .DecisionReason.MISSING,
                            lineage.calibrationReportDigest(),
                            lineage.calibrationCompletedAt(),
                            lineage.calibrationExpiresAt()
                    )
            );
        }
        boolean exact = decisions.size() == SemanticTaskType.values().length
                && decisions.values().stream().allMatch(decision ->
                decision.status() == CalibrationStatus.CALIBRATED);
        CalibrationStatus bundleStatus = exact
                ? CalibrationStatus.CALIBRATED
                : CalibrationStatus.UNCALIBRATED;
        BigDecimal reliability = exact
                ? decisions.values().stream()
                .map(PushSemanticCalibrationRegistry.RegistryDecision
                        ::reliability)
                .min(BigDecimal::compareTo)
                .orElseThrow()
                : null;
        PushSemanticCalibrationReceipt receipt =
                new PushSemanticCalibrationReceipt(
                        new CalibrationMetadata(
                                bundleStatus,
                                reliability,
                                bundleVersion
                        )
                );
        return new BundleDecision(
                receipt,
                exact && profile.automaticGateEligible()
                        ? GatingMode.AUTOMATIC_GATE_ELIGIBLE
                        : GatingMode.ADVISORY_ONLY,
                decisions
        );
    }

    private static List<CalibrationProfileKey> calibrationProfiles(
            PushSemanticEvaluationRequest job,
            EvaluationCommand command
    ) {
        return java.util.Arrays.stream(SemanticTaskType.values())
                .map(taskType -> {
                    PushSemanticBatchVersions versions =
                            command.taskVersions().get(taskType);
                    if (versions == null) {
                        throw new IllegalStateException(
                                "calibration task version is missing"
                        );
                    }
                    return new CalibrationProfileKey(
                            job.calibrationProfileVersion(),
                            job.modelFingerprint(),
                            command.item().locale(),
                            taskType,
                            versions.rubricVersion(),
                            CALIBRATION_TAXONOMY_VERSION
                    );
                })
                .toList();
    }

    private static List<String> deterministicSignals(
            List<RuleFinding> findings
    ) {
        return findings.stream()
                .map(RuleFinding::ruleCode)
                .distinct()
                .sorted()
                .limit(32)
                .toList();
    }

    private static SemanticCompletion completion(
            PushSemanticEvaluationRequest job,
            Outcome outcome
    ) {
        UUID latestExecution = outcome.provenance()
                .stages()
                .stream()
                .reduce((first, second) -> second)
                .map(stage -> stage.semanticExecutionId())
                .orElse(null);
        return SemanticCompletion.partial(
                latestExecution,
                job.promptVersion(),
                job.rubricVersion(),
                job.modelCapabilityProfileVersion(),
                job.modelFingerprint(),
                job.calibrationProfileVersion(),
                outcome.failureCode(),
                defaultCacheStatus(job)
        );
    }

    private static SemanticCompletion completion(
            PushSemanticEvaluationRequest job,
            VerificationOutcome outcome
    ) {
        UUID latestExecution = outcome.provenance()
                .stages()
                .stream()
                .reduce((first, second) -> second)
                .map(stage -> stage.semanticExecutionId())
                .orElse(null);
        return SemanticCompletion.partial(
                latestExecution,
                job.promptVersion(),
                job.rubricVersion(),
                job.modelCapabilityProfileVersion(),
                job.modelFingerprint(),
                job.calibrationProfileVersion(),
                outcome.failureCode(),
                defaultCacheStatus(job)
        );
    }

    private static SemanticCompletion completion(
            PushSemanticEvaluationRequest job,
            RemediationOutcome outcome
    ) {
        UUID latestExecution = outcome.provenance()
                .stages()
                .stream()
                .reduce((first, second) -> second)
                .map(stage -> stage.semanticExecutionId())
                .orElse(null);
        return SemanticCompletion.partial(
                latestExecution,
                job.promptVersion(),
                job.rubricVersion(),
                job.modelCapabilityProfileVersion(),
                job.modelFingerprint(),
                job.calibrationProfileVersion(),
                outcome.failureCode(),
                defaultCacheStatus(job)
        );
    }

    private static SemanticCompletion completed(
            PushSemanticEvaluationRequest job,
            RemediationOutcome outcome,
            int acceptedFindingCount,
            PushSemanticCalibrationReceipt calibration,
            CacheStatus cacheStatus,
            List<ProfileEvaluationResult> profileEvaluations
    ) {
        UUID latestExecution = outcome.provenance()
                .stages()
                .stream()
                .reduce((first, second) -> second)
                .map(stage -> stage.semanticExecutionId())
                .orElse(null);
        return SemanticCompletion.evaluated(
                latestExecution,
                job.promptVersion(),
                job.rubricVersion(),
                job.modelCapabilityProfileVersion(),
                job.modelFingerprint(),
                calibration.metadata(),
                acceptedFindingCount,
                cacheStatus,
                profileEvaluations
        );
    }

    private static boolean supportedPinnedConfiguration(
            PushSemanticEvaluationRequest job
    ) {
        return INITIAL_PROMPT_SET_VERSION.equals(job.promptVersion())
                && PushSemanticRubricContracts.REGISTRY_VERSION.equals(
                job.rubricVersion()
        )
                && PushSemanticOllamaCapabilityProbe.PROFILE_VERSION
                .equals(job.modelCapabilityProfileVersion())
                && job.modelFingerprint() != null
                && CALIBRATION_PROFILE_VERSION.equals(
                job.calibrationProfileVersion()
        )
                && REMEDIATION_VERSION.equals(
                job.recommendationPolicyVersion()
        );
    }

    private static String supportedCapabilityProfile(
            PushSemanticEvaluationRequest job
    ) {
        return job.modelCapabilityProfileVersion() == null
                ? PushSemanticOllamaCapabilityProbe.PROFILE_VERSION
                : job.modelCapabilityProfileVersion();
    }

    private static SemanticCompletion unavailable(
            String capabilityProfileVersion,
            String modelFingerprint,
            String failureCode,
            CacheStatus cacheStatus
    ) {
        String safeFingerprint = modelFingerprint != null
                && modelFingerprint.matches(HASH_PATTERN)
                ? modelFingerprint
                : null;
        return SemanticCompletion.partial(
                null,
                INITIAL_PROMPT_SET_VERSION,
                PushSemanticRubricContracts.REGISTRY_VERSION,
                capabilityProfileVersion,
                safeFingerprint,
                CALIBRATION_PROFILE_VERSION,
                failureCode,
                cacheStatus
        );
    }

    private static CacheStatus defaultCacheStatus(
            PushSemanticEvaluationRequest job
    ) {
        return job.semanticCachePolicy()
                == SemanticCachePolicy.BYPASS
                ? CacheStatus.BYPASSED
                : CacheStatus.MISS;
    }
}
