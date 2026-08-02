package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushProfileBuilderCompiler;
import com.svedentsov.qa.pushquality.application.PushProfileLifecycleService;
import com.svedentsov.qa.pushquality.application.PushProfilePromptCompiler;
import com.svedentsov.qa.pushquality.application.PushSemanticOutputSchemaRegistry;
import com.svedentsov.qa.pushquality.application.PushSemanticRubricRegistry;
import com.svedentsov.qa.pushquality.application.PushSemanticTaskContractRegistry;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.AiMode;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.CheckType;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfilePromptSnapshot;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.PresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts.AvailabilityStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts
        .ProfilePromptContentView;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts
        .ProfileVersionDetailView;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts.ProfileVersionView;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptSource;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushProfileLifecycleControllerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID FAMILY_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID DRAFT_ID = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "40000000-0000-0000-0000-000000000001"
    );

    private PushProfileLifecycleService service;
    private WebTestClient client;
    private ProfileVersionView version;

    @BeforeEach
    void setUp() {
        service = mock(PushProfileLifecycleService.class);
        client = WebTestClient.bindToController(
                new PushProfileLifecycleController(service)
        ).build();
        version = version();
    }

    @Test
    void publishesValidatedDraftWithConcurrencyAndIdempotencyHeaders() {
        when(service.publish(
                PROJECT_ID,
                DRAFT_ID,
                "\"push-profile-draft-4\"",
                "publish-request-1"
        )).thenReturn(Mono.just(version));

        client.post()
                .uri("/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-drafts/{draftId}"
                                + "/publish",
                        PROJECT_ID,
                        DRAFT_ID)
                .header(HttpHeaders.IF_MATCH, "\"push-profile-draft-4\"")
                .header("Idempotency-Key", "publish-request-1")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )
                .expectBody()
                .jsonPath("$.profileId").isEqualTo(PROFILE_ID.toString())
                .jsonPath("$.version").isEqualTo(1)
                .jsonPath("$.exactPromptLineage").isEqualTo(true)
                .jsonPath("$.prompts.length()").isEqualTo(5);

        verify(service).publish(
                PROJECT_ID,
                DRAFT_ID,
                "\"push-profile-draft-4\"",
                "publish-request-1"
        );
    }

    @Test
    void listsVersionHistoryAndExposesAvailability() {
        when(service.versions(PROJECT_ID, FAMILY_ID, 7, 14))
                .thenReturn(Flux.just(version));

        client.get()
                .uri("/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-families/{familyId}"
                                + "/versions?limit=7&offset=14",
                        PROJECT_ID,
                        FAMILY_ID)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].availabilityStatus")
                .isEqualTo("PUBLISHED")
                .jsonPath("$[0].configFingerprint")
                .isEqualTo("a".repeat(64));

        verify(service).versions(PROJECT_ID, FAMILY_ID, 7, 14);
    }

    @Test
    void returnsNoStoreReadOnlyVersionContent() {
        var form = new PushProfileBuilderCompiler(new ObjectMapper())
                .preset(PresetCode.RECOMMENDED);
        List<ProfilePromptContentView> promptContents = version.prompts()
                .stream()
                .map(prompt -> new ProfilePromptContentView(
                        prompt,
                        "Проверяй сообщение по правилам задачи "
                                + prompt.checkType().name()
                ))
                .toList();
        var detail = new ProfileVersionDetailView(
                version,
                true,
                null,
                form,
                promptContents
        );
        when(service.version(PROJECT_ID, FAMILY_ID, 1))
                .thenReturn(Mono.just(detail));

        client.get()
                .uri("/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-families/{familyId}"
                                + "/versions/{version}",
                        PROJECT_ID,
                        FAMILY_ID,
                        1)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )
                .expectBody()
                .jsonPath("$.contentAvailable").isEqualTo(true)
                .jsonPath("$.form.name").isNotEmpty()
                .jsonPath("$.prompts.length()").isEqualTo(5)
                .jsonPath("$.prompts[0].promptText").isNotEmpty();

        verify(service).version(PROJECT_ID, FAMILY_ID, 1);
    }

    @Test
    void routesDefaultAndRetirementAsSeparateCommands() {
        when(service.makeDefault(
                PROJECT_ID,
                FAMILY_ID,
                1,
                "default-request-1"
        )).thenReturn(Mono.just(version));
        when(service.retire(
                PROJECT_ID,
                FAMILY_ID,
                1,
                "SUPERSEDED",
                "retire-request-1"
        )).thenReturn(Mono.just(version));

        client.post()
                .uri("/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-families/{familyId}"
                                + "/versions/{version}/make-default",
                        PROJECT_ID,
                        FAMILY_ID,
                        1)
                .header("Idempotency-Key", "default-request-1")
                .exchange()
                .expectStatus().isOk();

        client.post()
                .uri("/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-families/{familyId}"
                                + "/versions/{version}/retire",
                        PROJECT_ID,
                        FAMILY_ID,
                        1)
                .header("Idempotency-Key", "retire-request-1")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("reasonCode", "SUPERSEDED"))
                .exchange()
                .expectStatus().isOk();

        verify(service).makeDefault(
                PROJECT_ID,
                FAMILY_ID,
                1,
                "default-request-1"
        );
        verify(service).retire(
                PROJECT_ID,
                FAMILY_ID,
                1,
                "SUPERSEDED",
                "retire-request-1"
        );
    }

    private static ProfileVersionView version() {
        PushProfilePromptCompiler prompts = new PushProfilePromptCompiler(
                new PushSemanticTaskContractRegistry(
                        new PushSemanticRubricRegistry(),
                        new PushSemanticOutputSchemaRegistry()
                )
        );
        List<ProfilePromptSnapshot> bindings =
                List.of(CheckType.values()).stream()
                        .map(check -> {
                            SemanticTaskType task = SemanticTaskType.valueOf(
                                    check.taskType()
                            );
                            String text = prompts.builtInPrompt(task);
                            return new ProfilePromptSnapshot(
                                    check,
                                    PromptSource.BUILT_IN,
                                    null,
                                    null,
                                    prompts.builtInPromptVersion(task),
                                    prompts.digest(text),
                                    PromptQualityState.NEEDS_CHECK,
                                    prompts.protection(task)
                            );
                        })
                        .toList();
        return new ProfileVersionView(
                FAMILY_ID,
                PROFILE_ID,
                1,
                "Основной контроль push",
                "Безопасная базовая настройка",
                AvailabilityStatus.PUBLISHED,
                "push-evaluation-profile-v2",
                "a".repeat(64),
                AiMode.ADVISORY,
                false,
                true,
                bindings,
                "owner-id",
                Instant.parse("2026-08-02T16:00:00Z"),
                null,
                null,
                null
        );
    }
}
