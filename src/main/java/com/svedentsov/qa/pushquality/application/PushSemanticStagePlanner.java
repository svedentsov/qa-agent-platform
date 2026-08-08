package com.svedentsov.qa.pushquality.application;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchService
        .CreateSemanticBatchCommand;
import com.svedentsov.qa.pushquality.application.PushSemanticPlanningBudget
        .BudgetRejection;
import com.svedentsov.qa.pushquality.application.PushSemanticPlanningBudget
        .ReservationDecision;
import com.svedentsov.qa.pushquality.application
        .PushSemanticTaskContractRegistry.SemanticTaskContract;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ClaimVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .LanguageVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .RemediationTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ToneVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ValidatedFindingInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .VerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Creates deterministic dependency-scoped call plans without invoking an
 * agent. All private inputs are materialized through the existing batch
 * service in plan order.
 */
@Component
public final class PushSemanticStagePlanner {

    public static final String VERSION = "stage-planner-v11";
    public static final int MODEL_CONTEXT_TOKENS =
            PushSemanticTaskRuntimePolicy.DEFAULT_CONTEXT_TOKENS;
    public static final int CONFIGURABLE_EVALUATOR_CONTEXT_TOKENS =
            PushSemanticTaskRuntimePolicy.CONFIGURABLE_EVALUATOR_CONTEXT_TOKENS;
    public static final int MAX_CONTENT_ITEMS_PER_CALL = 1;
    private static final int CHAT_TEMPLATE_TOKEN_RESERVE = 256;
    static final int CONFIGURABLE_EVALUATOR_PROMPT_TOKEN_RESERVE =
            com.svedentsov.qa.pushquality.domain
                    .PushProfilePromptContracts.PROMPT_TOKEN_BUDGET + 32;
    private static final String MODEL_PROFILE =
            "gpt-oss-20b-local-v1";
    private static final Encoding MODEL_ENCODING = Encodings
            .newDefaultEncodingRegistry()
            .getEncoding(EncodingType.O200K_BASE.getName())
            .orElseThrow(() -> new IllegalStateException(
                    "o200k_base encoding is unavailable"
            ));
    private final PushSemanticBatchService batchService;
    private final PushSemanticPromptEnvelopeFactory promptEnvelopes;
    private final PushSemanticTaskContractRegistry taskContracts;

    public PushSemanticStagePlanner(
            PushSemanticBatchService batchService,
            PushSemanticPromptEnvelopeFactory promptEnvelopes,
            PushSemanticTaskContractRegistry taskContracts
    ) {
        this.batchService = Objects.requireNonNull(
                batchService,
                "batchService"
        );
        this.promptEnvelopes = Objects.requireNonNull(
                promptEnvelopes,
                "promptEnvelopes"
        );
        this.taskContracts = Objects.requireNonNull(
                taskContracts,
                "taskContracts"
        );
    }

    public StagePlan planInitialStages(
            PlanningContext context,
            List<SemanticContentItem> items,
            PushSemanticPlanningBudget budget,
            Instant now
    ) {
        PlanningContext required = Objects.requireNonNull(context, "context");
        return planInitialStages(
                required,
                items,
                required.evaluatorPlan(),
                budget,
                now
        );
    }

    /**
     * Plans only the ANALYZE portion of an immutable evaluator execution plan.
     * VERIFY and REMEDIATE remain dependency-scoped later stages and use the
     * same plan digest in the caller's profile binding.
     */
    public StagePlan planInitialStages(
            PlanningContext context,
            List<SemanticContentItem> items,
            PushEvaluatorExecutionPlan evaluatorPlan,
            PushSemanticPlanningBudget budget,
            Instant now
    ) {
        PlanningAccumulator accumulator = accumulator(
                context,
                budget,
                now
        );
        List<SemanticContentItem> canonicalItems =
                canonicalItems(items);
        for (SemanticTaskType taskType : analysisTasks(
                Objects.requireNonNull(evaluatorPlan, "evaluatorPlan")
        )) {
            List<List<SemanticContentItem>> batches =
                    splitContentToFit(
                            context,
                            taskType,
                            canonicalItems,
                            accumulator.unprocessed
                    );
            for (List<SemanticContentItem> batch : batches) {
                accumulator.add(
                        new ContentTaskInput(taskType, batch),
                        StageDependency.INITIAL_CONTENT
                );
            }
        }
        return accumulator.finish();
    }

    public StagePlan planVerificationStages(
            PlanningContext context,
            SemanticContentItem item,
            List<VerificationCandidate> candidates,
            PushSemanticPlanningBudget budget,
            Instant now
    ) {
        PlanningAccumulator accumulator = accumulator(
                context,
                budget,
                now
        );
        SemanticContentItem requiredItem =
                Objects.requireNonNull(item, "item");
        List<VerificationCandidate> bounded =
                boundedVerificationCandidates(
                        requiredItem,
                        candidates,
                        accumulator.unprocessed
                );
        for (VerificationCandidate candidate : bounded) {
            accumulator.add(
                    new FindingVerifyTaskInput(
                            requiredItem,
                            candidate
                    ),
                    StageDependency.FRESH_CANDIDATE_VERIFICATION
            );
        }
        return accumulator.finish();
    }

    public StagePlan planRemediationStages(
            PlanningContext context,
            SemanticContentItem item,
            List<ValidatedFindingInput> findings,
            PushSemanticPlanningBudget budget,
            Instant now
    ) {
        PlanningAccumulator accumulator = accumulator(
                context,
                budget,
                now
        );
        SemanticContentItem requiredItem =
                Objects.requireNonNull(item, "item");
        List<ValidatedFindingInput> canonical =
                canonicalFindings(requiredItem, findings);
        int admitted = Math.min(
                canonical.size(),
                PushSemanticPlanningBudget
                        .MAX_REMEDIATION_CALLS_PER_ROW
        );
        for (int index = 0; index < admitted; index++) {
            accumulator.add(
                    new RemediationTaskInput(
                            requiredItem,
                            canonical.get(index)
                    ),
                    StageDependency.ACCEPTED_FINDING_REMEDIATION
            );
        }
        for (int index = admitted; index < canonical.size(); index++) {
            accumulator.unprocessed.add(new UnprocessedItem(
                    requiredItem.itemRef(),
                    canonical.get(index).candidateRef(),
                    SemanticTaskType.REMEDIATION_PLAN,
                    PlanningRejection.REMEDIATION_LIMIT_EXCEEDED
            ));
        }
        return accumulator.finish();
    }

    /**
     * Plans stored configurable evaluators independently from the initial
     * task order. One call contains exactly one evaluator, even when several
     * selected evaluators share a metadata family. Every call is bound to one
     * immutable evaluator version and one immutable content revision.
     */
    public StagePlan planConfigurableEvaluatorStages(
            PlanningContext context,
            SemanticContentItem item,
            List<ConfigurableEvaluatorTaskInput> familyInputs,
            PushSemanticPlanningBudget budget,
            Instant now
    ) {
        PlanningAccumulator accumulator = accumulator(
                context,
                budget,
                now
        );
        if (!com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
                .PROFILE_SCHEMA_VERSION.equals(
                 context.profileSchemaVersion()
         )) {
             throw new IllegalArgumentException(
                    "Configurable evaluator planning requires the current "
                            + "profile schema"
            );
        }
        SemanticContentItem requiredItem = Objects.requireNonNull(
                item,
                "item"
        );
        List<ConfigurableEvaluatorTaskInput> canonical =
                canonicalEvaluatorInputs(
                        requiredItem,
                        familyInputs
                );
        int admitted = Math.min(
                canonical.size(),
                PushSemanticPlanningBudget
                        .MAX_CONFIGURABLE_EVALUATOR_CALLS_PER_ROW
        );
        for (int index = 0; index < admitted; index++) {
            accumulator.add(
                    canonical.get(index),
                    StageDependency.CONFIGURABLE_EVALUATOR_CHECK
            );
        }
        for (int index = admitted; index < canonical.size(); index++) {
            accumulator.reject(
                    canonical.get(index),
                    PlanningRejection.CONFIGURABLE_EVALUATOR_LIMIT_EXCEEDED
            );
        }
        return accumulator.finish();
    }

    public Mono<MaterializedStagePlan> materialize(StagePlan plan) {
        StagePlan required = Objects.requireNonNull(plan, "plan");
        return Flux.fromIterable(required.calls())
                .concatMap(call -> batchService.createBatch(
                        call.batchCommand()
                ))
                .collectList()
                .map(accesses -> new MaterializedStagePlan(
                        required,
                        accesses
                ));
    }

    private static List<SemanticTaskType> analysisTasks(
            PushEvaluatorExecutionPlan evaluatorPlan
    ) {
        return evaluatorPlan.taskTypes().stream()
                .filter(taskType -> taskType
                        != SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE)
                .filter(taskType -> taskType != SemanticTaskType.FINDING_VERIFY)
                .filter(taskType -> taskType
                        != SemanticTaskType.REMEDIATION_PLAN)
                .toList();
    }

    private PlanningAccumulator accumulator(
            PlanningContext context,
            PushSemanticPlanningBudget budget,
            Instant now
    ) {
        PlanningContext requiredContext = Objects.requireNonNull(
                context,
                "context"
        );
        validateVersions(requiredContext);
        return new PlanningAccumulator(
                requiredContext,
                Objects.requireNonNull(budget, "budget"),
                Objects.requireNonNull(now, "now")
        );
    }

    private List<List<SemanticContentItem>> splitContentToFit(
            PlanningContext context,
            SemanticTaskType taskType,
            List<SemanticContentItem> items,
            List<UnprocessedItem> unprocessed
    ) {
        List<List<SemanticContentItem>> result = new ArrayList<>();
        for (int start = 0;
             start < items.size();
             start += MAX_CONTENT_ITEMS_PER_CALL) {
            int end = Math.min(
                    start + MAX_CONTENT_ITEMS_PER_CALL,
                    items.size()
            );
            splitContentChunk(
                    context,
                    taskType,
                    items.subList(start, end),
                    result,
                    unprocessed
            );
        }
        return result;
    }

    private void splitContentChunk(
            PlanningContext context,
            SemanticTaskType taskType,
            List<SemanticContentItem> items,
            List<List<SemanticContentItem>> result,
            List<UnprocessedItem> unprocessed
    ) {
        ContentTaskInput input = new ContentTaskInput(
                taskType,
                items
        );
        if (fitsContext(context, input)) {
            result.add(List.copyOf(items));
            return;
        }
        if (items.size() == 1) {
            SemanticContentItem item = items.getFirst();
            unprocessed.add(new UnprocessedItem(
                    item.itemRef(),
                    null,
                    taskType,
                    PlanningRejection.CONTEXT_LIMIT_EXCEEDED
            ));
            return;
        }
        int midpoint = items.size() / 2;
        splitContentChunk(
                context,
                taskType,
                items.subList(0, midpoint),
                result,
                unprocessed
        );
        splitContentChunk(
                context,
                taskType,
                items.subList(midpoint, items.size()),
                result,
                unprocessed
        );
    }

    private boolean fitsContext(
            PlanningContext context,
            SemanticTaskInput input
    ) {
        try {
            return inputTokens(context, input)
                    + outputTokens(input.taskType())
                    <= contextTokens(input.taskType());
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private int inputTokens(
            PlanningContext context,
            SemanticTaskInput input
    ) {
        return tokenEstimate(context, input).inputTokens();
    }

    TokenEstimate tokenEstimate(
            PlanningContext context,
            SemanticTaskInput input
    ) {
        String systemMessage;
        String userMessage;
        String responseSchema;
        if (input.taskType()
                == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE) {
            var projection = promptEnvelopes.planningProjection(input);
            systemMessage = "";
            userMessage = projection.userMessage();
            responseSchema = projection.responseSchema()
                    .responseFormat().schema().toString();
        } else {
            UUID attemptRef = plannedCallId(context, input);
            var envelope = promptEnvelopes.create(attemptRef, input);
            systemMessage = envelope.systemMessage();
            userMessage = envelope.userMessage();
            responseSchema = envelope.responseFormat().schema().toString();
        }
        /*
         * gpt-oss uses the o200k tokenizer family. The fixed reserve accounts
         * for Ollama's chat/reasoning template and message framing, which are
         * outside the task envelope. Actual provider usage replaces estimates
         * in E2-20.
         */
        int systemTokens = MODEL_ENCODING.countTokens(
                systemMessage
        );
        int userTokens = MODEL_ENCODING.countTokens(
                userMessage
        );
        int responseSchemaTokens = MODEL_ENCODING.countTokens(
                responseSchema
        );
        int profilePromptTokens = input.taskType()
                == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
                ? CONFIGURABLE_EVALUATOR_PROMPT_TOKEN_RESERVE
                : 0;
        long tokens = (long) CHAT_TEMPLATE_TOKEN_RESERVE
                + systemTokens
                + userTokens
                + responseSchemaTokens
                + profilePromptTokens;
        int inputTokens = tokens > Integer.MAX_VALUE
                ? Integer.MAX_VALUE
                : Math.max(1, (int) tokens);
        return new TokenEstimate(
                CHAT_TEMPLATE_TOKEN_RESERVE,
                systemTokens,
                userTokens,
                responseSchemaTokens,
                profilePromptTokens,
                inputTokens,
                outputTokens(input.taskType())
        );
    }

    record TokenEstimate(
            int chatTemplateTokens,
            int systemTokens,
            int userTokens,
            int responseSchemaTokens,
            int profilePromptTokens,
            int inputTokens,
            int outputTokens
    ) {

        TokenEstimate {
            if (chatTemplateTokens < 0
                    || systemTokens < 0
                    || userTokens < 0
                    || responseSchemaTokens < 0
                    || profilePromptTokens < 0
                    || inputTokens < 1
                    || outputTokens < 1
                    || inputTokens != chatTemplateTokens
                    + systemTokens
                    + userTokens
                    + responseSchemaTokens
                    + profilePromptTokens) {
                throw new IllegalArgumentException(
                        "semantic token estimate is inconsistent"
                );
            }
        }

        int totalTokens() {
            return Math.addExact(inputTokens, outputTokens);
        }
    }

    private UUID plannedCallId(
            PlanningContext context,
            SemanticTaskInput input
    ) {
        return PushStableIds.forFact(
                context.evaluationSubjectId(),
                VERSION,
                input.taskType().name()
                        + ":"
                        + PushSemanticTaskInputFingerprint.digest(input)
                        + ":"
                        + context.configFingerprint()
        );
    }

    private void validateVersions(PlanningContext context) {
        for (SemanticTaskType taskType : context.taskVersions().keySet()) {
            PushSemanticBatchVersions versions =
                    context.versionsFor(taskType);
            SemanticTaskContract contract = taskContracts.require(
                    taskType
            );
            if (!validPromptBinding(versions, contract)
                    || !versions.rubricVersion().equals(
                    contract.rubric().rubricVersion()
            )
                    || !versions.rubricDigest().equals(
                    contract.rubric().rubricDigest()
            )
                    || !versions.outputSchemaVersion().equals(
                    contract.outputSchema().outputContractVersion()
            )
                    || !versions.outputSchemaDigest().equals(
                    contract.outputSchema().schemaDigest()
            )
                    || !MODEL_PROFILE.equals(
                    versions.modelCapabilityProfileVersion()
            )
                    || !PushSemanticBatchSanitizer.VERSION.equals(
                    versions.sanitizerVersion()
            )) {
                throw new IllegalArgumentException(
                        "semantic planner versions are not canonical"
                );
            }
        }
    }

    private static boolean validPromptBinding(
            PushSemanticBatchVersions versions,
            SemanticTaskContract contract
    ) {
        if (!managedProfileBinding(
                versions.evaluationProfileVersion()
        )) {
            return versions.promptVersion().equals(
                    contract.rubric().promptVersion()
            );
        }
        String binding = versions.promptVersion();
        return binding.matches(
                "built-in:[A-Za-z0-9][A-Za-z0-9_.:-]{0,149}"
        ) || binding.matches(
                "profile-version:[0-9a-f]{8}-[0-9a-f]{4}-"
                        + "[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:"
                        + "[1-9][0-9]{0,9}"
        ) || binding.matches(
                "evaluator-version:[0-9a-f]{8}-[0-9a-f]{4}-"
                        + "[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:"
                        + "[1-9][0-9]{0,9}"
        ) || contract.taskType() == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
                && binding.matches("evaluator-set:[0-9a-f]{64}");
    }

    private static boolean managedProfileBinding(String value) {
        return value.matches(
                "profile:[0-9a-f]{8}-[0-9a-f]{4}-"
                        + "[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:"
                        + "v[1-9][0-9]{0,9}"
        );
    }

    private static List<SemanticContentItem> canonicalItems(
            List<SemanticContentItem> items
    ) {
        List<SemanticContentItem> result = List.copyOf(
                Objects.requireNonNull(items, "items")
        );
        if (result.isEmpty()
                || result.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    "semantic planner items are required"
            );
        }
        Set<String> refs = new HashSet<>();
        Set<String> hashes = new HashSet<>();
        for (SemanticContentItem item : result) {
            if (!refs.add(item.itemRef())
                    || !hashes.add(item.contentHash())) {
                throw new IllegalArgumentException(
                        "semantic planner item bindings must be unique"
                );
            }
        }
        return result;
    }

    private static List<VerificationCandidate>
    boundedVerificationCandidates(
            SemanticContentItem item,
            List<VerificationCandidate> candidates,
            List<UnprocessedItem> unprocessed
    ) {
        List<VerificationCandidate> sorted = List.copyOf(
                        Objects.requireNonNull(candidates, "candidates")
                ).stream()
                .sorted(Comparator.comparing(
                        VerificationCandidate::candidateRef
                ))
                .toList();
        Set<String> references = new HashSet<>();
        EnumMap<CandidateFamily, Integer> counts =
                new EnumMap<>(CandidateFamily.class);
        List<VerificationCandidate> sourceBounded = new ArrayList<>();
        for (VerificationCandidate candidate : sorted) {
            Objects.requireNonNull(candidate, "candidate");
            new FindingVerifyTaskInput(item, candidate);
            if (!references.add(candidate.candidateRef())) {
                throw new IllegalArgumentException(
                        "semantic candidate references must be unique"
                );
            }
            CandidateFamily family = family(candidate);
            int count = counts.merge(family, 1, Integer::sum);
            if (count > family.maximum()) {
                unprocessed.add(new UnprocessedItem(
                        item.itemRef(),
                        candidate.candidateRef(),
                        SemanticTaskType.FINDING_VERIFY,
                        PlanningRejection
                                .SOURCE_CANDIDATE_LIMIT_EXCEEDED
                ));
            } else {
                sourceBounded.add(candidate);
            }
        }
        int admitted = Math.min(
                sourceBounded.size(),
                PushSemanticPlanningBudget.MAX_VERIFIER_CALLS_PER_ROW
        );
        for (int index = admitted;
             index < sourceBounded.size();
             index++) {
            unprocessed.add(new UnprocessedItem(
                    item.itemRef(),
                    sourceBounded.get(index).candidateRef(),
                    SemanticTaskType.FINDING_VERIFY,
                    PlanningRejection.VERIFIER_LIMIT_EXCEEDED
            ));
        }
        return List.copyOf(sourceBounded.subList(0, admitted));
    }

    private static List<ValidatedFindingInput> canonicalFindings(
            SemanticContentItem item,
            List<ValidatedFindingInput> findings
    ) {
        List<ValidatedFindingInput> result = List.copyOf(
                        Objects.requireNonNull(findings, "findings")
                ).stream()
                .sorted(Comparator.comparing(
                        ValidatedFindingInput::candidateRef
                ))
                .toList();
        Set<String> findingRefs = new HashSet<>();
        Set<String> candidateRefs = new HashSet<>();
        for (ValidatedFindingInput finding : result) {
            Objects.requireNonNull(finding, "finding");
            new RemediationTaskInput(item, finding);
            if (!findingRefs.add(finding.findingRef())
                    || !candidateRefs.add(finding.candidateRef())) {
                throw new IllegalArgumentException(
                        "validated finding bindings must be unique"
                );
            }
        }
        return result;
    }

    private static List<ConfigurableEvaluatorTaskInput>
    canonicalEvaluatorInputs(
            SemanticContentItem item,
            List<ConfigurableEvaluatorTaskInput> evaluatorInputs
    ) {
        List<ConfigurableEvaluatorTaskInput> source = List.copyOf(
                Objects.requireNonNull(evaluatorInputs, "evaluatorInputs")
        );
        Set<String> rules = new HashSet<>();
        List<ConfigurableEvaluatorTaskInput> result = new ArrayList<>();
        for (ConfigurableEvaluatorTaskInput input : source.stream()
                .sorted(Comparator
                        .comparing((ConfigurableEvaluatorTaskInput value) ->
                                value.evaluatorGroup().name())
                        .thenComparing(value -> value.items().getFirst()
                                .ruleCode().name()))
                .toList()) {
            Objects.requireNonNull(input, "evaluatorInput");
            if (input.items().size() != 1) {
                throw new IllegalArgumentException(
                        "One evaluator call must contain exactly one rule"
                );
            }
            var sortedItems = input.items().stream()
                    .sorted(Comparator.comparing(value ->
                            value.ruleCode().name()))
                    .toList();
            for (var ruleItem : sortedItems) {
                if (!ruleItem.content().equals(item)
                        || !ruleItem.contentHash().equals(
                        item.contentHash()
                )
                        || !rules.add(ruleItem.ruleCode().name())) {
                    throw new IllegalArgumentException(
                            "Evaluator rules must bind one content revision"
                    );
                }
            }
            result.add(new ConfigurableEvaluatorTaskInput(
                    input.evaluatorGroup(),
                    input.evaluatorVersion(),
                    sortedItems,
                    input.promptSelectionDigest(),
                    input.runtimeConfiguration()
            ));
        }
        return List.copyOf(result);
    }

    private static CandidateFamily family(
            VerificationCandidate candidate
    ) {
        return switch (candidate) {
            case ClaimVerificationCandidate ignored ->
                    CandidateFamily.CLAIM;
            case LanguageVerificationCandidate ignored ->
                    CandidateFamily.LANGUAGE;
            case ToneVerificationCandidate ignored ->
                    CandidateFamily.TONE;
        };
    }

    private static int outputTokens(SemanticTaskType taskType) {
        return PushSemanticTaskRuntimePolicy.outputTokens(taskType);
    }

    private static int contextTokens(SemanticTaskType taskType) {
        return PushSemanticTaskRuntimePolicy.contextTokens(taskType);
    }

    private static Set<String> itemRefs(SemanticTaskInput input) {
        return switch (input) {
            case ContentTaskInput content -> content.items().stream()
                    .map(SemanticContentItem::itemRef)
                    .collect(java.util.stream.Collectors.toCollection(
                            LinkedHashSet::new
                    ));
            case ConfigurableEvaluatorTaskInput evaluator ->
                    evaluator.items().stream()
                            .map(item -> item.content().itemRef())
                            .collect(java.util.stream.Collectors.toCollection(
                                    LinkedHashSet::new
                            ));
            case FindingVerifyTaskInput verification ->
                    Set.of(verification.item().itemRef());
            case RemediationTaskInput remediation ->
                    Set.of(remediation.item().itemRef());
        };
    }

    private static Set<String> unprocessedItemRefs(
            SemanticTaskInput input
    ) {
        if (input instanceof ConfigurableEvaluatorTaskInput evaluator) {
            return evaluator.items().stream()
                    .map(item -> item.itemRef())
                    .collect(java.util.stream.Collectors.toCollection(
                            LinkedHashSet::new
                    ));
        }
        return itemRefs(input);
    }

    private static String candidateRef(SemanticTaskInput input) {
        return switch (input) {
            case ContentTaskInput ignored -> null;
            case ConfigurableEvaluatorTaskInput ignored -> null;
            case FindingVerifyTaskInput verification ->
                    verification.candidate().candidateRef();
            case RemediationTaskInput remediation ->
                    remediation.validatedFinding().candidateRef();
        };
    }

    private final class PlanningAccumulator {

        private final PlanningContext context;
        private final PushSemanticPlanningBudget budget;
        private final Instant now;
        private final List<PlannedCall> calls = new ArrayList<>();
        private final List<UnprocessedItem> unprocessed =
                new ArrayList<>();

        private PlanningAccumulator(
                PlanningContext context,
                PushSemanticPlanningBudget budget,
                Instant now
        ) {
            this.context = context;
            this.budget = budget;
            this.now = now;
        }

        private void add(
                SemanticTaskInput input,
                StageDependency dependency
        ) {
            int estimatedInputTokens = inputTokens(context, input);
            int outputTokens = outputTokens(input.taskType());
            if (estimatedInputTokens + outputTokens
                    > contextTokens(input.taskType())) {
                reject(
                        input,
                        PlanningRejection.CONTEXT_LIMIT_EXCEEDED
                );
                return;
            }
            ReservationDecision reservation = budget.tryReserve(
                    context.profileSchemaVersion(),
                    input.taskType(),
                    itemRefs(input),
                    estimatedInputTokens,
                    outputTokens,
                    now
            );
            if (!reservation.accepted()) {
                reject(
                        input,
                        PlanningRejection.fromBudget(
                                reservation.rejection()
                        )
                );
                return;
            }
            UUID plannedCallId = plannedCallId(context, input);
            CreateSemanticBatchCommand command =
                    context.batchCommand(
                            input,
                            context.versionsFor(input.taskType())
                    );
            calls.add(new PlannedCall(
                    plannedCallId,
                    calls.size() + 1,
                    input.taskType(),
                    dependency,
                    command,
                    estimatedInputTokens,
                    outputTokens,
                    reservation.reservation().reservedTokens()
            ));
        }

        private void reject(
                SemanticTaskInput input,
                PlanningRejection rejection
        ) {
            for (String itemRef : unprocessedItemRefs(input)) {
                unprocessed.add(new UnprocessedItem(
                        itemRef,
                        candidateRef(input),
                        input.taskType(),
                        rejection
                ));
            }
        }

        private StagePlan finish() {
            return new StagePlan(
                    VERSION,
                    calls,
                    unprocessed,
                    budget.snapshot()
            );
        }
    }

    public record PlanningContext(
            UUID projectId,
            UUID runId,
            EvaluationSubjectType evaluationSubjectType,
            UUID evaluationSubjectId,
            String configFingerprint,
            Map<SemanticTaskType, PushSemanticBatchVersions> taskVersions,
            Instant retentionDeadline,
            PushEvaluatorExecutionPlan evaluatorPlan
    ) {

        public PlanningContext {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(
                    evaluationSubjectType,
                    "evaluationSubjectType"
            );
            Objects.requireNonNull(
                    evaluationSubjectId,
                    "evaluationSubjectId"
            );
            if (evaluationSubjectType
                    == EvaluationSubjectType.BATCH_RUN
                    && !runId.equals(evaluationSubjectId)) {
                throw new IllegalArgumentException(
                        "batch-run subject must equal run"
                );
            }
            if (configFingerprint == null
                    || !configFingerprint.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                        "configFingerprint must be a lowercase SHA-256 hash"
                );
            }
            EnumMap<SemanticTaskType, PushSemanticBatchVersions> copy =
                    new EnumMap<>(SemanticTaskType.class);
            copy.putAll(Objects.requireNonNull(
                    taskVersions,
                    "taskVersions"
            ));
            evaluatorPlan = Objects.requireNonNull(
                    evaluatorPlan,
                    "evaluatorPlan"
            );
            boolean exactFrozenPlan = copy.keySet().equals(
                    Set.copyOf(evaluatorPlan.taskTypes())
            );
            if (!exactFrozenPlan
                    || copy.values().stream()
                    .anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException(
                        "task versions must cover the exact evaluator plan"
                );
            }
            taskVersions = Map.copyOf(copy);
            Objects.requireNonNull(
                    retentionDeadline,
                    "retentionDeadline"
            );
        }

        private PushSemanticBatchVersions versionsFor(
                SemanticTaskType taskType
        ) {
            PushSemanticBatchVersions versions =
                    taskVersions.get(taskType);
            if (versions == null) {
                throw new IllegalArgumentException(
                        "semantic task versions are unavailable"
                );
            }
            return versions;
        }

        private String profileSchemaVersion() {
            return PushEvaluationProfileSchemaCatalog.CURRENT;
        }

        private CreateSemanticBatchCommand batchCommand(
                SemanticTaskInput input,
                PushSemanticBatchVersions versions
        ) {
            return new CreateSemanticBatchCommand(
                    projectId,
                    runId,
                    evaluationSubjectType,
                    evaluationSubjectId,
                    input,
                    configFingerprint,
                    versions,
                    retentionDeadline
            );
        }
    }

    public record PlannedCall(
            UUID plannedCallId,
            int sequence,
            SemanticTaskType taskType,
            StageDependency dependency,
            CreateSemanticBatchCommand batchCommand,
            int estimatedInputTokens,
            int maxOutputTokens,
            long reservedTokens
    ) {

        public PlannedCall {
            Objects.requireNonNull(plannedCallId, "plannedCallId");
            if (sequence < 1
                    || estimatedInputTokens < 1
                    || maxOutputTokens < 1
                    || reservedTokens
                    != (long) estimatedInputTokens + maxOutputTokens) {
                throw new IllegalArgumentException(
                        "planned semantic call counters are invalid"
                );
            }
            Objects.requireNonNull(taskType, "taskType");
            Objects.requireNonNull(dependency, "dependency");
            Objects.requireNonNull(batchCommand, "batchCommand");
            if (batchCommand.taskInput().taskType() != taskType) {
                throw new IllegalArgumentException(
                        "planned semantic task binding is invalid"
                );
            }
        }

        @Override
        public String toString() {
            return "PlannedCall[plannedCallId="
                    + plannedCallId
                    + ", sequence="
                    + sequence
                    + ", taskType="
                    + taskType
                    + ", dependency="
                    + dependency
                    + ", estimatedInputTokens="
                    + estimatedInputTokens
                    + ", maxOutputTokens="
                    + maxOutputTokens
                    + ", reservedTokens="
                    + reservedTokens
                    + ", privateInput=[REDACTED]]";
        }
    }

    public record StagePlan(
            String plannerVersion,
            List<PlannedCall> calls,
            List<UnprocessedItem> unprocessed,
            PushSemanticPlanningBudget.BudgetSnapshot budgetSnapshot
    ) {

        public StagePlan {
            if (!VERSION.equals(plannerVersion)) {
                throw new IllegalArgumentException(
                        "semantic stage planner version is invalid"
                );
            }
            calls = List.copyOf(calls);
            unprocessed = List.copyOf(unprocessed);
            budgetSnapshot = Objects.requireNonNull(
                    budgetSnapshot,
                    "budgetSnapshot"
            );
            for (int index = 0; index < calls.size(); index++) {
                if (calls.get(index).sequence() != index + 1) {
                    throw new IllegalArgumentException(
                            "semantic plan sequence is invalid"
                    );
                }
            }
        }

        @Override
        public String toString() {
            return "StagePlan[plannerVersion="
                    + plannerVersion
                    + ", calls="
                    + calls.size()
                    + ", unprocessed="
                    + unprocessed.size()
                    + ", budgetSnapshot="
                    + budgetSnapshot
                    + "]";
        }
    }

    public record UnprocessedItem(
            String itemRef,
            String candidateRef,
            SemanticTaskType taskType,
            PlanningRejection reason
    ) {

        public UnprocessedItem {
            if (itemRef == null || itemRef.isBlank()) {
                throw new IllegalArgumentException(
                        "unprocessed item reference is required"
                );
            }
            Objects.requireNonNull(taskType, "taskType");
            Objects.requireNonNull(reason, "reason");
        }
    }

    public record MaterializedStagePlan(
            StagePlan stagePlan,
            List<PushSemanticBatchAccess> batches
    ) {

        public MaterializedStagePlan {
            stagePlan = Objects.requireNonNull(
                    stagePlan,
                    "stagePlan"
            );
            batches = List.copyOf(batches);
            if (batches.size() != stagePlan.calls().size()) {
                throw new IllegalArgumentException(
                        "materialized semantic plan is incomplete"
                );
            }
            for (int index = 0; index < batches.size(); index++) {
                if (batches.get(index).taskType()
                        != stagePlan.calls().get(index).taskType()) {
                    throw new IllegalArgumentException(
                            "materialized semantic plan order is invalid"
                    );
                }
            }
        }
    }

    public enum StageDependency {
        INITIAL_CONTENT,
        CONFIGURABLE_EVALUATOR_CHECK,
        FRESH_CANDIDATE_VERIFICATION,
        ACCEPTED_FINDING_REMEDIATION
    }

    public enum PlanningRejection {
        CONTEXT_LIMIT_EXCEEDED,
        SOURCE_CANDIDATE_LIMIT_EXCEEDED,
        VERIFIER_LIMIT_EXCEEDED,
        REMEDIATION_LIMIT_EXCEEDED,
        CONFIGURABLE_EVALUATOR_LIMIT_EXCEEDED,
        WALL_TIME_EXHAUSTED,
        RUN_CALL_BUDGET_EXHAUSTED,
        RUN_TOKEN_BUDGET_EXHAUSTED,
        ROW_CALL_BUDGET_EXHAUSTED,
        ROW_TOKEN_BUDGET_EXHAUSTED,
        VERIFIER_CALL_BUDGET_EXHAUSTED,
        REMEDIATION_CALL_BUDGET_EXHAUSTED,
        CONFIGURABLE_EVALUATOR_TASK_NOT_ADMITTED,
        CONFIGURABLE_EVALUATOR_CALL_BUDGET_EXHAUSTED;

        private static PlanningRejection fromBudget(
                BudgetRejection rejection
        ) {
            return valueOf(rejection.name());
        }
    }

    private enum CandidateFamily {
        CLAIM(5),
        LANGUAGE(5),
        TONE(3);

        private final int maximum;

        CandidateFamily(int maximum) {
            this.maximum = maximum;
        }

        private int maximum() {
            return maximum;
        }
    }
}
