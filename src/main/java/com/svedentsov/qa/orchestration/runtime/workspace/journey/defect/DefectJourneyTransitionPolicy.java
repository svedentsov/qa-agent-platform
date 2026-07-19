package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import org.springframework.stereotype.Component;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.JourneyStage;

/**
 * Исчерпывающий автомат стадий J3 без переходов назад и обхода подтверждения.
 */
@Component
public final class DefectJourneyTransitionPolicy {

    public void requireInitial(JourneyStage stage) {
        if (stage != JourneyStage.ANALYZED) {
            throw new IllegalStateException("J3_INITIAL_STAGE_INVALID");
        }
    }

    public void requireTransition(JourneyStage from, JourneyStage to) {
        boolean allowed = switch (from) {
            case ANALYZED -> to == JourneyStage.REPRODUCED || to == JourneyStage.REPRODUCTION_FAILED;
            case REPRODUCTION_FAILED -> to == JourneyStage.REPRODUCED
                || to == JourneyStage.REPRODUCTION_FAILED;
            case REPRODUCED -> to == JourneyStage.DEFECT_APPROVED
                || to == JourneyStage.DEFECT_REJECTED;
            case DEFECT_APPROVED -> to == JourneyStage.DEFECT_CREATED;
            case DEFECT_CREATED -> to == JourneyStage.RETEST_PASSED || to == JourneyStage.RETEST_FAILED;
            case RETEST_FAILED -> to == JourneyStage.RETEST_PASSED || to == JourneyStage.RETEST_FAILED;
            case DEFECT_REJECTED, RETEST_PASSED -> false;
        };
        if (!allowed) {
            throw new IllegalStateException("J3_TRANSITION_DENIED:" + from + "->" + to);
        }
    }
}
