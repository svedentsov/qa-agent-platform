package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Создает нормализованные ссылки на контекст и применяет базовые security-решения.
 */
final class AgentContextReferenceFactory {

    static final String SECURITY_ALLOWED_EXPLICIT_ID = "ALLOWED_EXPLICIT_SOURCE_ID";
    static final String SECURITY_ALLOWED_REFERENCE_ONLY = "ALLOWED_REFERENCE_ONLY";
    static final String SECURITY_ALLOWED_INLINE_HASH_ONLY = "ALLOWED_INLINE_HASH_ONLY";
    static final String SECURITY_DENIED_OUTSIDE_ROOT = "DENIED_OUTSIDE_ALLOWED_ROOT";

    AgentContextReferences references(List<AgentContextReference> references) {
        List<AgentContextReference> distinct = references.stream()
                .filter(reference -> reference.sourceId() != null && !reference.sourceId().isBlank())
                .collect(LinkedHashMap<String, AgentContextReference>::new,
                        (map, reference) -> map.putIfAbsent(referenceKey(reference), reference),
                        LinkedHashMap::putAll)
                .values()
                .stream()
                .sorted(Comparator.comparing(AgentContextReference::referenceId))
                .toList();

        return new AgentContextReferences(distinct, distinct.size(), false, referenceSetHash(distinct));
    }

    AgentContextReference reference(
            AgentContextReferenceType type,
            String sourceId,
            String sourceUri,
            String ownerScope,
            String retrievalMethod,
            String securityDecision,
            Map<String, Object> metadata
    ) {
        String material = type.name() + "|" + ownerScope + "|" + sourceId + "|" + sourceUri + "|" + retrievalMethod;
        String contentHash = sha256(material);
        return new AgentContextReference(
                "ctxref-" + contentHash.substring(0, 16),
                type,
                ownerScope,
                sourceId,
                sourceUri,
                contentHash,
                version(sourceId, sourceUri),
                retrievalMethod,
                securityDecision,
                metadata
        );
    }

    String ownerScope(UniversalRequest request, AgentContext context, AgentRuntimeIsolationEnvelope envelope) {
        String tenantId = envelope == null ? null : envelope.tenantId();
        String projectId = envelope == null ? null : envelope.projectId();
        java.util.UUID sessionId = request == null ? null : request.sessionId();
        if (sessionId == null && context != null) {
            sessionId = context.sessionId();
        }
        return "tenant:" + fallback(tenantId, "anonymous")
                + "|project:" + fallback(projectId, "unscoped")
                + "|session:" + fallback(sessionId == null ? null : sessionId.toString(), "none");
    }

    AgentContextReferenceType referenceType(String value) {
        if (value == null || value.isBlank()) {
            return AgentContextReferenceType.INLINE_CONTEXT;
        }
        try {
            return AgentContextReferenceType.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return AgentContextReferenceType.INLINE_CONTEXT;
        }
    }

    String sourceUri(AgentContextReferenceType type, String sourceId) {
        String normalized = safeText(sourceId);
        if (type == AgentContextReferenceType.TMS_TEST_CASE) {
            return "tms:test-case:" + normalized;
        }
        if (type == AgentContextReferenceType.URL && (normalized.startsWith("http://") || normalized.startsWith("https://"))) {
            return normalized;
        }
        return type.name().toLowerCase(Locale.ROOT).replace('_', '-') + ":" + normalized;
    }

    String securityDecision(AgentContextReferenceType type, String sourceUri, String sourceId) {
        if (type == AgentContextReferenceType.URL) {
            return SECURITY_ALLOWED_REFERENCE_ONLY;
        }
        if (looksLikeAbsolutePath(sourceUri) || looksLikeAbsolutePath(sourceId)) {
            return isUnderAllowedRoot(sourceUri) || isUnderAllowedRoot(sourceId)
                    ? SECURITY_ALLOWED_REFERENCE_ONLY
                    : SECURITY_DENIED_OUTSIDE_ROOT;
        }
        return SECURITY_ALLOWED_EXPLICIT_ID;
    }

    String safeText(String value) {
        return value == null ? "" : value.replaceAll("[\\p{Cntrl}&&[^\r\n\t]]", " ").trim();
    }

    String fallback(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    String stringValue(Object value) {
        return AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
    }

    String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((value == null ? "" : value).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte item : hash) {
                hex.append(String.format("%02x", item));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 недоступен", error);
        }
    }

    private String referenceKey(AgentContextReference reference) {
        return reference.type().name() + "|" + reference.ownerScope() + "|" + reference.sourceId() + "|" + reference.retrievalMethod();
    }

    private String referenceSetHash(List<AgentContextReference> references) {
        return sha256(references.stream()
                .map(reference -> reference.referenceId() + ":" + reference.contentHash())
                .sorted()
                .toList()
                .toString());
    }

    private String version(String sourceId, String sourceUri) {
        return "sha256:" + sha256(sourceId + "|" + sourceUri).substring(0, 16);
    }

    private boolean looksLikeAbsolutePath(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String trimmed = value.trim();
        if (trimmed.startsWith("file:")) {
            trimmed = trimmed.substring("file:".length());
        }
        return trimmed.matches("^[A-Za-z]:[\\\\/].*") || trimmed.startsWith("/") || trimmed.startsWith("\\\\");
    }

    private boolean isUnderAllowedRoot(String value) {
        if (!looksLikeAbsolutePath(value)) {
            return false;
        }
        try {
            String normalizedValue = value.startsWith("file:") ? value.substring("file:".length()) : value;
            Path candidate = Path.of(normalizedValue).toAbsolutePath().normalize();
            Path workspaceRoot = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize();
            return candidate.startsWith(workspaceRoot);
        } catch (InvalidPathException error) {
            return false;
        }
    }
}
