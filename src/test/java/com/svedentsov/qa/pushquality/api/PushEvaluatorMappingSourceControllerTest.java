package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorMappingSourceReader;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorMappingPreviewContracts.*;
import static org.mockito.Mockito.*;

class PushEvaluatorMappingSourceControllerTest {
    private final UUID project = UUID.randomUUID(), dataset = UUID.randomUUID(), revision = UUID.randomUUID(), item = UUID.randomUUID();
    private final PushEvaluatorMappingSourceReader reader = mock(PushEvaluatorMappingSourceReader.class);
    private final WebTestClient client = WebTestClient.bindToController(new PushEvaluatorMappingSourceController(reader))
        .webFilter(new PushQualityFailureApiMapper()).build();
    private final String path = "/api/v1/projects/" + project + "/push-quality/datasets/" + dataset + "/revisions/" + revision + "/input-items";

    @Test void returnsOnlyRevisionMetadataWithNoStoreAndDefaultBounds() {
        when(reader.listMetadata(project, dataset, revision, 0, 25)).thenReturn(Mono.just(new SourceItemsPage(project,
            new DatasetSelection(dataset, revision, 3, "REGRESSION"), 0, 25, null, List.of(new SourceItem(item, 17, 2)))));
        client.get().uri(path).exchange().expectStatus().isOk().expectHeader().valueEquals("Cache-Control", "no-store")
            .expectBody().jsonPath("$.dataset.revisionId").isEqualTo(revision.toString())
            .jsonPath("$.items[0].ordinal").isEqualTo(17).jsonPath("$.items[0].itemId").isEqualTo(item.toString())
            .jsonPath("$.items[0].input").doesNotExist().jsonPath("$.items[0].oracle").doesNotExist();
    }

    @Test void forwardsExplicitExclusiveCursorAndPageSize() {
        when(reader.listMetadata(project, dataset, revision, 17, 10)).thenReturn(Mono.just(new SourceItemsPage(project,
            new DatasetSelection(dataset, revision, 3, "CALIBRATION"), 17, 10, null, List.of())));
        client.get().uri(path + "?afterOrdinal=17&limit=10").exchange().expectStatus().isOk();
        verify(reader).listMetadata(project, dataset, revision, 17, 10);
    }

    @Test void rejectsMalformedCoordinatesAndNonNumericCursorBeforeReader() {
        client.get().uri(path.replace(revision.toString(), "invalid")).exchange().expectStatus().isBadRequest();
        client.get().uri(path + "?afterOrdinal=invalid").exchange().expectStatus().isBadRequest();
        client.post().uri(path).exchange().expectStatus().isEqualTo(405);
        verifyNoInteractions(reader);
    }

    @Test void preservesDenialAndUnavailableSourceWithoutValues() {
        when(reader.listMetadata(project, dataset, revision, 0, 25)).thenReturn(Mono.error(new AccessDeniedException("denied")));
        client.get().uri(path).exchange().expectStatus().isForbidden();
        when(reader.listMetadata(project, dataset, revision, 0, 25)).thenReturn(Mono.error(new PushQualityFailure(
            PushQualityFailure.FailureKind.NOT_FOUND, "EVALUATOR_MAPPING_SOURCE_NOT_AVAILABLE")));
        client.get().uri(path).exchange().expectStatus().isNotFound();
    }
}
