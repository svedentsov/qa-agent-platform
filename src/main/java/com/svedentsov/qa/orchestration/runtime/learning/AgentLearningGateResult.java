package com.svedentsov.qa.orchestration.runtime.learning;

import java.util.List;

/**
 * Хранит компактный набор данных Agent Learning Gate Result, передаваемый внутри контура обучения agent runtime.
 */
record AgentLearningGateResult(
        AgentLearningGateVerdict verdict,
        List<String> hardFailures,
        List<String> softFindings,
        double scoreBefore,
        double scoreAfter
) {

    AgentLearningGateResult {
        hardFailures = List.copyOf(hardFailures == null ? List.of() : hardFailures);
        softFindings = List.copyOf(softFindings == null ? List.of() : softFindings);
    }

    double scoreDelta() {
        return scoreAfter - scoreBefore;
    }
}

