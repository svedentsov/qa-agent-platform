package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Управляет локальным статусом свежести доказательств проверки для трассы агентской среды.
 *
 * <p>Сервис вычисляет хеш набора ссылок и помечает доказательства как fresh/stale/not-run при изменении
 * файла, повторном запуске задачи или смене версии контекста. Он не выполняет внешнюю проверку
 * фактов и не обращается к языковой модели.</p>
 */
@Component
public class AgentVerificationEvidenceFreshnessService {

    public static final String MUTATION_FILE_EDIT = "file-edit";
    public static final String MUTATION_TASK_RETRY = "task-retry";
    public static final String MUTATION_CONTEXT_VERSION_BUMP = "context-version-bump";

    public AgentVerificationEvidence notRun(String subjectType, String subjectId, AgentContextReferences references) {
        String referenceSetHash = references == null ? "" : references.referenceSetHash();
        return new AgentVerificationEvidence(
                "evidence-not-run-" + shortHash(subjectType + "|" + subjectId + "|" + referenceSetHash),
                AgentVerificationEvidenceStatus.NOT_RUN,
                subjectType,
                subjectId,
                "request",
                referenceSetHash,
                "",
                "verification-not-run",
                referenceIds(references),
                Instant.now(),
                Instant.now()
        );
    }

    public AgentVerificationEvidence recordFresh(
            String subjectType,
            String subjectId,
            String subjectVersion,
            AgentContextReferences references,
            Map<String, Object> verificationSummary
    ) {
        String referenceSetHash = references == null ? "" : references.referenceSetHash();
        String verificationHash = sha256(subjectType + "|" + subjectId + "|" + subjectVersion + "|" + referenceSetHash + "|" + safeSummary(verificationSummary));
        Instant now = Instant.now();
        return new AgentVerificationEvidence(
                "evidence-" + verificationHash.substring(0, 16),
                AgentVerificationEvidenceStatus.FRESH,
                subjectType,
                subjectId,
                subjectVersion,
                referenceSetHash,
                verificationHash,
                "",
                referenceIds(references),
                now,
                now
        );
    }

    public AgentVerificationEvidence markStale(
            AgentVerificationEvidence evidence,
            String mutationType,
            String mutatedSubjectId,
            String newReferenceSetHash
    ) {
        if (evidence == null) {
            return notRun("turn", "unknown", AgentContextReferences.empty());
        }
        if (evidence.status() == AgentVerificationEvidenceStatus.NOT_RUN) {
            return evidence;
        }
        String reason = staleReason(evidence, mutationType, mutatedSubjectId, newReferenceSetHash);
        if (reason.isBlank()) {
            return evidence;
        }
        return new AgentVerificationEvidence(
                evidence.evidenceId(),
                AgentVerificationEvidenceStatus.STALE,
                evidence.subjectType(),
                evidence.subjectId(),
                evidence.subjectVersion(),
                evidence.referenceSetHash(),
                evidence.verificationHash(),
                reason,
                evidence.relatedReferenceIds(),
                evidence.createdAt(),
                Instant.now()
        );
    }

    public AgentVerificationEvidence markContextVersionBumped(
            AgentVerificationEvidence evidence,
            AgentContextReferences newReferences
    ) {
        String newHash = newReferences == null ? "" : newReferences.referenceSetHash();
        return markStale(evidence, MUTATION_CONTEXT_VERSION_BUMP, evidence == null ? null : evidence.subjectId(), newHash);
    }

    public Map<String, Object> finalAnswerReference(AgentVerificationEvidence evidence) {
        AgentVerificationEvidence safeEvidence = evidence == null
                ? notRun("turn", "unknown", AgentContextReferences.empty())
                : evidence;
        return AgentVerificationEvidenceFinalAnswerReference.from(safeEvidence).toMap();
    }

    private String staleReason(
            AgentVerificationEvidence evidence,
            String mutationType,
            String mutatedSubjectId,
            String newReferenceSetHash
    ) {
        String normalizedMutation = mutationType == null ? "" : mutationType.trim();
        if (MUTATION_CONTEXT_VERSION_BUMP.equals(normalizedMutation)
                && newReferenceSetHash != null
                && !newReferenceSetHash.isBlank()
                && !Objects.equals(evidence.referenceSetHash(), newReferenceSetHash)) {
            return "context-reference-set-changed";
        }
        if (MUTATION_FILE_EDIT.equals(normalizedMutation)
                && evidence.relatedReferenceIds().stream().anyMatch(referenceId -> contains(referenceId, mutatedSubjectId))) {
            return "referenced-file-changed";
        }
        if (MUTATION_TASK_RETRY.equals(normalizedMutation)
                && (mutatedSubjectId == null || mutatedSubjectId.isBlank() || evidence.subjectId().equals(mutatedSubjectId))) {
            return "task-retried-after-verification";
        }
        return "";
    }

    private boolean contains(String source, String target) {
        return source != null && target != null && !target.isBlank() && source.contains(target);
    }

    private List<String> referenceIds(AgentContextReferences references) {
        if (references == null) {
            return List.of();
        }
        return references.references().stream()
                .map(reference -> reference.referenceId() + ":" + reference.sourceId())
                .toList();
    }

    private String safeSummary(Map<String, Object> summary) {
        if (summary == null || summary.isEmpty()) {
            return "{}";
        }
        return summary.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> entry.getKey() + "=" + summaryValue(entry.getValue()))
                .toList()
                .toString();
    }

    private String summaryValue(Object value) {
        String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        return text == null ? "" : text;
    }

    private String shortHash(String value) {
        return sha256(value).substring(0, 16);
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 недоступен", error);
        }
    }
}
