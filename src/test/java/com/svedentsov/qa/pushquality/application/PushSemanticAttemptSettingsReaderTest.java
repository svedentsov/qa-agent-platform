package com.svedentsov.qa.pushquality.application;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.svedentsov.qa.pushquality.application.PushSemanticAttemptSettingsReader.Origin.*;

class PushSemanticAttemptSettingsReaderTest {
    private final UUID project = UUID.randomUUID(), run = UUID.randomUUID(), batch = UUID.randomUUID(), attempt = UUID.randomUUID();
    private final PushSemanticLlmSettingsPort port = mock(PushSemanticLlmSettingsPort.class);
    private final PushSemanticAttemptSettingsReader reader = new PushSemanticAttemptSettingsReader(port);

    private PushSemanticLlmSettingsPort.Settings value(UUID p, UUID r, UUID b, UUID a) {
        return new PushSemanticLlmSettingsPort.Settings(p, r, b, a, "CONFIGURABLE_EVALUATOR_EXECUTE", "historical-model", null, null);
    }

    @Test void physicalIdentityIsRetainedAndCacheIsNotQueried() {
        var saved = value(project, run, batch, attempt);
        when(port.findSettings(project, run, batch, attempt)).thenReturn(Mono.just(saved));
        assertThat(reader.read(project, run, batch, attempt).block())
            .isEqualTo(new PushSemanticAttemptSettingsReader.Result(PHYSICAL, saved));
        verify(port, never()).findCacheSourceSettings(any(), any(), any(), any());
    }

    @Test void cachePreservesOriginalRunBatchAndAttempt() {
        var source = value(project, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        when(port.findSettings(project, run, batch, attempt)).thenReturn(Mono.empty());
        when(port.findCacheSourceSettings(project, run, batch, attempt)).thenReturn(Mono.just(source));
        assertThat(reader.read(project, run, batch, attempt).block())
            .isEqualTo(new PushSemanticAttemptSettingsReader.Result(CACHE_SOURCE, source));
    }

    @Test void absentHistoricalLineageRemainsUnavailable() {
        when(port.findSettings(project, run, batch, attempt)).thenReturn(Mono.empty());
        when(port.findCacheSourceSettings(project, run, batch, attempt)).thenReturn(Mono.empty());
        var result = reader.read(project, run, batch, attempt).block();
        assertThat(result.origin()).isEqualTo(UNAVAILABLE);
        assertThat(result.physical()).isNull();
        assertThat(result.compare(mock(PushEvaluatorTestDependencies.class))).isEqualTo(PushSemanticLlmSettingsPort.Match.UNKNOWN);
    }

    @Test void everyPhysicalScopeDimensionIsChecked() {
        for (var wrong : java.util.List.of(value(UUID.randomUUID(),run,batch,attempt), value(project,UUID.randomUUID(),batch,attempt),
            value(project,run,UUID.randomUUID(),attempt), value(project,run,batch,UUID.randomUUID()))) {
            when(port.findSettings(project, run, batch, attempt)).thenReturn(Mono.just(wrong));
            assertThatThrownBy(() -> reader.read(project, run, batch, attempt).block()).hasMessage("PHYSICAL_SETTINGS_SCOPE_MISMATCH");
        }
        verify(port, never()).findCacheSourceSettings(any(), any(), any(), any());
    }

    @Test void foreignOrSelfCacheSourceIsRejected() {
        when(port.findSettings(project, run, batch, attempt)).thenReturn(Mono.empty());
        for (var wrong : java.util.List.of(value(UUID.randomUUID(),run,batch,UUID.randomUUID()), value(project,run,batch,attempt))) {
            when(port.findCacheSourceSettings(project, run, batch, attempt)).thenReturn(Mono.just(wrong));
            assertThatThrownBy(() -> reader.read(project, run, batch, attempt).block()).hasMessage("CACHE_SETTINGS_SCOPE_MISMATCH");
        }
    }

    @Test void storageFailureIsNotConvertedToMissingEvidence() {
        var failure = new IllegalStateException("storage unavailable");
        when(port.findSettings(project, run, batch, attempt)).thenReturn(Mono.error(failure));
        assertThatThrownBy(() -> reader.read(project, run, batch, attempt).block()).isSameAs(failure);
        verify(port, never()).findCacheSourceSettings(any(), any(), any(), any());
    }

    @Test void cacheStorageFailureIsNotConvertedToMissingEvidence() {
        var failure = new IllegalStateException("cache storage unavailable");
        when(port.findSettings(project, run, batch, attempt)).thenReturn(Mono.empty());
        when(port.findCacheSourceSettings(project, run, batch, attempt)).thenReturn(Mono.error(failure));
        assertThatThrownBy(() -> reader.read(project, run, batch, attempt).block()).isSameAs(failure);
    }

    @Test void resultCannotClaimPhysicalEvidenceWithoutSettings() {
        assertThatThrownBy(() -> new PushSemanticAttemptSettingsReader.Result(PHYSICAL, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PushSemanticAttemptSettingsReader.Result(UNAVAILABLE, value(project,run,batch,attempt)))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
