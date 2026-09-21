package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.CreateDatasetRequest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Dataset;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.DatasetRevision;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_CREATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_EDIT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PushDatasetMutationServiceTest {

    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID DATASET_ID = UUID.randomUUID();
    private PushDatasetMutationService service;
    private PermissionDecisionService permissions;
    private PushDatasetMutationPort receipts;
    private PushDatasetService datasets;
    private PushDatasetTestRunService revisions;
    private PushDatasetAuditPort audit;

    @BeforeEach
    void setUp() {
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        receipts = mock(PushDatasetMutationPort.class);
        datasets = mock(PushDatasetService.class);
        revisions = mock(PushDatasetTestRunService.class);
        PushDatasetReadyRevisionFreezeService readyRevisionFreezer =
            mock(PushDatasetReadyRevisionFreezeService.class);
        audit = mock(PushDatasetAuditPort.class);
        when(projects.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
            new PushActor("owner-id", Optional.of("owner"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(audit.write(any())).thenReturn(Mono.empty());
        service = new PushDatasetMutationService(
            projects, permissions, receipts, datasets, revisions,
            readyRevisionFreezer,
            audit,
            new ObjectMapper().findAndRegisterModules()
        );
    }

    @Test
    void datasetCreationRequiresDatasetCreate() {
        Dataset result = dataset();
        when(receipts.execute(any(), eq(Dataset.class), any()))
            .thenReturn(Mono.just(result));

        StepVerifier.create(service.createDataset(
                PROJECT_ID,
                "create-dataset-1",
                new CreateDatasetRequest("Dataset", "", DatasetPurpose.REGRESSION)
            ))
            .expectNext(result)
            .verifyComplete();

        verify(permissions).require(PUSH_QUALITY_DATASET_CREATE);
        verify(permissions, never()).require("PUSH_QUALITY_PROFILE_EDIT");
    }

    @Test
    void revisionCreationRequiresDatasetEdit() {
        DatasetRevision result = new DatasetRevision(
            UUID.randomUUID(), PROJECT_ID, DATASET_ID, 1, 4,
            DatasetPurpose.REGRESSION, 1, "a".repeat(64), null, null,
            com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ContaminationStatus.UNKNOWN,
            null, "owner-id", Instant.parse("2026-09-20T00:00:00Z")
        );
        when(receipts.execute(any(), eq(DatasetRevision.class), any()))
            .thenReturn(Mono.just(result));

        StepVerifier.create(service.createRevision(
                PROJECT_ID, DATASET_ID, "create-revision-1", "\"push-dataset-4\""
            ))
            .expectNext(result)
            .verifyComplete();

        verify(permissions).require(PUSH_QUALITY_DATASET_EDIT);
        verify(permissions, never()).require("PUSH_QUALITY_PROFILE_EDIT");
    }

    @Test
    void revisionCreationWritesContentMinimizedRevisionAuditInsideIdempotentMutation() {
        DatasetRevision result = new DatasetRevision(
            UUID.randomUUID(), PROJECT_ID, DATASET_ID, 2, 7,
            DatasetPurpose.HELD_OUT, 9, "a".repeat(64), null, null,
            com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ContaminationStatus.UNKNOWN,
            null, "owner-id", Instant.parse("2026-09-20T00:00:00Z")
        );
        when(revisions.createRevision(PROJECT_ID, DATASET_ID, "\"push-dataset-7\""))
            .thenReturn(Mono.just(result));
        when(receipts.execute(any(), eq(DatasetRevision.class), any())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Supplier<Mono<DatasetRevision>> mutation = invocation.getArgument(2);
            return mutation.get();
        });

        StepVerifier.create(service.createRevision(
                PROJECT_ID, DATASET_ID, "create-revision-2", "\"push-dataset-7\""
            ))
            .expectNext(result)
            .verifyComplete();

        ArgumentCaptor<PushDatasetAuditPort.Mutation> auditMutation = ArgumentCaptor.forClass(
            PushDatasetAuditPort.Mutation.class
        );
        verify(audit).write(auditMutation.capture());
        assertThat(auditMutation.getValue()).isEqualTo(
            PushDatasetAuditPort.RevisionMutation.created(result)
        );
    }

    private static Dataset dataset() {
        Instant now = Instant.parse("2026-09-20T00:00:00Z");
        return new Dataset(
            DATASET_ID, PROJECT_ID, "Dataset", "", DatasetPurpose.REGRESSION,
            DatasetStatus.ACTIVE, 4, 0, 0, now, now
        );
    }
}
