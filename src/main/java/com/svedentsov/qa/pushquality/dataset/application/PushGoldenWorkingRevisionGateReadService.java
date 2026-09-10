package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.dataset.domain.PushGoldenWorkingRevisionGate.View;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ;

@Service
public final class PushGoldenWorkingRevisionGateReadService {
    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenWorkingRevisionGatePort gates;

    public PushGoldenWorkingRevisionGateReadService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenWorkingRevisionGatePort gates
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.gates = Objects.requireNonNull(gates, "gates");
    }

    public Mono<View> view(
        UUID projectId,
        UUID goldenDatasetId,
        UUID datasetRevisionId
    ) {
        return Mono.defer(() -> projects.requireProjectAccess(projectId))
            .then(Mono.defer(() -> permissions.require(
                PUSH_QUALITY_EVALUATION_READ
            )))
            .then(Mono.defer(() -> gates.find(
                projectId, goldenDatasetId, datasetRevisionId
            )))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.NOT_FOUND,
                "GOLDEN_WORKING_REVISION_GATE_NOT_FOUND"
            )));
    }
}
