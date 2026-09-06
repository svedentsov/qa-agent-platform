package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.AbandonDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.CreateDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.CreateVersionDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.ReopenAbandonedDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.UpdateDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.ValidateDraftCommand;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Persistence boundary dedicated to exact V1 profile draft payloads.
 */
public interface PushProfileDraftPort {

    Mono<ProfileDraft> createDraft(CreateDraftCommand command);

    Mono<ProfileDraft> createVersionDraft(
        CreateVersionDraftCommand command
    );

    Mono<ProfileDraft> reopenAbandonedDraft(
        ReopenAbandonedDraftCommand command
    );

    Mono<ProfileDraft> findDraft(UUID projectId, UUID draftId);

    Mono<ProfileDraft> updateDraft(UpdateDraftCommand command);

    Mono<ProfileDraft> validateDraft(ValidateDraftCommand command);

    Mono<ProfileDraft> abandonDraft(AbandonDraftCommand command);
}
