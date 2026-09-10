package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.*;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import org.reactivestreams.Publisher;
import org.springframework.core.io.buffer.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.*;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Test-only RAM double for application tests. Never a Spring bean or production fallback. */
public final class InMemoryPushArtifactStore implements PushArtifactStorePort {
    private record Key(UUID project, UUID run, String part) { }
    private record Value(byte[] bytes, Instant createdAt) { }
    private final Map<Key, Value> values = new ConcurrentHashMap<>();
    private final Clock clock;

    public InMemoryPushArtifactStore() { this(Clock.systemUTC()); }
    public InMemoryPushArtifactStore(Clock clock) { this.clock = Objects.requireNonNull(clock); }

    public boolean containsSource(UUID project, UUID run) { return values.containsKey(new Key(project,run,"source")); }
    private static <T> Mono<T> unavailable(String message) {
        return Mono.error(new UnsupportedOperationException(message));
    }
    private Mono<StoredArtifact> put(UUID project, UUID run, String part, byte[] bytes) {
        byte[] copy = bytes.clone();
        return Mono.fromCallable(() -> {
            var key = new Key(project,run,part);
            var previous = values.putIfAbsent(key,new Value(copy,clock.instant()));
            if (previous != null && !Arrays.equals(previous.bytes(),copy)) throw new IllegalStateException("ARTIFACT_IDENTITY_CONFLICT");
            return new StoredArtifact(locator(key),PushDatasetRunDatabaseArtifacts.hash(copy),copy.length);
        });
    }
    private Mono<byte[]> read(UUID project, UUID run, String part) {
        return Mono.defer(() -> {
            var value = values.get(new Key(project,run,part));
            return value == null ? Mono.error(new IllegalStateException("ARTIFACT_MISSING")) : Mono.just(value.bytes().clone());
        });
    }
    private Mono<Void> delete(UUID project, UUID run, String part) {
        return Mono.fromRunnable(() -> values.remove(new Key(project,run,part)));
    }
    private static String locator(Key key) {
        return "pushquality://projects/"+key.project()+"/runs/"+key.run()+"/"+key.part().replace("ephemeral/","ephemeral-exports/");
    }
    private Flux<DataBuffer> stream(UUID project, UUID run, String part, DataBufferFactory buffers) {
        return read(project,run,part).flatMapMany(bytes -> Flux.range(0,(bytes.length+65535)/65536)
            .map(index -> buffers.wrap(Arrays.copyOfRange(bytes,index*65536,Math.min(bytes.length,(index+1)*65536)))));
    }
    @Override public Mono<StoredArtifact> storeGoldenExecutionCandidate(UUID project, UUID dataset, UUID candidate, byte[] envelope) {
        return unavailable("Golden execution candidate storage is not supported");
    }
    @Override public Mono<byte[]> readGoldenExecutionCandidate(UUID project, UUID dataset, UUID candidate, String locator) {
        return unavailable("Golden execution candidate reads are not supported");
    }
    @Override public Mono<Void> deleteUnreferencedGoldenExecutionCandidate(UUID project, UUID dataset, UUID candidate, String locator) {
        return unavailable("Golden execution candidate cleanup is not supported");
    }
    @Override public Mono<StoredArtifact> storeSource(UUID project, UUID run, Publisher<DataBuffer> content) {
        return DataBufferUtils.join(content,(int)PushQualityStorageProperties.MAX_UPLOAD_BYTES)
            .switchIfEmpty(Mono.error(new IllegalArgumentException("SOURCE_EMPTY"))).flatMap(buffer -> {
                byte[] bytes = new byte[buffer.readableByteCount()];
                try { buffer.read(bytes); } finally { DataBufferUtils.release(buffer); }
                return storeExactSource(project,run,bytes);
            });
    }
    @Override public Mono<StoredArtifact> storeExactSource(UUID project, UUID run, byte[] bytes) { return put(project,run,"source",bytes); }
    @Override public <T> Mono<T> readSource(UUID project, UUID run, ArtifactReader<T> reader) {
        return read(project,run,"source").flatMap(bytes -> Mono.fromCallable(() -> reader.read(new ByteArrayInputStream(bytes)))
            .subscribeOn(Schedulers.boundedElastic()));
    }
    @Override public Flux<DataBuffer> streamSource(UUID project, UUID run, DataBufferFactory buffers) { return stream(project,run,"source",buffers); }
    @Override public Mono<Void> deleteSource(UUID project, UUID run) { return delete(project,run,"source"); }
    @Override public Mono<StoredArtifact> cloneSource(UUID project, UUID source, UUID target) {
        return read(project,source,"source").flatMap(bytes -> storeExactSource(project,target,bytes));
    }
    private Mono<StoredArtifact> normalized(UUID project, UUID run, UUID row, String part, NormalizedContent content) {
        return Mono.fromCallable(() -> PushNormalizedContentCodec.encode(content)).flatMap(bytes -> put(project,run,part,bytes))
            .map(stored -> new StoredArtifact(locator(new Key(project,run,"normalized/"+row)),stored.plaintextSha256(),stored.plaintextBytes()));
    }
    @Override public Mono<StoredArtifact> storeNormalizedRow(UUID project, UUID run, UUID row, NormalizedContent content) {
        return normalized(project,run,row,"normalized/"+row,content);
    }
    @Override public Mono<StoredArtifact> stageNormalizedRow(UUID project, UUID run, UUID lease, UUID row, NormalizedContent content) {
        return normalized(project,run,row,"staging/"+lease+"/"+row,content);
    }
    @Override public Mono<Set<UUID>> promoteStagedNormalizedRows(UUID project, UUID run, UUID lease, List<UUID> rows) {
        return Mono.fromCallable(() -> {
            var created = new HashSet<UUID>();
            synchronized (values) {
                for (UUID row : rows) {
                    var source = values.get(new Key(project,run,"staging/"+lease+"/"+row));
                    var target = values.get(new Key(project,run,"normalized/"+row));
                    if (source == null || target != null && !Arrays.equals(source.bytes(),target.bytes()))
                        throw new IllegalStateException("STAGING_IDENTITY_CONFLICT");
                }
                for (UUID row : rows) {
                    var source = values.remove(new Key(project,run,"staging/"+lease+"/"+row));
                    if (values.putIfAbsent(new Key(project,run,"normalized/"+row),source) == null) created.add(row);
                }
            }
            return Set.copyOf(created);
        });
    }
    @Override public Mono<Void> deleteNormalizedRows(UUID project, UUID run, List<UUID> rows) {
        return Flux.fromIterable(rows).concatMap(row -> delete(project,run,"normalized/"+row)).then();
    }
    @Override public Mono<Void> deleteStagedNormalizedRows(UUID project, UUID run, UUID lease, List<UUID> rows) {
        return Flux.fromIterable(rows).concatMap(row -> delete(project,run,"staging/"+lease+"/"+row)).then();
    }
    @Override public Mono<NormalizedContent> readNormalizedRow(UUID project, UUID run, UUID row) {
        return read(project,run,"normalized/"+row).flatMap(bytes -> Mono.fromCallable(() -> PushNormalizedContentCodec.decode(new ByteArrayInputStream(bytes))));
    }
    @Override public Mono<NormalizedContent> readContentRevision(UUID project, UUID run, String locator) {
        String prefix = "pushquality://projects/"+project+"/runs/"+run+"/normalized/";
        if (locator == null || !locator.startsWith(prefix)) return Mono.error(new IllegalArgumentException("LOCATOR_MISMATCH"));
        return readNormalizedRow(project,run,UUID.fromString(locator.substring(prefix.length())));
    }
    @Override public Mono<StoredArtifact> storeGoldenDatasetImport(UUID project, UUID dataset, UUID importId, byte[] plaintext) {
        return unavailable("Golden dataset import storage is not supported");
    }
    @Override public Mono<byte[]> readGoldenDatasetImport(UUID project, UUID dataset, UUID importId, String locator) {
        return unavailable("Golden dataset import reads are not supported");
    }
    @Override public Mono<StoredArtifact> storeDatasetImportStagingSource(UUID project, UUID dataset, UUID importJob, byte[] content, Instant expiresAt) {
        Objects.requireNonNull(expiresAt);
        return put(project, dataset, "dataset-import-staging/" + importJob, content);
    }
    @Override public Mono<byte[]> readDatasetImportStagingSource(UUID project, UUID dataset, UUID importJob) {
        return read(project, dataset, "dataset-import-staging/" + importJob);
    }
    @Override public Mono<StoredArtifact> storeDatasetImportFailureReport(UUID project, UUID dataset, UUID importJob, byte[] content, Instant expiresAt) {
        Objects.requireNonNull(expiresAt);
        return put(project, dataset, "dataset-import-report/" + importJob, content);
    }
    @Override public Mono<byte[]> readDatasetImportFailureReport(UUID project, UUID dataset, UUID importJob) {
        return read(project, dataset, "dataset-import-report/" + importJob);
    }
    @Override public Mono<StoredArtifact> storeDatasetExportArtifact(UUID project, UUID dataset, UUID exportJob, byte[] content, Instant expiresAt) {
        Objects.requireNonNull(expiresAt);
        return put(project, dataset, "dataset-export/" + exportJob, content);
    }
    @Override public Mono<byte[]> readDatasetExportArtifact(UUID project, UUID dataset, UUID exportJob) {
        return read(project, dataset, "dataset-export/" + exportJob);
    }
    @Override public Mono<StoredArtifact> storeGoldenDatasetSource(UUID project, UUID dataset, UUID sourceItem, NormalizedContent content) {
        return unavailable("Golden dataset source storage is not supported");
    }
    @Override public Mono<NormalizedContent> readGoldenDatasetSource(UUID project, UUID dataset, UUID sourceItem, String locator) {
        return unavailable("Golden dataset source reads are not supported");
    }
    private Mono<ArtifactCleanupPage> deletePage(ArtifactRunCoordinate run, String prefix, int limit, DatabaseCleanupConfirmation proof) {
        Objects.requireNonNull(proof);
        return Mono.fromCallable(() -> {
            var keys = values.keySet().stream().filter(key -> key.project().equals(run.projectId()) && key.run().equals(run.runId())
                && key.part().startsWith(prefix)).sorted(Comparator.comparing(Key::part)).toList();
            keys.stream().limit(limit).forEach(values::remove);
            return new ArtifactCleanupPage(Math.min(limit,keys.size()),keys.size() <= limit);
        });
    }
    @Override public Mono<ArtifactCleanupPage> deleteNormalizedArtifactPage(ArtifactRunCoordinate run, int limit, DatabaseCleanupConfirmation proof) {
        return deletePage(run,"normalized/",limit,proof);
    }
    @Override public Mono<ArtifactCleanupPage> deleteRunStaging(StagedLeaseCoordinate lease, int limit, DatabaseCleanupConfirmation proof) {
        return deletePage(lease.run(),"staging/"+lease.leaseToken()+"/",limit,proof);
    }
    @Override public Mono<Void> deleteSourceArtifact(ArtifactRunCoordinate run, SourceArtifactKind kind, DatabaseCleanupConfirmation proof) {
        Objects.requireNonNull(proof);
        return deleteSource(run.projectId(),run.runId());
    }
    @Override public Mono<Boolean> isRunStorageEmpty(ArtifactRunCoordinate run, DatabaseCleanupConfirmation proof) {
        Objects.requireNonNull(proof);
        return Mono.fromSupplier(() -> values.keySet().stream().noneMatch(key -> key.project().equals(run.projectId()) && key.run().equals(run.runId())));
    }
    @Override public Mono<List<ArtifactOrphanCandidate>> findOrphanCandidates(ArtifactOrphanCutoff cutoff) {
        return Mono.fromSupplier(() -> values.entrySet().stream().filter(entry -> entry.getKey().part().equals("source"))
            .<ArtifactOrphanCandidate>map(entry -> new SourceArtifactCandidate(
                new ArtifactRunCoordinate(entry.getKey().project(),entry.getKey().run()),SourceArtifactKind.COMMITTED_SOURCE,entry.getValue().createdAt()))
            .filter(candidate -> !candidate.lastModifiedAt().isAfter(cutoff.lastModifiedAtOrBefore()))
            .filter(candidate -> cutoff.afterExclusive() == null || candidate.cursor().compareTo(cutoff.afterExclusive()) > 0)
            .sorted(Comparator.comparing(ArtifactOrphanCandidate::cursor)).limit(cutoff.limit()).toList());
    }
    private Mono<StoredArtifact> export(UUID project, UUID run, String part, ReactiveArtifactWriter writer) {
        return Mono.defer(() -> {
            var output = new ByteArrayOutputStream();
            return writer.write(output).then(Mono.defer(() -> put(project,run,part,output.toByteArray())));
        }).subscribeOn(Schedulers.boundedElastic());
    }
    private static ReactiveArtifactWriter reactive(ArtifactWriter writer) {
        return output -> Mono.fromCallable(() -> { writer.write(output); return true; }).then();
    }
    @Override public Mono<StoredArtifact> writeExport(UUID project, UUID run, UUID id, ArtifactWriter writer) { return export(project,run,"exports/"+id,reactive(writer)); }
    @Override public Mono<StoredArtifact> writeExportReactive(UUID project, UUID run, UUID id, ReactiveArtifactWriter writer) { return export(project,run,"exports/"+id,writer); }
    @Override public Flux<DataBuffer> streamExport(UUID project, UUID run, UUID id, DataBufferFactory buffers) { return stream(project,run,"exports/"+id,buffers); }
    @Override public Mono<Void> deleteExport(UUID project, UUID run, UUID id) { return delete(project,run,"exports/"+id); }
    @Override public Mono<StoredArtifact> writeEphemeralExport(UUID project, UUID run, UUID id, ArtifactWriter writer) { return export(project,run,"ephemeral/"+id,reactive(writer)); }
    @Override public Mono<StoredArtifact> writeEphemeralExportReactive(UUID project, UUID run, UUID id, ReactiveArtifactWriter writer) { return export(project,run,"ephemeral/"+id,writer); }
    @Override public Flux<DataBuffer> streamEphemeralExport(UUID project, UUID run, UUID id, DataBufferFactory buffers) { return stream(project,run,"ephemeral/"+id,buffers); }
    @Override public Mono<Void> deleteEphemeralExport(UUID project, UUID run, UUID id) { return delete(project,run,"ephemeral/"+id); }
    @Override public Mono<Integer> deleteExpiredEphemeralExports(Instant before, int limit) {
        return Mono.fromSupplier(() -> {
            var expired = values.entrySet().stream().filter(entry -> entry.getKey().part().startsWith("ephemeral/")
                && !entry.getValue().createdAt().isAfter(before)).limit(limit).map(Map.Entry::getKey).toList();
            expired.forEach(values::remove);
            return expired.size();
        });
    }
}
