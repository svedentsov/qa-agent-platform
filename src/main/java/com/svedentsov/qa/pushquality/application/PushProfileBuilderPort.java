package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.AbandonDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.CreateDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileFamilySummary;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.PublishedProfileBase;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.UpdateDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ValidateDraftCommand;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Persistence boundary for profile families and mutable builder drafts. */
public interface PushProfileBuilderPort {

    Flux<ProfileFamilySummary> listFamilies(
            UUID projectId,
            PushProfilePageWindow page
    );

    Mono<Boolean> familyExists(UUID projectId, UUID profileFamilyId);

    Mono<ProfileDraft> createDraft(CreateDraftCommand command);

    Mono<PublishedProfileBase> findPublishedBase(
            UUID projectId,
            UUID profileId
    );

    Mono<ProfileDraft> cloneDraft(CreateDraftCommand command);

    Mono<ProfileDraft> findDraft(UUID projectId, UUID draftId);

    Mono<ProfileDraft> updateDraft(UpdateDraftCommand command);

    Mono<ProfileDraft> validateDraft(ValidateDraftCommand command);

    Mono<ProfileDraft> abandonDraft(AbandonDraftCommand command);

}
