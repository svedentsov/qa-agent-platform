package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskRequest;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentTaskBoardEnqueueRequestTest {

    @Test
    void fromPathUsesPathBoardIdAndAddsScopedSessionId() {
        UUID pathBoardId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();

        AgentTaskRequest routed = AgentTaskBoardEnqueueRequest.fromPath(
                        pathBoardId,
                        sessionId,
                        new AgentTaskRequest(
                                pathBoardId,
                                UUID.randomUUID(),
                                "root-cause-analyzer",
                                CapabilityProfile.TASK_WORKER,
                                Map.of("query", "Проверить доску"),
                                "trace-1"
                        )
                )
                .toTaskRequest();

        assertThat(routed.boardId()).isEqualTo(pathBoardId);
        assertThat(routed.assignedAgent()).isEqualTo("root-cause-analyzer");
        assertThat(routed.capabilityProfile()).isEqualTo(CapabilityProfile.TASK_WORKER);
        assertThat(routed.traceId()).isEqualTo("trace-1");
        assertThat(routed.input())
                .containsEntry("query", "Проверить доску")
                .containsEntry("sessionId", sessionId.toString());
    }

    @Test
    void fromPathRejectsMismatchedBodyBoardId() {
        UUID pathBoardId = UUID.randomUUID();

        assertThatThrownBy(() -> AgentTaskBoardEnqueueRequest.fromPath(
                pathBoardId,
                null,
                new AgentTaskRequest(
                        UUID.randomUUID(),
                        null,
                        "root-cause-analyzer",
                        CapabilityProfile.AGENT,
                        Map.of("query", "Проверить доску"),
                        null
                )
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("ID доски в запросе должен совпадать с ID доски в пути.");
    }

    @Test
    void fromPathKeepsExplicitSessionIdWhenRequestIsNotSessionScoped() {
        UUID explicitSessionId = UUID.randomUUID();

        AgentTaskRequest routed = AgentTaskBoardEnqueueRequest.fromPath(
                        UUID.randomUUID(),
                        null,
                        new AgentTaskRequest(
                                null,
                                null,
                                null,
                                null,
                                Map.of("sessionId", explicitSessionId.toString()),
                                null
                        )
                )
                .toTaskRequest();

        assertThat(routed.capabilityProfile()).isEqualTo(CapabilityProfile.AGENT);
        assertThat(routed.input()).containsEntry("sessionId", explicitSessionId.toString());
    }

    @Test
    void fromPathRejectsConflictingExplicitSessionId() {
        UUID pathSessionId = UUID.randomUUID();
        UUID bodySessionId = UUID.randomUUID();

        assertThatThrownBy(() -> AgentTaskBoardEnqueueRequest.fromPath(
                UUID.randomUUID(),
                pathSessionId,
                new AgentTaskRequest(
                        null,
                        null,
                        null,
                        null,
                        Map.of("sessionId", bodySessionId.toString()),
                        null
                )
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("sessionId входной полезной нагрузки задачи должен совпадать с sessionId в запросе.");
    }

    @Test
    void fromPathNormalizesMatchingScopedSessionId() {
        UUID sessionId = UUID.randomUUID();

        AgentTaskRequest routed = AgentTaskBoardEnqueueRequest.fromPath(
                        UUID.randomUUID(),
                        sessionId,
                        new AgentTaskRequest(
                                null,
                                null,
                                null,
                                null,
                                Map.of("sessionId", sessionId),
                                null
                        )
                )
                .toTaskRequest();

        assertThat(routed.input()).containsEntry("sessionId", sessionId.toString());
    }

    @Test
    void fromPathKeepsLegacyNullableInputValues() {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("query", null);

        AgentTaskRequest routed = AgentTaskBoardEnqueueRequest.fromPath(
                        UUID.randomUUID(),
                        null,
                        new AgentTaskRequest(null, null, null, null, input, null)
                )
                .toTaskRequest();

        assertThat(routed.input()).containsEntry("query", null);
    }

    @Test
    void fromPathKeepsInputImmutable() {
        AgentTaskRequest routed = AgentTaskBoardEnqueueRequest.fromPath(
                        UUID.randomUUID(),
                        null,
                        new AgentTaskRequest(
                                null,
                                null,
                                null,
                                null,
                                Map.of("query", "Проверить иммутабельность"),
                                null
                        )
                )
                .toTaskRequest();

        assertThatThrownBy(() -> routed.input().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void fromPathSnapshotsNestedInputBeforeCreatingTaskRequest() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "исходный");
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("context", nested);

        AgentTaskRequest routed = AgentTaskBoardEnqueueRequest.fromPath(
                        UUID.randomUUID(),
                        null,
                        new AgentTaskRequest(null, null, null, null, input, null)
                )
                .toTaskRequest();

        nested.put("status", "измененный");
        Map<String, Object> context = (Map<String, Object>) routed.input().get("context");
        assertThat(context).containsEntry("status", "исходный");
        assertThatThrownBy(() -> context.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void workerCommandPreservesNullableResultAndKeepsItImmutable() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("attempt", null);

        AgentTaskBoardApiDtos.WorkerCommand command = new AgentTaskBoardApiDtos.WorkerCommand(
                "worker-1",
                30L,
                "Готово",
                result
        );

        assertThat(command.result()).containsEntry("attempt", null);
        assertThatThrownBy(() -> command.result().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void workerCommandSnapshotsNestedResultBeforeExportingApiDto() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "исходный");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("details", nested);

        AgentTaskBoardApiDtos.WorkerCommand command = new AgentTaskBoardApiDtos.WorkerCommand(
                "worker-1",
                30L,
                "Готово",
                result
        );

        nested.put("status", "измененный");
        Map<String, Object> details = (Map<String, Object>) command.result().get("details");
        assertThat(details).containsEntry("status", "исходный");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
