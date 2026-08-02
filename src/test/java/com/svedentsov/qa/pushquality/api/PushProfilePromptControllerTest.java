package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushProfilePromptCompiler;
import com.svedentsov.qa.pushquality.application.PushProfilePromptService;
import com.svedentsov.qa.pushquality.application
        .PushSemanticOutputSchemaRegistry;
import com.svedentsov.qa.pushquality.application.PushSemanticRubricRegistry;
import com.svedentsov.qa.pushquality.application
        .PushSemanticTaskContractRegistry;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptBaseline;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptDraftView;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptSource;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushProfilePromptControllerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID FAMILY_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID DRAFT_ID = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
    );

    private PushProfilePromptService service;
    private PushProfilePromptCompiler compiler;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        service = mock(PushProfilePromptService.class);
        compiler = new PushProfilePromptCompiler(
                new PushSemanticTaskContractRegistry(
                        new PushSemanticRubricRegistry(),
                        new PushSemanticOutputSchemaRegistry()
                )
        );
        client = WebTestClient.bindToController(
                new PushProfilePromptController(service)
        ).build();
    }

    @Test
    void getsRawPromptWithProtectionMetadataAndDraftEtag() {
        PromptDraftView prompt = prompt(4, "Проверь {{title}}.");
        when(service.getPrompt(
                PROJECT_ID,
                DRAFT_ID,
                SemanticTaskType.CLAIM_EXTRACT
        )).thenReturn(Mono.just(prompt));

        client.get()
                .uri(uri())
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(
                        HttpHeaders.ETAG,
                        "\"push-profile-draft-4\""
                )
                .expectHeader().valueEquals(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )
                .expectBody()
                .jsonPath("$.taskType").isEqualTo("CLAIM_EXTRACT")
                .jsonPath("$.promptText").isEqualTo("Проверь {{title}}.")
                .jsonPath("$.baseline.promptText")
                .isEqualTo("Проверь {{title}}.")
                .jsonPath("$.compiledPrompt")
                .isEqualTo(compiler.compiledPrompt(
                        SemanticTaskType.CLAIM_EXTRACT,
                        "Проверь {{title}}."
                ))
                .jsonPath("$.protection.allowedVariables.length()")
                .isEqualTo(4)
                .jsonPath("$.protection.immutableRules.length()")
                .isEqualTo(4);
    }

    @Test
    void updatesOnlyPlainTextPromptUsingIfMatch() {
        String promptText = "Проверь {{title}} и {{description}}.";
        PromptDraftView prompt = prompt(5, promptText);
        when(service.updatePrompt(
                PROJECT_ID,
                DRAFT_ID,
                SemanticTaskType.CLAIM_EXTRACT,
                "\"push-profile-draft-4\"",
                promptText
        )).thenReturn(Mono.just(prompt));

        client.put()
                .uri(uri())
                .header(HttpHeaders.IF_MATCH, "\"push-profile-draft-4\"")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("promptText", promptText))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(
                        HttpHeaders.ETAG,
                        "\"push-profile-draft-5\""
                )
                .expectBody()
                .jsonPath("$.draftRevision").isEqualTo(5)
                .jsonPath("$.promptText").isEqualTo(promptText);

        verify(service).updatePrompt(
                PROJECT_ID,
                DRAFT_ID,
                SemanticTaskType.CLAIM_EXTRACT,
                "\"push-profile-draft-4\"",
                promptText
        );
    }

    private String uri() {
        return "/api/v1/projects/" + PROJECT_ID
                + "/push-evaluation-profile-drafts/" + DRAFT_ID
                + "/semantic-tasks/CLAIM_EXTRACT/prompt";
    }

    private PromptDraftView prompt(long revision, String promptText) {
        return new PromptDraftView(
                DRAFT_ID,
                FAMILY_ID,
                SemanticTaskType.CLAIM_EXTRACT,
                revision,
                UUID.fromString(
                        "40000000-0000-0000-0000-000000000001"
                ),
                1,
                null,
                PromptSource.DRAFT_VERSION,
                promptText,
                compiler.digest(promptText),
                PromptQualityState.NEEDS_CHECK,
                List.of(),
                compiler.protection(SemanticTaskType.CLAIM_EXTRACT),
                new PromptBaseline(
                        UUID.fromString(
                                "50000000-0000-0000-0000-000000000001"
                        ),
                        PromptSource.DRAFT_VERSION,
                        UUID.fromString(
                                "40000000-0000-0000-0000-000000000001"
                        ),
                        1,
                        null,
                        promptText,
                        compiler.digest(promptText)
                ),
                compiler.compiledPrompt(
                        SemanticTaskType.CLAIM_EXTRACT,
                        promptText
                ),
                "owner-id",
                Instant.parse("2026-08-02T15:00:00Z")
        );
    }
}
