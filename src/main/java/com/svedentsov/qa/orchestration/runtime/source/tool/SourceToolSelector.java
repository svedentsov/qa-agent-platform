package com.svedentsov.qa.orchestration.runtime.source.tool;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** Optional deterministic selector. Empty means resolve from the authoritative branch/session. */
public record SourceToolSelector(
        UUID sourceId,
        UUID versionId,
        String exactNameOrAlias,
        String expectedContentHash
) {

    private static final Pattern SHA_256 = Pattern.compile("^[0-9a-fA-F]{64}$");

    public SourceToolSelector {
        exactNameOrAlias = normalize(exactNameOrAlias);
        expectedContentHash = normalize(expectedContentHash);
        if (expectedContentHash != null) {
            if (!SHA_256.matcher(expectedContentHash).matches()) {
                throw SourceToolException.invalidArguments(
                        "expectedContentHash",
                        "expectedContentHash must be a 64-character SHA-256 value."
                );
            }
            expectedContentHash = expectedContentHash.toLowerCase(Locale.ROOT);
        }
        if ((sourceId != null || versionId != null) && exactNameOrAlias != null) {
            throw SourceToolException.invalidArguments(
                    "selector",
                    "Use either source/version IDs or exactNameOrAlias, not both."
            );
        }
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
