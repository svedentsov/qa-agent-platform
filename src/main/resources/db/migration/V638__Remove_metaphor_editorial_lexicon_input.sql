-- Remove the unrelated editorial lexicon from TOV_METAPHOR_NATURALNESS.
-- Existing template versions and historical audit snapshots remain immutable.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_metaphor_naturalness_v638(payload JSONB NOT NULL) ON COMMIT DROP;
INSERT INTO push_metaphor_naturalness_v638(payload) VALUES (
$pcqg_metaphor_naturalness_v638$
{
  "evaluatorCode": "TOV_METAPHOR_NATURALNESS",
  "versionId": "d566afe9-3f4d-19bc-d0ea-765077e73fa6",
  "content": {
    "contentVersion": "push-evaluator-template-content-v4",
    "objective": "Оценивает естественность метафор и отсутствие невозможной агентности, комической двусмысленности или непонятного образа.",
    "applicability": [
      "Непустой title/description; обязательные inputs переданы."
    ],
    "violationCriteria": [],
    "compliantCriteria": [],
    "exclusions": [
      "Не оценивайте другие метрики, итоговый вердикт, вес или критичность."
    ],
    "exceptions": [
      "Учитываются только exact опубликованные исключения."
    ],
    "requiredContext": [
      "Дополнительный context не требуется."
    ],
    "requiredReferenceTypes": [],
    "missingContextOutcome": "NO_CONTEXT_REQUIRED",
    "examples": [
      {
        "kind": "GOOD",
        "title": "Кожа скажет спасибо",
        "description": "Ваш утренний ритуал ухода за лицом.",
        "context": {},
        "expectedOutcome": null,
        "expectedReasonCodes": [],
        "expectedEvidence": [],
        "expectedScore": 1,
        "expectedReason": "«Кожа скажет спасибо»: все релевантные единицы проверки «Естественность метафоры» соответствуют критерию; оценка 1."
      },
      {
        "kind": "BAD",
        "title": "Haribo на посту 🍬",
        "description": "Любимый мармелад уже в приложении.",
        "context": {},
        "expectedOutcome": null,
        "expectedReasonCodes": [],
        "expectedEvidence": [
          {
            "field": "title",
            "exactExcerpt": "на посту"
          }
        ],
        "expectedScore": 0,
        "expectedReason": "«на посту»: ни одна релевантная единица проверки «Естественность метафоры» не соответствует критерию; оценка 0."
      },
      {
        "kind": "BOUNDARY",
        "title": "Ужин стучится в дверь",
        "description": "Готовые блюда уже в приложении.",
        "context": {},
        "expectedOutcome": null,
        "expectedReasonCodes": [],
        "expectedEvidence": [
          {
            "field": "title",
            "exactExcerpt": "Ужин стучится в дверь"
          }
        ],
        "expectedScore": 0.63,
        "expectedReason": "«Ужин стучится в дверь»: часть релевантных единиц проверки «Естественность метафоры» соответствует критерию; расчётная оценка 0,63."
      }
    ],
    "rendererConfiguration": {
      "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
      "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\n{{allowedInputs}}\n{{applicability}}\n{{exclusions}}\n{{exceptions}}\n{{requiredContext}}\n{{anchors}}\n{{highScoreCriteria}} {{lowScoreCriteria}}\nПримеры калибруют шкалу структурно эквивалентных сообщений; не evidence:\n{{examples}}\nАЛГОРИТМ ДЛЯ ТЕКУЩЕГО СООБЩЕНИЯ:\n{{procedure}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nФормат: reason≥2 русских слов.\nJSON {\"reason\":строка,\"evidence\":массив,\"score\":число}; score последним; без иных полей.",
      "listItemTemplate": "•{{item}}",
      "emptyListText": "—",
      "exampleTemplate": "{{kind}}|t=\"{{title}}\"|d=\"{{description}}\"{{context}}|r=\"{{expectedReason}}\"{{evidence}}|s={{expectedScore}}",
      "contextEntryTemplate": "|c.{{key}}=\"{{value}}\"",
      "evidenceTemplate": "|e.{{field}}=\"{{exactExcerpt}}\"",
      "missingContextDecisions": {
        "noContextRequired": "Оценить по разрешённым входам.",
        "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
        "review": "Не подменять отсутствие данных оценкой.",
        "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
        "deferred": "Не вызывать модель до появления авторитетного правила."
      },
      "anchorTemplate": "{{value}}={{label}}:{{description}}"
    },
    "numericRubric": {
      "rubricVersion": "push-evaluator-numeric-rubric-v1",
      "judgeRole": "Вы — независимый эксперт по метрике «Естественность метафоры». Оценивайте только эту характеристику.",
      "metricDefinition": "Оценивает естественность метафор и отсутствие невозможной агентности, комической двусмысленности или непонятного образа.",
      "allowedInputs": [
        "title, description и только объявленные reference/context inputs"
      ],
      "procedure": [
        "Сначала докажите наличие переносного образа. Название товара, упаковка, форма продукта, обычный сценарий употребления и краткий рекламный эллипсис не являются метафорой. Если метафоры нет, немедленно верните оценку 1 и пустой массив доказательств. «Лепёшки снова в деле» и «на скорую пиццу» описывают товар и способ использования; «Брикеты на вафлях» описывает форму продукта — обе пары получают 1. Только для реального образа оцените естественность; ноль возможен при явно невозможной или унижающей агентности.",
        "Если переносных конструкций нет, неестественной метафоры нет: score=1.",
        "Score означает соблюдение, не уверенность. 0 допустим только при коэффициенте 0 у всех единиц; частичное соблюдение: 0<score<1.",
        "Верните произвольное десятичное число 0…1 до 4 знаков; не округляйте к фиксированной ступени.",
        "Рассчитайте текущее сообщение, не пример. При score=0 перечислите все единицы и обоснуйте нулевой коэффициент каждой."
      ],
      "highScoreCriteria": [
        "1=соответствует."
      ],
      "lowScoreCriteria": [
        "0=нарушено."
      ],
      "reasonPolicy": "Reason — по-русски: только русский язык; одно-два предложения до 400 знаков, не менее двух русских слов. Назовите единицы, коэффициенты и расчёт. Пишите «заголовок», «описание», «оценка», не title/description/score/field/quote/context/reference. score<1 — назовите отклонение; score=1 — отсутствие. Без повторов, JSON, примеров и служебных полей. Бренд — в evidence; в reason обобщайте.",
      "evidencePolicy": "Копируйте посимвольно: quote — подстрока только title/description; сохраняйте регистр, е/ё, пробелы и пунктуацию, не подменяйте кириллицу латиницей. Каждый новый quote имеет occurrence=1; >1 только для повторного вхождения той же цитаты; число score совпадает с reason. score=1 — evidence пуст или ответ невалиден; score<1 — evidence непуст. Справочник, context и примеры — не evidence."
    },
    "sourceTrace": {
      "traceVersion": "push-evaluator-source-trace-v1",
      "sourceClauseIds": [
        "PUSH-008",
        "PUSH-016",
        "REMARKS-004"
      ],
      "sourceDigests": [
        "717c2e6ccfc73e3b3d78a4ec0b60f0ceb1f9e27d1872bca60339f0ab50c26d9a",
        "82f3c6cf55eb96de4958e46fe5d55f125c24939f86cf3291135cc9f3cd45edab"
      ],
      "scopeStatement": "Оценивает естественность метафор и отсутствие невозможной агентности, комической двусмысленности или непонятного образа.",
      "contributionOwner": "TOV_METAPHOR_NATURALNESS",
      "overlapExclusions": [
        "Другие критерии target catalog не входят в эту оценку."
      ]
    }
  },
  "compiledPrompt": "Вы — независимый эксперт по метрике «Естественность метафоры». Оценивайте только эту характеристику.\nTOV_METAPHOR_NATURALNESS · Оценивает естественность метафор и отсутствие невозможной агентности, комической двусмысленности или непонятного образа.\n•title, description и только объявленные reference/context inputs\n•Непустой title/description; обязательные inputs переданы.\n•Не оценивайте другие метрики, итоговый вердикт, вес или критичность.\n•Учитываются только exact опубликованные исключения.\n•Дополнительный context не требуется.\n0=Не соответствует:Наблюдаемое отклонение от критерия максимально.\n1=Полностью соответствует:Критерий полностью соблюдён, включая отсутствие запрещённого признака.\n•1=соответствует. •0=нарушено.\nПримеры калибруют шкалу структурно эквивалентных сообщений; не evidence:\nGOOD|t=\"Кожа скажет спасибо\"|d=\"Ваш утренний ритуал ухода за лицом.\"|r=\"«Кожа скажет спасибо»: все релевантные единицы проверки «Естественность метафоры» соответствуют критерию; оценка 1.\"|s=1\nBAD|t=\"Haribo на посту 🍬\"|d=\"Любимый мармелад уже в приложении.\"|r=\"«на посту»: ни одна релевантная единица проверки «Естественность метафоры» не соответствует критерию; оценка 0.\"\n|e.title=\"на посту\"|s=0\nBOUNDARY|t=\"Ужин стучится в дверь\"|d=\"Готовые блюда уже в приложении.\"|r=\"«Ужин стучится в дверь»: часть релевантных единиц проверки «Естественность метафоры» соответствует критерию; расчётная оценка 0,63.\"\n|e.title=\"Ужин стучится в дверь\"|s=0.63\nАЛГОРИТМ ДЛЯ ТЕКУЩЕГО СООБЩЕНИЯ:\n•Сначала докажите наличие переносного образа. Название товара, упаковка, форма продукта, обычный сценарий употребления и краткий рекламный эллипсис не являются метафорой. Если метафоры нет, немедленно верните оценку 1 и пустой массив доказательств. «Лепёшки снова в деле» и «на скорую пиццу» описывают товар и способ использования; «Брикеты на вафлях» описывает форму продукта — обе пары получают 1. Только для реального образа оцените естественность; ноль возможен при явно невозможной или унижающей агентности.\n•Если переносных конструкций нет, неестественной метафоры нет: score=1.\n•Score означает соблюдение, не уверенность. 0 допустим только при коэффициенте 0 у всех единиц; частичное соблюдение: 0<score<1.\n•Верните произвольное десятичное число 0…1 до 4 знаков; не округляйте к фиксированной ступени.\n•Рассчитайте текущее сообщение, не пример. При score=0 перечислите все единицы и обоснуйте нулевой коэффициент каждой.\nReason: Reason — по-русски: только русский язык; одно-два предложения до 400 знаков, не менее двух русских слов. Назовите единицы, коэффициенты и расчёт. Пишите «заголовок», «описание», «оценка», не title/description/score/field/quote/context/reference. score<1 — назовите отклонение; score=1 — отсутствие. Без повторов, JSON, примеров и служебных полей. Бренд — в evidence; в reason обобщайте.\nEvidence: Копируйте посимвольно: quote — подстрока только title/description; сохраняйте регистр, е/ё, пробелы и пунктуацию, не подменяйте кириллицу латиницей. Каждый новый quote имеет occurrence=1; >1 только для повторного вхождения той же цитаты; число score совпадает с reason. score=1 — evidence пуст или ответ невалиден; score<1 — evidence непуст. Справочник, context и примеры — не evidence.\nФормат: reason≥2 русских слов.\nJSON {\"reason\":строка,\"evidence\":массив,\"score\":число}; score последним; без иных полей.",
  "contentDigest": "5a5c22ffae25377e17fcdc523bcf5885c71388a0713b2ef6430a179ab6371c4e",
  "promptDigest": "8bc0cb347fa61a7dd6f234b8af9af8fc4e968dfd3ef3a5459721c8927c63658a",
  "modelConfiguration": {
    "temperature": 0,
    "maxOutputTokens": 8192
  },
  "runtimeConfiguration": {
    "configurationVersion": "push-configurable-evaluator-runtime-v2",
    "mechanism": "LLM",
    "inputs": [
      {
        "name": "title",
        "source": "TITLE",
        "required": true
      },
      {
        "name": "description",
        "source": "DESCRIPTION",
        "required": true
      },
      {
        "name": "locale",
        "source": "LOCALE",
        "required": true
      },
      {
        "name": "campaign_type",
        "source": "CAMPAIGN_TYPE",
        "required": false
      }
    ],
    "output": {
      "schemaVersion": "configurable-evaluator-score-v2",
      "allowedOutcomes": [],
      "evidenceRequired": true,
      "scoreScale": {
        "scaleVersion": "push-evaluator-score-scale-v2",
        "direction": "HIGHER_IS_BETTER",
        "mode": "CONTINUOUS",
        "allowedValues": [],
        "anchors": [
          {
            "value": 0,
            "label": "Не соответствует",
            "description": "Наблюдаемое отклонение от критерия максимально."
          },
          {
            "value": 1,
            "label": "Полностью соответствует",
            "description": "Критерий полностью соблюдён, включая отсутствие запрещённого признака."
          }
        ]
      }
    },
    "failureAction": "MARK_FAILED"
  },
  "lintIssues": [],
  "versionIdempotencyKeyHash": "40a1c831d64f137cca92c5198708efb997968398f72c37e5c3894a332a3b7d71",
  "versionRequestFingerprint": "3328264782c5545435de91023a897f5dfdd62ce3712be095cb2f3fc9d68e565c"
}
$pcqg_metaphor_naturalness_v638$::jsonb
);

DO $guard_pcqg_metaphor_naturalness_v638$
BEGIN
  IF NOT EXISTS (
    SELECT 1
    FROM push_metaphor_naturalness_v638 seed
    JOIN push_evaluator_template_definitions definition
      ON definition.evaluator_code=seed.payload->>'evaluatorCode'
    JOIN push_evaluator_template_versions selected
      ON selected.id=definition.current_version_id
     AND selected.evaluator_code=definition.evaluator_code
    WHERE definition.lifecycle_state='ACTIVE'
      AND definition.current_version_id IS NOT DISTINCT FROM definition.production_version_id
  ) THEN
    RAISE EXCEPTION 'TOV_METAPHOR_NATURALNESS must have one active current=production base version'
      USING ERRCODE='23514';
  END IF;
END
$guard_pcqg_metaphor_naturalness_v638$;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT (seed.payload->>'versionId')::uuid,
       seed.payload->>'evaluatorCode',
       next_version.version_number,
       base.id,
       seed.payload->'content'->>'contentVersion',
       seed.payload->'content',
       seed.payload->>'compiledPrompt',
       seed.payload->>'contentDigest',
       seed.payload->>'promptDigest',
       seed.payload->'modelConfiguration',
       seed.payload->'runtimeConfiguration',
       seed.payload->'lintIssues',
       seed.payload->>'versionIdempotencyKeyHash',
       seed.payload->>'versionRequestFingerprint',
       'pcqg-v638-metaphor-reference-isolation',
       statement_timestamp()
FROM push_metaphor_naturalness_v638 seed
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code=seed.payload->>'evaluatorCode'
 AND definition.current_version_id IS NOT DISTINCT FROM definition.production_version_id
JOIN push_evaluator_template_versions base
  ON base.id=definition.current_version_id
 AND base.evaluator_code=definition.evaluator_code
CROSS JOIN LATERAL (
  SELECT COALESCE(MAX(version.version_number),0)+1 AS version_number
  FROM push_evaluator_template_versions version
  WHERE version.evaluator_code=definition.evaluator_code
) next_version
WHERE definition.current_version_id IS DISTINCT FROM (seed.payload->>'versionId')::uuid
  AND NOT EXISTS (
    SELECT 1
    FROM push_evaluator_template_versions existing
    WHERE existing.id=(seed.payload->>'versionId')::uuid
  );

UPDATE push_evaluator_template_definitions definition
SET current_version_id=(seed.payload->>'versionId')::uuid,
    production_version_id=(seed.payload->>'versionId')::uuid,
    definition_revision=definition.definition_revision+1,
    updated_by='pcqg-v638-metaphor-reference-isolation',
    updated_at=statement_timestamp()
FROM push_metaphor_naturalness_v638 seed
JOIN push_evaluator_template_versions successor
  ON successor.id=(seed.payload->>'versionId')::uuid
 AND successor.evaluator_code=seed.payload->>'evaluatorCode'
WHERE definition.evaluator_code=seed.payload->>'evaluatorCode'
  AND definition.current_version_id IS NOT DISTINCT FROM definition.production_version_id
  AND definition.current_version_id IS DISTINCT FROM successor.id
  AND definition.current_version_id IS NOT DISTINCT FROM successor.base_version_id;

DO $verify_pcqg_metaphor_naturalness_v638$
BEGIN
  IF EXISTS (
    SELECT 1
    FROM push_metaphor_naturalness_v638 seed
    LEFT JOIN push_evaluator_template_versions successor
      ON successor.id=(seed.payload->>'versionId')::uuid
     AND successor.evaluator_code=seed.payload->>'evaluatorCode'
    LEFT JOIN push_evaluator_template_versions base
      ON base.id=successor.base_version_id
     AND base.evaluator_code=successor.evaluator_code
    LEFT JOIN push_evaluator_template_definitions definition
      ON definition.evaluator_code=seed.payload->>'evaluatorCode'
    WHERE successor.id IS NULL
       OR base.id IS NULL
       OR definition.current_version_id IS DISTINCT FROM successor.id
       OR definition.production_version_id IS DISTINCT FROM successor.id
       OR successor.content_digest<>seed.payload->>'contentDigest'
       OR successor.prompt_digest<>seed.payload->>'promptDigest'
       OR successor.content_json->'requiredReferenceTypes'<>'[]'::jsonb
       OR successor.content_json->>'missingContextOutcome'<>'NO_CONTEXT_REQUIRED'
       OR EXISTS (
            SELECT 1
            FROM jsonb_array_elements(successor.runtime_configuration_json->'inputs') input
            WHERE input->>'source'='PROJECT_REFERENCE'
       )
  ) THEN
    RAISE EXCEPTION 'TOV_METAPHOR_NATURALNESS reference-isolated successor failed integrity checks'
      USING ERRCODE='23514';
  END IF;
END
$verify_pcqg_metaphor_naturalness_v638$;
