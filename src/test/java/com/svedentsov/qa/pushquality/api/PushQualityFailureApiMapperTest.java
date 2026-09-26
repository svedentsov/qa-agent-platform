package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class PushQualityFailureApiMapperTest {

    @ParameterizedTest
    @MethodSource("statuses")
    void preservesEveryTypedFailureStatusAndReason(
            FailureKind kind,
            HttpStatus expected
    ) {
        PushQualityFailure failure = new PushQualityFailure(
                kind,
                "BOUNDED_REASON"
        );

        var mapped = PushQualityFailureApiMapper.toResponseStatus(
                failure
        );

        assertThat(mapped.getStatusCode()).isEqualTo(expected);
        assertThat(mapped.getReason()).isEqualTo("BOUNDED_REASON");
        assertThat(mapped.getCause()).isSameAs(failure);
        assertThat(failure.code()).isEqualTo("BOUNDED_REASON");
        assertThat(failure.stablePublicErrorCode()).isEqualTo("BOUNDED_REASON");
    }

    @Test
    void exposesOnlyStableMachineCodeWhenReasonHasDiagnosticSuffix() {
        PushQualityFailure failure = new PushQualityFailure(
                FailureKind.UNPROCESSABLE_ENTITY,
                "INVALID_EVALUATOR_QUALITY_POLICY: raw diagnostic"
        );

        assertThat(failure.code())
                .isEqualTo("INVALID_EVALUATOR_QUALITY_POLICY");
    }

    @Test
    void replacesFreeFormReasonWithBoundedGenericCode() {
        PushQualityFailure failure = new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "arbitrary user-facing explanation"
        );

        assertThat(failure.code()).isEqualTo("PUSH_QUALITY_REQUEST_FAILED");
    }

    @Test
    void filterMapsFailuresBeforeTheEstablishedGlobalHandler() {
        PushQualityFailure failure = new PushQualityFailure(
                FailureKind.CONFLICT,
                "VERSION_CONFLICT"
        );

        StepVerifier.create(new PushQualityFailureApiMapper()
                        .filter(
                                mock(ServerWebExchange.class),
                                ignored -> Mono.error(
                                        failure
                                )
                        ))
                .expectErrorSatisfies(error -> {
                    assertThat(error)
                            .isInstanceOf(
                                    ResponseStatusException.class
                            );
                    var mapped = (ResponseStatusException) error;
                    assertThat(mapped.getStatusCode())
                            .isEqualTo(HttpStatus.CONFLICT);
                    assertThat(mapped.getReason())
                            .isEqualTo("VERSION_CONFLICT");
                })
                .verify();
    }

    private static Stream<Arguments> statuses() {
        return Stream.of(
                Arguments.of(FailureKind.BAD_REQUEST,
                        HttpStatus.BAD_REQUEST),
                Arguments.of(FailureKind.UNAUTHORIZED,
                        HttpStatus.UNAUTHORIZED),
                Arguments.of(FailureKind.NOT_FOUND,
                        HttpStatus.NOT_FOUND),
                Arguments.of(FailureKind.CONFLICT,
                        HttpStatus.CONFLICT),
                Arguments.of(FailureKind.GONE, HttpStatus.GONE),
                Arguments.of(FailureKind.PRECONDITION_REQUIRED,
                        HttpStatus.PRECONDITION_REQUIRED),
                Arguments.of(FailureKind.PRECONDITION_FAILED,
                        HttpStatus.PRECONDITION_FAILED),
                Arguments.of(FailureKind.TOO_MANY_REQUESTS,
                        HttpStatus.TOO_MANY_REQUESTS),
                Arguments.of(FailureKind.UNPROCESSABLE_ENTITY,
                        HttpStatus.UNPROCESSABLE_ENTITY),
                Arguments.of(FailureKind.SERVICE_UNAVAILABLE,
                        HttpStatus.SERVICE_UNAVAILABLE)
        );
    }
}
