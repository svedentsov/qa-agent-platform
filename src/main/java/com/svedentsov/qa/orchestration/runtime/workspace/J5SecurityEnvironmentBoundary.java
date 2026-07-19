package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.DataScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityEnvironment;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityTestPlan;
import reactor.core.publisher.Mono;

import java.util.Objects;

/** Resolves a server-owned J5 sandbox without exposing its URL or credentials in task input. */
public interface J5SecurityEnvironmentBoundary {

    Mono<SecurityEnvironment> resolve(ResolutionCommand command);

    record ResolutionCommand(
        Command workspaceCommand,
        DataScope scope,
        SecurityTestPlan plan,
        String allowedEnvironmentArtifactHash
    ) {
        public ResolutionCommand {
            workspaceCommand = Objects.requireNonNull(workspaceCommand, "workspaceCommand");
            scope = Objects.requireNonNull(scope, "scope");
            plan = Objects.requireNonNull(plan, "plan");
            if (allowedEnvironmentArtifactHash == null
                || !allowedEnvironmentArtifactHash.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("J5_ALLOWED_ENVIRONMENT_HASH_INVALID");
            }
        }
    }
}
