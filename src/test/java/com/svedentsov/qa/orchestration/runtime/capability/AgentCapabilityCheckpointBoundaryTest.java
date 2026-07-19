package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.agent.pipelines.core.PipelineRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agent.registry.model.AgentLifecycleStatus;
import com.svedentsov.qa.agent.registry.model.AgentPolicy;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentCapabilityCheckpointBoundaryTest {

    @Test
    void agentMetadataRequiresEveryCoordinateAndCanonicalFingerprintIndependently() {
        AgentDefinition definition = definition();
        Map<String, Object> metadata = new LinkedHashMap<>();
        AgentCapabilityCheckpoint.addAgentMetadata(metadata, definition);
        assertThat(AgentCapabilityCheckpoint.matchesAgentMetadata(metadata, definition)).isTrue();
        assertThat(AgentCapabilityCheckpoint.matchesAgentMetadata(null, definition)).isFalse();
        assertThat(AgentCapabilityCheckpoint.matchesAgentMetadata(metadata, null)).isFalse();

        assertAgentMismatch(metadata, AgentCapabilityCheckpoint.SCHEMA_VERSION_KEY, "bad");
        assertAgentMismatch(metadata, "version", null);
        assertAgentMismatch(metadata, "implementationClass", null);
        assertAgentMismatch(metadata, "contract", "not-a-map");
        assertAgentMismatch(metadata, "policy", "not-a-map");
        assertAgentMismatch(metadata, AgentCapabilityCheckpoint.AGENT_CHECKPOINT_KEY, "not-a-map");
        assertAgentMismatch(metadata, AgentCapabilityCheckpoint.AGENT_FINGERPRINT_KEY, 7);

        assertAgentMismatch(metadata, "version", "other");
        assertAgentMismatch(metadata, "implementationClass", "other.Type");
        assertAgentMismatch(metadata, "contract", Map.of("changed", true));
        assertAgentMismatch(metadata, "policy", Map.of("changed", true));
        assertAgentMismatch(metadata, AgentCapabilityCheckpoint.AGENT_CHECKPOINT_KEY, Map.of("changed", true));
        assertAgentMismatch(metadata, AgentCapabilityCheckpoint.AGENT_FINGERPRINT_KEY, "f".repeat(64));

        assertThat(AgentCapabilityCheckpoint.contract(null)).containsEntry("requiredFields", List.of());
        assertThat(AgentCapabilityCheckpoint.policy(null)).containsEntry("requiresApproval", false);
        assertThat(AgentCapabilityCheckpoint.requiresApproval(null)).isTrue();
        assertThat(AgentCapabilityCheckpoint.requiresApproval(definition)).isFalse();
        AgentDefinition approved = definition();
        when(approved.requiresApproval()).thenReturn(true);
        assertThat(AgentCapabilityCheckpoint.requiresApproval(approved)).isTrue();
    }

    @Test
    void pipelineMetadataAndStagesCoverNullParallelRegisteredAndMissingAgents() {
        PipelineRegistryService.PipelineDefinition pipeline = mock(PipelineRegistryService.PipelineDefinition.class);
        when(pipeline.name()).thenReturn("pipeline");
        when(pipeline.stages()).thenReturn(List.of());
        Function<String, Optional<AgentDefinition>> resolver = name -> Optional.empty();
        Map<String, Object> metadata = new LinkedHashMap<>();
        AgentCapabilityCheckpoint.addPipelineMetadata(metadata, pipeline, true, resolver);
        assertThat(AgentCapabilityCheckpoint.matchesPipelineMetadata(metadata, pipeline, true, resolver)).isTrue();
        assertThat(AgentCapabilityCheckpoint.matchesPipelineMetadata(null, pipeline, true, resolver)).isFalse();
        assertThat(AgentCapabilityCheckpoint.matchesPipelineMetadata(metadata, null, true, resolver)).isFalse();
        assertPipelineMismatch(metadata, pipeline, resolver,
                AgentCapabilityCheckpoint.SCHEMA_VERSION_KEY, "bad");
        assertPipelineMismatch(metadata, pipeline, resolver,
                AgentCapabilityCheckpoint.PIPELINE_CHECKPOINT_KEY, "bad");
        assertPipelineMismatch(metadata, pipeline, resolver,
                AgentCapabilityCheckpoint.PIPELINE_FINGERPRINT_KEY, 7);
        assertPipelineMismatch(metadata, pipeline, resolver,
                AgentCapabilityCheckpoint.PIPELINE_CHECKPOINT_KEY, Map.of("changed", true));
        assertPipelineMismatch(metadata, pipeline, resolver,
                AgentCapabilityCheckpoint.PIPELINE_FINGERPRINT_KEY, "f".repeat(64));

        assertThat(this.<List<Map<String, Object>>>invoke(
                "pipelineStages", new Class<?>[]{List.class, Function.class}, null, resolver)).isEmpty();
        assertThat(this.<List<Map<String, Object>>>invoke(
                "pipelineStages", new Class<?>[]{List.class, Function.class},
                java.util.Collections.singletonList(null), resolver)).singleElement()
                .satisfies(stage -> assertThat(stage).containsEntry("parallel", false));

        PipelineRegistryService.PipelineStage stage = mock(PipelineRegistryService.PipelineStage.class);
        when(stage.parallel()).thenReturn(true);
        when(stage.agents()).thenReturn(List.of(" known ", "missing"));
        AgentDefinition known = definition();
        Function<String, Optional<AgentDefinition>> mixedResolver =
                name -> "known".equals(name) ? Optional.of(known) : Optional.empty();
        List<Map<String, Object>> stages = invoke(
                "pipelineStages", new Class<?>[]{List.class, Function.class}, List.of(stage), mixedResolver);
        assertThat(stages.getFirst()).containsEntry("parallel", true);
        assertThat((List<?>) stages.getFirst().get("agents")).hasSize(2);

        PipelineRegistryService.PipelineStage nullAgents = mock(PipelineRegistryService.PipelineStage.class);
        when(nullAgents.agents()).thenReturn(null);
        assertThat(this.<List<Map<String, Object>>>invoke(
                "pipelineStages", new Class<?>[]{List.class, Function.class}, List.of(nullAgents), resolver))
                .singleElement().satisfies(item -> assertThat((List<?>) item.get("agents")).isEmpty());
    }

    @Test
    void canonicalValuesStringsSchemaAndFingerprintsCoverEverySupportedShape() {
        assertThat(this.<List<String>>invoke("orderedStrings", new Class<?>[]{java.util.Collection.class},
                (Object) null)).isEmpty();
        assertThat(this.<List<String>>invoke("orderedStrings", new Class<?>[]{java.util.Collection.class},
                List.of())).isEmpty();
        List<Object> values = new ArrayList<>();
        values.add(null);
        values.add(" ");
        values.add(" b ");
        values.add("a");
        values.add("a");
        assertThat(this.<List<String>>invoke("orderedStrings",
                new Class<?>[]{java.util.Collection.class}, values)).containsExactly("b", "a");
        assertThat(this.<List<String>>invoke("normalizedStrings",
                new Class<?>[]{java.util.Collection.class}, values)).containsExactly("a", "b");

        assertThat(this.<Map<String, Object>>invoke("canonicalMap", new Class<?>[]{Map.class}, (Object) null))
                .isEmpty();
        assertThat(this.<Map<String, Object>>invoke("canonicalMap", new Class<?>[]{Map.class}, Map.of()))
                .isEmpty();
        Map<Object, Object> raw = new LinkedHashMap<>();
        raw.put(null, "ignored");
        raw.put("map", Map.of("b", 2));
        raw.put("list", List.of("x"));
        raw.put("array", new String[]{"a", "b"});
        raw.put("scalar", 7);
        assertThat(this.<Map<String, Object>>invoke("canonicalMap", new Class<?>[]{Map.class}, raw))
                .containsKeys("map", "list", "array", "scalar").doesNotContainKey("null");

        assertThat(bool("schemaVersionMatches", new Class<?>[]{Object.class}, 1)).isTrue();
        assertThat(bool("schemaVersionMatches", new Class<?>[]{Object.class}, 2)).isFalse();
        assertThat(bool("schemaVersionMatches", new Class<?>[]{Object.class}, "1")).isFalse();
        assertThat(this.<String>invoke("text", new Class<?>[]{Object.class}, (Object) null)).isEmpty();
        assertThat(this.<String>invoke("text", new Class<?>[]{Object.class}, " value ")).isEqualTo("value");

        for (Object value : new Object[]{
                null, Map.of("a", 1), List.of("a"), new int[]{1, 2}, "text", true, 7,
                AgentLifecycleStatus.ACTIVE, new Object()
        }) {
            assertThat(AgentCapabilityCheckpoint.fingerprint(value)).hasSize(64);
        }
        assertThat(bool("sameCanonical", new Class<?>[]{Object.class, Object.class},
                Map.of("a", 1), Map.of("a", 1))).isTrue();
        assertThat(bool("sameCanonical", new Class<?>[]{Object.class, Object.class},
                Map.of("a", 1), Map.of("a", 2))).isFalse();
    }

    private AgentDefinition definition() {
        AgentDefinition definition = mock(AgentDefinition.class);
        when(definition.name()).thenReturn("agent");
        when(definition.version()).thenReturn("1.0.0");
        when(definition.implementationClass()).thenReturn("example.Agent");
        when(definition.lifecycleStatus()).thenReturn(AgentLifecycleStatus.ACTIVE);
        when(definition.permissions()).thenReturn(List.of());
        when(definition.contract()).thenReturn(null);
        when(definition.policy()).thenReturn(null);
        when(definition.requiresApproval()).thenReturn(false);
        return definition;
    }

    private void assertAgentMismatch(Map<String, Object> source, String key, Object value) {
        Map<String, Object> changed = new LinkedHashMap<>(source);
        if (value == null) {
            changed.remove(key);
        } else {
            changed.put(key, value);
        }
        assertThat(AgentCapabilityCheckpoint.matchesAgentMetadata(changed, definition())).isFalse();
    }

    private void assertPipelineMismatch(Map<String, Object> source,
                                        PipelineRegistryService.PipelineDefinition pipeline,
                                        Function<String, Optional<AgentDefinition>> resolver,
                                        String key, Object value) {
        Map<String, Object> changed = new LinkedHashMap<>(source);
        changed.put(key, value);
        assertThat(AgentCapabilityCheckpoint.matchesPipelineMetadata(
                changed, pipeline, true, resolver)).isFalse();
    }

    private boolean bool(String method, Class<?>[] types, Object... arguments) {
        return invoke(method, types, arguments);
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(String methodName, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = AgentCapabilityCheckpoint.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(null, arguments);
        } catch (InvocationTargetException exception) {
            if (exception.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError(exception.getCause());
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }
}
