package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ProfileFamilySummary;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ProfileVersion;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.PublicationSnapshot;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Read-only publication catalog and immutable snapshot projections. */
public interface PushProfilePublicationReadPort {

    Flux<ProfileFamilySummary> listFamilies(
        UUID projectId,
        PushProfilePageWindow page
    );

    Flux<ProfileVersion> listVersions(
        UUID projectId,
        UUID profileFamilyId,
        PushProfilePageWindow page
    );

    Mono<ProfileVersion> findVersion(
        UUID projectId,
        UUID profileFamilyId,
        int version
    );

    Mono<PublicationSnapshot> findSnapshot(
        UUID projectId,
        UUID profileId
    );
}
