package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;
import com.fasterxml.jackson.databind.exc.ValueInstantiationException;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderResponseGuard.GuardedStructuredOutput;
import com.svedentsov.qa.pushquality.application.PushSemanticTaskContractRegistry.SemanticTaskContract;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorScoreEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Performs bounded typed decoding, not semantic validation or grounding.
 */
@Component
public final class PushSemanticTaskOutputDecoder {

    private static final int MAX_RAW_OUTPUT_LENGTH = 131_072;
    private static final ObjectMapper STRICT_MAPPER = JsonMapper.builder()
        .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .enable(
            DeserializationFeature
                .FAIL_ON_MISSING_CREATOR_PROPERTIES
        )
        .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
        .enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
        .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
        .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
        .build();

    private final PushSemanticTaskContractRegistry contracts;

    public PushSemanticTaskOutputDecoder(
        PushSemanticTaskContractRegistry contracts
    ) {
        this.contracts = Objects.requireNonNull(contracts, "contracts");
    }

    /**
     * Public semantic path accepts only a provider-guarded final channel.
     *
     * @param guardedOutput output bound to a secured semantic request
     * @return typed but still semantically untrusted task output
     */
    public PushSemanticTaskOutput decodeGuarded(
        GuardedStructuredOutput guardedOutput
    ) {
        if (guardedOutput == null) {
            throw decodingFailure(DecodeViolation.GUARDED_OUTPUT_MISSING);
        }
        return decodeUntrusted(
            guardedOutput.taskType(),
            guardedOutput.structuredOutput()
        );
    }

    /**
     * Decodes the compact provider shape and restores infrastructure binding
     * from the exact server-owned input. Model-visible JSON never needs to
     * repeat evaluator ids, hashes, rule codes, or version metadata.
     */
    public PushSemanticTaskOutput decodeGuarded(
        GuardedStructuredOutput guardedOutput,
        SemanticTaskInput taskInput
    ) {
        SemanticTaskInput requiredInput = Objects.requireNonNull(
            taskInput,
            "taskInput"
        );
        if (requiredInput.taskType()
            != SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE) {
            return decodeGuarded(guardedOutput);
        }
        if (guardedOutput == null) {
            throw decodingFailure(DecodeViolation.GUARDED_OUTPUT_MISSING);
        }
        if (guardedOutput.taskType() != requiredInput.taskType()) {
            throw decodingFailure(DecodeViolation.TASK_BINDING_MISMATCH);
        }
        String structuredOutput = guardedOutput.structuredOutput();
        if (structuredOutput == null
            || structuredOutput.length() > MAX_RAW_OUTPUT_LENGTH
            || structuredOutput.isBlank()) {
            throw decodingFailure(DecodeViolation.OUTPUT_BOUNDS_INVALID);
        }
        ConfigurableEvaluatorTaskInput evaluator =
            (ConfigurableEvaluatorTaskInput) requiredInput;
        if (evaluator.runtimeConfiguration().output().numeric()) {
            return decodeNumericEvaluator(structuredOutput, evaluator);
        }
        CompactConfigurableEvaluatorOutput compact;
        try {
            compact = STRICT_MAPPER.readValue(
                structuredOutput,
                CompactConfigurableEvaluatorOutput.class
            );
        } catch (JsonParseException failure) {
            throw decodingFailure(DecodeViolation.JSON_SYNTAX_INVALID);
        } catch (JsonMappingException failure) {
            throw decodingFailure(mappingViolation(failure));
        } catch (JsonProcessingException failure) {
            throw decodingFailure(DecodeViolation.JSON_PROCESSING_REJECTED);
        } catch (IllegalArgumentException failure) {
            throw decodingFailure(contractViolation(failure));
        }
        if (compact.results().size() != evaluator.items().size()) {
            throw decodingFailure(DecodeViolation.RESULT_BOUNDS_REJECTED);
        }
        List<ConfigurableEvaluatorResult> results = java.util.stream.IntStream
            .range(0, compact.results().size())
            .mapToObj(index -> {
                var item = evaluator.items().get(index);
                var result = compact.results().get(index);
                return new ConfigurableEvaluatorResult(
                    item.itemRef(),
                    item.contentHash(),
                    item.ruleCode(),
                    result.outcome(),
                    result.reasonCode(),
                    result.evidence(),
                    result.rationaleCode(),
                    result.abstainReason()
                );
            })
            .toList();
        return new ConfigurableEvaluatorOutput(
            "configurable-evaluator-v1",
            evaluator.evaluatorGroup(),
            evaluator.evaluatorVersion(),
            results
        );
    }

    private static ConfigurableEvaluatorScoreOutput decodeNumericEvaluator(
        String structuredOutput,
        ConfigurableEvaluatorTaskInput evaluator
    ) {
        CompactConfigurableEvaluatorScoreOutput compact;
        try {
            compact = STRICT_MAPPER.readValue(
                structuredOutput,
                CompactConfigurableEvaluatorScoreOutput.class
            );
        } catch (JsonParseException failure) {
            throw decodingFailure(DecodeViolation.JSON_SYNTAX_INVALID);
        } catch (JsonMappingException failure) {
            throw decodingFailure(mappingViolation(failure));
        } catch (JsonProcessingException failure) {
            throw decodingFailure(DecodeViolation.JSON_PROCESSING_REJECTED);
        } catch (IllegalArgumentException failure) {
            throw decodingFailure(contractViolation(failure));
        }
        if (compact.results().size() != evaluator.items().size()) {
            throw decodingFailure(DecodeViolation.RESULT_BOUNDS_REJECTED);
        }
        var scale = evaluator.runtimeConfiguration().output().scoreScale();
        try {
            if (compact.results().stream()
                .map(CompactConfigurableEvaluatorScoreResult::score)
                .anyMatch(score -> !scale.permits(score))) {
                throw decodingFailure(
                    DecodeViolation.EVALUATOR_SCORE_NOT_ALLOWED
                );
            }
        } catch (IllegalArgumentException failure) {
            throw decodingFailure(DecodeViolation.EVALUATOR_SCORE_NOT_ALLOWED);
        }
        if (compact.results().stream().anyMatch(result ->
            !PushEvaluatorReasonLanguagePolicy.isRussian(result.reason()))) {
            throw decodingFailure(
                DecodeViolation.EVALUATOR_REASON_LANGUAGE_REJECTED
            );
        }
        try {
            List<ConfigurableEvaluatorScoreResult> results =
                java.util.stream.IntStream
                    .range(0, compact.results().size())
                    .mapToObj(index -> {
                        var item = evaluator.items().get(index);
                        var result = compact.results().get(index);
                        return new ConfigurableEvaluatorScoreResult(
                            item.itemRef(),
                            item.contentHash(),
                            item.ruleCode(),
                            result.score(),
                            result.reason(),
                            result.evidence()
                        );
                    })
                    .toList();
            return new ConfigurableEvaluatorScoreOutput(
                "configurable-evaluator-score-v2",
                evaluator.evaluatorGroup(),
                evaluator.evaluatorVersion(),
                results
            );
        } catch (IllegalArgumentException failure) {
            throw decodingFailure(contractViolation(failure));
        }
    }

    /**
     * Decodes one model response into its task DTO. The returned value remains
     * untrusted until the validators and reducer from PCQG-E2-19 accept it.
     *
     * @param taskType server-selected narrow semantic task
     * @param rawJson  raw model response, never retained by this component
     * @return typed but untrusted semantic output
     */
    private PushSemanticTaskOutput decodeUntrusted(
        SemanticTaskType taskType,
        String rawJson
    ) {
        SemanticTaskContract contract = contracts.require(taskType);
        if (rawJson == null
            || rawJson.length() > MAX_RAW_OUTPUT_LENGTH
            || rawJson.isBlank()) {
            throw decodingFailure(DecodeViolation.OUTPUT_BOUNDS_INVALID);
        }
        PushSemanticTaskOutput output;
        try {
            output = STRICT_MAPPER.readValue(
                rawJson,
                contract.outputType()
            );
        } catch (JsonParseException failure) {
            throw decodingFailure(DecodeViolation.JSON_SYNTAX_INVALID);
        } catch (JsonMappingException failure) {
            throw decodingFailure(mappingViolation(failure));
        } catch (JsonProcessingException failure) {
            throw decodingFailure(DecodeViolation.JSON_PROCESSING_REJECTED);
        } catch (IllegalArgumentException failure) {
            throw decodingFailure(contractViolation(failure));
        }
        if (output == null
            || !contract.outputType().equals(output.getClass())
            || output.taskType() != taskType
            || !contract.outputSchema()
            .outputContractVersion()
            .equals(output.schemaVersion())) {
            throw decodingFailure(DecodeViolation.TASK_BINDING_MISMATCH);
        }
        return output;
    }

    private static DecodeRejectedException decodingFailure(
        DecodeViolation violation
    ) {
        return new DecodeRejectedException(violation);
    }

    private static DecodeViolation mappingViolation(
        JsonMappingException failure
    ) {
        if (failure instanceof UnrecognizedPropertyException) {
            return DecodeViolation.UNKNOWN_PROPERTY;
        }
        if (failure instanceof InvalidFormatException) {
            return DecodeViolation.INVALID_SCALAR_OR_ENUM;
        }
        if (failure instanceof ValueInstantiationException) {
            return contractViolation(failure);
        }
        if (failure instanceof MismatchedInputException) {
            return mismatchedViolation(failure);
        }
        return DecodeViolation.DTO_MAPPING_REJECTED;
    }

    private static DecodeViolation mismatchedViolation(
        JsonMappingException failure
    ) {
        String message = failure.getOriginalMessage();
        if (message == null) {
            return DecodeViolation.SHAPE_OR_REQUIRED_FIELD_INVALID;
        }
        if (message.contains("'schemaVersion'")) {
            return DecodeViolation.SCHEMA_VERSION_MISSING;
        }
        if (message.contains("'candidateRef'")) {
            return DecodeViolation.CANDIDATE_REF_MISSING;
        }
        if (message.contains("'status'")) {
            return DecodeViolation.STATUS_MISSING;
        }
        if (message.contains("'decision'")) {
            return DecodeViolation.DECISION_MISSING;
        }
        if (message.contains("'reasonCode'")) {
            return DecodeViolation.REASON_CODE_MISSING;
        }
        return DecodeViolation.SHAPE_OR_REQUIRED_FIELD_INVALID;
    }

    private static DecodeViolation contractViolation(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            String message = current.getMessage();
            if ("language ordinal value must be 0, 1, or 2"
                .equals(message)) {
                return DecodeViolation.LANGUAGE_ORDINAL_REJECTED;
            }
            if ("zero language signal cannot carry a problem"
                .equals(message)) {
                return DecodeViolation.LANGUAGE_ZERO_SIGNAL_REJECTED;
            }
            if ("language signal taxonomy is inconsistent"
                .equals(message)) {
                return DecodeViolation.LANGUAGE_TAXONOMY_REJECTED;
            }
            if ("language dimensions must be unique".equals(message)) {
                return DecodeViolation
                    .LANGUAGE_DUPLICATE_DIMENSION_REJECTED;
            }
            if ("claim rationale is outside the task taxonomy"
                .equals(message)
                || "normalizedLiteral must be bounded plain text"
                .equals(message)
                || "claim candidates must be unique".equals(message)
                || "claim candidates exceeds its bounded contract"
                .equals(message)) {
                return DecodeViolation.CLAIM_CANDIDATE_CONTRACT_REJECTED;
            }
            if ("tone rationale is outside the task taxonomy"
                .equals(message)) {
                return DecodeViolation.TONE_RATIONALE_REJECTED;
            }
            if ("tone categories must be unique".equals(message)) {
                return DecodeViolation.TONE_DUPLICATE_CATEGORY_REJECTED;
            }
            if ("tone candidates exceeds its bounded contract"
                .equals(message)) {
                return DecodeViolation.TONE_CANDIDATE_BOUNDS_REJECTED;
            }
            if (containsContractMessage(
                message,
                "Evaluator outcome payload is inconsistent"
            )) {
                return DecodeViolation
                    .EVALUATOR_OUTCOME_PAYLOAD_REJECTED;
            }
            if (containsContractMessage(
                message,
                "Configurable evaluator result is outside the declared rule family"
            )) {
                return DecodeViolation
                    .EVALUATOR_FAMILY_CONTRACT_REJECTED;
            }
            if (containsContractMessage(
                message,
                "evaluatorVersion must be a bounded version"
            ) || containsContractMessage(
                message,
                "semantic output schema version does not match task contract"
            )) {
                return DecodeViolation
                    .EVALUATOR_VERSION_CONTRACT_REJECTED;
            }
            if ("semantic results exceeds its bounded contract"
                .equals(message)) {
                return DecodeViolation.RESULT_BOUNDS_REJECTED;
            }
            if ("semantic result references must be unique"
                .equals(message)) {
                return DecodeViolation
                    .RESULT_REFERENCE_DUPLICATE_REJECTED;
            }
            if ("semantic result content hashes must be unique"
                .equals(message)) {
                return DecodeViolation
                    .RESULT_CONTENT_HASH_DUPLICATE_REJECTED;
            }
            if ("completed semantic result requires candidates".equals(message)
                || "NO_FINDINGS result cannot carry candidates"
                .equals(message)
                || "ABSTAIN result requires a reason and no candidates"
                .equals(message)) {
                return DecodeViolation.RESULT_STATE_CONTRACT_REJECTED;
            }
            if ("semantic evidence offsets are invalid".equals(message)
                || "excerpt is required".equals(message)
                || containsContractMessage(
                message,
                "unknown semantic content field"
            )) {
                return DecodeViolation.EVIDENCE_CONTRACT_REJECTED;
            }
            current = current.getCause();
        }
        return DecodeViolation.DTO_CONTRACT_REJECTED;
    }

    private static boolean containsContractMessage(
        String wrapperMessage,
        String contractMessage
    ) {
        return wrapperMessage != null
            && wrapperMessage.contains(contractMessage);
    }

    private record CompactConfigurableEvaluatorOutput(
        List<CompactConfigurableEvaluatorResult> results
    ) {
        private CompactConfigurableEvaluatorOutput {
            results = List.copyOf(Objects.requireNonNull(
                results,
                "results"
            ));
            if (results.isEmpty()
                || results.size() > 8
                || results.stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException(
                    "compact evaluator results exceed their bound"
                );
            }
        }
    }

    private record CompactConfigurableEvaluatorResult(
        com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
            .EvaluatorOutcome outcome,
        com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
            .EvaluatorReasonCode reasonCode,
        com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
            .EvidenceSpan evidence,
        com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
            .EvaluatorRationaleCode rationaleCode,
        com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
            .AbstainReason abstainReason
    ) {
        private CompactConfigurableEvaluatorResult {
            Objects.requireNonNull(outcome, "outcome");
        }
    }

    private record CompactConfigurableEvaluatorScoreOutput(
        List<CompactConfigurableEvaluatorScoreResult> results
    ) {
        private CompactConfigurableEvaluatorScoreOutput {
            results = List.copyOf(Objects.requireNonNull(
                results,
                "results"
            ));
            if (results.isEmpty()
                || results.size() > 8
                || results.stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException(
                    "compact numeric evaluator results exceed their bound"
                );
            }
        }
    }

    private record CompactConfigurableEvaluatorScoreResult(
        BigDecimal score,
        String reason,
        List<EvaluatorScoreEvidence> evidence
    ) {
        private CompactConfigurableEvaluatorScoreResult {
            Objects.requireNonNull(score, "score");
            Objects.requireNonNull(reason, "reason");
            evidence = List.copyOf(Objects.requireNonNull(
                evidence,
                "evidence"
            ));
        }
    }

    public enum DecodeViolation {
        GUARDED_OUTPUT_MISSING,
        OUTPUT_BOUNDS_INVALID,
        JSON_SYNTAX_INVALID,
        DTO_MAPPING_REJECTED,
        UNKNOWN_PROPERTY,
        INVALID_SCALAR_OR_ENUM,
        SHAPE_OR_REQUIRED_FIELD_INVALID,
        SCHEMA_VERSION_MISSING,
        CANDIDATE_REF_MISSING,
        STATUS_MISSING,
        DECISION_MISSING,
        REASON_CODE_MISSING,
        JSON_PROCESSING_REJECTED,
        CLAIM_CANDIDATE_CONTRACT_REJECTED,
        TONE_RATIONALE_REJECTED,
        TONE_DUPLICATE_CATEGORY_REJECTED,
        TONE_CANDIDATE_BOUNDS_REJECTED,
        EVALUATOR_OUTCOME_PAYLOAD_REJECTED,
        EVALUATOR_SCORE_NOT_ALLOWED,
        EVALUATOR_REASON_LANGUAGE_REJECTED,
        EVALUATOR_FAMILY_CONTRACT_REJECTED,
        EVALUATOR_VERSION_CONTRACT_REJECTED,
        LANGUAGE_ORDINAL_REJECTED,
        LANGUAGE_ZERO_SIGNAL_REJECTED,
        LANGUAGE_TAXONOMY_REJECTED,
        LANGUAGE_DUPLICATE_DIMENSION_REJECTED,
        RESULT_BOUNDS_REJECTED,
        RESULT_REFERENCE_DUPLICATE_REJECTED,
        RESULT_CONTENT_HASH_DUPLICATE_REJECTED,
        RESULT_STATE_CONTRACT_REJECTED,
        EVIDENCE_CONTRACT_REJECTED,
        DTO_CONTRACT_REJECTED,
        TASK_BINDING_MISMATCH
    }

    public static final class DecodeRejectedException
        extends IllegalArgumentException {

        private final DecodeViolation violation;

        private DecodeRejectedException(DecodeViolation violation) {
            super("semantic output does not match the selected task contract"
                + " [" + Objects.requireNonNull(violation, "violation")
                .name() + "]");
            this.violation = violation;
        }

        public DecodeViolation violation() {
            return violation;
        }
    }
}
