package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .ValidationIssue;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .ValidationState;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushProfileDraftContractsTest {

    @Test
    void returnsVersionedV1EtagAndAcceptsLifecyclePublishedStatus() {
        ProfileDraft draft = new ProfileDraft(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                null,
                DraftStatus.PUBLISHED,
                7,
                PushProfileCatalogContracts.recommendedPreset(),
                ValidationState.VALID,
                List.of(),
                "a".repeat(64),
                "owner",
                Instant.parse("2026-08-04T10:00:00Z"),
                "owner",
                Instant.parse("2026-08-04T10:01:00Z")
        );

        assertThat(draft.etag())
                .isEqualTo("\"push-profile-draft-v1-7\"");
        assertThat(DraftStatus.values()).contains(DraftStatus.PUBLISHED);
    }

    @Test
    void validationIssueRequiresBoundedMachineCodeAndFieldPath() {
        assertThatThrownBy(() -> new ValidationIssue(
                IssueSeverity.ERROR,
                "not-a-code",
                "toneOfVoice.groups",
                "Ошибка",
                "Исправьте настройку"
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("machine code");
        assertThatThrownBy(() -> new ValidationIssue(
                IssueSeverity.ERROR,
                "VALID_CODE",
                "bad path!",
                "Ошибка",
                "Исправьте настройку"
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("fieldPath");
        assertThatThrownBy(() -> new ValidationIssue(
                IssueSeverity.ERROR,
                "VALID_CODE",
                "toneOfVoice.groups",
                "я".repeat(1_001),
                "Исправьте настройку"
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("too long");
    }

    @Test
    void fingerprintIsAllowedOnlyForValidDraft() {
        assertThatThrownBy(() -> new ProfileDraft(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                null,
                DraftStatus.DRAFT,
                1,
                PushProfileCatalogContracts.recommendedPreset(),
                ValidationState.DIRTY,
                List.of(),
                "a".repeat(64),
                "owner",
                Instant.parse("2026-08-04T10:00:00Z"),
                "owner",
                Instant.parse("2026-08-04T10:00:00Z")
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Only a valid draft");
    }

    @Test
    void baseProfileProvenanceRequiresAnExactIdAndPositiveVersionPair() {
        assertThatThrownBy(() -> new ProfileDraft(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                DraftStatus.DRAFT,
                1,
                PushProfileCatalogContracts.recommendedPreset(),
                ValidationState.DIRTY,
                List.of(),
                null,
                "owner",
                Instant.parse("2026-08-04T10:00:00Z"),
                "owner",
                Instant.parse("2026-08-04T10:00:00Z")
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("provided together");

        assertThatThrownBy(() -> new ProfileDraft(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                0,
                DraftStatus.DRAFT,
                1,
                PushProfileCatalogContracts.recommendedPreset(),
                ValidationState.DIRTY,
                List.of(),
                null,
                "owner",
                Instant.parse("2026-08-04T10:00:00Z"),
                "owner",
                Instant.parse("2026-08-04T10:00:00Z")
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("positive");
    }
}
