package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeStatusMigrationContractTest {

    private static final Pattern QUOTED_STATUS = Pattern.compile("'([A-Z_]+)'");

    @Test
    void chatMessageConstraintStaysAlignedWithRuntimeStatusEnum() throws IOException {
        String migration = migrationSql();
        Matcher matcher = QUOTED_STATUS.matcher(migration);
        Set<String> constrainedStatuses = matcher.results()
                .map(result -> result.group(1))
                .collect(Collectors.toSet());
        Set<String> runtimeStatuses = Arrays.stream(AgentRuntimeStatus.values())
                .map(Enum::name)
                .collect(Collectors.toSet());

        assertThat(migration).contains("ADD COLUMN IF NOT EXISTS runtime_status");
        assertThat(constrainedStatuses).isEqualTo(runtimeStatuses);
    }

    private String migrationSql() throws IOException {
        try (InputStream stream = getClass().getResourceAsStream(
                "/db/migration/V320__Add_runtime_status_to_chat_messages.sql"
        )) {
            assertThat(stream).as("runtime status migration resource").isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
