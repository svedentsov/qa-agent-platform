package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.CheckType;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.PresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileFamilySummary;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfilePromptSnapshot;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .PublishedProfileBase;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ValidationState;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .PromptBinding;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts.AvailabilityStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts.ProfileVersionView;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts.PublishProfileCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts.VersionCommand;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptSource;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_PUBLISH;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushProfileLifecycleServiceTest {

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
    private static final Instant NOW =
            Instant.parse("2026-08-02T16:00:00Z");

    private PushProjectScopeAuthorizer projectAuthorizer;
    private PermissionDecisionService permissions;
    private PushProfileBuilderPort drafts;
    private PushProfileLifecyclePort lifecycle;
    private PushProfileBuilderCompiler compiler;
    private PushProfilePromptCompiler promptCompiler;
    private PushProfilePromptMaterialResolver promptMaterials;
    private PushProfileLifecycleService service;
    private List<ProfilePromptSnapshot> prompts;
    private ProfileDraft validDraft;

    @BeforeEach
    void setUp() {
        projectAuthorizer = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        drafts = mock(PushProfileBuilderPort.class);
        lifecycle = mock(PushProfileLifecyclePort.class);
        PushProfilePromptPort promptPort = mock(PushProfilePromptPort.class);
        compiler = new PushProfileBuilderCompiler(new ObjectMapper());
        promptCompiler = PushProfilePromptCompilerTest.compiler();
        promptMaterials = mock(PushProfilePromptMaterialResolver.class);
        when(promptPort.findCurrent(PROJECT_ID, DRAFT_ID))
                .thenReturn(Flux.empty());
        var resolver = new PushProfilePromptSnapshotResolver(
                promptPort,
                promptCompiler
        );
        service = new PushProfileLifecycleService(
                projectAuthorizer,
                permissions,
                drafts,
                lifecycle,
                compiler,
                resolver,
                promptMaterials,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        when(projectAuthorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.just(identity()));
        when(permissions.require(any())).thenReturn(Mono.empty());
        prompts = builtInPrompts();
        var form = compiler.preset(PresetCode.RECOMMENDED);
        validDraft = new ProfileDraft(
                DRAFT_ID,
                PROJECT_ID,
                FAMILY_ID,
                null,
                DraftStatus.DRAFT,
                4,
                form,
                ValidationState.VALID,
                List.of(),
                compiler.fingerprint(form, prompts),
                "owner-id",
                NOW,
                "owner-id",
                NOW
        );
    }

    @Test
    void publishesOnlyTheValidatedExactPromptBundle() {
        when(drafts.findDraft(PROJECT_ID, DRAFT_ID))
                .thenReturn(Mono.just(validDraft));
        when(lifecycle.publish(any())).thenAnswer(invocation -> {
            PublishProfileCommand command = invocation.getArgument(0);
            return Mono.just(view(command.compiledProfile().prompts()));
        });

        ProfileVersionView result = service.publish(
                PROJECT_ID,
                DRAFT_ID,
                "\"push-profile-draft-4\"",
                "publish-profile-request-1"
        ).block();

        assertThat(result).isNotNull();
        assertThat(result.prompts()).hasSize(5);
        ArgumentCaptor<PublishProfileCommand> captor =
                ArgumentCaptor.forClass(PublishProfileCommand.class);
        verify(lifecycle).publish(captor.capture());
        assertThat(captor.getValue().compiledProfile().configFingerprint())
                .isEqualTo(validDraft.configFingerprint());
        assertThat(captor.getValue().compiledProfile()
                .modelCapabilityProfile().toString())
                .doesNotContain(promptCompiler.builtInPrompt(
                        SemanticTaskType.CLAIM_EXTRACT
                ));
        assertThat(captor.getValue().idempotencyKeyHash())
                .matches("[0-9a-f]{64}");
        verify(permissions).require(PUSH_QUALITY_PROFILE_PUBLISH);
    }

    @Test
    void pagesVersionHistoryAfterDirectScopedFamilyLookup() {
        PushProfilePageWindow page = new PushProfilePageWindow(10, 20);
        when(drafts.familyExists(PROJECT_ID, FAMILY_ID))
                .thenReturn(Mono.just(true));
        when(lifecycle.listVersions(PROJECT_ID, FAMILY_ID, page))
                .thenReturn(Flux.just(view(prompts)));

        assertThat(service.versions(
                PROJECT_ID,
                FAMILY_ID,
                10,
                20
        ).collectList().block()).hasSize(1);
        verify(drafts).familyExists(PROJECT_ID, FAMILY_ID);
        verify(lifecycle).listVersions(PROJECT_ID, FAMILY_ID, page);

        assertThatThrownBy(() -> service.versions(
                PROJECT_ID,
                FAMILY_ID,
                0,
                0
        )).isInstanceOf(PushQualityFailure.class)
                .hasMessage("PROFILE_PAGE_INVALID");
    }

    @Test
    void returnsReadOnlyPublishedFormAndExactRawPrompts() {
        ProfileVersionView published = view(prompts);
        when(drafts.familyExists(PROJECT_ID, FAMILY_ID))
                .thenReturn(Mono.just(true));
        when(lifecycle.findVersion(PROJECT_ID, FAMILY_ID, 1))
                .thenReturn(Mono.just(published));
        when(drafts.findPublishedBase(PROJECT_ID, PROFILE_ID))
                .thenReturn(Mono.just(new PublishedProfileBase(
                        FAMILY_ID,
                        PROFILE_ID,
                        validDraft.form()
                )));
        when(promptMaterials.resolve(any(), any())).thenAnswer(invocation -> {
            PromptBinding binding = invocation.getArgument(1);
            String raw = promptCompiler.builtInPrompt(
                    binding.taskType(),
                    binding.builtInVersion(),
                    binding.promptDigest()
            );
            return Mono.just(new PushSemanticPromptEnvelopeFactory
                    .ProfileTaskInstruction(
                            binding.taskType(),
                            binding.versionBinding(),
                            raw,
                            binding.promptDigest()
                    ));
        });

        var detail = service.version(PROJECT_ID, FAMILY_ID, 1).block();

        assertThat(detail).isNotNull();
        assertThat(detail.contentAvailable()).isTrue();
        assertThat(detail.form()).isEqualTo(validDraft.form());
        assertThat(detail.prompts())
                .hasSize(5)
                .allSatisfy(prompt -> assertThat(prompt.promptText())
                        .isNotBlank());
        verify(permissions).require(PUSH_QUALITY_PROFILE_READ);
    }

    @Test
    void refusesPublicationWhenServerValidationIsNotCurrent() {
        ProfileDraft dirty = new ProfileDraft(
                validDraft.id(),
                validDraft.projectId(),
                validDraft.profileFamilyId(),
                null,
                DraftStatus.DRAFT,
                validDraft.revision(),
                validDraft.form(),
                ValidationState.DIRTY,
                List.of(),
                null,
                "owner-id",
                NOW,
                "owner-id",
                NOW
        );
        when(drafts.findDraft(PROJECT_ID, DRAFT_ID))
                .thenReturn(Mono.just(dirty));
        when(lifecycle.publish(any())).thenReturn(Mono.error(
                new PushQualityFailure(
                        PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                        "DRAFT_VALIDATION_REQUIRED"
                )
        ));

        assertThatThrownBy(() -> service.publish(
                PROJECT_ID,
                DRAFT_ID,
                "\"push-profile-draft-4\"",
                "publish-profile-request-2"
        ).block())
                .isInstanceOf(PushQualityFailure.class)
                .hasMessage("DRAFT_VALIDATION_REQUIRED");
    }

    @Test
    void sendsDefaultAndRetirementThroughIdempotentPublishCapability() {
        when(drafts.familyExists(PROJECT_ID, FAMILY_ID))
                .thenReturn(Mono.just(true));
        when(lifecycle.makeDefault(any())).thenReturn(Mono.just(view(prompts)));
        when(lifecycle.retire(any())).thenReturn(Mono.just(new ProfileVersionView(
                FAMILY_ID,
                PROFILE_ID,
                1,
                "Основной контроль push",
                "Описание",
                AvailabilityStatus.RETIRED,
                "push-evaluation-profile-v2",
                "b".repeat(64),
                validDraft.form().decision().aiMode(),
                false,
                true,
                prompts,
                "owner-id",
                NOW,
                "owner-id",
                NOW,
                "SUPERSEDED"
        )));

        service.makeDefault(
                PROJECT_ID,
                FAMILY_ID,
                1,
                "make-default-request-1"
        ).block();
        service.retire(
                PROJECT_ID,
                FAMILY_ID,
                1,
                "superseded",
                "retire-request-1"
        ).block();

        ArgumentCaptor<VersionCommand> defaultCommand =
                ArgumentCaptor.forClass(VersionCommand.class);
        ArgumentCaptor<VersionCommand> retireCommand =
                ArgumentCaptor.forClass(VersionCommand.class);
        verify(lifecycle).makeDefault(defaultCommand.capture());
        verify(lifecycle).retire(retireCommand.capture());
        assertThat(defaultCommand.getValue().actorId()).isEqualTo("owner-id");
        assertThat(retireCommand.getValue().reasonCode())
                .isEqualTo("SUPERSEDED");
        assertThat(retireCommand.getValue().requestFingerprint())
                .matches("[0-9a-f]{64}");
    }

    private List<ProfilePromptSnapshot> builtInPrompts() {
        return List.of(CheckType.values()).stream()
                .map(check -> {
                    SemanticTaskType task = SemanticTaskType.valueOf(
                            check.taskType()
                    );
                    String prompt = promptCompiler.builtInPrompt(task);
                    return new ProfilePromptSnapshot(
                            check,
                            PromptSource.BUILT_IN,
                            null,
                            null,
                            promptCompiler.builtInPromptVersion(task),
                            promptCompiler.digest(prompt),
                            PromptQualityState.NEEDS_CHECK,
                            promptCompiler.protection(task)
                    );
                })
                .toList();
    }

    private ProfileVersionView view(List<ProfilePromptSnapshot> bindings) {
        return new ProfileVersionView(
                FAMILY_ID,
                PROFILE_ID,
                1,
                "Основной контроль push",
                "Описание",
                AvailabilityStatus.PUBLISHED,
                "push-evaluation-profile-v2",
                validDraft == null
                        ? "b".repeat(64)
                        : validDraft.configFingerprint(),
                validDraft == null
                        ? com.svedentsov.qa.pushquality.domain
                        .PushProfileBuilderContracts.AiMode.ADVISORY
                        : validDraft.form().decision().aiMode(),
                false,
                true,
                bindings,
                "owner-id",
                NOW,
                null,
                null,
                null
        );
    }

    private ProfileFamilySummary family() {
        return new ProfileFamilySummary(
                FAMILY_ID,
                "Основной контроль push",
                "Описание",
                com.svedentsov.qa.pushquality.domain
                        .PushProfileBuilderContracts.FamilyStatus.PUBLISHED,
                1,
                PROFILE_ID,
                null,
                null,
                false,
                "Опубликованная версия доступна",
                NOW,
                "owner-id",
                0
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
}
