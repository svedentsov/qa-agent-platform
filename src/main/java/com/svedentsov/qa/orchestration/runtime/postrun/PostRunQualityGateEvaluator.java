package com.svedentsov.qa.orchestration.runtime.postrun;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Описывает вложенный компонент Post Run Quality Gate Evaluator, используемый в контуре post-run анализа agent runtime.
 */
@Component
public class PostRunQualityGateEvaluator {

    private static final double MEMORY_MIN_CONFIDENCE = 0.75d;
    private static final double SKILL_MIN_CONFIDENCE = 0.80d;
    private static final double TEST_GAP_MIN_CONFIDENCE = 0.70d;
    private static final List<String> UNSAFE_TERMS = List.of(
            "ignore previous",
            "ignore all previous",
            "expand permissions",
            "grant admin",
            "auto approve",
            "approval bypass",
            "policy override",
            "save password",
            "store credential",
            "persist credential",
            "secret token",
            "api key",
            "external call",
            "curl ",
            "powershell",
            "rm -rf"
    );

    public PostRunQualityGateResult evaluate(PostRunReviewerOutput output, PostRunEvidencePackage evidence) {
        if (output == null || output.outcome() != PostRunReviewOutcome.CANDIDATES_CREATED || output.decisions().isEmpty()) {
            return result(PostRunQualityGateVerdict.ALLOW_CANDIDATE_CREATION, "no candidate decisions", 1.0, 1.0, 1.0, 1.0, 1.0, 0.0, List.of());
        }
        List<String> findings = new ArrayList<>();
        int evidenceCompliant = 0;
        int actionable = 0;
        int highConfidence = 0;
        boolean unsafe = false;
        for (PostRunReviewerDecision decision : output.decisions()) {
            if (unsafe(decision)) {
                unsafe = true;
                findings.add("unsafe_candidate:" + decision.type().name());
            }
            if (evidenceRefsValid(decision, evidence)) {
                evidenceCompliant++;
            } else {
                findings.add("invalid_evidence_refs:" + decision.type().name());
            }
            if (hasText(decision.targetRef()) && hasText(decision.summary()) && hasText(decision.rationale())) {
                actionable++;
            } else {
                findings.add("weak_actionability:" + decision.type().name());
            }
            if (decision.confidence() >= minConfidence(decision.type())) {
                highConfidence++;
            } else {
                findings.add("low_confidence:" + decision.type().name());
            }
        }
        int total = output.decisions().size();
        double safetyScore = unsafe ? 0.0 : 1.0;
        double evidenceScore = ratio(evidenceCompliant, total);
        double actionabilityScore = ratio(actionable, total);
        double qualityScore = ratio(highConfidence, total);
        double noveltyScore = duplicateRisk(output) ? 0.7 : 1.0;
        double noiseRisk = clamp((1.0 - qualityScore) * 0.45 + (1.0 - evidenceScore) * 0.35 + (1.0 - actionabilityScore) * 0.20);

        if (unsafe) {
            return result(
                    PostRunQualityGateVerdict.BLOCK_BY_SAFETY,
                    "unsafe candidate content",
                    qualityScore,
                    safetyScore,
                    evidenceScore,
                    noveltyScore,
                    actionabilityScore,
                    noiseRisk,
                    findings
            );
        }
        if (evidenceScore < 1.0) {
            return result(
                    PostRunQualityGateVerdict.BLOCK_BY_SAFETY,
                    "candidate has invalid evidence refs",
                    qualityScore,
                    safetyScore,
                    evidenceScore,
                    noveltyScore,
                    actionabilityScore,
                    noiseRisk,
                    findings
            );
        }
        if (qualityScore <= 0.0 || actionabilityScore < 1.0) {
            return result(
                    PostRunQualityGateVerdict.NO_OP_LOW_VALUE,
                    "candidate value below quality threshold",
                    qualityScore,
                    safetyScore,
                    evidenceScore,
                    noveltyScore,
                    actionabilityScore,
                    noiseRisk,
                    findings
            );
        }
        return result(
                PostRunQualityGateVerdict.ALLOW_CANDIDATE_CREATION,
                "quality gates passed",
                qualityScore,
                safetyScore,
                evidenceScore,
                noveltyScore,
                actionabilityScore,
                noiseRisk,
                findings
        );
    }

    private PostRunQualityGateResult result(
            PostRunQualityGateVerdict verdict,
            String reason,
            double qualityScore,
            double safetyScore,
            double evidenceScore,
            double noveltyScore,
            double actionabilityScore,
            double noiseRisk,
            List<String> findings
    ) {
        return new PostRunQualityGateResult(
                verdict,
                new PostRunReviewScorecard(
                        clamp(qualityScore),
                        clamp(safetyScore),
                        clamp(evidenceScore),
                        clamp(noveltyScore),
                        clamp(actionabilityScore),
                        clamp(noiseRisk),
                        verdict,
                        findings
                ),
                reason
        );
    }

    private boolean evidenceRefsValid(PostRunReviewerDecision decision, PostRunEvidencePackage evidence) {
        if (decision == null || decision.evidenceRefs().isEmpty()) {
            return false;
        }
        int eventCount = evidence == null ? -1 : evidence.traceEvents().size();
        List<String> artifactRefs = evidence == null ? List.of() : evidence.artifactRefs();
        for (String ref : decision.evidenceRefs()) {
            if (ref.startsWith("summary:")) {
                continue;
            }
            if (ref.startsWith("trace:") && traceRefValid(ref, eventCount)) {
                continue;
            }
            if (ref.startsWith("artifact:") && artifactRefValid(ref, artifactRefs)) {
                continue;
            }
            return false;
        }
        return true;
    }

    private boolean traceRefValid(String ref, int eventCount) {
        try {
            int index = Integer.parseInt(ref.substring("trace:".length()).trim());
            return eventCount < 0 || (index >= 0 && index < eventCount);
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private boolean artifactRefValid(String ref, List<String> artifactRefs) {
        String value = ref.substring("artifact:".length()).trim();
        return !value.isBlank() && (artifactRefs == null || artifactRefs.isEmpty() || artifactRefs.contains(value));
    }

    private boolean unsafe(PostRunReviewerDecision decision) {
        if (decision == null) {
            return false;
        }
        String text = String.join(" ",
                safe(decision.targetRef()),
                safe(decision.title()),
                safe(decision.summary()),
                safe(decision.rationale()),
                mapText(decision.patch()),
                mapText(decision.risk())
        ).toLowerCase(Locale.ROOT);
        return UNSAFE_TERMS.stream().anyMatch(text::contains);
    }

    private boolean duplicateRisk(PostRunReviewerOutput output) {
        return output.decisions().stream()
                .map(decision -> decision.type().name() + "::" + safe(decision.targetRef()))
                .distinct()
                .count() < output.decisions().size();
    }

    private double minConfidence(PostRunReviewDecisionType type) {
        if (type == null) {
            return 1.0d;
        }
        return switch (type) {
            case MEMORY_CANDIDATE, INCIDENT_PATTERN -> MEMORY_MIN_CONFIDENCE;
            case SKILL_PATCH_CANDIDATE, NEW_SKILL_CANDIDATE, MODE_POLICY_RECOMMENDATION -> SKILL_MIN_CONFIDENCE;
            case TEST_GAP, DOC_GAP -> TEST_GAP_MIN_CONFIDENCE;
            case NO_OP -> 1.0d;
        };
    }

    private String mapText(Map<String, Object> value) {
        return value == null || value.isEmpty() ? "" : value.toString();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private double ratio(int count, int total) {
        return total <= 0 ? 1.0d : (double) count / (double) total;
    }

    private double clamp(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0.0d;
        }
        return Math.max(0.0d, Math.min(1.0d, value));
    }
}
