package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Semantic input/output payloads of every audit are stored only in PostgreSQL. */
@Component
public final class PostgresPushDatasetSemanticArtifactStore implements PushSemanticPrivateArtifactPort {
    private final PushDatasetRunDatabaseArtifacts payloads;

    public PostgresPushDatasetSemanticArtifactStore(DatabaseClient database) {
        this.payloads = new PushDatasetRunDatabaseArtifacts(database);
    }

    @Override public Mono<StoredSemanticArtifact> store(SemanticArtifactCoordinate coordinate, byte[] bytes) {
        Objects.requireNonNull(coordinate);
        if (bytes == null || bytes.length < 1 || bytes.length > MAX_PAYLOAD_BYTES)
            return Mono.error(new IllegalArgumentException("Semantic artifact size is invalid"));
        return payloads.put(coordinate.projectId(),coordinate.runId(),key(coordinate.pathCoordinate()),bytes,binding(coordinate))
            .map(value -> new StoredSemanticArtifact(coordinate.pathCoordinate().locator(),value.sha256(),value.bytes().length));
    }
    @Override public Mono<byte[]> read(SemanticArtifactCoordinate coordinate, StoredSemanticArtifact stored) {
        requireLocator(coordinate,stored);
        return payloads.read(coordinate.projectId(),coordinate.runId(),key(coordinate.pathCoordinate())).map(value -> {
                if (!value.binding().equals(binding(coordinate)) || !stored.plaintextSha256().equals(value.sha256())
                    || stored.plaintextBytes()!=value.bytes().length)
                    throw new IllegalStateException("Semantic artifact identity mismatch");
                return value.bytes();
            });
    }
    @Override public Mono<Void> delete(SemanticArtifactCoordinate coordinate, StoredSemanticArtifact stored) {
        requireLocator(coordinate,stored);
        return payloads.readIfPresent(coordinate.projectId(),coordinate.runId(),key(coordinate.pathCoordinate()))
                .flatMap(value -> {
                    if (!value.binding().equals(binding(coordinate)) || !stored.plaintextSha256().equals(value.sha256())
                        || stored.plaintextBytes()!=value.bytes().length)
                        return Mono.error(new IllegalStateException("Semantic artifact identity mismatch"));
                    return payloads.delete(coordinate.projectId(),coordinate.runId(),key(coordinate.pathCoordinate()));
                });
    }
    @Override public Mono<Void> deleteRetained(SemanticArtifactPathCoordinate coordinate, SemanticArtifactCleanupConfirmation proof) {
        if (!coordinate.artifactId().equals(Objects.requireNonNull(proof).artifactId()))
            return Mono.error(new IllegalArgumentException("Semantic cleanup confirmation binding mismatch"));
        return payloads.delete(coordinate.projectId(),coordinate.runId(),key(coordinate));
    }
    @Override public Mono<List<SemanticArtifactOrphanCandidate>> findOrphanCandidates(SemanticArtifactOrphanCutoff cutoff) {
        return payloads.orphans(true,cutoff.lastModifiedAtOrBefore(),
            cutoff.afterExclusive()==null ? null : cutoff.afterExclusive().value(),cutoff.limit()).map(head -> {
                String[] parts = head.key().split("/");
                var kind = parts[1].equals("batches") ? SemanticArtifactKind.BATCH_INPUT : SemanticArtifactKind.STAGE_RESULT;
                return new SemanticArtifactOrphanCandidate(new SemanticArtifactPathCoordinate(head.projectId(),head.runId(),kind,UUID.fromString(parts[2])),head.createdAt());
            }).collectList();
    }
    private static String key(SemanticArtifactPathCoordinate coordinate) {
        return "semantic/"+(coordinate.kind()==SemanticArtifactKind.BATCH_INPUT ? "batches/" : "results/")+coordinate.artifactId();
    }
    static String binding(SemanticArtifactCoordinate coordinate) {
        // Retention is governed by the lifecycle fence, not payload identity.
        // Its database timestamp precision must not change a replay's binding.
        String identity = "push-dataset-semantic-artifact-v1|"+coordinate.projectId()+"|"+coordinate.runId()
            +"|"+coordinate.semanticBatchId()+"|"+coordinate.taskType()+"|"+coordinate.kind()+"|"+coordinate.artifactId()
            +"|"+Objects.toString(coordinate.stageAttemptId(),"-");
        return PushDatasetRunDatabaseArtifacts.hash(identity.getBytes(StandardCharsets.UTF_8));
    }
    private static void requireLocator(SemanticArtifactCoordinate coordinate, StoredSemanticArtifact stored) {
        if (!coordinate.pathCoordinate().locator().equals(Objects.requireNonNull(stored).locator()))
            throw new IllegalArgumentException("Semantic artifact locator binding mismatch");
    }
}
