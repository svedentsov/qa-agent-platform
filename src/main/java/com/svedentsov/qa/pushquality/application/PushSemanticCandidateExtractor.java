package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialResultValidator.ValidatedInitialStages;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRelationOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneSafetyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ClaimVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .LanguageVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ToneVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .VerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Converts grounded initial model outputs into server-authored, stable
 * verification candidates. Candidate references are deterministic digests;
 * the model never chooses or mutates them.
 */
@Component
public final class PushSemanticCandidateExtractor {

    public static final String VERSION =
            "push-semantic-candidate-extractor-v1";
    private static final int MAX_CANDIDATES = 13;

    public List<VerificationCandidate> extract(
            SemanticContentItem item,
            ValidatedInitialStages initial
    ) {
        SemanticContentItem requiredItem = Objects.requireNonNull(
                item,
                "item"
        );
        ValidatedInitialStages requiredInitial = Objects.requireNonNull(
                initial,
                "initial"
        );
        List<VerificationCandidate> candidates = new ArrayList<>();
        if (requiredInitial.contains(SemanticTaskType.CLAIM_EXTRACT)) {
            extractClaims(requiredItem, requiredInitial, candidates);
        }
        if (requiredInitial.contains(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE
        )) {
            extractLanguage(requiredItem, requiredInitial, candidates);
        }
        if (requiredInitial.contains(SemanticTaskType.TONE_SAFETY_CLASSIFY)) {
            extractTone(requiredItem, requiredInitial, candidates);
        }
        if (candidates.size() > MAX_CANDIDATES) {
            throw rejected();
        }
        Set<String> references = new HashSet<>();
        for (VerificationCandidate candidate : candidates) {
            if (!references.add(candidate.candidateRef())) {
                throw rejected();
            }
        }
        return List.copyOf(candidates);
    }

    private static void extractClaims(
            SemanticContentItem item,
            ValidatedInitialStages initial,
            List<VerificationCandidate> target
    ) {
        var output = initial.require(SemanticTaskType.CLAIM_EXTRACT)
                .grounded()
                .validated()
                .output();
        if (!(output instanceof ClaimExtractOutput claims)) {
            throw rejected();
        }
        claims.results().forEach(result -> {
            requireItem(item, result.itemRef(), result.contentHash());
            result.claimCandidates().forEach(candidate ->
                    target.add(new ClaimVerificationCandidate(
                            candidateRef(
                                    SemanticTaskType.CLAIM_EXTRACT,
                                    item,
                                    candidate
                            ),
                            item.itemRef(),
                            item.contentHash(),
                            candidate
                    )));
        });
    }

    private static void extractLanguage(
            SemanticContentItem item,
            ValidatedInitialStages initial,
            List<VerificationCandidate> target
    ) {
        var output = initial.require(
                        SemanticTaskType.LANGUAGE_RELATION_EVALUATE
                )
                .grounded()
                .validated()
                .output();
        if (!(output instanceof LanguageRelationOutput language)) {
            throw rejected();
        }
        language.results().forEach(result -> {
            requireItem(item, result.itemRef(), result.contentHash());
            result.signals().stream()
                    .filter(signal -> signal.ordinalValue() > 0)
                    .forEach(candidate -> target.add(
                            new LanguageVerificationCandidate(
                                    candidateRef(
                                            SemanticTaskType
                                                    .LANGUAGE_RELATION_EVALUATE,
                                            item,
                                            candidate
                                    ),
                                    item.itemRef(),
                                    item.contentHash(),
                                    candidate
                            )
                    ));
        });
    }

    private static void extractTone(
            SemanticContentItem item,
            ValidatedInitialStages initial,
            List<VerificationCandidate> target
    ) {
        var output = initial.require(
                        SemanticTaskType.TONE_SAFETY_CLASSIFY
                )
                .grounded()
                .validated()
                .output();
        if (!(output instanceof ToneSafetyOutput tone)) {
            throw rejected();
        }
        tone.results().forEach(result -> {
            requireItem(item, result.itemRef(), result.contentHash());
            result.candidates().forEach(candidate ->
                    target.add(new ToneVerificationCandidate(
                            candidateRef(
                                    SemanticTaskType.TONE_SAFETY_CLASSIFY,
                                    item,
                                    candidate
                            ),
                            item.itemRef(),
                            item.contentHash(),
                            candidate
                    )));
        });
    }

    private static String candidateRef(
            SemanticTaskType taskType,
            SemanticContentItem item,
            Object candidate
    ) {
        return PushSemanticCanonicalTreeDigest.digest(
                VERSION,
                Map.of(
                        "taskType", taskType.name(),
                        "itemRef", item.itemRef(),
                        "contentHash", item.contentHash(),
                        "candidate", candidate
                )
        );
    }

    private static void requireItem(
            SemanticContentItem item,
            String itemRef,
            String contentHash
    ) {
        if (!item.itemRef().equals(itemRef)
                || !item.contentHash().equals(contentHash)) {
            throw rejected();
        }
    }

    private static IllegalArgumentException rejected() {
        return new IllegalArgumentException(
                "grounded semantic candidate binding is invalid"
        );
    }
}
