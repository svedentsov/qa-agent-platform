package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.Requirement;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.AcceptanceCriterion;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Iterator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J1RequirementContextContracts.PAYLOAD_SCHEMA;

/** Единое каноническое представление снимка требования в UTF-8. */
@Component
public final class J1RequirementContextCodec {

    private static final int MAXIMUM_BYTES = 1_048_576;
    private static final Set<String> PAYLOAD_FIELDS = Set.of("schemaVersion", "requirement");
    private static final Set<String> APPROVED_METADATA_FIELDS = Set.of(
            "schemaVersion", "acceptanceCriteria", "businessRules",
            "openQuestions", "sourceReferences");
    private static final Set<String> CRITERION_FIELDS = Set.of(
            "criterionId", "statement", "verifiable");
    private static final String UNAVAILABLE_REASON =
            "Добавьте проверяемые критерии приёмки в нормализованные сведения требования "
                    + "или используйте ручной ввод.";
    private final ObjectMapper mapper;

    public J1RequirementContextCodec(ObjectMapper objectMapper) {
        ObjectMapper source = objectMapper == null
                ? new ObjectMapper().findAndRegisterModules()
                : objectMapper;
        this.mapper = source.copy().findAndRegisterModules()
                .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature());
        this.mapper.getFactory().setStreamReadConstraints(StreamReadConstraints.builder()
                .maxNestingDepth(24)
                .maxStringLength(MAXIMUM_BYTES)
                .maxNumberLength(64)
                .build());
    }

    public CanonicalRequirement encode(Requirement requirement) {
        Requirement exact = Objects.requireNonNull(requirement, "requirement");
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("schemaVersion", PAYLOAD_SCHEMA);
            payload.put("requirement", exact);
            String json = mapper.writeValueAsString(payload);
            requireSize(json);
            return new CanonicalRequirement(exact, json, sha256(json));
        } catch (IllegalArgumentException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalArgumentException("J1_REQUIREMENT_CANONICALIZATION_FAILED", error);
        }
    }

    public CanonicalRequirement decode(String payloadJson, String expectedHash) {
        try {
            String json = Objects.requireNonNull(payloadJson, "payloadJson");
            requireSize(json);
            if (!sha256(json).equals(expectedHash)) {
                throw new IllegalStateException("J1_REQUIREMENT_CAPTURE_HASH_MISMATCH");
            }
            JsonNode root = mapper.readTree(json);
            if (root == null || !root.isObject()
                    || !fields(root).equals(PAYLOAD_FIELDS)
                    || !PAYLOAD_SCHEMA.equals(root.path("schemaVersion").asText())
                    || !root.path("requirement").isObject()) {
                throw new IllegalStateException("J1_REQUIREMENT_CAPTURE_SHAPE_INVALID");
            }
            Requirement requirement = mapper.treeToValue(root.path("requirement"), Requirement.class);
            CanonicalRequirement canonical = encode(requirement);
            if (!canonical.payloadJson().equals(json) || !canonical.payloadHash().equals(expectedHash)) {
                throw new IllegalStateException("J1_REQUIREMENT_CAPTURE_NOT_CANONICAL");
            }
            return canonical;
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException("J1_REQUIREMENT_CAPTURE_INVALID", error);
        }
    }

    public ApprovedMetadata approvedMetadata(
            String metadataJson,
            UUID requirementId,
            String title,
            String statement,
            String sourceReference
    ) {
        try {
            if (metadataJson == null || metadataJson.isBlank()) {
                return ApprovedMetadata.unavailable(UNAVAILABLE_REASON);
            }
            JsonNode root = mapper.readTree(metadataJson);
            if (root == null || !root.isObject()
                    || !fields(root).equals(APPROVED_METADATA_FIELDS)
                    || !"j1-approved-requirement-metadata-v1"
                    .equals(root.path("schemaVersion").asText())
                    || !root.path("acceptanceCriteria").isArray()
                    || root.path("acceptanceCriteria").isEmpty()
                    || root.path("acceptanceCriteria").size() > 256) {
                return ApprovedMetadata.unavailable(UNAVAILABLE_REASON);
            }
            List<AcceptanceCriterion> criteria = new ArrayList<>();
            for (JsonNode criterion : root.path("acceptanceCriteria")) {
                if (!criterion.isObject() || !fields(criterion).equals(CRITERION_FIELDS)) {
                    return ApprovedMetadata.unavailable(UNAVAILABLE_REASON);
                }
                criteria.add(mapper.treeToValue(criterion, AcceptanceCriterion.class));
            }
            List<String> rules = textArray(root, "businessRules", 256, 4_000);
            List<String> questions = textArray(root, "openQuestions", 128, 4_000);
            List<String> metadataSources = textArray(root, "sourceReferences", 254, 1_000);
            LinkedHashSet<String> sources = new LinkedHashSet<>();
            sources.add("tms-requirement:" + requirementId);
            if (sourceReference != null && !sourceReference.isBlank()) {
                if (!sources.add(sourceReference.trim())) {
                    return ApprovedMetadata.unavailable(UNAVAILABLE_REASON);
                }
            }
            for (String source : metadataSources) {
                if (!sources.add(source)) {
                    return ApprovedMetadata.unavailable(UNAVAILABLE_REASON);
                }
            }
            Requirement exact = new Requirement(
                    requirementId, title, statement, criteria, rules,
                    questions, List.copyOf(sources));
            return new ApprovedMetadata(
                    exact.acceptanceCriteria(), exact.businessRules(), exact.openQuestions(),
                    exact.sourceReferences(), true, "");
        } catch (Exception error) {
            return ApprovedMetadata.unavailable(UNAVAILABLE_REASON);
        }
    }

    private Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }

    private List<String> textArray(
            JsonNode root,
            String field,
            int maximumItems,
            int maximumLength
    ) {
        JsonNode values = root.path(field);
        if (!values.isArray() || values.size() > maximumItems) {
            throw new IllegalArgumentException("invalid approved requirement metadata");
        }
        List<String> result = new ArrayList<>();
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (JsonNode value : values) {
            if (!value.isTextual()) {
                throw new IllegalArgumentException("invalid approved requirement metadata");
            }
            String text = value.textValue().trim();
            if (text.isEmpty() || text.length() > maximumLength || !unique.add(text)) {
                throw new IllegalArgumentException("invalid approved requirement metadata");
            }
            result.add(text);
        }
        return List.copyOf(result);
    }

    private void requireSize(String json) {
        if (json.getBytes(StandardCharsets.UTF_8).length > MAXIMUM_BYTES) {
            throw new IllegalArgumentException("J1_REQUIREMENT_CAPTURE_TOO_LARGE");
        }
    }

    private String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    public record CanonicalRequirement(
            Requirement requirement,
            String payloadJson,
            String payloadHash
    ) {
        public CanonicalRequirement {
            requirement = Objects.requireNonNull(requirement, "requirement");
            payloadJson = Objects.requireNonNull(payloadJson, "payloadJson");
            payloadHash = Objects.requireNonNull(payloadHash, "payloadHash");
        }
    }

    public record ApprovedMetadata(
            List<AcceptanceCriterion> acceptanceCriteria,
            List<String> businessRules,
            List<String> openQuestions,
            List<String> sourceReferences,
            boolean canUse,
            String unavailableReason
    ) {
        public ApprovedMetadata {
            acceptanceCriteria = List.copyOf(acceptanceCriteria);
            businessRules = List.copyOf(businessRules);
            openQuestions = List.copyOf(openQuestions);
            sourceReferences = List.copyOf(sourceReferences);
            unavailableReason = Objects.requireNonNull(unavailableReason, "unavailableReason");
        }

        static ApprovedMetadata unavailable(String reason) {
            return new ApprovedMetadata(
                    List.of(), List.of(), List.of(), List.of(), false, reason);
        }
    }
}
