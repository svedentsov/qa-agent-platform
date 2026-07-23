package com.svedentsov.qa.orchestration.runtime.source;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ManualKnowledgePageSourceMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V435__Register_manual_knowledge_pages_as_canonical_sources.sql"
    );

    @Test
    void manualPagesReceiveOwnerCheckedImmutableCanonicalLineage() throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql).contains(
                "register_manual_knowledge_page_source",
                "page_record.owner_user_id IS DISTINCT FROM actor_record.id",
                "relation_type = 'CANONICAL'",
                "origin_type = 'KNOWLEDGE_PAGE'",
                "status, created_at, updated_at, ready_at",
                "'READY'",
                "digest(convert_to(page_record.content, 'UTF8'), 'sha256')",
                "agent_source_legacy_version_lineage",
                "registered_by_user_id",
                "previous_version_id",
                "FOR UPDATE",
                "TG_TABLE_NAME = 'agent_source_legacy_version_lineage'",
                "page.owner_user_id = (lineage_json ->> 'registered_by_user_id')::UUID",
                "origin.relation_type = 'CANONICAL'"
        );
        assertThat(sql).doesNotContain("SECURITY DEFINER");
    }
}
