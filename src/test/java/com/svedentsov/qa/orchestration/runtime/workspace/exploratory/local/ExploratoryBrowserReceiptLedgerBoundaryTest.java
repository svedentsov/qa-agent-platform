package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExploratoryBrowserReceiptLedgerBoundaryTest {
    private static final String HASH_A = "a".repeat(64);
    private static final String HASH_B = "b".repeat(64);
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private final UUID receiptId = UUID.randomUUID();
    private final UUID workspaceId = UUID.randomUUID();
    private final UUID journeyId = UUID.randomUUID();
    private final UUID runId = UUID.randomUUID();
    private final UUID sessionId = UUID.randomUUID();

    @Test
    void storedReceiptMatchesOnlyAnExactlyIdenticalCommand() {
        ExploratoryBrowserReceiptLedger.AppendCommand exact = command(
            ExploratoryBrowserReceiptLedger.Operation.OPEN,
            receiptId, workspaceId, journeyId, runId, sessionId,
            "key", HASH_A, "request", HASH_A, "claim", HASH_A, NOW);
        ExploratoryBrowserReceiptLedger.StoredReceipt stored = new ExploratoryBrowserReceiptLedger.StoredReceipt(
            exact.operation(), exact.receiptId(), exact.workspaceId(), exact.journeyId(), exact.runId(),
            exact.sessionId(), exact.idempotencyKey(), exact.requestHash(), exact.requestJson(),
            exact.claimHash(), exact.claimJson(), exact.documentHash(), exact.createdAt());

        assertThat(stored.matches(exact)).isTrue();
        List<ExploratoryBrowserReceiptLedger.AppendCommand> mismatches = List.of(
            command(ExploratoryBrowserReceiptLedger.Operation.CLOSE, receiptId, workspaceId, journeyId, runId, sessionId, "key", HASH_A, "request", HASH_A, "claim", HASH_A, NOW),
            command(ExploratoryBrowserReceiptLedger.Operation.OPEN, UUID.randomUUID(), workspaceId, journeyId, runId, sessionId, "key", HASH_A, "request", HASH_A, "claim", HASH_A, NOW),
            command(ExploratoryBrowserReceiptLedger.Operation.OPEN, receiptId, UUID.randomUUID(), journeyId, runId, sessionId, "key", HASH_A, "request", HASH_A, "claim", HASH_A, NOW),
            command(ExploratoryBrowserReceiptLedger.Operation.OPEN, receiptId, workspaceId, UUID.randomUUID(), runId, sessionId, "key", HASH_A, "request", HASH_A, "claim", HASH_A, NOW),
            command(ExploratoryBrowserReceiptLedger.Operation.OPEN, receiptId, workspaceId, journeyId, UUID.randomUUID(), sessionId, "key", HASH_A, "request", HASH_A, "claim", HASH_A, NOW),
            command(ExploratoryBrowserReceiptLedger.Operation.OPEN, receiptId, workspaceId, journeyId, runId, UUID.randomUUID(), "key", HASH_A, "request", HASH_A, "claim", HASH_A, NOW),
            command(ExploratoryBrowserReceiptLedger.Operation.OPEN, receiptId, workspaceId, journeyId, runId, sessionId, "other", HASH_A, "request", HASH_A, "claim", HASH_A, NOW),
            command(ExploratoryBrowserReceiptLedger.Operation.OPEN, receiptId, workspaceId, journeyId, runId, sessionId, "key", HASH_B, "request", HASH_A, "claim", HASH_A, NOW),
            command(ExploratoryBrowserReceiptLedger.Operation.OPEN, receiptId, workspaceId, journeyId, runId, sessionId, "key", HASH_A, "other", HASH_A, "claim", HASH_A, NOW),
            command(ExploratoryBrowserReceiptLedger.Operation.OPEN, receiptId, workspaceId, journeyId, runId, sessionId, "key", HASH_A, "request", HASH_B, "claim", HASH_A, NOW),
            command(ExploratoryBrowserReceiptLedger.Operation.OPEN, receiptId, workspaceId, journeyId, runId, sessionId, "key", HASH_A, "request", HASH_A, "other", HASH_A, NOW),
            command(ExploratoryBrowserReceiptLedger.Operation.OPEN, receiptId, workspaceId, journeyId, runId, sessionId, "key", HASH_A, "request", HASH_A, "claim", HASH_B, NOW),
            command(ExploratoryBrowserReceiptLedger.Operation.OPEN, receiptId, workspaceId, journeyId, runId, sessionId, "key", HASH_A, "request", HASH_A, "claim", HASH_A, NOW.plusSeconds(1))
        );
        assertThat(mismatches).noneMatch(stored::matches);
    }

    @Test
    void appendCommandRejectsMissingBlankAndMalformedText() {
        assertThatThrownBy(() -> command(ExploratoryBrowserReceiptLedger.Operation.OPEN,
            receiptId, workspaceId, journeyId, runId, sessionId, null,
            HASH_A, "request", HASH_A, "claim", HASH_A, NOW))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("idempotencyKey");
        assertThatThrownBy(() -> command(ExploratoryBrowserReceiptLedger.Operation.OPEN,
            receiptId, workspaceId, journeyId, runId, sessionId, " ",
            HASH_A, "request", HASH_A, "claim", HASH_A, NOW))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("idempotencyKey");
        assertThatThrownBy(() -> command(ExploratoryBrowserReceiptLedger.Operation.OPEN,
            receiptId, workspaceId, journeyId, runId, sessionId, "key",
            null, "request", HASH_A, "claim", HASH_A, NOW))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("requestHash");
        assertThatThrownBy(() -> command(ExploratoryBrowserReceiptLedger.Operation.OPEN,
            receiptId, workspaceId, journeyId, runId, sessionId, "key",
            "bad", "request", HASH_A, "claim", HASH_A, NOW))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("requestHash");
    }

    private ExploratoryBrowserReceiptLedger.AppendCommand command(
        ExploratoryBrowserReceiptLedger.Operation operation,
        UUID receipt, UUID workspace, UUID journey, UUID run, UUID session,
        String key, String requestHash, String requestJson, String claimHash,
        String claimJson, String documentHash, Instant createdAt
    ) {
        return new ExploratoryBrowserReceiptLedger.AppendCommand(
            operation, receipt, workspace, journey, run, session, key,
            requestHash, requestJson, claimHash, claimJson, documentHash, createdAt);
    }
}
