package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.AccessPolicyInput;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.ApiRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.CodeInput;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.EndpointInput;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.FileInput;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.InlineInput;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.InputMode;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.OpenApiInput;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.RuleInput;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.Criticality;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.EndpointSensitivity;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.EvidenceKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.HttpMethod;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.ResourceBoundary;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.RuleCertainty;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.RuleEffect;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Rejects unknown fields, environment coordinates, credentials and precomputed bindings. */
final class J5SecurityContextApiDtos {

    private static final Set<String> INLINE_FIELDS = Set.of(
            "profileId", "mode", "sourceLabel", "openApi", "code",
            "accessPolicy", "idempotencyKey");
    private static final Set<String> STORED_FIELDS = Set.of(
            "profileId", "mode", "sourceId", "idempotencyKey");
    private static final Set<String> OPENAPI_FIELDS = Set.of(
            "specificationId", "specificationVersion", "endpoints");
    private static final Set<String> ENDPOINT_FIELDS = Set.of(
            "operationId", "pathTemplate", "method", "sensitivity",
            "requestSchemaHash", "responseSchemaHash", "pathParameters",
            "resourceIdentifierParameters");
    private static final Set<String> CODE_FIELDS = Set.of(
            "repositoryId", "commitHash", "files");
    private static final Set<String> FILE_FIELDS = Set.of("path", "contentHash");
    private static final Set<String> POLICY_FIELDS = Set.of("rules", "unknownOperationIds");
    private static final Set<String> RULE_FIELDS = Set.of(
            "ruleId", "operationId", "effect", "principal", "resourceBoundary",
            "certainty", "criticality", "evidenceKind");

    private J5SecurityContextApiDtos() {
    }

    static ApiRequest create(JsonNode request) {
        if (request == null || !request.isObject()) {
            throw invalid("J5_CONTEXT_REQUEST_SHAPE_INVALID");
        }
        rejectForbiddenText(request);
        InputMode mode = enumeration(request, "mode", InputMode.class,
                "J5_CONTEXT_INPUT_MODE_INVALID");
        if (mode == InputMode.STORED_SOURCE) {
            exactFields(request, STORED_FIELDS, "J5_CONTEXT_REQUEST_SHAPE_INVALID");
            return new ApiRequest(
                    text(request, "profileId", 80), mode, null,
                    uuid(request, "sourceId"), text(request, "idempotencyKey", 160));
        }
        exactFields(request, INLINE_FIELDS, "J5_CONTEXT_REQUEST_SHAPE_INVALID");
        InlineInput inline = new InlineInput(
                text(request, "sourceLabel", 240),
                openApi(object(request, "openApi")),
                code(object(request, "code")),
                policy(object(request, "accessPolicy")));
        return new ApiRequest(
                text(request, "profileId", 80), mode, inline, null,
                text(request, "idempotencyKey", 160));
    }

    static OpenApiInput openApi(JsonNode node) {
        exactFields(node, OPENAPI_FIELDS, "J5_CONTEXT_OPENAPI_SHAPE_INVALID");
        JsonNode endpoints = array(node, "endpoints", 1, 20_000,
                "J5_CONTEXT_ENDPOINTS_INVALID");
        List<EndpointInput> result = new ArrayList<>();
        endpoints.forEach(endpoint -> {
            exactFields(endpoint, ENDPOINT_FIELDS, "J5_CONTEXT_ENDPOINT_SHAPE_INVALID");
            result.add(new EndpointInput(
                    text(endpoint, "operationId", 200),
                    text(endpoint, "pathTemplate", 1_000),
                    enumeration(endpoint, "method", HttpMethod.class,
                            "J5_CONTEXT_HTTP_METHOD_INVALID"),
                    enumeration(endpoint, "sensitivity", EndpointSensitivity.class,
                            "J5_CONTEXT_ENDPOINT_SENSITIVITY_INVALID"),
                    optionalText(endpoint, "requestSchemaHash", 64),
                    text(endpoint, "responseSchemaHash", 64),
                    textArray(endpoint, "pathParameters", 128),
                    textArray(endpoint, "resourceIdentifierParameters", 128)));
        });
        return new OpenApiInput(
                text(node, "specificationId", 200),
                text(node, "specificationVersion", 120), result);
    }

    static CodeInput code(JsonNode node) {
        exactFields(node, CODE_FIELDS, "J5_CONTEXT_CODE_SHAPE_INVALID");
        JsonNode files = array(node, "files", 1, 50_000, "J5_CONTEXT_FILES_INVALID");
        List<FileInput> result = new ArrayList<>();
        files.forEach(file -> {
            exactFields(file, FILE_FIELDS, "J5_CONTEXT_FILE_SHAPE_INVALID");
            result.add(new FileInput(
                    text(file, "path", 1_000), text(file, "contentHash", 64)));
        });
        return new CodeInput(
                text(node, "repositoryId", 256),
                text(node, "commitHash", 64), result);
    }

    static AccessPolicyInput policy(JsonNode node) {
        exactFields(node, POLICY_FIELDS, "J5_CONTEXT_ACCESS_POLICY_SHAPE_INVALID");
        JsonNode rules = array(node, "rules", 1, 50_000, "J5_CONTEXT_RULES_INVALID");
        List<RuleInput> result = new ArrayList<>();
        rules.forEach(rule -> {
            exactFields(rule, RULE_FIELDS, "J5_CONTEXT_RULE_SHAPE_INVALID");
            result.add(new RuleInput(
                    text(rule, "ruleId", 200), text(rule, "operationId", 200),
                    enumeration(rule, "effect", RuleEffect.class,
                            "J5_CONTEXT_RULE_EFFECT_INVALID"),
                    text(rule, "principal", 160),
                    enumeration(rule, "resourceBoundary", ResourceBoundary.class,
                            "J5_CONTEXT_RESOURCE_BOUNDARY_INVALID"),
                    enumeration(rule, "certainty", RuleCertainty.class,
                            "J5_CONTEXT_RULE_CERTAINTY_INVALID"),
                    enumeration(rule, "criticality", Criticality.class,
                            "J5_CONTEXT_RULE_CRITICALITY_INVALID"),
                    enumeration(rule, "evidenceKind", EvidenceKind.class,
                            "J5_CONTEXT_RULE_EVIDENCE_KIND_INVALID")));
        });
        return new AccessPolicyInput(result,
                textArray(node, "unknownOperationIds", 20_000));
    }

    private static void rejectForbiddenText(JsonNode node) {
        if (node.isTextual()) {
            String lower = node.textValue().toLowerCase(Locale.ROOT);
            if (lower.contains("http://") || lower.contains("https://")
                    || lower.contains("jdbc:") || lower.contains("password=")
                    || lower.contains("secret=") || lower.contains("token=")
                    || lower.contains("api_key=") || lower.contains("api-key=")) {
                throw new SecurityException("J5_CONTEXT_SECRET_OR_ADDRESS_FORBIDDEN");
            }
            return;
        }
        node.elements().forEachRemaining(J5SecurityContextApiDtos::rejectForbiddenText);
    }

    private static JsonNode object(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isObject()) {
            throw invalid("J5_CONTEXT_" + field.toUpperCase(Locale.ROOT) + "_INVALID");
        }
        return value;
    }

    private static JsonNode array(
            JsonNode parent,
            String field,
            int minimum,
            int maximum,
            String code
    ) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isArray()
                || value.size() < minimum || value.size() > maximum) {
            throw invalid(code);
        }
        return value;
    }

    private static List<String> textArray(JsonNode parent, String field, int maximum) {
        JsonNode values = array(parent, field, 0, maximum,
                "J5_CONTEXT_" + field.toUpperCase(Locale.ROOT) + "_INVALID");
        List<String> result = new ArrayList<>();
        values.forEach(value -> {
            if (!value.isTextual()) {
                throw invalid("J5_CONTEXT_" + field.toUpperCase(Locale.ROOT) + "_INVALID");
            }
            result.add(textValue(value, field, 256));
        });
        if (result.stream().distinct().count() != result.size()) {
            throw invalid("J5_CONTEXT_" + field.toUpperCase(Locale.ROOT) + "_DUPLICATED");
        }
        return List.copyOf(result);
    }

    private static <E extends Enum<E>> E enumeration(
            JsonNode parent,
            String field,
            Class<E> type,
            String code
    ) {
        try {
            return Enum.valueOf(type, text(parent, field, 64));
        } catch (RuntimeException error) {
            throw new IllegalArgumentException(code, error);
        }
    }

    private static UUID uuid(JsonNode parent, String field) {
        try {
            return UUID.fromString(text(parent, field, 36));
        } catch (RuntimeException error) {
            throw new IllegalArgumentException("J5_CONTEXT_" + field.toUpperCase(Locale.ROOT)
                    + "_INVALID", error);
        }
    }

    private static String optionalText(JsonNode parent, String field, int maximum) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isTextual()) {
            throw invalid("J5_CONTEXT_" + field.toUpperCase(Locale.ROOT) + "_INVALID");
        }
        return value.textValue().isBlank() ? "" : textValue(value, field, maximum);
    }

    private static String text(JsonNode parent, String field, int maximum) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isTextual()) {
            throw invalid("J5_CONTEXT_" + field.toUpperCase(Locale.ROOT) + "_INVALID");
        }
        return textValue(value, field, maximum);
    }

    private static String textValue(JsonNode value, String field, int maximum) {
        String result = value.textValue().strip();
        if (result.isEmpty() || result.length() > maximum || result.indexOf('\0') >= 0
                || result.chars().anyMatch(character -> Character.isISOControl(character)
                && character != '\n' && character != '\r' && character != '\t')) {
            throw invalid("J5_CONTEXT_" + field.toUpperCase(Locale.ROOT) + "_INVALID");
        }
        return result;
    }

    private static void exactFields(JsonNode node, Set<String> expected, String code) {
        if (node == null || !node.isObject() || !fields(node).equals(expected)) {
            throw invalid(code);
        }
    }

    private static Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }

    private static IllegalArgumentException invalid(String code) {
        return new IllegalArgumentException(code);
    }
}
