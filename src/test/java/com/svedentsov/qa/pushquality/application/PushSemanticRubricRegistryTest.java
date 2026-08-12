package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.ForbiddenCapability;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.RubricDefinition;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.EnumSet;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticRubricRegistryTest {

    private final PushSemanticRubricRegistry registry =
            new PushSemanticRubricRegistry();

    @Test
    void retainsExactlySixPromptFreeLineageContracts() {
        var snapshot = registry.snapshot();

        assertThat(snapshot.registryVersion())
                .isEqualTo("push-semantic-rubrics-v1");
        assertThat(snapshot.registryDigest()).matches("[0-9a-f]{64}");
        assertThat(snapshot.definitions())
                .extracting(RubricDefinition::taskType)
                .containsExactlyInAnyOrder(SemanticTaskType.values());
        assertThat(snapshot.definitions())
                .extracting(RubricDefinition::rubricDigest)
                .allMatch(digest -> digest.matches("[0-9a-f]{64}"))
                .doesNotHaveDuplicates();
        assertThat(Arrays.stream(RubricDefinition.class.getRecordComponents())
                .map(component -> component.getName()))
                .doesNotContain("systemInstruction", "rawPrompt");
    }

    @Test
    void preservesPersistedConfigurableLineageWithoutKeepingItsPrompt() {
        assertThat(registry.require(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        )).satisfies(definition -> {
            assertThat(definition.promptVersion())
                    .isEqualTo("configurable-evaluator-prompt-v2");
            assertThat(definition.rubricVersion())
                    .isEqualTo("configurable-evaluator-rubric-v2");
            assertThat(definition.rubricDigest()).isEqualTo(
                    "eea86635d575e19f1bc4dc6b2b153c2c"
                            + "cba5aab4cba719b84b2df14dbf8c9f96"
            );
        });
    }

    @Test
    void everyContractForbidsModelAuthorityThroughTypedCapabilities() {
        EnumSet<ForbiddenCapability> mandatory = EnumSet.allOf(
                ForbiddenCapability.class
        );

        assertThat(registry.snapshot().definitions())
                .allSatisfy(definition -> {
                    assertThat(definition.forbiddenCapabilities())
                            .containsExactlyElementsOf(mandatory);
                    assertThat(definition.allowedOutputConcepts())
                            .doesNotContain(
                                    "SCORE",
                                    "SEVERITY",
                                    "VERDICT",
                                    "CONFIDENCE",
                                    "REWRITTEN_CONTENT",
                                    "FREE_TEXT"
                            );
                });
    }

    @Test
    void taskContractsKeepTheirMachineResponsibilitiesSeparate() {
        assertThat(registry.require(
                SemanticTaskType.CLAIM_EXTRACT
        ).allowedOutputConcepts()).contains("CLAIM_TYPE")
                .doesNotContain("ORDINAL_DIMENSION", "TONE_CATEGORY");
        assertThat(registry.require(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE
        ).allowedOutputConcepts()).contains("ORDINAL_DIMENSION")
                .doesNotContain("CLAIM_TYPE", "TONE_CATEGORY");
        assertThat(registry.require(
                SemanticTaskType.TONE_SAFETY_CLASSIFY
        ).allowedOutputConcepts()).contains("TONE_CATEGORY")
                .doesNotContain("CLAIM_TYPE", "ORDINAL_DIMENSION");
        assertThat(registry.require(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        ).allowedOutputConcepts()).contains(
                "EVALUATOR_RULE_FAMILY",
                "EVALUATOR_RULE_CODE",
                "EVALUATOR_OUTCOME"
        ).doesNotContain("TONE_CATEGORY", "CLAIM_TYPE", "ACTION_CODE");
        assertThat(registry.require(
                SemanticTaskType.FINDING_VERIFY
        ).allowedOutputConcepts()).contains("VERIFICATION_STATUS")
                .doesNotContain("ACTION_CODE");
        assertThat(registry.require(
                SemanticTaskType.REMEDIATION_PLAN
        ).allowedOutputConcepts()).contains("ACTION_CODE")
                .doesNotContain("EXACT_EXCERPT", "VERIFICATION_STATUS");
    }

    @Test
    void isAnImmutableBackendContractRegistryAndNotAPlatformAgent() {
        Class<?> type = PushSemanticRubricRegistry.class;

        assertThat(QaAgent.class.isAssignableFrom(type)).isFalse();
        assertThat(type.isAnnotationPresent(AgentMetadata.class)).isFalse();
        assertThat(type.isAnnotationPresent(Component.class)).isTrue();
        assertThat(registry.snapshot().definitions()).isUnmodifiable();
        assertThat(registry.require(
                SemanticTaskType.CLAIM_EXTRACT
        ).allowedOutputConcepts()).isUnmodifiable();
    }
}
