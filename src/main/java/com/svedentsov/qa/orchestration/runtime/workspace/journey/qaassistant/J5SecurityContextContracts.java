package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5SecurityContextProfileCatalog.ProfileView;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.Criticality;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.EndpointSensitivity;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.EvidenceKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.HttpMethod;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.ResourceBoundary;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.RuleCertainty;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.RuleEffect;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Strict public and persistence contracts for preparing all four J5 contexts. */
public final class J5SecurityContextContracts {

    public static final String OPENAPI_ARTIFACT_TYPE = "qa.context.openapi-snapshot";
    public static final String CODE_ARTIFACT_TYPE = "qa.context.code-snapshot";
    public static final String POLICY_ARTIFACT_TYPE = "qa.context.access-policy";
    public static final String ENVIRONMENT_ARTIFACT_TYPE = "qa.context.allowed-environment";
    public static final String OPENAPI_SCHEMA = "qa-context-openapi-snapshot-v1";
    public static final String CODE_SCHEMA = "qa-context-code-snapshot-v1";
    public static final String POLICY_SCHEMA = "qa-context-access-policy-v1";

    private static final Pattern TOKEN =
            Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:/-]{0,255}");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern COMMIT = Pattern.compile("(?:[0-9a-f]{40}|[0-9a-f]{64})");
    private static final UUID NIL = new UUID(0, 0);

    private J5SecurityContextContracts() {
    }

    public enum InputMode {
        INLINE,
        STORED_SOURCE
    }

    public record EndpointInput(
            String operationId,
            String pathTemplate,
            HttpMethod method,
            EndpointSensitivity sensitivity,
            String requestSchemaHash,
            String responseSchemaHash,
            List<String> pathParameters,
            List<String> resourceIdentifierParameters
    ) {
        public EndpointInput {
            operationId = token(operationId, "operationId", 200);
            pathTemplate = path(pathTemplate);
            method = Objects.requireNonNull(method, "method");
            sensitivity = Objects.requireNonNull(sensitivity, "sensitivity");
            requestSchemaHash = optionalHash(requestSchemaHash, "requestSchemaHash");
            responseSchemaHash = hash(responseSchemaHash, "responseSchemaHash");
            pathParameters = tokens(pathParameters, 128, "pathParameters");
            resourceIdentifierParameters = tokens(
                    resourceIdentifierParameters, 128, "resourceIdentifierParameters");
            if (!Set.copyOf(pathParameters).containsAll(resourceIdentifierParameters)) {
                throw new IllegalArgumentException("J5_CONTEXT_RESOURCE_PARAMETERS_INVALID");
            }
        }
    }

    public record OpenApiInput(
            String specificationId,
            String specificationVersion,
            List<EndpointInput> endpoints
    ) {
        public OpenApiInput {
            specificationId = token(specificationId, "specificationId", 200);
            specificationVersion = token(specificationVersion, "specificationVersion", 120);
            endpoints = unique(endpoints, 20_000, "J5_CONTEXT_ENDPOINTS_INVALID");
            if (endpoints.stream().map(EndpointInput::operationId).distinct().count()
                    != endpoints.size()) {
                throw new IllegalArgumentException("J5_CONTEXT_OPERATION_ID_DUPLICATED");
            }
        }
    }

    public record FileInput(String path, String contentHash) {
        public FileInput {
            path = repositoryPath(path);
            contentHash = hash(contentHash, "contentHash");
        }
    }

    public record CodeInput(
            String repositoryId,
            String commitHash,
            List<FileInput> files
    ) {
        public CodeInput {
            repositoryId = token(repositoryId, "repositoryId", 256);
            commitHash = Objects.requireNonNull(commitHash, "commitHash").strip();
            if (!COMMIT.matcher(commitHash).matches()) {
                throw new IllegalArgumentException("J5_CONTEXT_COMMIT_HASH_INVALID");
            }
            files = unique(files, 50_000, "J5_CONTEXT_FILES_INVALID");
            if (files.stream().map(FileInput::path).distinct().count() != files.size()) {
                throw new IllegalArgumentException("J5_CONTEXT_FILE_PATH_DUPLICATED");
            }
        }
    }

    public record RuleInput(
            String ruleId,
            String operationId,
            RuleEffect effect,
            String principal,
            ResourceBoundary resourceBoundary,
            RuleCertainty certainty,
            Criticality criticality,
            EvidenceKind evidenceKind
    ) {
        public RuleInput {
            ruleId = token(ruleId, "ruleId", 200);
            operationId = token(operationId, "operationId", 200);
            effect = Objects.requireNonNull(effect, "effect");
            principal = token(principal, "principal", 160);
            resourceBoundary = Objects.requireNonNull(resourceBoundary, "resourceBoundary");
            certainty = Objects.requireNonNull(certainty, "certainty");
            criticality = Objects.requireNonNull(criticality, "criticality");
            evidenceKind = Objects.requireNonNull(evidenceKind, "evidenceKind");
            boolean confirmed = certainty == RuleCertainty.CONFIRMED
                    && EnumSet.of(EvidenceKind.CODE_RULE, EvidenceKind.POLICY_RULE)
                    .contains(evidenceKind);
            boolean hypothesis = certainty == RuleCertainty.HYPOTHESIS
                    && evidenceKind == EvidenceKind.RULE_INFERENCE;
            if (!confirmed && !hypothesis) {
                throw new IllegalArgumentException(
                        "J5_CONTEXT_RULE_CERTAINTY_EVIDENCE_INVALID");
            }
        }
    }

    public record AccessPolicyInput(
            List<RuleInput> rules,
            List<String> unknownOperationIds
    ) {
        public AccessPolicyInput {
            rules = uniqueAllowEmpty(rules, 50_000, "J5_CONTEXT_RULES_INVALID");
            unknownOperationIds = tokens(unknownOperationIds, 20_000,
                    "unknownOperationIds");
            if (rules.isEmpty()
                    || rules.stream().map(RuleInput::ruleId).distinct().count() != rules.size()) {
                throw new IllegalArgumentException("J5_CONTEXT_RULES_INCOMPLETE_OR_DUPLICATED");
            }
        }
    }

    public record InlineInput(
            String sourceLabel,
            OpenApiInput openApi,
            CodeInput code,
            AccessPolicyInput accessPolicy
    ) {
        public InlineInput {
            sourceLabel = safeLabel(sourceLabel, "sourceLabel");
            openApi = Objects.requireNonNull(openApi, "openApi");
            code = Objects.requireNonNull(code, "code");
            accessPolicy = Objects.requireNonNull(accessPolicy, "accessPolicy");
        }
    }

    public record ApiRequest(
            String profileId,
            InputMode mode,
            InlineInput inlineInput,
            UUID sourceId,
            String idempotencyKey
    ) {
        public ApiRequest {
            profileId = token(profileId, "profileId", 80);
            mode = Objects.requireNonNull(mode, "mode");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            if ((mode == InputMode.INLINE) != (inlineInput != null)
                    || (mode == InputMode.STORED_SOURCE) != (sourceId != null)) {
                throw new IllegalArgumentException("J5_CONTEXT_INPUT_MODE_SHAPE_INVALID");
            }
            if (sourceId != null) requiredId(sourceId, "sourceId");
        }
    }

    public record PreparedSource(
            String sourceLabel,
            String openApiPayload,
            String openApiHash,
            String codePayload,
            String codeHash,
            String accessPolicyPayload,
            String accessPolicyHash,
            Instant observedAt
    ) {
        public PreparedSource {
            sourceLabel = safeLabel(sourceLabel, "sourceLabel");
            openApiPayload = payload(openApiPayload, "openApiPayload", 16_000_000);
            openApiHash = hash(openApiHash, "openApiHash");
            codePayload = payload(codePayload, "codePayload", 32_000_000);
            codeHash = hash(codeHash, "codeHash");
            accessPolicyPayload = payload(accessPolicyPayload,
                    "accessPolicyPayload", 32_000_000);
            accessPolicyHash = hash(accessPolicyHash, "accessPolicyHash");
            observedAt = Objects.requireNonNull(observedAt, "observedAt");
        }
    }

    public record StoredSource(
            UUID sourceId,
            String sourceLabel,
            String openApiPayload,
            String codePayload,
            String accessPolicyPayload,
            Instant observedAt
    ) {
        public StoredSource {
            sourceId = requiredId(sourceId, "sourceId");
            sourceLabel = safeLabel(sourceLabel, "sourceLabel");
            openApiPayload = payload(openApiPayload, "openApiPayload", 16_000_000);
            codePayload = payload(codePayload, "codePayload", 32_000_000);
            accessPolicyPayload = payload(accessPolicyPayload,
                    "accessPolicyPayload", 32_000_000);
            observedAt = Objects.requireNonNull(observedAt, "observedAt");
        }
    }

    public record SourceView(UUID sourceId, String label, Instant observedAt) {
        public SourceView {
            sourceId = requiredId(sourceId, "sourceId");
            label = safeLabel(label, "label");
            observedAt = Objects.requireNonNull(observedAt, "observedAt");
        }
    }

    public record CreateCommand(
            UUID captureId,
            UUID runId,
            ArtifactCoordinates openApi,
            ArtifactCoordinates code,
            ArtifactCoordinates policy,
            ArtifactCoordinates environment,
            AssistantScope scope,
            String profileId,
            String profileLabel,
            boolean profileInlineInputAllowed,
            InputMode mode,
            UUID sourceId,
            PreparedSource source,
            String environmentPayload,
            String environmentHash,
            String requestedBy,
            String idempotencyKey
    ) {
        public CreateCommand {
            captureId = requiredId(captureId, "captureId");
            runId = requiredId(runId, "runId");
            openApi = Objects.requireNonNull(openApi, "openApi");
            code = Objects.requireNonNull(code, "code");
            policy = Objects.requireNonNull(policy, "policy");
            environment = Objects.requireNonNull(environment, "environment");
            List<UUID> ids = java.util.stream.Stream.concat(
                    java.util.stream.Stream.of(captureId, runId),
                    java.util.stream.Stream.of(openApi, code, policy, environment)
                            .flatMap(ArtifactCoordinates::ids)).toList();
            if (ids.stream().distinct().count() != ids.size()) {
                throw new IllegalArgumentException("J5_CONTEXT_IDS_MUST_BE_UNIQUE");
            }
            scope = Objects.requireNonNull(scope, "scope");
            profileId = token(profileId, "profileId", 80);
            profileLabel = safeLabel(profileLabel, "profileLabel");
            mode = Objects.requireNonNull(mode, "mode");
            if ((mode == InputMode.STORED_SOURCE) != (sourceId != null)) {
                throw new IllegalArgumentException("J5_CONTEXT_SOURCE_BINDING_INVALID");
            }
            source = Objects.requireNonNull(source, "source");
            environmentPayload = payload(environmentPayload,
                    "environmentPayload", 64_000);
            environmentHash = hash(environmentHash, "environmentHash");
            requestedBy = safeActor(requestedBy);
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record ArtifactCoordinates(
            UUID stepId,
            UUID taskId,
            UUID artifactId,
            UUID receiptId,
            UUID evidenceId
    ) {
        public ArtifactCoordinates {
            stepId = requiredId(stepId, "stepId");
            taskId = requiredId(taskId, "taskId");
            artifactId = requiredId(artifactId, "artifactId");
            receiptId = requiredId(receiptId, "receiptId");
            evidenceId = requiredId(evidenceId, "evidenceId");
            if (java.util.stream.Stream.of(
                    stepId, taskId, artifactId, receiptId, evidenceId)
                    .distinct().count() != 5) {
                throw new IllegalArgumentException("J5_CONTEXT_COORDINATE_IDS_INVALID");
            }
        }

        java.util.stream.Stream<UUID> ids() {
            return java.util.stream.Stream.of(stepId, taskId, artifactId, receiptId, evidenceId);
        }
    }

    public record CaptureView(
            UUID captureId,
            UUID workspaceId,
            String status,
            ProfileView profile,
            InputMode inputMode,
            UUID sourceId,
            String sourceLabel,
            String requestedBy,
            List<ContextClaim> contextClaims,
            Instant createdAt,
            Instant completedAt
    ) {
        public CaptureView {
            captureId = requiredId(captureId, "captureId");
            workspaceId = requiredId(workspaceId, "workspaceId");
            if (!"SUCCEEDED".equals(status)) {
                throw new IllegalArgumentException("J5_CONTEXT_CAPTURE_STATUS_INVALID");
            }
            profile = Objects.requireNonNull(profile, "profile");
            inputMode = Objects.requireNonNull(inputMode, "inputMode");
            if ((inputMode == InputMode.STORED_SOURCE) != (sourceId != null)) {
                throw new IllegalArgumentException("J5_CONTEXT_CAPTURE_SOURCE_INVALID");
            }
            sourceLabel = safeLabel(sourceLabel, "sourceLabel");
            requestedBy = safeActor(requestedBy);
            contextClaims = List.copyOf(contextClaims == null ? List.of() : contextClaims);
            Set<ContextKind> expected = Set.of(
                    ContextKind.OPENAPI_SNAPSHOT,
                    ContextKind.CODE_SNAPSHOT,
                    ContextKind.ACCESS_POLICY,
                    ContextKind.ALLOWED_ENVIRONMENT);
            if (contextClaims.size() != 4
                    || !contextClaims.stream().map(ContextClaim::kind)
                    .collect(java.util.stream.Collectors.toSet()).equals(expected)
                    || contextClaims.stream().anyMatch(claim -> claim.schemaVersion() != 1)) {
                throw new IllegalArgumentException("J5_CONTEXT_CLAIMS_INCOMPLETE");
            }
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            completedAt = Objects.requireNonNull(completedAt, "completedAt");
            if (completedAt.isBefore(createdAt)) {
                throw new IllegalArgumentException("J5_CONTEXT_CAPTURE_TIME_INVALID");
            }
        }
    }

    private static String token(String value, String field, int maximum) {
        String result = text(value, field, maximum);
        if (!TOKEN.matcher(result).matches()) {
            throw new IllegalArgumentException("J5_CONTEXT_TOKEN_INVALID:" + field);
        }
        return result;
    }

    static String safeLabel(String value, String field) {
        String result = text(value, field, 240);
        String lower = result.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("http://") || lower.contains("https://")
                || lower.contains("jdbc:") || lower.contains("password")
                || lower.contains("secret") || lower.contains("api key")
                || lower.contains("api-key") || lower.contains("token=")) {
            throw new IllegalArgumentException("J5_CONTEXT_SECRET_OR_ADDRESS_FORBIDDEN");
        }
        return result;
    }

    private static String safeActor(String value) {
        return text(value, "requestedBy", 160);
    }

    private static String path(String value) {
        String result = text(value, "pathTemplate", 1_000);
        if (!result.startsWith("/") || result.contains("//") || result.contains("..")
                || result.contains("?") || result.contains("#") || result.contains("://")) {
            throw new IllegalArgumentException("J5_CONTEXT_API_PATH_INVALID");
        }
        return result;
    }

    private static String repositoryPath(String value) {
        String result = text(value, "path", 1_000).replace('\\', '/');
        if (result.startsWith("/") || result.contains("../") || result.contains("/../")
                || result.endsWith("/..") || result.contains(":") || result.contains("//")) {
            throw new IllegalArgumentException("J5_CONTEXT_REPOSITORY_PATH_INVALID");
        }
        return result;
    }

    private static String hash(String value, String field) {
        String result = Objects.requireNonNull(value, field).strip();
        if (!SHA256.matcher(result).matches()) {
            throw new IllegalArgumentException("J5_CONTEXT_HASH_INVALID:" + field);
        }
        return result;
    }

    private static String optionalHash(String value, String field) {
        return value == null || value.isBlank() ? "" : hash(value, field);
    }

    private static String payload(String value, String field, int maximum) {
        String result = text(value, field, maximum);
        if (!result.startsWith("{") || !result.endsWith("}")) {
            throw new IllegalArgumentException("J5_CONTEXT_PAYLOAD_INVALID:" + field);
        }
        return result;
    }

    private static String text(String value, String field, int maximum) {
        String result = Objects.requireNonNull(value, field).strip();
        if (result.isEmpty() || result.length() > maximum || result.indexOf('\0') >= 0
                || result.chars().anyMatch(character -> Character.isISOControl(character)
                && character != '\n' && character != '\r' && character != '\t')) {
            throw new IllegalArgumentException("J5_CONTEXT_TEXT_INVALID:" + field);
        }
        return result;
    }

    private static List<String> tokens(List<String> values, int maximum, String field) {
        List<String> result = List.copyOf(values == null ? List.of() : values).stream()
                .map(value -> token(value, field, 256)).toList();
        if (result.size() > maximum || result.stream().distinct().count() != result.size()) {
            throw new IllegalArgumentException("J5_CONTEXT_TOKEN_LIST_INVALID:" + field);
        }
        return result;
    }

    private static <T> List<T> unique(List<T> values, int maximum, String code) {
        List<T> result = uniqueAllowEmpty(values, maximum, code);
        if (result.isEmpty()) throw new IllegalArgumentException(code);
        return result;
    }

    private static <T> List<T> uniqueAllowEmpty(List<T> values, int maximum, String code) {
        List<T> result = List.copyOf(values == null ? List.of() : values);
        if (result.size() > maximum || result.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(code);
        }
        return result;
    }

    private static UUID requiredId(UUID value, String field) {
        if (value == null || NIL.equals(value)) {
            throw new IllegalArgumentException("J5_CONTEXT_ID_INVALID:" + field);
        }
        return value;
    }
}
