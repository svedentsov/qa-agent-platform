package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceLink;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceArtifact;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import com.svedentsov.qa.tms.domain.requirement.entity.Requirement;
import com.svedentsov.qa.tms.domain.requirement.repository.RequirementRepository;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class EvidenceTraceObjectResolver {

    private final RequirementRepository requirementRepository;
    private final TestCaseRepository testCaseRepository;
    private final AgentOpsEvidenceArtifactRepository evidenceArtifactRepository;
    private final AgentOpsJsonService jsonService;

    public Mono<Map<String, ResolvedEvidenceObject>> resolve(List<AgentOpsEvidenceLink> links) {
        if (links == null || links.isEmpty()) {
            return Mono.just(Map.of());
        }
        Set<UUID> requirementIds = new LinkedHashSet<>();
        Set<UUID> testCaseIds = new LinkedHashSet<>();
        Set<UUID> artifactIds = new LinkedHashSet<>();
        for (AgentOpsEvidenceLink link : links) {
            Map<String, Object> metadata = safeMap(link.getMetadata());
            collectArtifactRef(artifactIds, link.getEvidenceArtifactId());
            collectTypedRef(requirementIds, testCaseIds, artifactIds, link.getObjectType(), link.getObjectRef());
            collectTypedRef(requirementIds, testCaseIds, artifactIds, text(metadata, "sourceType", "sourceObjectType", "fromType", "fromObjectType"), text(metadata, "sourceRef", "sourceObjectRef", "fromRef", "fromObjectRef"));
            collectTypedRef(requirementIds, testCaseIds, artifactIds, text(metadata, "targetType", "targetObjectType", "toType", "toObjectType"), text(metadata, "targetRef", "targetObjectRef", "toRef", "toObjectRef"));
            collectExplicitId(requirementIds, metadata, "requirementId", "requirement_id", "sourceRequirementId", "targetRequirementId");
            collectExplicitId(testCaseIds, metadata, "testCaseId", "test_case_id", "sourceTestCaseId", "targetTestCaseId");
            collectExplicitId(artifactIds, metadata, "evidenceArtifactId", "evidence_artifact_id", "artifactId", "sourceArtifactId", "targetArtifactId");
        }

        Mono<Map<String, ResolvedEvidenceObject>> requirementsMono = requirementIds.isEmpty()
                ? Mono.just(Map.of())
                : requirementRepository.findAllById(requirementIds)
                .collectMap(
                        requirement -> key("requirement", requirement.getId().toString()),
                        this::fromRequirement,
                        LinkedHashMap::new
                );
        Mono<Map<String, ResolvedEvidenceObject>> testCasesMono = testCaseIds.isEmpty()
                ? Mono.just(Map.of())
                : testCaseRepository.findAllById(testCaseIds)
                .collectMap(
                        testCase -> key("test_case", testCase.getId().toString()),
                        this::fromTestCase,
                        LinkedHashMap::new
                );
        Mono<Map<String, ResolvedEvidenceObject>> artifactsMono = artifactIds.isEmpty()
                ? Mono.just(Map.of())
                : evidenceArtifactRepository.findAllById(artifactIds)
                .collectList()
                .map(artifacts -> {
                    Map<String, ResolvedEvidenceObject> resolved = new LinkedHashMap<>();
                    artifacts.stream()
                            .map(this::fromArtifact)
                            .forEach(artifact -> putArtifactAliases(resolved, artifact));
                    return resolved;
                });

        return Mono.zip(requirementsMono, testCasesMono, artifactsMono)
                .map(tuple -> {
                    Map<String, ResolvedEvidenceObject> resolved = new LinkedHashMap<>();
                    resolved.putAll(tuple.getT1());
                    resolved.putAll(tuple.getT2());
                    resolved.putAll(tuple.getT3());
                    return resolved;
                });
    }

    public ResolvedEvidenceObject find(Map<String, ResolvedEvidenceObject> resolved, String objectType, String objectRef) {
        if (resolved == null || objectRef == null || objectRef.isBlank()) {
            return null;
        }
        return resolved.get(key(objectType, objectRef));
    }

    public static String key(String objectType, String objectRef) {
        return canonicalType(objectType) + "|" + normalize(objectRef);
    }

    private ResolvedEvidenceObject fromRequirement(Requirement requirement) {
        String status = requirement.getStatus() == null ? null : requirement.getStatus().name().toLowerCase(Locale.ROOT);
        String subtitle = joinNonBlank(
                requirement.getPriority() == null ? null : requirement.getPriority().name(),
                requirement.getType() == null ? null : requirement.getType().name(),
                requirement.getSourceReference()
        );
        return new ResolvedEvidenceObject(
                "requirement",
                requirement.getId().toString(),
                firstNonBlank(requirement.getTitle(), requirement.getId().toString()),
                subtitle,
                status,
                firstNonBlank(requirement.getApprovedBy(), requirement.getUpdatedBy(), requirement.getCreatedBy()),
                requirement.getConfidence() == null ? null : BigDecimal.valueOf(requirement.getConfidence()),
                requirement.getUpdatedAt(),
                Map.of(
                        "projectId", string(requirement.getProjectId()),
                        "sourceReference", string(requirement.getSourceReference()),
                        "sourceType", requirement.getSourceType() == null ? "" : requirement.getSourceType().name()
                )
        );
    }

    private ResolvedEvidenceObject fromTestCase(TestCase testCase) {
        String status = testCase.getStatus() == null ? null : testCase.getStatus().name().toLowerCase(Locale.ROOT);
        String subtitle = joinNonBlank(
                testCase.getPriority() == null ? null : testCase.getPriority().name(),
                testCase.getType() == null ? null : testCase.getType().name(),
                testCase.isAutomated() ? "автоматизирован" : null
        );
        return new ResolvedEvidenceObject(
                "test_case",
                testCase.getId().toString(),
                firstNonBlank(testCase.getTitle(), testCase.getId().toString()),
                subtitle,
                status,
                firstNonBlank(testCase.getApprovedBy(), testCase.getUpdatedBy(), testCase.getCreatedBy()),
                null,
                testCase.getUpdatedAt(),
                Map.of(
                        "projectId", string(testCase.getProjectId()),
                        "sourceId", string(testCase.getSourceId()),
                        "automated", testCase.isAutomated()
                )
        );
    }

    private ResolvedEvidenceObject fromArtifact(AgentOpsEvidenceArtifact artifact) {
        String objectType = firstNonBlank(normalizeArtifactType(artifact.getArtifactType()), "document");
        Map<String, Object> metadata = safeMap(artifact.getMetadata());
        return new ResolvedEvidenceObject(
                objectType,
                artifact.getId().toString(),
                firstNonBlank(artifact.getName(), artifact.getUri(), artifact.getId().toString()),
                firstNonBlank(artifact.getUri(), artifact.getContentHash(), artifact.getArtifactType()),
                firstNonBlank(text(metadata, "status", "relationStatus"), "available"),
                text(metadata, "owner", "assignee", "team"),
                normalizeConfidence(text(metadata, "confidence", "confidenceScore")),
                artifact.getCreatedAt(),
                Map.of(
                        "uri", string(artifact.getUri()),
                        "contentHash", string(artifact.getContentHash()),
                        "artifactType", string(artifact.getArtifactType())
                )
        );
    }

    private void putArtifactAliases(Map<String, ResolvedEvidenceObject> resolved, ResolvedEvidenceObject artifact) {
        putResolved(resolved, artifact.objectType(), artifact.objectRef(), artifact);
        putResolved(resolved, "document", artifact.objectRef(), artifact);
        putResolved(resolved, "source", artifact.objectRef(), artifact);
        Object uri = artifact.metadata() == null ? null : artifact.metadata().get("uri");
        if (uri != null && !uri.toString().isBlank()) {
            putResolved(resolved, artifact.objectType(), uri.toString(), artifact);
            putResolved(resolved, "document", uri.toString(), artifact);
            putResolved(resolved, "source", uri.toString(), artifact);
        }
    }

    private void putResolved(Map<String, ResolvedEvidenceObject> resolved, String objectType, String objectRef, ResolvedEvidenceObject object) {
        if (objectRef != null && !objectRef.isBlank()) {
            resolved.putIfAbsent(key(objectType, objectRef), object);
        }
    }

    private void collectTypedRef(Set<UUID> requirementIds, Set<UUID> testCaseIds, Set<UUID> artifactIds, String objectType, String objectRef) {
        UUID id = parseUuid(objectRef);
        if (id == null) {
            return;
        }
        String type = canonicalType(objectType);
        if ("requirement".equals(type)) {
            requirementIds.add(id);
        } else if ("test_case".equals(type)) {
            testCaseIds.add(id);
        } else if (isArtifactType(type)) {
            artifactIds.add(id);
        }
    }

    private void collectArtifactRef(Set<UUID> artifactIds, UUID artifactId) {
        if (artifactId != null) {
            artifactIds.add(artifactId);
        }
    }

    private void collectExplicitId(Set<UUID> ids, Map<String, Object> metadata, String... keys) {
        for (String key : keys) {
            UUID id = parseUuid(text(metadata, key));
            if (id != null) {
                ids.add(id);
            }
        }
    }

    private Map<String, Object> safeMap(io.r2dbc.postgresql.codec.Json json) {
        try {
            return jsonService.toMap(json);
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private String text(Map<String, Object> values, String... keys) {
        if (values == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            Object value = values.get(key);
            if (value != null && !value.toString().isBlank()) {
                return value.toString();
            }
        }
        return null;
    }

    private UUID parseUuid(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String canonicalType(String objectType) {
        String normalized = normalize(objectType);
        if (normalized.contains("requirement") || normalized.startsWith("req")) {
            return "requirement";
        }
        if (normalized.contains("test_case") || normalized.contains("testcase") || normalized.contains("test case") || normalized.startsWith("tc")) {
            return "test_case";
        }
        if (isArtifactType(normalized)) {
            return normalizeArtifactType(normalized);
        }
        return normalized.isBlank() ? "object" : normalized;
    }

    private static boolean isArtifactType(String objectType) {
        String normalized = normalize(objectType);
        return normalized.contains("document")
                || normalized.contains("source")
                || normalized.contains("citation")
                || normalized.contains("confluence")
                || normalized.contains("figma")
                || normalized.contains("openapi")
                || normalized.contains("api_spec")
                || normalized.contains("spec")
                || normalized.contains("artifact");
    }

    private static String normalizeArtifactType(String objectType) {
        String normalized = normalize(objectType);
        if (normalized.contains("citation")) {
            return "citation";
        }
        if (normalized.contains("figma")) {
            return "figma";
        }
        if (normalized.contains("openapi") || normalized.contains("api_spec") || normalized.contains("spec")) {
            return "api_spec";
        }
        if (normalized.contains("confluence")) {
            return "confluence";
        }
        if (normalized.contains("source")) {
            return "source";
        }
        return "document";
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private String joinNonBlank(String... values) {
        return String.join(" / ", java.util.Arrays.stream(values == null ? new String[0] : values)
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .toList());
    }

    private String string(Object value) {
        return value == null ? "" : value.toString();
    }

    private BigDecimal normalizeConfidence(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            BigDecimal confidence = new BigDecimal(value.trim());
            return confidence.compareTo(BigDecimal.ONE) > 0
                    ? confidence.divide(BigDecimal.valueOf(100))
                    : confidence;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    public record ResolvedEvidenceObject(
            String objectType,
            String objectRef,
            String label,
            String subtitle,
            String status,
            String owner,
            BigDecimal confidence,
            OffsetDateTime updatedAt,
            Map<String, Object> metadata
    ) {
    }
}
