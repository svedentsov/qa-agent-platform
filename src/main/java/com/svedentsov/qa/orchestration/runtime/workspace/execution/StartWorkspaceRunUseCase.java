package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Objects;

/** Starts an immutable run definition and queues only dependency-free root steps in one database call. */
@Service
public final class StartWorkspaceRunUseCase {

    private final WorkspaceExecutionRepository repository;
    private final WorkspaceExecutionCodec codec;

    StartWorkspaceRunUseCase(WorkspaceExecutionRepository repository, ObjectMapper objectMapper) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.codec = new WorkspaceExecutionCodec(objectMapper);
    }

    public Mono<WorkspaceExecutionContracts.StartResult> start(
            WorkspaceExecutionContracts.StartCommand command
    ) {
        return Mono.defer(() -> {
            WorkspaceExecutionContracts.StartCommand value = Objects.requireNonNull(command, "command");
            WorkspaceExecutionCodec.EncodedPayload plan = codec.encodePlan(value.plan());
            return repository.start(value, plan);
        });
    }
}
