package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application.PushEvaluatorInputResolver.SourceState;
import com.svedentsov.qa.pushquality.application.PushEvaluatorMappingSourceReader.State;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputProjectionPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputProjectionPort.InputSnapshot;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputProjectionPort.ItemMetadata;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputProjectionPort.Revision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.infrastructure.ApacheCommonsPushCsvParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROFILE_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

class PushEvaluatorMappingSourceReaderTest {
    private static final UUID PROJECT = id(1), DATASET = id(2), REVISION = id(3), FIRST = id(4), SECOND = id(5);
    private final ObjectMapper mapper = new ObjectMapper();
    private final PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
    private final PushPermissionPort permissions = mock(PushPermissionPort.class);
    private final PushDatasetInputProjectionPort inputs = mock(PushDatasetInputProjectionPort.class);
    private final ApacheCommonsPushCsvParser parser = spy(new ApacheCommonsPushCsvParser());
    private final PushEvaluatorMappingSourceReader reader = new PushEvaluatorMappingSourceReader(
        projects, permissions, inputs, parser, mapper);

    @ParameterizedTest
    @EnumSource(value = State.class, names = {"INVALID_SOURCE", "UNAVAILABLE"})
    void rejectedSourceCannotRetainEvenOnePrivateExecutionField(State state) {
        var content = new com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem(
            "row-1", "a".repeat(64), "private title", "private body", List.of(), List.of());
        assertThatThrownBy(() -> new PushEvaluatorMappingSourceReader.PreparedItem(FIRST, 1, 1L, state,
            "SOURCE_REASON", java.util.Map.of(), content, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PushEvaluatorMappingSourceReader.PreparedItem(FIRST, 1, 1L, state,
            "SOURCE_REASON", java.util.Map.of(), null, "private-key")).isInstanceOf(IllegalArgumentException.class);
    }

    @BeforeEach
    void authorize() {
        var identity = mock(com.svedentsov.qa.pushquality.application.port.identity.PushActor.class);
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(identity));
        when(permissions.require(PROFILE_READ)).thenReturn(Mono.empty());
        when(inputs.findRevision(PROJECT, DATASET, REVISION)).thenReturn(Mono.just(revision(DatasetPurpose.CALIBRATION)));
    }

    @Test
    void metadataUsesExclusiveCursorAndLookaheadWithoutReadingPrivateInputs() throws Exception {
        when(inputs.listItemMetadata(PROJECT, DATASET, REVISION, 9, 2)).thenReturn(Flux.just(
            metadata(FIRST, 17), metadata(SECOND, 22)));
        var page = reader.listMetadata(PROJECT, DATASET, REVISION, 9, 1).block();
        assertThat(page.projectId()).isEqualTo(PROJECT);
        assertThat(page.dataset().revisionNumber()).isEqualTo(7);
        assertThat(page.afterOrdinal()).isEqualTo(9);
        assertThat(page.limit()).isEqualTo(1);
        assertThat(page.nextAfterOrdinal()).isEqualTo(17);
        assertThat(page.items()).singleElement().satisfies(item -> {
            assertThat(item.itemId()).isEqualTo(FIRST);
            assertThat(item.ordinal()).isEqualTo(17);
            assertThat(item.itemRevision()).isEqualTo(3);
        });
        assertThat(mapper.readTree(mapper.writeValueAsString(page.items().getFirst())).size()).isEqualTo(3);
        verify(inputs, never()).findInputs(any(), any(), any(), any());
        verifyNoInteractions(parser);
    }

    @Test
    void metadataLastAndEmptyPagesHaveNoNextCursor() {
        when(inputs.listItemMetadata(PROJECT, DATASET, REVISION, 17, 26)).thenReturn(Flux.just(metadata(SECOND, 22)));
        assertThat(reader.listMetadata(PROJECT, DATASET, REVISION, 17, 25).block().nextAfterOrdinal()).isNull();
        when(inputs.listItemMetadata(PROJECT, DATASET, REVISION, 22, 26)).thenReturn(Flux.empty());
        var empty = reader.listMetadata(PROJECT, DATASET, REVISION, 22, 25).block();
        assertThat(empty.items()).isEmpty();
        assertThat(empty.nextAfterOrdinal()).isNull();
    }

    @Test
    void metadataReauthorizesEachSubscriptionBeforeAnyProjectionRead() {
        when(inputs.listItemMetadata(PROJECT, DATASET, REVISION, 0, 26)).thenReturn(Flux.empty());
        var pending = reader.listMetadata(PROJECT, DATASET, REVISION, 0, 25);
        verifyNoInteractions(projects, permissions, inputs);
        pending.block();
        clearInvocations(inputs);
        when(permissions.require(PROFILE_READ)).thenReturn(Mono.error(new IllegalStateException("denied")));
        assertThatThrownBy(pending::block).hasMessage("denied");
        verifyNoInteractions(inputs, parser);
    }

    @ParameterizedTest
    @EnumSource(value = DatasetPurpose.class, names = {"HELD_OUT", "SCREENING", "PRODUCTION_MONITORING"})
    void metadataDoesNotListProtectedRevisions(DatasetPurpose purpose) {
        when(inputs.findRevision(PROJECT, DATASET, REVISION)).thenReturn(Mono.just(revision(purpose)));
        assertThatThrownBy(() -> reader.listMetadata(PROJECT, DATASET, REVISION, 0, 25).block())
            .hasMessageContaining("EVALUATOR_MAPPING_SOURCE_NOT_AVAILABLE");
        verify(inputs, never()).listItemMetadata(any(), any(), any(), anyInt(), anyInt());
        verifyNoInteractions(parser);
    }

    @ParameterizedTest
    @ValueSource(strings = {"project", "dataset", "revision", "duplicate-id", "duplicate-ordinal", "order", "cursor", "item-revision", "oversized"})
    void metadataRejectsEntireMalformedPageIncludingLookahead(String invalid) {
        ItemMetadata wrong = switch (invalid) {
            case "project" -> new ItemMetadata(id(99), DATASET, REVISION, SECOND, 22, 3);
            case "dataset" -> new ItemMetadata(PROJECT, id(99), REVISION, SECOND, 22, 3);
            case "revision" -> new ItemMetadata(PROJECT, DATASET, id(99), SECOND, 22, 3);
            case "duplicate-id" -> metadata(FIRST, 22);
            case "duplicate-ordinal" -> metadata(SECOND, 17);
            case "order" -> metadata(SECOND, 16);
            case "cursor" -> metadata(SECOND, 9);
            case "item-revision" -> new ItemMetadata(PROJECT, DATASET, REVISION, SECOND, 22, 0);
            default -> metadata(SECOND, 22);
        };
        var rows = invalid.equals("oversized") ? List.of(metadata(FIRST, 17), wrong, metadata(id(99), 23))
            : List.of(metadata(FIRST, 17), wrong);
        when(inputs.listItemMetadata(PROJECT, DATASET, REVISION, 9, 2)).thenReturn(Flux.fromIterable(rows));
        assertThatThrownBy(() -> reader.listMetadata(PROJECT, DATASET, REVISION, 9, 1).block())
            .hasMessageContaining("EVALUATOR_MAPPING_SOURCE_SCOPE_INVALID");
    }

    @Test
    void metadataRejectsInvalidPageBoundsBeforeAuthorization() {
        for (int cursor : new int[]{-1, Integer.MAX_VALUE}) {
            assertThatThrownBy(() -> reader.listMetadata(PROJECT, DATASET, REVISION, cursor, 25).block())
                .hasMessageContaining("EVALUATOR_MAPPING_PAGE_INVALID");
        }
        for (int limit : new int[]{0, -1, 51}) {
            assertThatThrownBy(() -> reader.listMetadata(PROJECT, DATASET, REVISION, 0, limit).block())
                .hasMessageContaining("EVALUATOR_MAPPING_PAGE_INVALID");
        }
        verifyNoInteractions(projects, permissions, inputs, parser);
    }

    private static ItemMetadata metadata(UUID item, int ordinal) {
        return new ItemMetadata(PROJECT, DATASET, REVISION, item, ordinal, 3);
    }

    @Test
    void validatesCsvAndPreservesOriginalUnicodeWithNoSourceOrOracleSerialization() throws Exception {
        ObjectNode source = source("Cafe\u0301, \"draft\"", "First\nsecond");
        source.put("insightTitle", "Ide\u0301e").put("insightDescription", "  Original insight  ")
            .put("oracle", "ORACLE_SENTINEL").put("prediction", "PREDICTION_SENTINEL")
            .put("id", "private-user");
        when(inputs.findInputs(PROJECT, DATASET, REVISION, List.of(FIRST)))
            .thenReturn(Flux.just(snapshot(FIRST, 17, source)));

        var result = reader.read(PROJECT, DATASET, REVISION, List.of(FIRST)).block();

        assertThat(result).isNotNull();
        var item = result.items().getFirst();
        assertThat(item.state()).isEqualTo(State.READY);
        assertThat(item.ordinal()).isEqualTo(17);
        assertThat(item.content().title()).isEqualTo("Cafe\u0301, \"draft\"");
        assertThat(item.content().description()).isEqualTo("First\nsecond");
        assertThat(item.content().insightTitle()).isEqualTo("Ide\u0301e");
        // NormalizedContent preserves whitespace; the runtime SemanticContentItem
        // subsequently trims optional source fields. Preview uses that same step.
        assertThat(item.content().insightDescription()).isEqualTo("Original insight");
        assertThat(item.provenance().get(InputSource.CAMPAIGN_CONTEXT)).isEqualTo(SourceState.MISSING);
        assertThat(item.content().campaignContext()).isNull();
        assertThat(mapper.writeValueAsString(result)).doesNotContain("Café", "private-user",
            "Original insight", "ORACLE_SENTINEL", "PREDICTION_SENTINEL", item.duplicateKey());
        assertThat(result.toString()).doesNotContain("First", "private-user", "ORACLE_SENTINEL");
    }

    @ParameterizedTest
    @EnumSource(value = SourceState.class, names = {"MISSING", "NULL", "EMPTY", "VALUE"})
    void preservesFrozenSnapshotProvenanceBeforeCsvNormalization(SourceState state) {
        var source = source("Title", "Body");
        switch (state) {
            case NULL -> {
                source.putNull("insightTitle");
                source.putNull("insightDescription");
            }
            case EMPTY -> {
                source.put("insightTitle", "");
                source.put("insightDescription", "  ");
            }
            case VALUE -> {
                source.put("insightTitle", "Idea");
                source.put("insightDescription", "Reason");
            }
            default -> {
            }
        }
        when(inputs.findInputs(PROJECT, DATASET, REVISION, List.of(FIRST)))
            .thenReturn(Flux.just(snapshot(FIRST, 1, source)));
        var item = reader.read(PROJECT, DATASET, REVISION, List.of(FIRST)).block().items().getFirst();
        assertThat(item.state()).isEqualTo(State.READY);
        assertThat(item.provenance().get(InputSource.INSIGHT_TITLE)).isEqualTo(state);
        assertThat(item.provenance().get(InputSource.INSIGHT_DESCRIPTION)).isEqualTo(state);
        if (state != SourceState.VALUE) assertThat(item.content().insightTitle()).isNull();
    }

    @Test
    void sourceReadsAreLazyAndReauthorizationPrecedesEverySubscription() {
        when(inputs.findInputs(PROJECT, DATASET, REVISION, List.of(FIRST)))
            .thenReturn(Flux.just(snapshot(FIRST, 1, source("Title", "Body"))));
        var pending = reader.read(PROJECT, DATASET, REVISION, List.of(FIRST));
        verifyNoInteractions(projects, permissions, inputs);
        assertThat(pending.block()).isNotNull();
        clearInvocations(inputs);
        when(permissions.require(PROFILE_READ)).thenReturn(Mono.error(new IllegalStateException("denied")));
        assertThatThrownBy(pending::block).hasMessage("denied");
        verifyNoInteractions(inputs);
    }

    @Test
    void emptyProjectAuthorizationDoesNotReadMetadataOrInputs() {
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.empty());
        assertThatThrownBy(() -> reader.read(PROJECT, DATASET, REVISION, List.of(FIRST)).block())
            .isInstanceOf(PushQualityFailure.class).hasMessageContaining("EVALUATOR_MAPPING_SOURCE_NOT_AVAILABLE");
        verifyNoInteractions(permissions, inputs);
    }

    @ParameterizedTest
    @EnumSource(value = DatasetPurpose.class, names = {"HELD_OUT", "SCREENING", "PRODUCTION_MONITORING"})
    void protectedSourcesNeverReadInputSnapshots(DatasetPurpose purpose) {
        when(inputs.findRevision(PROJECT, DATASET, REVISION)).thenReturn(Mono.just(revision(purpose)));
        assertThatThrownBy(() -> reader.read(PROJECT, DATASET, REVISION, List.of(FIRST)).block())
            .isInstanceOf(PushQualityFailure.class).hasMessageContaining("EVALUATOR_MAPPING_SOURCE_NOT_AVAILABLE");
        verify(inputs, never()).findInputs(any(), any(), any(), any());
    }

    @Test
    void mismatchedProjectOrDatasetPurposeIsNotAReadableRevision() {
        when(inputs.findRevision(PROJECT, DATASET, REVISION)).thenReturn(Mono.just(
            new Revision(id(99), DATASET, REVISION, 1, DatasetPurpose.CALIBRATION, DatasetPurpose.HELD_OUT)));
        assertThatThrownBy(() -> reader.read(PROJECT, DATASET, REVISION, List.of(FIRST)).block())
            .isInstanceOf(PushQualityFailure.class);
        verify(inputs, never()).findInputs(any(), any(), any(), any());
    }

    @Test
    void explicitSelectionOrderAndMissingItemStateArePreserved() {
        when(inputs.findInputs(PROJECT, DATASET, REVISION, List.of(SECOND, FIRST)))
            .thenReturn(Flux.just(snapshot(FIRST, 25, source("Title", "Body"))));
        var items = reader.read(PROJECT, DATASET, REVISION, List.of(SECOND, FIRST)).block().items();
        assertThat(items).extracting(PushEvaluatorMappingSourceReader.PreparedItem::itemId).containsExactly(SECOND, FIRST);
        assertThat(items.getFirst().state()).isEqualTo(State.UNAVAILABLE);
        assertThat(items.getFirst().ordinal()).isNull();
        assertThat(items.getFirst().content()).isNull();
        assertThat(items.getLast().ordinal()).isEqualTo(25);
    }

    @Test
    void rejectsForeignOrDuplicatePortRowsInsteadOfProjectingThem() {
        var foreign = new InputSnapshot(id(99), DATASET, REVISION, FIRST, 1, 1, source("Title", "Body").toString());
        when(inputs.findInputs(PROJECT, DATASET, REVISION, List.of(FIRST))).thenReturn(Flux.just(foreign));
        assertThatThrownBy(() -> reader.read(PROJECT, DATASET, REVISION, List.of(FIRST)).block())
            .isInstanceOf(PushQualityFailure.class).hasMessageContaining("EVALUATOR_MAPPING_SOURCE_SCOPE_INVALID");
        var exact = snapshot(FIRST, 1, source("Title", "Body"));
        when(inputs.findInputs(PROJECT, DATASET, REVISION, List.of(FIRST))).thenReturn(Flux.just(exact, exact));
        assertThatThrownBy(() -> reader.read(PROJECT, DATASET, REVISION, List.of(FIRST)).block())
            .isInstanceOf(PushQualityFailure.class);
    }

    @Test
    void invalidSelectionsFailBeforeAuthorizationAndDoNotAutoSelectRows() {
        for (List<UUID> ids : List.of(List.<UUID>of(), List.of(FIRST, FIRST),
            IntStream.range(1, 12).mapToObj(PushEvaluatorMappingSourceReaderTest::id).toList())) {
            assertThatThrownBy(() -> reader.read(PROJECT, DATASET, REVISION, ids).block())
                .isInstanceOf(PushQualityFailure.class).hasMessageContaining("EVALUATOR_MAPPING_SELECTION_INVALID");
        }
        verifyNoInteractions(projects, permissions, inputs);
    }

    @Test
    void artifactLineageDoesNotSuppressStoredOriginalInputOrFollowItsLocator() {
        var source = source("ORIGINAL_TITLE", "Original body").put("sourceRunId", id(22).toString())
            .put("artifactLocator", "private-pointer");
        when(inputs.findInputs(PROJECT, DATASET, REVISION, List.of(FIRST)))
            .thenReturn(Flux.just(snapshot(FIRST, 1, source)));
        var item = reader.read(PROJECT, DATASET, REVISION, List.of(FIRST)).block().items().getFirst();
        assertThat(item.state()).isEqualTo(State.READY);
        assertThat(item.provenance().get(InputSource.TITLE)).isEqualTo(SourceState.VALUE);
        assertThat(item.content().title()).isEqualTo("ORIGINAL_TITLE");
        verify(parser).parse(any(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "null", "empty", "number", "insight-pair", "malformed"})
    void invalidInputsAreNotInventedToMakeMappingCallable(String failure) {
        var source = source("Title", "Body");
        switch (failure) {
            case "missing" -> source.remove("title");
            case "null" -> source.putNull("title");
            case "empty" -> source.put("title", "");
            case "number" -> source.put("title", 42);
            case "insight-pair" -> source.put("insightTitle", "One half");
            default -> {
            }
        }
        var snapshot = new InputSnapshot(PROJECT, DATASET, REVISION, FIRST, 1, 1,
            failure.equals("malformed") ? "malformed PRIVATE_SENTINEL" : source.toString());
        when(inputs.findInputs(PROJECT, DATASET, REVISION, List.of(FIRST))).thenReturn(Flux.just(snapshot));
        var item = reader.read(PROJECT, DATASET, REVISION, List.of(FIRST)).block().items().getFirst();
        assertThat(item.state()).isEqualTo(State.INVALID_SOURCE);
        assertThat(item.content()).isNull();
        assertThat(item.reasonCode()).doesNotContain("PRIVATE_SENTINEL", "One half");
    }

    @Test
    void duplicateCandidateSelectionCannotBePresentedAsTwoCallableInputs() {
        var source = source("Title", "Body");
        when(inputs.findInputs(PROJECT, DATASET, REVISION, List.of(FIRST, SECOND)))
            .thenReturn(Flux.just(snapshot(FIRST, 1, source), snapshot(SECOND, 2, source)));
        var items = reader.read(PROJECT, DATASET, REVISION, List.of(FIRST, SECOND)).block().items();
        assertThat(items).allSatisfy(item -> {
            assertThat(item.state()).isEqualTo(State.INVALID_SOURCE);
            assertThat(item.reasonCode()).isEqualTo("DUPLICATE_CANDIDATE_ROW");
            assertThat(item.content()).isNull();
        });
    }

    private ObjectNode source(String title, String body) {
        return mapper.createObjectNode().put("title", title).put("body", body);
    }

    private static Revision revision(DatasetPurpose purpose) {
        return new Revision(PROJECT, DATASET, REVISION, 7, purpose, purpose);
    }

    private static InputSnapshot snapshot(UUID item, int ordinal, ObjectNode input) {
        return new InputSnapshot(PROJECT, DATASET, REVISION, item, ordinal, 3, input.toString());
    }

    private static UUID id(int suffix) {
        return UUID.fromString("10000000-0000-4000-8000-%012d".formatted(suffix));
    }
}
