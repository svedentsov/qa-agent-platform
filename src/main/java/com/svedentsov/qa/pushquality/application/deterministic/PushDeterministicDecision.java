package com.svedentsov.qa.pushquality.application.deterministic;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorScoreEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** Shared typed result and evidence values for deterministic rule owners. */
public record PushDeterministicDecision(
    BigDecimal score,
    String reason,
    List<EvaluatorScoreEvidence> evidence
) {
    public PushDeterministicDecision {
        score = Objects.requireNonNull(score, "score");
        reason = Objects.requireNonNull(reason, "reason");
        evidence = List.copyOf(evidence);
    }

    public record Match(SemanticContentField field, String quote) {}
    public record Unit(boolean compliant, Match match, String note) {}
    public record FieldValue(SemanticContentField field, String value) {}
    public record Span(int start, int end) {}
}
