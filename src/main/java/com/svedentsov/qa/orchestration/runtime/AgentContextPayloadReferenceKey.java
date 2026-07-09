package com.svedentsov.qa.orchestration.runtime;

import java.util.List;

/**
 * Типизированная карта ключей полезной нагрузки, из которых агентская среда строит контекстные ссылки.
 */
enum AgentContextPayloadReferenceKey {
    AGENT_TASK_ID("agentTaskId", AgentContextReferenceType.TASK_RESULT, false),
    TASK_ID("taskId", AgentContextReferenceType.TASK_RESULT, false),
    BOARD_ID("boardId", AgentContextReferenceType.TASK_RESULT, false),
    ARTIFACT_ID("artifactId", AgentContextReferenceType.ARTIFACT, true),
    RUNTIME_ARTIFACT_ID("runtimeArtifactId", AgentContextReferenceType.ARTIFACT, true),
    TRAJECTORY_ID("trajectoryId", AgentContextReferenceType.TRAJECTORY, true),
    GIT_DIFF_ID("gitDiffId", AgentContextReferenceType.GIT_DIFF, false),
    DIFF_ID("diffId", AgentContextReferenceType.GIT_DIFF, false),
    FILE_ID("fileId", AgentContextReferenceType.FILE, true),
    SOURCE_ID("sourceId", AgentContextReferenceType.FILE, true),
    TEST_CASE_ID("testCaseId", AgentContextReferenceType.TMS_TEST_CASE, true),
    TMS_TEST_CASE_ID("tmsTestCaseId", AgentContextReferenceType.TMS_TEST_CASE, true),
    URL("url", AgentContextReferenceType.URL, true);

    private final String payloadKey;
    private final AgentContextReferenceType referenceType;
    private final boolean copiedFromTaskBoardResult;

    AgentContextPayloadReferenceKey(
            String payloadKey,
            AgentContextReferenceType referenceType,
            boolean copiedFromTaskBoardResult
    ) {
        this.payloadKey = payloadKey;
        this.referenceType = referenceType;
        this.copiedFromTaskBoardResult = copiedFromTaskBoardResult;
    }

    String payloadKey() {
        return payloadKey;
    }

    AgentContextReferenceType referenceType() {
        return referenceType;
    }

    static List<AgentContextPayloadReferenceKey> taskBoardResultHandleKeys() {
        return java.util.Arrays.stream(values())
                .filter(key -> key.copiedFromTaskBoardResult)
                .toList();
    }
}
