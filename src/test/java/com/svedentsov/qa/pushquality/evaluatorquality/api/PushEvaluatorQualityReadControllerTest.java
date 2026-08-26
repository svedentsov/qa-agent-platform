package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityReadModels.Capabilities;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityReadModels.Matrix;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityReadService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluatorQualityReadControllerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );

    @Test
    void matrixUsesNoStoreStrongEtagAndReturnsNotModified() {
        PushEvaluatorQualityReadService reads = mock(
            PushEvaluatorQualityReadService.class
        );
        PushEvaluatorQualityCapabilitiesService capabilities = mock(
            PushEvaluatorQualityCapabilitiesService.class
        );
        Capabilities access = access(List.of());
        Matrix matrix = matrix(access);
        when(capabilities.capabilities(PROJECT_ID)).thenReturn(Mono.just(access));
        when(reads.matrix(any(), any())).thenReturn(Mono.just(matrix));
        PushEvaluatorQualityReadController controller =
            new PushEvaluatorQualityReadController(reads, capabilities);

        var initial = controller.matrix(
            PROJECT_ID, 30, "ALL", "COVERAGE", null, false,
            null, 100, null, null
        ).block();
        var cached = controller.matrix(
            PROJECT_ID, 30, "ALL", "COVERAGE", null, false,
            null, 100, null, "W/\"eqd-cohort-7\""
        ).block();

        assertThat(initial).isNotNull();
        assertThat(initial.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(initial.getHeaders().getETag()).isEqualTo("\"eqd-cohort-7\"");
        assertThat(initial.getHeaders().getCacheControl())
            .isEqualTo("no-store");
        assertThat(initial.getBody()).isSameAs(matrix);
        assertThat(cached).isNotNull();
        assertThat(cached.getStatusCode()).isEqualTo(HttpStatus.NOT_MODIFIED);
        assertThat(cached.getHeaders().getFirst(HttpHeaders.CACHE_CONTROL))
            .isEqualTo("no-store");
        assertThat(cached.getBody()).isNull();
    }

    @Test
    void disabledReadModelFailsClosedBeforeRepositoryRead() {
        PushEvaluatorQualityReadService reads = mock(
            PushEvaluatorQualityReadService.class
        );
        PushEvaluatorQualityCapabilitiesService capabilities = mock(
            PushEvaluatorQualityCapabilitiesService.class
        );
        when(capabilities.capabilities(PROJECT_ID)).thenReturn(Mono.just(
            access(List.of("READ_MODEL_FEATURE_DISABLED"))
        ));
        PushEvaluatorQualityReadController controller =
            new PushEvaluatorQualityReadController(reads, capabilities);

        StepVerifier.create(controller.matrix(
                PROJECT_ID, null, null, null, null, null,
                null, null, null, null
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                PushQualityFailure failure = (PushQualityFailure) error;
                assertThat(failure.kind()).isEqualTo(
                    PushQualityFailure.FailureKind.SERVICE_UNAVAILABLE
                );
                assertThat(failure.code()).isEqualTo(
                    "EVALUATOR_QUALITY_READ_MODEL_DISABLED"
                );
            })
            .verify();

        verify(reads, never()).matrix(any(), any());
    }

    private static Matrix matrix(Capabilities capabilities) {
        Instant now = Instant.parse("2026-08-30T10:00:00Z");
        return new Matrix(
            "snapshot-token", now.plusSeconds(300), "eqd-cohort-7", now,
            7L, "cohort-hash", List.of(), List.of(), null, false, 0,
            capabilities
        );
    }

    private static Capabilities access(List<String> reasons) {
        return new Capabilities(
            false, true, true, true, false, false, false, false, false,
            true, false, true, true, true, reasons
        );
    }
}
