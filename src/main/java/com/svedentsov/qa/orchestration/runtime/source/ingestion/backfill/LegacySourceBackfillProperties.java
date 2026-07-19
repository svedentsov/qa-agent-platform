package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillSettings;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.regex.Pattern;

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "app.agent-workflow.legacy-source-backfill")
public class LegacySourceBackfillProperties implements LegacySourceBackfillSettings {

    private static final Pattern RUN_KEY = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,254}");

    public static final String DEFAULT_RUN_KEY = "legacy-file-source-registry-v1";
    public static final long DEFAULT_ADVISORY_LOCK_KEY = 731_052_219_114_979_438L;

    private boolean startupEnabled = false;
    private boolean manualEnabled = false;
    private String runKey = DEFAULT_RUN_KEY;
    private long advisoryLockKey = DEFAULT_ADVISORY_LOCK_KEY;
    private int batchSize = 100;
    private int maxBatchesPerInvocation = 20;
    private Duration timeout = Duration.ofMinutes(10);

    @Override
    public void validate() {
        String normalizedRunKey = runKey == null ? "" : runKey.trim();
        if (!RUN_KEY.matcher(normalizedRunKey).matches()) {
            throw new IllegalArgumentException(
                    "legacy source backfill runKey must be a 1..255 character operational slug"
            );
        }
        runKey = normalizedRunKey;
        if (batchSize < 1 || batchSize > 10_000) {
            throw new IllegalArgumentException("legacy source backfill batchSize must be between 1 and 10000");
        }
        if (maxBatchesPerInvocation < 1 || maxBatchesPerInvocation > 10_000) {
            throw new IllegalArgumentException("legacy source backfill maxBatchesPerInvocation must be between 1 and 10000");
        }
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("legacy source backfill timeout must be positive");
        }
    }
}
