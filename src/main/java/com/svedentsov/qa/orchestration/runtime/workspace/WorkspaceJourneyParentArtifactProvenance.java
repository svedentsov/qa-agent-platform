package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore.StoredArtifact;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactReference;

import java.util.Objects;

/**
 * Единая повторная проверка неизменяемого файла прямого родительского шага.
 *
 * <p>Основной набор ссылок формируется {@link WorkspaceJourneyParentArtifactReader},
 * но каждый исполнитель повторно читает файл перед использованием. Эта проверка
 * не позволяет разным J-сценариям постепенно разойтись в правилах происхождения.</p>
 */
final class WorkspaceJourneyParentArtifactProvenance {

    private WorkspaceJourneyParentArtifactProvenance() {
    }

    static void requireExact(
            Command command,
            ParentArtifactReference reference,
            StoredArtifact stored,
            String failureCode
    ) {
        Command expectedCommand = Objects.requireNonNull(command, "command");
        ParentArtifactReference expectedReference = Objects.requireNonNull(reference, "reference");
        StoredArtifact actual = Objects.requireNonNull(stored, "stored");
        String code = Objects.requireNonNull(failureCode, "failureCode");
        if (code.isBlank()) {
            throw new IllegalArgumentException("failureCode is required");
        }
        if (!actual.artifactId().equals(expectedReference.artifactId())
                || !actual.workspaceId().equals(expectedCommand.workspaceId())
                || !actual.runId().equals(expectedCommand.runId())
                || !actual.stepId().equals(expectedReference.parentStepId())
                || !actual.taskId().equals(expectedReference.parentTaskId())
                || !actual.tenantId().equals(expectedCommand.scope().tenantId())
                || !actual.projectId().equals(expectedCommand.scope().projectId())
                || !actual.sessionId().equals(expectedCommand.scope().sessionId())
                || !actual.artifactType().equals(expectedReference.artifactType())
                || !actual.contentHash().equals(expectedReference.contentHash())
                || actual.contentSize() != expectedReference.size()
                || actual.createdAt().isAfter(expectedReference.verifiedAt())) {
            throw new SecurityException(code);
        }
    }
}
