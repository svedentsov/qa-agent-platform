package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort
        .ActivateGlobalEvaluatorDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort
        .AppendGlobalEvaluatorVersionCommand;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort
        .MoveGlobalEvaluatorLabelCommand;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort
        .StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort
        .StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
        .LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .MissingContextOutcome;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .OutputConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .GlobalEvaluatorVersionLabel;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ScoreAnchor;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ScoreDirection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ScoreScale;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ScoreScaleMode;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
        .MissingContextDecisions;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
        .RendererConfiguration;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
        .GlobalEvaluatorContent;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain
        .PushGlobalEvaluatorContracts.CONTENT_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushGlobalEvaluatorContracts.RENDERER_CONFIGURATION_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushGlobalEvaluatorContracts.definitionEtag;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushGlobalEvaluatorServiceTest {

    private static final String CODE = "QUALITY_VISIBLE_TEMPLATE";
    private static final Instant NOW =
            Instant.parse("2026-08-10T12:00:00Z");
    private static final String PROMPT_DIGEST = "a".repeat(64);

    private PermissionDecisionService permissions;
    private SecurityContextAccessor security;
    private PushGlobalEvaluatorPort templates;
    private PushEvaluatorPromptCompiler compiler;
    private PushGlobalEvaluatorService service;

    @BeforeEach
    void setUp() {
        permissions = mock(PermissionDecisionService.class);
        security = mock(SecurityContextAccessor.class);
        templates = mock(PushGlobalEvaluatorPort.class);
        compiler = mock(PushEvaluatorPromptCompiler.class);
        when(permissions.requireAdminControlPlane(anyString()))
                .thenReturn(Mono.empty());
        when(security.getCurrentTrustedIdentity()).thenReturn(Mono.just(
                RequestIdentity.authenticated(
                        "admin",
                        "admin-id",
                        List.of("ROLE_ADMIN"),
                        List.of(),
                        List.of(),
                        List.of()
                )
        ));
        when(compiler.lint(anyString())).thenReturn(List.of());
        when(compiler.encode(anyString())).thenAnswer(invocation ->
                ((String) invocation.getArgument(0)).getBytes(
                        StandardCharsets.UTF_8
                ));
        when(compiler.digest(any(byte[].class))).thenReturn(PROMPT_DIGEST);
        service = new PushGlobalEvaluatorService(
                permissions,
                security,
                templates,
                new PushGlobalEvaluatorRenderer(),
                compiler,
                new ObjectMapper().findAndRegisterModules(),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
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
    void rejectsHiddenMechanismsAndUnfencedWrites() {
        assertThatThrownBy(() -> service.createVersion(
                CODE,
                null,
                definitionEtag(CODE, 1),
                "deterministic",
                content(),
                ModelConfiguration.DEFAULT,
                RuntimeConfiguration.DEFAULT_DETERMINISTIC
        )).isInstanceOf(PushQualityFailure.class)
                .hasMessage("PUSH_GLOBAL_EVALUATOR_LLM_REQUIRED");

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
                FailureAction.MARK_FAILED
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
                MissingContextOutcome.NO_CONTEXT_REQUIRED,
                List.of(),
                rendererConfiguration()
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
}
