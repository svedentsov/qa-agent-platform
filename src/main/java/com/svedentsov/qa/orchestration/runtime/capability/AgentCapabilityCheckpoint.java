package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.agent.pipelines.core.PipelineRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentContract;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agent.registry.model.AgentPolicy;

import java.lang.reflect.Array;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Builds the canonical, immutable capability state that an approval authorizes.
 *
 * <p>The same representation is used when a catalog entry is created and immediately before an
 * approved side effect is executed. Missing checkpoint fields therefore fail closed instead of
 * silently degrading to a partial version/contract comparison.</p>
 */
public final class AgentCapabilityCheckpoint {

    public static final int SCHEMA_VERSION = 1;
    public static final String AGENT_CHECKPOINT_KEY = "agentCheckpoint";
    public static final String AGENT_FINGERPRINT_KEY = "agentCheckpointFingerprint";
    public static final String PIPELINE_CHECKPOINT_KEY = "pipelineCheckpoint";
    public static final String PIPELINE_FINGERPRINT_KEY = "pipelineCheckpointFingerprint";
    public static final String SCHEMA_VERSION_KEY = "checkpointSchemaVersion";

    private AgentCapabilityCheckpoint() {
    }

    public static Map<String, Object> contract(AgentDefinition definition) {
        AgentContract contract = definition == null ? null : definition.contract();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("contractId", text(contract == null ? null : contract.contractId()));
        result.put("schemaVersion", text(contract == null ? null : contract.schemaVersion()));
        result.put("inputSchema", canonicalMap(contract == null ? null : contract.inputSchema()));
        result.put("outputSchema", canonicalMap(contract == null ? null : contract.outputSchema()));
        Object required = contract == null || contract.inputSchema() == null
                ? List.of()
                : contract.inputSchema().get("required");
        result.put("requiredFields", required instanceof Collection<?> collection
                ? orderedStrings(collection)
                : List.of());
        return immutable(result);
    }

    public static Map<String, Object> policy(AgentDefinition definition) {
        AgentPolicy policy = definition == null || definition.policy() == null
                ? AgentPolicy.none()
                : definition.policy();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("requiresApproval", policy.requiresApproval());
        result.put("riskLevel", text(policy.riskLevel()));
        result.put("permissions", normalizedStrings(policy.permissions()));
        result.put("readScopes", normalizedStrings(policy.readScopes()));
        result.put("writeScopes", normalizedStrings(policy.writeScopes()));
        result.put("externalIntegrations", normalizedStrings(policy.externalIntegrations()));
        return immutable(result);
    }

    public static Map<String, Object> agent(AgentDefinition definition) {
        Objects.requireNonNull(definition, "Agent definition is required");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("schemaVersion", SCHEMA_VERSION);
        result.put("name", text(definition.name()));
        result.put("version", text(definition.version()));
        result.put("implementationClass", text(definition.implementationClass()));
        result.put("lifecycleStatus", definition.lifecycleStatus() == null
                ? ""
                : definition.lifecycleStatus().name());
        result.put("requiresApproval", definition.requiresApproval());
        result.put("permissions", normalizedStrings(definition.permissions()));
        result.put("contract", contract(definition));
        result.put("policy", policy(definition));
        return immutable(result);
    }

    public static String agentFingerprint(AgentDefinition definition) {
        return fingerprint(agent(definition));
    }

    public static boolean requiresApproval(AgentDefinition definition) {
        if (definition == null) {
            return true;
        }
        AgentPolicy policy = definition.policy() == null ? AgentPolicy.none() : definition.policy();
        return definition.requiresApproval() || policy.requiresApproval();
    }

    public static void addAgentMetadata(Map<String, Object> metadata, AgentDefinition definition) {
        Objects.requireNonNull(metadata, "Capability metadata is required");
        Map<String, Object> checkpoint = agent(definition);
        metadata.put(SCHEMA_VERSION_KEY, SCHEMA_VERSION);
        metadata.put("version", checkpoint.get("version"));
        metadata.put("implementationClass", checkpoint.get("implementationClass"));
        metadata.put("contract", checkpoint.get("contract"));
        metadata.put("policy", checkpoint.get("policy"));
        metadata.put(AGENT_CHECKPOINT_KEY, checkpoint);
        metadata.put(AGENT_FINGERPRINT_KEY, fingerprint(checkpoint));
    }

    public static boolean matchesAgentMetadata(Map<String, Object> metadata, AgentDefinition current) {
        if (metadata == null || current == null
                || !schemaVersionMatches(metadata.get(SCHEMA_VERSION_KEY))
                || !metadata.containsKey("version")
                || !metadata.containsKey("implementationClass")
                || !(metadata.get("contract") instanceof Map<?, ?> contract)
                || !(metadata.get("policy") instanceof Map<?, ?> policy)
                || !(metadata.get(AGENT_CHECKPOINT_KEY) instanceof Map<?, ?> checkpoint)
                || !(metadata.get(AGENT_FINGERPRINT_KEY) instanceof String fingerprint)) {
            return false;
        }
        Map<String, Object> expected = agent(current);
        return Objects.equals(metadata.get("version"), expected.get("version"))
                && Objects.equals(metadata.get("implementationClass"), expected.get("implementationClass"))
                && sameCanonical(contract, expected.get("contract"))
                && sameCanonical(policy, expected.get("policy"))
                && sameCanonical(checkpoint, expected)
                && Objects.equals(fingerprint, fingerprint(expected));
    }

    public static Map<String, Object> pipeline(
            PipelineRegistryService.PipelineDefinition pipeline,
            boolean requiresApproval,
            Function<String, Optional<AgentDefinition>> definitionResolver
    ) {
        Objects.requireNonNull(pipeline, "Pipeline definition is required");
        Objects.requireNonNull(definitionResolver, "Agent definition resolver is required");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("schemaVersion", SCHEMA_VERSION);
        result.put("name", text(pipeline.name()));
        result.put("requiresApproval", requiresApproval);
        result.put("stages", pipelineStages(pipeline.stages(), definitionResolver));
        return immutable(result);
    }

    public static void addPipelineMetadata(
            Map<String, Object> metadata,
            PipelineRegistryService.PipelineDefinition pipeline,
            boolean requiresApproval,
            Function<String, Optional<AgentDefinition>> definitionResolver
    ) {
        Objects.requireNonNull(metadata, "Capability metadata is required");
        Map<String, Object> checkpoint = pipeline(pipeline, requiresApproval, definitionResolver);
        metadata.put(SCHEMA_VERSION_KEY, SCHEMA_VERSION);
        metadata.put("stages", checkpoint.get("stages"));
        metadata.put(PIPELINE_CHECKPOINT_KEY, checkpoint);
        metadata.put(PIPELINE_FINGERPRINT_KEY, fingerprint(checkpoint));
    }

    public static boolean matchesPipelineMetadata(
            Map<String, Object> metadata,
            PipelineRegistryService.PipelineDefinition current,
            boolean requiresApproval,
            Function<String, Optional<AgentDefinition>> definitionResolver
    ) {
        if (metadata == null || current == null
                || !schemaVersionMatches(metadata.get(SCHEMA_VERSION_KEY))
                || !(metadata.get(PIPELINE_CHECKPOINT_KEY) instanceof Map<?, ?> checkpoint)
                || !(metadata.get(PIPELINE_FINGERPRINT_KEY) instanceof String fingerprint)) {
            return false;
        }
        Map<String, Object> expected = pipeline(current, requiresApproval, definitionResolver);
        return sameCanonical(checkpoint, expected)
                && Objects.equals(fingerprint, fingerprint(expected));
    }

    public static String fingerprint(Object value) {
        StringBuilder canonical = new StringBuilder();
        appendCanonical(canonical, value);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static List<Map<String, Object>> pipelineStages(
            List<PipelineRegistryService.PipelineStage> stages,
            Function<String, Optional<AgentDefinition>> definitionResolver
    ) {
        if (stages == null) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>(stages.size());
        for (int stageIndex = 0; stageIndex < stages.size(); stageIndex++) {
            PipelineRegistryService.PipelineStage stage = stages.get(stageIndex);
            Map<String, Object> stageCheckpoint = new LinkedHashMap<>();
            stageCheckpoint.put("index", stageIndex);
            stageCheckpoint.put("parallel", stage != null && stage.parallel());
            List<Map<String, Object>> agents = new ArrayList<>();
            List<String> names = stage == null || stage.agents() == null ? List.of() : stage.agents();
            for (String agentName : names) {
                String normalizedName = text(agentName);
                Optional<AgentDefinition> definition = definitionResolver.apply(normalizedName);
                Map<String, Object> agentCheckpoint = new LinkedHashMap<>();
                agentCheckpoint.put("name", normalizedName);
                agentCheckpoint.put("registered", definition.isPresent());
                agentCheckpoint.put("fingerprint", definition
                        .map(AgentCapabilityCheckpoint::agentFingerprint)
                        .orElseGet(() -> "missing:" + fingerprint(Map.of("name", normalizedName))));
                agents.add(immutable(agentCheckpoint));
            }
            stageCheckpoint.put("agents", List.copyOf(agents));
            result.add(immutable(stageCheckpoint));
        }
        return List.copyOf(result);
    }

    private static List<String> normalizedStrings(Collection<?> values) {
        return orderedStrings(values).stream().sorted().toList();
    }

    private static List<String> orderedStrings(Collection<?> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return values.stream()
                .filter(Objects::nonNull)
                .map(Object::toString)
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .distinct()
                .toList();
    }

    private static Map<String, Object> canonicalMap(Map<?, ?> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> sorted = new TreeMap<>();
        source.forEach((key, value) -> {
            if (key != null) {
                sorted.put(key.toString(), canonicalValue(value));
            }
        });
        return immutable(sorted);
    }

    private static Object canonicalValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return canonicalMap(map);
        }
        if (value instanceof Collection<?> collection) {
            List<Object> result = new ArrayList<>(collection.size());
            collection.forEach(item -> result.add(canonicalValue(item)));
            return Collections.unmodifiableList(result);
        }
        if (value != null && value.getClass().isArray()) {
            int length = Array.getLength(value);
            List<Object> result = new ArrayList<>(length);
            for (int index = 0; index < length; index++) {
                result.add(canonicalValue(Array.get(value, index)));
            }
            return Collections.unmodifiableList(result);
        }
        return value;
    }

    private static Map<String, Object> immutable(Map<String, Object> source) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }

    private static boolean schemaVersionMatches(Object value) {
        return value instanceof Number number && number.intValue() == SCHEMA_VERSION;
    }

    private static boolean sameCanonical(Object left, Object right) {
        return Objects.equals(fingerprint(canonicalValue(left)), fingerprint(canonicalValue(right)));
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString().trim();
    }

    private static void appendCanonical(StringBuilder target, Object value) {
        if (value == null) {
            target.append('N');
            return;
        }
        if (value instanceof Map<?, ?> map) {
            target.append('M').append(map.size()).append('{');
            map.entrySet().stream()
                    .sorted(Comparator.comparing(entry -> Objects.toString(entry.getKey(), "")))
                    .forEach(entry -> {
                        appendCanonical(target, Objects.toString(entry.getKey(), ""));
                        appendCanonical(target, entry.getValue());
                    });
            target.append('}');
            return;
        }
        if (value instanceof Collection<?> collection) {
            target.append('L').append(collection.size()).append('[');
            collection.forEach(item -> appendCanonical(target, item));
            target.append(']');
            return;
        }
        if (value.getClass().isArray()) {
            int length = Array.getLength(value);
            target.append('A').append(length).append('[');
            for (int index = 0; index < length; index++) {
                appendCanonical(target, Array.get(value, index));
            }
            target.append(']');
            return;
        }
        if (value instanceof String string) {
            target.append('S').append(string.length()).append(':').append(string);
            return;
        }
        if (value instanceof Boolean bool) {
            target.append(bool ? "B1" : "B0");
            return;
        }
        if (value instanceof Number number) {
            target.append('D').append(number);
            return;
        }
        if (value instanceof Enum<?> enumeration) {
            target.append('E').append(enumeration.getDeclaringClass().getName())
                    .append(':').append(enumeration.name());
            return;
        }
        target.append('O').append(value.getClass().getName()).append(':').append(value);
    }
}
