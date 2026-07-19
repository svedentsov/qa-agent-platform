package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.junit.jupiter.api.Test;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.JourneyStage;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecurityJourneyTransitionPolicyTest {

    private final SecurityJourneyTransitionPolicy policy = new SecurityJourneyTransitionPolicy();

    @Test
    void enforcesEveryInitialStageAndEverySafeOrDangerousTransition() {
        for (JourneyStage stage : JourneyStage.values()) {
            if (stage == JourneyStage.PLANNED) {
                assertThatCode(() -> policy.requireInitial(stage)).doesNotThrowAnyException();
            } else {
                assertThatThrownBy(() -> policy.requireInitial(stage))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("J5_INITIAL_STAGE_INVALID");
            }
        }

        for (boolean dangerousPlan : new boolean[]{false, true}) {
            for (JourneyStage from : JourneyStage.values()) {
                for (JourneyStage to : JourneyStage.values()) {
                    boolean allowed = from == JourneyStage.PLANNED
                            && (to == JourneyStage.DANGEROUS_ACTIONS_APPROVED
                            || to == JourneyStage.DANGEROUS_ACTIONS_REJECTED
                            || (to == JourneyStage.EXECUTED && !dangerousPlan));
                    allowed = allowed || (from == JourneyStage.DANGEROUS_ACTIONS_APPROVED
                            && to == JourneyStage.EXECUTED);
                    if (allowed) {
                        assertThatCode(() -> policy.requireTransition(from, to, dangerousPlan))
                                .doesNotThrowAnyException();
                    } else {
                        assertThatThrownBy(() -> policy.requireTransition(from, to, dangerousPlan))
                                .isInstanceOf(IllegalStateException.class)
                                .hasMessage("J5_TRANSITION_DENIED:" + from + "->" + to);
                    }
                }
            }
        }
    }
}
