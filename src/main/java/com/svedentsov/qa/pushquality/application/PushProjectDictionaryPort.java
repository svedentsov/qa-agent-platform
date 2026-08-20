package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.CreateDictionaryDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.AbandonDictionaryDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.DictionaryEvaluatorUsage;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.ProjectDictionaryDraft;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.PublishDictionaryDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.PublishedProjectDictionaryVersion;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.UpdateDictionaryDraftCommand;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Persistence boundary for project-owned dictionary versions.
 */
public interface PushProjectDictionaryPort {

    Mono<ProjectDictionaryDraft> createDraft(CreateDictionaryDraftCommand command);

    Mono<ProjectDictionaryDraft> findDraft(UUID projectId, UUID draftId);

    Mono<ProjectDictionaryDraft> findActiveDraft(
        UUID projectId,
        ReferenceType type
    );

    Mono<ProjectDictionaryDraft> updateDraft(UpdateDictionaryDraftCommand command);

    Mono<ProjectDictionaryDraft> abandonDraft(
        AbandonDictionaryDraftCommand command
    );

    Mono<PublishedProjectDictionaryVersion> publishDraft(
        PublishDictionaryDraftCommand command
    );

    Mono<PublishedProjectDictionaryVersion> findPublished(
        UUID projectId,
        ReferenceType type,
        UUID versionId
    );

    Mono<PublishedProjectDictionaryVersion> findLatestPublished(
        UUID projectId,
        ReferenceType type
    );

    Flux<PublishedProjectDictionaryVersion> listPublished(
        UUID projectId,
        ReferenceType type
    );

    Flux<DictionaryEvaluatorUsage> listEvaluatorUsages();
}
