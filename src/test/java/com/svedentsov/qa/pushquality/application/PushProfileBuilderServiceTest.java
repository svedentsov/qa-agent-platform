package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.CheckType;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.AbandonDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.DecisionPolicy;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.PresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.PublishedProfileBase;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.UpdateDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ValidateDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ValidationState;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_EDIT;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushProfileBuilderServiceTest {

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
            Instant.parse("2026-08-02T15:00:00Z");

    private PushProjectScopeAuthorizer projectAuthorizer;
    private PermissionDecisionService permissions;
    private PushProfileBuilderPort drafts;
    private PushProfileBuilderCompiler compiler;
    private PushProfilePromptPort prompts;
    private PushProfilePromptSnapshotResolver promptSnapshots;
    private PushProfileBuilderService service;

    @BeforeEach
    void setUp() {
        projectAuthorizer = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        drafts = mock(PushProfileBuilderPort.class);
        compiler = new PushProfileBuilderCompiler(new ObjectMapper());
        prompts = mock(PushProfilePromptPort.class);
        when(prompts.findCurrent(any(), any())).thenReturn(Flux.empty());
        promptSnapshots = new PushProfilePromptSnapshotResolver(
                prompts,
                PushProfilePromptCompilerTest.compiler()
        );
        service = new PushProfileBuilderService(
                projectAuthorizer,
                permissions,
                drafts,
                compiler,
                promptSnapshots,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        when(projectAuthorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.just(identity()));
        when(permissions.require(any())).thenReturn(Mono.empty());
    }

    @Test
    void authorizesCatalogReadBeforeReturningServerOwnedOptions() {
        var catalog = service.catalog(PROJECT_ID).block();

        assertThat(catalog).isNotNull();
        assertThat(catalog.checks()).hasSize(5);
        verify(projectAuthorizer).requireProjectAccess(PROJECT_ID);
        verify(permissions).require(PUSH_QUALITY_PROFILE_READ);
    }

    @Test
    void forwardsOnlyValidatedBoundedCatalogWindows() {
        PushProfilePageWindow page = new PushProfilePageWindow(40, 80);
        when(drafts.listFamilies(PROJECT_ID, page)).thenReturn(Flux.empty());

        assertThat(service.families(PROJECT_ID, 40, 80).collectList().block())
                .isEmpty();
        verify(drafts).listFamilies(PROJECT_ID, page);
        verify(permissions).require(PUSH_QUALITY_PROFILE_READ);

        assertThatThrownBy(() -> service.families(PROJECT_ID, 201, 0))
                .isInstanceOf(PushQualityFailure.class)
                .hasMessage("PROFILE_PAGE_INVALID");
        assertThatThrownBy(() -> service.families(PROJECT_ID, 25, -1))
                .isInstanceOf(PushQualityFailure.class)
                .hasMessage("PROFILE_PAGE_INVALID");
    }

    @Test
    void createsPresetDraftWithHashedIdempotencyAndTrustedActor() {
        when(drafts.createDraft(any())).thenAnswer(invocation -> {
            var command = invocation.getArgument(
                    0,
                    com.svedentsov.qa.pushquality.domain
                            .PushProfileBuilderContracts.CreateDraftCommand.class
            );
            return Mono.just(new ProfileDraft(
                    command.draftId(),
                    command.projectId(),
                    command.profileFamilyId(),
                    command.baseProfileId(),
                    DraftStatus.DRAFT,
                    1,
                    command.form(),
                    ValidationState.DIRTY,
                    List.of(),
                    null,
                    command.actorId(),
                    command.occurredAt(),
                    command.actorId(),
                    command.occurredAt()
            ));
        });

        ProfileDraft created = service.createDraft(
                PROJECT_ID,
                PresetCode.PROMO,
                null,
                "profile-create-request-1"
        ).block();

        assertThat(created).isNotNull();
        assertThat(created.form().presetCode()).isEqualTo(PresetCode.PROMO);
        assertThat(created.createdBy()).isEqualTo("owner-id");
        ArgumentCaptor<com.svedentsov.qa.pushquality.domain
                .PushProfileBuilderContracts.CreateDraftCommand> captor =
                ArgumentCaptor.forClass(com.svedentsov.qa.pushquality.domain
                        .PushProfileBuilderContracts.CreateDraftCommand.class);
        verify(drafts).createDraft(captor.capture());
        assertThat(captor.getValue().idempotencyKeyHash())
                .matches("[0-9a-f]{64}")
                .doesNotContain("profile-create-request-1");
        verify(permissions).require(PUSH_QUALITY_PROFILE_EDIT);
    }

    @Test
    void clonesPublishedVersionIntoTheSameFamily() {
        ProfileForm form = compiler.preset(PresetCode.SERVICE);
        when(drafts.findPublishedBase(PROJECT_ID, PROFILE_ID))
                .thenReturn(Mono.just(new PublishedProfileBase(
                        FAMILY_ID,
                        PROFILE_ID,
                        form
                )));
        when(drafts.cloneDraft(any())).thenAnswer(invocation -> {
            var command = invocation.getArgument(
                    0,
                    com.svedentsov.qa.pushquality.domain
                            .PushProfileBuilderContracts.CreateDraftCommand.class
            );
            return Mono.just(new ProfileDraft(
                    command.draftId(),
                    command.projectId(),
                    command.profileFamilyId(),
                    command.baseProfileId(),
                    DraftStatus.DRAFT,
                    1,
                    command.form(),
                    ValidationState.DIRTY,
                    List.of(),
                    null,
                    command.actorId(),
                    command.occurredAt(),
                    command.actorId(),
                    command.occurredAt()
            ));
        });

        ProfileDraft cloned = service.createDraft(
                PROJECT_ID,
                PresetCode.RECOMMENDED,
                PROFILE_ID,
                "profile-clone-request-1"
        ).block();

        assertThat(cloned).isNotNull();
        assertThat(cloned.profileFamilyId()).isEqualTo(FAMILY_ID);
        assertThat(cloned.baseProfileId()).isEqualTo(PROFILE_ID);
        assertThat(cloned.form()).isEqualTo(form);
        verify(drafts).findPublishedBase(PROJECT_ID, PROFILE_ID);
        verify(drafts).cloneDraft(any());
    }

    @Test
    void abandonsDraftWithRevisionAndIdempotencyProtection() {
        ProfileForm form = compiler.preset(PresetCode.RECOMMENDED);
        when(drafts.findDraft(PROJECT_ID, DRAFT_ID))
                .thenReturn(Mono.just(draft(form, 3)));
        when(drafts.abandonDraft(any())).thenAnswer(invocation -> {
            AbandonDraftCommand command = invocation.getArgument(0);
            return Mono.just(new ProfileDraft(
                    DRAFT_ID,
                    PROJECT_ID,
                    FAMILY_ID,
                    null,
                    DraftStatus.ABANDONED,
                    command.expectedRevision() + 1,
                    form,
                    ValidationState.DIRTY,
                    List.of(),
                    null,
                    "owner-id",
                    NOW,
                    command.actorId(),
                    command.occurredAt()
            ));
        });

        ProfileDraft abandoned = service.abandonDraft(
                PROJECT_ID,
                DRAFT_ID,
                "\"push-profile-draft-3\"",
                "profile-abandon-request-1"
        ).block();

        assertThat(abandoned).isNotNull();
        assertThat(abandoned.status()).isEqualTo(DraftStatus.ABANDONED);
        ArgumentCaptor<AbandonDraftCommand> captor = ArgumentCaptor.forClass(
                AbandonDraftCommand.class
        );
        verify(drafts).abandonDraft(captor.capture());
        assertThat(captor.getValue().expectedRevision()).isEqualTo(3);
        assertThat(captor.getValue().idempotencyKeyHash())
                .matches("[0-9a-f]{64}");
        assertThat(captor.getValue().requestFingerprint())
                .matches("[0-9a-f]{64}");
    }

    @Test
    void validationPersistsFieldErrorsAgainstExactRevision() {
        ProfileForm valid = compiler.preset(PresetCode.RECOMMENDED);
        LinkedHashMap<CheckType, Integer> weights = new LinkedHashMap<>(
                valid.decision().weights()
        );
        weights.put(CheckType.CLAIMS, 5);
        ProfileForm invalid = new ProfileForm(
                valid.schemaVersion(),
                valid.name(),
                valid.description(),
                valid.presetCode(),
                valid.scope(),
                valid.allowances(),
                valid.checkStrictness(),
                new DecisionPolicy(
                        weights,
                        valid.decision().rowThreshold(),
                        valid.decision().batchThreshold(),
                        valid.decision().reaction(),
                        valid.decision().aiMode()
                )
        );
        when(drafts.findDraft(PROJECT_ID, DRAFT_ID))
                .thenReturn(Mono.just(draft(invalid, 3)));
        when(drafts.validateDraft(any())).thenAnswer(invocation -> {
            ValidateDraftCommand command = invocation.getArgument(0);
            return Mono.just(new ProfileDraft(
                    DRAFT_ID,
                    PROJECT_ID,
                    FAMILY_ID,
                    null,
                    DraftStatus.DRAFT,
                    4,
                    invalid,
                    command.validationState(),
                    command.issues(),
                    command.configFingerprint(),
                    "owner-id",
                    NOW,
                    "owner-id",
                    NOW
            ));
        });

        ProfileDraft checked = service.validateDraft(
                PROJECT_ID,
                DRAFT_ID,
                "\"push-profile-draft-3\"",
                "profile-validation-request-1"
        ).block();

        assertThat(checked).isNotNull();
        assertThat(checked.validationState())
                .isEqualTo(ValidationState.INVALID);
        assertThat(checked.validationIssues())
                .extracting(issue -> issue.code())
                .contains("WEIGHTS_MUST_TOTAL_100");
        assertThat(checked.configFingerprint()).isNull();
    }

    @Test
    void staleUpdateReturnsStableOptimisticConcurrencyFailure() {
        ProfileForm form = compiler.preset(PresetCode.RECOMMENDED);
        when(drafts.updateDraft(any(UpdateDraftCommand.class)))
                .thenReturn(Mono.empty());
        when(drafts.findDraft(PROJECT_ID, DRAFT_ID))
                .thenReturn(Mono.just(draft(form, 4)));

        assertThatThrownBy(() -> service.updateDraft(
                PROJECT_ID,
                DRAFT_ID,
                "\"push-profile-draft-3\"",
                form
        ).block())
                .isInstanceOf(PushQualityFailure.class)
                .hasMessage("DRAFT_VERSION_CONFLICT");
    }

    private static ProfileDraft draft(ProfileForm form, long revision) {
        return new ProfileDraft(
                DRAFT_ID,
                PROJECT_ID,
                FAMILY_ID,
                null,
                DraftStatus.DRAFT,
                revision,
                form,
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
}
