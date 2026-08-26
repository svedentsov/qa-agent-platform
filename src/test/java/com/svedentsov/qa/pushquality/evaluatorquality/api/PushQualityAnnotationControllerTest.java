package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushQualityAnnotationPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushQualityAnnotationService;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.AnnotationBatchStatus;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushQualityAnnotationControllerTest {

    private static final UUID PROJECT = uuid(1);
    private static final UUID GOLDEN_PROGRAM = uuid(2);
    private static final Instant NOW = Instant.parse("2026-09-01T03:00:00Z");

    @Test
    void exposesGoldenOwnershipWithoutMislabelingProductionQueues() {
        PushQualityAnnotationService service = mock(
            PushQualityAnnotationService.class
        );
        when(service.list(PROJECT)).thenReturn(Flux.just(
            batch(uuid(10), GOLDEN_PROGRAM),
            batch(uuid(11), null)
        ));
        PushQualityAnnotationController controller =
            new PushQualityAnnotationController(
                service, mock(PushEvaluatorQualityCapabilitiesService.class)
            );

        var response = controller.list(PROJECT).block();

        assertThat(response).isNotNull();
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().items()).hasSize(2);
        var golden = response.getBody().items().get(0);
        assertThat(golden.source()).isEqualTo("GOLDEN");
        assertThat(golden.goldenProgramId()).isEqualTo(GOLDEN_PROGRAM);
        var production = response.getBody().items().get(1);
        assertThat(production.source()).isEqualTo("PRODUCTION");
        assertThat(production.goldenProgramId()).isNull();
    }

    private static PushQualityAnnotationPort.Batch batch(
        UUID id,
        UUID goldenProgramId
    ) {
        return new PushQualityAnnotationPort.Batch(
            id, PROJECT, "TOV_TITLE_LENGTH", uuid(20), null,
            goldenProgramId, AnnotationBatchStatus.LABELING,
            120, 120, 14, 2, 106, 3,
            null, null, null, null, null, null, null,
            null, null, null, null, false,
            "curator", NOW, NOW
        );
    }

    private static UUID uuid(int suffix) {
        return UUID.fromString(
            "76150000-0000-4000-8000-" + String.format("%012d", suffix)
        );
    }
}
