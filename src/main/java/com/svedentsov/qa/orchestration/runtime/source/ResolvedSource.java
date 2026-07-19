package com.svedentsov.qa.orchestration.runtime.source;

import java.util.Objects;

/** Internal authorized result. Only {@link #handle()} is safe for public serialization. */
record ResolvedSource(
        AgentSourceRecord source,
        AgentSourceVersionRecord version,
        AgentSourceBindingRecord binding,
        SourceResolutionBasis basis
) {

    ResolvedSource {
        source = Objects.requireNonNull(source, "source");
        version = Objects.requireNonNull(version, "version");
        binding = Objects.requireNonNull(binding, "binding");
        basis = Objects.requireNonNull(basis, "basis");
        if (!source.sourceId().equals(version.sourceId())
                || !source.sourceId().equals(binding.sourceId())
                || !version.versionId().equals(binding.versionId())) {
            throw new IllegalArgumentException("resolved source, version, and binding identities must agree");
        }
    }

    SourceHandle handle() {
        return version.toHandle(source);
    }
}
