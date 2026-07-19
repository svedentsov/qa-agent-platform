package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.springframework.stereotype.Component;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.JourneyStage;

/** Запрещает обход подтверждения опасных действий и повторное выполнение терминальных снимков. */
@Component
public final class SecurityJourneyTransitionPolicy {

    public void requireInitial(JourneyStage stage) {
        if (stage != JourneyStage.PLANNED) {
            throw new IllegalStateException("J5_INITIAL_STAGE_INVALID");
        }
    }

    public void requireTransition(
        JourneyStage from,
        JourneyStage to,
        boolean dangerousPlan
    ) {
        boolean allowed = switch (from) {
            case PLANNED -> to == JourneyStage.DANGEROUS_ACTIONS_APPROVED
                || to == JourneyStage.DANGEROUS_ACTIONS_REJECTED
                || (to == JourneyStage.EXECUTED && !dangerousPlan);
            case DANGEROUS_ACTIONS_APPROVED -> to == JourneyStage.EXECUTED;
            case DANGEROUS_ACTIONS_REJECTED, EXECUTED -> false;
        };
        if (!allowed) {
            throw new IllegalStateException("J5_TRANSITION_DENIED:" + from + "->" + to);
        }
    }
}
