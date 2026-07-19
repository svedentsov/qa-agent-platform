package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Описывает вложенный компонент Post Run Reviewer Output Parser, используемый в контуре post-run анализа agent runtime.
 */
@Component
public class PostRunReviewerOutputParser {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private static final Set<String> TOP_LEVEL_FIELDS = Set.of(
            "outcome",
            "decisions",
            "summary",
            "rationale",
            "reviewerVersion",
            "metadata"
    );

    private static final Set<String> DECISION_FIELDS = Set.of(
            "type",
            "targetRef",
            "target",
            "title",
            "summary",
            "rationale",
            "patch",
            "risk",
            "confidence",
            "evidenceRefs",
            "tags"
    );

    private final ObjectMapper objectMapper;
    private final PostRunReviewProperties properties;

    public PostRunReviewerOutputParser(ObjectMapper objectMapper, PostRunReviewProperties properties) {
        this.objectMapper = objectMapper == null ? new ObjectMapper().findAndRegisterModules() : objectMapper;
        this.properties = properties == null ? new PostRunReviewProperties() : properties;
    }

    public PostRunReviewerOutputParser() {
        this(new ObjectMapper().findAndRegisterModules(), new PostRunReviewProperties());
    }

    public PostRunReviewerOutput parse(String rawJson, PostRunEvidencePackage evidence) {
        if (rawJson == null || rawJson.isBlank()) {
            throw invalid("Reviewer output is empty.");
        }
        JsonNode root = readTree(rawJson);
        if (!root.isObject()) {
            throw invalid("Reviewer output must be a JSON object.");
        }
        rejectUnknownFields(root, TOP_LEVEL_FIELDS, "root");

        PostRunReviewOutcome outcome = enumValue(
                PostRunReviewOutcome.class,
                requiredText(root, "outcome", "root"),
                "outcome"
        );
        List<PostRunReviewerDecision> decisions = decisions(root.get("decisions"), evidence);
        if (decisions.size() > properties.getMaxCandidatesPerReview()) {
            throw invalid("Reviewer output has more candidates than allowed.");
        }
        if (outcome == PostRunReviewOutcome.CANDIDATES_CREATED && decisions.isEmpty()) {
            throw invalid("CANDIDATES_CREATED outcome requires at least one decision.");
        }
        if (outcome != PostRunReviewOutcome.CANDIDATES_CREATED && !decisions.isEmpty()) {
            throw invalid("Only CANDIDATES_CREATED outcome may include decisions.");
        }

        return new PostRunReviewerOutput(
                outcome,
                decisions,
                optionalText(root, "summary"),
                optionalText(root, "rationale"),
                optionalText(root, "reviewerVersion"),
                objectMap(root.get("metadata"), "metadata")
        );
    }

    private List<PostRunReviewerDecision> decisions(JsonNode decisionsNode, PostRunEvidencePackage evidence) {
        if (decisionsNode == null || decisionsNode.isNull()) {
            return List.of();
        }
        if (!decisionsNode.isArray()) {
            throw invalid("decisions must be an array.");
        }
        java.util.ArrayList<PostRunReviewerDecision> result = new java.util.ArrayList<>();
        for (int index = 0; index < decisionsNode.size(); index++) {
            result.add(decision(decisionsNode.get(index), index, evidence));
        }
        return List.copyOf(result);
    }

    private PostRunReviewerDecision decision(JsonNode node, int index, PostRunEvidencePackage evidence) {
        String path = "decisions[" + index + "]";
        if (node == null || !node.isObject()) {
            throw invalid(path + " must be an object.");
        }
        rejectUnknownFields(node, DECISION_FIELDS, path);

        PostRunReviewDecisionType type = enumValue(
                PostRunReviewDecisionType.class,
                requiredText(node, "type", path),
                path + ".type"
        );
        if (type == PostRunReviewDecisionType.NO_OP) {
            throw invalid(path + " must not use NO_OP as a candidate type.");
        }
        if (type == PostRunReviewDecisionType.MODE_POLICY_RECOMMENDATION
                && !properties.isAllowPolicyRecommendations()) {
            throw invalid(path + " uses MODE_POLICY_RECOMMENDATION while policy recommendations are disabled.");
        }

        String targetRef = firstRequiredText(node, path, "targetRef", "target");
        String summary = requiredText(node, "summary", path);
        String rationale = requiredText(node, "rationale", path);
        double confidence = requiredConfidence(node, path);
        List<String> evidenceRefs = requiredStringList(node.get("evidenceRefs"), path + ".evidenceRefs");
        validateEvidenceRefs(evidenceRefs, evidence, path);

        return new PostRunReviewerDecision(
                type,
                targetRef,
                optionalText(node, "title"),
                summary,
                rationale,
                objectMap(node.get("patch"), path + ".patch"),
                objectMap(node.get("risk"), path + ".risk"),
                confidence,
                evidenceRefs,
                stringList(node.get("tags"), path + ".tags")
        );
    }

    private JsonNode readTree(String rawJson) {
        try {
            return objectMapper.readTree(rawJson);
        } catch (JsonProcessingException error) {
            throw new PostRunReviewerOutputException("Reviewer output is not valid JSON.", error);
        }
    }

    private Map<String, Object> objectMap(JsonNode node, String path) {
        if (node == null || node.isNull()) {
            return Map.of();
        }
        if (!node.isObject()) {
            throw invalid(path + " must be an object.");
        }
        try {
            return AgentRuntimeImmutableMaps.copyNestedNullableValues(objectMapper.convertValue(node, MAP_TYPE));
        } catch (IllegalArgumentException error) {
            throw new PostRunReviewerOutputException(path + " cannot be converted to an object.", error);
        }
    }

    private List<String> requiredStringList(JsonNode node, String path) {
        List<String> values = stringList(node, path);
        if (values.isEmpty()) {
            throw invalid(path + " must contain at least one reference.");
        }
        return values;
    }

    private List<String> stringList(JsonNode node, String path) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        if (!node.isArray()) {
            throw invalid(path + " must be an array.");
        }
        java.util.ArrayList<String> values = new java.util.ArrayList<>();
        for (JsonNode item : node) {
            if (!item.isTextual() || item.asText().isBlank()) {
                throw invalid(path + " must contain only non-empty strings.");
            }
            values.add(item.asText().trim());
        }
        return List.copyOf(values);
    }

    private void validateEvidenceRefs(List<String> evidenceRefs, PostRunEvidencePackage evidence, String path) {
        if (evidence == null) {
            throw invalid(path + " cannot validate evidenceRefs without an evidence package.");
        }
        Set<String> artifactRefs = Set.copyOf(evidence.artifactRefs());
        Set<String> summaryKeys = evidence.summary().keySet();
        int eventCount = evidence.traceEvents().size();
        for (String ref : evidenceRefs) {
            if (ref.startsWith("trace:")) {
                validateTraceRef(ref, eventCount, path);
                continue;
            }
            if (ref.startsWith("artifact:")) {
                String artifactRef = ref.substring("artifact:".length()).trim();
                if (artifactRef.isBlank() || !artifactRefs.contains(artifactRef)) {
                    throw invalid(path + " references an unknown artifact: " + artifactRef);
                }
                continue;
            }
            if (!ref.startsWith("summary:")) {
                throw invalid(path + " evidenceRefs must start with trace:, artifact:, or summary:.");
            }
            String summaryKey = ref.substring("summary:".length()).trim();
            if (summaryKey.isBlank() || !summaryKeys.contains(summaryKey)) {
                throw invalid(path + " references an unknown summary key: " + summaryKey);
            }
        }
    }

    private void validateTraceRef(String ref, int eventCount, String path) {
        String rawIndex = ref.substring("trace:".length()).trim();
        try {
            int index = Integer.parseInt(rawIndex);
            if (index < 0 || index >= eventCount) {
                throw invalid(path + " references trace event outside the evidence package.");
            }
        } catch (NumberFormatException error) {
            throw invalid(path + " trace reference must include a numeric event index.");
        }
    }

    private double requiredConfidence(JsonNode node, String path) {
        JsonNode confidence = node.get("confidence");
        if (confidence == null || !confidence.isNumber()) {
            throw invalid(path + ".confidence must be a number from 0 to 1.");
        }
        double value = confidence.asDouble();
        if (value < 0.0 || value > 1.0) {
            throw invalid(path + ".confidence must be between 0 and 1.");
        }
        return value;
    }

    private void rejectUnknownFields(JsonNode node, Set<String> allowed, String path) {
        java.util.Iterator<String> names = node.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (!allowed.contains(name)) {
                throw invalid(path + " contains unsupported field: " + name);
            }
        }
    }

    private String requiredText(JsonNode node, String field, String path) {
        String value = optionalText(node, field);
        if (value.isBlank()) {
            throw invalid(path + "." + field + " is required.");
        }
        return value;
    }

    private String firstRequiredText(JsonNode node, String path, String... fields) {
        for (String field : fields) {
            String value = optionalText(node, field);
            if (!value.isBlank()) {
                return value;
            }
        }
        throw invalid(path + "." + String.join("/", fields) + " is required.");
    }

    private String optionalText(JsonNode node, String field) {
        JsonNode value = node == null || field == null ? null : node.get(field);
        if (value == null || value.isNull()) {
            return "";
        }
        if (!value.isTextual()) {
            throw invalid(field + " must be a string.");
        }
        return value.asText().trim();
    }

    private <E extends Enum<E>> E enumValue(Class<E> type, String raw, String path) {
        try {
            return Enum.valueOf(type, raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException error) {
            throw invalid(path + " has unsupported value: " + raw);
        }
    }

    private PostRunReviewerOutputException invalid(String message) {
        return new PostRunReviewerOutputException(message);
    }
}
