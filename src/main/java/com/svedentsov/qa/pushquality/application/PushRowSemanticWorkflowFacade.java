package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.scoring.PushNumericRowScoreCalculator;

import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorExecutionService.EvaluationResult;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorSelector.Selection;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorExecutionContext.EvaluationCommand;
import com.svedentsov.qa.pushquality.application.PushSemanticOllamaCapabilityProbe.CapabilityDecision;
import com.svedentsov.qa.pushquality.application.PushSemanticOllamaCapabilityProbe.ProbeMismatch;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticAuthority;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticEvaluation;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticFamilyObservation;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticFamilyStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SemanticState;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.SemanticCompletion;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ReferenceEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts;

import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

/**
 * Executes the exact evaluator versions frozen in a published profile.
 *
 * <p>The publication is the only allowlist and prompt source for normal
 * semantic evaluation. Every selected evaluator is sent to the model in its
 * own call; the execution service uses {@code concatMap}, therefore calls are
 * strictly sequential. Profile-only rescores use the separate persisted-result
 * reuse path and do not dispatch evaluators. The retired fixed semantic bundle,
 * hidden profile context, and retired fixed-stage post-processing are not part
 * of this workflow.</p>
 */
@Component
public final class PushRowSemanticWorkflowFacade {

    private static final Logger LOGGER = LoggerFactory.getLogger(
        PushRowSemanticWorkflowFacade.class
    );

    /**
     * Admission metadata retained until row snapshot columns are renamed.
     */
    public static final String INITIAL_PROMPT_SET_VERSION = "push-semantic-initial-prompts-v1";
    public static final String REFERENCE_SNAPSHOT_VERSION = "content-only-v1";
    public static final String RUNTIME_UNAVAILABLE = "SEMANTIC_RUNTIME_UNAVAILABLE";
    public static final String CAPABILITY_MISMATCH = "SEMANTIC_CAPABILITY_MISMATCH";
    public static final String PINNED_CONFIG_UNAVAILABLE = "PINNED_EVALUATOR_PUBLICATION_UNAVAILABLE";
    public static final String EVALUATOR_EXECUTION_INCOMPLETE =
        "EVALUATOR_EXECUTION_INCOMPLETE";
    public static final String EVALUATOR_RESULT_REUSE_INCOMPLETE =
        "EVALUATOR_RESULT_REUSE_INCOMPLETE";

    private static final String HASH_PATTERN = "[0-9a-f]{64}";
    private static final String UNAVAILABLE_PROMPT_VERSION =
        "evaluator-publication-prompt-unavailable-v1";
    private static final String UNAVAILABLE_RUBRIC_VERSION =
        "configurable-evaluator-rubric-unavailable-v1";

    private final PushSemanticOllamaCapabilityProbe capabilities;
    private final PushSemanticTaskContractRegistry contracts;
    private final PushConfigurableEvaluatorSelector evaluatorSelector;
    private final PushEvaluatorProjectReferenceResolver referenceResolver;
    private final PushConfigurableEvaluatorExecutionService evaluatorExecution;

    @Autowired
    public PushRowSemanticWorkflowFacade(
        PushSemanticOllamaCapabilityProbe capabilities,
        PushSemanticTaskContractRegistry contracts,
        PushConfigurableEvaluatorSelector evaluatorSelector,
        PushEvaluatorProjectReferenceResolver referenceResolver,
        PushConfigurableEvaluatorExecutionService evaluatorExecution
    ) {
        this.capabilities = Objects.requireNonNull(
            capabilities,
            "capabilities"
        );
        this.contracts = Objects.requireNonNull(contracts, "contracts");
        this.evaluatorSelector = Objects.requireNonNull(
            evaluatorSelector,
            "evaluatorSelector"
        );
        this.referenceResolver = Objects.requireNonNull(
            referenceResolver,
            "referenceResolver"
        );
        this.evaluatorExecution = Objects.requireNonNull(
            evaluatorExecution,
            "evaluatorExecution"
        );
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
        return evaluate(request, content, deterministicFindings, List.of());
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
            PushSemanticPlanningBudget.startAt(Instant.now())
        );
    }

    public Mono<SemanticCompletion> evaluate(
        PushSemanticEvaluationRequest request,
        NormalizedContent content,
        List<RuleFinding> deterministicFindings,
        List<ReferenceEvidence> referenceEvidence,
        PushSemanticPlanningBudget budget
    ) {
        PushSemanticEvaluationRequest job = Objects.requireNonNull(
            request,
            "request"
        );
        NormalizedContent requiredContent = Objects.requireNonNull(
            content,
            "content"
        );
        List<RuleFinding> findings = List.copyOf(Objects.requireNonNull(
            deterministicFindings,
            "deterministicFindings"
        ));
        List<ReferenceEvidence> references = List.copyOf(
            Objects.requireNonNull(referenceEvidence, "referenceEvidence")
        );
        PushSemanticPlanningBudget requiredBudget = Objects.requireNonNull(
            budget,
            "budget"
        );
        ProfileRuntimeSnapshot profile = job.profileRuntime();
        if (!supportedPublication(job, profile)) {
            return Mono.just(unavailable(
                job,
                profile,
                null,
                PINNED_CONFIG_UNAVAILABLE
            ));
        }

        return Mono.defer(() -> {
            EvaluationCommand command = command(
                job,
                requiredContent,
                profile,
                findings,
                references
            );
            SemanticAuthority authority = profile.automaticGateEligible()
                ? SemanticAuthority.DECISION_ELIGIBLE
                : SemanticAuthority.ADVISORY;
            return referenceResolver.resolve(
                    job.projectId(),
                    profile.evaluatorPublication(),
                    command.item()
                )
                .flatMap(resolvedReferences -> {
                    Selection selection = evaluatorSelector.select(
                        profile.evaluatorPublication(),
                        command.item(),
                        resolvedReferences
                    );
                    if (usesObservedEvaluatorInference(profile)) {
                        return execute(
                            job,
                            profile,
                            command,
                            selection,
                            requiredBudget,
                            authority
                        );
                    }
                    return Mono.defer(capabilities::probe)
                        .flatMap(decision -> evaluate(
                            job,
                            profile,
                            command,
                            selection,
                            requiredBudget,
                            authority,
                            decision
                        ));
                });
        }).doOnError(error ->
            LOGGER.warn(
                "Evaluator runtime preparation failed for run {} and row evaluation {}",
                job.sourceRunId(),
                job.rowEvaluationId(),
                error
            )
        );
    }

    private Mono<SemanticCompletion> evaluate(
        PushSemanticEvaluationRequest job,
        ProfileRuntimeSnapshot profile,
        EvaluationCommand command,
        Selection selection,
        PushSemanticPlanningBudget budget,
        SemanticAuthority authority,
        CapabilityDecision decision
    ) {
        if (!compatible(job, decision)) {
            String failure = decision != null
                && decision.mismatches().contains(
                ProbeMismatch.PROBE_UNAVAILABLE
            ) ? RUNTIME_UNAVAILABLE : CAPABILITY_MISMATCH;
            return Mono.just(unavailable(
                job,
                profile,
                selection,
                failure
            ));
        }
        return execute(
            job,
            profile,
            command,
            selection,
            budget,
            authority
        );
    }

    private Mono<SemanticCompletion> execute(
        PushSemanticEvaluationRequest job,
        ProfileRuntimeSnapshot profile,
        EvaluationCommand command,
        Selection selection,
        PushSemanticPlanningBudget budget,
        SemanticAuthority authority
    ) {
        return evaluatorExecution.evaluate(
                command,
                selection,
                budget,
                authority
            )
            .map(execution -> completed(
                job,
                profile,
                selection,
                execution
            ));
    }

    /**
     * A v2 profile was admitted only after every selected model had been
     * inspected and its exact prompt-free runtime observation was frozen.
     * Re-probing the legacy globally pinned model here would validate a model
     * that this evaluator call does not use and could incorrectly block a
     * valid project/evaluator override. Dispatch and transport guards still
     * verify each frozen manifest; provider disappearance remains fail-closed.
     */
    static boolean usesObservedEvaluatorInference(
        ProfileRuntimeSnapshot profile
    ) {
        if (profile == null
            || !"push-profile-run-lineage-v2".equals(profile.schemaVersion())
            || profile.evaluatorPublication() == null
            || profile.evaluatorInferenceManifests() == null) {
            return false;
        }
        var expected = profile.evaluatorPublication().bindings().stream()
            .filter(binding -> binding.executionConfiguration().mechanism()
                == com.svedentsov.qa.pushquality.domain
                .PushEvaluatorPromptContracts.ExecutionMechanism.LLM)
            .map(binding -> "evaluator-version:"
                + binding.evaluatorVersionId() + ":"
                + binding.evaluatorVersion())
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
        var manifests = profile.evaluatorInferenceManifests();
        return manifests.keySet().equals(expected)
            && manifests.values().stream().allMatch(manifest ->
                PushSemanticResolvedInferenceManifest.OBSERVED_VERSION.equals(
                    manifest.manifestVersion()
                ) && manifest.runtimeObservation() != null
            );
    }

    /**
     * Recalculates the target profile from the source run's safe evaluator
     * projections. This method never probes a provider and never delegates to
     * the execution service; a result absent from the source snapshot remains
     * explicitly unavailable.
     */
    public Mono<SemanticCompletion> reuse(
        PushSemanticEvaluationRequest request,
        NormalizedContent content,
        List<RuleFinding> deterministicFindings,
        List<ReferenceEvidence> referenceEvidence,
        List<EvaluatorResultEnvelope> savedResults
    ) {
        PushSemanticEvaluationRequest job = Objects.requireNonNull(
            request,
            "request"
        );
        NormalizedContent requiredContent = Objects.requireNonNull(
            content,
            "content"
        );
        List<RuleFinding> findings = List.copyOf(Objects.requireNonNull(
            deterministicFindings,
            "deterministicFindings"
        ));
        List<ReferenceEvidence> references = List.copyOf(
            Objects.requireNonNull(referenceEvidence, "referenceEvidence")
        );
        List<EvaluatorResultEnvelope> saved = List.copyOf(
            Objects.requireNonNull(savedResults, "savedResults")
        );
        ProfileRuntimeSnapshot profile = job.profileRuntime();
        if (!supportedPublication(job, profile)) {
            return Mono.just(unavailable(
                job,
                profile,
                null,
                PINNED_CONFIG_UNAVAILABLE
            ));
        }
        return Mono.defer(() -> {
            EvaluationCommand command = command(
                job,
                requiredContent,
                profile,
                findings,
                references
            );
            SemanticAuthority authority = authority(profile);
            return referenceResolver.resolve(
                    job.projectId(),
                    profile.evaluatorPublication(),
                    command.item()
                )
                .map(resolvedReferences -> {
                    Selection selection = evaluatorSelector.select(
                        profile.evaluatorPublication(),
                        command.item(),
                        resolvedReferences
                    );
                    List<EvaluatorResultEnvelope> results =
                        PushEvaluatorResultEnvelopeProjector.projectReused(
                            profile,
                            selection,
                            saved,
                            authority.name()
                        );
                    var scoreSnapshot = numericScoreSnapshot(
                        profile,
                        results
                    );
                    if (scoreSnapshot != null) {
                        results = PushNumericRowScoreCalculator
                            .attachContributions(results, scoreSnapshot);
                    }
                    return reusedCompletion(
                        job,
                        profile,
                        results,
                        scoreSnapshot
                    );
                });
        }).doOnError(error -> LOGGER.warn(
            "Persisted evaluator result reuse failed for run {} and row evaluation {}",
            job.sourceRunId(),
            job.rowEvaluationId(),
            error
        ));
    }

    private EvaluationCommand command(
        PushSemanticEvaluationRequest job,
        NormalizedContent content,
        ProfileRuntimeSnapshot profile,
        List<RuleFinding> deterministicFindings,
        List<ReferenceEvidence> referenceEvidence
    ) {
        Publication publication = profile.evaluatorPublication();
        PushEvaluatorExecutionPlan plan =
            configurableEvaluatorExecutionPlan(publication);
        SemanticContentItem item = new SemanticContentItem(
            job.rowEvaluationId().toString(),
            job.contentHash(),
            content.title(),
            content.description(),
            PushSemanticDeterministicSignalEnricher.enrich(
                deterministicSignals(deterministicFindings),
                content.title(),
                content.description()
            ),
            referenceEvidence,
            job.campaignContext(),
            content.hasInsight() ? content.insightTitle() : null,
            content.hasInsight() ? content.insightDescription() : null
        );
        return new EvaluationCommand(
            job.projectId(),
            job.sourceRunId(),
            job.rowEvaluationId(),
            job.approvalId(),
            job.configFingerprint(),
            item,
            versions(job, profile),
            job.retentionDeadline(),
            job.semanticCachePolicy(),
            job.evaluationSubjectType(),
            job.evaluationSubjectId(),
            plan,
            publication,
            null,
            profile.evaluatorInferenceManifests()
        );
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

    static PushEvaluatorExecutionPlan configurableEvaluatorExecutionPlan(
        Publication publication
    ) {
        Publication exact = Objects.requireNonNull(
            publication,
            "evaluatorPublication"
        );
        if (exact.bindings().stream().anyMatch(binding ->
            binding.taskType() != CONFIGURABLE_EVALUATOR_EXECUTE)) {
            throw new IllegalArgumentException(
                "Published profile contains a retired semantic evaluator"
            );
        }
        return PushEvaluatorExecutionPlan.compileBindings(exact.bindings());
    }

    Map<SemanticTaskType, PushSemanticBatchVersions> versions(
        PushSemanticEvaluationRequest job,
        ProfileRuntimeSnapshot profile
    ) {
        if (profile.profileVersion() != job.profileVersion()) {
            throw new IllegalStateException(
                "Profile runtime lineage does not match semantic job"
            );
        }
        Publication publication = profile.evaluatorPublication();
        EvaluatorPromptLineage lineage = evaluatorPrompt(publication);
        String outputContractVersion = publication.bindings().stream()
            .map(binding -> binding.executionConfiguration()
                .output().schemaVersion())
            .distinct()
            .reduce((left, right) -> {
                throw new IllegalArgumentException(
                    "One evaluator publication cannot mix output contract versions"
                );
            })
            .orElseThrow(() -> new IllegalArgumentException(
                "Evaluator publication bindings are required"
            ));
        var contract = contracts.require(
            CONFIGURABLE_EVALUATOR_EXECUTE,
            outputContractVersion
        );
        EnumMap<SemanticTaskType, PushSemanticBatchVersions> versions =
            new EnumMap<>(SemanticTaskType.class);
        versions.put(
            CONFIGURABLE_EVALUATOR_EXECUTE,
            new PushSemanticBatchVersions(
                "profile:" + profile.profileId()
                    + ":v" + profile.profileVersion(),
                lineage.promptVersion(),
                lineage.promptDigest(),
                contract.rubric().rubricVersion(),
                contract.rubric().rubricDigest(),
                contract.outputSchema().outputContractVersion(),
                contract.outputSchema().schemaDigest(),
                job.modelCapabilityProfileVersion(),
                job.modelFingerprint(),
                PushSemanticBatchSanitizer.VERSION,
                REFERENCE_SNAPSHOT_VERSION,
                null
            )
        );
        return Map.copyOf(versions);
    }

    private static EvaluatorPromptLineage evaluatorPrompt(
        Publication publication
    ) {
        EvaluatorPromptLineage lineage = publication.runtimeConfiguration()
            .evaluatorPromptLineage();
        if (lineage == null || !lineage.matchesBindings(
            publication.bindings()
        )) {
            throw new IllegalStateException(
                "Evaluator-owned prompt lineage is unavailable"
            );
        }
        return lineage;
    }

    static SemanticCompletion completed(
        PushSemanticEvaluationRequest job,
        ProfileRuntimeSnapshot profile,
        Selection selection,
        EvaluationResult execution
    ) {
        List<EvaluatorResultEnvelope> results =
            PushEvaluatorResultEnvelopeProjector.project(
                profile,
                selection,
                execution
            );
        var scoreSnapshot = numericScoreSnapshot(profile, results);
        if (scoreSnapshot != null) {
            results = PushNumericRowScoreCalculator.attachContributions(
                results,
                scoreSnapshot
            );
        }
        boolean incomplete = results.stream().anyMatch(result ->
            result.status() == EvaluatorResultStatus.FAILED
                || result.status() == EvaluatorResultStatus.UNAVAILABLE
                || result.status() == EvaluatorResultStatus.ABSTAINED);
        boolean reviewRequired = incomplete || results.stream().anyMatch(
            result -> "REVIEW".equals(result.outcomeCode())
        );
        UUID latestExecutionId = execution.receipts().stream()
            .reduce((first, second) -> second)
            .map(PushSemanticStageReceipt::semanticExecutionId)
            .orElse(null);
        EvaluatorPromptLineage lineage = evaluatorPrompt(
            profile.evaluatorPublication()
        );
        String rubricVersion = executionRubricVersion();
        return new SemanticCompletion(
            incomplete ? SemanticState.PARTIAL : SemanticState.COMPLETED,
            defaultCacheStatus(job),
            latestExecutionId,
            lineage.promptVersion(),
            rubricVersion,
            job.modelCapabilityProfileVersion(),
            job.modelFingerprint(),
            incomplete ? EVALUATOR_EXECUTION_INCOMPLETE : null,
            0,
            incomplete,
            reviewRequired,
            results,
            scoreSnapshot
        );
    }

    private static SemanticCompletion reusedCompletion(
        PushSemanticEvaluationRequest job,
        ProfileRuntimeSnapshot profile,
        List<EvaluatorResultEnvelope> results,
        com.svedentsov.qa.pushquality.domain.numeric
            .PushScoreSnapshotContracts.RowScoreSnapshot scoreSnapshot
    ) {
        boolean incomplete = results.stream().anyMatch(result ->
            result.status() == EvaluatorResultStatus.FAILED
                || result.status() == EvaluatorResultStatus.UNAVAILABLE
                || result.status() == EvaluatorResultStatus.ABSTAINED
        );
        boolean reviewRequired = incomplete || results.stream().anyMatch(
            result -> "REVIEW".equals(result.outcomeCode())
        );
        EvaluatorPromptLineage lineage = evaluatorPrompt(
            profile.evaluatorPublication()
        );
        return new SemanticCompletion(
            incomplete ? SemanticState.PARTIAL : SemanticState.COMPLETED,
            CacheStatus.REUSED,
            null,
            lineage.promptVersion(),
            executionRubricVersion(),
            job.modelCapabilityProfileVersion(),
            job.modelFingerprint(),
            incomplete ? EVALUATOR_RESULT_REUSE_INCOMPLETE : null,
            0,
            incomplete,
            reviewRequired,
            results,
            scoreSnapshot
        );
    }

    private static SemanticCompletion unavailable(
        PushSemanticEvaluationRequest job,
        ProfileRuntimeSnapshot profile,
        Selection selection,
        String failureCode
    ) {
        EvaluationResult notCalled = selection == null
            ? null
            : new EvaluationResult(
            incompleteSemantic(selection, SemanticFamilyStatus.NOT_CALLED,
                authority(profile)),
            null,
            List.of()
        );
        List<EvaluatorResultEnvelope> results =
            PushEvaluatorResultEnvelopeProjector.project(
                profile,
                selection,
                notCalled
            );
        var scoreSnapshot = numericScoreSnapshot(profile, results);
        if (scoreSnapshot != null) {
            results = PushNumericRowScoreCalculator.attachContributions(
                results,
                scoreSnapshot
            );
        }
        EvaluatorPromptLineage lineage = safeLineage(profile);
        String fingerprint = job.modelFingerprint() != null
            && job.modelFingerprint().matches(HASH_PATTERN)
            ? job.modelFingerprint()
            : null;
        return new SemanticCompletion(
            SemanticState.PARTIAL,
            defaultCacheStatus(job),
            null,
            lineage == null
                ? UNAVAILABLE_PROMPT_VERSION
                : lineage.promptVersion(),
            executionRubricVersion(),
            supportedCapabilityProfile(job),
            fingerprint,
            failureCode,
            0,
            true,
            true,
            results,
            scoreSnapshot
        );
    }

    private static com.svedentsov.qa.pushquality.domain.numeric
        .PushScoreSnapshotContracts.RowScoreSnapshot numericScoreSnapshot(
        ProfileRuntimeSnapshot profile,
        List<EvaluatorResultEnvelope> results
    ) {
        if (profile == null || profile.scorePolicy() == null
            || profile.scorePolicy().scoreFormula() == null) {
            return null;
        }
        return PushNumericRowScoreCalculator.calculate(
            profile.scorePolicy().scoreFormula(),
            results
        );
    }

    private static SemanticEvaluation incompleteSemantic(
        Selection selection,
        SemanticFamilyStatus status,
        SemanticAuthority authority
    ) {
        if (selection.expectations().isEmpty()) {
            return SemanticEvaluation.notRequested();
        }
        return new SemanticEvaluation(
            authority,
            selection.expectations().stream()
                .map(expectation -> new SemanticFamilyObservation(
                    expectation.family(),
                    expectation.ruleCodes(),
                    status,
                    null
                ))
                .toList()
        );
    }

    static boolean supportedPublication(
        PushSemanticEvaluationRequest job,
        ProfileRuntimeSnapshot profile
    ) {
        if (profile == null || profile.evaluatorPublication() == null
            || profile.profileVersion() != job.profileVersion()) {
            return false;
        }
        Publication publication = profile.evaluatorPublication();
        var runtime = publication.runtimeConfiguration();
        return publication.projectId().equals(job.projectId())
            && publication.profileId().equals(profile.profileId())
            && publication.profileVersion() == profile.profileVersion()
            && runtime.profileFamilyId().equals(profile.profileFamilyId())
            && runtime.profileSchemaVersion().equals(
            profile.profileSchemaVersion()
        )
            && runtime.profileConfigFingerprint().equals(
            profile.profileConfigFingerprint()
        )
            && runtime.requestedAiMode().equals(
            profile.requestedAiMode()
        )
            && publication.hasStandaloneRuntimeConfiguration()
            && publication.bindings().stream().allMatch(binding ->
            binding.taskType() == CONFIGURABLE_EVALUATOR_EXECUTE)
            && (usesObservedEvaluatorInference(profile)
                ? PushProfileSemanticVersionPins.PROFILE_VERSION.equals(
                    job.modelCapabilityProfileVersion()
                )
                : PushSemanticOllamaCapabilityProbe.PROFILE_VERSION.equals(
                    job.modelCapabilityProfileVersion()
                ))
            && job.modelFingerprint() != null
            && job.modelFingerprint().matches(HASH_PATTERN);
    }

    private static boolean compatible(
        PushSemanticEvaluationRequest job,
        CapabilityDecision decision
    ) {
        return decision != null
            && decision.compatible()
            && decision.runtimeFingerprint() != null
            && decision.runtimeFingerprint().matches(HASH_PATTERN)
            && job.modelCapabilityProfileVersion().equals(
            decision.profileVersion()
        )
            && job.modelFingerprint().equals(
            decision.runtimeFingerprint()
        );
    }

    private static SemanticAuthority authority(ProfileRuntimeSnapshot profile) {
        return profile != null && profile.automaticGateEligible()
            ? SemanticAuthority.DECISION_ELIGIBLE
            : SemanticAuthority.ADVISORY;
    }

    private static EvaluatorPromptLineage safeLineage(
        ProfileRuntimeSnapshot profile
    ) {
        try {
            return profile == null || profile.evaluatorPublication() == null
                ? null
                : evaluatorPrompt(profile.evaluatorPublication());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String supportedCapabilityProfile(
        PushSemanticEvaluationRequest job
    ) {
        return job.modelCapabilityProfileVersion() == null
            ? PushSemanticOllamaCapabilityProbe.PROFILE_VERSION
            : job.modelCapabilityProfileVersion();
    }

    private static String executionRubricVersion() {
        return PushSemanticRubricContracts.REGISTRY_VERSION == null
            ? UNAVAILABLE_RUBRIC_VERSION
            : PushSemanticRubricContracts.REGISTRY_VERSION;
    }

    private static CacheStatus defaultCacheStatus(
        PushSemanticEvaluationRequest job
    ) {
        return job.semanticCachePolicy() == SemanticCachePolicy.BYPASS
            ? CacheStatus.BYPASSED
            : CacheStatus.MISS;
    }
}
