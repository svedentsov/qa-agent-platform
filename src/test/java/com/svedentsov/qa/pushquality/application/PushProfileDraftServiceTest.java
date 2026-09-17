package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
    .ConfigurablePresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
    .ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
    .EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.*;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts
    .ProfileVersion;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts
    .PublicationSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes
    .PROFILE_EDIT;
import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes
    .PROFILE_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PushProfileDraftServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );
    private static final Instant NOW =
        Instant.parse("2026-08-04T12:00:00Z");

    private PushProjectScopeAuthorizer authorizer;
    private PushPermissionPort permissions;
    private PushProfileDraftPort drafts;
    private PushProfilePublicationReadPort lifecycle;
    private PushEvaluatorVersionBindingResolver evaluatorVersions;
    private PushProfileDraftService service;

    @BeforeEach
    void setUp() {
        authorizer = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PushPermissionPort.class);
        drafts = mock(PushProfileDraftPort.class);
        lifecycle = mock(PushProfilePublicationReadPort.class);
        evaluatorVersions = mock(PushEvaluatorVersionBindingResolver.class);
        service = new PushProfileDraftService(
            authorizer,
            permissions,
            drafts,
            lifecycle,
            new PushProfileDraftValidator(
                new ObjectMapper().findAndRegisterModules()
            ),
            evaluatorVersions,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
        when(authorizer.requireProjectAccess(PROJECT_ID))
            .thenReturn(Mono.just(identity()));
        when(permissions.require(PROFILE_EDIT))
            .thenReturn(Mono.empty());
        when(permissions.require(PROFILE_READ))
            .thenReturn(Mono.empty());
        when(evaluatorVersions.resolve(any(), any(), any()))
            .thenReturn(Mono.just(java.util.Map.of()));
    }

    @Test
    void createsSuccessorDraftFromTheExactPublishedSnapshot() {
        UUID familyId = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
        );
        UUID profileId = UUID.fromString(
            "40000000-0000-0000-0000-000000000001"
        );
        UUID evaluatorVersionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000001"
        );
        ConfigurableProfileForm recommended =
            PushProfileCatalogContracts.recommendedPreset();
        ConfigurableProfileForm exactPublishedForm =
            new ConfigurableProfileForm(
                recommended.schemaVersion(),
                recommended.name(),
                recommended.description(),
                recommended.preset(),
                List.of(new EvaluatorSelection(
                    "TITLE_LENGTH_LIMIT",
                    evaluatorVersionId,
                    Map.of(),
                    Map.of(),
                    true
                ))
            );
        ProfileVersion base = mock(ProfileVersion.class);
        PublicationSnapshot snapshot = mock(PublicationSnapshot.class);
        when(base.profileId()).thenReturn(profileId);
        when(base.version()).thenReturn(1);
        when(snapshot.form()).thenReturn(exactPublishedForm);
        when(snapshot.snapshotFingerprint()).thenReturn("a".repeat(64));
        when(lifecycle.findVersion(PROJECT_ID, familyId, 1))
            .thenReturn(Mono.just(base));
        when(lifecycle.findSnapshot(PROJECT_ID, profileId))
            .thenReturn(Mono.just(snapshot));
        when(drafts.createVersionDraft(any())).thenAnswer(invocation -> {
            CreateVersionDraftCommand command = invocation.getArgument(0);
            return Mono.just(new ProfileDraft(
                command.draftId(),
                command.projectId(),
                command.profileFamilyId(),
                null,
                null,
                DraftStatus.DRAFT,
                1,
                command.form(),
                ValidationState.DIRTY,
                List.of(),
                null,
                command.actorId(),
                command.occurredAt(),
                command.actorId(),
                command.occurredAt()
            ));
        });

        ProfileDraft result = service.createDraftFromVersion(
            PROJECT_ID,
            familyId,
            1,
            "version-draft-key-001"
        ).block();

        assertThat(result).isNotNull();
        assertThat(result.profileFamilyId()).isEqualTo(familyId);
        assertThat(result.form()).isEqualTo(exactPublishedForm);
        assertThat(result.form().evaluatorBindings())
            .extracting(EvaluatorSelection::evaluatorVersionId)
            .containsExactly(evaluatorVersionId);
        ArgumentCaptor<CreateVersionDraftCommand> command =
            ArgumentCaptor.forClass(
                CreateVersionDraftCommand.class
            );
        verify(drafts).createVersionDraft(command.capture());
        assertThat(command.getValue().baseProfileId()).isEqualTo(profileId);
        assertThat(command.getValue().baseProfileVersion()).isEqualTo(1);
        assertThat(command.getValue().profileFamilyId()).isEqualTo(familyId);
        assertThat(command.getValue().form()).isEqualTo(exactPublishedForm);
        assertThat(command.getValue().form().evaluatorBindings())
            .containsExactly(new EvaluatorSelection(
                "TITLE_LENGTH_LIMIT",
                evaluatorVersionId,
                Map.of(),
                Map.of(),
                true
            ));
        assertThat(command.getValue().requestFingerprint())
            .matches("[0-9a-f]{64}");
    }

    @Test
    void reopensAnAbandonedDraftThroughTheAuthorizedCommandPort() {
        UUID familyId = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
        );
        when(drafts.reopenAbandonedDraft(any())).thenAnswer(invocation -> {
            ReopenAbandonedDraftCommand command = invocation.getArgument(0);
            return Mono.just(new ProfileDraft(
                command.draftId(),
                command.projectId(),
                command.profileFamilyId(),
                null,
                null,
                DraftStatus.DRAFT,
                1,
                PushProfileCatalogContracts.recommendedPreset(),
                ValidationState.DIRTY,
                List.of(),
                null,
                command.actorId(),
                command.occurredAt(),
                command.actorId(),
                command.occurredAt()
            ));
        });

        ProfileDraft result = service.reopenAbandonedDraft(
            PROJECT_ID,
            familyId,
            "reopen-abandoned-key"
        ).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(DraftStatus.DRAFT);
        assertThat(result.profileFamilyId()).isEqualTo(familyId);
        ArgumentCaptor<ReopenAbandonedDraftCommand> command =
            ArgumentCaptor.forClass(ReopenAbandonedDraftCommand.class);
        verify(drafts).reopenAbandonedDraft(command.capture());
        assertThat(command.getValue().projectId()).isEqualTo(PROJECT_ID);
        assertThat(command.getValue().profileFamilyId()).isEqualTo(familyId);
        assertThat(command.getValue().idempotencyKeyHash())
            .matches("[0-9a-f]{64}")
            .doesNotContain("reopen-abandoned-key");
        assertThat(command.getValue().requestFingerprint())
            .matches("[0-9a-f]{64}");
        verify(authorizer).requireProjectAccess(PROJECT_ID);
        verify(permissions).require(PROFILE_EDIT);
    }

    @Test
    void createsOnlyRecommendedPresetAndStoresHashedIdempotencyKey() {
        when(drafts.createDraft(any())).thenAnswer(invocation -> {
            CreateDraftCommand command = invocation.getArgument(0);
            return Mono.just(new ProfileDraft(
                command.draftId(),
                command.projectId(),
                command.profileFamilyId(),
                null,
                null,
                DraftStatus.DRAFT,
                1,
                command.form(),
                ValidationState.DIRTY,
                List.of(),
                null,
                command.actorId(),
                command.occurredAt(),
                command.actorId(),
                command.occurredAt()
            ));
        });

        var result = service.createRecommendedDraft(
            PROJECT_ID,
            ConfigurablePresetCode.RECOMMENDED,
            "safe-key-001"
        ).block();
        var secondResult = service.createRecommendedDraft(
            PROJECT_ID,
            ConfigurablePresetCode.RECOMMENDED,
            "safe-key-002"
        ).block();

        assertThat(result).isNotNull();
        assertThat(secondResult).isNotNull();
        ArgumentCaptor<CreateDraftCommand> command =
            ArgumentCaptor.forClass(CreateDraftCommand.class);
        verify(drafts, times(2)).createDraft(command.capture());
        List<CreateDraftCommand> createdCommands = command.getAllValues();
        assertThat(createdCommands)
            .extracting(CreateDraftCommand::projectId)
            .containsOnly(PROJECT_ID);
        assertThat(createdCommands)
            .extracting(value -> value.form().preset())
            .containsOnly(ConfigurablePresetCode.RECOMMENDED);
        assertThat(createdCommands)
            .extracting(value -> value.form().name())
            .doesNotHaveDuplicates();
        assertThat(createdCommands).allSatisfy(value -> {
            assertThat(value.form().name())
                .startsWith(PushProfileCatalogContracts
                    .recommendedPreset().name() + " · ");
            assertThat(value.form().name())
                .endsWith(value.profileFamilyId().toString());
            assertThat(value.idempotencyKeyHash())
                .matches("[0-9a-f]{64}");
        });
        assertThat(createdCommands.get(0).idempotencyKeyHash())
            .doesNotContain("safe-key-001");
        assertThat(createdCommands.get(1).idempotencyKeyHash())
            .doesNotContain("safe-key-002");
        verify(authorizer, times(2)).requireProjectAccess(PROJECT_ID);
        verify(permissions, times(2)).require(PROFILE_EDIT);

        assertThatThrownBy(() -> service.createRecommendedDraft(
            PROJECT_ID,
            ConfigurablePresetCode.PROMO,
            "safe-key-002"
        )).isInstanceOf(PushQualityFailure.class)
            .hasMessage("PROFILE_PRESET_NOT_IMPLEMENTED");
    }

    @Test
    void validationUsesIfMatchAndPersistsCanonicalFingerprint() {
        ProfileDraft current = draft(1, ValidationState.DIRTY, null);
        when(drafts.findDraft(PROJECT_ID, current.id()))
            .thenReturn(Mono.just(current));
        when(drafts.validateDraft(any())).thenAnswer(invocation -> {
            ValidateDraftCommand command = invocation.getArgument(0);
            return Mono.just(new ProfileDraft(
                current.id(),
                PROJECT_ID,
                current.profileFamilyId(),
                current.baseProfileId(),
                current.baseProfileVersion(),
                DraftStatus.DRAFT,
                2,
                current.form(),
                command.validationState(),
                command.issues(),
                command.configFingerprint(),
                current.createdBy(),
                current.createdAt(),
                command.actorId(),
                command.occurredAt()
            ));
        });

        var validated = service.validateDraft(
            PROJECT_ID,
            current.id(),
            "\"push-profile-draft-v1-1\"",
            "validate-key-001"
        ).block();

        assertThat(validated).isNotNull();
        assertThat(validated.validationState())
            .isEqualTo(ValidationState.VALID);
        assertThat(validated.configFingerprint()).matches("[0-9a-f]{64}");
        ArgumentCaptor<ValidateDraftCommand> command =
            ArgumentCaptor.forClass(ValidateDraftCommand.class);
        verify(drafts).validateDraft(command.capture());
        assertThat(command.getValue().expectedRevision()).isEqualTo(1);
        assertThat(command.getValue().idempotencyKeyHash())
            .matches("[0-9a-f]{64}");
        assertThat(command.getValue().requestFingerprint())
            .matches("[0-9a-f]{64}");
    }

    @Test
    void validationRejectsAnUnavailableExactEvaluatorVersion() {
        ProfileDraft current = draft(1, ValidationState.DIRTY, null);
        when(drafts.findDraft(PROJECT_ID, current.id()))
            .thenReturn(Mono.just(current));
        when(evaluatorVersions.resolve(PROJECT_ID, current,
            "profile-validation"))
            .thenReturn(Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.CONFLICT,
                "PUSH_EVALUATOR_VERSION_BINDING_UNAVAILABLE"
            )));
        when(drafts.validateDraft(any())).thenAnswer(invocation -> {
            ValidateDraftCommand command = invocation.getArgument(0);
            return Mono.just(new ProfileDraft(
                current.id(),
                PROJECT_ID,
                current.profileFamilyId(),
                current.baseProfileId(),
                current.baseProfileVersion(),
                DraftStatus.DRAFT,
                2,
                current.form(),
                command.validationState(),
                command.issues(),
                command.configFingerprint(),
                current.createdBy(),
                current.createdAt(),
                command.actorId(),
                command.occurredAt()
            ));
        });

        ProfileDraft validated = service.validateDraft(
            PROJECT_ID,
            current.id(),
            "\"push-profile-draft-v1-1\"",
            "validate-key-unavailable"
        ).block();

        assertThat(validated).isNotNull();
        assertThat(validated.validationState())
            .isEqualTo(ValidationState.INVALID);
        assertThat(validated.configFingerprint()).isNull();
        assertThat(validated.validationIssues())
            .extracting(issue -> issue.code())
            .containsExactly(
                "PUSH_EVALUATOR_VERSION_BINDING_UNAVAILABLE"
            );
    }

    @Test
    void validationStopsBeforeVersionResolutionWhenNoEvaluatorIsSelected() {
        ProfileDraft current = draft(
            1,
            ValidationState.DIRTY,
            null,
            PushProfileCatalogContracts.recommendedPreset()
        );
        when(drafts.findDraft(PROJECT_ID, current.id()))
            .thenReturn(Mono.just(current));
        when(drafts.validateDraft(any())).thenAnswer(invocation -> {
            ValidateDraftCommand command = invocation.getArgument(0);
            return Mono.just(new ProfileDraft(
                current.id(),
                PROJECT_ID,
                current.profileFamilyId(),
                current.baseProfileId(),
                current.baseProfileVersion(),
                DraftStatus.DRAFT,
                2,
                current.form(),
                command.validationState(),
                command.issues(),
                command.configFingerprint(),
                current.createdBy(),
                current.createdAt(),
                command.actorId(),
                command.occurredAt()
            ));
        });

        ProfileDraft validated = service.validateDraft(
            PROJECT_ID,
            current.id(),
            "\"push-profile-draft-v1-1\"",
            "validate-key-empty"
        ).block();

        assertThat(validated).isNotNull();
        assertThat(validated.validationState())
            .isEqualTo(ValidationState.INVALID);
        assertThat(validated.validationIssues())
            .extracting(issue -> issue.code())
            .containsExactly("PROFILE_EVALUATORS_REQUIRED");
        verify(evaluatorVersions, never()).resolve(any(), any(), any());
    }

    @Test
    void rejectsMissingOrV1IfMatchBeforeRepositoryMutation() {
        UUID draftId = UUID.randomUUID();

        assertThatThrownBy(() -> service.updateDraft(
            PROJECT_ID,
            draftId,
            null,
            PushProfileCatalogContracts.recommendedPreset()
        )).isInstanceOfSatisfying(
            PushQualityFailure.class,
            failure -> assertThat(failure.kind()).isEqualTo(
                PushQualityFailure.FailureKind
                    .PRECONDITION_REQUIRED
            )
        );
        assertThatThrownBy(() -> service.updateDraft(
            PROJECT_ID,
            draftId,
            "\"push-profile-draft-1\"",
            PushProfileCatalogContracts.recommendedPreset()
        )).isInstanceOfSatisfying(
            PushQualityFailure.class,
            failure -> assertThat(failure.kind()).isEqualTo(
                PushQualityFailure.FailureKind
                    .PRECONDITION_FAILED
            )
        );
    }

    private static ProfileDraft draft(
        long revision,
        ValidationState state,
        String fingerprint
    ) {
        return draft(
            revision,
            state,
            fingerprint,
            selectedPreset()
        );
    }

    private static ConfigurableProfileForm selectedPreset() {
        ConfigurableProfileForm source = PushProfileCatalogContracts
            .recommendedPreset();
        return new ConfigurableProfileForm(
            source.schemaVersion(), source.name(), source.description(),
            source.preset(),
            List.of(
                new EvaluatorSelection(
                    "LANGUAGE_RELATION_EVALUATE",
                    UUID.fromString(
                        "40000000-0000-0000-0000-000000000001"
                    ),
                    Map.of(),
                    Map.of(),
                    true
                )
            )
        );
    }

    private static ProfileDraft draft(
        long revision,
        ValidationState state,
        String fingerprint,
        ConfigurableProfileForm form
    ) {
        return new ProfileDraft(
            UUID.fromString("20000000-0000-0000-0000-000000000001"),
            PROJECT_ID,
            UUID.fromString("30000000-0000-0000-0000-000000000001"),
            null,
            null,
            DraftStatus.DRAFT,
            revision,
            form,
            state,
            List.of(),
            fingerprint,
            "user-id",
            NOW.minusSeconds(60),
            "user-id",
            NOW
        );
    }

    private static com.svedentsov.qa.pushquality.application.port.identity.PushActor identity() {
        return new com.svedentsov.qa.pushquality.application.port.identity.PushActor("user-id", java.util.Optional.ofNullable("user@example.test"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED);
    }
}
