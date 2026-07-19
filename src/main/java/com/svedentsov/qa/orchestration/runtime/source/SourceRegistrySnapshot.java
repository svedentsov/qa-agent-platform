package com.svedentsov.qa.orchestration.runtime.source;

import java.util.ArrayList;
import java.util.List;

record SourceRegistrySnapshot(
        List<AgentSourceRecord> sources,
        List<AgentSourceVersionRecord> versions,
        List<AgentSourceBindingRecord> bindings
) {

    SourceRegistrySnapshot {
        sources = List.copyOf(sources == null ? List.of() : sources);
        versions = List.copyOf(versions == null ? List.of() : versions);
        bindings = List.copyOf(bindings == null ? List.of() : bindings);
    }

    SourceRegistrySnapshot with(AgentSourceRecord source, AgentSourceVersionRecord version) {
        List<AgentSourceRecord> mergedSources = new ArrayList<>(sources);
        if (source != null && mergedSources.stream().noneMatch(item -> item.sourceId().equals(source.sourceId()))) {
            mergedSources.add(source);
        }
        List<AgentSourceVersionRecord> mergedVersions = new ArrayList<>(versions);
        if (version != null && mergedVersions.stream().noneMatch(item -> item.versionId().equals(version.versionId()))) {
            mergedVersions.add(version);
        }
        return new SourceRegistrySnapshot(mergedSources, mergedVersions, bindings);
    }
}
