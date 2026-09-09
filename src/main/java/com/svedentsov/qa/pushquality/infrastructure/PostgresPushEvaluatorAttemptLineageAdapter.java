package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptLineagePort;
import com.svedentsov.qa.pushquality.application.ValidatedSemanticStageResultWrite;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorAttemptResultContracts.AttemptResultValues;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;

/** Records exact identities and allowlisted validated result values, never inputs, oracle or model messages. */
@Repository
public class PostgresPushEvaluatorAttemptLineageAdapter implements PushEvaluatorAttemptLineagePort {
    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final TransactionalOperator transactions;

    public PostgresPushEvaluatorAttemptLineageAdapter(DatabaseClient database, ObjectMapper mapper,
                                                     ReactiveTransactionManager transactionManager) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.transactions = TransactionalOperator.create(Objects.requireNonNull(transactionManager, "transactionManager"));
    }

    @Override public Mono<com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort.StageMetadataWriteResult>
    publishWithMembership(ValidatedSemanticStageResultWrite write,
        Mono<com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort.StageMetadataWriteResult> publication) {
        return publication.flatMap(result -> record(write).thenReturn(result))
            .as(transactions::transactional);
    }

    @Override public Mono<Void> reserve(Reservation reservation) {
        var required = Objects.requireNonNull(reservation, "reservation");
        return expect(database.sql("""
            SELECT public.reserve_push_evaluator_attempt_subjects_v788(
                :projectId, :runId, :batchId, :attemptId, :subjects) AS member_count
            """).bind("projectId", required.projectId()).bind("runId", required.runId())
            .bind("batchId", required.semanticBatchId()).bind("attemptId", required.attemptId())
            .bind("subjects", json(required.subjects())), required.subjects().size());
    }

    @Override public Mono<Void> record(ValidatedSemanticStageResultWrite write) {
        Objects.requireNonNull(write, "write");
        List<ResultReference> references;
        List<ResultValue> values;
        if (write.output() instanceof ConfigurableEvaluatorScoreOutput output) {
            references = output.results().stream().map(value -> new ResultReference(
                value.ruleCode().name(), value.itemRef(), value.contentHash())).toList();
            values = output.results().stream().map(value -> new ResultValue(
                value.ruleCode().name(), value.itemRef(), AttemptResultValues.from(value))).toList();
        } else if (write.output() instanceof ConfigurableEvaluatorOutput output) {
            references = output.results().stream().map(value -> new ResultReference(
                value.ruleCode().name(), value.itemRef(), value.contentHash())).toList();
            values = output.results().stream().map(value -> new ResultValue(
                value.ruleCode().name(), value.itemRef(), AttemptResultValues.from(value))).toList();
        } else {
            return Mono.empty();
        }
        return expect(database.sql("""
            SELECT public.record_push_evaluator_attempt_results_v788(
                :projectId, :runId, :batchId, :attemptId, :resultId,
                :outputFingerprint, :members) AS member_count
            """).bind("projectId", write.access().projectId()).bind("runId", write.access().runId())
            .bind("batchId", write.access().semanticBatchId()).bind("attemptId", write.stageAttemptId())
            .bind("resultId", write.stageResultId()).bind("outputFingerprint", write.outputFingerprint())
            .bind("members", json(references)), references.size())
            .then(expect(database.sql("""
                SELECT public.record_push_evaluator_attempt_values_v789(
                    :projectId, :runId, :attemptId, :resultId, :values) AS member_count
                """).bind("projectId", write.access().projectId()).bind("runId", write.access().runId())
                .bind("attemptId", write.stageAttemptId()).bind("resultId", write.stageResultId())
                .bind("values", json(values)), values.size()))
            .as(transactions::transactional);
    }

    private Mono<Void> expect(DatabaseClient.GenericExecuteSpec statement, int count) {
        return statement.map((row, ignored) -> row.get("member_count", Integer.class)).one()
            .switchIfEmpty(Mono.error(new IllegalStateException("Attempt lineage write returned no receipt")))
            .flatMap(actual -> actual == count ? Mono.empty()
                : Mono.error(new IllegalStateException("Attempt lineage membership count differs")));
    }

    private Json json(Object value) {
        try { return Json.of(mapper.writeValueAsString(value)); }
        catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot encode attempt lineage identities", error);
        }
    }

    private record ResultReference(String evaluatorCode, String itemRef, String contentHash) { }
    private record ResultValue(String evaluatorCode, String itemRef, AttemptResultValues value) { }
}
