package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfileBindingResolver
        .RequestedBinding;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort
        .StoredPublication;
import com.svedentsov.qa.pushquality.application.port.evaluation
        .PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_PUBLISH;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_READ;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluatorProfilePublicationServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000002"
    );
    private static final UUID PROFILE_FAMILY_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000003"
    );
    private static final UUID FIRST_VERSION_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID SECOND_VERSION_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000002"
    );
    private static final Instant NOW = Instant.parse("2026-08-07T00:00:00Z");
    private static final List<RequestedBinding> REQUESTED_BINDINGS = List.of(
            new RequestedBinding("TOV_POLITE_YOU", FIRST_VERSION_ID),
            new RequestedBinding("TOV_TITLE_LENGTH", SECOND_VERSION_ID)
    );
    private static final List<EvaluatorBinding> EXACT_BINDINGS = List.of(
            binding("TOV_POLITE_YOU", FIRST_VERSION_ID, 3, "a"),
            binding("TOV_TITLE_LENGTH", SECOND_VERSION_ID, 7, "b")
    );

    private PushProjectScopeAuthorizer authorizer;
    private PermissionDecisionService permissions;
    private PushRunRepositoryPort profiles;
    private PushProfilePublicationLifecyclePort profileLifecycle;
    private PushEvaluatorProfilePublicationPort publications;
    private PushEvaluatorProfileBindingResolver bindingResolver;
    private PushEvaluatorPromptLineageCompiler evaluatorPrompts;
    private PushEvaluatorProfilePublicationService service;

    @BeforeEach
    void setUp() {
        authorizer = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        profiles = mock(PushRunRepositoryPort.class);
        profileLifecycle = mock(PushProfilePublicationLifecyclePort.class);
        publications = mock(PushEvaluatorProfilePublicationPort.class);
        bindingResolver = mock(PushEvaluatorProfileBindingResolver.class);
        evaluatorPrompts = mock(PushEvaluatorPromptLineageCompiler.class);
        service = service(profileLifecycle);
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
                RequestIdentity.authenticated(
                        "publisher@example.test", "publisher", List.of(),
                        List.of(), List.of(PROJECT_ID.toString()), List.of()
                )
        ));
        when(permissions.require(PUSH_QUALITY_PROFILE_PUBLISH))
                .thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_PROFILE_READ))
                .thenReturn(Mono.empty());
        when(bindingResolver.resolveRequested(PROJECT_ID, REQUESTED_BINDINGS))
                .thenReturn(Mono.just(EXACT_BINDINGS));
        when(evaluatorPrompts.capture(PROJECT_ID, EXACT_BINDINGS))
                .thenReturn(Mono.just(lineage()));
        when(profileLifecycle.findVersion(PROJECT_ID, PROFILE_ID, 1))
                .thenReturn(Mono.empty());
        when(profiles.findPublishedProfile(PROJECT_ID, PROFILE_ID))
                .thenReturn(Mono.just(publishedProfile(
                        PROFILE_ID,
                        PROFILE_FAMILY_ID
                )));
    }

    @Test
    void publishesAuthorizedExactBindingsInRequestedOrderWithRuntime() {
        var stored = new StoredPublication(
                UUID.randomUUID(),
                publication(publishedProfile(PROFILE_ID, PROFILE_FAMILY_ID)),
                "publisher",
                NOW
        );
        when(publications.append(any(), eq("publisher")))
                .thenReturn(Mono.just(stored));

        StepVerifier.create(service.publishBindings(
                        PROJECT_ID,
                        PROFILE_ID,
                        1,
                        REQUESTED_BINDINGS
                ))
                .assertNext(result -> assertThat(result).isEqualTo(stored))
                .verifyComplete();

        verify(permissions).require(PUSH_QUALITY_PROFILE_PUBLISH);
        verify(bindingResolver).resolveRequested(
                PROJECT_ID,
                REQUESTED_BINDINGS
        );
        verify(publications).append(
                org.mockito.ArgumentMatchers.argThat(value ->
                        value.bindings().equals(EXACT_BINDINGS)
                                && value.bindings().get(0)
                                .evaluatorVersionId()
                                .equals(FIRST_VERSION_ID)
                                && value.bindings().get(0)
                                .evaluatorVersion() == 3
                                && value.bindings().get(1)
                                .evaluatorVersionId()
                                .equals(SECOND_VERSION_ID)
                                && value.bindings().get(1)
                                .evaluatorVersion() == 7
                                && value.executionPlanDigest().equals(
                                PushEvaluatorExecutionPlan.compileBindings(
                                        EXACT_BINDINGS
                                ).digest()
                        )
                                && value.runtimeConfiguration()
                                .profileConfigFingerprint().equals(
                                "f".repeat(64)
                        )
                                && value.runtimeConfiguration()
                                .evaluatorPromptLineage().equals(lineage())
                                && value.hasStandaloneRuntimeConfiguration()
                ),
                eq("publisher")
        );
    }

    @Test
    void resolvesPublicFamilyAndVersionToConcreteRuntimeProfile() {
        UUID concreteProfileId = UUID.fromString(
                "10000000-0000-0000-0000-000000000099"
        );
        var profileVersion = mock(com.svedentsov.qa.pushquality.domain
                .PushProfilePublicationContracts.ProfileVersion.class);
        when(profileLifecycle.findVersion(PROJECT_ID, PROFILE_ID, 1))
                .thenReturn(Mono.just(profileVersion));
        when(profileVersion.profileId()).thenReturn(concreteProfileId);
        when(profiles.findPublishedProfile(PROJECT_ID, PROFILE_ID))
                .thenReturn(Mono.empty());
        PublishedProfile concreteProfile = publishedProfile(
                concreteProfileId,
                PROFILE_ID
        );
        when(profiles.findPublishedProfile(PROJECT_ID, concreteProfileId))
                .thenReturn(Mono.just(concreteProfile));
        var stored = new StoredPublication(
                UUID.randomUUID(),
                publication(concreteProfile),
                "publisher",
                NOW
        );
        when(publications.append(any(), eq("publisher")))
                .thenReturn(Mono.just(stored));

        StepVerifier.create(service.publishBindings(
                        PROJECT_ID,
                        PROFILE_ID,
                        1,
                        REQUESTED_BINDINGS
                ))
                .expectNext(stored)
                .verifyComplete();

        verify(profileLifecycle).findVersion(PROJECT_ID, PROFILE_ID, 1);
        verify(profiles).findPublishedProfile(PROJECT_ID, concreteProfileId);
    }

    @Test
    void rejectsMissingExactBindingsBeforeAuthorization() {
        StepVerifier.create(service.publishBindings(
                        PROJECT_ID,
                        PROFILE_ID,
                        1,
                        null
                ))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(PushQualityFailure.class);
                    assertThat(error.getMessage()).isEqualTo(
                            "PROFILE_EVALUATOR_EVALUATORS_REQUIRED"
                    );
                })
                .verify();

        verify(permissions, never()).require(PUSH_QUALITY_PROFILE_PUBLISH);
    }

    @Test
    void hidesMissingPublicationBehindTypedNotFoundAfterReadAuthorization() {
        when(publications.find(PROJECT_ID, PROFILE_ID, 1))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.find(PROJECT_ID, PROFILE_ID, 1))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(PushQualityFailure.class);
                    assertThat(error.getMessage()).isEqualTo(
                            "PROFILE_EVALUATOR_PUBLICATION_NOT_FOUND"
                    );
                })
                .verify();

        verify(permissions).require(PUSH_QUALITY_PROFILE_READ);
    }

    private PushEvaluatorProfilePublicationService service(
            PushProfilePublicationLifecyclePort lifecycle
    ) {
        return new PushEvaluatorProfilePublicationService(
                authorizer,
                permissions,
                new PushEvaluatorProfilePublicationCompiler(),
                bindingResolver,
                evaluatorPrompts,
                profiles,
                lifecycle,
                publications,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    private static com.svedentsov.qa.pushquality.domain
            .PushEvaluatorProfileContracts.Publication publication(
            PublishedProfile profile
    ) {
        RuntimeConfiguration runtime = RuntimeConfiguration.from(profile)
                .withEvaluatorPromptLineage(lineage());
        return new PushEvaluatorProfilePublicationCompiler().compileBindings(
                PROJECT_ID,
                PROFILE_ID,
                1,
                EXACT_BINDINGS,
                runtime,
                NOW
        );
    }

    private static EvaluatorPromptLineage lineage() {
        return EvaluatorPromptLineage.materialized(
                EXACT_BINDINGS,
                "c".repeat(64)
        );
    }

    private static EvaluatorBinding binding(
            String code,
            UUID versionId,
            int version,
            String digestCharacter
    ) {
        String digest = digestCharacter.repeat(64);
        return new EvaluatorBinding(
                code,
                "TONE_OF_VOICE",
                CONFIGURABLE_EVALUATOR_EXECUTE,
                versionId,
                version,
                digest,
                "evaluator-version:" + versionId + ":" + version,
                digest,
                PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
        );
    }

    private static PublishedProfile publishedProfile(
            UUID profileId,
            UUID profileFamilyId
    ) {
        return new PublishedProfile(
                profileId,
                PROJECT_ID,
                profileFamilyId,
                1,
                "PUBLISHED",
                PushEvaluationProfileSchemaCatalog.CURRENT,
                "f".repeat(64),
                "ADVISORY",
                true,
                null
        );
    }
}
