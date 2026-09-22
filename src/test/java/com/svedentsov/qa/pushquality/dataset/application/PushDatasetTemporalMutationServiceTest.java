package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetRevisionAllocator.Allocated;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetRevisionAllocator.Stale;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.CurrentDataset;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.CurrentItem;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.ItemReviewFacts;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.ItemRevisionCommand;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.ItemLifecycle;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.AdjudicationState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.ItemPatch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_EDIT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class PushDatasetTemporalMutationServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "24000000-0000-4000-8000-000000000001"
    );
    private static final UUID DATASET_ID = UUID.fromString(
        "24000000-0000-4000-8000-000000000002"
    );
    private static final UUID ITEM_ID = UUID.fromString(
        "24000000-0000-4000-8000-000000000003"
    );
    private static final Instant NOW = Instant.parse("2026-09-23T03:00:00Z");
    private static final TransactionalOperator PASSTHROUGH = new TransactionalOperator() {
        @Override
        public <T> Flux<T> execute(
            org.springframework.transaction.reactive.TransactionCallback<T> callback
        ) {
            return Flux.from(callback.doInTransaction(null));
        }
    };

    private final ObjectMapper mapper = new ObjectMapper();
    private PushProjectScopeAuthorizer projects;
    private PermissionDecisionService permissions;
    private PushDatasetTemporalMutationPort mutations;
    private PushDatasetRevisionAllocator allocator;
    private PushDatasetAuditPort audit;
    private PushDatasetTemporalMutationService service;

    @BeforeEach
    void setUp() {
        projects = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        mutations = mock(PushDatasetTemporalMutationPort.class);
        allocator = mock(PushDatasetRevisionAllocator.class);
        audit = mock(PushDatasetAuditPort.class);
        when(projects.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
            new PushActor("writer-id", Optional.of("writer"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(audit.write(any())).thenReturn(Mono.empty());
        VersionedDatasetSubjectAdapterRegistry subjects =
            new VersionedDatasetSubjectAdapterRegistry(List.of(
                new PushMessageEvaluatorDatasetSubjectAdapter()
            ));
        PushDatasetItemCanonicalizationService canonicalizer =
            new PushDatasetItemCanonicalizationService(
                subjects,
                code -> Mono.just(true),
                mapper
            );
        service = new PushDatasetTemporalMutationService(
            projects,
            permissions,
            mutations,
            allocator,
            subjects,
            canonicalizer,
            audit,
            Clock.fixed(NOW, ZoneOffset.UTC),
            PASSTHROUGH
        );
    }

    @Test
    void triStatePatchPreservesOmittedFieldsAndClearsOnlyNullableMembers() {
        CurrentDataset dataset = dataset();
        CurrentItem before = item();
        when(mutations.lockCurrent(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(dataset)
        );
        when(mutations.lockCurrentItem(
            PROJECT_ID,
            DATASET_ID,
            ITEM_ID,
            4
        )).thenReturn(Mono.just(before));
        when(allocator.allocate(any())).thenReturn(Mono.just(new Allocated(5, 1)));
        when(mutations.appendItemRevision(any())).thenReturn(Mono.empty());

        ObjectNode inputPatch = mapper.createObjectNode();
        inputPatch.putNull("insightTitle");
        inputPatch.putNull("insightDescription");
        ObjectNode expectationPatch = mapper.createObjectNode();
        expectationPatch.putNull("expectedScore");
        expectationPatch.putNull("rationale");
        ArrayNode expectations = mapper.createArrayNode();
        expectations.add(expectationPatch);
        ObjectNode expectedResultPatch = mapper.createObjectNode();
        expectedResultPatch.set("evaluatorExpectations", expectations);
        ObjectNode fields = mapper.createObjectNode();
        fields.set("input", inputPatch);
        fields.set("expectedResult", expectedResultPatch);

        StepVerifier.create(service.patchItem(
                PROJECT_ID,
                DATASET_ID,
                ITEM_ID,
                "\"push-dataset-4\"",
                new ItemPatch(fields)
            ))
            .assertNext(result -> {
                assertThat(result.datasetId()).isEqualTo(DATASET_ID);
                assertThat(result.itemId()).isEqualTo(ITEM_ID);
                assertThat(result.revision()).isEqualTo(5);
                assertThat(result.etag()).isEqualTo("\"push-dataset-5\"");
            })
            .verifyComplete();

        ArgumentCaptor<ItemRevisionCommand> command =
            ArgumentCaptor.forClass(ItemRevisionCommand.class);
        verify(mutations).appendItemRevision(command.capture());
        assertThat(command.getValue().input().path("title").asText())
            .isEqualTo(before.input().path("title").asText());
        assertThat(command.getValue().input().path("body").asText())
            .isEqualTo(before.input().path("body").asText());
        assertThat(command.getValue().input().has("insightTitle")).isFalse();
        assertThat(command.getValue().input().has("insightDescription")).isFalse();
        JsonNode expectation = command.getValue().expectedResult()
            .path("evaluatorExpectations")
            .get(0);
        assertThat(expectation.path("evaluatorCode").asText()).isEqualTo("ALPHA");
        assertThat(expectation.path("expectedDecision").asText()).isEqualTo("PASS");
        assertThat(expectation.path("expectedFindingCodes").isArray()).isTrue();
        assertThat(expectation.has("expectedScore")).isFalse();
        assertThat(expectation.has("rationale")).isFalse();
        verify(permissions).require(PUSH_QUALITY_DATASET_EDIT);
        verify(audit).write(argThat(event ->
            event instanceof PushDatasetAuditPort.ItemMutation item
                && item.operation() == PushDatasetAuditPort.Operation.UPDATED
                && item.revision() == 5
        ));
    }

    @Test
    void archiveAndRestoreDatasetCreateSuccessiveTemporalLifecycleFacts() {
        CurrentDataset active = dataset();
        CurrentDataset archived = dataset(DatasetStatus.ARCHIVED, 5);
        when(mutations.lockCurrent(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(active),
            Mono.just(archived)
        );
        when(allocator.allocate(any())).thenReturn(
            Mono.just(new Allocated(5, 1)),
            Mono.just(new Allocated(6, 2))
        );
        when(mutations.appendDescriptor(any())).thenReturn(Mono.empty());

        StepVerifier.create(service.archiveDataset(
                PROJECT_ID,
                DATASET_ID,
                "\"push-dataset-4\""
            ))
            .assertNext(result -> {
                assertThat(result.revision()).isEqualTo(5);
                assertThat(result.lifecycle()).isEqualTo(DatasetStatus.ARCHIVED);
                assertThat(result.etag()).isEqualTo("\"push-dataset-5\"");
            })
            .verifyComplete();
        StepVerifier.create(service.restoreDataset(
                PROJECT_ID,
                DATASET_ID,
                "\"push-dataset-5\""
            ))
            .assertNext(result -> {
                assertThat(result.revision()).isEqualTo(6);
                assertThat(result.lifecycle()).isEqualTo(DatasetStatus.ACTIVE);
                assertThat(result.etag()).isEqualTo("\"push-dataset-6\"");
            })
            .verifyComplete();

        ArgumentCaptor<PushDatasetTemporalMutationPort.DescriptorRevisionCommand>
            commands = ArgumentCaptor.forClass(
            PushDatasetTemporalMutationPort.DescriptorRevisionCommand.class
        );
        verify(mutations, times(2)).appendDescriptor(commands.capture());
        assertThat(commands.getAllValues())
            .extracting(command -> command.lifecycle() + ":" + command.changeType())
            .containsExactly("ARCHIVED:ARCHIVE", "ACTIVE:RESTORE");
        ArgumentCaptor<PushDatasetAuditPort.Mutation> events =
            ArgumentCaptor.forClass(PushDatasetAuditPort.Mutation.class);
        verify(audit, times(2)).write(events.capture());
        assertThat(events.getAllValues())
            .extracting(PushDatasetAuditPort.Mutation::operation)
            .containsExactly(
                PushDatasetAuditPort.Operation.ARCHIVED,
                PushDatasetAuditPort.Operation.RESTORED
            );
    }

    @Test
    void archiveAndRestoreItemCreateSuccessiveTemporalLifecycleFacts() {
        CurrentDataset atFour = dataset();
        CurrentDataset atFive = dataset(DatasetStatus.ACTIVE, 5);
        CurrentItem active = item();
        CurrentItem archived = item(ItemLifecycle.ARCHIVED);
        when(mutations.lockCurrent(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(atFour),
            Mono.just(atFive)
        );
        when(mutations.lockCurrentItem(PROJECT_ID, DATASET_ID, ITEM_ID, 4))
            .thenReturn(Mono.just(active));
        when(mutations.lockCurrentItem(PROJECT_ID, DATASET_ID, ITEM_ID, 5))
            .thenReturn(Mono.just(archived));
        when(allocator.allocate(any())).thenReturn(
            Mono.just(new Allocated(5, 1)),
            Mono.just(new Allocated(6, 2))
        );
        when(mutations.appendItemRevision(any())).thenReturn(Mono.empty());

        StepVerifier.create(service.archiveItem(
                PROJECT_ID,
                DATASET_ID,
                ITEM_ID,
                "\"push-dataset-4\""
            ))
            .assertNext(result -> {
                assertThat(result.revision()).isEqualTo(5);
                assertThat(result.lifecycle()).isEqualTo(ItemLifecycle.ARCHIVED);
            })
            .verifyComplete();
        StepVerifier.create(service.restoreItem(
                PROJECT_ID,
                DATASET_ID,
                ITEM_ID,
                "\"push-dataset-5\""
            ))
            .assertNext(result -> {
                assertThat(result.revision()).isEqualTo(6);
                assertThat(result.lifecycle()).isEqualTo(ItemLifecycle.ACTIVE);
            })
            .verifyComplete();

        ArgumentCaptor<ItemRevisionCommand> commands =
            ArgumentCaptor.forClass(ItemRevisionCommand.class);
        verify(mutations, times(2)).appendItemRevision(commands.capture());
        assertThat(commands.getAllValues())
            .extracting(command -> command.lifecycle() + ":" + command.changeType())
            .containsExactly("ARCHIVED:ARCHIVE", "ACTIVE:RESTORE");
        ArgumentCaptor<PushDatasetAuditPort.Mutation> events =
            ArgumentCaptor.forClass(PushDatasetAuditPort.Mutation.class);
        verify(audit, times(2)).write(events.capture());
        assertThat(events.getAllValues())
            .extracting(PushDatasetAuditPort.Mutation::operation)
            .containsExactly(
                PushDatasetAuditPort.Operation.ARCHIVED,
                PushDatasetAuditPort.Operation.RESTORED
            );
    }

    @Test
    void staleAggregateEtagFailsBeforeAnyTemporalAppendOrAudit() {
        CurrentDataset dataset = dataset();
        CurrentItem before = item();
        when(mutations.lockCurrent(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(dataset)
        );
        when(mutations.lockCurrentItem(
            PROJECT_ID,
            DATASET_ID,
            ITEM_ID,
            4
        )).thenReturn(Mono.just(before));
        when(allocator.allocate(any())).thenReturn(Mono.just(new Stale(4)));
        ObjectNode input = mapper.createObjectNode();
        input.put("title", "changed");
        ObjectNode fields = mapper.createObjectNode();
        fields.set("input", input);

        StepVerifier.create(service.patchItem(
                PROJECT_ID,
                DATASET_ID,
                ITEM_ID,
                "\"push-dataset-4\"",
                new ItemPatch(fields)
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).kind())
                    .isEqualTo(PushQualityFailure.FailureKind.PRECONDITION_FAILED);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("PUSH_DATASET_VERSION_STALE");
            })
            .verify();

        verify(mutations, never()).appendItemRevision(any());
        verifyNoInteractions(audit);
    }

    @Test
    void tombstoneStopsAtSafeDependencyGateWithoutAllocatingARevision() {
        CurrentDataset dataset = dataset();
        when(mutations.lockCurrent(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(dataset)
        );
        when(mutations.dependencies(PROJECT_ID, DATASET_ID)).thenReturn(Mono.just(
            new PushDatasetTemporalMutationPort.DependencySummary(true, false, false)
        ));

        StepVerifier.create(service.tombstoneDataset(
                PROJECT_ID,
                DATASET_ID,
                "\"push-dataset-4\""
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("PUSH_DATASET_IN_USE");
            })
            .verify();

        verify(allocator, never()).allocate(any());
        verify(mutations, never()).appendDescriptor(any());
        verifyNoInteractions(audit);
    }

    @Test
    void tombstoneDatasetCreatesOneDeletedDescriptorAndAuditFact() {
        CurrentDataset dataset = dataset();
        when(mutations.lockCurrent(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(dataset)
        );
        when(mutations.dependencies(PROJECT_ID, DATASET_ID)).thenReturn(Mono.just(
            new PushDatasetTemporalMutationPort.DependencySummary(false, false, false)
        ));
        when(allocator.allocate(any())).thenReturn(Mono.just(new Allocated(5, 1)));
        when(mutations.appendDescriptor(any())).thenReturn(Mono.empty());

        StepVerifier.create(service.tombstoneDataset(
                PROJECT_ID,
                DATASET_ID,
                "\"push-dataset-4\""
            ))
            .assertNext(result -> {
                assertThat(result.revision()).isEqualTo(5);
                assertThat(result.lifecycle()).isEqualTo(DatasetStatus.DELETED);
                assertThat(result.etag()).isEqualTo("\"push-dataset-5\"");
            })
            .verifyComplete();

        ArgumentCaptor<PushDatasetTemporalMutationPort.DescriptorRevisionCommand>
            command = ArgumentCaptor.forClass(
            PushDatasetTemporalMutationPort.DescriptorRevisionCommand.class
        );
        verify(mutations).appendDescriptor(command.capture());
        assertThat(command.getValue().lifecycle()).isEqualTo(DatasetStatus.DELETED);
        assertThat(command.getValue().changeType()).isEqualTo("DELETE");
        verify(audit).write(argThat(event ->
            event instanceof PushDatasetAuditPort.DatasetMutation datasetMutation
                && datasetMutation.operation() == PushDatasetAuditPort.Operation.DELETED
                && datasetMutation.status() == DatasetStatus.DELETED
                && datasetMutation.revision() == 5
        ));
    }

    @Test
    void tombstoneItemCreatesOneDeletedTemporalFactAndAuditEvent() {
        CurrentDataset dataset = dataset();
        CurrentItem item = item();
        when(mutations.lockCurrent(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(dataset)
        );
        when(mutations.lockCurrentItem(
            PROJECT_ID,
            DATASET_ID,
            ITEM_ID,
            dataset.currentRevision()
        )).thenReturn(Mono.just(item));
        when(allocator.allocate(any())).thenReturn(Mono.just(new Allocated(5, 1)));
        when(mutations.appendItemRevision(any())).thenReturn(Mono.empty());

        StepVerifier.create(service.tombstoneItem(
                PROJECT_ID,
                DATASET_ID,
                ITEM_ID,
                "\"push-dataset-4\""
            ))
            .assertNext(result -> {
                assertThat(result.revision()).isEqualTo(5);
                assertThat(result.lifecycle()).isEqualTo(ItemLifecycle.DELETED);
                assertThat(result.etag()).isEqualTo("\"push-dataset-5\"");
            })
            .verifyComplete();

        ArgumentCaptor<ItemRevisionCommand> command =
            ArgumentCaptor.forClass(ItemRevisionCommand.class);
        verify(mutations).appendItemRevision(command.capture());
        assertThat(command.getValue().lifecycle()).isEqualTo(ItemLifecycle.DELETED);
        assertThat(command.getValue().changeType()).isEqualTo("DELETE");
        verify(audit).write(argThat(event ->
            event instanceof PushDatasetAuditPort.ItemMutation itemMutation
                && itemMutation.operation() == PushDatasetAuditPort.Operation.DELETED
                && itemMutation.lifecycle() == ItemLifecycle.DELETED
                && itemMutation.revision() == 5
        ));
    }

    @Test
    void authorizationFailureConstructsNoRepositoryPublisher() {
        when(projects.requireProjectAccess(PROJECT_ID)).thenReturn(
            Mono.error(new IllegalStateException("scope denied"))
        );

        StepVerifier.create(service.archiveDataset(
                PROJECT_ID,
                DATASET_ID,
                "\"push-dataset-4\""
            ))
            .expectErrorMessage("scope denied")
            .verify();

        verifyNoInteractions(mutations, allocator, audit);
        verify(permissions, never()).require(anyString());
    }

    private CurrentDataset dataset() {
        return dataset(DatasetStatus.ACTIVE, 4);
    }

    private CurrentDataset dataset(DatasetStatus lifecycle, long revision) {
        var subject = new PushMessageEvaluatorDatasetSubjectAdapter().subjectSchema();
        return new CurrentDataset(
            PROJECT_ID,
            DATASET_ID,
            UUID.fromString("24000000-0000-4000-8000-000000000004"),
            revision,
            "dataset-key",
            "Dataset",
            "",
            DatasetPurpose.REGRESSION,
            lifecycle,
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

    private CurrentItem item() {
        return item(ItemLifecycle.ACTIVE);
    }

    private CurrentItem item(ItemLifecycle lifecycle) {
        ObjectNode input = mapper.createObjectNode();
        input.put("title", "title");
        input.put("body", "body");
        input.put("insightTitle", "insight-title");
        input.put("insightDescription", "insight-description");
        ObjectNode expectation = mapper.createObjectNode();
        expectation.put("evaluatorCode", "ALPHA");
        expectation.put("expectedDecision", "PASS");
        ObjectNode score = expectation.putObject("expectedScore");
        score.put("min", 0.5);
        expectation.putArray("expectedFindingCodes").add("FINDING");
        expectation.put("rationale", "reason");
        ObjectNode expectedResult = mapper.createObjectNode();
        expectedResult.put("overallVerdict", "PASS");
        expectedResult.putArray("evaluatorExpectations").add(expectation);
        return new CurrentItem(
            ITEM_ID,
            UUID.fromString("24000000-0000-4000-8000-000000000005"),
            2,
            "item-key",
            input,
            expectedResult,
            mapper.createObjectNode(),
            "a".repeat(64),
            "b".repeat(64),
            new ItemReviewFacts(
                LabelStatus.LABELED,
                ReviewState.PENDING,
                AdjudicationState.NOT_REQUIRED,
                "writer-id",
                NOW,
                null,
                null,
                null,
                null,
                null,
                null
            ),
            lifecycle,
            "MANUAL"
        );
    }
}
