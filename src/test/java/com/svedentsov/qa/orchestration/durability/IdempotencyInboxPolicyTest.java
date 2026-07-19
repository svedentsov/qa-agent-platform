package com.svedentsov.qa.orchestration.durability;

import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdempotencyInboxPolicyTest {

    private final IdempotencyInboxPolicy policy = new IdempotencyInboxPolicy();

    @Test
    void missingEntryAcceptsOneNewEffect() {
        IdempotencyInboxPolicy.Request request = request("key", "fingerprint", "consumer");

        assertThat(policy.decide(request, Optional.empty()))
                .isEqualTo(new IdempotencyInboxPolicy.Decision.AcceptNew(request));
    }

    @Test
    void exactReplayDecisionIsExhaustiveAcrossInboxStates() {
        IdempotencyInboxPolicy.Request request = request("key", "fingerprint", "consumer");
        for (IdempotencyInboxPolicy.InboxStatus status
                : IdempotencyInboxPolicy.InboxStatus.values()) {
            IdempotencyInboxPolicy.InboxEntry entry = entry(request, status);
            IdempotencyInboxPolicy.Decision decision = policy.decide(request, Optional.of(entry));
            switch (status) {
                case PROCESSING -> assertThat(decision)
                        .isEqualTo(new IdempotencyInboxPolicy.Decision.AlreadyProcessing(
                                "key", "consumer"));
                case COMPLETED -> assertThat(decision)
                        .isEqualTo(new IdempotencyInboxPolicy.Decision.ReplayReceipt(
                                "key", "consumer", "receipt-1"));
                case REJECTED -> assertThat(decision)
                        .isEqualTo(new IdempotencyInboxPolicy.Decision.ReplayFailure(
                                "key", "consumer", "PERMANENT"));
            }
        }
    }

    @Test
    void keyFingerprintAndConsumerMustAllMatchBeforeReplay() {
        IdempotencyInboxPolicy.Request persisted = request("key", "fingerprint", "consumer");
        IdempotencyInboxPolicy.InboxEntry entry = entry(
                persisted,
                IdempotencyInboxPolicy.InboxStatus.COMPLETED);

        assertConflict(
                policy.decide(request("other-key", "fingerprint", "consumer"), Optional.of(entry)),
                IdempotencyInboxPolicy.ConflictField.IDEMPOTENCY_KEY);
        assertConflict(
                policy.decide(request("key", "other-fingerprint", "consumer"), Optional.of(entry)),
                IdempotencyInboxPolicy.ConflictField.REQUEST_FINGERPRINT);
        assertConflict(
                policy.decide(request("key", "fingerprint", "other-consumer"), Optional.of(entry)),
                IdempotencyInboxPolicy.ConflictField.CONSUMER);
    }

    @Test
    void generatedExactRequestsReplayAndPayloadChangesConflict() {
        for (int sample = 0; sample < 1_000; sample++) {
            String key = "key-" + UUID.randomUUID();
            String fingerprint = "sha256-" + UUID.randomUUID();
            String consumer = "consumer-" + sample;
            IdempotencyInboxPolicy.Request request = request(key, fingerprint, consumer);
            IdempotencyInboxPolicy.InboxEntry entry = entry(
                    request,
                    IdempotencyInboxPolicy.InboxStatus.COMPLETED);

            assertThat(policy.decide(request, Optional.of(entry)))
                    .isInstanceOf(IdempotencyInboxPolicy.Decision.ReplayReceipt.class);
            assertConflict(
                    policy.decide(
                            request(key, fingerprint + "-changed", consumer),
                            Optional.of(entry)),
                    IdempotencyInboxPolicy.ConflictField.REQUEST_FINGERPRINT);
        }
    }

    @Test
    void inboxStateShapeIsStrict() {
        assertThatThrownBy(() -> new IdempotencyInboxPolicy.InboxEntry(
                "key", "fingerprint", "consumer",
                IdempotencyInboxPolicy.InboxStatus.PROCESSING,
                "unexpected-receipt", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IdempotencyInboxPolicy.InboxEntry(
                "key", "fingerprint", "consumer",
                IdempotencyInboxPolicy.InboxStatus.COMPLETED,
                null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IdempotencyInboxPolicy.InboxEntry(
                "key", "fingerprint", "consumer",
                IdempotencyInboxPolicy.InboxStatus.REJECTED,
                null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private void assertConflict(
            IdempotencyInboxPolicy.Decision decision,
            IdempotencyInboxPolicy.ConflictField field
    ) {
        assertThat(decision)
                .isInstanceOfSatisfying(
                        IdempotencyInboxPolicy.Decision.Conflict.class,
                        conflict -> assertThat(conflict.field()).isEqualTo(field));
    }

    private IdempotencyInboxPolicy.Request request(
            String key,
            String fingerprint,
            String consumer
    ) {
        return new IdempotencyInboxPolicy.Request(key, fingerprint, consumer);
    }

    private IdempotencyInboxPolicy.InboxEntry entry(
            IdempotencyInboxPolicy.Request request,
            IdempotencyInboxPolicy.InboxStatus status
    ) {
        return new IdempotencyInboxPolicy.InboxEntry(
                request.idempotencyKey(),
                request.requestFingerprint(),
                request.consumer(),
                status,
                status == IdempotencyInboxPolicy.InboxStatus.COMPLETED ? "receipt-1" : null,
                status == IdempotencyInboxPolicy.InboxStatus.REJECTED ? "PERMANENT" : null);
    }
}
