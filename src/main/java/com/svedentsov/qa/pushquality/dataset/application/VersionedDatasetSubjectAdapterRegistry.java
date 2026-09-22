package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The sole server-side registry for versioned dataset subject schemas.  An
 * absent or duplicated adapter is a contract failure, never a push fallback.
 */
@Component
public final class VersionedDatasetSubjectAdapterRegistry {

    private final Map<Key, VersionedSubjectSchema> schemas;

    public VersionedDatasetSubjectAdapterRegistry(
        List<VersionedDatasetSubjectAdapter> adapters
    ) {
        Map<Key, VersionedSubjectSchema> registered = new LinkedHashMap<>();
        for (VersionedDatasetSubjectAdapter adapter : List.copyOf(adapters)) {
            VersionedSubjectSchema schema = Objects.requireNonNull(
                adapter, "adapter"
            ).subjectSchema();
            Key key = new Key(schema.subjectType(), schema.adapterVersion());
            if (registered.putIfAbsent(key, schema) != null) {
                throw new IllegalStateException("PUSH_DATASET_SUBJECT_ADAPTER_DUPLICATE");
            }
        }
        if (registered.isEmpty()) {
            throw new IllegalStateException("PUSH_DATASET_SUBJECT_ADAPTER_REQUIRED");
        }
        this.schemas = Map.copyOf(registered);
    }

    public VersionedSubjectSchema require(String subjectType, int adapterVersion) {
        VersionedSubjectSchema schema = schemas.get(new Key(subjectType, adapterVersion));
        if (schema == null) {
            throw new IllegalArgumentException("PUSH_DATASET_SUBJECT_SCHEMA_UNSUPPORTED");
        }
        return schema;
    }

    private record Key(String subjectType, int adapterVersion) {
    }
}
