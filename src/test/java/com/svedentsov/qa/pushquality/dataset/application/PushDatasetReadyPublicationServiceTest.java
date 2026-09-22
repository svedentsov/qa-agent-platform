package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort.ReadyManifestPublication;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestFactory.ReadyManifest;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestPort.PublishedManifest;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.CurrentDataset;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.CurrentItem;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.ItemReviewFacts;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.ItemLifecycle;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.AdjudicationState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class PushDatasetReadyPublicationServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "26000000-0000-4000-8000-000000000001"
    );
    private static final UUID DATASET_ID = UUID.fromString(
        "26000000-0000-4000-8000-000000000002"
    );
    private static final UUID ITEM_ID = UUID.fromString(
        "26000000-0000-4000-8000-000000000003"
    );
    private static final Instant NOW = Instant.parse("2026-09-23T05:00:00Z");
    private static final reactor.core.publisher.Mono<Void> EMPTY = Mono.empty();
    private static final org.springframework.transaction.reactive.TransactionalOperator
        PASSTHROUGH = new org.springframework.transaction.reactive.TransactionalOperator() {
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
    private PushDatasetReadyManifestPort manifestStore;
    private PushDatasetAuditPort audit;
    private PushDatasetReadyPublicationService service;

    @BeforeEach
    void setUp() {
        projects = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        mutations = mock(PushDatasetTemporalMutationPort.class);
        manifestStore = mock(PushDatasetReadyManifestPort.class);
        audit = mock(PushDatasetAuditPort.class);
        when(projects.requireProjectAccess(PROJECT_ID)).thenReturn(
            Mono.just(identity())
        );
        when(permissions.require(anyString())).thenReturn(EMPTY);
        when(audit.write(any())).thenReturn(EMPTY);
        PushDatasetReviewCommandService readiness = readinessService();
        service = new PushDatasetReadyPublicationService(
            projects,
            permissions,
            mutations,
            readiness,
            new PushDatasetReadyManifestFactory(mapper),
            manifestStore,
            audit,
            Clock.fixed(NOW, ZoneOffset.UTC),
            PASSTHROUGH
        );
    }

    @Test
    void publishesOneExactManifestAndWritesOneSafeAuditFact() {
        CurrentDataset dataset = dataset(DatasetPurpose.REGRESSION, 4);
        when(mutations.lockCurrent(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(dataset)
        );
        when(mutations.listCurrentItems(PROJECT_ID, DATASET_ID, 4))
            .thenReturn(Flux.just(item(LabelStatus.REVIEWED)));
        when(mutations.listUnresolvedDuplicateItemIds(PROJECT_ID, DATASET_ID, 4))
            .thenReturn(Flux.empty());
        when(manifestStore.publish(any())).thenAnswer(invocation -> {
            ReadyManifest manifest = invocation.getArgument(0);
            return Mono.just(new PublishedManifest(manifest, true));
        });

        StepVerifier.create(service.publishReady(
                PROJECT_ID,
                DATASET_ID,
                PushDatasetEtag.forRevision(4)
            ))
            .assertNext(result -> {
                assertThat(result.datasetId()).isEqualTo(DATASET_ID);
                assertThat(result.revision()).isEqualTo(4);
                assertThat(result.itemCount()).isOne();
                assertThat(result.manifestSha256()).matches("[0-9a-f]{64}");
            })
            .verifyComplete();

        ArgumentCaptor<ReadyManifestPublication> auditFact = ArgumentCaptor.forClass(
            ReadyManifestPublication.class
        );
        verify(audit).write(auditFact.capture());
        assertThat(auditFact.getValue().datasetId()).isEqualTo(DATASET_ID);
        assertThat(auditFact.getValue().revision()).isEqualTo(4);
        assertThat(auditFact.getValue().itemCount()).isOne();
        verify(permissions).require(PUSH_QUALITY_DATASET_EDIT);
        verify(permissions).require(PUSH_QUALITY_EVALUATOR_APPROVE);
        verify(permissions, never()).require(PUSH_QUALITY_GOLDEN_CURATE);
    }

    @Test
    void exactReplayReturnsStoredManifestWithoutAnotherAuditFact() {
        CurrentDataset dataset = dataset(DatasetPurpose.REGRESSION, 4);
        UUID existingManifestId = UUID.fromString(
            "26000000-0000-4000-8000-000000000004"
        );
        when(mutations.lockCurrent(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(dataset)
        );
        when(mutations.listCurrentItems(PROJECT_ID, DATASET_ID, 4))
            .thenReturn(Flux.just(item(LabelStatus.REVIEWED)));
        when(mutations.listUnresolvedDuplicateItemIds(PROJECT_ID, DATASET_ID, 4))
            .thenReturn(Flux.empty());
        when(manifestStore.publish(any())).thenAnswer(invocation -> {
            ReadyManifest candidate = invocation.getArgument(0);
            return Mono.just(new PublishedManifest(
                candidate.withManifestId(existingManifestId),
                false
            ));
        });

        StepVerifier.create(service.publishReady(
                PROJECT_ID,
                DATASET_ID,
                PushDatasetEtag.forRevision(4)
            ))
            .assertNext(result -> assertThat(result.manifestId())
                .isEqualTo(existingManifestId))
            .verifyComplete();

        verify(manifestStore).publish(any());
        verify(audit, never()).write(any());
    }

    @Test
    void heldOutPublicationRequiresGoldenCurationAndPinsItsExactTarget() {
        CurrentDataset dataset = dataset(DatasetPurpose.HELD_OUT, 4);
        when(mutations.lockCurrent(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(dataset)
        );
        when(mutations.listCurrentItems(PROJECT_ID, DATASET_ID, 4))
            .thenReturn(Flux.just(item(LabelStatus.REVIEWED)));
        when(mutations.listUnresolvedDuplicateItemIds(PROJECT_ID, DATASET_ID, 4))
            .thenReturn(Flux.empty());
        when(manifestStore.publish(any())).thenAnswer(invocation -> {
            ReadyManifest manifest = invocation.getArgument(0);
            return Mono.just(new PublishedManifest(manifest, true));
        });

        StepVerifier.create(service.publishReady(
                PROJECT_ID,
                DATASET_ID,
                PushDatasetEtag.forRevision(4)
            ))
            .expectNextCount(1)
            .verifyComplete();

        ArgumentCaptor<ReadyManifest> manifest = ArgumentCaptor.forClass(
            ReadyManifest.class
        );
        verify(manifestStore).publish(manifest.capture());
        assertThat(manifest.getValue().heldOutBinding()).isNotNull();
        assertThat(manifest.getValue().heldOutBinding().targetEvaluatorCode())
            .isEqualTo(dataset.targetEvaluatorCode());
        assertThat(manifest.getValue().heldOutBinding().anchorEvaluatorVersionId())
            .isEqualTo(dataset.anchorEvaluatorVersionId());
        verify(permissions).require(PUSH_QUALITY_GOLDEN_CURATE);
    }

    @Test
    void staleEtagDoesNotReadItemsOrWriteManifest() {
        when(mutations.lockCurrent(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(dataset(DatasetPurpose.REGRESSION, 5))
        );

        StepVerifier.create(service.publishReady(
                PROJECT_ID,
                DATASET_ID,
                PushDatasetEtag.forRevision(4)
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("PUSH_DATASET_VERSION_STALE");
            })
            .verify();

        verifyNoInteractions(manifestStore, audit);
    }

    @Test
    void unreadyCurrentRevisionDoesNotCreateAManifest() {
        CurrentDataset dataset = dataset(DatasetPurpose.REGRESSION, 4);
        when(mutations.lockCurrent(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(dataset)
        );
        when(mutations.listCurrentItems(PROJECT_ID, DATASET_ID, 4))
            .thenReturn(Flux.just(item(LabelStatus.UNLABELED)));
        when(mutations.listUnresolvedDuplicateItemIds(PROJECT_ID, DATASET_ID, 4))
            .thenReturn(Flux.empty());

        StepVerifier.create(service.publishReady(
                PROJECT_ID,
                DATASET_ID,
                PushDatasetEtag.forRevision(4)
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("PUSH_DATASET_NOT_READY");
            })
            .verify();

        verifyNoInteractions(manifestStore, audit);
    }

    private PushDatasetReviewCommandService readinessService() {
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
        PushDatasetRevisionAllocator allocator = mock(
            PushDatasetRevisionAllocator.class
        );
        PushDatasetAuditPort reviewAudit = mock(PushDatasetAuditPort.class);
        return new PushDatasetReviewCommandService(
            projects,
            permissions,
            mutations,
            allocator,
            canonicalizer,
            new PushDatasetReadinessPolicyCodec(),
            reviewAudit,
            Clock.fixed(NOW, ZoneOffset.UTC),
            PASSTHROUGH
        );
    }

    private CurrentDataset dataset(DatasetPurpose purpose, long revision) {
        VersionedSubjectSchema subject = new PushMessageEvaluatorDatasetSubjectAdapter()
            .subjectSchema();
        return new CurrentDataset(
            PROJECT_ID,
            DATASET_ID,
            UUID.fromString("26000000-0000-4000-8000-000000000005"),
            revision,
            "dataset-key",
            "Dataset",
            "",
            purpose,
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
            purpose == DatasetPurpose.HELD_OUT ? "ALPHA" : null,
            purpose == DatasetPurpose.HELD_OUT
                ? UUID.fromString("26000000-0000-4000-8000-000000000006")
                : null
        );
    }

    private CurrentItem item(LabelStatus labelStatus) {
        ObjectNode input = mapper.createObjectNode();
        input.put("title", "title");
        input.put("body", "body");
        input.put("insightTitle", "insight-title");
        input.put("insightDescription", "insight-description");
        ObjectNode expected = mapper.createObjectNode();
        expected.put("overallVerdict", "PASS");
        ObjectNode expectation = expected.putArray("evaluatorExpectations")
            .addObject();
        expectation.put("evaluatorCode", "ALPHA");
        expectation.put("expectedDecision", "PASS");
        expectation.putArray("expectedFindingCodes").add("FINDING");
        expectation.put("rationale", "reason");
        boolean reviewed = labelStatus == LabelStatus.REVIEWED;
        return new CurrentItem(
            ITEM_ID,
            UUID.nameUUIDFromBytes(
                ("version-" + ITEM_ID).getBytes(StandardCharsets.UTF_8)
            ),
            4,
            "item-key",
            input,
            expected,
            mapper.createObjectNode(),
            "a".repeat(64),
            "b".repeat(64),
            new ItemReviewFacts(
                labelStatus,
                reviewed ? ReviewState.APPROVED : ReviewState.PENDING,
                AdjudicationState.NOT_REQUIRED,
                reviewed ? "labeler" : null,
                reviewed ? NOW : null,
                reviewed ? "reviewer" : null,
                reviewed ? NOW : null,
                reviewed ? "APPROVED" : null,
                null,
                null,
                null
            ),
            ItemLifecycle.ACTIVE,
            "MANUAL"
        );
    }

    private static PushActor identity() {
        return new PushActor("publisher-id", Optional.of("publisher"), PushActor.TrustLevel.AUTHENTICATED);
    }
}
