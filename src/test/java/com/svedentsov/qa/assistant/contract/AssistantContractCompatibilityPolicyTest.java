package com.svedentsov.qa.assistant.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.orchestration.support.EffectiveGradlePolicy;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AssistantContractCompatibilityPolicyTest {

    private static final Path SCHEMA = Path.of(
            "src/main/resources/assistant-contract/v1/assistant-contract-v1.schema.json");
    private static final Path BASELINE = Path.of("config/contracts/assistant-contract-v1.baseline.json");
    private static final List<String> MINIMUM_FACETS = List.of(
            "minimum", "exclusiveMinimum", "minLength", "minItems", "minProperties", "minContains");
    private static final List<String> MAXIMUM_FACETS = List.of(
            "maximum", "exclusiveMaximum", "maxLength", "maxItems", "maxProperties", "maxContains");
    private static final List<String> SCALAR_CONSTRAINTS = List.of("format", "const", "$ref", "pattern");

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void currentSchemaIsCompatibleWithItsVersionedBaseline() throws Exception {
        JsonNode baseline = mapper.readTree(BASELINE.toFile());
        JsonNode current = mapper.readTree(SCHEMA.toFile());

        assertThat(incompatibilities(baseline, current)).isEmpty();
    }

    @Test
    void nestedConstraintsAndRequiredFieldsCannotChangeSilently() throws Exception {
        ObjectNode baseline = (ObjectNode) mapper.readTree(BASELINE.toFile());

        ObjectNode requiredChanged = baseline.deepCopy();
        ((ArrayNode) requiredChanged.at("/$defs/turnCommand/required")).add("sessionId");
        assertThat(incompatibilities(baseline, requiredChanged)).anyMatch(value -> value.contains("required"));

        ObjectNode lengthChanged = baseline.deepCopy();
        ((ObjectNode) lengthChanged.at("/$defs/turnCommand/properties/text")).put("minLength", 2);
        assertThat(incompatibilities(baseline, lengthChanged)).anyMatch(value -> value.contains("minLength"));

        ObjectNode itemChanged = baseline.deepCopy();
        ((ObjectNode) itemChanged.at("/$defs/turnCommand/properties/attachmentIds/items"))
                .put("format", "date-time");
        assertThat(incompatibilities(baseline, itemChanged)).anyMatch(value -> value.contains("items.format"));

        ObjectNode additionalChanged = baseline.deepCopy();
        ((ObjectNode) additionalChanged.at("/$defs/turnCommand/properties/attributes"))
                .put("additionalProperties", false);
        assertThat(incompatibilities(baseline, additionalChanged))
                .anyMatch(value -> value.contains("additionalProperties"));

        ObjectNode maximumAdded = baseline.deepCopy();
        ((ObjectNode) maximumAdded.at("/$defs/turnCommand/properties/text")).put("maxLength", 100);
        assertThat(incompatibilities(baseline, maximumAdded)).anyMatch(value -> value.contains("maxLength"));
    }

    @Test
    void removingRequirementsAndWideningConstraintsRemainCompatible() throws Exception {
        ObjectNode baseline = (ObjectNode) mapper.readTree(BASELINE.toFile());
        ObjectNode widened = baseline.deepCopy();

        removeArrayValue((ArrayNode) widened.at("/$defs/turnCommand/required"), "text");
        ((ObjectNode) widened.at("/$defs/turnCommand/properties/text")).put("minLength", 0);
        ((ObjectNode) widened.at("/$defs/turnEventEnvelope/properties/sequence")).put("minimum", -1);
        ((ObjectNode) widened.at("/$defs/trustScoreReport")).put("additionalProperties", true);
        ((ObjectNode) widened.at("/$defs/turnCommand/properties/commandId")).remove("format");
        ((ObjectNode) widened.at("/$defs/turnCommand/properties/attachmentIds/items")).remove("format");
        ((ObjectNode) widened.at("/$defs/traceEvent")).remove("enum");
        ((ObjectNode) widened.at("/$defs/turnCommand/properties/text"))
                .set("type", mapper.createArrayNode().add("string").add("null"));

        assertThat(incompatibilities(baseline, widened)).isEmpty();
    }

    @Test
    void additiveEnumAndOptionalPropertyRemainCompatibleButEnumRemovalDoesNot() throws Exception {
        ObjectNode baseline = (ObjectNode) mapper.readTree(BASELINE.toFile());

        ObjectNode additive = baseline.deepCopy();
        ((ArrayNode) additive.at("/$defs/assistantEventType/enum")).add("future_event");
        ObjectNode optional = mapper.createObjectNode().put("type", "string");
        ((ObjectNode) additive.at("/$defs/turnCommand/properties")).set("clientHint", optional);
        assertThat(incompatibilities(baseline, additive)).isEmpty();

        ObjectNode removed = baseline.deepCopy();
        ((ArrayNode) removed.at("/$defs/assistantEventType/enum")).remove(0);
        assertThat(incompatibilities(baseline, removed)).anyMatch(value -> value.contains("enum"));

        ObjectNode constrained = baseline.deepCopy();
        ((ObjectNode) constrained.at("/$defs/turnCommand/properties/text"))
                .set("enum", mapper.createArrayNode().add("only-this-value"));
        assertThat(incompatibilities(baseline, constrained)).anyMatch(value -> value.contains("enum"));

        EffectiveGradlePolicy policy = EffectiveGradlePolicy.load();
        String contracts = policy.fragment("qa-platform-assistant-contracts.gradle");
        String lifecycle = policy.fragment("qa-platform-lifecycle.gradle");
        assertThat(contracts).contains(
                "tasks.register('assistantContractCompatibilityGate', Test)",
                "failOnNoMatchingTests = true",
                "includeTestsMatching 'com.svedentsov.qa.assistant.contract.AssistantContractCompatibilityPolicyTest'",
                "includeTestsMatching 'com.svedentsov.qa.assistant.contract.AssistantGeneratedContractParityTest'"
        );
        assertThat(lifecycle).contains(
                "tasks.register('orchestrationContractGenerationGate')",
                "tasks.named('verifyAssistantContractGeneration')",
                "tasks.named('assistantContractCompatibilityGate')",
                "tasks.named('orchestrationCiGate')",
                "tasks.named('orchestrationContractGenerationGate')"
        );
    }

    private List<String> incompatibilities(JsonNode baseline, JsonNode current) {
        List<String> problems = new ArrayList<>();
        for (String facet : List.of("$schema", "$id")) {
            if (!baseline.path(facet).equals(current.path(facet))) {
                problems.add("$." + facet);
            }
        }
        compareShape(baseline, current, "$", problems);
        baseline.path("$defs").properties().forEach(entry -> {
            JsonNode currentDefinition = current.path("$defs").get(entry.getKey());
            if (currentDefinition == null) {
                problems.add("$.$defs." + entry.getKey());
            } else {
                compareShape(entry.getValue(), currentDefinition, "$.$defs." + entry.getKey(), problems);
            }
        });
        return List.copyOf(problems);
    }

    private void compareShape(JsonNode baseline, JsonNode current, String path, List<String> problems) {
        if (!baseline.isObject() || !current.isObject()) {
            if (!baseline.equals(current)) {
                problems.add(path);
            }
            return;
        }
        compareType(baseline, current, path, problems);
        compareScalarConstraints(baseline, current, path, problems);
        compareRanges(baseline, current, path, problems);
        if (current.path("uniqueItems").asBoolean(false)
                && !baseline.path("uniqueItems").asBoolean(false)) {
            problems.add(path + ".uniqueItems");
        }
        compareMultipleOf(baseline, current, path, problems);
        if (baseline.has("enum")) {
            if (current.has("enum")) {
                for (JsonNode oldValue : baseline.path("enum")) {
                    if (!contains(current.path("enum"), oldValue)) {
                        problems.add(path + ".enum");
                        break;
                    }
                }
            }
        } else if (current.has("enum")) {
            problems.add(path + ".enum");
        }
        Set<JsonNode> addedRequired = new HashSet<>(required(current));
        addedRequired.removeAll(required(baseline));
        if (!addedRequired.isEmpty()) {
            problems.add(path + ".required");
        }
        baseline.path("properties").properties().forEach(entry -> {
            JsonNode currentProperty = current.path("properties").get(entry.getKey());
            if (currentProperty == null) {
                problems.add(path + ".properties." + entry.getKey());
            } else {
                compareShape(entry.getValue(), currentProperty, path + ".properties." + entry.getKey(), problems);
            }
        });
        compareDirectionalShape(baseline, current, "items", path, problems);
        compareDirectionalShape(baseline, current, "additionalProperties", path, problems);
        for (String composition : List.of("allOf", "anyOf", "oneOf")) {
            if (!baseline.has(composition) && current.has(composition)) {
                problems.add(path + "." + composition);
            } else if (baseline.has(composition) && current.has(composition)
                    && !baseline.path(composition).equals(current.path(composition))) {
                problems.add(path + "." + composition);
            }
        }
    }

    private void compareDirectionalShape(
            JsonNode baseline,
            JsonNode current,
            String field,
            String path,
            List<String> problems
    ) {
        JsonNode oldShape = baseline.has(field) ? baseline.get(field) : mapper.getNodeFactory().booleanNode(true);
        JsonNode newShape = current.has(field) ? current.get(field) : mapper.getNodeFactory().booleanNode(true);
        if (oldShape.isBoolean() && oldShape.asBoolean() && !(newShape.isBoolean() && newShape.asBoolean())) {
            problems.add(path + "." + field);
            return;
        }
        if (oldShape.isObject() && newShape.isBoolean() && !newShape.asBoolean()) {
            problems.add(path + "." + field);
            return;
        }
        if (oldShape.isObject() && newShape.isObject()) {
            compareShape(oldShape, newShape, path + "." + field, problems);
        }
    }

    private void compareType(JsonNode baseline, JsonNode current, String path, List<String> problems) {
        if (!baseline.has("type") && current.has("type")) {
            problems.add(path + ".type");
        } else if (baseline.has("type") && current.has("type")
                && !typeValues(current.get("type")).containsAll(typeValues(baseline.get("type")))) {
            problems.add(path + ".type");
        }
    }

    private void compareScalarConstraints(
            JsonNode baseline,
            JsonNode current,
            String path,
            List<String> problems
    ) {
        for (String facet : SCALAR_CONSTRAINTS) {
            if (!baseline.has(facet) && current.has(facet)) {
                problems.add(path + "." + facet);
            } else if (baseline.has(facet) && current.has(facet)
                    && !baseline.get(facet).equals(current.get(facet))) {
                problems.add(path + "." + facet);
            }
        }
    }

    private void compareRanges(JsonNode baseline, JsonNode current, String path, List<String> problems) {
        for (String facet : MINIMUM_FACETS) {
            if (!baseline.has(facet) && current.has(facet)) {
                problems.add(path + "." + facet);
            } else if (baseline.has(facet) && current.has(facet)
                    && current.get(facet).decimalValue().compareTo(baseline.get(facet).decimalValue()) > 0) {
                problems.add(path + "." + facet);
            }
        }
        for (String facet : MAXIMUM_FACETS) {
            if (!baseline.has(facet) && current.has(facet)) {
                problems.add(path + "." + facet);
            } else if (baseline.has(facet) && current.has(facet)
                    && current.get(facet).decimalValue().compareTo(baseline.get(facet).decimalValue()) < 0) {
                problems.add(path + "." + facet);
            }
        }
    }

    private void compareMultipleOf(JsonNode baseline, JsonNode current, String path, List<String> problems) {
        if (!baseline.has("multipleOf") && current.has("multipleOf")) {
            problems.add(path + ".multipleOf");
        } else if (baseline.has("multipleOf") && current.has("multipleOf")) {
            var oldMultiple = baseline.get("multipleOf").decimalValue();
            var newMultiple = current.get("multipleOf").decimalValue();
            if (newMultiple.signum() <= 0 || oldMultiple.remainder(newMultiple).signum() != 0) {
                problems.add(path + ".multipleOf");
            }
        }
    }

    private Set<JsonNode> required(JsonNode node) {
        Set<JsonNode> values = new HashSet<>();
        node.path("required").forEach(values::add);
        return Set.copyOf(values);
    }

    private Set<JsonNode> typeValues(JsonNode type) {
        Set<JsonNode> values = new HashSet<>();
        if (type.isArray()) {
            type.forEach(values::add);
        } else {
            values.add(type);
        }
        return Set.copyOf(values);
    }

    private void removeArrayValue(ArrayNode array, String value) {
        for (int index = 0; index < array.size(); index++) {
            if (value.equals(array.get(index).asText())) {
                array.remove(index);
                return;
            }
        }
        throw new IllegalArgumentException("Missing array value: " + value);
    }

    private boolean contains(JsonNode array, JsonNode expected) {
        for (JsonNode value : array) {
            if (value.equals(expected)) {
                return true;
            }
        }
        return false;
    }
}
