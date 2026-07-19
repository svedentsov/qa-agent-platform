package com.svedentsov.qa.shared.config;

import com.svedentsov.qa.agent.config.CiProperties;
import com.svedentsov.qa.agent.config.GitProperties;
import com.svedentsov.qa.agent.config.JiraProperties;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import com.svedentsov.qa.crawler.confluence.ConfluenceProperties;
import com.svedentsov.qa.rag.domain.reranking.RerankingProperties;
import com.svedentsov.qa.rag.retrieval.RetrievalProperties;
import com.svedentsov.qa.shared.config.domain.SystemSetting;
import com.svedentsov.qa.shared.config.domain.SystemSettingsRepository;
import com.svedentsov.qa.shared.config.properties.AccessibilityScannerProperties;
import com.svedentsov.qa.shared.llm.LlmRouterService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.boot.autoconfigure.r2dbc.R2dbcProperties;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SystemSettingsRuntimeSourceBoundaryTest {

    @Test
    void updateReceiptAndCanonicalEventShareTheSameTechnicalCoordinates() {
        SystemSettingsRepository repository = mock(SystemSettingsRepository.class);
        when(repository.findById("app.security.session.policy")).thenReturn(Mono.empty());
        when(repository.save(any(SystemSetting.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        AtomicReference<AuditRuntimeSourceReceipt> receipt = new AtomicReference<>();
        AtomicReference<SettingsCall> canonical = new AtomicReference<>();
        SystemSettingsService service = service(repository);
        service.configureRuntimeSourceReceipts(recording(receipt));
        service.configureCanonicalAuditProducer(new SystemSettingsCanonicalAuditProducer() {
            @Override
            public Mono<Void> settingUpdated(
                    UUID mutationId,
                    Instant occurredAt,
                    String settingKey,
                    boolean existedBefore
            ) {
                return Mono.fromRunnable(() -> canonical.set(new SettingsCall(
                        mutationId, occurredAt, settingKey, existedBefore
                )));
            }

            @Override
            public Mono<Void> settingsReset(UUID mutationId, Instant occurredAt) {
                return Mono.empty();
            }
        });

        service.updateSetting("app.security.session.policy", "PRIVATE_SETTING_VALUE").block();

        assertThat(receipt.get()).isNotNull();
        assertThat(canonical.get()).isNotNull();
        assertThat(receipt.get().producerId()).isEqualTo("system-settings-boundary");
        assertThat(receipt.get().expectedEventType()).isEqualTo("system.settings.updated");
        assertThat(receipt.get().sourceSystem()).isEqualTo("settings");
        assertThat(receipt.get().sourceRecordType()).isEqualTo("system_settings_mutation");
        assertThat(receipt.get().sourceRecordId()).isEqualTo(canonical.get().id().toString());
        assertThat(receipt.get().occurredAt()).isEqualTo(canonical.get().occurredAt());
        assertThat(receipt.get().toString()).doesNotContain("PRIVATE_SETTING_VALUE");
        assertThat(canonical.get().key()).isEqualTo("app.security.session.policy");
        assertThat(canonical.get().existedBefore()).isFalse();
    }

    private AuditRuntimeSourceReceiptWriter recording(
            AtomicReference<AuditRuntimeSourceReceipt> target
    ) {
        return value -> Mono.fromRunnable(() -> target.set(value));
    }

    private SystemSettingsService service(SystemSettingsRepository repository) {
        return new SystemSettingsService(
                repository,
                mock(LlmRouterService.LlmProperties.class),
                mock(RetrievalProperties.class),
                mock(RerankingProperties.class),
                mock(R2dbcProperties.class),
                mock(JiraProperties.class),
                mock(ConfluenceProperties.class),
                mock(GitProperties.class),
                mock(CiProperties.class),
                mock(AccessibilityScannerProperties.class),
                mock(OllamaApi.class)
        );
    }

    private record SettingsCall(
            UUID id,
            Instant occurredAt,
            String key,
            boolean existedBefore
    ) {
    }
}
