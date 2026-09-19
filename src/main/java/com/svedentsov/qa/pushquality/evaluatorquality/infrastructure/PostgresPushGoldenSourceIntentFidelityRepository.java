package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenSourceIntentFidelity;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenSourceIntentFidelityPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenSourceIntentFidelityService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;

/** PostgreSQL persistence for final, independent source-intent observations. */
@Repository
public class PostgresPushGoldenSourceIntentFidelityRepository
    implements PushGoldenSourceIntentFidelityPort {

    private final DatabaseClient database;
    private final TransactionalOperator transactions;

    public PostgresPushGoldenSourceIntentFidelityRepository(
        DatabaseClient database,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    @Override
    public Mono<PushGoldenSourceIntentFidelity.Assessment> check(
        PushGoldenSourceIntentFidelity.Scope scope
    ) {
        Objects.requireNonNull(scope, "scope");
        return database.sql("""
                SELECT public.push_quality_golden_source_intent_fidelity_passes_v870(
                    :projectId, :programId, :goldenDatasetId, :waveId
                ) AS passed
                """)
            .bind("projectId", scope.projectId())
            .bind("programId", scope.programId())
            .bind("goldenDatasetId", scope.goldenDatasetId())
            .bind("waveId", scope.waveId())
            .map((row, ignored) -> Boolean.TRUE.equals(
                row.get("passed", Boolean.class)
            ))
            .one()
            .defaultIfEmpty(false)
            .map(PushGoldenSourceIntentFidelity.Assessment::new);
    }

    @Override
    public Mono<PushGoldenSourceIntentFidelity.ReviewerRole>
        findActiveLocalHumanReviewerRole(
            PushGoldenSourceIntentFidelity.Scope scope,
            UUID observerUserId
        ) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(observerUserId, "observerUserId");
        return database.sql("""
                SELECT participant.participant_role
                  FROM push_quality_golden_dataset_participants participant
                  JOIN push_quality_golden_datasets dataset
                    ON dataset.id = participant.golden_dataset_id
                   AND dataset.project_id = participant.project_id
                   AND dataset.evaluator_code = participant.evaluator_code
                  JOIN push_quality_golden_dataset_waves wave
                    ON wave.id = :waveId
                   AND wave.golden_dataset_id = dataset.id
                   AND wave.project_id = dataset.project_id
                   AND wave.evaluator_code = dataset.evaluator_code
                   AND wave.source_purpose = 'INDEPENDENT_SOURCE'
                  JOIN project_memberships membership
                    ON membership.id = participant.membership_id
                   AND membership.project_id = participant.project_id
                   AND membership.user_id = participant.participant_user_id
                   AND membership.revoked_at IS NULL
                  JOIN iam_users observer
                    ON observer.id = participant.participant_user_id
                   AND observer.account_type = 'HUMAN'
                   AND observer.identity_source = 'LOCAL'
                   AND observer.status = 'ACTIVE'
                   AND observer.interactive_login_allowed
                 WHERE participant.golden_dataset_id = :goldenDatasetId
                   AND participant.project_id = :projectId
                   AND participant.evaluator_code = :evaluatorCode
                   AND dataset.program_id = :programId
                   AND participant.participant_user_id = :observerUserId
                   AND participant.participant_role IN ('REVIEWER_A', 'REVIEWER_B')
                   AND participant.principal_type = 'HUMAN'
                   AND participant.revoked_at IS NULL
                """)
            .bind("waveId", scope.waveId())
            .bind("goldenDatasetId", scope.goldenDatasetId())
            .bind("projectId", scope.projectId())
            .bind("evaluatorCode", scope.evaluatorCode())
            .bind("programId", scope.programId())
            .bind("observerUserId", observerUserId)
            .map((row, ignored) -> row.get("participant_role", String.class))
            .all()
            .filter(Objects::nonNull)
            .map(PushGoldenSourceIntentFidelity.ReviewerRole::valueOf)
            .collectList()
            .filter(roles -> roles.size() == 1)
            .map(roles -> roles.get(0));
    }

    @Override
    public Mono<Void> record(
        PushGoldenSourceIntentFidelity.Observation observation
    ) {
        Objects.requireNonNull(observation, "observation");
        var scope = observation.scope();
        return transactions.transactional(database.sql("""
                INSERT INTO push_quality_golden_source_intent_observations_v870 (
                    id, project_id, program_id, golden_dataset_id, evaluator_code,
                    wave_id, source_item_id, intent_event_id, observer_user_id,
                    observer_role, verdict, observed_content_sha256, evidence_hash,
                    expected_dataset_revision, expected_wave_revision, finality,
                    observed_at
                ) VALUES (
                    :id, :projectId, :programId, :goldenDatasetId, :evaluatorCode,
                    :waveId, :sourceItemId, :intentEventId, :observerUserId,
                    :observerRole, :verdict, :observedContentSha256, :evidenceHash,
                    :expectedDatasetRevision, :expectedWaveRevision, 'FINAL',
                    :observedAt
                )
                """)
            .bind("id", observation.id())
            .bind("projectId", scope.projectId())
            .bind("programId", scope.programId())
            .bind("goldenDatasetId", scope.goldenDatasetId())
            .bind("evaluatorCode", scope.evaluatorCode())
            .bind("waveId", scope.waveId())
            .bind("sourceItemId", observation.sourceItemId())
            .bind("intentEventId", observation.intentEventId())
            .bind("observerUserId", observation.observerUserId())
            .bind("observerRole", observation.observerRole().name())
            .bind("verdict", observation.verdict().name())
            .bind("observedContentSha256", observation.observedContentSha256())
            .bind("evidenceHash", observation.evidenceHash())
            .bind("expectedDatasetRevision", observation.expectedDatasetRevision())
            .bind("expectedWaveRevision", observation.expectedWaveRevision())
            .bind("observedAt", observation.observedAt())
            .fetch()
            .rowsUpdated()
            .then())
            .onErrorMap(
                DataIntegrityViolationException.class,
                ignored -> PushGoldenSourceIntentFidelityService.notReached()
            );
    }
}
