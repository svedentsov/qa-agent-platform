package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
    .StoredEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
    .StoredEvaluatorPromptDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
    .StoredEvaluatorPromptVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
    .LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
    .OwnershipKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
    .RuleMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
    .ResultValueKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
    .OutcomeMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
    .SemanticTaskType;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_PROFILE_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluatorCatalogServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID CUSTOM_VERSION_ID = UUID.fromString(
        "20000000-0000-0000-0000-000000000001"
    );
    private static final Instant NOW = Instant.parse(
        "2026-08-05T08:00:00Z"
    );
    private static final String DIGEST = "a".repeat(64);

    private PushProjectScopeAuthorizer projectAuthorizer;
    private PermissionDecisionService permissions;
    private PushEvaluatorPromptVersionPort promptVersions;
    private PushEvaluatorCatalogService service;

    @BeforeEach
    void setUp() {
        projectAuthorizer = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        promptVersions = mock(PushEvaluatorPromptVersionPort.class);
        when(projectAuthorizer.requireProjectAccess(PROJECT_ID))
            .thenReturn(Mono.just(identity()));
        when(permissions.require(PUSH_QUALITY_PROFILE_READ))
            .thenReturn(Mono.empty());
        when(permissions.can(anyString())).thenReturn(Mono.just(true));

        StoredEvaluatorPromptVersion customVersion = version(
            "PROJECT_SENTIMENT_CHECK",
            CUSTOM_VERSION_ID,
            3,
            true
        );
        when(promptVersions.findCurrent(
            PROJECT_ID,
            "PROJECT_SENTIMENT_CHECK"
        )).thenReturn(Mono.just(customVersion));
        when(promptVersions.findHistory(
            PROJECT_ID,
            "PROJECT_SENTIMENT_CHECK"
        )).thenReturn(Flux.just(customVersion));
        when(promptVersions.findDefinition(
            PROJECT_ID,
            "PROJECT_SENTIMENT_CHECK"
        )).thenReturn(Mono.just(promptDefinition(
            "PROJECT_SENTIMENT_CHECK",
            CUSTOM_VERSION_ID
        )));
        when(promptVersions.findCurrent(
            PROJECT_ID,
            "SYSTEM_LENGTH_CHECK"
        )).thenReturn(Mono.empty());
        when(promptVersions.findHistory(
            PROJECT_ID,
            "SYSTEM_LENGTH_CHECK"
        )).thenReturn(Flux.empty());
        when(promptVersions.findCurrent(
            PROJECT_ID,
            "ARCHIVED_CHECK"
        )).thenReturn(Mono.empty());
        when(promptVersions.findHistory(
            PROJECT_ID,
            "ARCHIVED_CHECK"
        )).thenReturn(Flux.empty());

        PushEvaluatorDefinitionCatalogPort definitions = projectId ->
            Flux.just(
                stored(
                    "PROJECT_SENTIMENT_CHECK",
                    "CUSTOM_FAMILY",
                    OwnershipKind.PROJECT,
                    LifecycleState.ACTIVE,
                    "Проектная проверка"
                ),
                stored(
                    "SYSTEM_LENGTH_CHECK",
                    "LENGTH",
                    OwnershipKind.PACKAGED,
                    LifecycleState.ACTIVE,
                    "Проверка длины"
                ),
                stored(
                    "ARCHIVED_CHECK",
                    "ARCHIVED_FAMILY",
                    OwnershipKind.PROJECT,
                    LifecycleState.ARCHIVED,
                    "Архивная проверка"
                )
            );
        PushEvaluatorUsagePort usage = projectId -> Flux.error(
            new IllegalStateException("usage unavailable")
        );
        service = new PushEvaluatorCatalogService(
            projectAuthorizer,
            permissions,
            usage,
            definitions,
            promptVersions,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void listsProjectOwnedCodeAndNewFamilyFromStorageOnly() {
        var catalog = service.list(
            PROJECT_ID,
            PushEvaluatorCatalogQuery.defaults()
        ).block();

        assertThat(catalog).isNotNull();
        assertThat(catalog.generatedAt()).isEqualTo(NOW);
        assertThat(catalog.items())
            .extracting(item -> item.evaluatorCode())
            .containsExactly(
                "PROJECT_SENTIMENT_CHECK",
                "SYSTEM_LENGTH_CHECK"
            );
        assertThat(catalog.items())
            .filteredOn(item -> item.evaluatorCode().equals(
                "PROJECT_SENTIMENT_CHECK"
            ))
            .singleElement()
            .satisfies(item -> {
                assertThat(item.familyCode())
                    .isEqualTo("CUSTOM_FAMILY");
                assertThat(item.mechanisms())
                    .containsExactly(RuleMechanism.SEMANTIC);
                assertThat(item.versionRef().evaluatorVersionId())
                    .isEqualTo(CUSTOM_VERSION_ID);
                assertThat(item.versionRef().definitionDigest())
                    .isEqualTo(PushEvaluatorBindingDigest.calculate(
                        stored(
                            "PROJECT_SENTIMENT_CHECK",
                            "CUSTOM_FAMILY",
                            OwnershipKind.PROJECT,
                            LifecycleState.ACTIVE,
                            "digest fixture"
                        ),
                        promptDefinition(
                            "PROJECT_SENTIMENT_CHECK",
                            CUSTOM_VERSION_ID
                        ),
                        version(
                            "PROJECT_SENTIMENT_CHECK",
                            CUSTOM_VERSION_ID,
                            3,
                            true
                        ),
                        Map.of()
                    ));
                assertThat(item.resultContract().valueKind())
                    .isEqualTo(ResultValueKind.NUMERIC);
                assertThat(item.resultContract().outcomeMapping())
                    .isEqualTo(OutcomeMapping.NUMERIC_LLM_SCORE);
                assertThat(item.resultContract().scoreScale().anchors())
                    .extracting(PushEvaluatorPromptContracts.ScoreAnchor::value)
                    .containsExactly(BigDecimal.ZERO, BigDecimal.ONE);
            });
        verify(projectAuthorizer).requireProjectAccess(PROJECT_ID);
        verify(permissions).require(PUSH_QUALITY_PROFILE_READ);
    }

    @Test
    void listDoesNotDisappearWhenOptionalPermissionDecisionIsEmpty() {
        when(permissions.can(anyString())).thenReturn(Mono.empty());

        var catalog = service.list(
            PROJECT_ID,
            PushEvaluatorCatalogQuery.defaults()
        ).block();

        assertThat(catalog).isNotNull();
        assertThat(catalog.items())
            .extracting(item -> item.evaluatorCode())
            .containsExactly(
                "PROJECT_SENTIMENT_CHECK",
                "SYSTEM_LENGTH_CHECK"
            );
    }

    @Test
    void detailAndHistoryExposeTheExactStoredPromptVersion() {
        var detail = service.detail(
            PROJECT_ID,
            "PROJECT_SENTIMENT_CHECK"
        ).block();

        assertThat(detail).isNotNull();
        assertThat(detail.summary().versionRef().policyVersion())
            .isEqualTo("stored-evaluator-version-3");
        assertThat(detail.summary().versionRef().evaluatorVersionId())
            .isEqualTo(CUSTOM_VERSION_ID);
        assertThat(detail.versionHistory())
            .extracting(version -> version.evaluatorVersionId())
            .containsExactly(CUSTOM_VERSION_ID);
        assertThat(detail.securityDisclosure().rawPromptIncluded()).isFalse();

        var historical = service.historicalDetail(
            PROJECT_ID,
            "PROJECT_SENTIMENT_CHECK",
            CUSTOM_VERSION_ID.toString()
        ).block();
        assertThat(historical).isNotNull();
        assertThat(historical.summary().versionRef().evaluatorVersionId())
            .isEqualTo(CUSTOM_VERSION_ID);
    }

    @Test
    void rejectsUnknownStoredVersionWithoutCurrentOrLatestFallback() {
        assertThatThrownBy(() -> service.historicalDetail(
            PROJECT_ID,
            "PROJECT_SENTIMENT_CHECK",
            UUID.randomUUID().toString()
        ).block()).isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_EVALUATOR_VERSION_NOT_FOUND");
    }

    @Test
    void workingCatalogHasNoStaticRegistryConstructorDependency() {
        List<Class<?>> dependencies = Arrays.stream(
                PushEvaluatorCatalogService.class
                    .getDeclaredConstructors()
            )
            .flatMap(constructor -> Arrays.stream(
                constructor.getParameterTypes()
            ))
            .toList();

        assertThat(dependencies).noneMatch(type -> type.getSimpleName()
            .contains("PolicyRegistry"));
    }

    @Test
    void unknownEvaluatorIsNotInventedFromPackagedMetadata() {
        assertThatThrownBy(() -> service.detail(
            PROJECT_ID,
            "TOV_FRIENDLY_TONE"
        ).block()).isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_EVALUATOR_NOT_FOUND");
    }

    @Test
    void lifecycleScopesReturnStoredDefinitionsWithoutStaticSeedMetadata() {
        PushEvaluatorPromptVersionPort emptyVersions = mock(
            PushEvaluatorPromptVersionPort.class
        );
        when(emptyVersions.findCurrent(any(UUID.class), anyString()))
            .thenReturn(Mono.empty());
        List<StoredEvaluatorDefinition> seededDefinitions = IntStream
            .range(0, 51)
            .mapToObj(index -> stored(
                "QUALITY_SEED_" + String.format("%02d", index + 1),
                "CUSTOM_FAMILY",
                OwnershipKind.PACKAGED,
                index < 45
                    ? LifecycleState.ACTIVE
                    : LifecycleState.DRAFT,
                "Stored evaluator " + (index + 1)
            ))
            .toList();
        PushEvaluatorCatalogService seededService =
            new PushEvaluatorCatalogService(
                projectAuthorizer,
                permissions,
                projectId -> Flux.error(new IllegalStateException(
                    "usage unavailable"
                )),
                projectId -> Flux.fromIterable(seededDefinitions),
                emptyVersions,
                Clock.fixed(NOW, ZoneOffset.UTC)
            );

        var active = seededService.list(
            PROJECT_ID,
            query(PushEvaluatorCatalogQuery.LifecycleScope.ACTIVE)
        ).block();
        var current = seededService.list(
            PROJECT_ID,
            query(PushEvaluatorCatalogQuery.LifecycleScope.CURRENT)
        ).block();
        var draft = seededService.list(
            PROJECT_ID,
            query(PushEvaluatorCatalogQuery.LifecycleScope.DRAFT)
        ).block();

        assertThat(active).isNotNull();
        assertThat(active.items()).hasSize(45)
            .allMatch(item -> item.lifecycleState()
                == LifecycleState.ACTIVE);
        assertThat(current).isNotNull();
        assertThat(current.items()).hasSize(51);
        assertThat(draft).isNotNull();
        assertThat(draft.items()).hasSize(6)
            .allMatch(item -> item.lifecycleState()
                == LifecycleState.DRAFT);
    }

    private static PushEvaluatorCatalogQuery query(
        PushEvaluatorCatalogQuery.LifecycleScope lifecycle
    ) {
        return new PushEvaluatorCatalogQuery(
            null,
            null,
            null,
            null,
            null,
            null,
            lifecycle,
            PushEvaluatorCatalogQuery.Sort.POLICY_ORDER,
            100,
            0
        );
    }

    private static StoredEvaluatorPromptVersion version(
        String code,
        UUID versionId,
        int version,
        boolean current
    ) {
        StoredEvaluatorPromptVersion value = mock(
            StoredEvaluatorPromptVersion.class
        );
        when(value.projectId()).thenReturn(PROJECT_ID);
        when(value.evaluatorCode()).thenReturn(code);
        when(value.evaluatorVersionId()).thenReturn(versionId);
        when(value.version()).thenReturn(version);
        when(value.promptDigest()).thenReturn(DIGEST);
        when(value.runtimeConfiguration()).thenReturn(numericRuntime());
        when(value.current()).thenReturn(current);
        return value;
    }

    private static StoredEvaluatorPromptDefinition promptDefinition(
        String code,
        UUID versionId
    ) {
        return new StoredEvaluatorPromptDefinition(
            PROJECT_ID,
            code,
            "CUSTOM_FAMILY",
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            1,
            versionId,
            versionId,
            "seed",
            NOW,
            "seed",
            NOW
        );
    }

    private static PushEvaluatorPromptContracts.RuntimeConfiguration
    numericRuntime() {
        var scale = new PushEvaluatorPromptContracts.ScoreScale(
            PushEvaluatorPromptContracts.ScoreScale.VERSION,
            PushEvaluatorPromptContracts.ScoreDirection.HIGHER_IS_BETTER,
            List.of(BigDecimal.ZERO, BigDecimal.ONE),
            List.of(
                new PushEvaluatorPromptContracts.ScoreAnchor(
                    BigDecimal.ZERO,
                    "Не соответствует",
                    "Критерий явно не выполнен."
                ),
                new PushEvaluatorPromptContracts.ScoreAnchor(
                    BigDecimal.ONE,
                    "Соответствует",
                    "Критерий выполнен полностью."
                )
            )
        );
        return new PushEvaluatorPromptContracts.RuntimeConfiguration(
            PushEvaluatorPromptContracts.RuntimeConfiguration.NUMERIC_VERSION,
            PushEvaluatorPromptContracts.ExecutionMechanism.LLM,
            PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM.inputs(),
            new PushEvaluatorPromptContracts.OutputConfiguration(
                PushEvaluatorPromptContracts.OutputConfiguration
                    .NUMERIC_SCHEMA_VERSION,
                java.util.Set.of(),
                true,
                scale
            ),
            PushEvaluatorPromptContracts.FailureAction.MARK_FAILED
        );
    }

    private static StoredEvaluatorDefinition stored(
        String code,
        String family,
        OwnershipKind ownership,
        LifecycleState state,
        String label
    ) {
        return new StoredEvaluatorDefinition(
            PROJECT_ID,
            code,
            family,
            ownership,
            state,
            state == LifecycleState.ARCHIVED
                ? LifecycleState.ACTIVE : null,
            label,
            "Описание " + label,
            1,
            false,
            false,
            "seed",
            NOW,
            "seed",
            NOW,
            state == LifecycleState.ARCHIVED ? "user-id" : null,
            state == LifecycleState.ARCHIVED ? NOW : null,
            state == LifecycleState.ARCHIVED ? "Не используется" : null
        );
    }

    private static RequestIdentity identity() {
        return RequestIdentity.authenticated(
            "user@example.test",
            "user-id",
            List.of(),
            List.of(PUSH_QUALITY_PROFILE_READ),
            List.of(PROJECT_ID.toString()),
            List.of()
        );
    }
}
