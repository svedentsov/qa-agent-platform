package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionContextReader.Source;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.EvaluatorVersionBinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ProfileVersion;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.PublicationSnapshot;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ResolvedEvaluator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROFILE_READ;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PushEvaluatorExecutionContextReaderTest {
    private static final UUID PROJECT = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID PROFILE = UUID.fromString("10000000-0000-4000-8000-000000000002");
    private static final UUID FAMILY = UUID.fromString("10000000-0000-4000-8000-000000000003");
    private static final UUID EVALUATOR_VERSION = UUID.fromString("20000000-0000-4000-8000-000000000001");
    private static final UUID PUBLICATION = UUID.fromString("30000000-0000-4000-8000-000000000001");
    private static final String CODE = "TOV_POLITE_YOU";
    private static final String FINGERPRINT = "f".repeat(64);
    private static final int ORDINAL = 41;
    private static final List<EvaluatorBinding> BINDINGS = List.of(new EvaluatorBinding(
        CODE, "TONE_OF_VOICE", CONFIGURABLE_EVALUATOR_EXECUTE, EVALUATOR_VERSION,
        3, "a".repeat(64), "evaluator-version:" + EVALUATOR_VERSION + ":3",
        "a".repeat(64), PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM));

    private PushProjectScopeAuthorizer authorizer;
    private PushPermissionPort permissions;
    private PushRunRepositoryPort profiles;
    private PushProfilePublicationReadPort lifecycle;
    private PushEvaluatorProfilePublicationPort publications;
    private PushEvaluatorExecutionContextReader reader;

    @BeforeEach
    void setUp() {
        authorizer = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PushPermissionPort.class);
        profiles = mock(PushRunRepositoryPort.class);
        lifecycle = mock(PushProfilePublicationReadPort.class);
        publications = mock(PushEvaluatorProfilePublicationPort.class);
        reader = new PushEvaluatorExecutionContextReader(authorizer, permissions,
            profiles, lifecycle, publications);
        when(authorizer.requireProjectAccess(PROJECT)).thenReturn(Mono.just(
            new com.svedentsov.qa.pushquality.application.port.identity.PushActor("reader", java.util.Optional.ofNullable("reader@example.test"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED)));
        when(permissions.require(PROFILE_READ)).thenReturn(Mono.empty());
        when(profiles.findPublishedProfile(PROJECT, PROFILE))
            .thenReturn(Mono.just(profile(PROJECT, PROFILE, ORDINAL)));
        when(profiles.findPublishedProfile(PROJECT, FAMILY)).thenReturn(Mono.empty());
        when(publications.find(PROJECT, PROFILE, ORDINAL)).thenReturn(Mono.empty());
        when(publications.find(PROJECT, FAMILY, ORDINAL)).thenReturn(Mono.empty());
        when(lifecycle.findSnapshot(PROJECT, PROFILE)).thenReturn(Mono.empty());
        when(lifecycle.findVersion(PROJECT, FAMILY, ORDINAL)).thenReturn(Mono.empty());
        when(lifecycle.findVersion(PROJECT, PROFILE, ORDINAL)).thenReturn(Mono.empty());
    }

    @Test
    void readsExactStandalonePublicationWithNoSnapshotOrCurrentSelection() {
        var stored = stored(PROJECT, PROFILE, ORDINAL,
            runtime(profile(PROJECT, PROFILE, ORDINAL), true));
        when(publications.find(PROJECT, PROFILE, ORDINAL)).thenReturn(Mono.just(stored));
        var pending = reader.read(PROJECT, PROFILE, ORDINAL);
        verifyNoInteractions(profiles, lifecycle, publications);

        StepVerifier.create(pending).assertNext(context -> {
            assertThat(context.source()).isEqualTo(Source.EVALUATOR_PUBLICATION);
            assertThat(context.publication()).isSameAs(stored.publication());
            assertThat(context.publicationId()).isEqualTo(PUBLICATION);
            assertThat(context.profileId()).isEqualTo(PROFILE);
            assertThat(context.profileFamilyId()).isEqualTo(FAMILY);
            assertThat(context.profileVersion()).isEqualTo(41);
            assertThat(context.profileFingerprint()).isEqualTo(FINGERPRINT);
            assertThat(context.snapshotId()).isNull();
            assertThat(context.snapshot()).isNull();
            assertThat(context.unavailableReason()).isNull();
            context.requireExactEvaluator(CODE, EVALUATOR_VERSION);
        }).verifyComplete();
        verifyNoInteractions(lifecycle);
        verify(publications, never()).append(any(), any());
        verify(publications, never()).findById(any(), any());
        var ordered = inOrder(authorizer, permissions, profiles, publications);
        ordered.verify(authorizer).requireProjectAccess(PROJECT);
        ordered.verify(permissions).require(PROFILE_READ);
        ordered.verify(profiles).findPublishedProfile(PROJECT, PROFILE);
        ordered.verify(publications).find(PROJECT, PROFILE, ORDINAL);
    }

    @Test
    void familyRouteResolvesAnExactImmutableProfileBeforeReadingPublication() {
        var version = familyVersion(FAMILY, PROFILE, ORDINAL);
        when(lifecycle.findVersion(PROJECT, FAMILY, ORDINAL))
            .thenReturn(Mono.just(version));
        when(publications.find(PROJECT, PROFILE, ORDINAL)).thenReturn(Mono.just(
            stored(PROJECT, PROFILE, ORDINAL, runtime(profile(PROJECT, PROFILE, ORDINAL), true))));
        StepVerifier.create(reader.read(PROJECT, FAMILY, ORDINAL)).assertNext(context ->
            assertThat(context.profileId()).isEqualTo(PROFILE)).verifyComplete();
        verify(lifecycle).findVersion(PROJECT, FAMILY, ORDINAL);
        verify(profiles).findPublishedProfile(PROJECT, PROFILE);
    }

    @Test
    void acceptsHistoricFamilyCoordinatePublicationWithoutChangingItsIdentity() {
        var publication = stored(PROJECT, FAMILY, ORDINAL,
            runtime(profile(PROJECT, PROFILE, ORDINAL), true));
        when(publications.find(PROJECT, FAMILY, ORDINAL)).thenReturn(Mono.just(publication));
        StepVerifier.create(reader.read(PROJECT, PROFILE, ORDINAL)).assertNext(context -> {
            assertThat(context.profileId()).isEqualTo(PROFILE);
            assertThat(context.publication().profileId()).isEqualTo(FAMILY);
            assertThat(context.publicationId()).isEqualTo(PUBLICATION);
        }).verifyComplete();
        verify(lifecycle, never()).findSnapshot(any(), any());
    }

    @Test
    void exactProfileOrdinalMismatchDoesNotTryFamilyOrReadContent() {
        when(profiles.findPublishedProfile(PROJECT, PROFILE))
            .thenReturn(Mono.just(profile(PROJECT, PROFILE, ORDINAL + 1)));
        rejects("EVALUATOR_EXECUTION_CONTEXT_IDENTITY_MISMATCH");
        verifyNoInteractions(lifecycle, publications);
    }

    @Test
    void foreignProfileReturnedByPortFailsClosedBeforePublicationRead() {
        when(profiles.findPublishedProfile(PROJECT, PROFILE))
            .thenReturn(Mono.just(profile(UUID.randomUUID(), PROFILE, ORDINAL)));
        rejects("EVALUATOR_EXECUTION_CONTEXT_IDENTITY_MISMATCH");
        verifyNoInteractions(lifecycle, publications);
    }

    @Test
    void wrongConcreteProfileReturnedByPortFailsClosedBeforePublicationRead() {
        when(profiles.findPublishedProfile(PROJECT, PROFILE))
            .thenReturn(Mono.just(profile(PROJECT, UUID.randomUUID(), ORDINAL)));
        rejects("EVALUATOR_EXECUTION_CONTEXT_IDENTITY_MISMATCH");
        verifyNoInteractions(lifecycle, publications);
    }

    @Test
    void familyResolverMismatchFailsBeforeConcreteProfileLookup() {
        var version = familyVersion(UUID.randomUUID(), PROFILE, ORDINAL);
        when(lifecycle.findVersion(PROJECT, FAMILY, ORDINAL))
            .thenReturn(Mono.just(version));
        StepVerifier.create(reader.read(PROJECT, FAMILY, ORDINAL))
            .expectErrorMessage("EVALUATOR_EXECUTION_CONTEXT_IDENTITY_MISMATCH").verify();
        verify(profiles, never()).findPublishedProfile(PROJECT, PROFILE);
        verifyNoInteractions(publications);
    }

    @Test
    void foreignPublicationDoesNotFallBackToOtherwiseAvailableSnapshot() {
        when(publications.find(PROJECT, PROFILE, ORDINAL)).thenReturn(Mono.just(
            stored(UUID.randomUUID(), PROFILE, ORDINAL,
                runtime(profile(PROJECT, PROFILE, ORDINAL), true))));
        rejects("EVALUATOR_EXECUTION_CONTEXT_IDENTITY_MISMATCH");
        verify(lifecycle, never()).findSnapshot(any(), any());
        verify(publications, never()).find(PROJECT, FAMILY, ORDINAL);
    }

    @Test
    void publicationOrdinalAndRuntimeFingerprintMustMatchExactProfile() {
        var mismatched = new RuntimeConfiguration(
            com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.RUNTIME_CONFIGURATION_VERSION,
            FAMILY, PushEvaluationProfileSchemaCatalog.CURRENT, "e".repeat(64),
            "ADVISORY", null, EvaluatorPromptLineage.materialized(BINDINGS, "c".repeat(64)));
        when(publications.find(PROJECT, PROFILE, ORDINAL)).thenReturn(Mono.just(
            stored(PROJECT, PROFILE, ORDINAL, mismatched)));
        rejects("EVALUATOR_EXECUTION_CONTEXT_IDENTITY_MISMATCH");
        when(publications.find(PROJECT, PROFILE, ORDINAL)).thenReturn(Mono.just(
            stored(PROJECT, PROFILE, ORDINAL + 1, runtime(profile(PROJECT, PROFILE, ORDINAL), true))));
        rejects("EVALUATOR_EXECUTION_CONTEXT_IDENTITY_MISMATCH");
        verify(lifecycle, never()).findSnapshot(any(), any());
    }

    @Test
    void incompleteStandaloneLineageIsExplicitAndNeverRebuiltFromSnapshot() {
        when(publications.find(PROJECT, PROFILE, ORDINAL)).thenReturn(Mono.just(
            stored(PROJECT, PROFILE, ORDINAL, runtime(profile(PROJECT, PROFILE, ORDINAL), false))));
        StepVerifier.create(reader.read(PROJECT, PROFILE, ORDINAL)).assertNext(context -> {
            assertThat(context.source()).isEqualTo(Source.EVALUATOR_PUBLICATION);
            assertThat(context.unavailableReason())
                .isEqualTo("EVALUATOR_PUBLICATION_PROMPT_LINEAGE_UNAVAILABLE");
            context.requireExactEvaluator(CODE, EVALUATOR_VERSION);
        }).verifyComplete();
        verify(lifecycle, never()).findSnapshot(any(), any());
    }

    @Test
    void immutableSnapshotFallbackHasFactsButNoSyntheticExecutablePublication() {
        var snapshot = snapshot(FINGERPRINT);
        when(lifecycle.findSnapshot(PROJECT, PROFILE)).thenReturn(Mono.just(snapshot));
        StepVerifier.create(reader.read(PROJECT, PROFILE, ORDINAL)).assertNext(context -> {
            assertThat(context.source()).isEqualTo(Source.PROFILE_SNAPSHOT);
            assertThat(context.snapshot()).isSameAs(snapshot);
            assertThat(context.publication()).isNull();
            assertThat(context.publicationId()).isNull();
            assertThat(context.snapshotId()).isNull();
            assertThat(context.unavailableReason())
                .isEqualTo("PROFILE_SNAPSHOT_EXECUTION_LINEAGE_UNAVAILABLE");
            context.requireExactEvaluator(CODE, EVALUATOR_VERSION);
            assertThatThrownBy(() -> context.requireExactEvaluator(CODE, UUID.randomUUID()))
                .hasMessage("VERSION_NOT_BOUND");
        }).verifyComplete();
        verify(publications, never()).append(any(), any());
    }

    @Test
    void incompatibleSnapshotFingerprintFailsWithoutRecompilation() {
        var snapshot = snapshot("d".repeat(64));
        when(lifecycle.findSnapshot(PROJECT, PROFILE))
            .thenReturn(Mono.just(snapshot));
        rejects("EVALUATOR_EXECUTION_CONTEXT_IDENTITY_MISMATCH");
    }

    @Test
    void evaluatorCodeAndVersionMustBothBelongToSavedPublication() {
        when(publications.find(PROJECT, PROFILE, ORDINAL)).thenReturn(Mono.just(
            stored(PROJECT, PROFILE, ORDINAL, runtime(profile(PROJECT, PROFILE, ORDINAL), true))));
        StepVerifier.create(reader.read(PROJECT, PROFILE, ORDINAL)).assertNext(context -> {
            assertThatThrownBy(() -> context.requireExactEvaluator("OTHER_CODE", EVALUATOR_VERSION))
                .hasMessage("VERSION_NOT_BOUND");
            assertThatThrownBy(() -> context.requireExactEvaluator(CODE, UUID.randomUUID()))
                .hasMessage("VERSION_NOT_BOUND");
        }).verifyComplete();
    }

    @Test
    void missingPublicationIsExplicitUnavailableWithoutMutation() {
        rejects("EVALUATOR_EXECUTION_CONTEXT_PUBLICATION_UNAVAILABLE");
        verify(publications, never()).append(any(), any());
    }

    @Test
    void missingExactProfileDoesNotReadAnOrphanStandalonePublication() {
        when(profiles.findPublishedProfile(PROJECT, PROFILE)).thenReturn(Mono.empty());
        rejects("EVALUATOR_EXECUTION_CONTEXT_PROFILE_NOT_FOUND");
        verifyNoInteractions(publications);
        verify(lifecycle, never()).findSnapshot(any(), any());
    }

    @Test
    void malformedSnapshotStoreDoesNotExposeItsRawDiagnostic() {
        when(lifecycle.findSnapshot(PROJECT, PROFILE))
            .thenReturn(Mono.error(new IllegalStateException("secret storage detail")));
        rejects("EVALUATOR_EXECUTION_CONTEXT_INVALID");
    }

    @Test
    void emptyAuthorizationDoesNotFallThroughToContentRead() {
        when(authorizer.requireProjectAccess(PROJECT)).thenReturn(Mono.empty());
        rejects("EVALUATOR_EXECUTION_CONTEXT_NOT_FOUND");
        verifyNoInteractions(permissions, profiles, lifecycle, publications);
    }

    @Test
    void snapshotMembershipRequiresResolvedAndSelectedVersionAgreement() {
        var snapshot = snapshot(FINGERPRINT);
        when(snapshot.resolvedEvaluators()).thenReturn(List.of());
        when(lifecycle.findSnapshot(PROJECT, PROFILE)).thenReturn(Mono.just(snapshot));
        StepVerifier.create(reader.read(PROJECT, PROFILE, ORDINAL)).assertNext(context ->
            assertThatThrownBy(() -> context.requireExactEvaluator(CODE, EVALUATOR_VERSION))
                .hasMessage("VERSION_NOT_BOUND")).verifyComplete();
    }

    @Test
    void projectDenialPreventsAllContentAndPermissionReads() {
        when(authorizer.requireProjectAccess(PROJECT))
            .thenReturn(Mono.error(new SecurityException("denied")));
        StepVerifier.create(reader.read(PROJECT, PROFILE, ORDINAL))
            .expectError(SecurityException.class).verify();
        verifyNoInteractions(permissions, profiles, lifecycle, publications);
    }

    @Test
    void readerPermissionDenialPreventsAllContentReads() {
        when(permissions.require(PROFILE_READ))
            .thenReturn(Mono.error(new SecurityException("denied")));
        StepVerifier.create(reader.read(PROJECT, PROFILE, ORDINAL))
            .expectError(SecurityException.class).verify();
        verifyNoInteractions(profiles, lifecycle, publications);
    }

    @Test
    void invalidCoordinateDoesNotInvokeAnyDependency() {
        StepVerifier.create(reader.read(PROJECT, PROFILE, (long) Integer.MAX_VALUE + 1))
            .expectErrorMessage("EVALUATOR_EXECUTION_CONTEXT_PROFILE_INVALID").verify();
        StepVerifier.create(reader.read(PROJECT, null, 1))
            .expectErrorMessage("EVALUATOR_EXECUTION_CONTEXT_PROFILE_INVALID").verify();
        verifyNoInteractions(authorizer, permissions, profiles, lifecycle, publications);
    }

    private void rejects(String code) {
        StepVerifier.create(reader.read(PROJECT, PROFILE, ORDINAL))
            .expectErrorMessage(code).verify();
    }

    private static PublishedProfile profile(UUID project, UUID profile, int ordinal) {
        return new PublishedProfile(profile, project, FAMILY, ordinal, "PUBLISHED",
            PushEvaluationProfileSchemaCatalog.CURRENT, FINGERPRINT, "ADVISORY", false, null);
    }

    private static RuntimeConfiguration runtime(PublishedProfile profile, boolean complete) {
        RuntimeConfiguration runtime = RuntimeConfiguration.from(profile);
        return complete ? runtime.withEvaluatorPromptLineage(
            EvaluatorPromptLineage.materialized(BINDINGS, "c".repeat(64))) : runtime;
    }

    private static StoredPublication stored(UUID project, UUID coordinate,
                                            int ordinal, RuntimeConfiguration runtime) {
        Instant instant = Instant.parse("2026-09-06T12:00:00Z");
        return new StoredPublication(PUBLICATION,
            new PushEvaluatorProfilePublicationCompiler().compileBindings(project,
                coordinate, ordinal, BINDINGS, runtime, instant), "fixture", instant);
    }

    private static ProfileVersion familyVersion(UUID family, UUID profile, int ordinal) {
        ProfileVersion version = mock(ProfileVersion.class);
        when(version.profileFamilyId()).thenReturn(family);
        when(version.profileId()).thenReturn(profile);
        when(version.version()).thenReturn(ordinal);
        when(version.configFingerprint()).thenReturn(FINGERPRINT);
        return version;
    }

    private static PublicationSnapshot snapshot(String fingerprint) {
        PublicationSnapshot snapshot = mock(PublicationSnapshot.class);
        when(snapshot.snapshotFingerprint()).thenReturn(fingerprint);
        when(snapshot.profileSchemaVersion()).thenReturn(PushEvaluationProfileSchemaCatalog.CURRENT);
        ConfigurableProfileForm form = mock(ConfigurableProfileForm.class);
        EvaluatorSelection selection = mock(EvaluatorSelection.class);
        when(selection.evaluatorCode()).thenReturn(CODE);
        when(selection.evaluatorVersionId()).thenReturn(EVALUATOR_VERSION);
        when(form.enabledEvaluatorBindings()).thenReturn(List.of(selection));
        when(snapshot.form()).thenReturn(form);
        ResolvedEvaluator resolved = mock(ResolvedEvaluator.class);
        when(resolved.evaluatorCode()).thenReturn(CODE);
        when(resolved.versionBinding()).thenReturn(new EvaluatorVersionBinding(
            EVALUATOR_VERSION, 3, null, null));
        when(snapshot.resolvedEvaluators()).thenReturn(List.of(resolved));
        return snapshot;
    }
}
