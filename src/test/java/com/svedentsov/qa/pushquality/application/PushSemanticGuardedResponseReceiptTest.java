package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

class PushSemanticGuardedResponseReceiptTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test void capturesExactOpaqueGuardMetadataWithoutSourceOrReasoning() throws Exception {
        var guarded = PushSemanticGuardedReceiptFixture.guarded(true);
        var receipt = PushSemanticGuardedResponseReceipt.capture(guarded);
        assertThat(receipt.providerOutputDigest()).isEqualTo(guarded.outputDigest());
        assertThat(receipt.securedRequestDigest()).isEqualTo(guarded.securedRequestDigest());
        assertThat(receipt.providerReasoningDiscarded()).isTrue();
        assertThat(receipt.inputTokens()).isEqualTo(12);
        assertThat(receipt.outputTokens()).isEqualTo(7);
        assertThat(receipt.totalDurationNanos()).isEqualTo(100);
        assertThat(receipt.matchesOutput(guarded.structuredOutput())).isTrue();
        assertThat(receipt.matchesOutput(guarded.structuredOutput() + " ")).isFalse();
        var json = mapper.writeValueAsString(receipt);
        assertThat(json).doesNotContain("PRIVATE_REASONING_SENTINEL", "Привет", "Заголовок", "structuredOutput");
        assertThat(mapper.readValue(json, PushSemanticGuardedResponseReceipt.class)).isEqualTo(receipt);
    }

    @Test void rejectsMissingAndTamperedMetadata() throws Exception {
        var receipt = PushSemanticGuardedResponseReceipt.capture(PushSemanticGuardedReceiptFixture.guarded(false));
        var original = mapper.valueToTree(receipt);
        for (String field : java.util.List.of("digest", "providerReasoningDiscarded", "inputTokens", "outputTokens", "totalDurationNanos", "taskType")) {
            var changed = ((com.fasterxml.jackson.databind.node.ObjectNode) original).deepCopy(); changed.remove(field);
            assertThatThrownBy(() -> mapper.treeToValue(changed, PushSemanticGuardedResponseReceipt.class)).isInstanceOf(Exception.class);
        }
        for (String field : java.util.List.of("securedRequestDigest", "providerOutputDigest", "digest")) {
            var changed = ((com.fasterxml.jackson.databind.node.ObjectNode) original).deepCopy(); changed.put(field, "0".repeat(64));
            assertThatThrownBy(() -> mapper.treeToValue(changed, PushSemanticGuardedResponseReceipt.class)).isInstanceOf(Exception.class);
        }
        assertThatThrownBy(() -> new PushSemanticGuardedResponseReceipt(receipt.receiptVersion(), receipt.taskType(), receipt.securedRequestDigest(),
            receipt.providerOutputDigest(), false, -1, 0, 0L, receipt.digest())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PushSemanticGuardedResponseReceipt.capture(null)).isInstanceOf(NullPointerException.class);
    }

    @Test void exchangeRequiresExactResponseAndTaskButLegacyIsUnknown() {
        var guarded = PushSemanticGuardedReceiptFixture.guarded(false);
        var receipt = PushSemanticGuardedResponseReceipt.capture(guarded);
        assertThat(exchange(receipt, guarded.structuredOutput(), receipt.taskType().name()).guardedResponseReceipt()).isEqualTo(receipt);
        assertThatThrownBy(() -> exchange(receipt, "{}", receipt.taskType().name())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> exchange(receipt, null, receipt.taskType().name())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> exchange(receipt, guarded.structuredOutput(), "ANOTHER_TASK")).isInstanceOf(IllegalArgumentException.class);
        assertThat(new PushSemanticLlmExchangePort.Exchange(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            receipt.taskType().name(), null, "model", "prompt", "request", "{}", null,
            false, null, null, null, null, null, null, null, null, null, null).guardedResponseReceipt()).isNull();
    }

    @Test void bindsOnlyAvailableConfirmedTelemetry() {
        var guarded = PushSemanticGuardedReceiptFixture.guarded(false);
        var receipt = PushSemanticGuardedResponseReceipt.capture(guarded);
        java.util.function.BiFunction<Integer, Long, PushSemanticLlmExchangePort.Exchange> create = (input, duration) ->
            new PushSemanticLlmExchangePort.Exchange(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                guarded.taskType().name(), "provider", "model", "prompt", "request", guarded.structuredOutput(), null,
                true, input, 7, duration == null ? null : 1L, duration == null ? null : 1L, duration,
                duration == null ? null : 0L, null, null, null, receipt);
        assertThat(create.apply(12, 100L).guardedResponseReceipt()).isEqualTo(receipt);
        assertThatThrownBy(() -> create.apply(13, 100L)).hasMessageContaining("telemetry binding");
        assertThatThrownBy(() -> create.apply(12, 101L)).hasMessageContaining("telemetry binding");
        assertThat(create.apply(12, null).providerTotalDurationNanos()).isNull();
        var unknown = exchange(receipt, guarded.structuredOutput(), guarded.taskType().name());
        assertThat(unknown.tokenUsageConfirmed()).isFalse();
        assertThat(unknown.inputTokens()).isNull();
        assertThat(unknown.outputTokens()).isNull();
    }

    private PushSemanticLlmExchangePort.Exchange exchange(PushSemanticGuardedResponseReceipt receipt, String text, String task) {
        return new PushSemanticLlmExchangePort.Exchange(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), task,
            "provider", "model", "prompt", "request", text, text == null ? "UNKNOWN" : null,
            false, null, null, null, null, null, null, null, null, null, receipt);
    }
}
