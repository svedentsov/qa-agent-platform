package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushStableIds;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Deterministic finding order and identity shared by persistence operations. */
final class PushEvaluationFindingIndex {

    private PushEvaluationFindingIndex() {
    }

    static List<IndexedFinding> indexedFindings(
            PersistedRowEvaluation evaluation
    ) {
        List<IndexedFinding> indexed = new ArrayList<>();
        for (int index = 0; index < evaluation.findings().size(); index++) {
            indexed.add(new IndexedFinding(
                    index,
                    evaluation.findings().get(index)
            ));
        }
        return List.copyOf(indexed);
    }

    static UUID findingId(
            PersistedRowEvaluation evaluation,
            IndexedFinding indexed
    ) {
        RuleFinding finding = indexed.finding();
        return PushStableIds.forFact(
                evaluation.rowEvaluationId(),
                "finding",
                indexed.index() + ":" + finding.ruleCode()
                        + ":" + finding.ruleVersion()
        );
    }

    record IndexedFinding(int index, RuleFinding finding) {
    }
}
