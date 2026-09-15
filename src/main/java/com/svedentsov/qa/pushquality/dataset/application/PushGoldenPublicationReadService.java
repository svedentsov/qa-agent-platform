package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import java.util.Objects;
import java.util.UUID;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ;

@Service
public final class PushGoldenPublicationReadService {
    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenPublicationReadPort publications;
    public PushGoldenPublicationReadService(PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,PushGoldenPublicationReadPort publications) {
        this.projects=Objects.requireNonNull(projects,"projects");
        this.permissions=Objects.requireNonNull(permissions,"permissions");
        this.publications=Objects.requireNonNull(publications,"publications");
    }
    public Mono<PushGoldenPublicationReadPort.View> view(UUID projectId,UUID datasetId) {
        return Mono.defer(() -> projects.requireProjectAccess(projectId))
            .then(Mono.defer(() -> permissions.require(
                PUSH_QUALITY_EVALUATION_READ
            )))
            .then(Mono.defer(()->publications.find(projectId,datasetId)))
            .switchIfEmpty(Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.NOT_FOUND,
                "GOLDEN_PUBLICATION_DATASET_NOT_FOUND")));
    }
}
