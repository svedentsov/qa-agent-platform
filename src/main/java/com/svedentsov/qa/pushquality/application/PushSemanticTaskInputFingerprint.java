package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ClaimVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .LanguageVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .RemediationTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ReferenceEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ToneVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ValidatedFindingInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .VerificationCandidate;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Backend-computed, attempt-independent fingerprint of one typed task input.
 */
public final class PushSemanticTaskInputFingerprint {

    public static final String VERSION =
            "push-semantic-task-input-fingerprint-v1";

    private PushSemanticTaskInputFingerprint() {
    }

    public static String digest(SemanticTaskInput input) {
        SemanticTaskInput required = Objects.requireNonNull(input, "input");
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("semanticTaskType", required.taskType().name());
        root.put("taskData", taskData(required));
        return PushSemanticCanonicalTreeDigest.digest(VERSION, root);
    }

    private static Map<String, Object> taskData(SemanticTaskInput input) {
        return switch (input) {
            case ContentTaskInput content -> Map.of(
                    "items",
                    content.items().stream()
                            .map(PushSemanticTaskInputFingerprint::item)
                            .toList()
            );
            case FindingVerifyTaskInput verification -> Map.of(
                    "candidate",
                    candidate(verification.candidate()),
                    "item",
                    item(verification.item())
            );
            case RemediationTaskInput remediation -> Map.of(
                    "item",
                    item(remediation.item()),
                    "validatedFinding",
                    finding(remediation.validatedFinding())
            );
        };
    }

    private static Map<String, Object> item(SemanticContentItem item) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("campaignType", item.campaignType());
        value.put("contentHash", item.contentHash());
        value.put("description", item.description());
        value.put("deterministicSignals", item.deterministicSignals());
        value.put("itemRef", item.itemRef());
        value.put("locale", item.locale());
        value.put(
                "platformProfileVersion",
                item.platformProfileVersion()
        );
        value.put(
                "referenceEvidence",
                item.referenceEvidence().stream()
                        .map(PushSemanticTaskInputFingerprint
                                ::referenceEvidence)
                        .toList()
        );
        value.put("title", item.title());
        return value;
    }

    private static Map<String, Object> referenceEvidence(
            ReferenceEvidence evidence
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("evidenceRef", evidence.evidenceRef());
        value.put("factCode", evidence.factCode());
        value.put("factValue", evidence.factValue());
        value.put("kind", evidence.kind().name());
        value.put("snapshotHash", evidence.snapshotHash());
        value.put("subjectRef", evidence.subjectRef());
        return value;
    }

    private static Map<String, Object> candidate(
            VerificationCandidate candidate
    ) {
        Map<String, Object> value = candidateBinding(candidate);
        switch (candidate) {
            case ClaimVerificationCandidate claim -> {
                value.put("candidateType", "CLAIM");
                value.put(
                        "claimType",
                        claim.candidate().claimType().name()
                );
                value.put(
                        "normalizedLiteral",
                        claim.candidate().normalizedLiteral()
                );
                value.put(
                        "rationaleCode",
                        claim.candidate().rationaleCode().name()
                );
            }
            case LanguageVerificationCandidate language -> {
                value.put("candidateType", "LANGUAGE_RELATION");
                value.put(
                        "dimension",
                        language.candidate().dimension().name()
                );
                value.put(
                        "ordinalValue",
                        language.candidate().ordinalValue()
                );
                value.put(
                        "rationaleCode",
                        language.candidate().rationaleCode().name()
                );
                value.put(
                        "ruleCode",
                        language.candidate().ruleCode().name()
                );
            }
            case ToneVerificationCandidate tone -> {
                value.put("candidateType", "TONE_SAFETY");
                value.put(
                        "category",
                        tone.candidate().category().name()
                );
                value.put(
                        "rationaleCode",
                        tone.candidate().rationaleCode().name()
                );
            }
        }
        return value;
    }

    private static Map<String, Object> candidateBinding(
            VerificationCandidate candidate
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("candidateRef", candidate.candidateRef());
        value.put("contentHash", candidate.contentHash());
        value.put("evidence", evidence(candidate.evidence()));
        value.put("itemRef", candidate.itemRef());
        return value;
    }

    private static Map<String, Object> finding(
            ValidatedFindingInput finding
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("candidateRef", finding.candidateRef());
        value.put("contentHash", finding.contentHash());
        value.put("evidence", evidence(finding.evidence()));
        value.put("findingRef", finding.findingRef());
        value.put("itemRef", finding.itemRef());
        value.put(
                "referenceEvidenceAvailable",
                finding.referenceEvidenceAvailable()
        );
        value.put("ruleCode", finding.ruleCode());
        return value;
    }

    private static Map<String, Object> evidence(EvidenceSpan evidence) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("endCodePoint", evidence.endCodePoint());
        value.put("excerpt", evidence.excerpt());
        value.put("field", evidence.field().wireValue());
        value.put("startCodePoint", evidence.startCodePoint());
        return value;
    }
}
