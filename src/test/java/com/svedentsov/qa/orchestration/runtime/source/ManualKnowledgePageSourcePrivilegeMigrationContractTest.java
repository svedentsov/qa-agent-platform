package com.svedentsov.qa.orchestration.runtime.source;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class ManualKnowledgePageSourcePrivilegeMigrationContractTest {

    private static final String ACL_REPAIR =
            "/db/migration/V438__Repair_manual_knowledge_page_source_runtime_execute.sql";

    @Test
    void grantsOnlyTheOwnerCheckedManualPageRegistrationSignatureToRuntime() {
        String sql = resource(ACL_REPAIR);

        assertThat(sql).contains(
                "REVOKE ALL ON FUNCTION public.register_manual_knowledge_page_source(UUID, UUID, VARCHAR) FROM PUBLIC",
                "IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime')",
                "GRANT EXECUTE ON FUNCTION public.register_manual_knowledge_page_source(UUID, UUID, VARCHAR)",
                "TO qa_runtime"
        );
        assertThat(sql).doesNotContain(
                "GRANT EXECUTE ON ALL FUNCTIONS",
                "ALTER DEFAULT PRIVILEGES",
                "SECURITY DEFINER",
                "CREATE OR REPLACE FUNCTION"
        );
        assertThat(occurrences(sql, "GRANT EXECUTE ON FUNCTION")).isOne();
    }

    private static int occurrences(String text, String needle) {
        return text.split(java.util.regex.Pattern.quote(needle), -1).length - 1;
    }

    private String resource(String path) {
        try (InputStream stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).as("migration resource %s", path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read " + path, error);
        }
    }
}
