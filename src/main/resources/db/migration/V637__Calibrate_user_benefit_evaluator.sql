-- Forward-only calibration of TOV_USER_BENEFIT after inspecting real LLM exchanges.
-- Existing template versions and historical audit snapshots remain immutable.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_user_benefit_v637(payload JSONB NOT NULL) ON COMMIT DROP;
INSERT INTO push_user_benefit_v637(payload) VALUES (
$pcqg_user_benefit_v637$
{
  "evaluatorCode": "TOV_USER_BENEFIT",
  "versionId": "510b61b2-2dac-ef36-8cd5-c6a855126cd3",
  "content": {
    "contentVersion": "push-evaluator-template-content-v4",
    "objective": "Оценивает наличие в сообщении пользовательской ценности: товара, ассортимента, наличия, доставки, выбора, подарка, рекомендации, сценария или результата.",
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
      "Дополнительный справочный контекст не требуется."
    ],
    "missingContextOutcome": "NO_CONTEXT_REQUIRED",
    "examples": [
      {
        "kind": "GOOD",
        "title": "Золотистая корочка 🥐",
        "description": "Скидка 20% на круассаны и крону до 22:00",
        "context": {},
        "expectedOutcome": null,
        "expectedReasonCodes": [],
        "expectedEvidence": [],
        "expectedScore": 1,
        "expectedReason": "Описание содержит скидку с коэффициентом 1; максимум и итоговая оценка равны 1."
      },
      {
        "kind": "BAD",
        "title": "Мы обновили процессы",
        "description": "Команда завершила внутреннюю настройку.",
        "context": {},
        "expectedOutcome": null,
        "expectedReasonCodes": [],
        "expectedEvidence": [
          {
            "field": "description",
            "exactExcerpt": "внутреннюю настройку"
          }
        ],
        "expectedScore": 0,
        "expectedReason": "Сообщение содержит только внутреннюю настройку без пользовательской пользы; максимум и итоговая оценка равны 0."
      },
      {
        "kind": "BOUNDARY",
        "title": "К столу",
        "description": "Большая газировка к готовой еде",
        "context": {},
        "expectedOutcome": null,
        "expectedReasonCodes": [],
        "expectedEvidence": [
          {
            "field": "description",
            "exactExcerpt": "Большая газировка"
          },
          {
            "field": "description",
            "exactExcerpt": "к готовой еде"
          }
        ],
        "expectedScore": 0.75,
        "expectedReason": "Описание называет товар «Большая газировка» с коэффициентом 0,5 и сценарий «к готовой еде» с коэффициентом 0,75; максимум и итоговая оценка равны 0,75."
      }
    ],
    "rendererConfiguration": {
      "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
      "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\n{{allowedInputs}}\n{{applicability}}\n{{exclusions}}\n{{exceptions}}\n{{requiredContext}}\n{{anchors}}\n{{highScoreCriteria}} {{lowScoreCriteria}}\nПримеры калибруют шкалу структурно эквивалентных сообщений; не evidence:\n{{examples}}\nАЛГОРИТМ ДЛЯ ТЕКУЩЕГО СООБЩЕНИЯ:\n{{procedure}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nФормат: reason — полное предложение с каналами, коэффициентами и итоговым максимумом; пример {\"reason\":\"Описание содержит перечень товаров с коэффициентом 0,67; максимум и итоговая оценка равны 0,67.\",\"evidence\":[{\"field\":\"description\",\"quote\":\"молоко, хлеб и яйца\",\"occurrence\":1}],\"score\":0.67}; score последним; без иных полей.",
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
      "judgeRole": "Вы — независимый эксперт по метрике «Польза для пользователя». Оценивайте только эту характеристику.",
      "metricDefinition": "Оценивает наличие в сообщении пользовательской ценности: товара, ассортимента, наличия, доставки, выбора, подарка, рекомендации, сценария или результата.",
      "allowedInputs": [
        "title, description и только объявленные reference/context inputs"
      ],
      "procedure": [
        "Оцените оба поля и перечислите все явные каналы с цитатами. Точные базовые коэффициенты, не минимальные пороги: один товар, категория или подходящее количество — 0,5; перечень двух и более товаров/категорий — 0,67; наличие, доставка, выбор, рекомендация, сценарий или результат — 0,75; скидка или подарок — 1. Итоговый score=max(коэффициенты), не сумма и не среднее; не повышайте коэффициент до 1. «Наличие» требует маркера «есть», «в наличии», «в продаже», «в приложении» или «появилось»; название товара — 0,5. «к/для + ситуация или действие» — сценарий 0,75: «напиток к готовой еде» = товар 0,5 + сценарий 0,75, итог 0,75. Частично выраженный канал можно снизить только с объяснением.",
        "Если есть только внутреннее действие компании без пользовательской пользы, score=0.",
        "САМОПРОВЕРКА: товар не является наличием без маркера доступности; «к/для + ситуация или действие» — сценарий 0,75; итог — максимум. В reason укажите каналы, коэффициенты и расчёт; score<1 — точные цитаты всех каналов."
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
    "requiredReferenceTypes": [],
    "sourceTrace": {
      "traceVersion": "push-evaluator-source-trace-v1",
      "sourceClauseIds": [
        "REMARKS-008"
      ],
      "sourceDigests": [
        "717c2e6ccfc73e3b3d78a4ec0b60f0ceb1f9e27d1872bca60339f0ab50c26d9a"
      ],
      "scopeStatement": "Оценивает наличие в сообщении пользовательской ценности: товара, ассортимента, наличия, доставки, выбора, подарка, рекомендации, сценария или результата.",
      "contributionOwner": "TOV_USER_BENEFIT",
      "overlapExclusions": [
        "Другие критерии target catalog не входят в эту оценку."
      ]
    }
  },
  "compiledPrompt": "Вы — независимый эксперт по метрике «Польза для пользователя». Оценивайте только эту характеристику.\nTOV_USER_BENEFIT · Оценивает наличие в сообщении пользовательской ценности: товара, ассортимента, наличия, доставки, выбора, подарка, рекомендации, сценария или результата.\n•title, description и только объявленные reference/context inputs\n•Непустой title/description; обязательные inputs переданы.\n•Не оценивайте другие метрики, итоговый вердикт, вес или критичность.\n•Учитываются только exact опубликованные исключения.\n•Дополнительный справочный контекст не требуется.\n0=Не соответствует:Наблюдаемое отклонение от критерия максимально.\n1=Полностью соответствует:Критерий полностью соблюдён, включая отсутствие запрещённого признака.\n•1=соответствует. •0=нарушено.\nПримеры калибруют шкалу структурно эквивалентных сообщений; не evidence:\nGOOD|t=\"Золотистая корочка 🥐\"|d=\"Скидка 20% на круассаны и крону до 22:00\"|r=\"Описание содержит скидку с коэффициентом 1; максимум и итоговая оценка равны 1.\"|s=1\nBAD|t=\"Мы обновили процессы\"|d=\"Команда завершила внутреннюю настройку.\"|r=\"Сообщение содержит только внутреннюю настройку без пользовательской пользы; максимум и итоговая оценка равны 0.\"\n|e.description=\"внутреннюю настройку\"|s=0\nBOUNDARY|t=\"К столу\"|d=\"Большая газировка к готовой еде\"|r=\"Описание называет товар «Большая газировка» с коэффициентом 0,5 и сценарий «к готовой еде» с коэффициентом 0,75; максимум и итоговая оценка равны 0,75.\"\n|e.description=\"Большая газировка\"\n|e.description=\"к готовой еде\"|s=0.75\nАЛГОРИТМ ДЛЯ ТЕКУЩЕГО СООБЩЕНИЯ:\n•Оцените оба поля и перечислите все явные каналы с цитатами. Точные базовые коэффициенты, не минимальные пороги: один товар, категория или подходящее количество — 0,5; перечень двух и более товаров/категорий — 0,67; наличие, доставка, выбор, рекомендация, сценарий или результат — 0,75; скидка или подарок — 1. Итоговый score=max(коэффициенты), не сумма и не среднее; не повышайте коэффициент до 1. «Наличие» требует маркера «есть», «в наличии», «в продаже», «в приложении» или «появилось»; название товара — 0,5. «к/для + ситуация или действие» — сценарий 0,75: «напиток к готовой еде» = товар 0,5 + сценарий 0,75, итог 0,75. Частично выраженный канал можно снизить только с объяснением.\n•Если есть только внутреннее действие компании без пользовательской пользы, score=0.\n•САМОПРОВЕРКА: товар не является наличием без маркера доступности; «к/для + ситуация или действие» — сценарий 0,75; итог — максимум. В reason укажите каналы, коэффициенты и расчёт; score<1 — точные цитаты всех каналов.\nReason: Reason — по-русски: только русский язык; одно-два предложения до 400 знаков, не менее двух русских слов. Назовите единицы, коэффициенты и расчёт. Пишите «заголовок», «описание», «оценка», не title/description/score/field/quote/context/reference. score<1 — назовите отклонение; score=1 — отсутствие. Без повторов, JSON, примеров и служебных полей. Бренд — в evidence; в reason обобщайте.\nEvidence: Копируйте посимвольно: quote — подстрока только title/description; сохраняйте регистр, е/ё, пробелы и пунктуацию, не подменяйте кириллицу латиницей. Каждый новый quote имеет occurrence=1; >1 только для повторного вхождения той же цитаты; число score совпадает с reason. score=1 — evidence пуст или ответ невалиден; score<1 — evidence непуст. Справочник, context и примеры — не evidence.\nФормат: reason — полное предложение с каналами, коэффициентами и итоговым максимумом; пример {\"reason\":\"Описание содержит перечень товаров с коэффициентом 0,67; максимум и итоговая оценка равны 0,67.\",\"evidence\":[{\"field\":\"description\",\"quote\":\"молоко, хлеб и яйца\",\"occurrence\":1}],\"score\":0.67}; score последним; без иных полей.",
  "contentDigest": "c2b7a8c0ba902e891805b810fc3afdb5b926138d9af4d9d2bae3bed248242089",
  "promptDigest": "34214aa986ec84e413305a6713d85108efc136d120e70bdde2b31aff61580408",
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
  "versionIdempotencyKeyHash": "f47f465c0acd8a95195e3504e31ea0bc7acb73a19692e430cbdc89baa1406aa8",
  "versionRequestFingerprint": "03a44bd0e9e5ea7c34b14a34ae3fdc9c2e9afebc6463b0c8b5d16865f4aa551b"
}
$pcqg_user_benefit_v637$::jsonb
);

DO $guard_pcqg_user_benefit_v637$
BEGIN
  IF NOT EXISTS (
    SELECT 1
    FROM push_user_benefit_v637 seed
    JOIN push_evaluator_template_definitions definition
      ON definition.evaluator_code=seed.payload->>'evaluatorCode'
    JOIN push_evaluator_template_versions selected
      ON selected.id=definition.current_version_id
     AND selected.evaluator_code=definition.evaluator_code
    WHERE definition.lifecycle_state='ACTIVE'
      AND definition.current_version_id IS NOT DISTINCT FROM definition.production_version_id
  ) THEN
    RAISE EXCEPTION 'TOV_USER_BENEFIT must have one active current=production base version'
      USING ERRCODE='23514';
  END IF;
END
$guard_pcqg_user_benefit_v637$;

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
       'pcqg-v637-user-benefit-calibration',
       statement_timestamp()
FROM push_user_benefit_v637 seed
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
    updated_by='pcqg-v637-user-benefit-calibration',
    updated_at=statement_timestamp()
FROM push_user_benefit_v637 seed
JOIN push_evaluator_template_versions successor
  ON successor.id=(seed.payload->>'versionId')::uuid
 AND successor.evaluator_code=seed.payload->>'evaluatorCode'
WHERE definition.evaluator_code=seed.payload->>'evaluatorCode'
  AND definition.current_version_id IS NOT DISTINCT FROM definition.production_version_id
  AND definition.current_version_id IS DISTINCT FROM successor.id
  AND definition.current_version_id IS NOT DISTINCT FROM successor.base_version_id;

DO $verify_pcqg_user_benefit_v637$
BEGIN
  IF EXISTS (
    SELECT 1
    FROM push_user_benefit_v637 seed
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
       OR successor.content_json->'examples'->2->>'expectedScore'<>'0.75'
       OR successor.compiled_prompt NOT LIKE '%Точные базовые коэффициенты, не минимальные пороги%'
       OR successor.compiled_prompt NOT LIKE '%максимум и итоговая оценка равны 0,67%'
       OR successor.compiled_prompt NOT LIKE '%напиток к готовой еде%итог 0,75%'
       OR successor.compiled_prompt LIKE '%Минимумы:%'
       OR successor.compiled_prompt LIKE '%Есть ассортимент%score%1%'
  ) THEN
    RAISE EXCEPTION 'TOV_USER_BENEFIT calibrated successor failed integrity checks'
      USING ERRCODE='23514';
  END IF;
END
$verify_pcqg_user_benefit_v637$;
