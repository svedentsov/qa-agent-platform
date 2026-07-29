package com.svedentsov.qa.audit.infrastructure;

import com.svedentsov.qa.audit.application.AuditRuntimeSourceReceiptOwnershipValidator;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.FetchSpec;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AuditRuntimeSourceReceiptWriterAdapterTest {

    @Test
    void writeBoundaryUsesAnIndependentWritableTransaction() throws Exception {
        Transactional transaction = PostgresAuditRuntimeSourceReceiptWriter.class
                .getMethod("register", AuditRuntimeSourceReceipt.class)
                .getAnnotation(Transactional.class);

        org.assertj.core.api.Assertions.assertThat(transaction).isNotNull();
        org.assertj.core.api.Assertions.assertThat(transaction.propagation())
                .isEqualTo(Propagation.REQUIRES_NEW);
        org.assertj.core.api.Assertions.assertThat(transaction.readOnly()).isFalse();

        Transactional joined = PostgresAuditRuntimeSourceReceiptWriter.class
                .getMethod(
                        "registerInCurrentTransaction",
                        AuditRuntimeSourceReceipt.class
                )
                .getAnnotation(Transactional.class);
        org.assertj.core.api.Assertions.assertThat(joined).isNotNull();
        org.assertj.core.api.Assertions.assertThat(joined.propagation())
                .isEqualTo(Propagation.MANDATORY);
        org.assertj.core.api.Assertions.assertThat(joined.readOnly()).isFalse();
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void validOwnershipReachesTheInsertBoundary() {
        DatabaseClient databaseClient = mock(DatabaseClient.class);
        DatabaseClient.GenericExecuteSpec insert = mock(
                DatabaseClient.GenericExecuteSpec.class,
                RETURNS_SELF
        );
        FetchSpec<Map<String, Object>> fetch = mock(FetchSpec.class);
        when(databaseClient.sql(anyString())).thenReturn(insert);
        when(insert.fetch()).thenReturn((FetchSpec) fetch);
        when(fetch.rowsUpdated()).thenReturn(Mono.just(1L));
        PostgresAuditRuntimeSourceReceiptWriter writer = writer(databaseClient);

        StepVerifier.create(writer.register(validReceipt()))
                .verifyComplete();
    }

    @Test
    void crossOwnerEventIsRejectedBeforeDatabaseInteraction() {
        DatabaseClient databaseClient = mock(DatabaseClient.class);
        PostgresAuditRuntimeSourceReceiptWriter writer = writer(databaseClient);
        AuditRuntimeSourceReceipt invalid = new AuditRuntimeSourceReceipt(
                "authentication-boundary",
                "system.settings.updated",
                Instant.parse("2026-07-19T12:00:00Z"),
                "auth",
                "login_attempt",
                "attempt-1",
                0
        );

        StepVerifier.create(writer.register(invalid))
                .expectErrorSatisfies(error -> org.assertj.core.api.Assertions.assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("Runtime receipt event type is not owned by producer authentication-boundary"))
                .verify();
        verifyNoInteractions(databaseClient);
    }

    private PostgresAuditRuntimeSourceReceiptWriter writer(DatabaseClient databaseClient) {
        return new PostgresAuditRuntimeSourceReceiptWriter(
                databaseClient,
                new AuditRuntimeSourceReceiptOwnershipValidator()
        );
    }

    private AuditRuntimeSourceReceipt validReceipt() {
        return new AuditRuntimeSourceReceipt(
                "authentication-boundary",
                "auth.login.succeeded",
                Instant.parse("2026-07-19T12:00:00Z"),
                "auth",
                "login_attempt",
                "attempt-1",
                0
        );
    }
}
