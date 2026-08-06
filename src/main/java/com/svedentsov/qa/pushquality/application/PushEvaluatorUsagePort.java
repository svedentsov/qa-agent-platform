package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .UsageKind;
import reactor.core.publisher.Flux;

import java.util.Objects;
import java.util.UUID;

/** Bounded project-scoped source documents for evaluator usage projection. */
public interface PushEvaluatorUsagePort {

    int MAX_DOCUMENTS = 5_000;

    Flux<UsageDocument> load(UUID projectId);

    record UsageDocument(
            UsageKind kind,
            UUID profileFamilyId,
            UUID profileId,
            UUID draftId,
            Integer version,
            String profileName,
            boolean defaultProfile,
            ConfigurableProfileForm form
    ) {

        public UsageDocument {
            kind = Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            profileName = Objects.requireNonNull(profileName, "profileName");
            form = Objects.requireNonNull(form, "form");
        }
    }
}
