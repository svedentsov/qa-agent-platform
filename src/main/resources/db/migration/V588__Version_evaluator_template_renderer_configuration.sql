-- Move visible prompt composition out of Java and into immutable template
-- versions. Historical v1 rows stay byte-for-byte unchanged; each referenced
-- current/production row receives a v2 child with the same compiled prompt.

CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TEMPORARY TABLE push_evaluator_template_renderer_v588
(
    evaluator_code VARCHAR(120) NOT NULL,
    base_version_id UUID NOT NULL,
    replacement_version_id UUID NOT NULL,
    replacement_version_number INTEGER NOT NULL,
    replacement_content_json JSONB NOT NULL,
    PRIMARY KEY (evaluator_code, base_version_id),
    UNIQUE (replacement_version_id),
    UNIQUE (evaluator_code, replacement_version_number)
) ON COMMIT DROP;

WITH referenced AS (
    SELECT DISTINCT
        definition.evaluator_code,
        pointer.version_id AS base_version_id
      FROM push_evaluator_template_definitions definition
 CROSS JOIN LATERAL (
           VALUES
               (definition.current_version_id),
               (definition.production_version_id)
       ) pointer(version_id)
     WHERE pointer.version_id IS NOT NULL
),
legacy AS (
    SELECT
        referenced.evaluator_code,
        referenced.base_version_id,
        version.content_json,
        md5(
            'push-evaluator-template-renderer-v588:'
            || referenced.evaluator_code || ':'
            || referenced.base_version_id::text
        ) AS replacement_hash
      FROM referenced
      JOIN push_evaluator_template_versions version
        ON version.evaluator_code = referenced.evaluator_code
       AND version.id = referenced.base_version_id
     WHERE version.content_version = 'push-evaluator-template-content-v1'
),
numbered AS (
    SELECT
        legacy.*,
        maximum.maximum_version
            + row_number() OVER (
                PARTITION BY legacy.evaluator_code
                ORDER BY legacy.base_version_id
            ) AS replacement_version_number
      FROM legacy
      JOIN (
          SELECT evaluator_code, max(version_number) AS maximum_version
            FROM push_evaluator_template_versions
           GROUP BY evaluator_code
      ) maximum USING (evaluator_code)
)
INSERT INTO push_evaluator_template_renderer_v588 (
    evaluator_code,
    base_version_id,
    replacement_version_id,
    replacement_version_number,
    replacement_content_json
)
SELECT
    evaluator_code,
    base_version_id,
    (
        substr(replacement_hash, 1, 8) || '-'
        || substr(replacement_hash, 9, 4) || '-'
        || substr(replacement_hash, 13, 4) || '-'
        || substr(replacement_hash, 17, 4) || '-'
        || substr(replacement_hash, 21, 12)
    )::uuid,
    replacement_version_number,
    content_json || jsonb_build_object(
        'contentVersion', 'push-evaluator-template-content-v2',
        'rendererConfiguration', jsonb_build_object(
            'configurationVersion',
                'push-evaluator-template-renderer-configuration-v1',
            'promptTemplate', btrim($prompt_template$
Выполни только проверку {{evaluatorCode}}.

Цель проверки:
{{objective}}

Когда проверка применима:
{{applicability}}

Считай нарушением:
{{violationCriteria}}

Считай соответствием:
{{compliantCriteria}}

Не применяй проверку к следующим случаям:
{{exclusions}}

Учитывай исключения:
{{exceptions}}

Обязательный контекст:
{{requiredContext}}

Решение при отсутствии обязательного контекста:
{{missingContextDecision}}

Не додумывай отсутствующие сведения. Для каждого нарушения
приводи точный фрагмент из заголовка или текста сообщения.
Верни только результат в формате, заданном платформой.

Примеры решений:
{{examples}}
$prompt_template$, E'\n'),
            'listItemTemplate', '— {{item}}',
            'emptyListText', '— Нет.',
            'exampleTemplate', btrim($example_template$
— {{kind}}
  Заголовок: "{{title}}"
  Описание: "{{description}}"{{context}}
  Ожидаемый результат: {{expectedOutcome}}
  Ожидаемые причины: {{reasonCodes}}{{evidence}}
$example_template$, E'\n'),
            'contextEntryTemplate',
                '  Контекст примера · {{key}}: "{{value}}"',
            'evidenceTemplate',
                '  Точное доказательство · {{field}}: "{{exactExcerpt}}"',
            'missingContextDecisions', jsonb_build_object(
                'noContextRequired',
                    'реши по заголовку и тексту; REVIEW запрещён',
                'notApplicable', 'COMPLIANT',
                'review', 'REVIEW',
                'reviewFactCheck', 'REVIEW',
                'deferred', 'REVIEW'
            )
        )
    )
FROM numbered;

INSERT INTO push_evaluator_template_versions (
    id,
    evaluator_code,
    version_number,
    base_version_id,
    content_version,
    content_json,
    compiled_prompt,
    content_digest,
    prompt_digest,
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    idempotency_key_hash,
    request_fingerprint,
    created_by,
    created_at
)
SELECT
    mapping.replacement_version_id,
    mapping.evaluator_code,
    mapping.replacement_version_number,
    mapping.base_version_id,
    'push-evaluator-template-content-v2',
    mapping.replacement_content_json,
    base.compiled_prompt,
    encode(
        digest(
            convert_to(mapping.replacement_content_json::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    base.prompt_digest,
    base.model_configuration_json,
    base.runtime_configuration_json,
    base.lint_issues_json,
    encode(
        digest(
            convert_to(
                'push-evaluator-template-renderer-v588:idempotency:'
                || mapping.replacement_version_id::text,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    encode(
        digest(
            convert_to(
                'push-evaluator-template-renderer-v588:request:'
                || mapping.evaluator_code || ':'
                || mapping.base_version_id::text || ':'
                || mapping.replacement_version_id::text,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    'push-evaluator-template-migration-v588',
    statement_timestamp()
FROM push_evaluator_template_renderer_v588 mapping
JOIN push_evaluator_template_versions base
  ON base.evaluator_code = mapping.evaluator_code
 AND base.id = mapping.base_version_id;

UPDATE push_evaluator_template_definitions definition
   SET current_version_id = COALESCE(
           (
               SELECT replacement_version_id
                 FROM push_evaluator_template_renderer_v588 mapping
                WHERE mapping.evaluator_code = definition.evaluator_code
                  AND mapping.base_version_id = definition.current_version_id
           ),
           definition.current_version_id
       ),
       production_version_id = COALESCE(
           (
               SELECT replacement_version_id
                 FROM push_evaluator_template_renderer_v588 mapping
                WHERE mapping.evaluator_code = definition.evaluator_code
                  AND mapping.base_version_id =
                      definition.production_version_id
           ),
           definition.production_version_id
       ),
       definition_revision = definition_revision + 1,
       updated_by = 'push-evaluator-template-migration-v588',
       updated_at = statement_timestamp()
 WHERE EXISTS (
           SELECT 1
             FROM push_evaluator_template_renderer_v588 mapping
            WHERE mapping.evaluator_code = definition.evaluator_code
              AND mapping.base_version_id IN (
                  definition.current_version_id,
                  definition.production_version_id
              )
       );

ALTER TABLE push_evaluator_template_versions
    ADD CONSTRAINT chk_push_evaluator_template_renderer_configuration
        CHECK (
            content_version <> 'push-evaluator-template-content-v2'
            OR (
                jsonb_typeof(
                    content_json -> 'rendererConfiguration'
                ) = 'object'
                AND content_json -> 'rendererConfiguration'
                    ->> 'configurationVersion'
                    = 'push-evaluator-template-renderer-configuration-v1'
            )
        );

DO $verify_push_evaluator_template_renderer_v588$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_evaluator_template_definitions definition
          JOIN push_evaluator_template_versions version
            ON version.id IN (
                definition.current_version_id,
                definition.production_version_id
            )
           AND version.evaluator_code = definition.evaluator_code
         WHERE version.content_version
               = 'push-evaluator-template-content-v1'
    ) OR EXISTS (
        SELECT 1
          FROM push_evaluator_template_renderer_v588 mapping
          LEFT JOIN push_evaluator_template_versions replacement
            ON replacement.id = mapping.replacement_version_id
           AND replacement.evaluator_code = mapping.evaluator_code
         WHERE replacement.id IS NULL
            OR replacement.base_version_id <> mapping.base_version_id
            OR replacement.content_version
               <> 'push-evaluator-template-content-v2'
            OR replacement.compiled_prompt IS DISTINCT FROM (
                SELECT base.compiled_prompt
                  FROM push_evaluator_template_versions base
                 WHERE base.id = mapping.base_version_id
                   AND base.evaluator_code = mapping.evaluator_code
            )
    ) THEN
        RAISE EXCEPTION
            'push evaluator template renderer configuration migration failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_push_evaluator_template_renderer_v588$;

COMMENT ON COLUMN push_evaluator_template_versions.content_json IS
    'Immutable business guidance plus exact visible renderer configuration; v1 rows are retained as historical compiled-prompt snapshots.';
