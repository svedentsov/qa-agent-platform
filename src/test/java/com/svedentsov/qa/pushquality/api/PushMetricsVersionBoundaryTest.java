package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application
        .PushAuditTransportVersionService;
import com.svedentsov.qa.pushquality.application.PushMetricQueryService;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static com.svedentsov.qa.pushquality.application
        .PushAuditTransportVersionService.ApiVersion.V1;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushMetricsVersionBoundaryTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "8e000000-0000-0000-0000-000000000001"
    );
    private static final UUID V1_RUN_ID = UUID.fromString(
            "8e000000-0000-0000-0000-000000000002"
    );
    private static final UUID V3_RUN_ID = UUID.fromString(
            "8e000000-0000-0000-0000-000000000003"
    );

    @Test
    void v1CompareRejectsMixedContractsBeforeMetricAggregation() {
        PushAuditTransportVersionService versions =
                mock(PushAuditTransportVersionService.class);
        PushMetricQueryService metrics = mock(PushMetricQueryService.class);
        when(versions.requireRun(V1_RUN_ID, V1)).thenReturn(Mono.empty());
        when(versions.requireRun(V3_RUN_ID, V1)).thenReturn(Mono.error(
                new PushQualityFailure(
                        PushQualityFailure.FailureKind.CONFLICT,
                        "UPGRADE_REQUIRED"
                )
        ));
        PushMetricsController controller = new PushMetricsController(
                versions,
                metrics,
                new PushEvaluationFilterParser()
        );

        StepVerifier.create(controller.compare(
                        PROJECT_ID,
                        V1_RUN_ID,
                        V3_RUN_ID
                ))
                .expectErrorMessage("UPGRADE_REQUIRED")
                .verify();

        verifyNoInteractions(metrics);
    }

}
