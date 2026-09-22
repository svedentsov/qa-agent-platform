package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileAuditContracts.PushProfileAuditPage;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Project-scoped read port for profile-family audit lineage.
 */
public interface PushProfileAuditPort {

    Mono<PushProfileAuditPage> list(
        UUID projectId,
        UUID profileFamilyId,
        int page,
        int size
    );
}
