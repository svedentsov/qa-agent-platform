package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts.UsageKind;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ResolvedEvaluator;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.EvaluatorSelection;
import reactor.core.publisher.Flux;

import java.util.Objects;
import java.util.List;
import java.util.UUID;

/**
 * Bounded project-scoped source documents for evaluator usage projection.
 */
public interface PushEvaluatorUsagePort {

    int MAX_DOCUMENTS = 5_000;

    Flux<UsageDocument> load(UUID projectId);

    final class ProjectionLimitExceeded extends IllegalStateException {
        public ProjectionLimitExceeded() {
            super("Evaluator usage projection exceeds bound");
        }
    }

    record UsageDocument(
        UsageKind kind,
        UUID profileFamilyId,
        UUID profileId,
        UUID draftId,
        Integer version,
        String profileName,
        boolean defaultProfile,
        ConfigurableProfileForm form,
        Long draftRevision,
        String profileFingerprint,
        List<ResolvedEvaluator> resolvedEvaluators,
        List<EvaluatorBinding> executionBindings
    ) {

        public UsageDocument(UsageKind kind, UUID profileFamilyId, UUID profileId,
                             UUID draftId, Integer version, String profileName,
                             boolean defaultProfile, ConfigurableProfileForm form,
                             Long draftRevision, String profileFingerprint,
                             List<ResolvedEvaluator> resolvedEvaluators) {
            this(kind, profileFamilyId, profileId, draftId, version, profileName,
                defaultProfile, form, draftRevision, profileFingerprint, resolvedEvaluators, List.of());
        }

        public UsageDocument {
            kind = Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            profileName = Objects.requireNonNull(profileName, "profileName");
            resolvedEvaluators = resolvedEvaluators == null
                ? List.of() : List.copyOf(resolvedEvaluators);
            executionBindings = executionBindings == null
                ? List.of() : List.copyOf(executionBindings);
            if (executionBindings.stream().map(EvaluatorBinding::evaluatorCode).distinct().count()
                != executionBindings.size()) {
                throw new IllegalArgumentException("Standalone evaluator usage codes must be distinct");
            }
            if (form == null && executionBindings.isEmpty()
                || kind == UsageKind.ACTIVE_DRAFT && (!executionBindings.isEmpty() || form == null)) {
                throw new IllegalArgumentException("Evaluator usage source is missing or inconsistent");
            }
        }

        public List<EvaluatorSelection> selections() {
            // A standalone publication is an immutable execution authority in its
            // own right; an older profile form cannot override its selections.
            return executionBindings.isEmpty() ? form.evaluatorBindings()
                : executionBindings.stream().map(binding -> new EvaluatorSelection(
                    binding.evaluatorCode(), binding.evaluatorVersionId()
                )).toList();
        }
    }
}
