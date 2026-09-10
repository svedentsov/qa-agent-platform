package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.api.PushEvaluatorLlmSettingsController;
import com.svedentsov.qa.pushquality.api.PushQualityFailureApiMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsPort.SavedSettings;
import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsPort.Values;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.application.port.inference.PushLocalModelManifestPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushLlmProvider;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.GlobalExceptionHandler;
import com.svedentsov.qa.shared.metrics.MetricService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import org.springframework.test.web.reactive.server.MockServerConfigurer;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.server.adapter.WebHttpHandlerBuilder;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROFILE_EDIT;
import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROFILE_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * End-to-end HTTP/service contract; only persistence and Ollama are seams.
 */
class PushEvaluatorLlmSettingsHttpTest {

    private static final UUID PROJECT = UUID.fromString(
        "cc070000-0000-0000-0000-000000000001"
    );
    private static final UUID VERSION_ID = UUID.fromString(
        "cc070000-0000-0000-0000-000000000002"
    );
    private static final String EVALUATOR = "TOV_POSITIONING_CLAIM";
    private static final String ACTOR = "server-owned-actor";
    private static final String BASE = "/api/v1/projects/" + PROJECT
        + "/push-quality/llm-settings";
    private static final Instant NOW = Instant.parse("2026-09-11T04:45:00Z");

    private final PushProjectScopeAuthorizer projects = mock(
        PushProjectScopeAuthorizer.class
    );
    private final PushPermissionPort permissions = mock(
        PushPermissionPort.class
    );
    private final PushGlobalEvaluatorPort evaluators = mock(
        PushGlobalEvaluatorPort.class
    );
    private final PushEvaluatorLlmSettingsPort settings = mock(
        PushEvaluatorLlmSettingsPort.class
    );
    private final PushSemanticRuntimeCapabilityPort runtime = mock(
        PushSemanticRuntimeCapabilityPort.class
    );
    private final PushLocalModelManifestPort models = mock(
        PushLocalModelManifestPort.class
    );
    private final AtomicReference<SavedSettings> projectSetting =
        new AtomicReference<>();
    private final AtomicReference<SavedSettings> evaluatorSetting =
        new AtomicReference<>();
    private WebTestClient client;

    @BeforeEach
    void setup() {
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(
            new com.svedentsov.qa.pushquality.application.port.identity.PushActor(ACTOR, java.util.Optional.ofNullable("operator"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(PROFILE_READ))
            .thenReturn(Mono.empty());
        when(permissions.require(PROFILE_EDIT))
            .thenReturn(Mono.empty());

        when(settings.findProject(PROJECT)).thenAnswer(ignored -> optional(
            projectSetting.get()
        ));
        when(settings.findEvaluator(PROJECT, EVALUATOR)).thenAnswer(
            ignored -> optional(evaluatorSetting.get())
        );
        when(settings.appendProject(
            eq(PROJECT), anyLong(), any(), eq(ACTOR)
        )).thenAnswer(invocation -> {
            Values values = invocation.getArgument(2);
            SavedSettings saved = saved(
                null,
                invocation.getArgument(1, Long.class) + 1,
                true,
                values
            );
            projectSetting.set(saved);
            return Mono.just(saved);
        });
        when(settings.appendEvaluator(
            eq(PROJECT), eq(EVALUATOR), anyLong(), any(), eq(true), eq(ACTOR)
        )).thenAnswer(invocation -> {
            SavedSettings saved = saved(
                EVALUATOR,
                invocation.getArgument(2, Long.class) + 1,
                true,
                invocation.getArgument(3)
            );
            evaluatorSetting.set(saved);
            return Mono.just(saved);
        });
        when(settings.appendEvaluator(
            eq(PROJECT), eq(EVALUATOR), anyLong(), eq(null), eq(false), eq(ACTOR)
        )).thenAnswer(invocation -> {
            SavedSettings saved = saved(
                EVALUATOR,
                invocation.getArgument(2, Long.class) + 1,
                false,
                null
            );
            evaluatorSetting.set(saved);
            return Mono.just(saved);
        });

        StoredGlobalEvaluatorDefinition definition = mock(
            StoredGlobalEvaluatorDefinition.class
        );
        StoredGlobalEvaluatorVersion version = mock(
            StoredGlobalEvaluatorVersion.class
        );
        when(definition.currentVersionId()).thenReturn(VERSION_ID);
        when(definition.executionMechanism()).thenReturn(ExecutionMechanism.LLM);
        when(version.modelConfiguration()).thenReturn(
            new ModelConfiguration(BigDecimal.ZERO, 8192)
        );
        when(evaluators.findDefinition(EVALUATOR)).thenReturn(
            Mono.just(definition)
        );
        when(evaluators.findVersion(EVALUATOR, VERSION_ID)).thenReturn(
            Mono.just(version)
        );
        when(runtime.inspect(anyString())).thenAnswer(invocation -> Mono.just(
            runtimeFacts(invocation.getArgument(0))
        ));
        when(models.readLocalModels()).thenReturn(Mono.just(List.of(
            new PushLocalModelManifestPort.ModelManifest(
                "gpt-oss:20b",
                "gpt-oss:20b",
                "sha256:model"
            )
        )));

        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        PushEvaluatorLlmSettingsResolver resolver =
            new PushEvaluatorLlmSettingsResolver(settings, mapper);
        PushEvaluatorLlmSettingsService service =
            new PushEvaluatorLlmSettingsService(
                projects,
                permissions,
                evaluators,
                settings,
                resolver,
                runtime,
                models
            );
        ObjectMapper errorsMapper = mapper.copy().addMixIn(
            ProblemDetail.class,
            ProblemDetailJacksonMixin.class
        );
        GlobalExceptionHandler errors = new GlobalExceptionHandler(
            mock(MetricService.class),
            errorsMapper
        );
        client = WebTestClient.bindToController(
                new PushEvaluatorLlmSettingsController(service)
            )
            .webFilter(new PushQualityFailureApiMapper())
            .apply(new MockServerConfigurer() {
                @Override
                public void beforeServerCreated(WebHttpHandlerBuilder builder) {
                    builder.exceptionHandlers(
                        handlers -> handlers.addFirst(errors)
                    );
                }
            })
            .build();
    }

    @Test
    void projectDefaultRoundTripAcceptsRussianDecimalAndNeverExposesActor() {
        byte[] initial = client.get().uri(BASE).exchange()
            .expectStatus().isOk()
            .expectHeader().valueEquals("Cache-Control", "no-store")
            .expectBody()
            .jsonPath("$.expectedRevision").isEqualTo(0)
            .jsonPath("$.source").isEqualTo("SYSTEM_DEFAULT")
            .jsonPath("$.effective.modelName").isEqualTo("gpt-oss:20b")
            .returnResult().getResponseBodyContent();
        assertSafe(initial);
        verifyNoInteractions(runtime);

        Map<String, Object> update = update(0, "gpt-oss:20b", "0,35");
        byte[] saved = client.put().uri(BASE)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(update)
            .exchange()
            .expectStatus().isOk()
            .expectHeader().valueEquals("Cache-Control", "no-store")
            .expectBody()
            .jsonPath("$.expectedRevision").isEqualTo(1)
            .jsonPath("$.source").isEqualTo("PROJECT_DEFAULT")
            .jsonPath("$.effective.temperature").isEqualTo(0.35)
            .returnResult().getResponseBodyContent();
        assertSafe(saved);
        verify(settings).appendProject(
            PROJECT,
            0,
            new Values(PushLlmProvider.OLLAMA, "gpt-oss:20b", new BigDecimal("0.35")),
            ACTOR
        );

        client.get().uri(BASE).exchange().expectStatus().isOk()
            .expectBody()
            .jsonPath("$.expectedRevision").isEqualTo(1)
            .jsonPath("$.effective.temperature").isEqualTo(0.35);
    }

    @Test
    void evaluatorOverrideThenInheritanceUsesTombstoneAndCurrentProjectValue() {
        projectSetting.set(saved(
            null,
            1,
            true,
            new Values(PushLlmProvider.OLLAMA, "gpt-oss:20b", new BigDecimal("0.2"))
        ));
        String uri = BASE + "/evaluators/" + EVALUATOR;

        client.get().uri(uri).exchange().expectStatus().isOk()
            .expectBody()
            .jsonPath("$.expectedRevision").isEqualTo(0)
            .jsonPath("$.override").isEmpty()
            .jsonPath("$.resolved.source").isEqualTo("PROJECT_DEFAULT")
            .jsonPath("$.resolved.values.temperature").isEqualTo(0.2);

        client.put().uri(uri).contentType(MediaType.APPLICATION_JSON)
            .bodyValue(update(0, "gpt-oss:20b", 0))
            .exchange().expectStatus().isOk().expectBody()
            .jsonPath("$.expectedRevision").isEqualTo(1)
            .jsonPath("$.override.active").isEqualTo(true)
            .jsonPath("$.resolved.source").isEqualTo("EVALUATOR_OVERRIDE")
            .jsonPath("$.resolved.values.temperature").isEqualTo(0);

        projectSetting.set(saved(
            null,
            2,
            true,
            new Values(PushLlmProvider.OLLAMA, "gpt-oss:20b", new BigDecimal("0.6"))
        ));
        client.delete().uri(uri + "?expectedRevision=1")
            .exchange().expectStatus().isOk().expectBody()
            .jsonPath("$.expectedRevision").isEqualTo(2)
            .jsonPath("$.override.active").isEqualTo(false)
            .jsonPath("$.override.values").isEmpty()
            .jsonPath("$.resolved.source").isEqualTo("PROJECT_DEFAULT")
            .jsonPath("$.resolved.values.temperature").isEqualTo(0.6);

        verify(settings).appendEvaluator(
            PROJECT, EVALUATOR, 1, null, false, ACTOR
        );
    }

    @Test
    void unavailableOrIncompatibleModelIsRejectedBeforePersistence() {
        when(runtime.inspect("missing:latest")).thenReturn(
            Mono.error(new IllegalStateException("private endpoint"))
        );
        client.put().uri(BASE).contentType(MediaType.APPLICATION_JSON)
            .bodyValue(update(0, "missing:latest", 0.4))
            .exchange().expectStatus().isEqualTo(422)
            .expectBody().jsonPath("$.code")
            .isEqualTo("PUSH_LLM_MODEL_UNAVAILABLE");

        when(runtime.inspect("tiny:latest")).thenReturn(Mono.just(
            new PushSemanticRuntimeCapabilityPort.RuntimeFacts(
                "0.18.2", "tiny:latest", "sha256:tiny", "tiny", "1B",
                "Q4", 8192, Set.of("completion")
            )
        ));
        client.put().uri(BASE).contentType(MediaType.APPLICATION_JSON)
            .bodyValue(update(0, "tiny:latest", 0.4))
            .exchange().expectStatus().isEqualTo(422)
            .expectBody().jsonPath("$.code")
            .isEqualTo("PUSH_LLM_MODEL_INCOMPATIBLE");

        verify(settings, never()).appendProject(
            any(), anyLong(), any(), anyString()
        );
    }

    @Test
    void modelListIsProjectScopedAndDoesNotInstallAnything() {
        client.get().uri(BASE + "/models").exchange()
            .expectStatus().isOk()
            .expectHeader().valueEquals("Cache-Control", "no-store")
            .expectBody()
            .jsonPath("$.models[0].provider").isEqualTo("OLLAMA")
            .jsonPath("$.models[0].modelName").isEqualTo("gpt-oss:20b")
            .jsonPath("$.minimumTemperature").isEqualTo(0)
            .jsonPath("$.maximumTemperature").isEqualTo(2)
            .jsonPath("$.maximumFractionDigits").isEqualTo(4);
        verify(models).readLocalModels();
        verifyNoInteractions(runtime);
    }

    @Test
    void deniedProjectAndInvalidBodyNeverReachRuntimeOrPersistence() {
        when(projects.requireProjectAccess(PROJECT)).thenReturn(
            Mono.error(new AccessDeniedException("private project"))
        );
        client.put().uri(BASE).contentType(MediaType.APPLICATION_JSON)
            .bodyValue(update(0, "gpt-oss:20b", 0.4))
            .exchange().expectStatus().isForbidden();
        verifyNoInteractions(runtime);

        clearInvocations(projects, permissions, settings, runtime);
        Map<String, Object> invalid = update(0, "gpt-oss:20b", 0.4);
        invalid.put("oracle", "must-not-be-accepted");
        client.put().uri(BASE).contentType(MediaType.APPLICATION_JSON)
            .bodyValue(invalid).exchange().expectStatus().isBadRequest();
        verifyNoInteractions(projects, permissions, settings, runtime);
    }

    private static Mono<SavedSettings> optional(SavedSettings value) {
        return value == null ? Mono.empty() : Mono.just(value);
    }

    private static SavedSettings saved(
        String evaluatorCode,
        long revision,
        boolean active,
        Values values
    ) {
        return new SavedSettings(
            PROJECT,
            evaluatorCode,
            revision,
            active,
            values,
            ACTOR,
            NOW.plusSeconds(revision)
        );
    }

    private static PushSemanticRuntimeCapabilityPort.RuntimeFacts runtimeFacts(
        String modelName
    ) {
        return new PushSemanticRuntimeCapabilityPort.RuntimeFacts(
            "0.18.2",
            modelName,
            "sha256:model",
            "gptoss",
            "20.9B",
            "MXFP4",
            131072,
            Set.of("completion", "thinking", "tools")
        );
    }

    private static Map<String, Object> update(
        long expectedRevision,
        String modelName,
        Object temperature
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("expectedRevision", expectedRevision);
        result.put("modelName", modelName);
        result.put("temperature", temperature);
        return result;
    }

    private static void assertSafe(byte[] body) {
        assertThat(new String(body, StandardCharsets.UTF_8))
            .doesNotContain(ACTOR, "operator", "createdBy", "oracle");
    }
}
