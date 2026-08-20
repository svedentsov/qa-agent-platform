package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ProfileFamilySummary;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ProfileVersion;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.PublicationSnapshot;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.PublishProfileCommand;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.PublishExactSuccessorCommand;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.VersionCommand;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Atomic persistence boundary for immutable V1 profile versions.
 */
public interface PushProfilePublicationLifecyclePort {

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

    Mono<ProfileVersion> publish(PublishProfileCommand command);

    Mono<ProfileVersion> publishExactSuccessorAndMakeDefault(
        PublishExactSuccessorCommand command
    );

    Mono<ProfileVersion> makeDefault(VersionCommand command);

    Mono<ProfileVersion> retire(VersionCommand command);
}
