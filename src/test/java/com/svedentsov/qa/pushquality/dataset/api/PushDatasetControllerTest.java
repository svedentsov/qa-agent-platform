package com.svedentsov.qa.pushquality.dataset.api;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetService;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Dataset;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushDatasetControllerTest {

    @Test
    void returnsRevisionAsStrongEtag() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        Instant now = Instant.parse("2026-08-16T09:00:00Z");
        Dataset dataset = new Dataset(
            datasetId, projectId, "Regression", "", DatasetPurpose.REGRESSION,
            DatasetStatus.ACTIVE, 7, 3, 2, now, now
        );
        PushDatasetService service = mock(PushDatasetService.class);
        when(service.get(projectId, datasetId)).thenReturn(Mono.just(dataset));

        StepVerifier.create(new PushDatasetController(service).get(projectId, datasetId))
            .assertNext(response -> {
                assertThat(response.getHeaders().getETag()).isEqualTo("\"push-dataset-7\"");
                assertThat(response.getBody()).isEqualTo(dataset);
            })
            .verifyComplete();
    }
}
