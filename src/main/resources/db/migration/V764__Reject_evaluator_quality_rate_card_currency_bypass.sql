-- Resolve the authoritative rate card independently of caller-supplied
-- currency.  Otherwise a caller can turn a configured USD model into a
-- false NOT_CONFIGURED attribution simply by submitting EUR.
CREATE OR REPLACE FUNCTION validate_push_evaluator_quality_attempt_attribution()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    attempt_started_at TIMESTAMPTZ;
    member_created_at TIMESTAMPTZ;
    member_method VARCHAR(80);
    member_count BIGINT;
    token_usage_confirmed BOOLEAN;
    authoritative_rate_card_id UUID;
    authoritative_currency CHAR(3);
    expected_rate_card_id UUID;
    expected_status VARCHAR(24);
BEGIN
    SELECT attempt.started_at,
           member.created_at,
           member.allocation_method,
           exchange.token_usage_confirmed
      INTO attempt_started_at, member_created_at, member_method,
           token_usage_confirmed
      FROM push_evaluator_quality_attempt_members member
      JOIN push_semantic_stage_attempts attempt
        ON attempt.id = member.attempt_id
       AND attempt.project_id = member.project_id
       AND attempt.run_id = member.run_id
      JOIN push_semantic_llm_exchanges exchange
        ON exchange.attempt_id = attempt.id
       AND exchange.project_id = attempt.project_id
       AND exchange.run_id = attempt.run_id
       AND exchange.semantic_batch_id = attempt.semantic_batch_id
       AND exchange.semantic_task_type = attempt.semantic_task_type
       AND exchange.provider_name = NEW.provider
       AND exchange.model_name = NEW.model
     WHERE member.project_id = NEW.project_id
       AND member.run_id = NEW.run_id
       AND member.attempt_id = NEW.attempt_id
       AND member.evaluator_version_id = NEW.evaluator_version_id;

    IF attempt_started_at IS NULL THEN
        RAISE EXCEPTION 'Evaluator attempt attribution lacks exchange-backed membership authority'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.created_at < member_created_at THEN
        RAISE EXCEPTION 'Evaluator attempt attribution predates membership reservation'
            USING ERRCODE = '23514';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(
        jsonb_build_array(NEW.provider, NEW.model)::TEXT,
        764
    ));

    SELECT count(*)
      INTO member_count
      FROM push_evaluator_quality_attempt_members member
     WHERE member.project_id = NEW.project_id
       AND member.run_id = NEW.run_id
       AND member.attempt_id = NEW.attempt_id;

    SELECT card.id, card.currency
      INTO authoritative_rate_card_id, authoritative_currency
      FROM push_evaluator_quality_rate_card_versions card
     WHERE card.provider = NEW.provider
       AND card.model = NEW.model
       AND card.effective_from <= attempt_started_at
       AND (
           card.effective_until IS NULL
           OR card.effective_until > attempt_started_at
       )
     ORDER BY card.effective_from DESC, card.id DESC
     LIMIT 1;

    IF authoritative_rate_card_id IS NOT NULL
       AND btrim(NEW.currency) <> btrim(authoritative_currency) THEN
        RAISE EXCEPTION 'Evaluator attempt attribution currency does not match authoritative rate card'
            USING ERRCODE = '23514';
    END IF;

    IF NOT token_usage_confirmed THEN
        expected_status := 'UNAVAILABLE';
        expected_rate_card_id := NULL;
    ELSIF authoritative_rate_card_id IS NULL THEN
        expected_status := 'NOT_CONFIGURED';
        expected_rate_card_id := NULL;
    ELSIF member_method = 'SINGLE' AND member_count = 1 THEN
        expected_status := 'EXACT';
        expected_rate_card_id := authoritative_rate_card_id;
    ELSIF member_method = 'EQUAL_BY_BOUND_EVALUATOR_V1'
          AND member_count > 1 THEN
        expected_status := 'ALLOCATED';
        expected_rate_card_id := authoritative_rate_card_id;
    ELSE
        RAISE EXCEPTION 'Evaluator attempt membership is incomplete for attribution'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.attribution_status <> expected_status
       OR NEW.rate_card_version_id
           IS DISTINCT FROM expected_rate_card_id THEN
        RAISE EXCEPTION 'Evaluator attempt attribution does not match authoritative usage and rate card'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

COMMENT ON FUNCTION validate_push_evaluator_quality_attempt_attribution() IS
    'V764: validates attempt attribution against the provider/model/time rate card before checking caller currency; NOT_CONFIGURED is valid only when no such card exists.';
