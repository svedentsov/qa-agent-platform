package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewDecision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.AdjudicateItem;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.ReviewItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.reactive.TransactionalOperator;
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
import java.util.stream.IntStream;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class PushDatasetReviewCommandServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "25000000-0000-4000-8000-000000000001"
    );
    private static final UUID DATASET_ID = UUID.fromString(
        "25000000-0000-4000-8000-000000000002"
    );
    private static final UUID ITEM_ID = UUID.fromString(
        "25000000-0000-4000-8000-000000000003"
    );
    private static final Instant NOW = Instant.parse("2026-09-23T04:00:00Z");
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
    private PushDatasetReviewCommandService service;

    @BeforeEach
    void setUp() {
        projects = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        mutations = mock(PushDatasetTemporalMutationPort.class);
        allocator = mock(PushDatasetRevisionAllocator.class);
        audit = mock(PushDatasetAuditPort.class);
        when(projects.requireProjectAccess(PROJECT_ID)).thenReturn(
            Mono.just(identity("writer", "writer-id"))
        );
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
        service = new PushDatasetReviewCommandService(
            projects,
            permissions,
            mutations,
            allocator,
            canonicalizer,
            new PushDatasetReadinessPolicyCodec(),
            audit,
            Clock.fixed(NOW, ZoneOffset.UTC),
            PASSTHROUGH
        );
    }

    @Test
    void labelReviewAndAdjudicationAppendSeparateAuditableFacts() {
        PushActor labeler = identity("labeler", "labeler-id");
        PushActor reviewer = identity("reviewer", "reviewer-id");
        PushActor adjudicator = identity("adjudicator", "adjudicator-id");
        when(projects.requireProjectAccess(PROJECT_ID)).thenReturn(
            Mono.just(labeler),
            Mono.just(reviewer),
            Mono.just(adjudicator)
        );
        CurrentDataset revision4 = dataset(DatasetPurpose.HELD_OUT, 4);
        CurrentDataset revision5 = dataset(DatasetPurpose.HELD_OUT, 5);
        CurrentDataset revision6 = dataset(DatasetPurpose.HELD_OUT, 6);
        when(mutations.lockCurrent(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(revision4),
            Mono.just(revision5),
            Mono.just(revision6)
        );
        CurrentItem unlabeled = item(
            ITEM_ID,
            LabelStatus.UNLABELED,
            ReviewState.PENDING,
            AdjudicationState.NOT_REQUIRED,
            null,
            null,
            null,
            null,
            null,
            null,
            null
        );
        CurrentItem labeled = item(
            ITEM_ID,
            LabelStatus.LABELED,
            ReviewState.PENDING,
            AdjudicationState.NOT_REQUIRED,
            "labeler-id",
            NOW,
            null,
            null,
            null,
            null,
            null
        );
        CurrentItem conflicted = item(
            ITEM_ID,
            LabelStatus.LABELED,
            ReviewState.CONFLICT,
            AdjudicationState.PENDING,
            "labeler-id",
            NOW,
            "reviewer-id",
            NOW,
            "CONFLICT_FOUND",
            null,
            null
        );
        when(mutations.lockCurrentItem(PROJECT_ID, DATASET_ID, ITEM_ID, 4))
            .thenReturn(Mono.just(unlabeled));
        when(mutations.lockCurrentItem(PROJECT_ID, DATASET_ID, ITEM_ID, 5))
            .thenReturn(Mono.just(labeled));
        when(mutations.lockCurrentItem(PROJECT_ID, DATASET_ID, ITEM_ID, 6))
            .thenReturn(Mono.just(conflicted));
        when(allocator.allocate(any())).thenReturn(
            Mono.just(new Allocated(5, 1)),
            Mono.just(new Allocated(6, 2)),
            Mono.just(new Allocated(7, 3))
        );
        when(mutations.appendItemRevision(any())).thenReturn(Mono.empty());

        StepVerifier.create(service.labelItem(
                PROJECT_ID,
                DATASET_ID,
                ITEM_ID,
                "\"push-dataset-4\""
            ))
            .assertNext(result -> {
                assertThat(result.revision()).isEqualTo(5);
                assertThat(result.labelStatus()).isEqualTo(LabelStatus.LABELED);
                assertThat(result.reviewState()).isEqualTo(ReviewState.PENDING);
            })
            .verifyComplete();
        StepVerifier.create(service.reviewItem(
                PROJECT_ID,
                DATASET_ID,
                ITEM_ID,
                "\"push-dataset-5\"",
                new ReviewItem(ReviewDecision.CONFLICT, "CONFLICT_FOUND")
            ))
            .assertNext(result -> {
                assertThat(result.revision()).isEqualTo(6);
                assertThat(result.labelStatus()).isEqualTo(LabelStatus.LABELED);
                assertThat(result.reviewState()).isEqualTo(ReviewState.CONFLICT);
                assertThat(result.adjudicationState())
                    .isEqualTo(AdjudicationState.PENDING);
            })
            .verifyComplete();
        StepVerifier.create(service.adjudicateItem(
                PROJECT_ID,
                DATASET_ID,
                ITEM_ID,
                "\"push-dataset-6\"",
                new AdjudicateItem("CONFLICT_RESOLVED")
            ))
            .assertNext(result -> {
                assertThat(result.revision()).isEqualTo(7);
                assertThat(result.labelStatus())
                    .isEqualTo(LabelStatus.ADJUDICATED);
                assertThat(result.reviewState()).isEqualTo(ReviewState.CONFLICT);
                assertThat(result.adjudicationState())
                    .isEqualTo(AdjudicationState.RESOLVED);
            })
            .verifyComplete();

        ArgumentCaptor<ItemRevisionCommand> commands =
            ArgumentCaptor.forClass(ItemRevisionCommand.class);
        verify(mutations, times(3)).appendItemRevision(commands.capture());
        assertThat(commands.getAllValues().get(0).reviewFacts())
            .satisfies(facts -> {
                assertThat(facts.labelStatus()).isEqualTo(LabelStatus.LABELED);
                assertThat(facts.labeledBy()).isEqualTo("labeler-id");
                assertThat(facts.labeledAt()).isEqualTo(NOW);
                assertThat(facts.reviewedBy()).isNull();
                assertThat(facts.adjudicatedBy()).isNull();
            });
        assertThat(commands.getAllValues().get(1).reviewFacts())
            .satisfies(facts -> {
                assertThat(facts.reviewedBy()).isEqualTo("reviewer-id");
                assertThat(facts.reviewReasonCode()).isEqualTo("CONFLICT_FOUND");
                assertThat(facts.adjudicationState())
                    .isEqualTo(AdjudicationState.PENDING);
            });
        assertThat(commands.getAllValues().get(2).reviewFacts())
            .satisfies(facts -> {
                assertThat(facts.adjudicatedBy()).isEqualTo("adjudicator-id");
                assertThat(facts.adjudicationReasonCode())
                    .isEqualTo("CONFLICT_RESOLVED");
            });
        ArgumentCaptor<PushDatasetAuditPort.Mutation> auditEvents =
            ArgumentCaptor.forClass(PushDatasetAuditPort.Mutation.class);
        verify(audit, times(3)).write(auditEvents.capture());
        assertThat(auditEvents.getAllValues())
            .extracting(PushDatasetAuditPort.Mutation::operation)
            .containsExactly(
                PushDatasetAuditPort.Operation.LABELED,
                PushDatasetAuditPort.Operation.REVIEWED,
                PushDatasetAuditPort.Operation.ADJUDICATED
            );
        verify(permissions, times(2)).require(PUSH_QUALITY_ANNOTATE);
        verify(permissions).require(PUSH_QUALITY_ADJUDICATE);
        verify(permissions, times(3)).require(PUSH_QUALITY_ORACLE_READ);
    }

    @Test
    void heldOutReviewerCannotReuseTheLabelActorAndNoRevisionIsAllocated() {
        CurrentDataset dataset = dataset(DatasetPurpose.HELD_OUT, 4);
        CurrentItem labeled = item(
            ITEM_ID,
            LabelStatus.LABELED,
            ReviewState.PENDING,
            AdjudicationState.NOT_REQUIRED,
            "writer-id",
            NOW,
            null,
            null,
            null,
            null,
            null
        );
        when(mutations.lockCurrent(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(dataset)
        );
        when(mutations.lockCurrentItem(PROJECT_ID, DATASET_ID, ITEM_ID, 4))
            .thenReturn(Mono.just(labeled));

        StepVerifier.create(service.reviewItem(
                PROJECT_ID,
                DATASET_ID,
                ITEM_ID,
                "\"push-dataset-4\"",
                new ReviewItem(ReviewDecision.APPROVE, "APPROVED")
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).kind())
                    .isEqualTo(PushQualityFailure.FailureKind.CONFLICT);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("PUSH_DATASET_DUAL_REVIEW_ACTOR_CONFLICT");
            })
            .verify();

        verify(allocator, never()).allocate(any());
        verify(mutations, never()).appendItemRevision(any());
        verifyNoInteractions(audit);
    }

    @Test
    void staleAggregateEtagDoesNotAppendReviewOrAudit() {
        CurrentDataset dataset = dataset(DatasetPurpose.REGRESSION, 4);
        CurrentItem labeled = item(
            ITEM_ID,
            LabelStatus.LABELED,
            ReviewState.PENDING,
            AdjudicationState.NOT_REQUIRED,
            "labeler-id",
            NOW,
            null,
            null,
            null,
            null,
            null
        );
        when(mutations.lockCurrent(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(dataset)
        );
        when(mutations.lockCurrentItem(PROJECT_ID, DATASET_ID, ITEM_ID, 4))
            .thenReturn(Mono.just(labeled));
        when(allocator.allocate(any())).thenReturn(Mono.just(new Stale(4)));

        StepVerifier.create(service.reviewItem(
                PROJECT_ID,
                DATASET_ID,
                ITEM_ID,
                "\"push-dataset-4\"",
                new ReviewItem(ReviewDecision.APPROVE, "APPROVED")
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("PUSH_DATASET_VERSION_STALE");
            })
            .verify();

        verify(mutations, never()).appendItemRevision(any());
        verifyNoInteractions(audit);
    }

    @Test
    void preflightReportsOnlyBoundedSafeCodesCountsAndCoordinates() {
        ObjectNode coveragePolicy = mapper.createObjectNode();
        coveragePolicy.putArray("requiredCoverageSlices").add("PASS_SLICE");
        CurrentDataset dataset = dataset(
            DatasetPurpose.REGRESSION,
            4,
            mapper.createObjectNode(),
            coveragePolicy
        );
        CurrentItem item = item(
            ITEM_ID,
            LabelStatus.UNLABELED,
            ReviewState.PENDING,
            AdjudicationState.NOT_REQUIRED,
            null,
            null,
            null,
            null,
            null,
            null,
            null
        );
        when(mutations.lockCurrent(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(dataset)
        );
        when(mutations.listCurrentItems(PROJECT_ID, DATASET_ID, 4))
            .thenReturn(Flux.just(item));
        when(mutations.listUnresolvedDuplicateItemIds(PROJECT_ID, DATASET_ID, 4))
            .thenReturn(Flux.just(ITEM_ID));

        StepVerifier.create(service.preflightReadiness(PROJECT_ID, DATASET_ID))
            .assertNext(result -> {
                assertThat(result.ready()).isFalse();
                assertThat(result.revision()).isEqualTo(4);
                assertThat(result.activeItemCount()).isEqualTo(1);
                assertThat(result.finalItemCount()).isZero();
                assertThat(result.reviewPolicyVersion()).isEqualTo(
                    PushDatasetReadinessPolicyCodec.REVIEW_POLICY_VERSION
                );
                assertThat(result.coveragePolicyVersion()).isEqualTo(
                    PushDatasetReadinessPolicyCodec.COVERAGE_POLICY_VERSION
                );
                assertThat(result.gaps()).anySatisfy(gap ->
                    assertThat(gap.reasonCode()).isEqualTo(
                        "PUSH_DATASET_DUPLICATE_ITEM_KEY"
                    )
                );
                assertThat(result.gaps()).anySatisfy(gap -> {
                    assertThat(gap.reasonCode()).isEqualTo(
                        "PUSH_DATASET_COVERAGE_SLICE_MISSING"
                    );
                    assertThat(gap.sliceId()).isEqualTo("PASS_SLICE");
                    assertThat(gap.requiredCount()).isEqualTo(1);
                    assertThat(gap.actualCount()).isZero();
                });
                assertThat(result.gaps()).allSatisfy(gap -> {
                    assertThat(gap.reasonCode()).matches("[A-Z][A-Z0-9_]{0,119}");
                    if (gap.sliceId() != null) {
                        assertThat(gap.sliceId()).matches("[A-Z][A-Z0-9_]{0,119}");
                    }
                });
            })
            .verifyComplete();

        verify(permissions).require(PUSH_QUALITY_DATASET_EDIT);
        verify(permissions).require(PUSH_QUALITY_ORACLE_READ);
        verifyNoInteractions(audit);
    }

    @Test
    void preflightBoundsItsGapReportAtThePolicyMaximum() {
        CurrentDataset dataset = dataset(DatasetPurpose.REGRESSION, 4);
        List<CurrentItem> items = IntStream.range(0, 101)
            .mapToObj(index -> item(
                UUID.nameUUIDFromBytes(
                    ("item-" + index).getBytes(StandardCharsets.UTF_8)
                ),
                LabelStatus.UNLABELED,
                ReviewState.PENDING,
                AdjudicationState.NOT_REQUIRED,
                null,
                null,
                null,
                null,
                null,
                null,
                null
            ))
            .toList();
        when(mutations.lockCurrent(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(dataset)
        );
        when(mutations.listCurrentItems(PROJECT_ID, DATASET_ID, 4))
            .thenReturn(Flux.fromIterable(items));
        when(mutations.listUnresolvedDuplicateItemIds(PROJECT_ID, DATASET_ID, 4))
            .thenReturn(Flux.empty());

        StepVerifier.create(service.preflightReadiness(PROJECT_ID, DATASET_ID))
            .assertNext(result -> {
                assertThat(result.ready()).isFalse();
                assertThat(result.activeItemCount()).isEqualTo(101);
                assertThat(result.finalItemCount()).isZero();
                assertThat(result.gaps()).hasSize(100);
                assertThat(result.gaps())
                    .allSatisfy(gap -> assertThat(gap.reasonCode())
                        .isEqualTo("PUSH_DATASET_FINAL_LABEL_REQUIRED"));
            })
            .verifyComplete();
    }

    @Test
    void deniedCapabilityDoesNotConstructAnyDatasetMutation() {
        when(permissions.require(PUSH_QUALITY_DATASET_EDIT)).thenReturn(
            Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.UNAUTHORIZED,
                "PUSH_DATASET_EDIT_DENIED"
            ))
        );

        StepVerifier.create(service.labelItem(
                PROJECT_ID,
                DATASET_ID,
                ITEM_ID,
                "\"push-dataset-4\""
            ))
            .expectError(PushQualityFailure.class)
            .verify();

        verifyNoInteractions(mutations, allocator, audit);
        verify(permissions, never()).require(PUSH_QUALITY_ANNOTATE);
        verify(permissions, never()).require(PUSH_QUALITY_ORACLE_READ);
    }

    private CurrentDataset dataset(DatasetPurpose purpose, long revision) {
        return dataset(
            purpose,
            revision,
            mapper.createObjectNode(),
            mapper.createObjectNode()
        );
    }

    private CurrentDataset dataset(
        DatasetPurpose purpose,
        long revision,
        ObjectNode reviewPolicy,
        ObjectNode coveragePolicy
    ) {
        VersionedSubjectSchema subject = new PushMessageEvaluatorDatasetSubjectAdapter()
            .subjectSchema();
        return new CurrentDataset(
            PROJECT_ID,
            DATASET_ID,
            UUID.fromString("25000000-0000-4000-8000-000000000004"),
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
            reviewPolicy,
            coveragePolicy,
            mapper.createObjectNode(),
            purpose == DatasetPurpose.HELD_OUT ? "ALPHA" : null,
            purpose == DatasetPurpose.HELD_OUT
                ? UUID.fromString("25000000-0000-4000-8000-000000000005")
                : null
        );
    }

    private CurrentItem item(
        UUID itemId,
        LabelStatus labelStatus,
        ReviewState reviewState,
        AdjudicationState adjudicationState,
        String labeledBy,
        Instant labeledAt,
        String reviewedBy,
        Instant reviewedAt,
        String reviewReasonCode,
        String adjudicatedBy,
        Instant adjudicatedAt
    ) {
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
        return new CurrentItem(
            itemId,
            UUID.nameUUIDFromBytes(
                ("version-" + itemId).getBytes(StandardCharsets.UTF_8)
            ),
            2,
            "item-" + itemId,
            input,
            expected,
            mapper.createObjectNode(),
            "a".repeat(64),
            "b".repeat(64),
            new ItemReviewFacts(
                labelStatus,
                reviewState,
                adjudicationState,
                labeledBy,
                labeledAt,
                reviewedBy,
                reviewedAt,
                reviewReasonCode,
                adjudicatedBy,
                adjudicatedAt,
                null
            ),
            ItemLifecycle.ACTIVE,
            "MANUAL"
        );
    }

    private static PushActor identity(String username, String userId) {
        return new PushActor(userId, Optional.ofNullable(username), PushActor.TrustLevel.AUTHENTICATED);
    }
}
