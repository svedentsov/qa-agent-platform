package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticDeterministicClaimEvidenceScanner.ClaimEvidenceHint;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Canonicalizes grounding for an already model-selected claim candidate.
 *
 * <p>Projection is allowed only when both the model candidate and the trusted
 * server hint are unique for that claim type. It never creates, removes or
 * reclassifies a candidate and leaves ambiguous input untouched.</p>
 */
@Component
public final class PushSemanticDeterministicClaimEvidenceProjector {

    public static final String VERSION =
            "push-semantic-deterministic-claim-projection-v1";

    public PushSemanticTaskOutput project(
            SemanticTaskInput input,
            PushSemanticTaskOutput output
    ) {
        SemanticTaskInput requiredInput = Objects.requireNonNull(
                input,
                "input"
        );
        PushSemanticTaskOutput requiredOutput = Objects.requireNonNull(
                output,
                "output"
        );
        if (!(requiredInput instanceof ContentTaskInput content)
                || requiredInput.taskType()
                != SemanticTaskType.CLAIM_EXTRACT
                || !(requiredOutput instanceof ClaimExtractOutput claims)) {
            return requiredOutput;
        }
        Map<String, SemanticContentItem> items = content.items().stream()
                .collect(Collectors.toUnmodifiableMap(
                        SemanticContentItem::itemRef,
                        Function.identity()
                ));
        return new ClaimExtractOutput(
                claims.schemaVersion(),
                claims.results().stream()
                        .map(result -> project(
                                result,
                                items.get(result.itemRef())
                        ))
                        .toList()
        );
    }

    private static ClaimItemResult project(
            ClaimItemResult result,
            SemanticContentItem item
    ) {
        if (item == null || result.claimCandidates().isEmpty()) {
            return result;
        }
        List<ClaimEvidenceHint> hints =
                PushSemanticDeterministicClaimEvidenceScanner.scan(item);
        if (hints.isEmpty()) {
            return result;
        }
        return new ClaimItemResult(
                result.itemRef(),
                result.contentHash(),
                result.status(),
                result.claimCandidates().stream()
                        .map(candidate -> project(
                                candidate,
                                result.claimCandidates(),
                                hints
                        ))
                        .toList(),
                result.abstainReason()
        );
    }

    private static ClaimCandidate project(
            ClaimCandidate candidate,
            List<ClaimCandidate> candidates,
            List<ClaimEvidenceHint> hints
    ) {
        ClaimType type = candidate.claimType();
        if (candidates.stream()
                .filter(value -> value.claimType() == type)
                .count() != 1) {
            return candidate;
        }
        List<ClaimEvidenceHint> sameTypeHints = hints.stream()
                .filter(hint -> hint.claimType() == type)
                .toList();
        if (sameTypeHints.size() != 1) {
            return candidate;
        }
        ClaimEvidenceHint hint = sameTypeHints.getFirst();
        if (!containsHint(candidate, hint)) {
            return candidate;
        }
        return new ClaimCandidate(
                candidate.claimType(),
                hint.evidence(),
                hint.normalizedLiteral(),
                candidate.rationaleCode()
        );
    }

    private static boolean containsHint(
            ClaimCandidate candidate,
            ClaimEvidenceHint hint
    ) {
        var candidateEvidence = candidate.evidence();
        var hintEvidence = hint.evidence();
        return candidateEvidence.field() == hintEvidence.field()
                && candidateEvidence.startCodePoint()
                <= hintEvidence.startCodePoint()
                && candidateEvidence.endCodePoint()
                >= hintEvidence.endCodePoint()
                && Normalizer.normalize(
                candidateEvidence.excerpt(),
                Normalizer.Form.NFC
        ).contains(hintEvidence.excerpt());
    }
}
