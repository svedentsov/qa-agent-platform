package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.svedentsov.qa.pushquality.application.PushSemanticTaskContractRegistry.SemanticTaskContract;
import com.svedentsov.qa.pushquality.application.PushSemanticOutputSchemaRegistry.ScopedOutputSchema;
import com.svedentsov.qa.pushquality.application.PushSemanticDeterministicSignalEnricher.DeterministicEvidenceHint;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ClaimVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.LanguageVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ReferenceEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushCampaignContextContracts;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ToneVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.VerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.shared.llm.JsonSchemaResponseFormat;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.MAX_PROMPT_UTF8_BYTES;
import static com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ENVELOPE_VERSION;

/**
 * Sends the author-visible evaluator instruction with inline reference tables
 * together with canonical typed row data. Configurable checks never receive
 * an additional hidden evaluation rule.
 */
@Component
public final class PushSemanticPromptEnvelopeFactory {

    private static final int MAX_MESSAGE_BYTES = 131_072;
    private static final int MAX_PROMPT_MESSAGES_BYTES = 131_072;
    private static final int MAX_INDEXED_FIELD_CODE_POINTS = 4_096;
    private static final int MAX_PHRASE_WINDOWS = 96;
    private static final int MAX_PHRASE_WINDOW_SEGMENTS = 7;
    private static final int MAX_PHRASE_WINDOW_CODE_POINTS = 160;
    private static final String MESSAGE_TYPE =
        "SERVER_WRAPPED_UNTRUSTED_TASK_DATA";
    private static final ObjectMapper CANONICAL_JSON =
        JsonMapper.builder()
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .build();

    private final PushSemanticTaskContractRegistry taskContracts;

    @Autowired
    public PushSemanticPromptEnvelopeFactory(
        PushSemanticTaskContractRegistry taskContracts
    ) {
        this.taskContracts = Objects.requireNonNull(
            taskContracts,
            "taskContracts"
        );
    }

    /**
     * Creates an envelope with one effective evaluator instruction. The
     * separate user message contains row data only and cannot add rules.
     */
    public PromptEnvelope create(
        UUID stageAttemptRef,
        SemanticTaskInput taskInput,
        ProfileTaskInstruction profileInstruction
    ) {
        return create(
            stageAttemptRef,
            taskInput,
            profileInstruction,
            1
        );
    }

    public PromptEnvelope create(
        UUID stageAttemptRef,
        SemanticTaskInput taskInput,
        ProfileTaskInstruction profileInstruction,
        int attemptNumber
    ) {
        if (attemptNumber < 1
            || attemptNumber > PushSemanticRetryPolicy.MAX_ATTEMPTS) {
            throw new IllegalArgumentException(
                "attemptNumber is outside the semantic retry policy"
            );
        }
        UUID requiredAttemptRef = Objects.requireNonNull(
            stageAttemptRef,
            "stageAttemptRef"
        );
        SemanticTaskInput requiredInput = Objects.requireNonNull(
            taskInput,
            "taskInput"
        );
        ProfileTaskInstruction requiredInstruction = Objects.requireNonNull(
            profileInstruction,
            "profileInstruction"
        );
        SemanticTaskContract contract = taskContracts.require(requiredInput);
        ScopedOutputSchema responseSchema = taskContracts.responseSchema(
            requiredInput
        );
        if (requiredInstruction.taskType() != contract.taskType()) {
            throw new IllegalArgumentException(
                "Profile task instruction type does not match input"
            );
        }
        PlanningProjection planning = planningProjection(
            contract,
            requiredInput,
            responseSchema
        );
        String userMessage = planning.userMessage();
        String inputDigest = planning.inputDigest();
        List<SemanticContentField> evidenceFields = evidenceFields(
            requiredInput
        );
        String systemMessage = requiredInput
            instanceof ConfigurableEvaluatorTaskInput evaluator
            ? PushEvaluatorReferencePromptRenderer.renderInstruction(
                requiredInstruction.rawInstruction(),
                evaluator
            )
            : requiredInstruction.rawInstruction();
        int systemBytes = systemMessage.getBytes(StandardCharsets.UTF_8).length;
        int userBytes = userMessage.getBytes(StandardCharsets.UTF_8).length;
        if (systemBytes > MAX_MESSAGE_BYTES
            || userBytes > MAX_MESSAGE_BYTES
            || systemBytes + userBytes > MAX_PROMPT_MESSAGES_BYTES) {
            throw rejected(PromptViolation.PROMPT_SIZE_EXCEEDED);
        }
        String promptBindingDigest = requiredInstruction.promptDigest();
        String envelopeDigest = digest(
            ENVELOPE_VERSION,
            contract.taskType().name(),
            contract.rubric().rubricDigest(),
            responseSchema.schemaDigest(),
            contract.securityPolicy().policyDigest(),
            systemMessage,
            requiredInstruction.versionBinding(),
            promptBindingDigest,
            requiredAttemptRef.toString(),
            inputDigest
        );
        return new PromptEnvelope(
            contract,
            requiredAttemptRef,
            systemMessage,
            userMessage,
            inputDigest,
            envelopeDigest,
            responseSchema,
            requiredInstruction,
            evidenceFields,
            attemptNumber,
            requiredInput
        );
    }

    private static List<SemanticContentField> evidenceFields(
        SemanticTaskInput input
    ) {
        return input instanceof ConfigurableEvaluatorTaskInput evaluator
            ? PushConfigurableEvaluatorEvidenceFields.requireDeclared(
                evaluator.runtimeConfiguration()
            )
            : List.of();
    }

    /**
     * Canonical data-only request projection used while reserving context.
     * It deliberately contains no evaluator instruction: only execution may
     * resolve and apply the exact stored prompt version.
     */
    PlanningProjection planningProjection(SemanticTaskInput taskInput) {
        SemanticTaskInput requiredInput = Objects.requireNonNull(
            taskInput,
            "taskInput"
        );
        SemanticTaskContract contract = taskContracts.require(requiredInput);
        return planningProjection(
            contract,
            requiredInput,
            taskContracts.responseSchema(requiredInput)
        );
    }

    private static PlanningProjection planningProjection(
        SemanticTaskContract contract,
        SemanticTaskInput taskInput,
        ScopedOutputSchema responseSchema
    ) {
        Object visibleInput;
        if (taskInput instanceof ConfigurableEvaluatorTaskInput evaluator) {
            visibleInput = configurableEvaluatorTaskData(evaluator);
        } else {
            Map<String, Object> root = new LinkedHashMap<>();
            root.put("envelopeVersion", ENVELOPE_VERSION);
            root.put("messageType", MESSAGE_TYPE);
            root.put("semanticTaskType", contract.taskType().name());
            root.put(
                "serverContract",
                serverContract(contract, responseSchema)
            );
            root.put("untrustedData", taskData(taskInput));
            visibleInput = root;
        }
        String canonicalDataMessage;
        try {
            canonicalDataMessage = CANONICAL_JSON.writeValueAsString(
                visibleInput
            );
        } catch (JsonProcessingException exception) {
            throw rejected(PromptViolation.SERIALIZATION_FAILED);
        }
        String userMessage = canonicalDataMessage;
        if (userMessage.getBytes(StandardCharsets.UTF_8).length
            > MAX_MESSAGE_BYTES) {
            throw rejected(PromptViolation.PROMPT_SIZE_EXCEEDED);
        }
        return new PlanningProjection(
            userMessage,
            responseSchema,
            digest(userMessage)
        );
    }

    /**
     * Returns whether the current immutable factories can reproduce the exact
     * version binding captured with a historical semantic batch.
     *
     * <p>This guard is deliberately stricter than checking the task type. It
     * prevents a newer server contract or schema from being displayed as the
     * request that was sent by an older attempt.</p>
     */
    boolean matchesHistoricalVersions(
        PushSemanticBatchVersions versions,
        SemanticTaskType taskType,
        ProfileTaskInstruction profileInstruction
    ) {
        PushSemanticBatchVersions required = Objects.requireNonNull(
            versions,
            "versions"
        );
        SemanticTaskContract contract = taskContracts.require(
            Objects.requireNonNull(taskType, "taskType"),
            required.outputSchemaVersion()
        );
        if (profileInstruction == null
            || profileInstruction.taskType() != contract.taskType()) {
            return false;
        }
        String promptVersion = profileInstruction.versionBinding();
        String promptDigest = profileInstruction.promptDigest();
        return promptVersionMatches(
            required.promptVersion(),
            promptVersion,
            contract.taskType()
        )
            && required.promptDigest().equals(promptDigest)
            && required.rubricVersion().equals(
            contract.rubric().rubricVersion()
        )
            && required.rubricDigest().equals(
            contract.rubric().rubricDigest()
        )
            && required.outputSchemaVersion().equals(
            contract.outputSchema().outputContractVersion()
        )
            && required.outputSchemaDigest().equals(
            contract.outputSchema().schemaDigest()
        );
    }

    private static boolean promptVersionMatches(
        String batchPromptVersion,
        String evaluatorPromptVersion,
        SemanticTaskType taskType
    ) {
        if (batchPromptVersion.equals(evaluatorPromptVersion)) {
            return true;
        }
        return taskType == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
            && batchPromptVersion.matches("evaluator-set:[0-9a-f]{64}")
            && evaluatorPromptVersion.matches(
            "evaluator-version:[0-9a-f]{8}-[0-9a-f]{4}-"
                + "[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:"
                + "[1-9][0-9]{0,9}"
        );
    }

    boolean isCanonical(PromptEnvelope envelope) {
        if (envelope == null) {
            return false;
        }
        SemanticTaskInput canonicalInput = envelope.canonicalTaskInput;
        SemanticTaskContract canonical = taskContracts.require(canonicalInput);
        ProfileTaskInstruction instruction = envelope.profileInstruction();
        if (instruction == null
            || instruction.taskType() != canonical.taskType()) {
            return false;
        }
        ScopedOutputSchema expectedSchema = taskContracts.responseSchema(
            canonicalInput
        );
        PlanningProjection expectedPlanning = planningProjection(
            canonical,
            canonicalInput,
            expectedSchema
        );
        String expectedSystemMessage = canonicalInput
            instanceof ConfigurableEvaluatorTaskInput evaluator
            ? PushEvaluatorReferencePromptRenderer.renderInstruction(
                instruction.rawInstruction(),
                evaluator
            )
            : instruction.rawInstruction();
        String promptBindingDigest = instruction.promptDigest();
        String expectedInputDigest = expectedPlanning.inputDigest();
        int systemBytes = expectedSystemMessage.getBytes(
            StandardCharsets.UTF_8
        ).length;
        int userBytes = expectedPlanning.userMessage().getBytes(
            StandardCharsets.UTF_8
        ).length;
        if (systemBytes > MAX_MESSAGE_BYTES
            || userBytes > MAX_MESSAGE_BYTES
            || systemBytes + userBytes > MAX_PROMPT_MESSAGES_BYTES) {
            return false;
        }
        String expectedEnvelopeDigest = digest(
            ENVELOPE_VERSION,
            canonical.taskType().name(),
            canonical.rubric().rubricDigest(),
            envelope.responseSchema().schemaDigest(),
            canonical.securityPolicy().policyDigest(),
            expectedSystemMessage,
            instruction.versionBinding(),
            promptBindingDigest,
            envelope.stageAttemptRef().toString(),
            expectedInputDigest
        );
        return envelope.taskContract() == canonical
            && expectedSystemMessage.equals(
            envelope.systemMessage()
        )
            && expectedPlanning.userMessage().equals(envelope.userMessage())
            && expectedInputDigest.equals(envelope.inputDigest())
            && expectedSchema.equals(envelope.responseSchema())
            && expectedEnvelopeDigest.equals(
            envelope.envelopeDigest()
        );
    }

    private static Map<String, Object> serverContract(
        SemanticTaskContract contract,
        ScopedOutputSchema responseSchema
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put(
            "outputContractVersion",
            contract.outputSchema().outputContractVersion()
        );
        value.put(
            "promptVersion",
            contract.rubric().promptVersion()
        );
        value.put(
            "rubricDigest",
            contract.rubric().rubricDigest()
        );
        value.put(
            "rubricVersion",
            contract.rubric().rubricVersion()
        );
        value.put(
            "schemaDigest",
            responseSchema.schemaDigest()
        );
        value.put(
            "schemaName",
            responseSchema.responseFormat().name()
        );
        value.put(
            "securityPolicyDigest",
            contract.securityPolicy().policyDigest()
        );
        value.put(
            "securityPolicyVersion",
            contract.securityPolicy().policyVersion()
        );
        return value;
    }

    private static Map<String, Object> taskData(
        SemanticTaskInput input
    ) {
        return switch (input) {
            case ContentTaskInput content -> Map.of(
                "items",
                content.items().stream()
                    .map(item -> item(item, content.taskType()))
                    .toList()
            );
            case ConfigurableEvaluatorTaskInput evaluator -> configurableEvaluatorTaskData(evaluator);
            case FindingVerifyTaskInput verification -> Map.of(
                "candidate",
                candidate(verification.candidate()),
                "item",
                item(verification.item())
            );
        };
    }

    private static Map<String, Object> configurableEvaluatorTaskData(
        ConfigurableEvaluatorTaskInput input
    ) {
        List<Map<String, Object>> items = input.items().stream()
            .map(PushSemanticPromptEnvelopeFactory
                .configurableEvaluatorItem(
                    input.runtimeConfiguration()
                ))
            .toList();
        return items.size() == 1
            ? items.getFirst()
            : Map.of("items", items);
    }

    private static java.util.function.Function<ConfigurableEvaluatorItem,
        Map<String, Object>> configurableEvaluatorItem(
        com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
            .RuntimeConfiguration configuration
    ) {
        return item -> {
            Map<String, Object> value = new LinkedHashMap<>();
            configuration.inputs().forEach(input -> {
                switch (input.source()) {
                    case TITLE -> putOptionalText(
                        value,
                        input,
                        item.content().title()
                    );
                    case DESCRIPTION -> putOptionalText(
                        value,
                        input,
                        item.content().description()
                    );
                    case INSIGHT_TITLE -> putOptionalText(
                        value,
                        input,
                        item.content().insightTitle()
                    );
                    case INSIGHT_DESCRIPTION -> putOptionalText(
                        value,
                        input,
                        item.content().insightDescription()
                    );
                    case CAMPAIGN_CONTEXT -> putCampaignContext(
                        value,
                        input,
                        item.content().campaignContext()
                    );
                    case PROJECT_REFERENCE -> {
                        // Reference contents are rendered below as bounded
                        // Markdown tables. Provider lineage still retains the
                        // immutable source/version/digest metadata, but the
                        // model must not receive that transport boilerplate.
                    }
                }
            });
            return Map.copyOf(value);
        };
    }

    private static void putOptionalText(
        Map<String, Object> target,
        com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
            .InputVariable input,
        String source
    ) {
        if (source == null || source.isBlank()) {
            if (input.required()) {
                throw new IllegalArgumentException(
                    "Required evaluator input is missing: " + input.name()
                );
            }
            return;
        }
        target.put(input.name(), source);
    }

    private static void putCampaignContext(
        Map<String, Object> target,
        com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
            .InputVariable input,
        String campaignContext
    ) {
        if (campaignContext == null) {
            if (input.required()) {
                throw new IllegalArgumentException(
                    "Required evaluator input is missing: " + input.name()
                );
            }
            return;
        }
        String projected = input.inputSchemaVersion() == null
            ? campaignContext
            : PushCampaignContextContracts.canonicalize(
                input.inputSchemaVersion(),
                input.requiredJsonPointers(),
                campaignContext
            );
        target.put(input.name(), projected);
    }

    private static Map<String, Object> item(
        SemanticContentItem item
    ) {
        return item(item, null);
    }

    private static Map<String, Object> item(
        SemanticContentItem item,
        SemanticTaskType taskType
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("contentHash", item.contentHash());
        value.put("description", item.description());
        value.put("evidenceIndex", Map.of(
            "description", evidenceIndex(
                taskType,
                SemanticContentField.DESCRIPTION,
                item.description()
            ),
            "title", evidenceIndex(
                taskType,
                SemanticContentField.TITLE,
                item.title()
            )
        ));
        value.put(
            "deterministicSignals",
            item.deterministicSignals()
        );
        if (taskType == SemanticTaskType.LANGUAGE_RELATION_EVALUATE) {
            value.put(
                "deterministicEvidenceHints",
                PushSemanticDeterministicSignalEnricher.evidenceHints(
                        item.deterministicSignals(),
                        item.title(),
                        item.description()
                    ).stream()
                    .map(PushSemanticPromptEnvelopeFactory
                        ::deterministicEvidenceHint)
                    .toList()
            );
        } else if (taskType == SemanticTaskType.CLAIM_EXTRACT) {
            value.put(
                "deterministicEvidenceHints",
                PushSemanticDeterministicClaimEvidenceScanner
                    .scan(item).stream()
                    .map(PushSemanticPromptEnvelopeFactory
                        ::claimEvidenceHint)
                    .toList()
            );
        }
        value.put("itemRef", item.itemRef());
        value.put(
            "referenceEvidence",
            item.referenceEvidence().stream()
                .map(PushSemanticPromptEnvelopeFactory
                    ::referenceEvidence)
                .toList()
        );
        value.put("title", item.title());
        return value;
    }

    private static Map<String, Object> deterministicEvidenceHint(
        DeterministicEvidenceHint hint
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("endCodePoint", hint.endCodePoint());
        value.put("excerpt", hint.excerpt());
        value.put("field", hint.field().name());
        value.put("signalCode", hint.signalCode());
        value.put("startCodePoint", hint.startCodePoint());
        return value;
    }

    private static Map<String, Object> claimEvidenceHint(
        PushSemanticDeterministicClaimEvidenceScanner
            .ClaimEvidenceHint hint
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("claimType", hint.claimType().name());
        value.put("endCodePoint", hint.evidence().endCodePoint());
        value.put("excerpt", hint.evidence().excerpt());
        value.put("field", hint.evidence().field().name());
        value.put("normalizedLiteral", hint.normalizedLiteral());
        value.put("signalCode", "CLAIM_" + hint.claimType().name());
        value.put("startCodePoint", hint.evidence().startCodePoint());
        return value;
    }

    private static Map<String, Object> referenceEvidence(
        ReferenceEvidence evidence
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("evidenceRef", evidence.evidenceRef());
        value.put("factCode", evidence.factCode());
        value.put("factValue", evidence.factValue());
        value.put("kind", evidence.kind().name());
        value.put("snapshotHash", evidence.snapshotHash());
        value.put("subjectRef", evidence.subjectRef());
        return value;
    }

    private static Map<String, Object> evidenceIndex(
        SemanticTaskType taskType,
        SemanticContentField field,
        String source
    ) {
        if (taskType != SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE) {
            return legacyEvidenceIndex(source);
        }
        PushSemanticEvidenceIndex.FieldIndex index =
            PushSemanticEvidenceIndex.index(field, source);
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("codePointLength", index.codePointLength());
        value.put("complete", index.complete());
        value.put(
            "phraseWindows",
            index.phraseWindows().stream()
                .map(PushSemanticPromptEnvelopeFactory
                    ::evidenceWindow)
                .toList()
        );
        value.put(
            "phraseWindowsComplete",
            index.phraseWindowsComplete()
        );
        return value;
    }

    private static Map<String, Object> legacyEvidenceIndex(String source) {
        int codePointLength = source.codePointCount(0, source.length());
        boolean complete = codePointLength
            <= MAX_INDEXED_FIELD_CODE_POINTS;
        List<Map<String, Object>> segments = complete
            ? legacyEvidenceSegments(source, codePointLength)
            : List.of();
        LegacyPhraseWindowIndex phraseWindows = complete
            ? legacyEvidencePhraseWindows(source, segments)
            : new LegacyPhraseWindowIndex(List.of(), false);
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("codePointLength", codePointLength);
        value.put("complete", complete);
        value.put("phraseWindows", phraseWindows.windows());
        value.put(
            "phraseWindowsComplete",
            phraseWindows.complete()
        );
        value.put("segments", segments);
        return value;
    }

    private static LegacyPhraseWindowIndex legacyEvidencePhraseWindows(
        String source,
        List<Map<String, Object>> segments
    ) {
        List<Map<String, Object>> windows = new java.util.ArrayList<>();
        for (int start = 0; start < segments.size(); start++) {
            String first = (String) segments.get(start).get("excerpt");
            if (first.isEmpty()
                || legacyCodePointClass(first.codePointAt(0)) != 1) {
                continue;
            }
            int maximumEnd = Math.min(
                segments.size() - 1,
                start + MAX_PHRASE_WINDOW_SEGMENTS - 1
            );
            for (int end = start + 1; end <= maximumEnd; end++) {
                String last = (String) segments.get(end).get("excerpt");
                if (last.isEmpty()
                    || legacyCodePointClass(last.codePointAt(0)) == 0) {
                    continue;
                }
                int startCodePoint = (int) segments.get(start)
                    .get("startCodePoint");
                int endCodePoint = (int) segments.get(end)
                    .get("endCodePoint");
                if (endCodePoint - startCodePoint
                    > MAX_PHRASE_WINDOW_CODE_POINTS) {
                    break;
                }
                windows.add(legacyEvidenceSegment(
                    source,
                    startCodePoint,
                    endCodePoint
                ));
                if (windows.size() == MAX_PHRASE_WINDOWS) {
                    return new LegacyPhraseWindowIndex(windows, false);
                }
            }
        }
        return new LegacyPhraseWindowIndex(windows, true);
    }

    private static List<Map<String, Object>> legacyEvidenceSegments(
        String source,
        int codePointLength
    ) {
        if (codePointLength == 0) {
            return List.of();
        }
        List<Map<String, Object>> result = new java.util.ArrayList<>();
        int segmentStart = 0;
        int previousClass = legacyCodePointClass(source.codePointAt(0));
        for (int offset = 1; offset < codePointLength; offset++) {
            int utf16Offset = source.offsetByCodePoints(0, offset);
            int currentClass = legacyCodePointClass(
                source.codePointAt(utf16Offset)
            );
            if (currentClass != previousClass) {
                result.add(legacyEvidenceSegment(
                    source,
                    segmentStart,
                    offset
                ));
                segmentStart = offset;
                previousClass = currentClass;
            }
        }
        result.add(legacyEvidenceSegment(
            source,
            segmentStart,
            codePointLength
        ));
        return List.copyOf(result);
    }

    private static Map<String, Object> legacyEvidenceSegment(
        String source,
        int startCodePoint,
        int endCodePoint
    ) {
        int start = source.offsetByCodePoints(0, startCodePoint);
        int end = source.offsetByCodePoints(0, endCodePoint);
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("endCodePoint", endCodePoint);
        value.put("excerpt", source.substring(start, end));
        value.put("startCodePoint", startCodePoint);
        return value;
    }

    private static int legacyCodePointClass(int codePoint) {
        if (Character.isWhitespace(codePoint)) {
            return 0;
        }
        if (Character.isLetterOrDigit(codePoint)) {
            return 1;
        }
        return 2;
    }

    private static List<Object> evidenceWindow(
        EvidenceSpan window
    ) {
        return List.of(
            window.startCodePoint(),
            window.endCodePoint(),
            window.excerpt()
        );
    }

    private record LegacyPhraseWindowIndex(
        List<Map<String, Object>> windows,
        boolean complete
    ) {

        private LegacyPhraseWindowIndex {
            windows = List.copyOf(windows);
        }
    }

    private static Map<String, Object> candidate(
        VerificationCandidate candidate
    ) {
        Map<String, Object> value = candidateBinding(candidate);
        switch (candidate) {
            case ClaimVerificationCandidate claim -> {
                value.put("candidateType", "CLAIM");
                value.put(
                    "claimType",
                    claim.candidate().claimType().name()
                );
                value.put(
                    "normalizedLiteral",
                    claim.candidate().normalizedLiteral()
                );
                value.put(
                    "rationaleCode",
                    claim.candidate().rationaleCode().name()
                );
            }
            case LanguageVerificationCandidate language -> {
                value.put("candidateType", "LANGUAGE_RELATION");
                value.put(
                    "dimension",
                    language.candidate().dimension().name()
                );
                value.put(
                    "ordinalValue",
                    language.candidate().ordinalValue()
                );
                value.put(
                    "rationaleCode",
                    language.candidate().rationaleCode().name()
                );
                value.put(
                    "ruleCode",
                    language.candidate().ruleCode().name()
                );
            }
            case ToneVerificationCandidate tone -> {
                value.put("candidateType", "TONE_SAFETY");
                value.put(
                    "category",
                    tone.candidate().category().name()
                );
                value.put(
                    "rationaleCode",
                    tone.candidate().rationaleCode().name()
                );
            }
        }
        return value;
    }

    private static Map<String, Object> candidateBinding(
        VerificationCandidate candidate
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("candidateRef", candidate.candidateRef());
        value.put("contentHash", candidate.contentHash());
        value.put("evidence", evidence(candidate.evidence()));
        value.put("itemRef", candidate.itemRef());
        return value;
    }

    private static Map<String, Object> evidence(EvidenceSpan evidence) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("endCodePoint", evidence.endCodePoint());
        value.put("excerpt", evidence.excerpt());
        value.put("field", evidence.field().wireValue());
        value.put("startCodePoint", evidence.startCodePoint());
        return value;
    }

    private static PromptEnvelopeRejectedException rejected(
        PromptViolation violation
    ) {
        return new PromptEnvelopeRejectedException(violation);
    }

    private static String digest(String... values) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String value : values) {
                byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(Integer.BYTES)
                    .putInt(bytes.length)
                    .array());
                digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception exception) {
            throw new IllegalStateException(
                "Could not fingerprint semantic prompt envelope",
                exception
            );
        }
    }

    record PlanningProjection(
        String userMessage,
        ScopedOutputSchema responseSchema,
        String inputDigest
    ) {

        PlanningProjection {
            userMessage = Objects.requireNonNull(userMessage, "userMessage");
            responseSchema = Objects.requireNonNull(
                responseSchema,
                "responseSchema"
            );
            if (!digest(userMessage).equals(inputDigest)) {
                throw new IllegalArgumentException(
                    "Planning projection digest mismatch"
                );
            }
        }

        @Override
        public String toString() {
            return "PlanningProjection[inputDigest=" + inputDigest
                + ", responseSchemaDigest="
                + responseSchema.schemaDigest()
                + ", userMessage=[REDACTED]]";
        }
    }

    public enum PromptViolation {
        SERIALIZATION_FAILED,
        PROMPT_SIZE_EXCEEDED,
        PROMPT_CARD_SELECTION_MISMATCH
    }

    public static final class PromptEnvelopeRejectedException
        extends IllegalArgumentException {

        private final PromptViolation violation;

        private PromptEnvelopeRejectedException(
            PromptViolation violation
        ) {
            super(
                "semantic prompt envelope rejected: "
                    + violation.name()
            );
            this.violation = Objects.requireNonNull(
                violation,
                "violation"
            );
        }

        public PromptViolation violation() {
            return violation;
        }
    }

    public static final class PromptEnvelope {

        private final SemanticTaskContract taskContract;
        private final UUID stageAttemptRef;
        private final String systemMessage;
        private final String userMessage;
        private final String inputDigest;
        private final String envelopeDigest;
        private final ScopedOutputSchema responseSchema;
        private final ProfileTaskInstruction profileInstruction;
        private final List<SemanticContentField> evidenceFields;
        private final int attemptNumber;
        private final SemanticTaskInput canonicalTaskInput;

        private PromptEnvelope(
            SemanticTaskContract taskContract,
            UUID stageAttemptRef,
            String systemMessage,
            String userMessage,
            String inputDigest,
            String envelopeDigest,
            ScopedOutputSchema responseSchema,
            ProfileTaskInstruction profileInstruction,
            List<SemanticContentField> evidenceFields,
            int attemptNumber,
            SemanticTaskInput canonicalTaskInput
        ) {
            this.taskContract = Objects.requireNonNull(
                taskContract,
                "taskContract"
            );
            this.stageAttemptRef = Objects.requireNonNull(
                stageAttemptRef,
                "stageAttemptRef"
            );
            this.systemMessage = Objects.requireNonNull(
                systemMessage,
                "systemMessage"
            );
            this.userMessage = Objects.requireNonNull(
                userMessage,
                "userMessage"
            );
            this.inputDigest = Objects.requireNonNull(
                inputDigest,
                "inputDigest"
            );
            this.envelopeDigest = Objects.requireNonNull(
                envelopeDigest,
                "envelopeDigest"
            );
            this.responseSchema = Objects.requireNonNull(
                responseSchema,
                "responseSchema"
            );
            this.profileInstruction = Objects.requireNonNull(
                profileInstruction,
                "profileInstruction"
            );
            this.evidenceFields = List.copyOf(Objects.requireNonNull(
                evidenceFields,
                "evidenceFields"
            ));
            if (attemptNumber < 1
                || attemptNumber > PushSemanticRetryPolicy.MAX_ATTEMPTS) {
                throw new IllegalArgumentException(
                    "attemptNumber is outside the semantic retry policy"
                );
            }
            this.attemptNumber = attemptNumber;
            this.canonicalTaskInput = Objects.requireNonNull(
                canonicalTaskInput,
                "canonicalTaskInput"
            );
        }

        public SemanticTaskType taskType() {
            return taskContract.taskType();
        }

        public SemanticTaskContract taskContract() {
            return taskContract;
        }

        public UUID stageAttemptRef() {
            return stageAttemptRef;
        }

        public String systemMessage() {
            return systemMessage;
        }

        public String userMessage() {
            return userMessage;
        }

        public String inputDigest() {
            return inputDigest;
        }

        public String envelopeDigest() {
            return envelopeDigest;
        }

        public int attemptNumber() {
            return attemptNumber;
        }

        public JsonSchemaResponseFormat responseFormat() {
            return responseSchema.responseFormat();
        }

        public String responseSchemaDigest() {
            return responseSchema.schemaDigest();
        }

        private ScopedOutputSchema responseSchema() {
            return responseSchema;
        }

        ProfileTaskInstruction profileInstruction() {
            return profileInstruction;
        }

        private List<SemanticContentField> evidenceFields() {
            return evidenceFields;
        }

        @Override
        public String toString() {
            return "PromptEnvelope[taskType="
                + taskType()
                + ", stageAttemptRef="
                + stageAttemptRef
                + ", inputDigest="
                + inputDigest
                + ", envelopeDigest="
                + envelopeDigest
                + "]";
        }
    }

    /**
     * Exact trusted binding of an editable prompt to one semantic task.
     */
    public record ProfileTaskInstruction(
        SemanticTaskType taskType,
        String versionBinding,
        String rawInstruction,
        String rawUserInstruction,
        String promptDigest,
        ModelConfiguration modelConfiguration
    ) {

        public ProfileTaskInstruction {
            taskType = Objects.requireNonNull(taskType, "taskType");
            modelConfiguration = modelConfiguration == null
                ? ModelConfiguration.DEFAULT
                : modelConfiguration;
            versionBinding = requiredInstructionText(
                versionBinding,
                "versionBinding",
                160
            );
            rawInstruction = requiredInstructionText(
                rawInstruction,
                "rawInstruction",
                MAX_PROMPT_UTF8_BYTES
            );
            if (rawInstruction.getBytes(StandardCharsets.UTF_8).length
                > MAX_PROMPT_UTF8_BYTES) {
                throw new IllegalArgumentException(
                    "rawInstruction exceeds the profile prompt storage limit"
                );
            }
            if (rawUserInstruction != null) {
                throw new IllegalArgumentException(
                    "Only one visible evaluator prompt is supported"
                );
            }
            String exactDigest = rawSha256(rawInstruction);
            boolean evaluatorLineageDigest = versionBinding.startsWith(
                "evaluator-set:"
            ) || versionBinding.startsWith("evaluator-version:")
                || versionBinding.startsWith(
                    "global-evaluator-version:"
                );
            if (promptDigest == null
                || !promptDigest.matches("[0-9a-f]{64}")
                || (!promptDigest.equals(exactDigest)
                && !evaluatorLineageDigest)) {
                throw new IllegalArgumentException(
                    "promptDigest does not match profile prompt material"
                );
            }
        }

        public ProfileTaskInstruction(
            SemanticTaskType taskType,
            String versionBinding,
            String rawInstruction,
            String rawUserInstruction,
            String promptDigest
        ) {
            this(
                taskType, versionBinding, rawInstruction,
                rawUserInstruction, promptDigest,
                ModelConfiguration.DEFAULT
            );
        }

        /**
         * Convenience constructor for one exact stored system prompt.
         */
        public ProfileTaskInstruction(
            SemanticTaskType taskType,
            String versionBinding,
            String rawInstruction,
            String promptDigest
        ) {
            this(
                taskType,
                versionBinding,
                rawInstruction,
                null,
                promptDigest,
                ModelConfiguration.DEFAULT
            );
        }
    }

    private static String requiredInstructionText(
        String value,
        String field,
        int maximum
    ) {
        if (value == null || value.isBlank() || value.length() > maximum) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value;
    }

    static String rawSha256(String value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(
                    value.getBytes(StandardCharsets.UTF_8)
                )
            );
        } catch (Exception exception) {
            throw new IllegalStateException(
                "Could not fingerprint profile task instruction",
                exception
            );
        }
    }
}
