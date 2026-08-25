package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application
        .PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .ValidationState;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts
        .EvaluatorVersionBinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts
        .ProfileVersion;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts
        .PublicationSnapshot;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts
        .PublishProfileCommand;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts
        .PublishExactSuccessorCommand;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts
        .VersionCommand;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_PUBLISH;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushProfilePublicationLifecycleServiceTest {

    private static final UUID PROJECT_ID = id("project");
    private static final UUID DRAFT_ID = id("draft");
    private static final UUID FAMILY_ID = id("family");
    private static final UUID PROFILE_ID = id("profile");
    private static final UUID EVALUATOR_VERSION_ID = id("evaluator-version");
    private static final Instant NOW = Instant.parse(
            "2026-08-09T12:00:00Z"
    );
    private static final String EVALUATOR_CODE = "CUSTOM_LANGUAGE_CHECK";

    private PushProjectScopeAuthorizer authorizer;
    private PermissionDecisionService permissions;
    private PushProfileDraftPort drafts;
    private PushProfilePublicationLifecyclePort lifecycle;
    private PushProfilePublicationCompiler compiler;
    private PushEvaluatorVersionBindingResolver evaluatorVersions;
    private PushEvaluatorProfilePublicationService evaluatorPublications;
    private PushEvaluatorProfileDefaultService evaluatorDefaults;
    private PushProfilePublicationLifecycleService service;

    @Test
    void transactionalServiceRemainsProxyableAtApplicationStartup() {
        assertThat(Modifier.isFinal(
                PushProfilePublicationLifecycleService.class.getModifiers()
        )).isFalse();
    }

    @BeforeEach
    void setUp() {
        authorizer = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        drafts = mock(PushProfileDraftPort.class);
        lifecycle = mock(PushProfilePublicationLifecyclePort.class);
        compiler = mock(PushProfilePublicationCompiler.class);
        evaluatorVersions = mock(PushEvaluatorVersionBindingResolver.class);
        evaluatorPublications = mock(
                PushEvaluatorProfilePublicationService.class
        );
        evaluatorDefaults = mock(PushEvaluatorProfileDefaultService.class);
        service = new PushProfilePublicationLifecycleService(
                authorizer,
                permissions,
                drafts,
                lifecycle,
                compiler,
                evaluatorVersions,
                evaluatorPublications,
                evaluatorDefaults,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        when(authorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.just(identity()));
        when(permissions.require(PUSH_QUALITY_PROFILE_PUBLISH))
                .thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_PROFILE_READ))
                .thenReturn(Mono.empty());
    }

    @Test
    void publishesExactDraftBindingsAndThenSelectsTheSameDefaultVersion() {
        ProfileDraft draft = draft(2);
        EvaluatorVersionBinding binding = mock(
                EvaluatorVersionBinding.class
        );
        Map<String, EvaluatorVersionBinding> bindings = Map.of(
                EVALUATOR_CODE,
                binding
        );
        PublicationSnapshot snapshot = mock(PublicationSnapshot.class);
        ProfileVersion publishedVersion = version(3);
        StoredPublication evaluatorPublication = mock(
                StoredPublication.class
        );
        PushEvaluatorProfileDefaultService.DefaultSelection selection = mock(
                PushEvaluatorProfileDefaultService.DefaultSelection.class
        );

        when(drafts.findDraft(PROJECT_ID, DRAFT_ID))
                .thenReturn(Mono.just(draft));
        when(evaluatorVersions.resolve(PROJECT_ID, draft, "user-id"))
                .thenReturn(Mono.just(bindings));
        when(compiler.compile(draft, bindings)).thenReturn(snapshot);
        when(snapshot.snapshotFingerprint()).thenReturn("b".repeat(64));
        when(lifecycle.publish(any())).thenReturn(Mono.just(
                publishedVersion
        ));
        when(evaluatorPublications.publishBindings(
                PROJECT_ID,
                PROFILE_ID,
                3,
                List.of(new PushEvaluatorProfileBindingResolver
                        .RequestedBinding(
                        EVALUATOR_CODE,
                        EVALUATOR_VERSION_ID
                ))
        )).thenReturn(Mono.just(evaluatorPublication));
        when(lifecycle.makeDefault(any())).thenReturn(Mono.just(
                publishedVersion
        ));
        when(evaluatorDefaults.select(PROJECT_ID, PROFILE_ID, 3))
                .thenReturn(Mono.just(selection));

        ProfileVersion published = service.publish(
                PROJECT_ID,
                DRAFT_ID,
                "\"push-profile-draft-v1-2\"",
                "publish-profile-key-001"
        ).block();
        ProfileVersion selectedDefault = service.makeDefault(
                PROJECT_ID,
                FAMILY_ID,
                3,
                "default-profile-key-001"
        ).block();

        assertThat(published).isSameAs(publishedVersion);
        assertThat(selectedDefault).isSameAs(publishedVersion);
        InOrder publicationOrder = inOrder(
                evaluatorVersions,
                compiler,
                lifecycle,
                evaluatorPublications
        );
        publicationOrder.verify(evaluatorVersions).resolve(
                PROJECT_ID,
                draft,
                "user-id"
        );
        publicationOrder.verify(compiler).compile(draft, bindings);
        publicationOrder.verify(lifecycle).publish(any());
        publicationOrder.verify(evaluatorPublications).publishBindings(
                PROJECT_ID,
                PROFILE_ID,
                3,
                List.of(new PushEvaluatorProfileBindingResolver
                        .RequestedBinding(
                        EVALUATOR_CODE,
                        EVALUATOR_VERSION_ID
                ))
        );
        InOrder defaultOrder = inOrder(lifecycle, evaluatorDefaults);
        defaultOrder.verify(lifecycle).makeDefault(any());
        defaultOrder.verify(evaluatorDefaults).select(
                PROJECT_ID,
                PROFILE_ID,
                3
        );

        ArgumentCaptor<PublishProfileCommand> publishCommand =
                ArgumentCaptor.forClass(PublishProfileCommand.class);
        verify(lifecycle).publish(publishCommand.capture());
        assertThat(publishCommand.getValue().expectedRevision()).isEqualTo(2);
        assertThat(publishCommand.getValue().snapshot()).isSameAs(snapshot);
        assertThat(publishCommand.getValue().idempotencyKeyHash())
                .matches("[0-9a-f]{64}")
                .doesNotContain("publish-profile-key-001");
        assertThat(publishCommand.getValue().requestFingerprint())
                .matches("[0-9a-f]{64}");
        assertThat(publishCommand.getValue().actorId()).isEqualTo("user-id");
        assertThat(publishCommand.getValue().occurredAt()).isEqualTo(NOW);

        ArgumentCaptor<VersionCommand> defaultCommand =
                ArgumentCaptor.forClass(VersionCommand.class);
        verify(lifecycle).makeDefault(defaultCommand.capture());
        assertThat(defaultCommand.getValue().profileFamilyId())
                .isEqualTo(FAMILY_ID);
        assertThat(defaultCommand.getValue().version()).isEqualTo(3);
        assertThat(defaultCommand.getValue().reasonCode()).isNull();
        assertThat(defaultCommand.getValue().actorId()).isEqualTo("user-id");
    }

    @Test
    void publishesAndSelectsAnExpectedExactSuccessorThroughOnePortCommand() {
        ProfileDraft draft = draft(2);
        EvaluatorVersionBinding binding = mock(
                EvaluatorVersionBinding.class
        );
        Map<String, EvaluatorVersionBinding> bindings = Map.of(
                EVALUATOR_CODE,
                binding
        );
        PublicationSnapshot snapshot = mock(PublicationSnapshot.class);
        ProfileVersion publishedVersion = version(32);
        StoredPublication evaluatorPublication = mock(
                StoredPublication.class
        );
        PushEvaluatorProfileDefaultService.DefaultSelection selection = mock(
                PushEvaluatorProfileDefaultService.DefaultSelection.class
        );
        UUID sourceProfileId = id("source-profile");

        when(drafts.findDraft(PROJECT_ID, DRAFT_ID))
                .thenReturn(Mono.just(draft));
        when(evaluatorVersions.resolve(PROJECT_ID, draft, "user-id"))
                .thenReturn(Mono.just(bindings));
        when(compiler.compile(draft, bindings)).thenReturn(snapshot);
        when(snapshot.snapshotFingerprint()).thenReturn("b".repeat(64));
        when(lifecycle.publishExactSuccessorAndMakeDefault(any()))
                .thenReturn(Mono.just(publishedVersion));
        when(evaluatorPublications.publishBindings(
                PROJECT_ID,
                PROFILE_ID,
                32,
                List.of(new PushEvaluatorProfileBindingResolver
                        .RequestedBinding(
                        EVALUATOR_CODE,
                        EVALUATOR_VERSION_ID
                ))
        )).thenReturn(Mono.just(evaluatorPublication));
        when(evaluatorDefaults.selectIfNeeded(PROJECT_ID, PROFILE_ID, 32))
                .thenReturn(Mono.just(selection));

        ProfileVersion result = service
                .publishExactSuccessorAndMakeDefault(
                        PROJECT_ID,
                        DRAFT_ID,
                        "\"push-profile-draft-v1-2\"",
                        "exact-successor-key-001",
                        sourceProfileId,
                        31,
                        "a".repeat(64),
                        true,
                        32,
                        1,
                        "c".repeat(64),
                        List.of(new PushProfilePublicationLifecycleService
                                .ExpectedEvaluatorHeadInput(
                                EVALUATOR_CODE,
                                EVALUATOR_VERSION_ID,
                                "stored-evaluator-version-2"
                        ))
                ).block();

        assertThat(result).isSameAs(publishedVersion);
        ArgumentCaptor<PublishExactSuccessorCommand> command =
                ArgumentCaptor.forClass(
                        PublishExactSuccessorCommand.class
                );
        verify(lifecycle).publishExactSuccessorAndMakeDefault(
                command.capture()
        );
        assertThat(command.getValue().expectedSourceProfileId())
                .isEqualTo(sourceProfileId);
        assertThat(command.getValue().expectedSourceVersion()).isEqualTo(31);
        assertThat(command.getValue().expectedSourceDefault()).isTrue();
        assertThat(command.getValue().expectedTargetVersion()).isEqualTo(32);
        assertThat(command.getValue().expectedActiveEvaluatorCount())
                .isEqualTo(1);
        assertThat(command.getValue().expectedActiveEvaluatorHeads())
                .singleElement()
                .satisfies(head -> {
                    assertThat(head.evaluatorCode())
                            .isEqualTo(EVALUATOR_CODE);
                    assertThat(head.evaluatorVersionId())
                            .isEqualTo(EVALUATOR_VERSION_ID);
                    assertThat(head.policyVersion())
                            .isEqualTo("stored-evaluator-version-2");
                });
        assertThat(command.getValue().idempotencyKeyHash())
                .matches("[0-9a-f]{64}")
                .doesNotContain("exact-successor-key-001");
        String expectedHeadsFingerprint = PushProfilePublicationCompiler
                .fingerprint(
                        EVALUATOR_CODE,
                        EVALUATOR_VERSION_ID.toString(),
                        "stored-evaluator-version-2"
                );
        assertThat(command.getValue().requestFingerprint()).isEqualTo(
                PushProfilePublicationCompiler.fingerprint(
                        "PUBLISH_EXACT_SUCCESSOR_AND_DEFAULT",
                        PROJECT_ID.toString(),
                        DRAFT_ID.toString(),
                        "2",
                        sourceProfileId.toString(),
                        "31",
                        "a".repeat(64),
                        "true",
                        "32",
                        "1",
                        "c".repeat(64),
                        expectedHeadsFingerprint,
                        "b".repeat(64)
                )
        );

        InOrder order = inOrder(
                lifecycle,
                evaluatorPublications,
                evaluatorDefaults
        );
        order.verify(lifecycle)
                .publishExactSuccessorAndMakeDefault(any());
        order.verify(evaluatorPublications).publishBindings(
                PROJECT_ID,
                PROFILE_ID,
                32,
                List.of(new PushEvaluatorProfileBindingResolver
                        .RequestedBinding(
                        EVALUATOR_CODE,
                        EVALUATOR_VERSION_ID
                ))
        );
        order.verify(evaluatorDefaults).selectIfNeeded(
            PROJECT_ID,
            PROFILE_ID,
            32
        );
    }

    @Test
    void exactSuccessorRequiresTheExpectedSourceToBeCurrentDefault() {
        assertThatThrownBy(() -> service
                .publishExactSuccessorAndMakeDefault(
                        PROJECT_ID,
                        DRAFT_ID,
                        "\"push-profile-draft-v1-2\"",
                        "exact-successor-key-001",
                        id("source-profile"),
                        31,
                        "a".repeat(64),
                        false,
                        32,
                        1,
                        "c".repeat(64),
                        List.of(new PushProfilePublicationLifecycleService
                                .ExpectedEvaluatorHeadInput(
                                EVALUATOR_CODE,
                                EVALUATOR_VERSION_ID,
                                "stored-evaluator-version-2"
                        ))
                ).block())
                .isInstanceOfSatisfying(
                        PushQualityFailure.class,
                        failure -> assertThat(failure.kind()).isEqualTo(
                                PushQualityFailure.FailureKind.BAD_REQUEST
                        )
                )
                .hasMessage(
                        "PROFILE_EXACT_SUCCESSOR_DEFAULT_SOURCE_REQUIRED"
                );

        verifyNoInteractions(
                authorizer,
                permissions,
                drafts,
                lifecycle,
                compiler,
                evaluatorVersions,
                evaluatorPublications,
                evaluatorDefaults
        );
    }

    @Test
    void acceptsOnlyTheV1DraftEtagBeforeAnySideEffect() {
        assertThatThrownBy(() -> service.publish(
                PROJECT_ID,
                DRAFT_ID,
                null,
                "publish-profile-key-001"
        )).isInstanceOfSatisfying(
                PushQualityFailure.class,
                failure -> assertThat(failure.kind()).isEqualTo(
                        PushQualityFailure.FailureKind
                                .PRECONDITION_REQUIRED
                )
        );
        assertThatThrownBy(() -> service.publish(
                PROJECT_ID,
                DRAFT_ID,
                "\"push-profile-draft-2\"",
                "publish-profile-key-001"
        )).isInstanceOfSatisfying(
                PushQualityFailure.class,
                failure -> assertThat(failure.kind()).isEqualTo(
                        PushQualityFailure.FailureKind
                                .PRECONDITION_FAILED
                )
        );

        verifyNoInteractions(
                drafts,
                lifecycle,
                compiler,
                evaluatorVersions,
                evaluatorPublications,
                evaluatorDefaults
        );
    }

    @Test
    void stopsBeforeResolutionWhenTheDraftRevisionDoesNotMatch() {
        ProfileDraft draft = draft(2);
        when(drafts.findDraft(PROJECT_ID, DRAFT_ID))
                .thenReturn(Mono.just(draft));

        assertThatThrownBy(() -> service.publish(
                PROJECT_ID,
                DRAFT_ID,
                "\"push-profile-draft-v1-1\"",
                "publish-profile-key-001"
        ).block()).isInstanceOfSatisfying(
                PushQualityFailure.class,
                failure -> assertThat(failure.kind()).isEqualTo(
                        PushQualityFailure.FailureKind
                                .PRECONDITION_FAILED
                )
        ).hasMessage("PROFILE_DRAFT_VERSION_CONFLICT");

        verifyNoInteractions(
                compiler,
                evaluatorVersions,
                lifecycle,
                evaluatorPublications,
                evaluatorDefaults
        );
    }

    @Test
    void missingDraftDoesNotStartAnyPublicationStage() {
        when(drafts.findDraft(PROJECT_ID, DRAFT_ID)).thenReturn(Mono.empty());

        assertThatThrownBy(() -> service.publish(
                PROJECT_ID,
                DRAFT_ID,
                "\"push-profile-draft-v1-2\"",
                "publish-profile-key-001"
        ).block()).isInstanceOfSatisfying(
                PushQualityFailure.class,
                failure -> assertThat(failure.kind()).isEqualTo(
                        PushQualityFailure.FailureKind.NOT_FOUND
                )
        ).hasMessage("PROFILE_DRAFT_NOT_FOUND");

        verifyNoInteractions(
                compiler,
                evaluatorVersions,
                lifecycle,
                evaluatorPublications,
                evaluatorDefaults
        );
    }

    @Test
    void stopsBeforeProfilePublicationWhenExactBindingResolutionFails() {
        ProfileDraft draft = draft(2);
        when(drafts.findDraft(PROJECT_ID, DRAFT_ID))
                .thenReturn(Mono.just(draft));
        when(evaluatorVersions.resolve(PROJECT_ID, draft, "user-id"))
                .thenReturn(Mono.error(new PushQualityFailure(
                        PushQualityFailure.FailureKind.CONFLICT,
                        "PUSH_EVALUATOR_VERSION_BINDING_UNAVAILABLE"
                )));

        assertThatThrownBy(() -> service.publish(
                PROJECT_ID,
                DRAFT_ID,
                "\"push-profile-draft-v1-2\"",
                "publish-profile-key-001"
        ).block()).isInstanceOf(PushQualityFailure.class)
                .hasMessage("PUSH_EVALUATOR_VERSION_BINDING_UNAVAILABLE");

        verifyNoInteractions(
                compiler,
                lifecycle,
                evaluatorPublications,
                evaluatorDefaults
        );
    }

    @Test
    void stopsBeforeEvaluatorPublicationWhenProfilePublicationFails() {
        ProfileDraft draft = draft(2);
        Map<String, EvaluatorVersionBinding> bindings = Map.of(
                EVALUATOR_CODE,
                mock(EvaluatorVersionBinding.class)
        );
        PublicationSnapshot snapshot = mock(PublicationSnapshot.class);
        when(drafts.findDraft(PROJECT_ID, DRAFT_ID))
                .thenReturn(Mono.just(draft));
        when(evaluatorVersions.resolve(PROJECT_ID, draft, "user-id"))
                .thenReturn(Mono.just(bindings));
        when(compiler.compile(draft, bindings)).thenReturn(snapshot);
        when(snapshot.snapshotFingerprint()).thenReturn("b".repeat(64));
        when(lifecycle.publish(any())).thenReturn(Mono.error(
                new PushQualityFailure(
                        PushQualityFailure.FailureKind.CONFLICT,
                        "PROFILE_PUBLISH_CONFLICT"
                )
        ));

        assertThatThrownBy(() -> service.publish(
                PROJECT_ID,
                DRAFT_ID,
                "\"push-profile-draft-v1-2\"",
                "publish-profile-key-001"
        ).block()).isInstanceOf(PushQualityFailure.class)
                .hasMessage("PROFILE_PUBLISH_CONFLICT");

        verify(evaluatorPublications, never()).publishBindings(
                any(),
                any(),
                anyLong(),
                any()
        );
        verifyNoInteractions(evaluatorDefaults);
    }

    @Test
    void evaluatorPublicationFailurePropagatesInsideTransaction()
            throws Exception {
        ProfileDraft draft = draft(2);
        Map<String, EvaluatorVersionBinding> bindings = Map.of(
                EVALUATOR_CODE,
                mock(EvaluatorVersionBinding.class)
        );
        PublicationSnapshot snapshot = mock(PublicationSnapshot.class);
        ProfileVersion publishedVersion = version(3);
        when(drafts.findDraft(PROJECT_ID, DRAFT_ID))
                .thenReturn(Mono.just(draft));
        when(evaluatorVersions.resolve(PROJECT_ID, draft, "user-id"))
                .thenReturn(Mono.just(bindings));
        when(compiler.compile(draft, bindings)).thenReturn(snapshot);
        when(snapshot.snapshotFingerprint()).thenReturn("b".repeat(64));
        when(lifecycle.publish(any())).thenReturn(Mono.just(
                publishedVersion
        ));
        when(evaluatorPublications.publishBindings(
                any(),
                any(),
                anyLong(),
                any()
        )).thenReturn(Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.CONFLICT,
                "PROFILE_EVALUATOR_PUBLICATION_FAILED"
        )));

        assertThatThrownBy(() -> service.publish(
                PROJECT_ID,
                DRAFT_ID,
                "\"push-profile-draft-v1-2\"",
                "publish-profile-key-001"
        ).block()).isInstanceOf(PushQualityFailure.class)
                .hasMessage("PROFILE_EVALUATOR_PUBLICATION_FAILED");

        Method method = PushProfilePublicationLifecycleService.class
                .getDeclaredMethod(
                        "publish",
                        UUID.class,
                        UUID.class,
                        String.class,
                        String.class
                );
        assertThat(method.isAnnotationPresent(Transactional.class)).isTrue();
        verify(lifecycle).publish(any());
        verify(evaluatorPublications).publishBindings(
                PROJECT_ID,
                PROFILE_ID,
                3,
                List.of(new PushEvaluatorProfileBindingResolver
                        .RequestedBinding(
                        EVALUATOR_CODE,
                        EVALUATOR_VERSION_ID
                ))
        );
        verifyNoInteractions(evaluatorDefaults);
    }

    @Test
    void defaultSelectionFailurePropagatesInsideTransaction()
            throws Exception {
        ProfileVersion publishedVersion = version(3);
        when(lifecycle.makeDefault(any())).thenReturn(Mono.just(
                publishedVersion
        ));
        when(evaluatorDefaults.select(PROJECT_ID, PROFILE_ID, 3))
                .thenReturn(Mono.error(new PushQualityFailure(
                        PushQualityFailure.FailureKind.NOT_FOUND,
                        "PROFILE_EVALUATOR_PUBLICATION_NOT_FOUND"
                )));

        assertThatThrownBy(() -> service.makeDefault(
                PROJECT_ID,
                FAMILY_ID,
                3,
                "default-profile-key-001"
        ).block()).isInstanceOf(PushQualityFailure.class)
                .hasMessage("PROFILE_EVALUATOR_PUBLICATION_NOT_FOUND");

        Method method = PushProfilePublicationLifecycleService.class
                .getDeclaredMethod(
                        "makeDefault",
                        UUID.class,
                        UUID.class,
                        int.class,
                        String.class
                );
        assertThat(method.isAnnotationPresent(Transactional.class)).isTrue();
        verify(lifecycle).makeDefault(any());
        verify(evaluatorDefaults).select(PROJECT_ID, PROFILE_ID, 3);
    }

    @Test
    void authorizationFailureDoesNotLoadOrPublishTheDraft() {
        when(permissions.require(PUSH_QUALITY_PROFILE_PUBLISH))
                .thenReturn(Mono.error(new PushQualityFailure(
                        PushQualityFailure.FailureKind.UNAUTHORIZED,
                        "PROFILE_PUBLISH_FORBIDDEN"
                )));

        assertThatThrownBy(() -> service.publish(
                PROJECT_ID,
                DRAFT_ID,
                "\"push-profile-draft-v1-2\"",
                "publish-profile-key-001"
        ).block()).isInstanceOf(PushQualityFailure.class)
                .hasMessage("PROFILE_PUBLISH_FORBIDDEN");

        verifyNoInteractions(
                drafts,
                lifecycle,
                compiler,
                evaluatorVersions,
                evaluatorPublications,
                evaluatorDefaults
        );
    }

    private static ProfileDraft draft(long revision) {
        ConfigurableProfileForm source = PushProfileCatalogContracts
                .recommendedPreset();
        ConfigurableProfileForm form = new ConfigurableProfileForm(
                source.schemaVersion(),
                source.name(),
                source.description(),
                source.preset(),
                source.allowances(),
                List.of(new EvaluatorSelection(
                        EVALUATOR_CODE,
                        EVALUATOR_VERSION_ID
                ))
        );
        return new ProfileDraft(
                DRAFT_ID,
                PROJECT_ID,
                FAMILY_ID,
                DraftStatus.DRAFT,
                revision,
                form,
                ValidationState.VALID,
                List.of(),
                "a".repeat(64),
                "user-id",
                NOW.minusSeconds(60),
                "user-id",
                NOW
        );
    }

    private static ProfileVersion version(int version) {
        ProfileVersion result = mock(ProfileVersion.class);
        when(result.profileFamilyId()).thenReturn(FAMILY_ID);
        when(result.profileId()).thenReturn(PROFILE_ID);
        when(result.version()).thenReturn(version);
        return result;
    }

    private static RequestIdentity identity() {
        return RequestIdentity.authenticated(
                "user@example.test",
                "user-id",
                List.of(),
                List.of(
                        PUSH_QUALITY_PROFILE_READ,
                        PUSH_QUALITY_PROFILE_PUBLISH
                ),
                List.of(PROJECT_ID.toString()),
                List.of()
        );
    }

    private static UUID id(String value) {
        return UUID.nameUUIDFromBytes(
                value.getBytes(java.nio.charset.StandardCharsets.UTF_8)
        );
    }
}
