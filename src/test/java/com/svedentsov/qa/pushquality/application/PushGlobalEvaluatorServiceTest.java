package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.*;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushActorPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
    .MissingContextOutcome;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.*;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.*;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;

import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROMPT_EDIT;
import static com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.CONTENT_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.COMPOSED_NUMERIC_RENDERER_CONFIGURATION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.RENDERER_CONFIGURATION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.NUMERIC_CONTENT_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.NUMERIC_RENDERER_CONFIGURATION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.NUMERIC_RUBRIC_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.definitionEtag;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PushGlobalEvaluatorServiceTest {

    private static final String CODE = "QUALITY_VISIBLE_TEMPLATE";
    private static final Instant NOW =
        Instant.parse("2026-08-10T12:00:00Z");
    private static final String PROMPT_DIGEST = "a".repeat(64);

    private PushPermissionPort permissions;
    private PushActorPort actors;
    private PushGlobalEvaluatorPort templates;
    private PushEvaluatorPromptCompiler compiler;
    private PushGlobalEvaluatorService service;

    @BeforeEach
    void setUp() {
        permissions = mock(PushPermissionPort.class);
        actors = mock(PushActorPort.class);
        templates = mock(PushGlobalEvaluatorPort.class);
        compiler = mock(PushEvaluatorPromptCompiler.class);
        when(permissions.requireAdminControlPlane(anyString()))
            .thenReturn(Mono.empty());
        when(actors.requireCurrentActor()).thenReturn(Mono.just(
            new PushActor(
                "admin-id",
                Optional.of("admin"),
                PushActor.TrustLevel.AUTHENTICATED
            )
        ));
        when(compiler.lint(anyString())).thenReturn(List.of());
        when(compiler.lint(
            anyString(),
            anySet(),
            any(RuntimeConfiguration.class)
        )).thenReturn(List.of());
        when(compiler.encode(anyString())).thenAnswer(invocation ->
            ((String) invocation.getArgument(0)).getBytes(
                StandardCharsets.UTF_8
            ));
        when(compiler.digest(any(byte[].class))).thenReturn(PROMPT_DIGEST);
        service = new PushGlobalEvaluatorService(
            permissions,
            actors,
            templates,
            new PushGlobalEvaluatorRenderer(),
            compiler,
            new ObjectMapper().findAndRegisterModules(),
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void catalogExposesTheCurrentVersionExecutionMechanism() {
        UUID versionId = UUID.randomUUID();
        StoredGlobalEvaluatorDefinition definition =
            new StoredGlobalEvaluatorDefinition(
                CODE,
                "CONTENT_QUALITY",
                "Видимый шаблон",
                "Административный DB-шаблон.",
                LifecycleState.ACTIVE,
                3,
                versionId,
                versionId,
                "admin-id",
                NOW,
                "admin-id",
                NOW,
                ExecutionMechanism.DETERMINISTIC
            );
        when(templates.listDefinitions()).thenReturn(Flux.just(definition));

        var catalog = service.catalog().block();

        assertThat(catalog).isNotNull();
        assertThat(catalog.evaluators()).singleElement().satisfies(value ->
            assertThat(value.executionMechanism())
                .isEqualTo(ExecutionMechanism.DETERMINISTIC));
    }

    @Test
    void projectReaderProjectionDoesNotRelaxGlobalAdministrativeGuard() {
        when(permissions.requireAdminControlPlane(PROMPT_EDIT))
            .thenReturn(Mono.error(new AccessDeniedException("admin required")));
        var repositorySubscribed = new java.util.concurrent.atomic.AtomicBoolean();
        when(templates.findDefinition(CODE)).thenReturn(Mono.defer(() -> {
            repositorySubscribed.set(true);
            return Mono.empty();
        }));
        UUID versionId = UUID.randomUUID();
        when(templates.findVersion(CODE, versionId)).thenReturn(Mono.defer(() -> {
            repositorySubscribed.set(true);
            return Mono.empty();
        }));

        assertThatThrownBy(() -> service.detail(CODE).block())
            .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.version(CODE, versionId).block())
            .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.createDefinition(
            CODE, "CONTENT_QUALITY", "Draft", "Draft definition",
            LifecycleState.DRAFT, "reader-cannot-write"
        ).block()).isInstanceOf(AccessDeniedException.class);
        assertThat(repositorySubscribed).isFalse();
        verify(templates, never()).createDefinition(any());
    }

    @Test
    void previewRendersOnlyTheExplicitStructuredBusinessContent() {
        GlobalEvaluatorContent content = content();
        var preview = service.preview(CODE, content).block();

        assertThat(preview).isNotNull();
        assertThat(preview.compiledPrompt())
            .contains(
                CODE,
                content.objective(),
                content.violationCriteria().getFirst(),
                content.compliantCriteria().getFirst(),
                "NO_CONTEXT_REQUIRED"
            )
            .doesNotContain("TOV_ALCOHOL_REFERENCE");
        assertThat(preview.promptDigest()).isEqualTo(PROMPT_DIGEST);
        assertThat(preview.lintIssues()).isEmpty();
        verify(compiler).lint(
            preview.compiledPrompt(),
            content.requiredReferenceTypes(),
            RuntimeConfiguration.DEFAULT_LLM
        );
    }

    @Test
    void createsAnImmutableVersionWithExactVisibleContentAndActor() {
        when(templates.appendVersion(any())).thenAnswer(invocation -> {
            AppendGlobalEvaluatorVersionCommand command = invocation.getArgument(0);
            StoredGlobalEvaluatorDefinition definition = definition(
                LifecycleState.DRAFT,
                2,
                command.versionId(),
                null
            );
            return Mono.just(new StoredGlobalEvaluatorVersion(
                definition,
                command.versionId(),
                1,
                null,
                command.content(),
                command.compiledPrompt(),
                command.contentDigest(),
                command.promptDigest(),
                command.modelConfiguration(),
                command.runtimeConfiguration(),
                command.lintIssues(),
                true,
                false,
                command.actorId(),
                command.occurredAt()
            ));
        });

        var view = service.createVersion(
            CODE,
            null,
            definitionEtag(CODE, 1),
            "create-visible-v1",
            content(),
            ModelConfiguration.DEFAULT,
            RuntimeConfiguration.DEFAULT_LLM
        ).block();

        assertThat(view).isNotNull();
        assertThat(view.version()).isEqualTo(1);
        assertThat(view.current()).isTrue();
        assertThat(view.production()).isFalse();
        assertThat(view.etag()).isEqualTo(definitionEtag(CODE, 2));
        assertThat(view.compiledPrompt())
            .contains("Найди непонятное выражение.");

        ArgumentCaptor<AppendGlobalEvaluatorVersionCommand> command =
            ArgumentCaptor.forClass(AppendGlobalEvaluatorVersionCommand.class);
        verify(templates).appendVersion(command.capture());
        assertThat(command.getValue().expectedDefinitionRevision())
            .isEqualTo(1);
        assertThat(command.getValue().baseVersionId()).isNull();
        assertThat(command.getValue().versionId()).isNotNull();
        assertThat(command.getValue().actorId()).isEqualTo("admin-id");
        assertThat(command.getValue().requestFingerprint())
            .matches("[0-9a-f]{64}");
    }

    @Test
    void publicationAndActivationUseExactVersionAndRevision() {
        UUID versionId = UUID.randomUUID();
        StoredGlobalEvaluatorDefinition production = definition(
            LifecycleState.DRAFT,
            3,
            versionId,
            versionId
        );
        StoredGlobalEvaluatorDefinition active = definition(
            LifecycleState.ACTIVE,
            4,
            versionId,
            versionId
        );
        StoredGlobalEvaluatorVersion stored = storedVersion(production, versionId);

        when(templates.moveLabel(any())).thenReturn(Mono.just(production));
        when(templates.activate(any())).thenReturn(Mono.just(active));
        when(templates.findDefinition(CODE))
            .thenReturn(Mono.just(production), Mono.just(active));
        when(templates.findHistory(CODE)).thenReturn(Flux.just(stored));

        var published = service.moveLabel(
            CODE,
            GlobalEvaluatorVersionLabel.PRODUCTION,
            versionId,
            definitionEtag(CODE, 2)
        ).block();
        var activated = service.activate(
            CODE,
            versionId,
            definitionEtag(CODE, 3)
        ).block();

        assertThat(published.definition().productionVersionId())
            .isEqualTo(versionId);
        assertThat(activated.definition().lifecycleState())
            .isEqualTo(LifecycleState.ACTIVE);

        ArgumentCaptor<MoveGlobalEvaluatorLabelCommand> label =
            ArgumentCaptor.forClass(MoveGlobalEvaluatorLabelCommand.class);
        verify(templates).moveLabel(label.capture());
        assertThat(label.getValue().expectedDefinitionRevision()).isEqualTo(2);
        assertThat(label.getValue().versionId()).isEqualTo(versionId);

        ArgumentCaptor<ActivateGlobalEvaluatorDefinitionCommand> activation =
            ArgumentCaptor.forClass(
                ActivateGlobalEvaluatorDefinitionCommand.class
            );
        verify(templates).activate(activation.capture());
        assertThat(activation.getValue().expectedDefinitionRevision())
            .isEqualTo(3);
        assertThat(activation.getValue().versionId()).isEqualTo(versionId);
    }

    @Test
    void updatesDefinitionMetadataThroughTheRevisionGuard() {
        UUID versionId = UUID.randomUUID();
        StoredGlobalEvaluatorDefinition updated = new StoredGlobalEvaluatorDefinition(
            CODE,
            "CONTENT_QUALITY",
            "Новое название",
            "Новое описание.",
            LifecycleState.ACTIVE,
            3,
            versionId,
            versionId,
            "admin-id",
            NOW,
            "admin-id",
            NOW
        );
        when(templates.updateDefinition(any())).thenReturn(Mono.just(updated));
        when(templates.findDefinition(CODE)).thenReturn(Mono.just(updated));
        when(templates.findHistory(CODE)).thenReturn(Flux.empty());

        var result = service.updateDefinition(
            CODE,
            "  Новое название  ",
            "  Новое описание.  ",
            definitionEtag(CODE, 2)
        ).block();

        assertThat(result).isNotNull();
        assertThat(result.definition().label()).isEqualTo("Новое название");
        ArgumentCaptor<UpdateGlobalEvaluatorDefinitionCommand> command =
            ArgumentCaptor.forClass(
                UpdateGlobalEvaluatorDefinitionCommand.class
            );
        verify(templates).updateDefinition(command.capture());
        assertThat(command.getValue().expectedDefinitionRevision()).isEqualTo(2);
        assertThat(command.getValue().label()).isEqualTo("Новое название");
        assertThat(command.getValue().description()).isEqualTo("Новое описание.");
        assertThat(command.getValue().actorId()).isEqualTo("admin-id");
    }

    @Test
    void deletesOnlyThroughTheRevisionGuardedRepositoryCommand() {
        StoredGlobalEvaluatorDefinition draft = definition(
            LifecycleState.DRAFT,
            1,
            null,
            null
        );
        when(templates.deleteDefinition(any())).thenReturn(Mono.just(draft));

        String deleted = service.deleteDefinition(
            CODE,
            definitionEtag(CODE, 1)
        ).block();

        assertThat(deleted).isEqualTo(CODE);
        ArgumentCaptor<DeleteGlobalEvaluatorDefinitionCommand> command =
            ArgumentCaptor.forClass(
                DeleteGlobalEvaluatorDefinitionCommand.class
            );
        verify(templates).deleteDefinition(command.capture());
        assertThat(command.getValue().evaluatorCode()).isEqualTo(CODE);
        assertThat(command.getValue().expectedDefinitionRevision())
            .isEqualTo(1);
    }

    @Test
    void archivesOnlyThroughTheRevisionGuardedRepositoryCommand() {
        UUID versionId = UUID.randomUUID();
        StoredGlobalEvaluatorDefinition archived = definition(
            LifecycleState.ARCHIVED,
            5,
            versionId,
            versionId
        );
        when(templates.archive(any())).thenReturn(Mono.just(archived));
        when(templates.findDefinition(CODE)).thenReturn(Mono.just(archived));
        when(templates.findHistory(CODE)).thenReturn(Flux.empty());

        var result = service.archive(
            CODE,
            definitionEtag(CODE, 4)
        ).block();

        assertThat(result.definition().lifecycleState())
            .isEqualTo(LifecycleState.ARCHIVED);
        ArgumentCaptor<ArchiveGlobalEvaluatorDefinitionCommand> command =
            ArgumentCaptor.forClass(
                ArchiveGlobalEvaluatorDefinitionCommand.class
            );
        verify(templates).archive(command.capture());
        assertThat(command.getValue().expectedDefinitionRevision())
            .isEqualTo(4);
        assertThat(command.getValue().actorId()).isEqualTo("admin-id");
    }

    @Test
    void rejectsActivationOfCampaignPolicyAsIndependentRowScore() {
        String code = "TOV_CULTURAL_REFERENCE_FREQUENCY";
        UUID versionId = UUID.randomUUID();

        assertThatThrownBy(() -> service.activate(
            code,
            versionId,
            definitionEtag(code, 3)
        )).isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_GLOBAL_EVALUATOR_ROW_SCOPE_UNSUPPORTED")
            .satisfies(error -> assertThat(
                ((PushQualityFailure) error).kind()
            ).isEqualTo(
                PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY
            ));
        verify(templates, never()).activate(any());
    }

    @Test
    void readsNumericLineageRootRetainedAfterLegacyPurge() {
        UUID versionId = UUID.randomUUID();
        StoredGlobalEvaluatorDefinition definition = definition(
            LifecycleState.ACTIVE,
            7,
            versionId,
            versionId
        );
        StoredGlobalEvaluatorVersion retainedRoot = new StoredGlobalEvaluatorVersion(
            definition,
            versionId,
            7,
            null,
            content(),
            "Выполни только видимую проверку.",
            "b".repeat(64),
            PROMPT_DIGEST,
            ModelConfiguration.DEFAULT,
            numericRuntime(),
            List.of(),
            true,
            true,
            "pcqg-e11-purge",
            NOW
        );
        when(templates.findDefinition(CODE))
            .thenReturn(Mono.just(definition));
        when(templates.findHistory(CODE))
            .thenReturn(Flux.just(retainedRoot));

        var detail = service.detail(CODE).block();

        assertThat(detail).isNotNull();
        assertThat(detail.versions()).singleElement().satisfies(version -> {
            assertThat(version.version()).isEqualTo(7);
            assertThat(version.baseVersionId()).isNull();
            assertThat(version.current()).isTrue();
            assertThat(version.production()).isTrue();
        });
    }

    @Test
    void rejectsUnfencedWrites() {
        assertThatThrownBy(() -> service.createVersion(
            CODE,
            null,
            null,
            "missing-etag",
            content(),
            ModelConfiguration.DEFAULT,
            RuntimeConfiguration.DEFAULT_LLM
        )).isInstanceOf(PushQualityFailure.class)
            .hasMessage("IF_MATCH_REQUIRED");
    }

    @Test
    void rejectsNewNumericLlmVersionWhenConstructorFieldsAreNotLinked() {
        assertThatThrownBy(() -> service.createVersion(
            CODE,
            UUID.randomUUID(),
            definitionEtag(CODE, 1),
            "legacy-literal-composition",
            legacyLiteralNumericContent(),
            ModelConfiguration.DEFAULT,
            numericRuntime()
        )).isInstanceOf(PushQualityFailure.class)
            .hasMessage(
                "PUSH_GLOBAL_EVALUATOR_STRUCTURED_COMPOSITION_REQUIRED"
            );

        assertThatThrownBy(() -> service.preview(
            CODE,
            composedLiteralNumericContent(),
            numericRuntime()
        ).block())
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage(
                "PUSH_GLOBAL_EVALUATOR_STRUCTURED_COMPOSITION_REQUIRED"
            );

        verify(templates, never()).appendVersion(any());
    }

    @Test
    void rejectsPreviewAndWriteForAnyUnlinkedLlmConstructor() {
        GlobalEvaluatorContent unlinked = legacyLiteralCategoricalContent();

        assertThatThrownBy(() -> service.preview(
            CODE,
            unlinked,
            RuntimeConfiguration.DEFAULT_LLM
        ).block())
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage(
                "PUSH_GLOBAL_EVALUATOR_STRUCTURED_COMPOSITION_REQUIRED"
            );
        assertThatThrownBy(() -> service.createVersion(
            CODE,
            UUID.randomUUID(),
            definitionEtag(CODE, 1),
            "legacy-categorical-literal",
            unlinked,
            ModelConfiguration.DEFAULT,
            RuntimeConfiguration.DEFAULT_LLM
        ))
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage(
                "PUSH_GLOBAL_EVALUATOR_STRUCTURED_COMPOSITION_REQUIRED"
            );

        verify(templates, never()).appendVersion(any());
    }

    @Test
    void rejectsRetiredCampaignContextAndNonLlmRuntimeForTextOnlyChecks() {
        assertThatThrownBy(() -> service.preview(
            "TOV_AUDIENCE_ASSUMPTION_GROUNDING",
            content(),
            campaignContextRuntime()
        ))
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_EVALUATOR_CAMPAIGN_CONTEXT_RETIRED");

        assertThatThrownBy(() -> service.preview(
            "TOV_DARKSTORE_TERMINOLOGY",
            content(),
            RuntimeConfiguration.DEFAULT_DETERMINISTIC
        ))
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_EVALUATOR_LLM_EXECUTION_REQUIRED");

        RuntimeConfiguration missingDescription = new RuntimeConfiguration(
            RuntimeConfiguration.DEFAULT_LLM.configurationVersion(),
            ExecutionMechanism.LLM,
            List.of(RuntimeConfiguration.DEFAULT_LLM.inputs().get(0)),
            RuntimeConfiguration.DEFAULT_LLM.output(),
            RuntimeConfiguration.DEFAULT_LLM.failureAction(),
            null,
            null
        );
        assertThatThrownBy(() -> service.preview(
            "TOV_POSITIONING_CLAIM",
            content(),
            missingDescription
        ))
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_EVALUATOR_TEXT_INPUTS_REQUIRED");

        RuntimeConfiguration preLlmSkip = new RuntimeConfiguration(
            RuntimeConfiguration.DEFAULT_LLM.configurationVersion(),
            ExecutionMechanism.LLM,
            RuntimeConfiguration.DEFAULT_LLM.inputs(),
            RuntimeConfiguration.DEFAULT_LLM.output(),
            RuntimeConfiguration.DEFAULT_LLM.failureAction(),
            new ApplicabilityPolicy(
                ApplicabilityPolicy.VERSION,
                List.of(new ApplicabilityCondition(
                    "title",
                    ApplicabilityOperator.PRESENT,
                    List.of()
                ))
            )
        );
        assertThatThrownBy(() -> service.preview(
            "TOV_SITUATIONAL_FACT_GROUNDING",
            content(),
            preLlmSkip
        ))
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_EVALUATOR_PRE_LLM_APPLICABILITY_RETIRED");

        verify(templates, never()).appendVersion(any());
    }

    private static StoredGlobalEvaluatorDefinition definition(
        LifecycleState lifecycle,
        long revision,
        UUID current,
        UUID production
    ) {
        return new StoredGlobalEvaluatorDefinition(
            CODE,
            "CONTENT_QUALITY",
            "Видимый шаблон",
            "Административный DB-шаблон.",
            lifecycle,
            revision,
            current,
            production,
            "admin-id",
            NOW,
            "admin-id",
            NOW
        );
    }

    private static StoredGlobalEvaluatorVersion storedVersion(
        StoredGlobalEvaluatorDefinition definition,
        UUID versionId
    ) {
        return new StoredGlobalEvaluatorVersion(
            definition,
            versionId,
            1,
            null,
            content(),
            "Выполни только видимую проверку.",
            "b".repeat(64),
            PROMPT_DIGEST,
            ModelConfiguration.DEFAULT,
            RuntimeConfiguration.DEFAULT_LLM,
            List.of(),
            true,
            true,
            "admin-id",
            NOW
        );
    }

    private static RuntimeConfiguration numericRuntime() {
        return new RuntimeConfiguration(
            RuntimeConfiguration.NUMERIC_VERSION,
            ExecutionMechanism.LLM,
            RuntimeConfiguration.DEFAULT_LLM.inputs(),
            new OutputConfiguration(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                Set.of(),
                true,
                new ScoreScale(
                    ScoreScale.CURRENT_VERSION,
                    ScoreDirection.HIGHER_IS_BETTER,
                    ScoreScaleMode.CONTINUOUS,
                    List.of(),
                    List.of(
                        new ScoreAnchor(
                            BigDecimal.ZERO,
                            "Не соответствует",
                            "Критерий не выполнен"
                        ),
                        new ScoreAnchor(
                            new BigDecimal("0.5"),
                            "Частично соответствует",
                            "Критерий выполнен частично"
                        ),
                        new ScoreAnchor(
                            BigDecimal.ONE,
                            "Соответствует",
                            "Критерий выполнен"
                        )
                    )
                )
            ),
            FailureAction.MARK_FAILED,
            null,
            null
        );
    }

    private static GlobalEvaluatorContent content() {
        return new GlobalEvaluatorContent(
            CONTENT_VERSION,
            "Найди непонятное выражение.",
            List.of("Проверка применима к заголовку и содержимому."),
            List.of("Термин не объяснён в текущем тексте."),
            List.of("Термин объяснён рядом с первым употреблением."),
            List.of("Не используй внешние знания."),
            List.of(),
            List.of("Достаточны title и description."),
            Set.of(),
            MissingContextOutcome.NO_CONTEXT_REQUIRED,
            List.of(),
            rendererConfiguration(),
            null,
            null
        );
    }

    private static RendererConfiguration rendererConfiguration() {
        return new RendererConfiguration(
            RENDERER_CONFIGURATION_VERSION,
            "{{evaluatorCode}}\n{{objective}}\n{{applicability}}\n"
                + "{{violationCriteria}}\n{{compliantCriteria}}\n"
                + "{{exclusions}}\n{{exceptions}}\n"
                + "{{requiredContext}}\n{{missingContextDecision}}\n"
                + "{{examples}}",
            "[{{item}}]",
            "<empty>",
            "{{kind}}|{{title}}|{{description}}|{{context}}|"
                + "{{expectedOutcome}}|{{reasonCodes}}|{{evidence}}",
            "{{key}}={{value}}",
            "{{field}}={{exactExcerpt}}",
            new MissingContextDecisions(
                "NO_CONTEXT_REQUIRED",
                "NOT_APPLICABLE",
                "REVIEW",
                "REVIEW_FACT_CHECK",
                "DEFERRED"
            )
        );
    }

    private static RuntimeConfiguration campaignContextRuntime() {
        RuntimeConfiguration base = RuntimeConfiguration.DEFAULT_LLM;
        return new RuntimeConfiguration(
            base.configurationVersion(),
            base.mechanism(),
            List.of(
                base.inputs().get(0),
                base.inputs().get(1),
                InputVariable.typedCampaignContext(
                    "campaign_context",
                    true,
                    List.of("/facts")
                )
            ),
            base.output(),
            base.failureAction(),
            null,
            null
        );
    }

    private static GlobalEvaluatorContent legacyLiteralNumericContent() {
        return literalNumericContent(NUMERIC_RENDERER_CONFIGURATION_VERSION);
    }

    private static GlobalEvaluatorContent composedLiteralNumericContent() {
        return literalNumericContent(
            COMPOSED_NUMERIC_RENDERER_CONFIGURATION_VERSION
        );
    }

    private static GlobalEvaluatorContent literalNumericContent(
        String configurationVersion
    ) {
        RendererConfiguration renderer = new RendererConfiguration(
            configurationVersion,
            "Цельная инструкция без placeholders.",
            "{{item}}",
            "—",
            "{{kind}}|{{title}}|{{description}}|{{context}}|"
                + "{{expectedScore}}|{{expectedReason}}|{{evidence}}",
            "{{key}}={{value}}",
            "{{field}}={{exactExcerpt}}",
            new MissingContextDecisions(
                "Контекст не нужен",
                "Не применимо",
                "Ручная проверка",
                "Проверка фактов",
                "Отложить"
            ),
            "{{value}}|{{label}}|{{description}}"
        );
        return new GlobalEvaluatorContent(
            NUMERIC_CONTENT_VERSION,
            "Цель проверки.",
            List.of("Применима к сообщению."),
            List.of(),
            List.of(),
            List.of("Не использовать внешние знания."),
            List.of(),
            List.of(),
            Set.of(),
            MissingContextOutcome.NO_CONTEXT_REQUIRED,
            List.of(
                numericExample(ExampleKind.GOOD, BigDecimal.ONE),
                numericExample(ExampleKind.BAD, BigDecimal.ZERO),
                numericExample(
                    ExampleKind.BOUNDARY,
                    new BigDecimal("0.5")
                )
            ),
            renderer,
            new NumericRubric(
                NUMERIC_RUBRIC_VERSION,
                "Эксперт.",
                "Определение метрики.",
                List.of("title", "description"),
                List.of("Сопоставить текст с критерием."),
                List.of("Критерий выполнен."),
                List.of("Критерий не выполнен."),
                "Одно русское предложение.",
                "Точная цитата при снижении."
            ),
            null
        );
    }

    private static GlobalEvaluatorContent legacyLiteralCategoricalContent() {
        RendererConfiguration linked = rendererConfiguration();
        return new GlobalEvaluatorContent(
            CONTENT_VERSION,
            "Найди непонятное выражение.",
            List.of("Проверка применима к заголовку и содержимому."),
            List.of("Термин не объяснён в текущем тексте."),
            List.of("Термин объяснён рядом с первым употреблением."),
            List.of("Не используй внешние знания."),
            List.of(),
            List.of("Достаточны title и description."),
            Set.of(),
            MissingContextOutcome.NO_CONTEXT_REQUIRED,
            List.of(),
            new RendererConfiguration(
                RENDERER_CONFIGURATION_VERSION,
                "Цельная историческая инструкция без placeholders.",
                linked.listItemTemplate(),
                linked.emptyListText(),
                linked.exampleTemplate(),
                linked.contextEntryTemplate(),
                linked.evidenceTemplate(),
                linked.missingContextDecisions()
            ),
            null,
            null
        );
    }

    private static GlobalEvaluatorExample numericExample(
        ExampleKind kind,
        BigDecimal score
    ) {
        return new GlobalEvaluatorExample(
            kind,
            "Заголовок " + kind,
            "Описание " + kind,
            Map.of(),
            null,
            List.of(),
            List.of(),
            score,
            "Объяснение результата."
        );
    }
}
