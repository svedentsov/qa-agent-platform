package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_GOLDEN_CURATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PushGoldenAiAuthorityServiceTest {

    private static final UUID PROJECT = UUID.fromString(
        "77110000-0000-4000-8000-000000000001"
    );
    private static final UUID PROGRAM = UUID.fromString(
        "77110000-0000-4000-8000-000000000002"
    );
    private static final UUID DATASET = UUID.fromString(
        "77110000-0000-4000-8000-000000000003"
    );
    private static final UUID ACTOR = UUID.fromString(
        "77110000-0000-4000-8000-000000000004"
    );
    private static final Instant NOW = Instant.parse(
        "2026-09-06T12:00:00Z"
    );

    private PushProjectScopeAuthorizer projects;
    private PermissionDecisionService permissions;
    private PushGoldenDatasetPort datasets;
    private PushGoldenAiAuthorityPort authorities;
    private PushGoldenAiAuthorityService service;

    @BeforeEach
    void setUp() {
        projects = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        datasets = mock(PushGoldenDatasetPort.class);
        authorities = mock(PushGoldenAiAuthorityPort.class);
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(
            new PushActor(ACTOR.toString(), Optional.of("golden-operator"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(PUSH_QUALITY_GOLDEN_CURATE))
            .thenReturn(Mono.empty());
        service = new PushGoldenAiAuthorityService(
            projects, permissions, datasets, authorities,
            new ObjectMapper().findAndRegisterModules(),
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void configuresFiveDistinctAiPrincipalsAndFreezesRegistry() {
        var summary = dataset("DRAFT", 1);
        when(datasets.find(PROJECT, DATASET)).thenReturn(Mono.just(summary));
        when(authorities.configure(any())).thenAnswer(invocation -> {
            PushGoldenAiAuthorityPort.ConfigureAuthority command =
                invocation.getArgument(0);
            return Mono.just(new PushGoldenAiAuthorityPort.ConfiguredAuthority(
                PROJECT, DATASET, summary.evaluatorCode(), "AI_OPERATED",
                "f".repeat(64), command.principals(), 2, NOW, false
            ));
        });
        when(datasets.freezeRegistry(any())).thenAnswer(invocation -> {
            PushGoldenDatasetPort.FreezeRegistry command =
                invocation.getArgument(0);
            return Mono.just(new PushGoldenDatasetPort.FrozenRegistry(
                DATASET, PROJECT, summary.evaluatorCode(),
                "REGISTRY_FROZEN", 5, "e".repeat(64), "AI_OPERATED",
                "f".repeat(64), NOW, 3, NOW, false
            ));
        });

        StepVerifier.create(service.configureAndFreeze(
            PROJECT, DATASET, 1, true,
            "Пять изолированных машинных ролей для независимой разметки.",
            profiles(), "ai-authority-configure-key-0001", null
        )).assertNext(result -> {
            assertThat(result.authority().authorityModel())
                .isEqualTo("AI_OPERATED");
            assertThat(result.authority().principals()).hasSize(5);
            assertThat(result.registry().status())
                .isEqualTo("REGISTRY_FROZEN");
            assertThat(result.registry().authorityManifestHash())
                .isEqualTo("f".repeat(64));
        }).verifyComplete();

        var configure = ArgumentCaptor.forClass(
            PushGoldenAiAuthorityPort.ConfigureAuthority.class
        );
        verify(authorities).configure(configure.capture());
        assertThat(configure.getValue().authorityManifest().path(
            "assuranceModel"
        ).asText()).isEqualTo("INDEPENDENT_CONTROL");
        assertThat(configure.getValue().authorityManifest().path(
            "attestationStrength"
        ).asText()).isEqualTo("DECLARED");
        assertThat(configure.getValue().principals())
            .extracting(PushGoldenAiAuthorityPort.Principal::workflowRole)
            .containsExactly(
                "ADJUDICATOR", "CURATOR", "QA_LEAD",
                "REVIEWER_A", "REVIEWER_B"
            );
        assertThat(configure.getValue().principals())
            .extracting(PushGoldenAiAuthorityPort.Principal::principalUserId)
            .doesNotHaveDuplicates();

        var freeze = ArgumentCaptor.forClass(
            PushGoldenDatasetPort.FreezeRegistry.class
        );
        verify(datasets).freezeRegistry(freeze.capture());
        assertThat(freeze.getValue().participants())
            .allSatisfy(participant -> {
                assertThat(participant.principalType())
                    .isEqualTo("AI_AGENT");
                assertThat(participant.membershipId()).isNull();
                assertThat(participant.aiPrincipalGrantId()).isNotNull();
            });
        assertThat(freeze.getValue().registrySnapshot().path(
            "authorityModel"
        ).asText()).isEqualTo("AI_OPERATED");
        assertThat(freeze.getValue().aiExecution()).isNotNull();
        assertThat(freeze.getValue().aiExecution().principalGrantId())
            .isEqualTo(freeze.getValue().participants().stream()
                .filter(value -> "CURATOR".equals(value.role()))
                .findFirst().orElseThrow().aiPrincipalGrantId());
        assertThat(freeze.getValue().aiExecution().inputHash())
            .isEqualTo("f".repeat(64));
        assertThat(freeze.getValue().aiExecution().attestationStrength())
            .isEqualTo("DECLARED");
    }

    @Test
    void freezesFromRevisionReturnedByIdempotentAuthorityReplay() {
        var summary = dataset(
            "DRAFT", 2, "AI_OPERATED", "f".repeat(64)
        );
        when(datasets.find(PROJECT, DATASET)).thenReturn(Mono.just(summary));
        when(authorities.configure(any())).thenAnswer(invocation -> {
            PushGoldenAiAuthorityPort.ConfigureAuthority command =
                invocation.getArgument(0);
            return Mono.just(new PushGoldenAiAuthorityPort.ConfiguredAuthority(
                PROJECT, DATASET, summary.evaluatorCode(), "AI_OPERATED",
                "f".repeat(64), command.principals(), 2, NOW, true
            ));
        });
        when(datasets.freezeRegistry(any())).thenReturn(Mono.just(
            new PushGoldenDatasetPort.FrozenRegistry(
                DATASET, PROJECT, summary.evaluatorCode(),
                "REGISTRY_FROZEN", 5, "e".repeat(64), "AI_OPERATED",
                "f".repeat(64), NOW, 3, NOW, false
            )
        ));

        StepVerifier.create(service.configureAndFreeze(
            PROJECT, DATASET, 1, true,
            "Пять изолированных машинных ролей для независимой разметки.",
            profiles(), "ai-authority-configure-replay-key-0001", null
        )).assertNext(result -> {
            assertThat(result.authority().idempotentReplay()).isTrue();
            assertThat(result.authority().aggregateRevision()).isEqualTo(2);
            assertThat(result.registry().status())
                .isEqualTo("REGISTRY_FROZEN");
            assertThat(result.registry().aggregateRevision()).isEqualTo(3);
        }).verifyComplete();

        var configure = ArgumentCaptor.forClass(
            PushGoldenAiAuthorityPort.ConfigureAuthority.class
        );
        verify(authorities).configure(configure.capture());
        assertThat(configure.getValue().expectedDatasetRevision()).isEqualTo(1);

        var freeze = ArgumentCaptor.forClass(
            PushGoldenDatasetPort.FreezeRegistry.class
        );
        verify(datasets).freezeRegistry(freeze.capture());
        assertThat(freeze.getValue().expectedRevision()).isEqualTo(2);
    }

    @Test
    void rejectsConfigurationWithoutExplicitMachineReviewConfirmation() {
        assertThatThrownBy(() -> service.configureAndFreeze(
            PROJECT, DATASET, 1, false,
            "Пять изолированных машинных ролей для независимой разметки.",
            profiles(), "ai-authority-configure-key-0002", null
        )).isInstanceOf(PushQualityFailure.class)
            .satisfies(error -> assertThat(((PushQualityFailure) error).code())
                .isEqualTo("GOLDEN_AI_AUTHORITY_CONFIRMATION_REQUIRED"));

        verify(projects, never()).requireProjectAccess(PROJECT);
        verify(authorities, never()).configure(any());
    }

    @Test
    void rejectsReusedAgentProfileAcrossIndependentRoles() {
        List<PushGoldenAiAuthorityService.PrincipalProfile> invalid =
            List.of(
                profile("CURATOR", '1'),
                profile("REVIEWER_A", '2'),
                profile("REVIEWER_B", '2'),
                profile("ADJUDICATOR", '4'),
                profile("QA_LEAD", '5')
            );

        assertThatThrownBy(() -> service.configureAndFreeze(
            PROJECT, DATASET, 1, true,
            "Пять изолированных машинных ролей для независимой разметки.",
            invalid, "ai-authority-configure-key-0003", null
        )).isInstanceOf(PushQualityFailure.class)
            .satisfies(error -> assertThat(((PushQualityFailure) error).code())
                .isEqualTo("GOLDEN_AI_PRINCIPAL_ROSTER_INVALID"));

        verify(authorities, never()).configure(any());
        verify(datasets, never()).freezeRegistry(any());
    }

    private static List<PushGoldenAiAuthorityService.PrincipalProfile>
    profiles() {
        return List.of(
            profile("CURATOR", '1'),
            profile("REVIEWER_A", '2'),
            profile("REVIEWER_B", '3'),
            profile("ADJUDICATOR", '4'),
            profile("QA_LEAD", '5')
        );
    }

    private static PushGoldenAiAuthorityService.PrincipalProfile profile(
        String role,
        char marker
    ) {
        return new PushGoldenAiAuthorityService.PrincipalProfile(
            role, "LOCAL_AI_RUNTIME", "vendor-neutral-model-v1",
            String.valueOf(marker).repeat(64),
            "Exact technical role instruction for " + role + ".\r\nNo normalization."
        );
    }

    private static PushGoldenDatasetPort.DatasetSummary dataset(
        String status,
        long revision
    ) {
        return dataset(status, revision, "HUMAN_INDEPENDENT", null);
    }

    private static PushGoldenDatasetPort.DatasetSummary dataset(
        String status,
        long revision,
        String authorityModel,
        String authorityManifestHash
    ) {
        return new PushGoldenDatasetPort.DatasetSummary(
            DATASET,
            PROGRAM,
            UUID.randomUUID(),
            PROJECT,
            "TOV_MESSAGE_SPECIFICITY",
            UUID.randomUUID(),
            3,
            "a".repeat(64),
            "b".repeat(64),
            authorityModel,
            authorityManifestHash,
            status,
            null,
            0,
            0,
            0,
            120,
            600,
            0,
            "PASS",
            0,
            null,
            "UNKNOWN",
            null,
            null,
            null,
            null,
            null,
            revision,
            NOW
        );
    }
}
