package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetCatalogContracts.Catalog;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetCatalogContracts.DatasetDetail;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetCatalogContracts.Entry;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetCatalogContracts.GoldenMetadata;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetCatalogContracts.GoldenProgramProgress;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Dataset;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenDatasetPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenDatasetService;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.stream.Collectors;

/**
 * Produces one catalog response from the authoritative ordinary dataset and
 * Golden aggregate read models.  Candidate and published physical dataset
 * identities are implementation details and are never emitted as catalog rows.
 */
@Service
public final class PushDatasetCatalogService {

    private final PushDatasetService datasets;
    private final PushDatasetReadService temporalReads;
    private final PushGoldenDatasetService goldenDatasets;
    private final VersionedDatasetSubjectAdapterRegistry subjects;

    public PushDatasetCatalogService(
        PushDatasetService datasets,
        PushDatasetReadService temporalReads,
        PushGoldenDatasetService goldenDatasets,
        VersionedDatasetSubjectAdapterRegistry subjects
    ) {
        this.datasets = Objects.requireNonNull(datasets, "datasets");
        this.temporalReads = Objects.requireNonNull(temporalReads, "temporalReads");
        this.goldenDatasets = Objects.requireNonNull(
            goldenDatasets, "goldenDatasets"
        );
        this.subjects = Objects.requireNonNull(subjects, "subjects");
    }

    public Mono<Catalog> list(UUID projectId) {
        return Mono.zip(
            datasets.list(projectId).collectList(),
            temporalReads.catalog(projectId),
            goldenDatasets.currentCatalog(projectId),
            goldenDatasets.allBackingDatasetIds(projectId)
        ).map(values -> {
            List<Dataset> ordinary = values.getT1();
            List<PushDatasetReadService.CatalogEntry> temporal =
                values.getT2().entries();
            PushGoldenDatasetService.CurrentCatalog golden = values.getT3();
            VersionedSubjectSchema subject = subjects.require(
                PushMessageEvaluatorDatasetSubjectAdapter.SUBJECT_TYPE,
                PushMessageEvaluatorDatasetSubjectAdapter.ADAPTER_VERSION
            );
            return new Catalog(
                projectId,
                merge(
                    ordinary,
                    golden.datasets(),
                    subject,
                    values.getT4(),
                    temporal
                ),
                golden.progress() == null ? null : progress(golden.progress())
            );
        });
    }

    static List<Entry> merge(
        List<Dataset> ordinary,
        List<PushGoldenDatasetPort.DatasetSummary> golden,
        VersionedSubjectSchema subject,
        Set<UUID> allGoldenBackingIds,
        List<PushDatasetReadService.CatalogEntry> temporal
    ) {
        Map<UUID, PushDatasetReadService.CatalogEntry> identities = temporal
            .stream()
            .collect(Collectors.toMap(
                PushDatasetReadService.CatalogEntry::datasetId,
                value -> value
            ));
        Set<UUID> goldenBackingIds = Stream.concat(
                allGoldenBackingIds.stream(),
                golden.stream().flatMap(value -> Stream.of(
                    value.id(), value.materializedDatasetId(),
                    value.publishedDatasetId()
                ))
            )
            .filter(Objects::nonNull)
            .collect(Collectors.toUnmodifiableSet());
        Map<UUID, Entry> entries = new LinkedHashMap<>();
        ordinary.stream()
            .filter(value -> !goldenBackingIds.contains(value.id()))
            .forEach(value -> entries.put(
                value.id(), standard(value, subject, identities.get(value.id()))
            ));
        golden.forEach(value -> entries.put(
            value.id(), golden(value, subject, identities.get(value.id()))
        ));
        return entries.values().stream()
            .sorted(Comparator.comparing(
                Entry::updatedAt,
                Comparator.nullsLast(Comparator.reverseOrder())
            ).thenComparing(Entry::id))
            .toList();
    }

    public static DatasetDetail detail(Dataset value, VersionedSubjectSchema subject) {
        return new DatasetDetail(
            value.id(), value.projectId(), value.name(), value.description(),
            value.purpose(), value.status(), value.revision(), value.itemCount(),
            value.labeledItemCount(), value.createdAt(), value.updatedAt(), subject
        );
    }

    private static Entry standard(
        Dataset value,
        VersionedSubjectSchema subject,
        PushDatasetReadService.CatalogEntry identity
    ) {
        return new Entry(
            value.id(), value.projectId(), value.name(), value.description(),
            value.purpose(),
            identity == null ? null : identity.targetEvaluatorCode(),
            identity == null ? null : identity.anchorEvaluatorVersionId(),
            value.status(), value.revision(),
            value.itemCount(), value.labeledItemCount(), value.createdAt(),
            value.updatedAt(), null, subject
        );
    }

    private static Entry golden(
        PushGoldenDatasetPort.DatasetSummary value,
        VersionedSubjectSchema subject,
        PushDatasetReadService.CatalogEntry identity
    ) {
        return new Entry(
            value.id(), value.projectId(),
            "Golden-набор · " + value.evaluatorCode(),
            "Независимый эталонный набор для проверки "
                + value.evaluatorCode() + ".",
            DatasetPurpose.HELD_OUT,
            identity == null ? null : identity.targetEvaluatorCode(),
            identity == null ? null : identity.anchorEvaluatorVersionId(),
            DatasetStatus.ACTIVE,
            value.aggregateRevision(), value.sourceItemCount(),
            value.labeledCount(), value.sourceCutoffAt(), value.updatedAt(),
            new GoldenMetadata(
                value.programId(), value.evaluatorCode(),
                value.anchorEvaluatorVersionId(),
                value.anchorEvaluatorVersionNumber(), value.status(),
                value.sourceCutoffAt(), value.sourceItemCount(),
                value.labeledCount(), value.readinessHash() != null,
                value.materializedDatasetId() != null,
                value.publishedDatasetId() != null
            ),
            subject
        );
    }

    private static GoldenProgramProgress progress(
        PushGoldenDatasetPort.Progress value
    ) {
        return new GoldenProgramProgress(
            value.projectId(), value.programId(), value.published(), value.ready(),
            value.blocked(), value.inProgress(), value.total(),
            value.allPublished(), value.stage(), value.runStatus(),
            value.stageCompleted(), value.stageRequired(),
            value.sourceItemCount(), value.requiredSourceItemCount(),
            value.annotationUnitCount(), value.reviewVoteCount(),
            value.oracleCount(), value.readinessDatasetCount(),
            value.releaseCandidateCount(), value.completedControlCount(),
            value.failedControlCount(), value.publishedRevisionCount(),
            value.currentEvaluatorCode(), value.startedAt(), value.updatedAt(),
            value.activityFresh(), value.staleAfterSeconds(), value.failureCode()
        );
    }
}
