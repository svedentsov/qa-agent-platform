package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorReasonCode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .LifecycleState;
import com.svedentsov.qa.pushquality.domain
        .PushSemanticRulePromptCardContracts.ExampleKind;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Data-only bootstrap metadata for evaluator definitions and prompt cards. */
@Component
public final class PushEvaluatorSeedCatalog {

    public static final String VERSION = "push-evaluator-seed-catalog-ru-v1";
    private static final String RESOURCE =
            "/pushquality/evaluators/evaluator-seed-catalog-ru-v1.json";

    private final Map<String, Entry> entries;

    public PushEvaluatorSeedCatalog(ObjectMapper objectMapper) {
        Objects.requireNonNull(objectMapper, "objectMapper");
        JsonNode root;
        try (InputStream input = PushEvaluatorSeedCatalog.class
                .getResourceAsStream(RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException(
                        "Evaluator seed catalog is missing: " + RESOURCE
                );
            }
            root = objectMapper.readTree(input);
        } catch (IOException error) {
            throw new IllegalStateException(
                    "Evaluator seed catalog cannot be read",
                    error
            );
        }
        if (!VERSION.equals(text(root, "catalogVersion"))) {
            throw new IllegalArgumentException(
                    "Unsupported evaluator seed catalog version"
            );
        }
        JsonNode values = root.path("evaluators");
        if (!values.isArray() || values.isEmpty()) {
            throw new IllegalArgumentException(
                    "Evaluator seed catalog must not be empty"
            );
        }
        Map<String, Entry> mutable = new LinkedHashMap<>();
        for (JsonNode value : values) {
            Entry entry = entry(value);
            if (mutable.put(entry.evaluatorCode(), entry) != null) {
                throw new IllegalArgumentException(
                        "Duplicate evaluator seed entry: "
                                + entry.evaluatorCode()
                );
            }
        }
        entries = Map.copyOf(mutable);
    }

    public Entry require(String evaluatorCode) {
        String code = required(evaluatorCode, "evaluatorCode");
        Entry result = entries.get(code);
        if (result == null) {
            throw new IllegalArgumentException(
                    "Evaluator seed metadata is missing: " + code
            );
        }
        return result;
    }

    public Set<String> codes() {
        return entries.keySet();
    }

    private static Entry entry(JsonNode node) {
        List<SeedExample> examples = new ArrayList<>();
        JsonNode exampleNodes = node.path("examples");
        if (!exampleNodes.isMissingNode() && !exampleNodes.isArray()) {
            throw new IllegalArgumentException(
                    "Evaluator seed examples must be an array"
            );
        }
        exampleNodes.forEach(value -> examples.add(new SeedExample(
                enumValue(ExampleKind.class, text(value, "kind")),
                text(value, "title"),
                text(value, "description"),
                enumValue(EvaluatorOutcome.class, text(value, "outcome")),
                enumValue(
                        EvaluatorReasonCode.class,
                        text(value, "reasonCode")
                ),
                nullableText(value, "evidence")
        )));
        return new Entry(
                text(node, "evaluatorCode"),
                text(node, "label"),
                text(node, "description"),
                lifecycleState(node),
                nullableText(node, "objectiveOverride"),
                strings(node.path("violationCriteria")),
                strings(node.path("compliantCriteria")),
                examples
        );
    }

    private static LifecycleState lifecycleState(JsonNode node) {
        String configured = nullableText(node, "lifecycleState");
        return configured == null
                ? LifecycleState.ACTIVE
                : enumValue(LifecycleState.class, configured);
    }

    private static List<String> strings(JsonNode node) {
        if (node.isMissingNode()) {
            return List.of();
        }
        if (!node.isArray()) {
            throw new IllegalArgumentException(
                    "Evaluator seed criteria must be an array"
            );
        }
        List<String> values = new ArrayList<>();
        node.forEach(value -> values.add(required(
                value.asText(),
                "criterion"
        )));
        return List.copyOf(values);
    }

    private static String text(JsonNode node, String field) {
        return required(node.path(field).asText(null), field);
    }

    private static String nullableText(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        return required(value.asText(null), field);
    }

    private static String required(String value, String field) {
        String normalized = Objects.requireNonNull(value, field).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return normalized;
    }

    private static <T extends Enum<T>> T enumValue(
            Class<T> type,
            String value
    ) {
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException(
                    "Unsupported " + type.getSimpleName() + ": " + value,
                    error
            );
        }
    }

    public record Entry(
            String evaluatorCode,
            String label,
            String description,
            LifecycleState lifecycleState,
            String objectiveOverride,
            List<String> violationCriteria,
            List<String> compliantCriteria,
            List<SeedExample> examples
    ) {
        public Entry {
            evaluatorCode = required(evaluatorCode, "evaluatorCode");
            label = required(label, "label");
            description = required(description, "description");
            lifecycleState = Objects.requireNonNull(
                    lifecycleState,
                    "lifecycleState"
            );
            objectiveOverride = objectiveOverride == null
                    ? null : required(objectiveOverride, "objectiveOverride");
            violationCriteria = List.copyOf(Objects.requireNonNull(
                    violationCriteria,
                    "violationCriteria"
            ));
            compliantCriteria = List.copyOf(Objects.requireNonNull(
                    compliantCriteria,
                    "compliantCriteria"
            ));
            examples = List.copyOf(Objects.requireNonNull(
                    examples,
                    "examples"
            ));
        }
    }

    public record SeedExample(
            ExampleKind kind,
            String title,
            String description,
            EvaluatorOutcome outcome,
            EvaluatorReasonCode reasonCode,
            String evidence
    ) {
        public SeedExample {
            Objects.requireNonNull(kind, "kind");
            title = required(title, "title");
            description = required(description, "description");
            Objects.requireNonNull(outcome, "outcome");
            Objects.requireNonNull(reasonCode, "reasonCode");
            evidence = evidence == null ? null : required(evidence, "evidence");
        }
    }
}
