package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort.CommittableRow;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort.ImportJob;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetRevisionAllocator.Allocated;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.CreateItemCommand;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.CurrentDataset;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_CREATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PushDatasetImportCommitServiceTest {

    private static final String HASH = "a".repeat(64);
    private static final Instant NOW = Instant.parse("2026-09-23T07:00:00Z");

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void commitsAllValidatedRowsAtOneSuccessorRevision() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID importJobId = UUID.randomUUID();
        PushDatasetImportStagingPort staging = mock(
            PushDatasetImportStagingPort.class
        );
        PushDatasetTemporalMutationPort mutations = mock(
            PushDatasetTemporalMutationPort.class
        );
        PushDatasetRevisionAllocator revisions = mock(
            PushDatasetRevisionAllocator.class
        );
        PushDatasetAuditPort audit = mock(PushDatasetAuditPort.class);
        ImportJob ready = job(
            projectId,
            datasetId,
            importJobId,
            1,
            null,
            "READY_TO_COMMIT",
            2,
            0,
            null
        );
        ImportJob completed = job(
            projectId,
            datasetId,
            importJobId,
            1,
            2L,
            "COMPLETED",
            2,
            0,
            null
        );

        when(staging.lockForCommit(projectId, datasetId, importJobId))
            .thenReturn(Mono.just(ready));
        when(mutations.lockCurrent(projectId, datasetId))
            .thenReturn(Mono.just(dataset(projectId, datasetId, 1)));
        when(staging.hasCurrentItemKeyConflict(projectId, datasetId, importJobId))
            .thenReturn(Mono.just(false));
        when(revisions.allocate(any())).thenReturn(Mono.just(new Allocated(2, 1)));
        when(staging.listValidRows(projectId, datasetId, importJobId))
            .thenReturn(Flux.just(
                row(projectId, datasetId, importJobId, 1, "item-one"),
                row(projectId, datasetId, importJobId, 2, "item-two")
            ));
        when(mutations.appendItem(any())).thenReturn(Mono.empty());
        when(staging.completeCommit(
            projectId,
            datasetId,
            importJobId,
            2,
            2,
            NOW
        )).thenReturn(Mono.just(completed));
        when(audit.write(any())).thenReturn(Mono.empty());

        ImportJob result = service(
            projectId,
            staging,
            mutations,
            revisions,
            audit
        ).commit(
            projectId,
            datasetId,
            importJobId,
            "\"push-dataset-1\""
        ).block();

        assertThat(result).isEqualTo(completed);
        ArgumentCaptor<PushDatasetRevisionAllocator.AllocateCommand> allocation =
            ArgumentCaptor.forClass(PushDatasetRevisionAllocator.AllocateCommand.class);
        verify(revisions).allocate(allocation.capture());
        assertThat(allocation.getValue().expectedRevision()).isEqualTo(1);
        assertThat(allocation.getValue().updatedAt()).isEqualTo(NOW);
        ArgumentCaptor<CreateItemCommand> appended = ArgumentCaptor.forClass(
            CreateItemCommand.class
        );
        verify(mutations, times(2)).appendItem(appended.capture());
        assertThat(appended.getAllValues())
            .allSatisfy(command -> {
                assertThat(command.revision()).isEqualTo(2);
                assertThat(command.sourceType()).isEqualTo("IMPORT");
            });
        verify(staging).completeCommit(
            projectId,
            datasetId,
            importJobId,
            2,
            2,
            NOW
        );
        ArgumentCaptor<PushDatasetAuditPort.Mutation> auditMutation =
            ArgumentCaptor.forClass(PushDatasetAuditPort.Mutation.class);
        verify(audit).write(auditMutation.capture());
        assertThat(auditMutation.getValue().revision()).isEqualTo(2);
    }

    @Test
    void returnsTerminalCommitReceiptWithoutAllocatingAnotherRevision() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID importJobId = UUID.randomUUID();
        PushDatasetImportStagingPort staging = mock(
            PushDatasetImportStagingPort.class
        );
        PushDatasetTemporalMutationPort mutations = mock(
            PushDatasetTemporalMutationPort.class
        );
        PushDatasetRevisionAllocator revisions = mock(
            PushDatasetRevisionAllocator.class
        );
        PushDatasetAuditPort audit = mock(PushDatasetAuditPort.class);
        ImportJob completed = job(
            projectId,
            datasetId,
            importJobId,
            1,
            2L,
            "COMPLETED",
            2,
            0,
            null
        );
        when(staging.lockForCommit(projectId, datasetId, importJobId))
            .thenReturn(Mono.just(completed));

        ImportJob result = service(
            projectId,
            staging,
            mutations,
            revisions,
            audit
        ).commit(
            projectId,
            datasetId,
            importJobId,
            "\"push-dataset-1\""
        ).block();

        assertThat(result).isEqualTo(completed);
        verify(mutations, never()).lockCurrent(any(), any());
        verify(revisions, never()).allocate(any());
        verify(staging, never()).completeCommit(
            any(),
            any(),
            any(),
            any(Long.class),
            any(Long.class),
            any()
        );
        verify(audit, never()).write(any());
    }

    @Test
    void staleBasePersistsTerminalFailureWithoutSilentRebase() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID importJobId = UUID.randomUUID();
        PushDatasetImportStagingPort staging = mock(
            PushDatasetImportStagingPort.class
        );
        PushDatasetTemporalMutationPort mutations = mock(
            PushDatasetTemporalMutationPort.class
        );
        PushDatasetRevisionAllocator revisions = mock(
            PushDatasetRevisionAllocator.class
        );
        PushDatasetAuditPort audit = mock(PushDatasetAuditPort.class);
        ImportJob ready = job(
            projectId,
            datasetId,
            importJobId,
            1,
            null,
            "READY_TO_COMMIT",
            1,
            0,
            null
        );
        ImportJob failed = job(
            projectId,
            datasetId,
            importJobId,
            1,
            null,
            "FAILED",
            1,
            0,
            PushDatasetImportCommitService.BASE_REVISION_STALE
        );
        when(staging.lockForCommit(projectId, datasetId, importJobId))
            .thenReturn(Mono.just(ready));
        when(mutations.lockCurrent(projectId, datasetId))
            .thenReturn(Mono.just(dataset(projectId, datasetId, 2)));
        when(staging.fail(
            projectId,
            datasetId,
            importJobId,
            PushDatasetImportCommitService.BASE_REVISION_STALE,
            NOW
        )).thenReturn(Mono.just(failed));

        StepVerifier.create(service(
            projectId,
            staging,
            mutations,
            revisions,
            audit
        ).commit(
            projectId,
            datasetId,
            importJobId,
            "\"push-dataset-1\""
        )).expectErrorSatisfies(error -> {
            assertThat(error).isInstanceOf(PushQualityFailure.class);
            assertThat(((PushQualityFailure) error).code())
                .isEqualTo(PushDatasetImportCommitService.BASE_REVISION_STALE);
        }).verify();

        verify(staging).fail(
            projectId,
            datasetId,
            importJobId,
            PushDatasetImportCommitService.BASE_REVISION_STALE,
            NOW
        );
        verify(revisions, never()).allocate(any());
        verify(mutations, never()).appendItem(any());
        verify(audit, never()).write(any());
    }

    private PushDatasetImportCommitService service(
        UUID projectId,
        PushDatasetImportStagingPort staging,
        PushDatasetTemporalMutationPort mutations,
        PushDatasetRevisionAllocator revisions,
        PushDatasetAuditPort audit
    ) {
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        when(projects.requireProjectAccess(projectId)).thenReturn(Mono.just(
            new PushActor("commit-tester", Optional.of("commit-tester"), PushActor.TrustLevel.SERVER_INTERNAL)
        ));
        when(permissions.require(PUSH_QUALITY_DATASET_CREATE)).thenReturn(Mono.empty());
        return new PushDatasetImportCommitService(
            projects,
            permissions,
            staging,
            mutations,
            revisions,
            audit,
            Clock.fixed(NOW, ZoneOffset.UTC),
            immediateTransactions()
        );
    }

    private CurrentDataset dataset(
        UUID projectId,
        UUID datasetId,
        long currentRevision
    ) {
        var subject = new PushMessageEvaluatorDatasetSubjectAdapter().subjectSchema();
        return new CurrentDataset(
            projectId,
            datasetId,
            UUID.randomUUID(),
            currentRevision,
            "dataset-" + datasetId,
            "Dataset",
            "",
            DatasetPurpose.REGRESSION,
            DatasetStatus.ACTIVE,
            "DRAFT",
            subject.subjectType(),
            subject.adapterVersion(),
            subject.inputSchema(),
            subject.expectedOutputSchema(),
            subject.oracleSchema(),
            subject.metricSet(),
            mapper.createObjectNode(),
            mapper.createObjectNode(),
            mapper.createObjectNode(),
            null,
            null
        );
    }

    private CommittableRow row(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        int sourceRowNumber,
        String itemKey
    ) {
        ObjectNode input = mapper.createObjectNode();
        ObjectNode oracle = mapper.createObjectNode();
        return new CommittableRow(
            projectId,
            datasetId,
            importJobId,
            sourceRowNumber,
            itemKey,
            input,
            oracle,
            HASH,
            HASH
        );
    }

    private static ImportJob job(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        long baseRevision,
        Long committedRevision,
        String status,
        long validRows,
        long invalidRows,
        String failureCode
    ) {
        return new ImportJob(
            importJobId,
            projectId,
            datasetId,
            baseRevision,
            committedRevision,
            status,
            1,
            HASH,
            validRows + invalidRows,
            validRows,
            invalidRows,
            failureCode,
            null,
            NOW,
            NOW
        );
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static TransactionalOperator immediateTransactions() {
        TransactionalOperator operator = mock(TransactionalOperator.class);
        when(operator.transactional(any(Mono.class)))
            .thenAnswer(invocation -> invocation.getArgument(0));
        return operator;
    }
}
