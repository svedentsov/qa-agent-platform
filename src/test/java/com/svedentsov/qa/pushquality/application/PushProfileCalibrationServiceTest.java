package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProfileCalibrationPort
        .StartCalibrationCommand;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .CheckType;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .PresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfilePromptSnapshot;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ValidationState;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CalibrationJobView;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .ExposureState;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .JobStatus;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptSource;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticVersionSnapshot;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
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

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROMPT_CALIBRATE;
import static com.svedentsov.qa.pushquality.domain
        .PushProfileCalibrationContracts.CONTRACT_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushProfileCalibrationServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID DRAFT_ID = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
    );
    private static final UUID FAMILY_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final Instant NOW =
            Instant.parse("2026-08-02T15:00:00Z");
    private static final String MODEL_FINGERPRINT = "a".repeat(64);
    private static final PushProfilePromptCompiler PROMPT_COMPILER =
            PushProfilePromptCompilerTest.compiler();
    private static final PushSemanticCalibrationCorpus CORPUS =
            new PushSemanticCalibrationCorpusGenerator(
                    new PushSemanticCalibrationOracle()
            ).generate();

    private PushProjectScopeAuthorizer projectAuthorizer;
    private PermissionDecisionService permissions;
    private PushProfileBuilderPort drafts;
    private PushProfilePromptSnapshotResolver promptSnapshots;
    private PushRowSemanticVersionPinProvider versions;
    private PushSemanticCalibrationCorpusGenerator corpora;
    private PushProfileCalibrationPort calibrations;
    private PushProfileCalibrationService service;

    @BeforeEach
    void setUp() {
        projectAuthorizer = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        drafts = mock(PushProfileBuilderPort.class);
        promptSnapshots = mock(PushProfilePromptSnapshotResolver.class);
        versions = mock(PushRowSemanticVersionPinProvider.class);
        corpora = mock(PushSemanticCalibrationCorpusGenerator.class);
        calibrations = mock(PushProfileCalibrationPort.class);
        service = new PushProfileCalibrationService(
                projectAuthorizer,
                permissions,
                drafts,
                promptSnapshots,
                versions,
                corpora,
                new PushProfileCalibrationFingerprintFactory(),
                calibrations,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        when(projectAuthorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.just(identity()));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
    }

    @Test
    void startsDevelopmentCheckForExactPromptAndRuntimeBinding() {
        when(drafts.findDraft(PROJECT_ID, DRAFT_ID))
                .thenReturn(Mono.just(draft(DraftStatus.DRAFT)));
        when(promptSnapshots.resolve(PROJECT_ID, draft(DraftStatus.DRAFT)))
                .thenReturn(Mono.just(List.of(claimsPrompt())));
        when(versions.capture()).thenReturn(Mono.just(runtime(
                MODEL_FINGERPRINT
        )));
        when(corpora.generate()).thenReturn(CORPUS);
        when(calibrations.start(any())).thenAnswer(invocation -> {
            StartCalibrationCommand command = invocation.getArgument(0);
            return Mono.just(queued(command));
        });

        CalibrationJobView job = service.startDevelopment(
                PROJECT_ID,
                DRAFT_ID,
                SemanticTaskType.CLAIM_EXTRACT,
                " development-check-1 "
        ).block();

        assertThat(job).isNotNull();
        assertThat(job.total()).isEqualTo(20);
        assertThat(job.modelRuntimeFingerprint())
                .isEqualTo(MODEL_FINGERPRINT);
        ArgumentCaptor<StartCalibrationCommand> captor =
                ArgumentCaptor.forClass(StartCalibrationCommand.class);
        verify(calibrations).start(captor.capture());
        StartCalibrationCommand command = captor.getValue();
        assertThat(command.prompt().taskType())
                .isEqualTo(SemanticTaskType.CLAIM_EXTRACT);
        assertThat(command.prompt().promptDigest())
                .isEqualTo(claimsPrompt().promptDigest());
        assertThat(command.idempotencyKeyHash()).matches("[0-9a-f]{64}");
        assertThat(command.idempotencyKeyHash())
                .doesNotContain("development-check-1");
        assertThat(command.taskFingerprint()).matches("[0-9a-f]{64}");
        assertThat(command.calibrationFingerprint())
                .matches("[0-9a-f]{64}");
        assertThat(command.actorId()).isEqualTo("owner-id");
        verify(permissions).require(PUSH_QUALITY_PROMPT_CALIBRATE);
    }

    @Test
    void rejectsUnavailableRuntimeWithoutCreatingQueueWork() {
        ProfileDraft draft = draft(DraftStatus.DRAFT);
        when(drafts.findDraft(PROJECT_ID, DRAFT_ID))
                .thenReturn(Mono.just(draft));
        when(promptSnapshots.resolve(PROJECT_ID, draft))
                .thenReturn(Mono.just(List.of(claimsPrompt())));
        when(versions.capture()).thenReturn(Mono.just(runtime(null)));

        assertThatThrownBy(() -> service.startAcceptance(
                PROJECT_ID,
                DRAFT_ID,
                SemanticTaskType.CLAIM_EXTRACT,
                "acceptance-check-1"
        ).block())
                .isInstanceOf(PushQualityFailure.class)
                .hasMessage("CALIBRATION_RUNTIME_UNAVAILABLE");

        verify(corpora, never()).generate();
        verify(calibrations, never()).start(any());
    }

    @Test
    void rejectsNonEditableDraftBeforeReadingPromptOrRuntime() {
        when(drafts.findDraft(PROJECT_ID, DRAFT_ID))
                .thenReturn(Mono.just(draft(DraftStatus.PUBLISHED)));

        assertThatThrownBy(() -> service.startDevelopment(
                PROJECT_ID,
                DRAFT_ID,
                SemanticTaskType.CLAIM_EXTRACT,
                "development-check-2"
        ).block())
                .isInstanceOf(PushQualityFailure.class)
                .hasMessage("PROFILE_DRAFT_NOT_EDITABLE");

        verify(promptSnapshots, never()).resolve(any(), any());
        verify(versions, never()).capture();
        verify(calibrations, never()).start(any());
    }

    @Test
    void readsJobsOnlyAfterProjectAndDraftChecks() {
        UUID jobId = UUID.fromString(
                "60000000-0000-0000-0000-000000000001"
        );
        ProfileDraft draft = draft(DraftStatus.DRAFT);
        when(drafts.findDraft(PROJECT_ID, DRAFT_ID))
                .thenReturn(Mono.just(draft));
        when(calibrations.list(
                PROJECT_ID,
                DRAFT_ID,
                SemanticTaskType.CLAIM_EXTRACT
        )).thenReturn(Flux.empty());
        when(calibrations.find(PROJECT_ID, DRAFT_ID, jobId))
                .thenReturn(Mono.empty());

        assertThat(service.list(
                PROJECT_ID,
                DRAFT_ID,
                SemanticTaskType.CLAIM_EXTRACT
        ).collectList().block()).isEmpty();
        assertThatThrownBy(() -> service.get(
                PROJECT_ID,
                DRAFT_ID,
                jobId
        ).block()).hasMessage("Push profile calibration job not found");

        verify(projectAuthorizer, times(2)).requireProjectAccess(PROJECT_ID);
        verify(drafts).findDraft(PROJECT_ID, DRAFT_ID);
        verify(calibrations).list(
                PROJECT_ID,
                DRAFT_ID,
                SemanticTaskType.CLAIM_EXTRACT
        );
    }

    private static ProfileDraft draft(DraftStatus status) {
        return new ProfileDraft(
                DRAFT_ID,
                PROJECT_ID,
                FAMILY_ID,
                null,
                status,
                7,
                new PushProfileBuilderCompiler(new ObjectMapper())
                        .preset(PresetCode.RECOMMENDED),
                ValidationState.DIRTY,
                List.of(),
                null,
                "owner-id",
                NOW,
                "owner-id",
                NOW
        );
    }

    private static ProfilePromptSnapshot claimsPrompt() {
        String rawPrompt = PROMPT_COMPILER.builtInPrompt(
                SemanticTaskType.CLAIM_EXTRACT
        );
        return new ProfilePromptSnapshot(
                CheckType.CLAIMS,
                PromptSource.BUILT_IN,
                null,
                null,
                PROMPT_COMPILER.builtInPromptVersion(
                        SemanticTaskType.CLAIM_EXTRACT
                ),
                PROMPT_COMPILER.digest(rawPrompt),
                PromptQualityState.NEEDS_CHECK,
                PROMPT_COMPILER.protection(SemanticTaskType.CLAIM_EXTRACT)
        );
    }

    private static SemanticVersionSnapshot runtime(String modelFingerprint) {
        if (modelFingerprint == null) {
            return new SemanticVersionSnapshot(
                    null,
                    null,
                    null,
                    null,
                    null,
                    "push-remediation-v1"
            );
        }
        return new SemanticVersionSnapshot(
                "prompt-set-v1",
                "rubric-registry-v1",
                "capability-profile-v1",
                modelFingerprint,
                "calibration-profile-v1",
                "push-remediation-v1"
        );
    }

    private static CalibrationJobView queued(
            StartCalibrationCommand command
    ) {
        return new CalibrationJobView(
                CONTRACT_VERSION,
                command.jobId(),
                command.projectId(),
                command.draftId(),
                command.draftRevision(),
                command.profileFamilyId(),
                command.kind(),
                JobStatus.QUEUED,
                command.prompt(),
                command.modelRuntimeFingerprint(),
                command.taskFingerprint(),
                command.calibrationFingerprint(),
                command.corpusVersion(),
                command.corpusManifestDigest(),
                command.oracleVersion(),
                command.locale(),
                ExposureState.NOT_APPLICABLE,
                0,
                command.total(),
                null,
                null,
                command.actorId(),
                command.requestedAt(),
                null,
                null,
                null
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
