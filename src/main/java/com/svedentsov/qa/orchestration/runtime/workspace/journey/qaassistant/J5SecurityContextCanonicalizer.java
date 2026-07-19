package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.AccessPolicyInput;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.CodeInput;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.EndpointInput;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.FileInput;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.InlineInput;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.OpenApiInput;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.PreparedSource;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.RuleInput;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.StoredSource;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.ApiEndpoint;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.CodeFile;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.EvidenceKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyHashing;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.CODE_SCHEMA;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.OPENAPI_SCHEMA;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.POLICY_SCHEMA;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.NO_HASH;

/** Canonicalizes both user input and previously verified server sources. */
@Component
public final class J5SecurityContextCanonicalizer {

    private static final Set<String> STORED_OPENAPI_FIELDS = Set.of(
            "schemaVersion", "specificationId", "specificationVersion", "documentHash",
            "endpoints", "observedAt");
    private static final Set<String> STORED_CODE_FIELDS = Set.of(
            "schemaVersion", "repositoryId", "commitHash", "treeHash", "files",
            "observedAt");
    private static final Set<String> STORED_POLICY_FIELDS = Set.of(
            "schemaVersion", "openApiDocumentHash", "codeTreeHash", "rules",
            "unknownOperationIds", "observedAt");
    private static final Set<String> STORED_RULE_FIELDS = Set.of(
            "ruleId", "operationId", "effect", "principal", "resourceBoundary",
            "certainty", "criticality", "evidenceKind", "evidenceContentHash");
    private static final Set<String> API_RULE_FIELDS = Set.of(
            "ruleId", "operationId", "effect", "principal", "resourceBoundary",
            "certainty", "criticality", "evidenceKind");

    private final ObjectMapper mapper;

    public J5SecurityContextCanonicalizer(ObjectMapper objectMapper) {
        ObjectMapper source = objectMapper == null
                ? new ObjectMapper().findAndRegisterModules() : objectMapper;
        this.mapper = source.copy().findAndRegisterModules()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature())
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    public PreparedSource inline(InlineInput input, Instant observedAt) {
        InlineInput value = Objects.requireNonNull(input, "input");
        return prepare(value.sourceLabel(), value.openApi(), value.code(),
                value.accessPolicy(), Objects.requireNonNull(observedAt, "observedAt"));
    }

    public PreparedSource stored(StoredSource source) {
        StoredSource value = Objects.requireNonNull(source, "source");
        try {
            JsonNode open = object(value.openApiPayload(), STORED_OPENAPI_FIELDS,
                    "J5_STORED_OPENAPI_SHAPE_INVALID");
            JsonNode code = object(value.codePayload(), STORED_CODE_FIELDS,
                    "J5_STORED_CODE_SHAPE_INVALID");
            JsonNode policy = object(value.accessPolicyPayload(), STORED_POLICY_FIELDS,
                    "J5_STORED_POLICY_SHAPE_INVALID");
            requireText(open, "schemaVersion", OPENAPI_SCHEMA,
                    "J5_STORED_OPENAPI_SCHEMA_INVALID");
            requireText(code, "schemaVersion", CODE_SCHEMA,
                    "J5_STORED_CODE_SCHEMA_INVALID");
            requireText(policy, "schemaVersion", POLICY_SCHEMA,
                    "J5_STORED_POLICY_SCHEMA_INVALID");

            ObjectNode openInput = mapper.createObjectNode();
            openInput.set("specificationId", open.get("specificationId"));
            openInput.set("specificationVersion", open.get("specificationVersion"));
            openInput.set("endpoints", open.get("endpoints"));
            ObjectNode codeInput = mapper.createObjectNode();
            codeInput.set("repositoryId", code.get("repositoryId"));
            codeInput.set("commitHash", code.get("commitHash"));
            codeInput.set("files", code.get("files"));
            ObjectNode policyInput = mapper.createObjectNode();
            ArrayNode rules = mapper.createArrayNode();
            JsonNode storedRules = policy.path("rules");
            if (!storedRules.isArray()) {
                throw new SecurityException("J5_STORED_POLICY_RULES_INVALID");
            }
            storedRules.forEach(storedRule -> {
                requireFields(storedRule, STORED_RULE_FIELDS,
                        "J5_STORED_POLICY_RULE_INVALID");
                ObjectNode rule = mapper.createObjectNode();
                API_RULE_FIELDS.stream().sorted()
                        .forEach(field -> rule.set(field, storedRule.get(field)));
                rules.add(rule);
            });
            policyInput.set("rules", rules);
            policyInput.set("unknownOperationIds", policy.get("unknownOperationIds"));

            Instant openObserved = instant(open, "observedAt");
            Instant codeObserved = instant(code, "observedAt");
            Instant policyObserved = instant(policy, "observedAt");
            if (!openObserved.equals(value.observedAt())
                    || !codeObserved.equals(value.observedAt())
                    || !policyObserved.equals(value.observedAt())) {
                throw new SecurityException("J5_STORED_SOURCE_TIME_BINDING_INVALID");
            }
            PreparedSource prepared = prepare(
                    value.sourceLabel(),
                    J5SecurityContextApiDtos.openApi(openInput),
                    J5SecurityContextApiDtos.code(codeInput),
                    J5SecurityContextApiDtos.policy(policyInput),
                    value.observedAt());
            JsonNode canonicalOpen = mapper.readTree(prepared.openApiPayload());
            JsonNode canonicalCode = mapper.readTree(prepared.codePayload());
            JsonNode canonicalPolicy = mapper.readTree(prepared.accessPolicyPayload());
            if (!open.path("documentHash").asText().equals(
                    canonicalOpen.path("documentHash").asText())
                    || !code.path("treeHash").asText().equals(
                    canonicalCode.path("treeHash").asText())
                    || !policy.path("openApiDocumentHash").asText().equals(
                    canonicalPolicy.path("openApiDocumentHash").asText())
                    || !policy.path("codeTreeHash").asText().equals(
                    canonicalPolicy.path("codeTreeHash").asText())
                    || !evidenceHashes(policy).equals(evidenceHashes(canonicalPolicy))) {
                throw new SecurityException("J5_STORED_SOURCE_DERIVED_HASH_INVALID");
            }
            return prepared;
        } catch (SecurityException error) {
            throw error;
        } catch (Exception error) {
            SecurityException rejected = new SecurityException("J5_STORED_SOURCE_INVALID");
            rejected.initCause(error);
            throw rejected;
        }
    }

    private PreparedSource prepare(
            String sourceLabel,
            OpenApiInput openApi,
            CodeInput code,
            AccessPolicyInput accessPolicy,
            Instant observedAt
    ) {
        List<EndpointPayload> endpoints = openApi.endpoints().stream()
                .map(this::endpoint)
                .sorted(Comparator.comparing(EndpointPayload::operationId))
                .toList();
        String documentHash = SecurityJourneyHashing.derivedHash(
                "context-openapi-document-v1",
                java.util.stream.Stream.concat(
                        java.util.stream.Stream.of(
                                openApi.specificationId(), openApi.specificationVersion()),
                        endpoints.stream().map(this::endpointHash)).toList());

        List<FilePayload> files = code.files().stream()
                .map(file -> new FilePayload(file.path(), file.contentHash()))
                .sorted(Comparator.comparing(FilePayload::path)).toList();
        List<String> treeValues = new ArrayList<>();
        treeValues.add(code.repositoryId());
        treeValues.add(code.commitHash());
        files.forEach(file -> {
            treeValues.add(file.path());
            treeValues.add(file.contentHash());
        });
        String treeHash = SecurityJourneyHashing.derivedHash(
                "context-code-tree-v1", treeValues);

        Set<String> operations = endpoints.stream().map(EndpointPayload::operationId)
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        Set<String> ruled = accessPolicy.rules().stream().map(RuleInput::operationId)
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        Set<String> unknown = new LinkedHashSet<>(accessPolicy.unknownOperationIds());
        Set<String> denominator = new LinkedHashSet<>(ruled);
        denominator.addAll(unknown);
        if (!operations.equals(denominator) || !java.util.Collections.disjoint(ruled, unknown)) {
            throw new IllegalArgumentException(
                    "J5_CONTEXT_ACCESS_POLICY_OPERATION_DENOMINATOR_INVALID");
        }
        List<RulePayload> rules = accessPolicy.rules().stream()
                .map(rule -> rule(rule, treeHash))
                .sorted(Comparator.comparing(RulePayload::ruleId)).toList();
        List<String> unknownOperations = unknown.stream().sorted().toList();

        OpenApiPayload openPayload = new OpenApiPayload(
                OPENAPI_SCHEMA, openApi.specificationId(), openApi.specificationVersion(),
                documentHash, endpoints, observedAt);
        CodePayload codePayload = new CodePayload(
                CODE_SCHEMA, code.repositoryId(), code.commitHash(), treeHash,
                files, observedAt);
        AccessPolicyPayload policyPayload = new AccessPolicyPayload(
                POLICY_SCHEMA, documentHash, treeHash, rules, unknownOperations, observedAt);
        String openJson = json(openPayload);
        String codeJson = json(codePayload);
        String policyJson = json(policyPayload);
        return new PreparedSource(
                sourceLabel,
                openJson, sha256(openJson),
                codeJson, sha256(codeJson),
                policyJson, sha256(policyJson),
                observedAt);
    }

    private EndpointPayload endpoint(EndpointInput input) {
        List<String> pathParameters = input.pathParameters().stream().sorted().toList();
        List<String> resourceParameters = input.resourceIdentifierParameters().stream()
                .sorted().toList();
        Set<String> placeholders = new LinkedHashSet<>();
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("\\{([A-Za-z0-9._-]+)}").matcher(input.pathTemplate());
        while (matcher.find()) placeholders.add(matcher.group(1));
        if (!placeholders.equals(new LinkedHashSet<>(pathParameters))) {
            throw new IllegalArgumentException("J5_CONTEXT_PATH_PARAMETER_BINDING_INVALID");
        }
        ApiEndpoint draft = new ApiEndpoint(
                input.operationId(), input.pathTemplate(), input.method(), input.sensitivity(),
                input.requestSchemaHash(), input.responseSchemaHash(), pathParameters,
                resourceParameters, NO_HASH);
        ApiEndpoint exact = new ApiEndpoint(
                draft.operationId(), draft.pathTemplate(), draft.method(), draft.sensitivity(),
                draft.requestSchemaHash(), draft.responseSchemaHash(), draft.pathParameters(),
                draft.resourceIdentifierParameters(), SecurityJourneyHashing.endpointHash(draft));
        return new EndpointPayload(
                exact.operationId(), exact.pathTemplate(), exact.method(), exact.sensitivity(),
                exact.requestSchemaHash(), exact.responseSchemaHash(), exact.pathParameters(),
                exact.resourceIdentifierParameters());
    }

    private String endpointHash(EndpointPayload endpoint) {
        ApiEndpoint draft = new ApiEndpoint(
                endpoint.operationId(), endpoint.pathTemplate(), endpoint.method(),
                endpoint.sensitivity(), endpoint.requestSchemaHash(),
                endpoint.responseSchemaHash(), endpoint.pathParameters(),
                endpoint.resourceIdentifierParameters(), NO_HASH);
        return SecurityJourneyHashing.endpointHash(draft);
    }

    private RulePayload rule(RuleInput input, String codeTreeHash) {
        String evidenceHash = input.evidenceKind() == EvidenceKind.CODE_RULE
                ? codeTreeHash
                : SecurityJourneyHashing.derivedHash("context-access-rule-evidence-v1", List.of(
                input.ruleId(), input.operationId(), input.effect().name(), input.principal(),
                input.resourceBoundary().name(), input.certainty().name(),
                input.criticality().name(), input.evidenceKind().name()));
        return new RulePayload(
                input.ruleId(), input.operationId(), input.effect(), input.principal(),
                input.resourceBoundary(), input.certainty(), input.criticality(),
                input.evidenceKind(), evidenceHash);
    }

    private JsonNode object(String json, Set<String> expected, String code) throws Exception {
        JsonNode result = mapper.readTree(json);
        requireFields(result, expected, code);
        return result;
    }

    private void requireFields(JsonNode node, Set<String> expected, String code) {
        if (node == null || !node.isObject() || !fields(node).equals(expected)) {
            throw new SecurityException(code);
        }
    }

    private void requireText(JsonNode node, String field, String expected, String code) {
        if (!node.path(field).isTextual() || !expected.equals(node.path(field).textValue())) {
            throw new SecurityException(code);
        }
    }

    private Instant instant(JsonNode node, String field) throws Exception {
        return mapper.treeToValue(node.path(field), Instant.class);
    }

    private Set<String> evidenceHashes(JsonNode policy) {
        Set<String> result = new HashSet<>();
        policy.path("rules").forEach(rule -> result.add(
                rule.path("ruleId").asText() + ":" + rule.path("evidenceContentHash").asText()));
        return result;
    }

    private Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalArgumentException("J5_CONTEXT_CANONICAL_JSON_FAILED", error);
        }
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("J5_CONTEXT_SHA256_FAILED", error);
        }
    }

    private record OpenApiPayload(
            String schemaVersion,
            String specificationId,
            String specificationVersion,
            String documentHash,
            List<EndpointPayload> endpoints,
            Instant observedAt
    ) { }

    private record EndpointPayload(
            String operationId,
            String pathTemplate,
            com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.HttpMethod method,
            com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.EndpointSensitivity sensitivity,
            String requestSchemaHash,
            String responseSchemaHash,
            List<String> pathParameters,
            List<String> resourceIdentifierParameters
    ) { }

    private record CodePayload(
            String schemaVersion,
            String repositoryId,
            String commitHash,
            String treeHash,
            List<FilePayload> files,
            Instant observedAt
    ) { }

    private record FilePayload(String path, String contentHash) { }

    private record AccessPolicyPayload(
            String schemaVersion,
            String openApiDocumentHash,
            String codeTreeHash,
            List<RulePayload> rules,
            List<String> unknownOperationIds,
            Instant observedAt
    ) { }

    private record RulePayload(
            String ruleId,
            String operationId,
            com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.RuleEffect effect,
            String principal,
            com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.ResourceBoundary resourceBoundary,
            com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.RuleCertainty certainty,
            com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.Criticality criticality,
            EvidenceKind evidenceKind,
            String evidenceContentHash
    ) { }
}
