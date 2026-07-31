package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticRemediationProjector.ServerValidatedFindingScope;
import com.svedentsov.qa.pushquality.application
        .PushSemanticResultReducer.AcceptedCandidate;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ValidatedFindingInput;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Backend allowlist connecting accepted rule codes to safe remediation
 * templates. No model-authored action expands this scope.
 */
@Component
public final class PushSemanticRemediationScopeRegistry {

    public static final String VERSION =
            "push-semantic-remediation-scope-v1";

    public ServerValidatedFindingScope require(
            AcceptedCandidate accepted
    ) {
        AcceptedCandidate required = Objects.requireNonNull(
                accepted,
                "accepted"
        );
        return require(
                required.candidateRef(),
                required.finding().ruleCode(),
                required.validatedFinding().evidence().field()
        );
    }

    public ServerValidatedFindingScope require(
            ValidatedFindingInput finding
    ) {
        ValidatedFindingInput required = Objects.requireNonNull(
                finding,
                "finding"
        );
        return require(
                required.candidateRef(),
                required.ruleCode(),
                required.evidence().field()
        );
    }

    private static ServerValidatedFindingScope require(
            String candidateRef,
            String ruleCode,
            SemanticContentField target
    ) {
        RemediationAction action = switch (ruleCode) {
            case "REQUIRES_FACT_CHECK" ->
                    RemediationAction.VERIFY_OR_REMOVE_CLAIM;
            case "UNNATURAL_LANGUAGE" ->
                    RemediationAction.FIX_LANGUAGE_OR_GRAMMAR;
            case "TITLE_BODY_CONTRADICTION",
                 "TITLE_BODY_REDUNDANCY" ->
                    RemediationAction.ALIGN_TITLE_AND_BODY;
            case "ARTIFICIAL_URGENCY",
                 "MANIPULATIVE_PRESSURE" ->
                    RemediationAction
                            .REPLACE_PRESSURE_WITH_NEUTRAL_CTA;
            case "UNCLEAR_MESSAGE",
                 "AMBIGUOUS_MESSAGE",
                 "INTRUSIVE_PERSONALIZATION",
                 "AMBIGUOUS_SEMANTIC_SAFETY_RISK" ->
                    RemediationAction.CLARIFY_BENEFIT_AND_ACTION;
            default -> throw new IllegalArgumentException(
                    "semantic finding has no remediation scope"
            );
        };
        return new ServerValidatedFindingScope(
                candidateRef,
                Set.of(action),
                List.of(target)
        );
    }
}
