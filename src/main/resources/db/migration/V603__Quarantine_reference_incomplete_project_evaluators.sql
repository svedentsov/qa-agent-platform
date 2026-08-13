-- Reference-aware evaluator templates declare their exact dictionary types in
-- immutable template content.  Project definitions are executable only when
-- the current production prompt preserves one required, exact, published
-- project dictionary version for every declared type.  No latest-version
-- lookup is permitted here or at runtime.

-- V546 originally prohibited PACKAGED+DRAFT because packaged evaluators were
-- assumed to be unconditionally executable. Reference-aware templates make
-- DRAFT the explicit fail-closed availability state, while the remaining
-- archive/restore and metadata invariants stay unchanged.
ALTER TABLE push_evaluator_definitions
    DROP CONSTRAINT IF EXISTS chk_push_evaluator_definition_lifecycle;

ALTER TABLE push_evaluator_definitions
    ADD CONSTRAINT chk_push_evaluator_definition_lifecycle
        CHECK (
            lifecycle_state IN ('DRAFT', 'ACTIVE', 'ARCHIVED')
            AND (
                restore_state IS NULL
                OR restore_state = ANY (
                    ARRAY['DRAFT'::VARCHAR, 'ACTIVE'::VARCHAR]
                )
            )
            AND (
                (
                    lifecycle_state = 'ARCHIVED'
                    AND restore_state IS NOT NULL
                    AND archived_by IS NOT NULL
                    AND archived_at IS NOT NULL
                    AND archive_reason IS NOT NULL
                    AND btrim(archive_reason) <> ''
                ) OR (
                    lifecycle_state <> 'ARCHIVED'
                    AND restore_state IS NULL
                    AND archived_by IS NULL
                    AND archived_at IS NULL
                    AND archive_reason IS NULL
                )
            )
        );

ALTER TABLE push_evaluator_definition_events
    DROP CONSTRAINT IF EXISTS chk_push_evaluator_definition_event_type;

ALTER TABLE push_evaluator_definition_events
    ADD CONSTRAINT chk_push_evaluator_definition_event_type
        CHECK (event_type IN (
            'CREATED',
            'METADATA_UPDATED',
            'ACTIVATED',
            'MADE_DRAFT',
            'ARCHIVED',
            'RESTORED',
            'DELETED',
            'DELETE_REJECTED'
        ));

CREATE TEMP TABLE push_reference_required_types_v603
(
    evaluator_code VARCHAR(120) PRIMARY KEY,
    required_types VARCHAR(48)[] NOT NULL
)
ON COMMIT DROP;

-- Generated from the authoritative V602/48e template metadata.  Keeping the
-- complete mapping here also covers installations where an older template
-- base was absent and V602 could not advance that global production label.
INSERT INTO push_reference_required_types_v603(
    evaluator_code,
    required_types
)
VALUES
    ('TOV_ALCOHOL_REFERENCE', ARRAY['LEGAL_REFERENCE', 'PRODUCT_CATALOG']),
    ('TOV_BRAND_CAPS', ARRAY['BRAND_DICTIONARY', 'EXCEPTIONS']),
    ('TOV_BRAND_QUOTES', ARRAY['BRAND_DICTIONARY', 'EXCEPTIONS']),
    ('TOV_COUNTRY_CONTEXT', ARRAY['COUNTRY_POLICY']),
    ('TOV_CRM_NUMBER_EXCEPTION', ARRAY['PRODUCT_CATALOG']),
    ('TOV_CTA_WITH_DISCOUNT', ARRAY['PRODUCT_CATALOG']),
    ('TOV_CULTURAL_REFERENCE_CLARITY', ARRAY['EDITORIAL_LEXICON', 'EXCEPTIONS']),
    ('TOV_CULTURAL_REFERENCE_FREQUENCY', ARRAY['EDITORIAL_LEXICON']),
    ('TOV_DISCOUNT_NUMBER', ARRAY['PRODUCT_CATALOG']),
    ('TOV_DISCOUNT_PLACEMENT', ARRAY['PRODUCT_CATALOG']),
    ('TOV_DISPUTED_WORD', ARRAY['EDITORIAL_LEXICON', 'EXCEPTIONS', 'LEGAL_REFERENCE']),
    ('TOV_EDITORIAL_LEXICON', ARRAY['EDITORIAL_LEXICON', 'EXCEPTIONS', 'WORD_REPLACEMENTS']),
    ('TOV_EMOJI_DEVICE_COMPATIBILITY', ARRAY['EMOJI_ALLOWLIST', 'EMOJI_COMPATIBILITY_POLICY']),
    ('TOV_EMOJI_OMISSION_CONTEXT', ARRAY['EMOJI_COMPATIBILITY_POLICY', 'EXCEPTIONS']),
    ('TOV_EMOJI_PROHIBITED_CLASS', ARRAY['EMOJI_ALLOWLIST', 'EXCEPTIONS']),
    ('TOV_EXCLAMATION', ARRAY['EDITORIAL_LEXICON', 'EXCEPTIONS']),
    ('TOV_HEALTH_FACT_GROUNDING', ARRAY['LEGAL_REFERENCE', 'PRODUCT_CATALOG']),
    ('TOV_HEALTH_PROMISE', ARRAY['LEGAL_REFERENCE', 'PRODUCT_CATALOG']),
    ('TOV_HOLIDAY_REFERENCE', ARRAY['EXCEPTIONS', 'HOLIDAY_POLICY']),
    ('TOV_NO_DECEPTION', ARRAY['LEGAL_REFERENCE', 'PRODUCT_CATALOG']),
    ('TOV_NUMBER_BELOW_TEN', ARRAY['PRODUCT_CATALOG']),
    ('TOV_NUMBER_TEN_PLUS', ARRAY['PRODUCT_CATALOG']),
    ('TOV_OWN_BRAND_NAMING', ARRAY['BRAND_DICTIONARY', 'EXCEPTIONS']),
    ('TOV_PAIN_WORD_POSITION', ARRAY['EXCEPTIONS', 'PAIN_WORD_LIST']),
    ('TOV_PROMO_CLICHE', ARRAY['EDITORIAL_LEXICON', 'EXCEPTIONS']),
    ('TOV_PROMO_SUPERLATIVE', ARRAY['LEGAL_REFERENCE', 'PRODUCT_CATALOG']),
    ('TOV_UNFAMILIAR_EXPLANATION', ARRAY['EDITORIAL_LEXICON', 'EXCEPTIONS']),
    ('TOV_WORD_REPETITION', ARRAY['EDITORIAL_LEXICON', 'EXCEPTIONS']);

CREATE TEMP TABLE push_reference_quarantine_v603
ON COMMIT DROP
AS
SELECT definition.*,
       gen_random_uuid() AS event_id
  FROM push_evaluator_definitions definition
  JOIN push_reference_required_types_v603 requirement
    ON requirement.evaluator_code = definition.evaluator_code
 WHERE definition.ownership_kind = 'PACKAGED'
   AND definition.lifecycle_state = 'ACTIVE'
   AND NOT EXISTS (
       SELECT 1
         FROM push_evaluator_prompt_definitions prompt_definition
         JOIN push_evaluator_prompt_versions prompt_version
           ON prompt_version.project_id = prompt_definition.project_id
          AND prompt_version.evaluator_code = prompt_definition.evaluator_code
          AND prompt_version.id = prompt_definition.production_version_id
        WHERE prompt_definition.project_id = definition.project_id
          AND prompt_definition.evaluator_code = definition.evaluator_code
          AND prompt_definition.current_version_id =
              prompt_definition.production_version_id
          AND (
              SELECT count(*)
                FROM jsonb_array_elements(
                    prompt_version.runtime_configuration_json -> 'inputs'
                ) input(value)
               WHERE input.value ->> 'source' = 'PROJECT_REFERENCE'
          ) = cardinality(requirement.required_types)
          AND NOT EXISTS (
              SELECT 1
                FROM jsonb_array_elements(
                    prompt_version.runtime_configuration_json -> 'inputs'
                ) input(value)
               WHERE input.value ->> 'source' = 'PROJECT_REFERENCE'
                 AND (
                     input.value ->> 'required' IS DISTINCT FROM 'true'
                     OR NOT (
                         input.value ->> 'referenceType' = ANY (
                             requirement.required_types
                         )
                     )
                     OR input.value ->> 'referenceVersionId'
                         !~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
                 )
          )
          AND NOT EXISTS (
              SELECT 1
                FROM unnest(requirement.required_types)
                    required(reference_type)
               WHERE NOT EXISTS (
                   SELECT 1
                     FROM jsonb_array_elements(
                         prompt_version.runtime_configuration_json -> 'inputs'
                     ) input(value)
                     JOIN push_project_dictionary_versions dictionary
                       ON dictionary.project_id = definition.project_id
                      AND dictionary.dictionary_type =
                          required.reference_type
                      AND dictionary.id = CASE
                          WHEN input.value ->> 'referenceVersionId'
                              ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
                          THEN (input.value ->> 'referenceVersionId')::UUID
                          ELSE NULL
                      END
                      AND dictionary.status = 'PUBLISHED'
                    WHERE input.value ->> 'source' = 'PROJECT_REFERENCE'
                      AND input.value ->> 'required' = 'true'
                      AND input.value ->> 'referenceType' =
                          required.reference_type
               )
          )
   );

UPDATE push_evaluator_definitions definition
   SET lifecycle_state = 'DRAFT',
       definition_revision = definition.definition_revision + 1,
       updated_by = 'pcqg-e11-reference-availability-v603',
       updated_at = statement_timestamp()
  FROM push_reference_quarantine_v603 quarantine
 WHERE definition.project_id = quarantine.project_id
   AND definition.evaluator_code = quarantine.evaluator_code
   AND definition.definition_revision = quarantine.definition_revision
   AND definition.lifecycle_state = 'ACTIVE';

INSERT INTO push_evaluator_definition_events (
    id, project_id, evaluator_code, event_type, definition_revision,
    before_json, after_json, actor_id, reason, correlation_id,
    idempotency_key_hash, request_fingerprint, occurred_at
)
SELECT quarantine.event_id,
       quarantine.project_id,
       quarantine.evaluator_code,
       'MADE_DRAFT',
       current.definition_revision,
       jsonb_build_object(
           'projectId', quarantine.project_id,
           'evaluatorCode', quarantine.evaluator_code,
           'familyCode', quarantine.family_code,
           'ownership', quarantine.ownership_kind,
           'lifecycleState', quarantine.lifecycle_state,
           'restoreState', quarantine.restore_state,
           'label', quarantine.label,
           'description', quarantine.description,
           'definitionRevision', quarantine.definition_revision,
           'everBound', quarantine.ever_bound,
           'everExecuted', quarantine.ever_executed,
           'createdBy', quarantine.created_by,
           'createdAt', quarantine.created_at,
           'updatedBy', quarantine.updated_by,
           'updatedAt', quarantine.updated_at,
           'archivedBy', quarantine.archived_by,
           'archivedAt', quarantine.archived_at,
           'archiveReason', quarantine.archive_reason
       ),
       jsonb_build_object(
           'projectId', current.project_id,
           'evaluatorCode', current.evaluator_code,
           'familyCode', current.family_code,
           'ownership', current.ownership_kind,
           'lifecycleState', current.lifecycle_state,
           'restoreState', current.restore_state,
           'label', current.label,
           'description', current.description,
           'definitionRevision', current.definition_revision,
           'everBound', current.ever_bound,
           'everExecuted', current.ever_executed,
           'createdBy', current.created_by,
           'createdAt', current.created_at,
           'updatedBy', current.updated_by,
           'updatedAt', current.updated_at,
           'archivedBy', current.archived_by,
           'archivedAt', current.archived_at,
           'archiveReason', current.archive_reason
       ),
       'pcqg-e11-reference-availability-v603',
       'REQUIRED_PROJECT_REFERENCES_UNAVAILABLE',
       gen_random_uuid(),
       encode(digest(
           convert_to(
               'v603-reference-availability:' || quarantine.project_id::TEXT
                   || ':' || quarantine.evaluator_code,
               'UTF8'
           ),
           'sha256'
       ), 'hex'),
       encode(digest(
           convert_to(
               'v603-reference-availability-request:'
                   || quarantine.project_id::TEXT || ':'
                   || quarantine.evaluator_code || ':'
                   || quarantine.definition_revision::TEXT,
               'UTF8'
           ),
           'sha256'
       ), 'hex'),
       current.updated_at
  FROM push_reference_quarantine_v603 quarantine
  JOIN push_evaluator_definitions current
    ON current.project_id = quarantine.project_id
   AND current.evaluator_code = quarantine.evaluator_code
 WHERE current.lifecycle_state = 'DRAFT'
   AND current.definition_revision = quarantine.definition_revision + 1;

DO $verify_reference_availability_v603$
DECLARE
    mapped_count INTEGER;
    mapped_slots INTEGER;
BEGIN
    SELECT count(*), sum(cardinality(required_types))
      INTO mapped_count, mapped_slots
      FROM push_reference_required_types_v603;

    IF mapped_count <> 28 OR mapped_slots <> 50 THEN
        RAISE EXCEPTION 'V603 authoritative reference mapping is incomplete'
            USING ERRCODE = '23514';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_reference_quarantine_v603 quarantine
          JOIN push_evaluator_definitions current
            ON current.project_id = quarantine.project_id
           AND current.evaluator_code = quarantine.evaluator_code
         WHERE current.lifecycle_state <> 'DRAFT'
            OR current.definition_revision <>
                quarantine.definition_revision + 1
    ) THEN
        RAISE EXCEPTION 'V603 failed to quarantine an unsafe evaluator'
            USING ERRCODE = '23514';
    END IF;
END
$verify_reference_availability_v603$;

COMMENT ON COLUMN push_evaluator_definitions.lifecycle_state IS
    'ACTIVE is selectable for new runs; reference-incomplete packaged evaluators remain DRAFT until exact required dictionary versions are configured.';
