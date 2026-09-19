-- Source-intent fidelity is a separate human evidence gate.  The requested
-- intent remains immutable provenance and is never treated as an oracle label.

CREATE TABLE public.push_quality_golden_source_intent_observations_v870
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    program_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    wave_id UUID NOT NULL,
    source_item_id UUID NOT NULL,
    intent_event_id UUID NOT NULL,
    observer_user_id UUID NOT NULL,
    observer_role VARCHAR(24) NOT NULL,
    verdict VARCHAR(16) NOT NULL,
    observed_content_sha256 CHAR(64) NOT NULL,
    evidence_hash CHAR(64) NOT NULL,
    expected_dataset_revision BIGINT NOT NULL,
    expected_wave_revision BIGINT NOT NULL,
    finality VARCHAR(8) NOT NULL DEFAULT 'FINAL',
    observed_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_golden_source_intent_observation_program_v870
        FOREIGN KEY (program_id, project_id)
        REFERENCES public.push_quality_golden_programs(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_golden_source_intent_observation_wave_v870
        FOREIGN KEY (wave_id, golden_dataset_id, project_id, evaluator_code)
        REFERENCES public.push_quality_golden_dataset_waves(
            id, golden_dataset_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_golden_source_intent_observation_source_v870
        FOREIGN KEY (
            source_item_id, golden_dataset_id, project_id, evaluator_code
        ) REFERENCES public.push_quality_golden_dataset_source_items(
            id, golden_dataset_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_golden_source_intent_observation_event_v870
        FOREIGN KEY (intent_event_id)
        REFERENCES public.push_quality_golden_provenance_intent_maps(event_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_golden_source_intent_observation_user_v870
        FOREIGN KEY (observer_user_id)
        REFERENCES public.iam_users(id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_golden_source_intent_observation_role_v870
        UNIQUE (wave_id, source_item_id, observer_role),
    CONSTRAINT ck_golden_source_intent_observation_values_v870 CHECK (
        observer_role IN ('REVIEWER_A', 'REVIEWER_B')
        AND verdict IN ('MATCH', 'MISMATCH', 'UNRESOLVED')
        AND finality = 'FINAL'
        AND observed_content_sha256 ~ '^[0-9a-f]{64}$'
        AND evidence_hash ~ '^[0-9a-f]{64}$'
        AND expected_dataset_revision > 0
        AND expected_wave_revision > 0
        AND evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
    )
);

CREATE INDEX ix_golden_source_intent_observation_scope_v870
    ON public.push_quality_golden_source_intent_observations_v870(
        project_id, program_id, golden_dataset_id, wave_id, source_item_id
    );

COMMENT ON TABLE public.push_quality_golden_source_intent_observations_v870 IS
    'Two independent final human decisions about whether the exact immutable source content satisfies its recorded intent provenance. It is not an oracle or model result.';

CREATE FUNCTION public.validate_golden_source_intent_observation_v870()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
    expected_count INTEGER;
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM public.push_quality_golden_datasets dataset
          JOIN public.push_quality_golden_dataset_waves wave
            ON wave.id = NEW.wave_id
           AND wave.golden_dataset_id = dataset.id
           AND wave.project_id = dataset.project_id
           AND wave.evaluator_code = dataset.evaluator_code
           AND wave.source_purpose = 'INDEPENDENT_SOURCE'
          JOIN public.push_quality_golden_dataset_annotation_units unit
            ON unit.wave_id = wave.id
           AND unit.golden_dataset_id = wave.golden_dataset_id
           AND unit.project_id = wave.project_id
           AND unit.evaluator_code = wave.evaluator_code
           AND unit.source_item_id = NEW.source_item_id
           AND unit.execution_candidate_id IS NULL
          JOIN public.push_quality_golden_dataset_source_items source
            ON source.id = unit.source_item_id
           AND source.golden_dataset_id = unit.golden_dataset_id
           AND source.project_id = unit.project_id
           AND source.evaluator_code = unit.evaluator_code
           AND source.eligibility_status = 'ELIGIBLE'
         WHERE dataset.id = NEW.golden_dataset_id
           AND dataset.project_id = NEW.project_id
           AND dataset.program_id = NEW.program_id
           AND dataset.evaluator_code = NEW.evaluator_code
           AND dataset.aggregate_revision = NEW.expected_dataset_revision
           AND wave.aggregate_revision = NEW.expected_wave_revision
           AND source.content_sha256 = NEW.observed_content_sha256
    ) THEN
        RAISE EXCEPTION 'SOURCE_INTENT_FIDELITY_NOT_REACHED'
            USING ERRCODE = '23514';
    END IF;

    SELECT count(*)::INTEGER
      INTO expected_count
      FROM public.push_quality_golden_provenance_source_intents intent
      JOIN public.push_quality_golden_provenance_intent_maps intent_map
        ON intent_map.event_id = intent.event_id
      JOIN public.push_quality_golden_provenance_events intent_event
        ON intent_event.id = intent_map.event_id
       AND intent_event.kind = 'SOURCE_INTENTS'
      JOIN public.push_quality_golden_provenance_source_datasets source_dataset
        ON source_dataset.event_id = intent_map.dataset_event_id
      JOIN public.push_quality_golden_provenance_events dataset_event
        ON dataset_event.id = source_dataset.event_id
       AND dataset_event.kind = 'SOURCE_DATASET'
      JOIN public.push_quality_golden_dataset_source_items source
        ON source.id = intent.source_item_id
     WHERE intent.event_id = NEW.intent_event_id
       AND intent.source_item_id = NEW.source_item_id
       AND btrim(intent.requested_intent) <> ''
       AND intent_event.project_id = NEW.project_id
       AND intent_event.program_id = NEW.program_id
       AND intent_event.golden_dataset_id = NEW.golden_dataset_id
       AND dataset_event.project_id = NEW.project_id
       AND dataset_event.program_id = NEW.program_id
       AND dataset_event.golden_dataset_id = NEW.golden_dataset_id
       AND source_dataset.import_id = source.import_id
       AND source.golden_dataset_id = NEW.golden_dataset_id
       AND source.project_id = NEW.project_id
       AND source.evaluator_code = NEW.evaluator_code;
    IF expected_count <> 1 THEN
        RAISE EXCEPTION 'SOURCE_INTENT_FIDELITY_NOT_REACHED'
            USING ERRCODE = '23514';
    END IF;

    IF NOT EXISTS (
        SELECT 1
          FROM public.push_quality_golden_dataset_participants participant
          JOIN public.project_memberships membership
            ON membership.id = participant.membership_id
           AND membership.project_id = participant.project_id
           AND membership.user_id = participant.participant_user_id
           AND membership.revoked_at IS NULL
          JOIN public.iam_users observer
            ON observer.id = participant.participant_user_id
           AND observer.account_type = 'HUMAN'
           AND observer.identity_source = 'LOCAL'
           AND observer.status = 'ACTIVE'
           AND observer.interactive_login_allowed
         WHERE participant.golden_dataset_id = NEW.golden_dataset_id
           AND participant.project_id = NEW.project_id
           AND participant.evaluator_code = NEW.evaluator_code
           AND participant.participant_user_id = NEW.observer_user_id
           AND participant.participant_role = NEW.observer_role
           AND participant.principal_type = 'HUMAN'
           AND participant.revoked_at IS NULL
    ) THEN
        RAISE EXCEPTION 'SOURCE_INTENT_FIDELITY_NOT_REACHED'
            USING ERRCODE = '23514';
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER validate_golden_source_intent_observation_v870
    BEFORE INSERT ON public.push_quality_golden_source_intent_observations_v870
    FOR EACH ROW
    EXECUTE FUNCTION public.validate_golden_source_intent_observation_v870();

CREATE FUNCTION public.guard_golden_source_intent_observation_immutable_v870()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
BEGIN
    RAISE EXCEPTION 'Source-intent fidelity observations are immutable'
        USING ERRCODE = '23514';
END;
$$;

CREATE TRIGGER guard_golden_source_intent_observation_immutable_v870
    BEFORE UPDATE OR DELETE
    ON public.push_quality_golden_source_intent_observations_v870
    FOR EACH ROW
    EXECUTE FUNCTION public.guard_golden_source_intent_observation_immutable_v870();

CREATE FUNCTION public.push_quality_golden_source_intent_fidelity_passes_v870(
    target_project_id UUID,
    target_program_id UUID,
    target_dataset_id UUID,
    target_wave_id UUID DEFAULT NULL
)
RETURNS BOOLEAN
LANGUAGE SQL
STABLE
SET search_path = pg_catalog, public
AS $$
    WITH selected AS (
        SELECT DISTINCT
               unit.source_item_id,
               unit.wave_id,
               unit.golden_dataset_id,
               unit.project_id,
               unit.evaluator_code,
               source.import_id,
               source.content_sha256,
               dataset.aggregate_revision AS dataset_revision,
               wave.aggregate_revision AS wave_revision
          FROM public.push_quality_golden_dataset_annotation_units unit
          JOIN public.push_quality_golden_dataset_waves wave
            ON wave.id = unit.wave_id
           AND wave.golden_dataset_id = unit.golden_dataset_id
           AND wave.project_id = unit.project_id
           AND wave.evaluator_code = unit.evaluator_code
           AND wave.source_purpose = 'INDEPENDENT_SOURCE'
          JOIN public.push_quality_golden_dataset_source_items source
            ON source.id = unit.source_item_id
           AND source.golden_dataset_id = unit.golden_dataset_id
           AND source.project_id = unit.project_id
           AND source.evaluator_code = unit.evaluator_code
           AND source.eligibility_status = 'ELIGIBLE'
          JOIN public.push_quality_golden_datasets dataset
            ON dataset.id = unit.golden_dataset_id
           AND dataset.project_id = unit.project_id
           AND dataset.evaluator_code = unit.evaluator_code
         WHERE unit.project_id = target_project_id
           AND dataset.program_id = target_program_id
           AND unit.golden_dataset_id = target_dataset_id
           AND unit.source_item_id IS NOT NULL
           AND unit.execution_candidate_id IS NULL
           AND (target_wave_id IS NULL OR unit.wave_id = target_wave_id)
    ),
    expected_intents AS (
        SELECT selected.source_item_id, selected.wave_id, intent.event_id
          FROM selected
          JOIN public.push_quality_golden_provenance_source_intents intent
            ON intent.source_item_id = selected.source_item_id
          JOIN public.push_quality_golden_provenance_intent_maps intent_map
            ON intent_map.event_id = intent.event_id
          JOIN public.push_quality_golden_provenance_events intent_event
            ON intent_event.id = intent_map.event_id
           AND intent_event.kind = 'SOURCE_INTENTS'
          JOIN public.push_quality_golden_provenance_source_datasets source_dataset
            ON source_dataset.event_id = intent_map.dataset_event_id
          JOIN public.push_quality_golden_provenance_events dataset_event
            ON dataset_event.id = source_dataset.event_id
           AND dataset_event.kind = 'SOURCE_DATASET'
         WHERE btrim(intent.requested_intent) <> ''
           AND intent_event.project_id = selected.project_id
           AND intent_event.program_id = target_program_id
           AND intent_event.golden_dataset_id = selected.golden_dataset_id
           AND dataset_event.project_id = selected.project_id
           AND dataset_event.program_id = target_program_id
           AND dataset_event.golden_dataset_id = selected.golden_dataset_id
           AND source_dataset.import_id = selected.import_id
    ),
    expected AS (
        SELECT source_item_id, wave_id,
               count(*)::INTEGER AS expected_count,
               count(DISTINCT event_id)::INTEGER AS expected_event_count
          FROM expected_intents
         GROUP BY source_item_id, wave_id
    ),
    observed AS (
        SELECT selected.source_item_id, selected.wave_id,
               count(observation.id)::INTEGER AS observed_count,
               count(DISTINCT observation.observer_user_id)::INTEGER
                   AS observer_count,
               count(DISTINCT observation.observer_role)::INTEGER
                   AS role_count,
               count(*) FILTER (WHERE participant.id IS NOT NULL
                   AND membership.id IS NOT NULL
                   AND observer.id IS NOT NULL)::INTEGER AS authorized_count,
               count(*) FILTER (WHERE observation.verdict = 'MATCH'
                   AND observation.observed_content_sha256 = selected.content_sha256
                   AND observation.expected_dataset_revision
                       = selected.dataset_revision
                   AND observation.expected_wave_revision
                       = selected.wave_revision
                   AND participant.id IS NOT NULL
                   AND membership.id IS NOT NULL
                   AND observer.id IS NOT NULL
                   AND EXISTS (
                       SELECT 1
                         FROM expected_intents expected_match
                        WHERE expected_match.source_item_id = selected.source_item_id
                          AND expected_match.wave_id = selected.wave_id
                          AND expected_match.event_id = observation.intent_event_id
                   ))::INTEGER AS match_count,
               count(*) FILTER (WHERE observation.verdict IN (
                   'MISMATCH', 'UNRESOLVED'
               ))::INTEGER AS nonmatch_count
          FROM selected
          LEFT JOIN public.push_quality_golden_source_intent_observations_v870 observation
            ON observation.wave_id = selected.wave_id
           AND observation.source_item_id = selected.source_item_id
           AND observation.golden_dataset_id = selected.golden_dataset_id
           AND observation.project_id = selected.project_id
          LEFT JOIN public.push_quality_golden_dataset_participants participant
            ON participant.golden_dataset_id = selected.golden_dataset_id
           AND participant.project_id = selected.project_id
           AND participant.evaluator_code = selected.evaluator_code
           AND participant.participant_user_id = observation.observer_user_id
           AND participant.participant_role = observation.observer_role
           AND participant.principal_type = 'HUMAN'
           AND participant.revoked_at IS NULL
          LEFT JOIN public.project_memberships membership
            ON membership.id = participant.membership_id
           AND membership.project_id = participant.project_id
           AND membership.user_id = participant.participant_user_id
           AND membership.revoked_at IS NULL
          LEFT JOIN public.iam_users observer
            ON observer.id = participant.participant_user_id
           AND observer.account_type = 'HUMAN'
           AND observer.identity_source = 'LOCAL'
           AND observer.status = 'ACTIVE'
           AND observer.interactive_login_allowed
         GROUP BY selected.source_item_id, selected.wave_id,
                  selected.content_sha256, selected.dataset_revision,
                  selected.wave_revision
    ),
    violations AS (
        SELECT selected.source_item_id, selected.wave_id,
               coalesce(expected.expected_count, 0) AS expected_count,
               coalesce(expected.expected_event_count, 0)
                   AS expected_event_count,
               coalesce(observed.observed_count, 0) AS observed_count,
               coalesce(observed.observer_count, 0) AS observer_count,
               coalesce(observed.role_count, 0) AS role_count,
               coalesce(observed.authorized_count, 0) AS authorized_count,
               coalesce(observed.match_count, 0) AS match_count,
               coalesce(observed.nonmatch_count, 0) AS nonmatch_count
          FROM selected
          LEFT JOIN expected
            ON expected.source_item_id = selected.source_item_id
           AND expected.wave_id = selected.wave_id
          LEFT JOIN observed
            ON observed.source_item_id = selected.source_item_id
           AND observed.wave_id = selected.wave_id
    )
    SELECT EXISTS (SELECT 1 FROM selected)
       AND NOT EXISTS (
           SELECT 1
             FROM violations
            WHERE expected_count <> 1
               OR expected_event_count <> 1
               OR observed_count <> 2
               OR observer_count <> 2
               OR role_count <> 2
               OR authorized_count <> 2
               OR match_count <> 2
               OR nonmatch_count <> 0
       )
$$;

CREATE FUNCTION public.guard_golden_source_intent_fidelity_before_readiness_v870()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM public.push_quality_golden_datasets dataset
         WHERE dataset.id = NEW.golden_dataset_id
           AND dataset.project_id = NEW.project_id
           AND dataset.evaluator_code = NEW.evaluator_code
           AND public.push_quality_golden_source_intent_fidelity_passes_v870(
               dataset.project_id, dataset.program_id, dataset.id, NEW.wave_id
           )
    ) THEN
        RAISE EXCEPTION 'SOURCE_INTENT_FIDELITY_NOT_REACHED'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER guard_golden_source_intent_fidelity_before_readiness_v870
    BEFORE INSERT OR UPDATE
    ON public.push_quality_golden_dataset_readiness_assessments
    FOR EACH ROW
    EXECUTE FUNCTION public.guard_golden_source_intent_fidelity_before_readiness_v870();

REVOKE ALL ON TABLE
    public.push_quality_golden_source_intent_observations_v870
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    public.push_quality_golden_source_intent_fidelity_passes_v870(UUID, UUID, UUID, UUID)
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    public.validate_golden_source_intent_observation_v870()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    public.guard_golden_source_intent_fidelity_before_readiness_v870()
    FROM PUBLIC;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON TABLE
            public.push_quality_golden_source_intent_observations_v870
            TO qa_runtime;
        REVOKE UPDATE, DELETE, TRUNCATE ON TABLE
            public.push_quality_golden_source_intent_observations_v870
            FROM qa_runtime;
        GRANT EXECUTE ON FUNCTION
            public.push_quality_golden_source_intent_fidelity_passes_v870(UUID, UUID, UUID, UUID)
            TO qa_runtime;
        GRANT EXECUTE ON FUNCTION
            public.validate_golden_source_intent_observation_v870()
            TO qa_runtime;
    END IF;
END
$$;
