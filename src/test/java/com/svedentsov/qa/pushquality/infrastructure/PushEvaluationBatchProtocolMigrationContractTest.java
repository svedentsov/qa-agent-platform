package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluationBatchProtocolMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V511__Create_push_evaluation_batch_protocol.sql"
    );
    private static final Path EVALUATIONS = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/infrastructure/"
                    + "PostgresPushEvaluationPersistence.java"
    );
    private static final Path WORK = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/infrastructure/"
                    + "PostgresPushEvaluationWorkRepository.java"
    );

    @Test
    void stagingIsImmutableBoundedAndDoesNotLockRunOrJob() throws Exception {
        String ddl = Files.readString(MIGRATION);
        String stage = between(
                ddl,
                "CREATE OR REPLACE FUNCTION stage_push_evaluation_batch(",
                "CREATE OR REPLACE FUNCTION promote_push_evaluation_batch("
        );
        String normalized = stage.replaceAll("\\s+", " ");

        assertThat(ddl)
                .contains("CREATE TABLE push_evaluation_batch_staging")
                .contains("row_count BETWEEN 1 AND 500")
                .contains("pg_column_size(payload_json) <= 33554432")
                .contains("payload_hash ~ '^[0-9a-f]{64}$'")
                .contains("LIMIT 64");
        assertThat(normalized)
                .contains("This is deliberately a non-locking MVCC admission read")
                .doesNotContain("FROM public.push_evaluation_runs run FOR UPDATE")
                .doesNotContain("FROM public.push_evaluation_jobs job FOR UPDATE");
    }

    @Test
    void promotionUsesRunThenJobFenceAndSetBasedFacts() throws Exception {
        String ddl = Files.readString(MIGRATION);
        String promote = ddl.substring(ddl.indexOf(
                "CREATE OR REPLACE FUNCTION promote_push_evaluation_batch("
        ));
        int runLock = promote.indexOf(
                "FROM public.push_evaluation_runs run"
        );
        int jobLock = promote.indexOf(
                "FROM public.push_evaluation_jobs job",
                runLock
        );

        assertThat(runLock).isGreaterThanOrEqualTo(0);
        assertThat(jobLock).isGreaterThan(runLock);
        assertThat(promote)
                .contains("FOR UPDATE;")
                .contains("jsonb_array_elements(batch_payload -> 'rows')")
                .contains("INSERT INTO public.push_row_evaluations")
                .contains("INSERT INTO public.push_row_review_projections")
                .contains("INSERT INTO public.push_row_evaluation_attempts")
                .contains("INSERT INTO public.push_evaluation_findings")
                .contains("INSERT INTO public.push_row_metric_results")
                .contains("UPDATE public.push_evaluation_rows target")
                .contains("evaluation batch final checkpoint fence was lost")
                .contains("INSERT INTO public.push_evaluation_batch_promotions")
                .doesNotContain("FOR staged_row IN")
                .doesNotContain("FOR evaluation IN");
    }

    @Test
    void receiptIsDurableImmutableAndRuntimeGetsFunctionsOnly()
            throws Exception {
        String ddl = Files.readString(MIGRATION);
        String normalized = ddl.replaceAll("\\s+", " ");

        assertThat(ddl)
                .contains("CREATE TABLE push_evaluation_batch_promotions")
                .contains("uq_push_evaluation_batch_promotion_logical")
                .contains("lock_wait_millis BIGINT NOT NULL")
                .contains("transaction_millis BIGINT NOT NULL")
                .contains("lease_remaining_millis BIGINT NOT NULL")
                .contains("evaluation batch promotion receipt is immutable");
        assertThat(normalized)
                .contains(
                        "REVOKE ALL PRIVILEGES ON TABLE "
                                + "push_evaluation_batch_staging, "
                                + "push_evaluation_batch_promotions "
                                + "FROM qa_runtime"
                )
                .contains(
                        "GRANT EXECUTE ON FUNCTION "
                                + "stage_push_evaluation_batch("
                )
                .contains(
                        "GRANT EXECUTE ON FUNCTION "
                                + "promote_push_evaluation_batch(UUID) "
                                + "TO qa_runtime"
                )
                .doesNotContain(
                        "GRANT SELECT ON TABLE "
                                + "push_evaluation_batch_staging"
                )
                .doesNotContain(
                        "GRANT SELECT ON TABLE "
                                + "push_evaluation_batch_promotions"
                );
    }

    @Test
    void repositoryStagesThenPromotesAndRenewIsOneNonLockingUpdate()
            throws Exception {
        String evaluations = Files.readString(EVALUATIONS);
        String persist = between(
                evaluations,
                "public Mono<Void> persistEvaluations(",
                "private static boolean isBatchRunNotWritable("
        );
        String work = Files.readString(WORK);
        String renew = between(
                work,
                "public Mono<Boolean> renewLease(",
                "public Mono<Boolean> advance("
        );

        assertThat(persist)
                .contains("batchStaging.stage(command)")
                .contains(".flatMap(batchCommitter::promote)")
                .doesNotContain("lockWritableRun(context)")
                .doesNotContain("persistEvaluation(context")
                .doesNotContain("transactions.transactional");
        assertThat(renew)
                .contains("UPDATE push_evaluation_jobs job")
                .contains("FROM push_evaluation_runs run")
                .doesNotContain("lockRunStatus(")
                .doesNotContain("FOR UPDATE")
                .doesNotContain("transactions.transactional");
    }

    private static String between(
            String source,
            String startMarker,
            String endMarker
    ) {
        int start = source.indexOf(startMarker);
        int end = source.indexOf(endMarker, start + startMarker.length());
        if (start < 0 || end < 0) {
            throw new IllegalArgumentException("contract markers are missing");
        }
        return source.substring(start, end);
    }
}
