package com.svedentsov.qa.orchestration.runtime.source.ingestion;

import com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill.DatabaseLegacySourceBackfillPersistence;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FileSourceIdentityTest {

    @Test
    void liveUploadAndBackfillUseExactlyTheSameStableIdentity() {
        UUID fileId = UUID.fromString("f43d6301-84ac-4574-8a04-f3f815bc68ad");

        UUID liveIdentity = FileSourceIdentity.forFileMetadata(fileId);

        assertThat(liveIdentity)
                .isEqualTo(DatabaseLegacySourceBackfillPersistence.deterministicSourceId(fileId))
                .isEqualTo(FileSourceIdentity.forFileMetadata(fileId));
        assertThat(liveIdentity).isNotEqualTo(FileSourceIdentity.forFileMetadata(UUID.randomUUID()));
    }
}
