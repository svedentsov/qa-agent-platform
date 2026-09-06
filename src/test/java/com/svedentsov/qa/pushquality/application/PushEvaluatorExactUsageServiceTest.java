package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorUsagePort.UsageDocument;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts.UsageBindingMode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts.UsageKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts.UsageResolutionSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.RuleMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurablePresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.StrictnessCode;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.EvaluatorVersionBinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ResolvedEvaluator;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class PushEvaluatorExactUsageServiceTest {
    private static final String CODE = "CLARITY_CHECK";
    private static final UUID PROJECT_A = UUID.randomUUID();
    private static final UUID PROJECT_B = UUID.randomUUID();
    private static final UUID VERSION_A = UUID.randomUUID();
    private static final UUID VERSION_B = UUID.randomUUID();
    private final PushProjectScopeAuthorizer authorizer = mock(PushProjectScopeAuthorizer.class);
    private final PushPermissionPort permissions = mock(PushPermissionPort.class);
    private final PushEvaluatorUsagePort usages = mock(PushEvaluatorUsagePort.class);
    private final PushGlobalEvaluatorPort evaluators = mock(PushGlobalEvaluatorPort.class);
    private PushEvaluatorCatalogService service;

    @BeforeEach
    void setUp() {
        when(authorizer.requireProjectAccess(any())).thenReturn(Mono.just(mock(PushActor.class)));
        when(permissions.require(PUSH_QUALITY_PROFILE_READ)).thenReturn(Mono.empty());
        StoredGlobalEvaluatorDefinition definition = mock(StoredGlobalEvaluatorDefinition.class);
        when(definition.evaluatorCode()).thenReturn(CODE);
        when(definition.definitionRevision()).thenReturn(7L);
        when(evaluators.findDefinition(CODE)).thenReturn(Mono.just(definition));
        when(evaluators.findHistory(CODE)).thenReturn(Flux.empty());
        service = new PushEvaluatorCatalogService(authorizer, permissions, usages, evaluators);
    }

    @Test
    void publishedAndHistoricalBindingsStayPinnedAfterGlobalVersionChangesAndStayProjectScoped() {
        UsageDocument publishedA = document(UsageKind.PUBLISHED, VERSION_A, List.of(resolved(VERSION_A, 3)));
        UsageDocument historicalA = document(UsageKind.HISTORICAL, VERSION_A, List.of(resolved(VERSION_A, 3)));
        UsageDocument publishedB = document(UsageKind.PUBLISHED, VERSION_B, List.of(resolved(VERSION_B, 9)));
        when(usages.load(PROJECT_A)).thenReturn(Flux.just(publishedA, historicalA));
        when(usages.load(PROJECT_B)).thenReturn(Flux.just(publishedB));

        var a = service.evaluatorUsage(PROJECT_A, CODE).block();
        var b = service.evaluatorUsage(PROJECT_B, CODE).block();

        assertThat(a.summary().available()).isTrue();
        assertThat(a.summary().publishedProfileCount()).isEqualTo(1);
        assertThat(a.summary().historicalPublishedProfileCount()).isEqualTo(1);
        assertThat(a.summary().defaultProfileCount()).isEqualTo(1);
        assertThat(a.rows()).hasSize(2).allSatisfy(row -> {
            assertThat(row.version()).isEqualTo(41); // profile ordinal, not evaluator version
            assertThat(row.evaluatorVersion()).isEqualTo(3);
            assertThat(row.evaluatorVersionId()).isEqualTo(VERSION_A);
            assertThat(row.declaredEvaluatorVersionId()).isEqualTo(VERSION_A);
            assertThat(row.bindingMode()).isEqualTo(UsageBindingMode.PINNED);
            assertThat(row.resolutionSource()).isEqualTo(UsageResolutionSource.PUBLICATION_SNAPSHOT);
            assertThat(row.profileFingerprint()).isEqualTo("f".repeat(64));
            assertThat(row.definitionDigest()).isEqualTo("d".repeat(64));
            assertThat(row.href()).endsWith("?projectId=" + PROJECT_A + "&version=41");
        });
        assertThat(b.rows()).singleElement().satisfies(row -> {
            assertThat(row.evaluatorVersionId()).isEqualTo(VERSION_B);
            assertThat(row.evaluatorVersion()).isEqualTo(9);
            assertThat(row.href()).endsWith("?projectId=" + PROJECT_B + "&version=41");
        });
        verify(evaluators, never()).findVersion(anyString(), any());
        verify(evaluators, never()).findProduction(anyString());
        verify(permissions, never()).requireAdminControlPlane(anyString());
    }

    @Test
    void standalonePublicationBOverridesStoredFormAWithoutReResolvingEitherVersion() {
        UsageDocument legacy = document(UsageKind.PUBLISHED, VERSION_A, List.of(resolved(VERSION_A, 3)));
        var exact = new EvaluatorBinding(CODE, "CONTENT_QUALITY",
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE, VERSION_B, 9, "b".repeat(64),
            (String) null, null, RuntimeConfiguration.DEFAULT_DETERMINISTIC);
        UsageDocument standalone = new UsageDocument(legacy.kind(), legacy.profileFamilyId(), legacy.profileId(),
            null, legacy.version(), legacy.profileName(), legacy.defaultProfile(), legacy.form(), null,
            "f".repeat(64), legacy.resolvedEvaluators(), List.of(exact));
        when(usages.load(PROJECT_A)).thenReturn(Flux.just(standalone));

        var result = service.evaluatorUsage(PROJECT_A, CODE).block();

        assertThat(result.summary().publishedProfileCount()).isEqualTo(1);
        assertThat(result.rows()).singleElement().satisfies(row -> {
            assertThat(row.evaluatorVersionId()).isEqualTo(VERSION_B);
            assertThat(row.declaredEvaluatorVersionId()).isEqualTo(VERSION_B);
            assertThat(row.evaluatorVersion()).isEqualTo(9);
            assertThat(row.definitionDigest()).isEqualTo("b".repeat(64));
            assertThat(row.resolutionSource()).isEqualTo(UsageResolutionSource.EVALUATOR_PUBLICATION);
        });
        verify(evaluators, never()).findVersion(anyString(), any());
        verify(evaluators, never()).findProduction(anyString());
    }

    @Test
    void draftsResolveExactVersionOnceAndRetainRevisionWithoutCallingProduction() {
        when(usages.load(PROJECT_A)).thenReturn(Flux.just(
            document(UsageKind.ACTIVE_DRAFT, VERSION_A, List.of()),
            document(UsageKind.ACTIVE_DRAFT, VERSION_A, List.of())
        ));
        doReturn(Mono.just(version(CODE, VERSION_A, 3))).when(evaluators).findVersion(CODE, VERSION_A);

        var result = service.evaluatorUsage(PROJECT_A, CODE).block();

        assertThat(result.summary().activeDraftCount()).isEqualTo(2);
        assertThat(result.rows()).hasSize(2).allSatisfy(row -> {
            assertThat(row.version()).isNull();
            assertThat(row.evaluatorVersion()).isEqualTo(3);
            assertThat(row.evaluatorVersionId()).isEqualTo(VERSION_A);
            assertThat(row.draftRevision()).isEqualTo(12L);
            assertThat(row.resolutionSource()).isEqualTo(UsageResolutionSource.DRAFT_EXACT_VERSION);
            assertThat(row.resolutionReasonCode()).isEqualTo("AVAILABLE");
            assertThat(row.definitionDigest()).matches("[0-9a-f]{64}");
            assertThat(row.href()).contains("/profiles/" + row.profileFamilyId())
                .endsWith("?projectId=" + PROJECT_A + "&draftId=" + row.draftId());
        });
        verify(evaluators, times(1)).findVersion(CODE, VERSION_A);
        verify(evaluators, never()).findProduction(anyString());
    }

    @Test
    void missingDraftVersionIsUnresolvedNotCurrentOrZeroUsage() {
        when(usages.load(PROJECT_A)).thenReturn(Flux.just(document(UsageKind.ACTIVE_DRAFT, VERSION_A, List.of())));
        when(evaluators.findVersion(CODE, VERSION_A)).thenReturn(Mono.empty());

        var result = service.evaluatorUsage(PROJECT_A, CODE).block();

        assertThat(result.summary().available()).isTrue();
        assertThat(result.summary().activeDraftCount()).isEqualTo(1);
        assertThat(result.rows()).singleElement().satisfies(row -> {
            assertThat(row.declaredEvaluatorVersionId()).isEqualTo(VERSION_A);
            assertThat(row.evaluatorVersionId()).isNull();
            assertThat(row.evaluatorVersion()).isNull();
            assertThat(row.definitionDigest()).isNull();
            assertThat(row.bindingMode()).isEqualTo(UsageBindingMode.UNRESOLVED);
            assertThat(row.resolutionReasonCode()).isEqualTo("EVALUATOR_VERSION_NOT_FOUND");
        });
        verify(evaluators, never()).findProduction(anyString());
    }

    @Test
    void foreignDraftVersionReturnedByPortIsNeverAttributed() {
        when(usages.load(PROJECT_A)).thenReturn(Flux.just(document(UsageKind.ACTIVE_DRAFT, VERSION_A, List.of())));
        doReturn(Mono.just(version("FOREIGN_CHECK", VERSION_A, 3))).when(evaluators).findVersion(CODE, VERSION_A);
        var result = service.evaluatorUsage(PROJECT_A, CODE).block();
        assertThat(result.rows()).singleElement().satisfies(row -> {
            assertThat(row.evaluatorVersionId()).isNull();
            assertThat(row.resolutionReasonCode()).isEqualTo("EVALUATOR_VERSION_BINDING_MISMATCH");
        });
    }

    @Test
    void publicationMismatchAndMissingLineageNeverFallBackToCurrentLibrary() {
        when(usages.load(PROJECT_A)).thenReturn(Flux.just(
            document(UsageKind.PUBLISHED, VERSION_A, List.of(resolved(VERSION_B, 9))),
            document(UsageKind.HISTORICAL, VERSION_A, List.of()),
            document(UsageKind.PUBLISHED, VERSION_A, List.of(resolved(VERSION_A, 3), resolved(VERSION_A, 3)))
        ));
        var result = service.evaluatorUsage(PROJECT_A, CODE).block();
        assertThat(result.rows()).extracting(row -> row.resolutionReasonCode()).containsExactly(
            "PUBLICATION_BINDING_MISMATCH", "PUBLICATION_BINDING_MISSING", "PUBLICATION_BINDING_AMBIGUOUS"
        );
        assertThat(result.rows()).allSatisfy(row -> {
            assertThat(row.evaluatorVersionId()).isNull();
            assertThat(row.resolutionSource()).isEqualTo(UsageResolutionSource.UNAVAILABLE);
        });
        verify(evaluators, never()).findVersion(anyString(), any());
    }

    @Test
    void lookupFailureIsExplicitAndDoesNotHideOtherPublishedUsage() {
        when(usages.load(PROJECT_A)).thenReturn(Flux.just(
            document(UsageKind.ACTIVE_DRAFT, VERSION_A, List.of()),
            document(UsageKind.PUBLISHED, VERSION_B, List.of(resolved(VERSION_B, 9)))
        ));
        when(evaluators.findVersion(CODE, VERSION_A)).thenReturn(Mono.error(new IllegalStateException("offline")));
        var result = service.evaluatorUsage(PROJECT_A, CODE).block();
        assertThat(result.summary().available()).isTrue();
        assertThat(result.rows().getFirst().resolutionReasonCode()).isEqualTo("EVALUATOR_VERSION_UNAVAILABLE");
        assertThat(result.rows().getLast().evaluatorVersionId()).isEqualTo(VERSION_B);
    }

    @Test
    void sourceOverflowNeverReturnsPartialCountsOrRows() {
        when(usages.load(PROJECT_A)).thenReturn(Flux.fromIterable(Collections.nCopies(
            PushEvaluatorUsagePort.MAX_DOCUMENTS + 1,
            document(UsageKind.PUBLISHED, VERSION_A, List.of(resolved(VERSION_A, 3)))
        )));
        var result = service.evaluatorUsage(PROJECT_A, CODE).block();
        assertThat(result.summary().available()).isFalse();
        assertThat(result.summary().reasonCode()).isEqualTo("USAGE_PROJECTION_LIMIT_EXCEEDED");
        assertThat(result.summary().publishedProfileCount()).isZero();
        assertThat(result.rows()).isEmpty();
    }

    @Test
    void repositoryOverflowAndOutageStayDistinct() {
        when(usages.load(PROJECT_A)).thenReturn(Flux.error(new PushEvaluatorUsagePort.ProjectionLimitExceeded()));
        assertThat(service.evaluatorUsage(PROJECT_A, CODE).block().summary().reasonCode())
            .isEqualTo("USAGE_PROJECTION_LIMIT_EXCEEDED");
        when(usages.load(PROJECT_A)).thenReturn(Flux.error(new IllegalStateException("offline")));
        assertThat(service.evaluatorUsage(PROJECT_A, CODE).block().summary().reasonCode())
            .isEqualTo("USAGE_PROJECTION_UNAVAILABLE");
    }

    @Test
    void deniedProjectIsRejectedBeforeAnyUsageRead() {
        when(authorizer.requireProjectAccess(PROJECT_B)).thenReturn(Mono.error(new IllegalStateException("PROJECT_NOT_FOUND")));
        assertThatThrownBy(() -> service.evaluatorUsage(PROJECT_B, CODE).block()).hasMessage("PROJECT_NOT_FOUND");
        verifyNoInteractions(usages, evaluators);
    }

    private static UsageDocument document(UsageKind kind, UUID version, List<ResolvedEvaluator> resolved) {
        ConfigurableProfileForm form = new ConfigurableProfileForm(
            com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION,
            "Profile", "Description", ConfigurablePresetCode.RECOMMENDED,
            List.of(new EvaluatorSelection(CODE, version, Map.of(), Map.of(), true))
        );
        boolean draft = kind == UsageKind.ACTIVE_DRAFT;
        return new UsageDocument(kind, UUID.randomUUID(), draft ? null : UUID.randomUUID(),
            draft ? UUID.randomUUID() : null, draft ? null : 41, "Profile", kind == UsageKind.PUBLISHED,
            form, draft ? 12L : null, draft ? null : "f".repeat(64), resolved);
    }

    private static ResolvedEvaluator resolved(UUID version, int ordinal) {
        return new ResolvedEvaluator(CODE, "policy-v1", "d".repeat(64), "CONTENT_QUALITY",
            List.of(RuleMechanism.DETERMINISTIC), StrictnessCode.REVIEW,
            "result-v1", "implementation-v1", new EvaluatorVersionBinding(version, ordinal, null, null));
    }

    private static StoredGlobalEvaluatorVersion version(String code, UUID id, int ordinal) {
        StoredGlobalEvaluatorDefinition definition = mock(StoredGlobalEvaluatorDefinition.class);
        when(definition.evaluatorCode()).thenReturn(code);
        when(definition.familyCode()).thenReturn("CONTENT_QUALITY");
        when(definition.definitionRevision()).thenReturn(7L);
        StoredGlobalEvaluatorVersion result = mock(StoredGlobalEvaluatorVersion.class);
        when(result.definition()).thenReturn(definition);
        when(result.versionId()).thenReturn(id);
        when(result.version()).thenReturn(ordinal);
        when(result.promptDigest()).thenReturn("a".repeat(64));
        when(result.runtimeConfiguration()).thenReturn(mock(RuntimeConfiguration.class));
        return result;
    }
}
