package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .RemediationTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;

/** Verifies that a typed task remains bound to its claimed private item. */
final class PushSemanticTaskInputBindingPolicy {

    private PushSemanticTaskInputBindingPolicy() {
    }

    static boolean matches(
            SemanticTaskInput input,
            SemanticContentItem claimedItem
    ) {
        return switch (input) {
            case ContentTaskInput content -> content.items().stream()
                    .allMatch(item -> same(item, claimedItem));
            case ConfigurableEvaluatorTaskInput evaluator ->
                    evaluator.items().stream().allMatch(ruleItem ->
                            ruleItem.contentHash().equals(
                                    claimedItem.contentHash()
                            ) && same(ruleItem.content(), claimedItem));
            case FindingVerifyTaskInput verification ->
                    same(verification.item(), claimedItem);
            case RemediationTaskInput remediation ->
                    same(remediation.item(), claimedItem);
        };
    }

    private static boolean same(
            SemanticContentItem actual,
            SemanticContentItem expected
    ) {
        return actual.itemRef().equals(expected.itemRef())
                && actual.contentHash().equals(expected.contentHash());
    }
}
