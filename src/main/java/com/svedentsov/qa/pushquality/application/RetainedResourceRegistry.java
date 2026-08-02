package com.svedentsov.qa.pushquality.application;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Machine-readable ownership registry for every source-derived private
 * resource kind. One descriptor is the complete assignment: storage owner,
 * authoritative deadline, physical deleter and bounded orphan scanner.
 */
public final class RetainedResourceRegistry {

    private static final Map<ResourceKind, Descriptor> BY_KIND = registry();

    private RetainedResourceRegistry() {
    }

    public static List<Descriptor> descriptors() {
        return List.copyOf(BY_KIND.values());
    }

    public static Descriptor require(ResourceKind kind) {
        return Objects.requireNonNull(
                BY_KIND.get(Objects.requireNonNull(kind, "kind")),
                "retained resource descriptor"
        );
    }

    public enum ResourceKind {
        SOURCE_UPLOAD_PARTIAL,
        SOURCE_COMMITTED,
        NORMALIZED_ROW_COMMITTED,
        NORMALIZED_ROW_STAGED,
        EXPORT_DURABLE,
        EXPORT_EPHEMERAL,
        SEMANTIC_BATCH_INPUT,
        SEMANTIC_STAGE_RESULT
    }

    public enum StorageOwner {
        PUSH_QUALITY_PRIVATE_STORE,
        PUSH_SEMANTIC_PRIVATE_STORE
    }

    public enum DeadlineOwner {
        RUN_RETENTION_POLICY,
        INGESTION_LEASE,
        EXPORT_RETENTION_POLICY,
        EPHEMERAL_EXPORT_GRACE,
        SEMANTIC_ARTIFACT_MANIFEST
    }

    public enum DeletionOwner {
        PUSH_RETENTION_PROCESSOR,
        INGESTION_COMPENSATION,
        EXPORT_RETENTION_PROCESSOR,
        EPHEMERAL_EXPORT_SWEEPER,
        SEMANTIC_RETENTION_PROCESSOR
    }

    public enum OrphanScanner {
        RUN_NAMESPACE_SCANNER,
        STAGING_NAMESPACE_SCANNER,
        EXPORT_JOB_RECONCILER,
        EPHEMERAL_EXPORT_NAMESPACE_SWEEPER,
        SEMANTIC_NAMESPACE_SCANNER
    }

    public record Descriptor(
            ResourceKind kind,
            StorageOwner owner,
            DeadlineOwner deadline,
            DeletionOwner deleter,
            OrphanScanner orphanScanner
    ) {

        public Descriptor {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(deadline, "deadline");
            Objects.requireNonNull(deleter, "deleter");
            Objects.requireNonNull(orphanScanner, "orphanScanner");
        }
    }

    private static Map<ResourceKind, Descriptor> registry() {
        EnumMap<ResourceKind, Descriptor> result =
                new EnumMap<>(ResourceKind.class);
        register(result, new Descriptor(
                ResourceKind.SOURCE_UPLOAD_PARTIAL,
                StorageOwner.PUSH_QUALITY_PRIVATE_STORE,
                DeadlineOwner.RUN_RETENTION_POLICY,
                DeletionOwner.PUSH_RETENTION_PROCESSOR,
                OrphanScanner.RUN_NAMESPACE_SCANNER
        ));
        register(result, new Descriptor(
                ResourceKind.SOURCE_COMMITTED,
                StorageOwner.PUSH_QUALITY_PRIVATE_STORE,
                DeadlineOwner.RUN_RETENTION_POLICY,
                DeletionOwner.PUSH_RETENTION_PROCESSOR,
                OrphanScanner.RUN_NAMESPACE_SCANNER
        ));
        register(result, new Descriptor(
                ResourceKind.NORMALIZED_ROW_COMMITTED,
                StorageOwner.PUSH_QUALITY_PRIVATE_STORE,
                DeadlineOwner.RUN_RETENTION_POLICY,
                DeletionOwner.PUSH_RETENTION_PROCESSOR,
                OrphanScanner.RUN_NAMESPACE_SCANNER
        ));
        register(result, new Descriptor(
                ResourceKind.NORMALIZED_ROW_STAGED,
                StorageOwner.PUSH_QUALITY_PRIVATE_STORE,
                DeadlineOwner.INGESTION_LEASE,
                DeletionOwner.INGESTION_COMPENSATION,
                OrphanScanner.STAGING_NAMESPACE_SCANNER
        ));
        register(result, new Descriptor(
                ResourceKind.EXPORT_DURABLE,
                StorageOwner.PUSH_QUALITY_PRIVATE_STORE,
                DeadlineOwner.EXPORT_RETENTION_POLICY,
                DeletionOwner.EXPORT_RETENTION_PROCESSOR,
                OrphanScanner.EXPORT_JOB_RECONCILER
        ));
        register(result, new Descriptor(
                ResourceKind.EXPORT_EPHEMERAL,
                StorageOwner.PUSH_QUALITY_PRIVATE_STORE,
                DeadlineOwner.EPHEMERAL_EXPORT_GRACE,
                DeletionOwner.EPHEMERAL_EXPORT_SWEEPER,
                OrphanScanner.EPHEMERAL_EXPORT_NAMESPACE_SWEEPER
        ));
        register(result, new Descriptor(
                ResourceKind.SEMANTIC_BATCH_INPUT,
                StorageOwner.PUSH_SEMANTIC_PRIVATE_STORE,
                DeadlineOwner.SEMANTIC_ARTIFACT_MANIFEST,
                DeletionOwner.SEMANTIC_RETENTION_PROCESSOR,
                OrphanScanner.SEMANTIC_NAMESPACE_SCANNER
        ));
        register(result, new Descriptor(
                ResourceKind.SEMANTIC_STAGE_RESULT,
                StorageOwner.PUSH_SEMANTIC_PRIVATE_STORE,
                DeadlineOwner.SEMANTIC_ARTIFACT_MANIFEST,
                DeletionOwner.SEMANTIC_RETENTION_PROCESSOR,
                OrphanScanner.SEMANTIC_NAMESPACE_SCANNER
        ));
        if (result.size() != ResourceKind.values().length) {
            throw new ExceptionInInitializerError(
                    "Every retained resource kind requires one descriptor"
            );
        }
        return Map.copyOf(result);
    }

    private static void register(
            Map<ResourceKind, Descriptor> registry,
            Descriptor descriptor
    ) {
        if (registry.putIfAbsent(descriptor.kind(), descriptor) != null) {
            throw new ExceptionInInitializerError(
                    "Duplicate retained resource owner: " + descriptor.kind()
            );
        }
    }
}
