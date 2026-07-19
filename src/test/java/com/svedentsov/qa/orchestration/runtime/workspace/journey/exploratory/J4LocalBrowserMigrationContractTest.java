package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class J4LocalBrowserMigrationContractTest {

    @Test
    void v391FollowsReservedV390AndGuardsImmutableSourceReceipts() throws Exception {
        Path v390 = Path.of(
                "src/main/resources/db/migration/V390__Create_local_j3_platform_defect_tracker.sql");
        Path v391 = Path.of(
                "src/main/resources/db/migration/V391__Create_local_j4_browser_receipts.sql");
        String sql = Files.readString(v391);

        assertTrue(Files.isRegularFile(v390));
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS agent_j4_local_browser_receipts"));
        assertTrue(sql.contains("append_j4_local_browser_receipt"));
        assertTrue(sql.contains("guard_j4_local_browser_receipt_insert"));
        assertTrue(sql.contains("reject_agent_exploratory_mutation"));
        assertTrue(sql.contains("document_hash = encode(digest("));
        assertTrue(sql.contains("serverReceiptHash' = claim_hash"));
        assertTrue(sql.contains("REVOKE INSERT, UPDATE, DELETE, TRUNCATE"));
        assertTrue(sql.contains("REVOKE ALL ON FUNCTION append_j4_local_browser_receipt("));
        assertTrue(sql.contains(
                "REVOKE ALL ON FUNCTION guard_j4_local_browser_receipt_insert() FROM PUBLIC"));
    }
}
