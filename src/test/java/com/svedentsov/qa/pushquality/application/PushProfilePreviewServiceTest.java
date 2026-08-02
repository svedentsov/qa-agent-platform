package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application
        .PushProfilePreviewArtifactPort.StoredPreviewArtifact;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .PresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ValidationState;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .PreviewMode;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .PreviewRequest;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_EDIT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushProfilePreviewServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID DRAFT_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID FAMILY_ID = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
    );
    private static final Instant NOW =
            Instant.parse("2026-08-02T15:00:00Z");

    private PushProjectScopeAuthorizer projectAuthorizer;
    private PermissionDecisionService permissions;
    private PushProfileBuilderPort drafts;
    private PushProfilePreviewArtifactPort artifacts;
    private PushProfilePreviewPort previews;
    private PushProfilePreviewService service;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        projectAuthorizer = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        drafts = mock(PushProfileBuilderPort.class);
        artifacts = mock(PushProfilePreviewArtifactPort.class);
        previews = mock(PushProfilePreviewPort.class);
        objectMapper = new ObjectMapper().findAndRegisterModules();
        PushProfileBuilderCompiler compiler =
                new PushProfileBuilderCompiler(objectMapper);
        service = new PushProfilePreviewService(
                projectAuthorizer,
                permissions,
                drafts,
                compiler,
                new PushProfilePreviewCatalog(),
                new PushProfilePreviewEvaluator(
                        new PushDeterministicRuleEngine(List.of())
                ),
                new PushProfilePreviewPayloadCodec(),
                artifacts,
                previews,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        when(projectAuthorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.just(identity()));
        when(permissions.require(any())).thenReturn(Mono.empty());
        when(drafts.findDraft(PROJECT_ID, DRAFT_ID))
                .thenReturn(Mono.just(draft(compiler)));
    }

    @Test
    void privatePreviewUsesEncryptedBoundaryDeletesInputAndReturnsNoSource()
            throws Exception {
        AtomicReference<byte[]> storedPayload = new AtomicReference<>();
        when(artifacts.store(any(), any())).thenAnswer(invocation -> {
            var coordinate = invocation.getArgument(
                    0,
                    PushProfilePreviewArtifactPort
                            .PreviewArtifactCoordinate.class
            );
            byte[] payload = invocation.getArgument(1, byte[].class).clone();
            storedPayload.set(payload);
            return Mono.just(new StoredPreviewArtifact(
                    coordinate.locator(),
                    sha256(payload),
                    payload.length
            ));
        });
        when(artifacts.read(any(), any())).thenAnswer(invocation ->
                Mono.just(storedPayload.get().clone()));
        when(artifacts.delete(any(), any())).thenReturn(Mono.empty());
        when(previews.reserve(any())).thenAnswer(invocation -> {
            PushProfilePreviewPort.StartPreviewCommand command =
                    invocation.getArgument(0);
            return Mono.just(new PushProfilePreviewPort.PreviewReservation(
                    command.previewId(),
                    true,
                    PushProfilePreviewPort.LifecycleStatus.PROCESSING,
                    null
            ));
        });
        when(previews.complete(any())).thenAnswer(invocation -> {
            PushProfilePreviewPort.CompletePreviewCommand command =
                    invocation.getArgument(0);
            return Mono.just(command.result());
        });

        var result = service.preview(
                PROJECT_ID,
                DRAFT_ID,
                "\"push-profile-draft-7\"",
                "private-preview-request-1",
                new PreviewRequest(
                        PreviewMode.PRIVATE,
                        null,
                        "Приватный заголовок",
                        "Приватное описание"
                )
        ).block();

        assertThat(result).isNotNull();
        assertThat(result.mode()).isEqualTo(PreviewMode.PRIVATE);
        assertThat(result.source()).isNull();
        assertThat(result.privateInput()).isNotNull();
        assertThat(result.privateInput().encrypted()).isTrue();
        assertThat(result.privateInput().deletedAt()).isEqualTo(NOW);
        assertThat(objectMapper.writeValueAsString(result))
                .doesNotContain("Приватный заголовок")
                .doesNotContain("Приватное описание");
        verify(permissions).require(PUSH_QUALITY_PROFILE_EDIT);
        verify(artifacts).delete(any(), any());

        ArgumentCaptor<PushProfilePreviewPort.StartPreviewCommand> start =
                ArgumentCaptor.forClass(
                        PushProfilePreviewPort.StartPreviewCommand.class
                );
        verify(previews).reserve(start.capture());
        assertThat(start.getValue().artifact().plaintextSha256())
                .matches("[0-9a-f]{64}");
        assertThat(start.getValue().toString())
                .doesNotContain("Приватный заголовок")
                .doesNotContain("Приватное описание");

        ArgumentCaptor<PushProfilePreviewPort.CompletePreviewCommand> done =
                ArgumentCaptor.forClass(
                        PushProfilePreviewPort.CompletePreviewCommand.class
                );
        verify(previews).complete(done.capture());
        assertThat(done.getValue().inputDeletedAt()).isEqualTo(NOW);
    }

    @Test
    void exposesOnlyTheVersionedServerOwnedSyntheticCatalog() {
        var result = service.catalog(PROJECT_ID, DRAFT_ID).block();

        assertThat(result).isNotNull();
        assertThat(result.catalogVersion())
                .isEqualTo("push-profile-preview-catalog-v1");
        assertThat(result.examples())
                .extracting(example -> example.id())
                .containsExactly(
                        "promo-deadline",
                        "service-status",
                        "winback-pressure"
                );
        assertThat(result.draftRevision()).isEqualTo(7);
    }

    private static ProfileDraft draft(
            PushProfileBuilderCompiler compiler
    ) {
        return new ProfileDraft(
                DRAFT_ID,
                PROJECT_ID,
                FAMILY_ID,
                null,
                DraftStatus.DRAFT,
                7,
                compiler.preset(PresetCode.RECOMMENDED),
                ValidationState.DIRTY,
                List.of(),
                null,
                "owner-id",
                NOW,
                "owner-id",
                NOW
        );
    }

    private static RequestIdentity identity() {
        return RequestIdentity.authenticated(
                "owner",
                "owner-id",
                List.of("USER"),
                List.of(),
                List.of(PROJECT_ID.toString()),
                List.of()
        );
    }

    private static String sha256(byte[] value) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value)
        );
    }
}
