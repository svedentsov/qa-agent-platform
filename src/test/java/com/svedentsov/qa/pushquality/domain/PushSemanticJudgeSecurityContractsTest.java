package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushSemanticJudgeSecurityContracts
        .ContinuationMode;
import com.svedentsov.qa.pushquality.domain.PushSemanticJudgeSecurityContracts
        .InputTrust;
import com.svedentsov.qa.pushquality.domain.PushSemanticJudgeSecurityContracts
        .InstructionBoundary;
import com.svedentsov.qa.pushquality.domain.PushSemanticJudgeSecurityContracts
        .JudgeSecurityPolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticJudgeSecurityContracts
        .OutputAuthority;
import com.svedentsov.qa.pushquality.domain.PushSemanticJudgeSecurityContracts
        .ProviderStorage;
import com.svedentsov.qa.pushquality.domain.PushSemanticJudgeSecurityContracts
        .ReasoningRetention;
import com.svedentsov.qa.pushquality.domain.PushSemanticJudgeSecurityContracts
        .ToolMode;
import com.svedentsov.qa.pushquality.domain.PushSemanticJudgeSecurityContracts
        .ViolationDisposition;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticJudgeSecurityContractsTest {

    @Test
    void createsOneFailClosedPolicyForEveryNarrowTask() {
        assertThat(Arrays.stream(SemanticTaskType.values())
                .map(JudgeSecurityPolicy::create))
                .allSatisfy(policy -> {
                    assertThat(policy.policyVersion())
                            .isEqualTo(
                                    "push-semantic-judge-security-v1"
                            );
                    assertThat(policy.inputTrust())
                            .isEqualTo(InputTrust.UNTRUSTED_DATA);
                    assertThat(policy.instructionBoundary())
                            .isEqualTo(InstructionBoundary
                                    .SERVER_RUBRIC_SEPARATE_FROM_UNTRUSTED_DATA);
                    assertThat(policy.toolMode())
                            .isEqualTo(ToolMode.DISABLED);
                    assertThat(policy.outputAuthority())
                            .isEqualTo(
                                    OutputAuthority.EXACT_TASK_SCHEMA_ONLY
                            );
                    assertThat(policy.continuationMode())
                            .isEqualTo(ContinuationMode.DISABLED);
                    assertThat(policy.providerStorage())
                            .isEqualTo(ProviderStorage.DISABLED);
                    assertThat(policy.reasoningRetention())
                            .isEqualTo(ReasoningRetention
                                    .DISCARD_BEFORE_LOGGING_OR_PERSISTENCE);
                    assertThat(policy.violationDisposition())
                            .isEqualTo(
                                    ViolationDisposition.REJECT_NO_RETRY
                            );
                    assertThat(policy.policyDigest())
                            .matches("[0-9a-f]{64}");
                });
        assertThat(Arrays.stream(SemanticTaskType.values())
                .map(JudgeSecurityPolicy::create)
                .map(JudgeSecurityPolicy::policyDigest))
                .doesNotHaveDuplicates();
    }

    @Test
    void rejectsCounterfeitVersionDigestAndNullTask() {
        JudgeSecurityPolicy canonical = JudgeSecurityPolicy.create(
                SemanticTaskType.CLAIM_EXTRACT
        );

        assertThatThrownBy(() -> new JudgeSecurityPolicy(
                "push-semantic-judge-security-v2",
                canonical.taskType(),
                canonical.inputTrust(),
                canonical.instructionBoundary(),
                canonical.toolMode(),
                canonical.outputAuthority(),
                canonical.continuationMode(),
                canonical.providerStorage(),
                canonical.reasoningRetention(),
                canonical.violationDisposition(),
                canonical.policyDigest()
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unsupported");
        assertThatThrownBy(() -> new JudgeSecurityPolicy(
                canonical.policyVersion(),
                canonical.taskType(),
                canonical.inputTrust(),
                canonical.instructionBoundary(),
                canonical.toolMode(),
                canonical.outputAuthority(),
                canonical.continuationMode(),
                canonical.providerStorage(),
                canonical.reasoningRetention(),
                canonical.violationDisposition(),
                "0".repeat(64)
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("digest mismatch");
        assertThatThrownBy(() -> JudgeSecurityPolicy.create(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void exposesOnlyImmutableTypedPolicyState() {
        assertThat(JudgeSecurityPolicy.class.isRecord()).isTrue();
        assertThat(Modifier.isFinal(
                JudgeSecurityPolicy.class.getModifiers()
        )).isTrue();
        assertThat(JudgeSecurityPolicy.class.getRecordComponents())
                .extracting(component -> component.getName())
                .containsExactly(
                        "policyVersion",
                        "taskType",
                        "inputTrust",
                        "instructionBoundary",
                        "toolMode",
                        "outputAuthority",
                        "continuationMode",
                        "providerStorage",
                        "reasoningRetention",
                        "violationDisposition",
                        "policyDigest"
                );
    }
}
