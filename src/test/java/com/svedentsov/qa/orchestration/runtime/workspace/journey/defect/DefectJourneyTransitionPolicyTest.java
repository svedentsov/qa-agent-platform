package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.JourneyStage;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DefectJourneyTransitionPolicyTest {

    private final DefectJourneyTransitionPolicy policy = new DefectJourneyTransitionPolicy();

    @Test
    void allowsOnlyTheExplicitHappyPath() {
        assertThatCode(() -> {
            policy.requireInitial(JourneyStage.ANALYZED);
            policy.requireTransition(JourneyStage.ANALYZED, JourneyStage.REPRODUCED);
            policy.requireTransition(JourneyStage.REPRODUCED, JourneyStage.DEFECT_APPROVED);
            policy.requireTransition(JourneyStage.DEFECT_APPROVED, JourneyStage.DEFECT_CREATED);
            policy.requireTransition(JourneyStage.DEFECT_CREATED, JourneyStage.RETEST_PASSED);
        }).doesNotThrowAnyException();
    }

    @Test
    void cannotCreateADefectBeforeReproductionAndApproval() {
        assertThatThrownBy(() -> policy.requireTransition(
            JourneyStage.ANALYZED, JourneyStage.DEFECT_CREATED
        ))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("J3_TRANSITION_DENIED:ANALYZED->DEFECT_CREATED");
        assertThatThrownBy(() -> policy.requireTransition(
            JourneyStage.REPRODUCED, JourneyStage.DEFECT_CREATED
        ))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aPassedRetestIsTerminal() {
        assertThatThrownBy(() -> policy.requireTransition(
            JourneyStage.RETEST_PASSED, JourneyStage.RETEST_FAILED
        )).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void enforcesTheCompleteFiniteTransitionTableIncludingRetriesAndTerminalStages() {
        Set<String> allowed = Set.of(
                "ANALYZED->REPRODUCED",
                "ANALYZED->REPRODUCTION_FAILED",
                "REPRODUCTION_FAILED->REPRODUCED",
                "REPRODUCTION_FAILED->REPRODUCTION_FAILED",
                "REPRODUCED->DEFECT_APPROVED",
                "REPRODUCED->DEFECT_REJECTED",
                "DEFECT_APPROVED->DEFECT_CREATED",
                "DEFECT_CREATED->RETEST_PASSED",
                "DEFECT_CREATED->RETEST_FAILED",
                "RETEST_FAILED->RETEST_PASSED",
                "RETEST_FAILED->RETEST_FAILED"
        );

        for (JourneyStage from : JourneyStage.values()) {
            for (JourneyStage to : JourneyStage.values()) {
                String transition = from + "->" + to;
                if (allowed.contains(transition)) {
                    assertThatCode(() -> policy.requireTransition(from, to))
                            .doesNotThrowAnyException();
                } else {
                    assertThatThrownBy(() -> policy.requireTransition(from, to))
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessage("J3_TRANSITION_DENIED:" + transition);
                }
            }
        }
    }

    @Test
    void rejectsEveryNonInitialStage() {
        for (JourneyStage stage : JourneyStage.values()) {
            if (stage == JourneyStage.ANALYZED) {
                assertThatCode(() -> policy.requireInitial(stage)).doesNotThrowAnyException();
            } else {
                assertThatThrownBy(() -> policy.requireInitial(stage))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("J3_INITIAL_STAGE_INVALID");
            }
        }
    }
}
