package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.*;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import org.reactivestreams.Publisher;
import org.springframework.core.io.buffer.*;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.*;
import java.time.Instant;
import java.util.*;

/**
 * Every audit uses PostgreSQL throughout ingestion, evaluation and export.
 * Missing database scope or payload is an error, never a storage-routing choice.
 */
abstract class PostgresPushDatasetRunArtifactStore implements PushArtifactStorePort {
    private final PushDatasetRunDatabaseArtifacts payloads;

    PostgresPushDatasetRunArtifactStore(DatabaseClient database) {
        payloads = new PushDatasetRunDatabaseArtifacts(database);
    }

    @Override public Mono<StoredArtifact> storeExactSource(UUID project, UUID run, byte[] content) {
        return payloads.exactSource(project,run,content).map(value -> stored(project,run,"source",value));
    }

    @Override public Mono<StoredArtifact> storeSource(UUID project, UUID run, Publisher<DataBuffer> content) {
        return DataBufferUtils.join(content,(int)PushQualityStorageProperties.MAX_UPLOAD_BYTES)
            .switchIfEmpty(Mono.error(new IllegalArgumentException("Source is empty")))
            .flatMap(buffer -> {
                byte[] bytes = new byte[buffer.readableByteCount()];
                try { buffer.read(bytes); } finally { DataBufferUtils.release(buffer); }
                return storeExactSource(project,run,bytes);
            });
    }

    @Override public <T> Mono<T> readSource(UUID project, UUID run, ArtifactReader<T> reader) {
        return payloads.read(project,run,"source").flatMap(value -> Mono.fromCallable(() -> {
            try (var input = new ByteArrayInputStream(value.bytes())) { return reader.read(input); }
        }).subscribeOn(Schedulers.boundedElastic()));
    }

    private Flux<DataBuffer> stream(UUID project, UUID run, String key, DataBufferFactory buffers) {
        return payloads.read(project,run,key).flatMapMany(value -> {
            byte[] bytes = value.bytes();
            return Flux.range(0,(bytes.length+65535)/65536).map(index -> buffers.wrap(
                Arrays.copyOfRange(bytes,index*65536,Math.min(bytes.length,(index+1)*65536))));
        });
    }

    @Override public Flux<DataBuffer> streamSource(UUID project, UUID run, DataBufferFactory buffers) {
        return stream(project,run,"source",buffers);
    }
    @Override public Mono<Void> deleteSource(UUID project, UUID run) {
        return payloads.delete(project,run,"source");
    }
    @Override public Mono<StoredArtifact> cloneSource(UUID project, UUID source, UUID target) {
        if (Objects.equals(source,target)) return Mono.error(new IllegalArgumentException("Source and target must differ"));
        return readSource(project,source,InputStream::readAllBytes).flatMap(bytes -> storeExactSource(project,target,bytes));
    }

    private Mono<StoredArtifact> normalized(UUID project, UUID run, UUID row, String key, NormalizedContent content) {
        return Mono.fromCallable(() -> PushNormalizedContentCodec.encode(content)).flatMap(bytes ->
            payloads.put(project,run,key,bytes,PushDatasetRunDatabaseArtifacts.binding(project,run,key)))
            .map(value -> stored(project,run,"normalized/"+row,value));
    }
    @Override public Mono<StoredArtifact> storeNormalizedRow(UUID project, UUID run, UUID row, NormalizedContent content) {
        return normalized(project,run,row,"normalized/"+row,content);
    }
    @Override public Mono<StoredArtifact> stageNormalizedRow(UUID project, UUID run, UUID lease, UUID row, NormalizedContent content) {
        Objects.requireNonNull(lease, "lease");
        return normalized(project,run,row,"staging/"+lease+"/"+row,content);
    }
    @Override public Mono<Set<UUID>> promoteStagedNormalizedRows(UUID project, UUID run, UUID lease, List<UUID> rows) {
        return payloads.promote(project,run,Objects.requireNonNull(lease),boundedRows(rows));
    }
    @Override public Mono<Void> deleteNormalizedRows(UUID project, UUID run, List<UUID> rows) {
        return Flux.fromIterable(boundedRows(rows)).concatMap(row -> payloads.delete(project,run,"normalized/"+row)).then();
    }
    @Override public Mono<Void> deleteStagedNormalizedRows(UUID project, UUID run, UUID lease, List<UUID> rows) {
        Objects.requireNonNull(lease, "lease");
        return Flux.fromIterable(boundedRows(rows)).concatMap(row -> payloads.delete(project,run,"staging/"+lease+"/"+row)).then();
    }
    @Override public Mono<NormalizedContent> readNormalizedRow(UUID project, UUID run, UUID row) {
        return payloads.read(project,run,"normalized/"+row).flatMap(value -> Mono.fromCallable(() ->
            PushNormalizedContentCodec.decode(new ByteArrayInputStream(value.bytes()))));
    }
    @Override public Mono<NormalizedContent> readContentRevision(UUID project, UUID run, String locator) {
        String prefix = "pushquality://projects/" + Objects.requireNonNull(project)
            + "/runs/" + Objects.requireNonNull(run) + "/normalized/";
        if (locator == null || !locator.startsWith(prefix)) {
            return Mono.error(new IllegalArgumentException("Content revision locator does not match its project/run"));
        }
        String coordinate = locator.substring(prefix.length());
        UUID row;
        try { row = UUID.fromString(coordinate); }
        catch (IllegalArgumentException error) {
            return Mono.error(new IllegalArgumentException("Content revision locator is invalid"));
        }
        if (!row.toString().equals(coordinate)) {
            return Mono.error(new IllegalArgumentException("Content revision locator is invalid"));
        }
        return readNormalizedRow(project,run,row);
    }

    @Override public Mono<ArtifactCleanupPage> deleteNormalizedArtifactPage(ArtifactRunCoordinate run, int limit, DatabaseCleanupConfirmation proof) {
        return payloads.deletePage(run.projectId(),run.runId(),"normalized/",limit,proof);
    }
    @Override public Mono<ArtifactCleanupPage> deleteRunStaging(StagedLeaseCoordinate lease, int limit, DatabaseCleanupConfirmation proof) {
        var run = lease.run();
        return payloads.deletePage(run.projectId(),run.runId(),"staging/"+lease.leaseToken()+"/",limit,proof);
    }
    @Override public Mono<Void> deleteSourceArtifact(ArtifactRunCoordinate run, SourceArtifactKind kind, DatabaseCleanupConfirmation proof) {
        Objects.requireNonNull(proof); Objects.requireNonNull(kind);
        if (kind != SourceArtifactKind.COMMITTED_SOURCE) {
            return Mono.error(new IllegalArgumentException("DATABASE_SOURCE_KIND_REQUIRED"));
        }
        return payloads.delete(run.projectId(),run.runId(),"source");
    }
    @Override public Mono<Boolean> isRunStorageEmpty(ArtifactRunCoordinate run, DatabaseCleanupConfirmation proof) {
        Objects.requireNonNull(proof);
        return payloads.empty(run.projectId(),run.runId());
    }
    @Override public Mono<List<ArtifactOrphanCandidate>> findOrphanCandidates(ArtifactOrphanCutoff cutoff) {
        return payloads.orphans(false,cutoff.lastModifiedAtOrBefore(),
            cutoff.afterExclusive()==null ? null : cutoff.afterExclusive().value(),cutoff.limit()).<ArtifactOrphanCandidate>map(head -> {
                var run = new ArtifactRunCoordinate(head.projectId(),head.runId());
                return head.key().equals("source") ? new SourceArtifactCandidate(run,SourceArtifactKind.COMMITTED_SOURCE,head.createdAt())
                    : new StagedLeaseArtifactCandidate(new StagedLeaseCoordinate(run,UUID.fromString(head.key().substring(8))),head.createdAt());
            }).collectList();
    }

    private Mono<StoredArtifact> export(UUID project, UUID run, String key, ReactiveArtifactWriter writer) {
        return Mono.defer(() -> {
            var output = new BoundedOutput();
            return Mono.defer(() -> writer.write(output)).then(Mono.defer(() -> payloads.put(project,run,key,
                output.toByteArray(),PushDatasetRunDatabaseArtifacts.binding(project,run,key))))
                .map(value -> stored(project,run,key.replace("ephemeral/","ephemeral-exports/"),value))
                .doFinally(ignored -> output.erase());
        }).subscribeOn(Schedulers.boundedElastic());
    }
    private ReactiveArtifactWriter reactive(ArtifactWriter writer) {
        return output -> Mono.fromCallable(() -> { writer.write(output); return true; }).then();
    }
    @Override public Mono<StoredArtifact> writeExport(UUID project, UUID run, UUID id, ArtifactWriter writer) {
        return export(project,run,"exports/"+id,reactive(writer));
    }
    @Override public Mono<StoredArtifact> writeExportReactive(UUID project, UUID run, UUID id, ReactiveArtifactWriter writer) {
        return export(project,run,"exports/"+id,writer);
    }
    @Override public Flux<DataBuffer> streamExport(UUID project, UUID run, UUID id, DataBufferFactory buffers) {
        return stream(project,run,"exports/"+id,buffers);
    }
    @Override public Mono<Void> deleteExport(UUID project, UUID run, UUID id) {
        return payloads.delete(project,run,"exports/"+id);
    }
    @Override public Mono<StoredArtifact> writeEphemeralExport(UUID project, UUID run, UUID id, ArtifactWriter writer) {
        return export(project,run,"ephemeral/"+id,reactive(writer));
    }
    @Override public Mono<StoredArtifact> writeEphemeralExportReactive(UUID project, UUID run, UUID id, ReactiveArtifactWriter writer) {
        return export(project,run,"ephemeral/"+id,writer);
    }
    @Override public Flux<DataBuffer> streamEphemeralExport(UUID project, UUID run, UUID id, DataBufferFactory buffers) {
        return stream(project,run,"ephemeral/"+id,buffers);
    }
    @Override public Mono<Void> deleteEphemeralExport(UUID project, UUID run, UUID id) {
        return payloads.delete(project,run,"ephemeral/"+id);
    }
    @Override public Mono<Integer> deleteExpiredEphemeralExports(Instant before, int limit) {
        return payloads.deleteEphemeral(before,limit);
    }
    private static List<UUID> boundedRows(List<UUID> rows) {
        var snapshot = List.copyOf(rows);
        if (snapshot.size() > 500 || new HashSet<>(snapshot).size() != snapshot.size()) {
            throw new IllegalArgumentException("NORMALIZED_ROW_BATCH_INVALID");
        }
        return snapshot;
    }
    private static StoredArtifact stored(UUID project, UUID run, String key, PushDatasetRunDatabaseArtifacts.Value value) {
        return new StoredArtifact("pushquality://projects/"+project+"/runs/"+run+"/"+key,value.sha256(),value.bytes().length);
    }
    private static final class BoundedOutput extends ByteArrayOutputStream {
        private void requireCapacity(int added) {
            if (added > PushDatasetRunDatabaseArtifacts.MAX_BYTES-count) throw new IllegalArgumentException("Dataset export exceeds database payload limit");
        }
        @Override public synchronized void write(int value) { requireCapacity(1); super.write(value); }
        @Override public synchronized void write(byte[] bytes, int offset, int length) { requireCapacity(length); super.write(bytes,offset,length); }
        synchronized void erase() { Arrays.fill(buf,(byte)0); reset(); }
    }
}
