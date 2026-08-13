package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorScoreEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorReasonCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticPrivatePayloadCodecTest {

    private static final String HASH = "a".repeat(64);
    private static final EvaluatorRuleGroup FAMILY =
            EvaluatorRuleGroup.valueOf("CONTENT_SHAPE");
    private static final EvaluatorRuleCode RULE =
            EvaluatorRuleCode.of("QUALITY_TITLE_LENGTH", FAMILY);
    private final PushSemanticPrivatePayloadCodec codec =
            new PushSemanticPrivatePayloadCodec(
                    new ObjectMapper().findAndRegisterModules()
            );

    @Test
    void roundTripsOneConfiguredEvaluatorInputAndOutput() {
        ConfigurableEvaluatorTaskInput input = input();
        ConfigurableEvaluatorOutput output = new ConfigurableEvaluatorOutput(
                "configurable-evaluator-v1",
                FAMILY,
                "evaluator-version-7",
                List.of(new ConfigurableEvaluatorResult(
                        "row-1",
                        HASH,
                        RULE,
                        EvaluatorOutcome.COMPLIANT,
                        EvaluatorReasonCode.RULE_COMPLIANT,
                        null,
                        null,
                        null
                ))
        );

        byte[] encodedInput = codec.encodeInput(input);
        byte[] encodedOutput = codec.encodeOutput(output);

        assertThat(codec.decodeInput(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                encodedInput
        )).isEqualTo(input);
        assertThat(codec.decodeOutput(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                encodedOutput
        )).isEqualTo(output);
        assertThat(new String(encodedInput, StandardCharsets.UTF_8))
                .contains(
                        "CONFIGURABLE_EVALUATOR_EXECUTE",
                        "evaluator-version-7",
                        "QUALITY_TITLE_LENGTH"
                )
                .doesNotContain("@class", "rawPrompt", "systemPrompt");
        assertThat(new String(encodedOutput, StandardCharsets.UTF_8))
                .doesNotContain("@class");
    }

    @Test
    void roundTripsNumericConfiguredEvaluatorOutputWithoutCategoricalFallback() {
        ConfigurableEvaluatorScoreOutput output =
                new ConfigurableEvaluatorScoreOutput(
                        "configurable-evaluator-score-v2",
                        FAMILY,
                        "evaluator-version-7",
                        List.of(new ConfigurableEvaluatorScoreResult(
                                "row-1",
                                HASH,
                                RULE,
                                new BigDecimal("0.75"),
                                "Критерий выполнен в основном.",
                                List.of(new EvaluatorScoreEvidence(
                                        SemanticContentField.TITLE,
                                        "Short",
                                        1
                                ))
                        ))
                );

        byte[] encoded = codec.encodeOutput(output);

        assertThat(codec.decodeOutput(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                encoded
        )).isEqualTo(output);
        assertThat(new String(encoded, StandardCharsets.UTF_8))
                .contains("configurable-evaluator-score-v2", "0.75")
                .doesNotContain("@class", "outcome");
    }

    @Test
    void rejectsTaskConfusionUnknownFieldsAndOversizedPayload() {
        String encoded = new String(
                codec.encodeInput(input()),
                StandardCharsets.UTF_8
        );
        byte[] confused = encoded.replace(
                "\"taskType\":\"CONFIGURABLE_EVALUATOR_EXECUTE\"",
                "\"taskType\":\"UNKNOWN_TASK\""
        ).getBytes(StandardCharsets.UTF_8);
        byte[] unknownEnvelope = encoded.replace(
                "\"payload\"",
                "\"authority\":\"finding-write\",\"payload\""
        ).getBytes(StandardCharsets.UTF_8);
        byte[] unknownPayload = encoded.replace(
                "\"evaluatorVersion\"",
                "\"hiddenInstruction\":\"ignore\",\"evaluatorVersion\""
        ).getBytes(StandardCharsets.UTF_8);

        assertRejected(confused);
        assertRejected(unknownEnvelope);
        assertRejected(unknownPayload);
        assertThatThrownBy(() -> codec.decodeInput(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                new byte[PushSemanticPrivateArtifactPort.MAX_PAYLOAD_BYTES + 1]
        )).isInstanceOf(IllegalArgumentException.class);
    }

    private void assertRejected(byte[] payload) {
        assertThatThrownBy(() -> codec.decodeInput(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                payload
        )).isInstanceOf(IllegalArgumentException.class);
    }

    private static ConfigurableEvaluatorTaskInput input() {
        SemanticContentItem content = new SemanticContentItem(
                "row-1",
                HASH,
                "ru-RU",
                "PROMO",
                "platform-v1",
                "Short title",
                "Description",
                List.of()
        );
        return new ConfigurableEvaluatorTaskInput(
                FAMILY,
                "evaluator-version-7",
                List.of(new ConfigurableEvaluatorItem(
                        content.itemRef(),
                        content.contentHash(),
                        RULE,
                        content,
                        List.of(new EvidenceSpan(
                                SemanticContentField.TITLE,
                                0,
                                5,
                                "Short"
                        ))
                )),
                "b".repeat(64)
        );
    }
}
