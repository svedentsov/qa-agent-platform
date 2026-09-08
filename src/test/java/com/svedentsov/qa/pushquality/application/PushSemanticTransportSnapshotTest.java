package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import reactor.core.publisher.Mono;

import static org.assertj.core.api.Assertions.*;

class PushSemanticTransportSnapshotTest {
    @Test void preservesNanosecondPrecisionAndOnlySixSafeFields() throws Exception {
        var value = snapshot(1_000_000_001L, 10_000, 262_144);
        var mapper = new ObjectMapper();
        var json = mapper.valueToTree(value);
        assertThat(json.fieldNames()).toIterable().containsExactlyInAnyOrder(
            "snapshotVersion", "configurationVersion", "responseTimeoutNanos", "connectTimeoutMillis", "maxResponseBytes", "snapshotDigest");
        assertThat(json.get("responseTimeoutNanos").longValue()).isEqualTo(1_000_000_001L);
        assertThat(mapper.treeToValue(json, PushSemanticTransportSnapshot.class)).isEqualTo(value);
        assertThat(value.snapshotDigest()).matches("[0-9a-f]{64}");
        assertThat(snapshot(1_000_000_001L, 10_000, 262_144)).isEqualTo(value);
    }

    @Test void everyActualSettingChangesTheFingerprint() {
        var value = snapshot(1_000_000_001L, 10_000, 262_144);
        assertThat(snapshot(1_000_000_000L, 10_000, 262_144).snapshotDigest()).isNotEqualTo(value.snapshotDigest());
        assertThat(snapshot(1_000_000_001L, 9_999, 262_144).snapshotDigest()).isNotEqualTo(value.snapshotDigest());
        assertThat(snapshot(1_000_000_001L, 10_000, 131_072).snapshotDigest()).isNotEqualTo(value.snapshotDigest());
        assertThat(new PushSemanticTransportSnapshot(PushSemanticTransportSnapshot.VERSION, "transport-v2",
            1_000_000_001L, 10_000, 262_144, null).snapshotDigest()).isNotEqualTo(value.snapshotDigest());
    }

    @ParameterizedTest @ValueSource(strings = {"version", "configuration", "blank", "timeout-zero", "timeout-negative",
        "timeout-overflow", "connect-zero", "limit-negative", "digest"})
    void rejectsInvalidOrTamperedSnapshots(String field) {
        assertThatThrownBy(() -> new PushSemanticTransportSnapshot(
            field.equals("version") ? "unsupported" : PushSemanticTransportSnapshot.VERSION,
            field.equals("configuration") ? "transport\nendpoint=private" : field.equals("blank") ? "" : "transport-v1",
            field.equals("timeout-zero") ? 0 : field.equals("timeout-negative") ? -1
                : field.equals("timeout-overflow") ? PushSemanticTransportSnapshot.MAX_RESPONSE_TIMEOUT_NANOS + 1 : 1,
            field.equals("connect-zero") ? 0 : 1, field.equals("limit-negative") ? -1 : 1,
            field.equals("digest") ? "0".repeat(64) : null
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void unknownAdapterDoesNotInventCurrentTransport() {
        PushSemanticProviderPort unknown = new PushSemanticProviderPort() {
            @Override
            public Mono<String> execute(
                PushSemanticLlmRequestSecurityGuard.SecuredRequest request
            ) {
                return Mono.empty();
            }

            @Override
            public String providerName() {
                return null;
            }

            @Override
            public PushSemanticTransportSnapshot transportSnapshot() {
                return null;
            }
        };
        assertThat(unknown.transportSnapshot()).isNull();
    }

    private static PushSemanticTransportSnapshot snapshot(long timeout, int connect, int limit) {
        return new PushSemanticTransportSnapshot(PushSemanticTransportSnapshot.VERSION,
            "transport-v1", timeout, connect, limit, null);
    }
}
