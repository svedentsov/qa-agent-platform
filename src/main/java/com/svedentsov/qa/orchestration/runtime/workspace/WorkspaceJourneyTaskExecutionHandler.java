package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTask;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Binding;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Authority;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ContextReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactSet;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Scope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Result;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RequiredCapability;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.time.Instant;
import java.util.regex.Pattern;

/** Routes durable J1-J7 tasks only to explicitly registered typed service adapters. */
@Component
final class WorkspaceJourneyTaskExecutionHandler implements AgentTaskExecutionHandler {

    private static final String SCHEMA = "workspace-step-task-v1";
    private static final Pattern SCHEMA_MARKER = Pattern.compile(
            "\\\"schemaVersion\\\"\\s*:\\s*\\\"workspace-step-task-v1\\\"");
    private static final Set<String> FIELDS = Set.of(
            "schemaVersion", "workspaceId", "runId", "stepId", "stepKey",
            "capabilityId", "capabilityVersion", "capabilityType", "inputHash", "input");
    private static final TypeReference<Map<String, Object>> OBJECT_MAP = new TypeReference<>() { };
    private static final Set<String> AUTHORITY_FIELDS = Set.of(
            "schemaVersion", "scopeHash", "planHash", "bindingHash", "contextReferences");
    private static final Set<String> CONTEXT_REFERENCE_FIELDS = Set.of(
            "kind", "artifactRef", "artifactId", "artifactType", "schemaVersion",
            "contentHash", "evidenceId", "evidenceSource", "verifiedAt");

    private final WorkspaceJourneyCapabilityExecutorRegistry registry;
    private final ObjectMapper objectMapper;
    private final WorkspaceJourneyAuthorityReader authorityReader;
    private final WorkspaceJourneyParentArtifactReader parentArtifactReader;

    @Autowired
    WorkspaceJourneyTaskExecutionHandler(
            WorkspaceJourneyCapabilityExecutorRegistry registry,
            ObjectMapper objectMapper,
            WorkspaceJourneyAuthorityReader authorityReader,
            WorkspaceJourneyParentArtifactReader parentArtifactReader
    ) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.authorityReader = Objects.requireNonNull(authorityReader, "authorityReader");
        this.parentArtifactReader = Objects.requireNonNull(
                parentArtifactReader, "parentArtifactReader");
    }

    WorkspaceJourneyTaskExecutionHandler(
            WorkspaceJourneyCapabilityExecutorRegistry registry,
            ObjectMapper objectMapper
    ) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.authorityReader = null;
        this.parentArtifactReader = null;
    }

    @Override
    public boolean supports(AgentTask task) {
        String payload = task == null ? null : task.getInputPayload();
        return payload != null && SCHEMA_MARKER.matcher(payload).find();
    }

    @Override
    public Mono<AgentRuntimeResult> execute(AgentTask task, String workerId) {
        return Mono.fromCallable(() -> parse(task))
                .flatMap(command -> attachAuthority(command)
                        .flatMap(this::attachParents)
                        .flatMap(registry::execute)
                        .map(result -> runtimeResult(command, result, workerId)));
    }

    private Mono<Command> attachAuthority(Command command) {
        return authorityReader == null
                ? Mono.just(command)
                : authorityReader.attach(command);
    }

    private Mono<Command> attachParents(Command command) {
        return parentArtifactReader == null
                ? Mono.just(command)
                : parentArtifactReader.attach(command);
    }

    private Command parse(AgentTask task) {
        try {
            JsonNode root = objectMapper.readTree(task == null ? null : task.getInputPayload());
            if (root == null || !root.isObject() || !fields(root).equals(FIELDS)
                    || !SCHEMA.equals(text(root, "schemaVersion"))
                    || !root.path("input").isObject()) {
                throw invalid("WORKSPACE_JOURNEY_TASK_ENVELOPE_INVALID");
            }
            String capabilityId = text(root, "capabilityId");
            int capabilityVersion = positiveInt(text(root, "capabilityVersion"));
            AgentCapabilityType capabilityType = AgentCapabilityType.valueOf(text(root, "capabilityType"));
            RequiredCapability registered = WorkspaceRouteCapabilities.find(capabilityId)
                    .filter(value -> value.version() == capabilityVersion)
                    .filter(value -> value.type() == capabilityType)
                    .orElseThrow(() -> invalid("WORKSPACE_JOURNEY_CAPABILITY_BINDING_INVALID"));
            Map<String, Object> input = new LinkedHashMap<>(
                    objectMapper.convertValue(root.path("input"), OBJECT_MAP));
            List<String> expectedArtifacts = stringList(root.path("input"), "expectedArtifacts", true);
            List<String> requiredChecks = stringList(root.path("input"), "requiredChecks", false);
            Authority authority = authority(input.remove("workspaceJourneyAuthority"));
            return new Command(
                    uuid(root, "workspaceId"),
                    uuid(root, "runId"),
                    uuid(root, "stepId"),
                    text(root, "stepKey"),
                    new Binding(
                            registered.id(), registered.version(), registered.type(),
                            registry.find(registered)
                                    .map(executor -> executor.binding().executorId())
                                    .orElse("unavailable")),
                    new Scope(
                            inputText(input, "workspaceTenantId"),
                            inputUuid(input, "workspaceProjectId"),
                            inputUuid(input, "sessionId")),
                    java.util.Optional.ofNullable(authority),
                    ParentArtifactSet.exact(List.of()),
                    text(root, "inputHash"),
                    input,
                    expectedArtifacts,
                    requiredChecks);
        } catch (WorkspaceJourneyCapabilityUnavailableException error) {
            throw error;
        } catch (Exception error) {
            throw invalid("WORKSPACE_JOURNEY_TASK_ENVELOPE_INVALID", error);
        }
    }

    private Authority authority(Object raw) {
        if (raw == null) {
            return null;
        }
        JsonNode node = objectMapper.valueToTree(raw);
        if (!node.isObject() || !fields(node).equals(AUTHORITY_FIELDS)
                || !"workspace-journey-authority-v1".equals(text(node, "schemaVersion"))
                || !node.path("contextReferences").isArray()
                || node.path("contextReferences").size() > 128) {
            throw invalid("WORKSPACE_JOURNEY_AUTHORITY_INVALID");
        }
        List<ContextReference> references = new ArrayList<>();
        for (JsonNode reference : node.path("contextReferences")) {
            if (!reference.isObject() || !fields(reference).equals(CONTEXT_REFERENCE_FIELDS)) {
                throw invalid("WORKSPACE_JOURNEY_CONTEXT_REFERENCE_INVALID");
            }
            references.add(new ContextReference(
                    text(reference, "kind"), text(reference, "artifactRef"),
                    uuid(reference, "artifactId"), text(reference, "artifactType"),
                    positiveIntNode(reference, "schemaVersion"),
                    text(reference, "contentHash"), uuid(reference, "evidenceId"),
                    text(reference, "evidenceSource"),
                    Instant.parse(text(reference, "verifiedAt"))));
        }
        return new Authority(
                text(node, "scopeHash"), text(node, "planHash"),
                text(node, "bindingHash"), references);
    }

    private int positiveIntNode(JsonNode root, String field) {
        JsonNode value = root.get(field);
        if (value == null || !value.canConvertToInt() || value.intValue() < 1) {
            throw invalid("WORKSPACE_JOURNEY_TASK_FIELD_INVALID:" + field);
        }
        return value.intValue();
    }

    private String inputText(Map<String, Object> input, String field) {
        Object value = input.get(field);
        if (!(value instanceof String text) || text.isBlank()) {
            throw invalid("WORKSPACE_JOURNEY_TASK_FIELD_MISSING:" + field);
        }
        return text.trim();
    }

    private UUID inputUuid(Map<String, Object> input, String field) {
        try {
            return UUID.fromString(inputText(input, field));
        } catch (IllegalArgumentException error) {
            throw invalid("WORKSPACE_JOURNEY_TASK_FIELD_INVALID:" + field, error);
        }
    }

    private AgentRuntimeResult runtimeResult(Command command, Result result, String workerId) {
        if (!result.artifacts().keySet().equals(new LinkedHashSet<>(command.expectedArtifacts()))
                || !result.checks().keySet().equals(new LinkedHashSet<>(command.requiredChecks()))) {
            throw new WorkspaceJourneyCapabilityUnavailableException(
                    command.binding().capabilityId(),
                    "WORKSPACE_JOURNEY_EXECUTOR_OUTPUT_CONTRACT_INVALID",
                    Disposition.FAILED);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("summary", result.summary());
        payload.put("artifacts", result.artifacts());
        payload.put("checks", result.checks());
        String answer;
        try {
            answer = objectMapper.writeValueAsString(payload);
        } catch (Exception error) {
            throw new WorkspaceJourneyCapabilityUnavailableException(
                    command.binding().capabilityId(),
                    "WORKSPACE_JOURNEY_EXECUTOR_OUTPUT_ENCODING_FAILED",
                    Disposition.FAILED);
        }
        Map<String, Object> trace = Map.of(
                "eventType", "WORKSPACE_JOURNEY_TYPED_EXECUTION",
                "capabilityId", command.binding().capabilityId(),
                "capabilityVersion", command.binding().capabilityVersion(),
                "executorId", command.binding().executorId(),
                "inputHash", command.inputHash(),
                "workerIdPresent", workerId != null && !workerId.isBlank());
        return new AgentRuntimeResult(
                answer, false, List.of(), List.of(trace), AgentRuntimeStatus.COMPLETED,
                java.util.List.of());
    }

    private WorkspaceJourneyCapabilityUnavailableException invalid(String code) {
        return invalid(code, null);
    }

    private WorkspaceJourneyCapabilityUnavailableException invalid(String code, Throwable cause) {
        WorkspaceJourneyCapabilityUnavailableException result =
                new WorkspaceJourneyCapabilityUnavailableException(
                        "unknown", code, Disposition.FAILED);
        if (cause != null) {
            result.initCause(cause);
        }
        return result;
    }

    private Set<String> fields(JsonNode root) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = root.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }

    private String text(JsonNode root, String field) {
        JsonNode value = root.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw invalid("WORKSPACE_JOURNEY_TASK_FIELD_MISSING:" + field);
        }
        return value.textValue();
    }

    private UUID uuid(JsonNode root, String field) {
        return UUID.fromString(text(root, field));
    }

    private int positiveInt(String value) {
        int result = Integer.parseInt(value);
        if (result < 1) {
            throw invalid("WORKSPACE_JOURNEY_CAPABILITY_VERSION_INVALID");
        }
        return result;
    }

    private List<String> stringList(JsonNode input, String field, boolean required) {
        JsonNode values = input.get(field);
        if (values == null || !values.isArray() || values.size() > 64 || required && values.isEmpty()) {
            throw invalid("WORKSPACE_JOURNEY_TASK_" + field.toUpperCase() + "_INVALID");
        }
        List<String> result = new ArrayList<>();
        for (JsonNode value : values) {
            if (!value.isTextual() || value.textValue().isBlank()) {
                throw invalid("WORKSPACE_JOURNEY_TASK_" + field.toUpperCase() + "_INVALID");
            }
            result.add(value.textValue());
        }
        if (new LinkedHashSet<>(result).size() != result.size()) {
            throw invalid("WORKSPACE_JOURNEY_TASK_" + field.toUpperCase() + "_INVALID");
        }
        return List.copyOf(result);
    }
}
