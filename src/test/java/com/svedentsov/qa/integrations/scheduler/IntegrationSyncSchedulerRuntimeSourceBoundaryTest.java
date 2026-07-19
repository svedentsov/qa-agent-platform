package com.svedentsov.qa.integrations.scheduler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import com.svedentsov.qa.crawler.confluence.ConfluenceCrawlerService;
import com.svedentsov.qa.integrations.domain.IntegrationConfig;
import com.svedentsov.qa.integrations.domain.IntegrationRepository;
import com.svedentsov.qa.integrations.service.IntegrationCanonicalAuditProducer;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IntegrationSyncSchedulerRuntimeSourceBoundaryTest {

    @Test
    void completedDeliveryReceiptAndCanonicalEventShareAttemptCoordinates() {
        IntegrationRepository repository = mock(IntegrationRepository.class);
        ConfluenceCrawlerService crawler = mock(ConfluenceCrawlerService.class);
        UUID integrationId = UUID.randomUUID();
        IntegrationConfig config = IntegrationConfig.builder()
                .id(integrationId)
                .name("Confluence docs")
                .type(IntegrationConfig.IntegrationType.CONFLUENCE)
                .syncFrequency("* * * * * *")
                .isActive(true)
                .customParams(Json.of("{\"spaceKey\":\"DOC\"}"))
                .updatedAt(OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(2))
                .build();
        when(repository.findAll()).thenReturn(Flux.just(config));
        when(crawler.crawlSpaceAsync("DOC", "docs", integrationId)).thenReturn(Mono.just(true));
        IntegrationSyncScheduler scheduler = new IntegrationSyncScheduler(
                repository, crawler, new ObjectMapper()
        );
        AtomicReference<AuditRuntimeSourceReceipt> receipt = new AtomicReference<>();
        AtomicReference<DeliveryCall> canonical = new AtomicReference<>();
        scheduler.configureRuntimeSourceReceipts(value ->
                Mono.fromRunnable(() -> receipt.set(value))
        );
        scheduler.configureCanonicalAuditProducer(recordingCanonical(canonical));

        scheduler.scheduleIntegrations().block();

        assertThat(receipt.get()).isNotNull();
        assertThat(canonical.get()).isNotNull();
        assertThat(receipt.get().producerId()).isEqualTo("integration-boundary");
        assertThat(receipt.get().expectedEventType()).isEqualTo("integration.delivery.completed");
        assertThat(receipt.get().sourceRecordType()).isEqualTo("integration_delivery_attempt");
        assertThat(receipt.get().sourceRecordId()).isEqualTo(canonical.get().attemptId().toString());
        assertThat(receipt.get().occurredAt()).isEqualTo(canonical.get().occurredAt());
        assertThat(canonical.get().integrationId()).isEqualTo(integrationId);
    }

    private IntegrationCanonicalAuditProducer recordingCanonical(
            AtomicReference<DeliveryCall> target
    ) {
        return new IntegrationCanonicalAuditProducer() {
            @Override
            public Mono<Void> configurationUpdated(
                    UUID mutationId,
                    Instant occurredAt,
                    UUID integrationId,
                    String integrationType,
                    boolean before,
                    boolean after
            ) {
                return Mono.empty();
            }

            @Override
            public Mono<Void> deliveryCompleted(
                    UUID attemptId,
                    Instant occurredAt,
                    UUID integrationId,
                    String integrationType
            ) {
                return Mono.fromRunnable(() -> target.set(new DeliveryCall(
                        attemptId, occurredAt, integrationId
                )));
            }

            @Override
            public Mono<Void> deliveryFailed(
                    UUID attemptId,
                    Instant occurredAt,
                    UUID integrationId,
                    String integrationType,
                    String failureCode
            ) {
                return Mono.empty();
            }
        };
    }

    private record DeliveryCall(UUID attemptId, Instant occurredAt, UUID integrationId) {
    }
}
