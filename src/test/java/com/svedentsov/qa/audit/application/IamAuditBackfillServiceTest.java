package com.svedentsov.qa.audit.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.infrastructure.AuditSourceConflictException;
import com.svedentsov.qa.audit.infrastructure.IamAuditBackfillRepository;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IamAuditBackfillServiceTest {

    @Test
    void accountsForSourceConflictWithoutPuttingLegacyPayloadIntoReport() {
        Instant occurredAt = Instant.parse("2026-07-01T12:00:00Z");
        UUID sourceId = UUID.fromString("00000000-0000-0000-0000-000000000901");
        UUID actorId = UUID.fromString("00000000-0000-0000-0000-000000000902");
        UUID targetId = UUID.fromString("00000000-0000-0000-0000-000000000903");
        IamAuditBackfillPosition position = new IamAuditBackfillPosition(occurredAt, sourceId);
        IamLegacyAuditRow row = new IamLegacyAuditRow(
                sourceId, occurredAt, "USER_CREATED", "SUCCESS",
                actorId, "private-actor@example.test", "HUMAN",
                "USER", targetId, "private-correlation", "127.0.0.1",
                Map.of("after", Map.of("email", "private-target@example.test"))
        );

        IamAuditBackfillRepository repository = mock(IamAuditBackfillRepository.class);
        when(repository.highWatermark()).thenReturn(Mono.just(position));
        when(repository.loadBatch(null, position, 10)).thenReturn(Flux.just(row));
        when(repository.findExistingProvenance(sourceId, 0)).thenReturn(Mono.empty());
        AuditEventStore conflictingStore = event -> Mono.error(new AuditSourceConflictException(
                "private-target@example.test must not escape through the report"
        ));
        AuditEventFactory factory = new AuditEventFactory(
                new ObjectMapper().findAndRegisterModules(), "test",
                Clock.fixed(occurredAt.plusSeconds(1), ZoneOffset.UTC), UUID::randomUUID
        );
        IamAuditBackfillService service = new IamAuditBackfillService(
                repository, new IamLegacyAuditEventMapper(), factory, conflictingStore,
                Clock.fixed(occurredAt.plusSeconds(2), ZoneOffset.UTC)
        );

        IamAuditBackfillReport report = service.run(new IamAuditBackfillRequest(
                false, 10, 1, null
        )).block();

        assertThat(report).isNotNull();
        assertThat(report.conflictingEvents()).isEqualTo(1);
        assertThat(report.writtenEvents()).isZero();
        assertThat(report.expectedEvents()).isEqualTo(1);
        assertThat(report.actualEvents()).isZero();
        assertThat(report.missingEvents()).isEqualTo(1);
        assertThat(report.coverageKnown()).isTrue();
        assertThat(report.coverageComplete()).isFalse();
        assertThat(report.healthy()).isFalse();
        assertThat(report.toString())
                .doesNotContain("private-target", "private-actor", "private-correlation");
    }

    @Test
    void checkpointPropertyRequiresCompleteSnapshotCoordinates() {
        IamAuditBackfillProperties properties = new IamAuditBackfillProperties();
        properties.setCursorOccurredAt(Instant.parse("2026-07-01T12:00:00Z"));
        properties.setCursorEventId(UUID.fromString("00000000-0000-0000-0000-000000000911"));

        org.assertj.core.api.Assertions.assertThatThrownBy(properties::request)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("snapshot upper bound");
    }
}
