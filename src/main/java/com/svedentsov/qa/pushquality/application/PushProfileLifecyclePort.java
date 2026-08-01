package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts
        .ProfileVersionView;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts
        .PublishProfileCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts
        .VersionCommand;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Atomic persistence boundary for immutable profile version lifecycle. */
public interface PushProfileLifecyclePort {

    Flux<ProfileVersionView> listVersions(
            UUID projectId,
            UUID profileFamilyId,
            PushProfilePageWindow page
    );

    Mono<ProfileVersionView> findVersion(
            UUID projectId,
            UUID profileFamilyId,
            int version
    );

    Mono<ProfileVersionView> publish(PublishProfileCommand command);

    Mono<ProfileVersionView> makeDefault(VersionCommand command);

    Mono<ProfileVersionView> retire(VersionCommand command);
}
