package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ProfileVersion;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.PublishProfileCommand;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.PublishExactSuccessorCommand;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.RemoveFamilyCommand;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.VersionCommand;
import reactor.core.publisher.Mono;

/** Transactional command boundary for profile publication lifecycle changes. */
public interface PushProfilePublicationCommandPort {

    Mono<ProfileVersion> publish(PublishProfileCommand command);

    Mono<ProfileVersion> publishExactSuccessorAndMakeDefault(
        PublishExactSuccessorCommand command
    );

    Mono<ProfileVersion> makeDefault(VersionCommand command);

    Mono<ProfileVersion> retire(VersionCommand command);

    Mono<Void> removeFamily(RemoveFamilyCommand command);
}
