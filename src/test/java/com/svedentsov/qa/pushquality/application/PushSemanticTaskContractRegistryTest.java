package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.pushquality.application
        .PushSemanticTaskContractRegistry.SemanticTaskContract;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .FindingVerifyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRelationOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneSafetyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticJudgeSecurityContracts
        .InputTrust;
import com.svedentsov.qa.pushquality.domain.PushSemanticJudgeSecurityContracts
        .ToolMode;
import com.svedentsov.qa.pushquality.domain.PushSemanticJudgeSecurityContracts
        .ViolationDisposition;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .ForbiddenCapability;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Component;

import java.lang.reflect.Modifier;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticTaskContractRegistryTest {

    private final PushSemanticRubricRegistry rubricRegistry =
            new PushSemanticRubricRegistry();
    private final PushSemanticOutputSchemaRegistry schemaRegistry =
            new PushSemanticOutputSchemaRegistry();
    private final PushSemanticTaskContractRegistry registry =
            new PushSemanticTaskContractRegistry(
                    rubricRegistry,
                    schemaRegistry
            );

    @Test
    void bindsAllCurrentTasksToDistinctCanonicalOutputTypes() {
        assertThat(registry.all())
                .extracting(SemanticTaskContract::taskType)
                .containsExactly(SemanticTaskType.values());
        assertThat(registry.all())
                .extracting(SemanticTaskContract::outputType)
                .containsExactly(
                        ClaimExtractOutput.class,
                        LanguageRelationOutput.class,
                        ToneSafetyOutput.class,
                        ConfigurableEvaluatorOutput.class,
                        FindingVerifyOutput.class
                )
                .doesNotHaveDuplicates();
        assertThat(registry.all())
                .allSatisfy(contract -> {
                    assertThat(contract.rubric().taskType())
                            .isEqualTo(contract.taskType());
                    assertThat(contract.outputSchema().taskType())
                            .isEqualTo(contract.taskType());
                    assertThat(
                            contract.rubric().outputContractVersion()
                    ).isEqualTo(
                            contract.outputSchema()
                                    .outputContractVersion()
                    );
                    assertThat(
                            contract.outputSchema()
                                    .responseFormat()
                                    .strict()
                    ).isTrue();
                    assertThat(contract.securityPolicy().taskType())
                            .isEqualTo(contract.taskType());
                    assertThat(contract.securityPolicy().inputTrust())
                            .isEqualTo(InputTrust.UNTRUSTED_DATA);
                    assertThat(contract.securityPolicy().toolMode())
                            .isEqualTo(ToolMode.DISABLED);
                    assertThat(
                            contract.securityPolicy()
                                    .violationDisposition()
                    ).isEqualTo(ViolationDisposition.REJECT_NO_RETRY);
                });
    }

    @Test
    void claimExtractionUsesItsExactRubricSchemaAndTypedOutput() {
        SemanticTaskContract claim = registry.require(
                SemanticTaskType.CLAIM_EXTRACT
        );

        assertThat(claim.rubric()).isSameAs(rubricRegistry.require(
                SemanticTaskType.CLAIM_EXTRACT
        ));
        assertThat(claim.outputSchema()).isSameAs(schemaRegistry.require(
                SemanticTaskType.CLAIM_EXTRACT
        ));
        assertThat(claim.outputType())
                .isEqualTo(ClaimExtractOutput.class);
        assertThat(claim.outputSchema().outputContractVersion())
                .isEqualTo("claim-extract-v1");
        assertThat(claim.rubric().allowedOutputConcepts())
                .contains(
                        "CLAIM_TYPE",
                        "CONTENT_FIELD",
                        "EVIDENCE_SPAN",
                        "EXACT_EXCERPT",
                        "EXPLICIT_LITERAL"
                );
        assertThat(claim.rubric().forbiddenCapabilities())
                .contains(
                        ForbiddenCapability.SCORE,
                        ForbiddenCapability.SEVERITY,
                        ForbiddenCapability.ROW_VERDICT,
                        ForbiddenCapability.INVENTED_FACT,
                        ForbiddenCapability.SELF_REPORTED_CONFIDENCE
                );
        assertThat(ClaimCandidate.class.getRecordComponents())
                .extracting(component -> component.getName())
                .containsExactly(
                        "claimType",
                        "evidence",
                        "normalizedLiteral",
                        "rationaleCode"
                )
                .doesNotContain(
                        "truth",
                        "severity",
                        "score",
                        "verdict",
                        "guidance",
                        "rewrittenContent"
                );
    }

    @Test
    void configurableEvaluatorUsesASeparateStrictContractFromSafetyTone() {
        SemanticTaskContract configurableEvaluator = registry.require(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
        SemanticTaskContract safetyTone = registry.require(
                SemanticTaskType.TONE_SAFETY_CLASSIFY
        );

        assertThat(configurableEvaluator.outputType()).isEqualTo(ConfigurableEvaluatorOutput.class);
        assertThat(configurableEvaluator.outputSchema().outputContractVersion())
                .isEqualTo("configurable-evaluator-v1");
        assertThat(configurableEvaluator.outputSchema().responseFormat().strict()).isTrue();
        assertThat(configurableEvaluator.rubric().allowedOutputConcepts())
                .contains(
                        "EVALUATOR_RULE_FAMILY",
                        "EVALUATOR_RULE_CODE",
                        "EVALUATOR_OUTCOME"
                )
                .doesNotContain("TONE_CATEGORY");
        assertThat(configurableEvaluator.outputType()).isNotEqualTo(
                safetyTone.outputType()
        );
        assertThat(configurableEvaluator.rubric().rubricDigest()).isNotEqualTo(
                safetyTone.rubric().rubricDigest()
        );
        assertThat(configurableEvaluator.outputSchema().schemaDigest()).isNotEqualTo(
                safetyTone.outputSchema().schemaDigest()
        );
    }

    @Test
    void numericEvaluatorUsesScoreReasonAndEvidenceWithoutBusinessStatuses() {
        SemanticTaskContract numeric = registry.require(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            "configurable-evaluator-score-v2"
        );

        assertThat(numeric.outputType())
            .isEqualTo(ConfigurableEvaluatorScoreOutput.class);
        assertThat(numeric.outputSchema().outputContractVersion())
            .isEqualTo("configurable-evaluator-score-v2");
        assertThat(numeric.rubric().allowedOutputConcepts())
            .containsExactly(
                "EVALUATOR_SCORE",
                "SCORE_REASON",
                "CONTENT_FIELD",
                "EXACT_QUOTE",
                "QUOTE_OCCURRENCE"
            )
            .doesNotContain(
                "EVALUATOR_OUTCOME",
                "EVALUATOR_REASON_CODE",
                "ABSTAIN_REASON"
            );
        assertThat(numeric.rubric().forbiddenCapabilities())
            .doesNotContain(ForbiddenCapability.SCORE)
            .contains(
                ForbiddenCapability.SEVERITY,
                ForbiddenCapability.HARD_GATE,
                ForbiddenCapability.ROW_VERDICT,
                ForbiddenCapability.BATCH_VERDICT,
                ForbiddenCapability.CHAIN_OF_THOUGHT
            );
        assertThat(numeric.rubric().rubricDigest())
            .isNotEqualTo(registry.require(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
            ).rubric().rubricDigest());
    }

    @Test
    void doesNotExposeAConstructorForCounterfeitBindings() {
        assertThat(SemanticTaskContract.class.getDeclaredConstructors())
                .allSatisfy(constructor -> assertThat(
                        Modifier.isPrivate(constructor.getModifiers())
                ).isTrue());
    }

    @Test
    void remainsAnImmutableBackendRegistryNotASeparateAgent() {
        Class<?> type = PushSemanticTaskContractRegistry.class;

        assertThat(QaAgent.class.isAssignableFrom(type)).isFalse();
        assertThat(type.isAnnotationPresent(AgentMetadata.class)).isFalse();
        assertThat(type.isAnnotationPresent(Component.class)).isTrue();
        assertThat(registry.all()).isUnmodifiable();
    }
}
