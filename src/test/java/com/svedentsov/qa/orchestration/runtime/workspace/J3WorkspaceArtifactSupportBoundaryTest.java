package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class J3WorkspaceArtifactSupportBoundaryTest {

    @Test
    void decodeAcceptsOnlyTheExactVersionedEnvelope() {
        J3WorkspaceArtifactSupport support = support(null);
        String valid = """
            {"schemaVersion":"workspace-step-artifact-v1","artifactType":"target",
             "summary":"ready","value":{"answer":42}}
            """;
        assertThat(decode(support, valid, "target", Map.class))
            .isEqualTo(Map.of("answer", 42));

        assertShapeRejected(support, "null");
        assertShapeRejected(support, "[]");
        assertShapeRejected(support, "{}");
        assertShapeRejected(support, envelope("wrong", "target", "ready", "{}"));
        assertShapeRejected(support, envelope("workspace-step-artifact-v1", "other", "ready", "{}"));
        assertShapeRejected(support,
            "{\"schemaVersion\":\"workspace-step-artifact-v1\",\"artifactType\":\"target\",\"summary\":1,\"value\":{}}");
        assertShapeRejected(support, envelope("workspace-step-artifact-v1", "target", " ", "{}"));
        assertShapeRejected(support, envelope("workspace-step-artifact-v1", "target", "ready", "[]"));
    }

    @Test
    void decodeDistinguishesMalformedPayloadFromAValidButIncompatibleValue() {
        J3WorkspaceArtifactSupport support = support(new ObjectMapper());
        assertThatThrownBy(() -> decode(support, "{", "target", Map.class))
            .isInstanceOf(SecurityException.class)
            .hasMessage("J3_PARENT_ARTIFACT_DECODING_FAILED")
            .hasCauseInstanceOf(Exception.class);
        assertThatThrownBy(() -> decode(support,
            envelope("workspace-step-artifact-v1", "target", "ready", "{}"),
            "target", Integer.class))
            .isInstanceOf(SecurityException.class)
            .hasMessage("J3_PARENT_ARTIFACT_DECODING_FAILED")
            .hasCauseInstanceOf(Exception.class);
    }

    @Test
    void deterministicUtilitiesHandleNullCoordinatesAndRejectNullArtifacts() {
        J3WorkspaceArtifactSupport support = support(new ObjectMapper().findAndRegisterModules());
        UUID first = support.stableUuid("coordinate", null, 42);
        UUID second = support.stableUuid("coordinate", null, 42);
        assertThat(first).isEqualTo(second);
        assertThat(support.hash(Map.of("b", 2, "a", 1))).hasSize(64);
        assertThat(support.artifacts("artifact", Map.of("value", 1)))
            .containsOnlyKeys("artifact");
        assertThatThrownBy(() -> support.artifacts(null, Map.of()))
            .isInstanceOf(NullPointerException.class).hasMessageContaining("artifact key");
        assertThatThrownBy(() -> support.artifacts("artifact", null))
            .isInstanceOf(NullPointerException.class).hasMessageContaining("artifact value");
    }

    private void assertShapeRejected(J3WorkspaceArtifactSupport support, String json) {
        assertThatThrownBy(() -> decode(support, json, "target", Map.class))
            .isInstanceOf(SecurityException.class)
            .hasMessage("J3_PARENT_ARTIFACT_SHAPE_INVALID");
    }

    private String envelope(String schema, String artifactType, String summary, String value) {
        return "{\"schemaVersion\":\"" + schema + "\",\"artifactType\":\"" + artifactType
            + "\",\"summary\":\"" + summary + "\",\"value\":" + value + "}";
    }

    private J3WorkspaceArtifactSupport support(ObjectMapper mapper) {
        return new J3WorkspaceArtifactSupport(
            mock(WorkspaceJourneyContextArtifactReader.class),
            mock(WorkspaceExecutionArtifactStore.class), mapper);
    }

    private Object decode(
        J3WorkspaceArtifactSupport support, String json, String artifactType, Class<?> type
    ) {
        try {
            Method method = J3WorkspaceArtifactSupport.class.getDeclaredMethod(
                "decode", String.class, String.class, Class.class);
            method.setAccessible(true);
            return method.invoke(support, json, artifactType, type);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
