package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ProfileCapabilities;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ProfileCatalog;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_EDIT;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_PUBLISH;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_DICTIONARY_EDIT;

/** Authorized, side-effect-free query service for the V1 profile catalog. */
@Service
public final class PushProfileCatalogService {

    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PermissionDecisionService permissions;

    public PushProfileCatalogService(
            PushProjectScopeAuthorizer projectAuthorizer,
            PermissionDecisionService permissions
    ) {
        this.projectAuthorizer = Objects.requireNonNull(
                projectAuthorizer,
                "projectAuthorizer"
        );
        this.permissions = Objects.requireNonNull(
                permissions,
                "permissions"
        );
    }

    public Mono<ProfileCatalog> catalog(UUID projectId) {
        return authorizeRead(projectId).thenReturn(
                PushProfileCatalogContracts.catalog()
        );
    }

    public Mono<ProfileCapabilities> capabilities(UUID projectId) {
        return authorizeRead(projectId)
                .then(Mono.defer(() -> Mono.zip(
                        permissions.can(PUSH_QUALITY_PROFILE_EDIT),
                        permissions.can(PUSH_QUALITY_PROFILE_PUBLISH),
                        permissions.can(PUSH_QUALITY_DICTIONARY_EDIT)
                )))
                .map(authorization ->
                        PushProfileCatalogContracts.capabilities(
                                projectId,
                                authorization.getT1(),
                                authorization.getT2(),
                                authorization.getT3()
                        )
                );
    }

    private Mono<Void> authorizeRead(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return projectAuthorizer.requireProjectAccess(projectId)
                .then(Mono.defer(() -> permissions.require(
                        PUSH_QUALITY_PROFILE_READ
                )));
    }
}
