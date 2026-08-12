package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptLintValidator;
import com.svedentsov.qa.pushquality.application
    .PushEvaluatorPromptCompiler;
import com.svedentsov.qa.pushquality.application
    .PushEvaluatorPromptVersionService;
import com.svedentsov.qa.pushquality.application
    .PushSemanticOutputSchemaRegistry;
import com.svedentsov.qa.pushquality.application.PushSemanticRubricRegistry;
import com.svedentsov.qa.pushquality.application
    .PushSemanticTaskContractRegistry;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .EvaluatorPromptVersionHistory;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .EvaluatorPromptVersionSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .EvaluatorPromptVersionView;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ModelBindingMode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .PromptVersionLabel;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
    .PromptQualityState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .CONTRACT_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
    .SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluatorPromptVersionControllerTest {

    private static final String FAMILY_CODE = "BRAND_LANGUAGE";
    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID VERSION_ID = UUID.fromString(
        "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID TEMPLATE_VERSION_ID = UUID.fromString(
        "40000000-0000-0000-0000-000000000001"
    );
    private static final String EVALUATOR_CODE = "TOV_FRIENDLY_TONE";

    private PushEvaluatorPromptVersionService service;
    private PushEvaluatorPromptCompiler compiler;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        service = mock(PushEvaluatorPromptVersionService.class);
        var contracts = new PushSemanticTaskContractRegistry(
            new PushSemanticRubricRegistry(),
            new PushSemanticOutputSchemaRegistry()
        );
        compiler = new PushEvaluatorPromptCompiler(
            new PushEvaluatorPromptLintValidator(),
            contracts
        );
        client = WebTestClient.bindToController(
                new PushEvaluatorPromptVersionController(service)
            )
            .webFilter(new PushQualityFailureApiMapper())
            .build();
    }

    @Test
    void servesSafeHistorySeparatelyFromRawPrompt() {
        when(service.history(PROJECT_ID, EVALUATOR_CODE))
            .thenReturn(Mono.just(history()));

        client.get()
            .uri(base() + "/versions")
            .exchange()
            .expectStatus().isOk()
            .expectHeader().valueEquals(
                HttpHeaders.ETAG,
                "\"push-evaluator-TOV_FRIENDLY_TONE-2\""
            )
            .expectHeader().valueEquals(
                HttpHeaders.CACHE_CONTROL,
                "no-store"
            )
            .expectBody()
            .jsonPath("$.versions[0].evaluatorVersionId")
            .isEqualTo(VERSION_ID.toString())
            .jsonPath("$.versions[0].rawPrompt").doesNotExist();
    }

    @Test
    void getsAndCreatesExactPromptVersionWithConcurrencyHeaders() {
        String promptTemplate = promptTemplate();
        EvaluatorPromptVersionView view = view(promptTemplate);
        ModelBinding modelBinding = view.modelBinding();
        when(service.prompt(PROJECT_ID, EVALUATOR_CODE, VERSION_ID))
            .thenReturn(Mono.just(view));
        when(service.update(
            PROJECT_ID,
            EVALUATOR_CODE,
            VERSION_ID,
            "\"push-evaluator-TOV_FRIENDLY_TONE-2\"",
            "evaluator-update-request-1",
            promptTemplate,
            modelBinding,
            ModelConfiguration.DEFAULT,
            RuntimeConfiguration.DEFAULT_LLM
        )).thenReturn(Mono.just(view));

        client.get()
            .uri(base() + "/versions/" + VERSION_ID + "/prompt")
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .jsonPath("$.promptTemplate")
            .isEqualTo(promptTemplate)
            .jsonPath("$.runtimeConfiguration.mechanism")
            .isEqualTo("LLM")
            .jsonPath("$.runtimeConfiguration.output.schemaVersion")
            .isEqualTo("configurable-evaluator-v1");

        client.put()
            .uri(base() + "/versions/" + VERSION_ID + "/prompt")
            .header(
                HttpHeaders.IF_MATCH,
                "\"push-evaluator-TOV_FRIENDLY_TONE-2\""
            )
            .header("Idempotency-Key", "evaluator-update-request-1")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(Map.of(
                "promptTemplate",
                promptTemplate,
                "modelBinding",
                Map.of(
                    "mode",
                    modelBinding.mode().name(),
                    "bindingVersion",
                    modelBinding.bindingVersion()
                ),
                "modelConfiguration",
                Map.of(
                    "temperature", 0,
                    "maxOutputTokens", 4096
                ),
                "runtimeConfiguration",
                RuntimeConfiguration.DEFAULT_LLM
            ))
            .exchange()
            .expectStatus().isCreated()
            .expectHeader().valueEquals(
                HttpHeaders.ETAG,
                "\"push-evaluator-TOV_FRIENDLY_TONE-2\""
            );

        verify(service).update(
            PROJECT_ID,
            EVALUATOR_CODE,
            VERSION_ID,
            "\"push-evaluator-TOV_FRIENDLY_TONE-2\"",
            "evaluator-update-request-1",
            promptTemplate,
            modelBinding,
            ModelConfiguration.DEFAULT,
            RuntimeConfiguration.DEFAULT_LLM
        );
    }

    @Test
    void importsAnExactTemplateAsANewProjectVersionWithoutRebindingProfiles() {
        EvaluatorPromptVersionView imported = view(
            promptTemplate(),
            TEMPLATE_VERSION_ID
        );
        when(service.importTemplateVersion(
            PROJECT_ID,
            EVALUATOR_CODE,
            TEMPLATE_VERSION_ID,
            VERSION_ID,
            "\"push-evaluator-TOV_FRIENDLY_TONE-2\"",
            "template-import-request-1"
        )).thenReturn(Mono.just(imported));

        client.post()
            .uri(base() + "/template-imports")
            .header(
                HttpHeaders.IF_MATCH,
                "\"push-evaluator-TOV_FRIENDLY_TONE-2\""
            )
            .header("Idempotency-Key", "template-import-request-1")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(Map.of(
                "templateVersionId",
                TEMPLATE_VERSION_ID.toString(),
                "baseEvaluatorVersionId",
                VERSION_ID.toString()
            ))
            .exchange()
            .expectStatus().isCreated()
            .expectHeader().valueEquals(
                HttpHeaders.CACHE_CONTROL,
                "no-store"
            )
            .expectHeader().valueEquals(
                HttpHeaders.ETAG,
                "\"push-evaluator-TOV_FRIENDLY_TONE-2\""
            )
            .expectBody()
            .jsonPath("$.sourceTemplateVersionId")
            .isEqualTo(TEMPLATE_VERSION_ID.toString());

        verify(service).importTemplateVersion(
            PROJECT_ID,
            EVALUATOR_CODE,
            TEMPLATE_VERSION_ID,
            VERSION_ID,
            "\"push-evaluator-TOV_FRIENDLY_TONE-2\"",
            "template-import-request-1"
        );
    }

    private EvaluatorPromptVersionHistory history() {
        return new EvaluatorPromptVersionHistory(
            CONTRACT_VERSION,
            PROJECT_ID,
            EVALUATOR_CODE,
            2,
            List.of(new EvaluatorPromptVersionSummary(
                VERSION_ID,
                2,
                UUID.fromString(
                    "30000000-0000-0000-0000-000000000001"
                ),
                "a".repeat(64),
                PromptQualityState.NEEDS_CHECK,
                modelBinding(),
                true,
                "owner-id",
                Instant.parse("2026-08-05T12:00:00Z")
            ))
        );
    }

    private EvaluatorPromptVersionView view(String promptTemplate) {
        return view(promptTemplate, null);
    }

    private EvaluatorPromptVersionView view(
        String promptTemplate,
        UUID sourceTemplateVersionId
    ) {
        byte[] encoded = compiler.encode(promptTemplate);
        try {
            return new EvaluatorPromptVersionView(
                CONTRACT_VERSION,
                PROJECT_ID,
                EVALUATOR_CODE,
                FAMILY_CODE,
                CONFIGURABLE_EVALUATOR_EXECUTE,
                2,
                VERSION_ID,
                2,
                UUID.fromString(
                    "30000000-0000-0000-0000-000000000001"
                ),
                sourceTemplateVersionId,
                promptTemplate,
                compiler.digest(encoded),
                PromptQualityState.NEEDS_CHECK,
                compiler.lint(promptTemplate),
                compiler.protection(),
                modelBinding(),
                ModelConfiguration.DEFAULT,
                RuntimeConfiguration.DEFAULT_LLM,
                Set.of(
                    PromptVersionLabel.LATEST,
                    PromptVersionLabel.PRODUCTION
                ),
                true,
                "owner-id",
                Instant.parse("2026-08-05T12:00:00Z")
            );
        } finally {
            Arrays.fill(encoded, (byte) 0);
        }
    }

    private ModelBinding modelBinding() {
        return new ModelBinding(
            ModelBindingMode.PROJECT_DEFAULT,
            null,
            compiler.protection().modelBindingVersion()
        );
    }

    private static String promptTemplate() {
        return "Проверь сообщение по настроенному условию и верни JSON.\n"
            + "Заголовок: {{title}}\n"
            + "Текст: {{description}}\n"
            + "Локаль: {{locale}}";
    }

    private static String base() {
        return "/api/v1/projects/" + PROJECT_ID
            + "/push-evaluators/" + EVALUATOR_CODE;
    }
}
