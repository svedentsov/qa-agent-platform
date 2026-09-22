package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushProfileAuditContracts.PushProfileAuditPage;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.EVALUATION_READ;
import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROFILE_READ;

/**
 * Authorized, side-effect-free query service for profile-family audit history.
 */
@Service
public final class PushProfileAuditService {

    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 200;

    private final PushProjectScopeAuthorizer projects;
    private final PushPermissionPort permissions;
    private final PushProfileAuditPort audits;

    public PushProfileAuditService(
        PushProjectScopeAuthorizer projects,
        PushPermissionPort permissions,
        PushProfileAuditPort audits
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.audits = Objects.requireNonNull(audits, "audits");
    }

    public Mono<PushProfileAuditPage> list(
        UUID projectId,
        UUID profileFamilyId,
        int page,
        int size
    ) {
        return Mono.defer(() -> {
            validate(projectId, profileFamilyId, page, size);
            return projects.requireProjectAccess(projectId)
                .then(Mono.defer(() -> permissions.require(PROFILE_READ)))
                .then(Mono.defer(() -> permissions.require(EVALUATION_READ)))
                .then(Mono.defer(() -> audits.list(projectId, profileFamilyId, page, size)));
        });
    }

    private static void validate(
        UUID projectId,
        UUID profileFamilyId,
        int page,
        int size
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(profileFamilyId, "profileFamilyId");
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new PushQualityFailure(
                BAD_REQUEST,
                "PUSH_PROFILE_AUDITS_PAGE_INVALID"
            );
        }
    }
}
