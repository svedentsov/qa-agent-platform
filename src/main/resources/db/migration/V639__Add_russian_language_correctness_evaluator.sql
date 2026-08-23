-- Add a dedicated Russian-language correctness evaluator.
-- Existing template versions and historical audit snapshots remain immutable.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_russian_language_v639(payload JSONB NOT NULL) ON COMMIT DROP;
INSERT INTO push_russian_language_v639(payload) VALUES (
$pcqg_russian_language_v639$
{
  "evaluatorCode": "TOV_RUSSIAN_LANGUAGE_CORRECTNESS",
  "familyCode": "STYLE",
  "label": "Корректность русского языка",
  "description": "Проверяет орфографию, грамматику, управление, сочетаемость и естественность русского текста.",
  "versionId": "78a50074-bdd8-bffe-2310-3c4a9a73c2e0",
  "content": {
    "contentVersion": "push-evaluator-template-content-v4",
    "objective": "Проверяет орфографию, грамматику, управление, сочетаемость и естественность русского текста.",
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
        "title": "Новинки азиатской кухни",
        "description": "Привезём готовые блюда",
        "context": {},
        "expectedOutcome": null,
        "expectedReasonCodes": [],
        "expectedEvidence": [],
        "expectedScore": 1,
        "expectedReason": "В заголовке и описании нет орфографических, грамматических, лексических или синтаксических ошибок; O=G=L=S=1, оценка 1."
      },
      {
        "kind": "BAD",
        "title": "Мы привезёт новинки",
        "description": "Из азиатский кухня готовая блюда",
        "context": {},
        "expectedOutcome": null,
        "expectedReasonCodes": [],
        "expectedEvidence": [
          {
            "field": "title",
            "exactExcerpt": "Мы привезёт новинки"
          },
          {
            "field": "description",
            "exactExcerpt": "Из азиатский кухня готовая блюда"
          }
        ],
        "expectedScore": 0,
        "expectedReason": "В заголовке нарушено согласование сказуемого, а в описании — падежное согласование и порядок слов; O=G=L=S=0, оценка 0."
      },
      {
        "kind": "BOUNDARY",
        "title": "Восточная быстрая еда",
        "description": "Привезём новое в азиатской готовой кухне",
        "context": {},
        "expectedOutcome": null,
        "expectedReasonCodes": [],
        "expectedEvidence": [
          {
            "field": "title",
            "exactExcerpt": "Восточная быстрая еда"
          },
          {
            "field": "description",
            "exactExcerpt": "Привезём новое в азиатской готовой кухне"
          }
        ],
        "expectedScore": 0.5,
        "expectedReason": "Орфография и законченность синтаксиса соблюдены: O=1 и S=1; предложно-падежное управление и лексическая сочетаемость нарушены: G=0 и L=0; среднее равно 0,5."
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
      "judgeRole": "Вы — независимый эксперт по метрике «Корректность русского языка». Оценивайте только эту характеристику.",
      "metricDefinition": "Проверяет орфографию, грамматику, управление, сочетаемость и естественность русского текста.",
      "allowedInputs": [
        "title, description и только объявленные reference/context inputs"
      ],
      "procedure": [
        "Оцените русский текст по четырём характеристикам: O — явные орфографические ошибки и опечатки; G — согласование, падеж, предлог и управление; L — лексическая сочетаемость и выбор слова; S — законченность синтаксиса и порядок слов. Итог=(O+G+L+S)/4. Бренд, товар, игровое написание, рекламный эллипсис и назывная фраза без ошибки получают 1. Не повторяйте проверки пунктуации, длины, сложности, тона, метафор и пар число+существительное. Для коэффициента ниже 1 назовите правило и дословно процитируйте ошибку; не исправляйте evidence.",
        "Метрика всегда оценивает четыре объявленные характеристики всего русского текста; случай без единиц невозможен. Если конкретных языковых ошибок нет, O=G=L=S=1 и score=1.",
        "Score означает соблюдение, не уверенность. 0 допустим только при коэффициенте 0 у всех единиц; частичное соблюдение: 0<score<1.",
        "Верните произвольное десятичное число 0…1 до 4 знаков; не округляйте к фиксированной ступени.",
        "Рассчитайте текущее сообщение, не пример. При score=0 перечислите все единицы и обоснуйте нулевой коэффициент каждой.",
        "САМОПРОВЕРКА: для пары «Восточная быстрая еда» + «Привезём новое в азиатской готовой кухне» O=1 и S=1, но G=0 из-за неестественного предложно-падежного управления, L=0 из-за сочетаний «восточная быстрая еда» и «новое в … кухне»; итог=(1+0+0+1)/4=0,5. В evidence дословно приведите оба исходных фрагмента. Корректная пара «Новинки азиатской кухни» + «Привезём готовые блюда» получает 1 и evidence=[]."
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
        "PUSH-008"
      ],
      "sourceDigests": [
        "82f3c6cf55eb96de4958e46fe5d55f125c24939f86cf3291135cc9f3cd45edab"
      ],
      "scopeStatement": "Проверяет орфографию, грамматику, управление, сочетаемость и естественность русского текста.",
      "contributionOwner": "TOV_RUSSIAN_LANGUAGE_CORRECTNESS",
      "overlapExclusions": [
        "Другие критерии target catalog не входят в эту оценку."
      ]
    }
  },
  "compiledPrompt": "Вы — независимый эксперт по метрике «Корректность русского языка». Оценивайте только эту характеристику.\nTOV_RUSSIAN_LANGUAGE_CORRECTNESS · Проверяет орфографию, грамматику, управление, сочетаемость и естественность русского текста.\n•title, description и только объявленные reference/context inputs\n•Непустой title/description; обязательные inputs переданы.\n•Не оценивайте другие метрики, итоговый вердикт, вес или критичность.\n•Учитываются только exact опубликованные исключения.\n•Дополнительный context не требуется.\n0=Не соответствует:Наблюдаемое отклонение от критерия максимально.\n1=Полностью соответствует:Критерий полностью соблюдён, включая отсутствие запрещённого признака.\n•1=соответствует. •0=нарушено.\nПримеры калибруют шкалу структурно эквивалентных сообщений; не evidence:\nGOOD|t=\"Новинки азиатской кухни\"|d=\"Привезём готовые блюда\"|r=\"В заголовке и описании нет орфографических, грамматических, лексических или синтаксических ошибок; O=G=L=S=1, оценка 1.\"|s=1\nBAD|t=\"Мы привезёт новинки\"|d=\"Из азиатский кухня готовая блюда\"|r=\"В заголовке нарушено согласование сказуемого, а в описании — падежное согласование и порядок слов; O=G=L=S=0, оценка 0.\"\n|e.title=\"Мы привезёт новинки\"\n|e.description=\"Из азиатский кухня готовая блюда\"|s=0\nBOUNDARY|t=\"Восточная быстрая еда\"|d=\"Привезём новое в азиатской готовой кухне\"|r=\"Орфография и законченность синтаксиса соблюдены: O=1 и S=1; предложно-падежное управление и лексическая сочетаемость нарушены: G=0 и L=0; среднее равно 0,5.\"\n|e.title=\"Восточная быстрая еда\"\n|e.description=\"Привезём новое в азиатской готовой кухне\"|s=0.5\nАЛГОРИТМ ДЛЯ ТЕКУЩЕГО СООБЩЕНИЯ:\n•Оцените русский текст по четырём характеристикам: O — явные орфографические ошибки и опечатки; G — согласование, падеж, предлог и управление; L — лексическая сочетаемость и выбор слова; S — законченность синтаксиса и порядок слов. Итог=(O+G+L+S)/4. Бренд, товар, игровое написание, рекламный эллипсис и назывная фраза без ошибки получают 1. Не повторяйте проверки пунктуации, длины, сложности, тона, метафор и пар число+существительное. Для коэффициента ниже 1 назовите правило и дословно процитируйте ошибку; не исправляйте evidence.\n•Метрика всегда оценивает четыре объявленные характеристики всего русского текста; случай без единиц невозможен. Если конкретных языковых ошибок нет, O=G=L=S=1 и score=1.\n•Score означает соблюдение, не уверенность. 0 допустим только при коэффициенте 0 у всех единиц; частичное соблюдение: 0<score<1.\n•Верните произвольное десятичное число 0…1 до 4 знаков; не округляйте к фиксированной ступени.\n•Рассчитайте текущее сообщение, не пример. При score=0 перечислите все единицы и обоснуйте нулевой коэффициент каждой.\n•САМОПРОВЕРКА: для пары «Восточная быстрая еда» + «Привезём новое в азиатской готовой кухне» O=1 и S=1, но G=0 из-за неестественного предложно-падежного управления, L=0 из-за сочетаний «восточная быстрая еда» и «новое в … кухне»; итог=(1+0+0+1)/4=0,5. В evidence дословно приведите оба исходных фрагмента. Корректная пара «Новинки азиатской кухни» + «Привезём готовые блюда» получает 1 и evidence=[].\nReason: Reason — по-русски: только русский язык; одно-два предложения до 400 знаков, не менее двух русских слов. Назовите единицы, коэффициенты и расчёт. Пишите «заголовок», «описание», «оценка», не title/description/score/field/quote/context/reference. score<1 — назовите отклонение; score=1 — отсутствие. Без повторов, JSON, примеров и служебных полей. Бренд — в evidence; в reason обобщайте.\nEvidence: Копируйте посимвольно: quote — подстрока только title/description; сохраняйте регистр, е/ё, пробелы и пунктуацию, не подменяйте кириллицу латиницей. Каждый новый quote имеет occurrence=1; >1 только для повторного вхождения той же цитаты; число score совпадает с reason. score=1 — evidence пуст или ответ невалиден; score<1 — evidence непуст. Справочник, context и примеры — не evidence.\nФормат: reason≥2 русских слов.\nJSON {\"reason\":строка,\"evidence\":массив,\"score\":число}; score последним; без иных полей.",
  "contentDigest": "e8bd7c1a80e44bf0e18158d9ad18861107826ab21e26e9cf255c3abbeb3bdb95",
  "promptDigest": "8e9b52b01cb88ccf935fd1aead19efeeee59354d6b6fde3b7e7ec084d230b2a7",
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
  "definitionIdempotencyKeyHash": "b6cb44bbad1f7d4795e8fec0efb47519f712e65a95ed56ab443f7173dddb7ffd",
  "definitionRequestFingerprint": "11b593fffd914bd11a1412c6a625ce9588f707e00fd5be3e21b768b760534192",
  "versionIdempotencyKeyHash": "9e26a3cc0ca7192bc9496c1f64bfda9ae2a784027cf3fc8e4d16b58d382dfbaf",
  "versionRequestFingerprint": "f28733abfdfa4281deef92d645713c0814556dc1f6ce8a0fb8d68121229d846c"
}
$pcqg_russian_language_v639$::jsonb
);

DO $guard_pcqg_russian_language_v639$
BEGIN
  IF EXISTS (
    SELECT 1
    FROM push_russian_language_v639 seed
    JOIN push_evaluator_template_definitions definition
      ON definition.evaluator_code=seed.payload->>'evaluatorCode'
  ) OR EXISTS (
    SELECT 1
    FROM push_russian_language_v639 seed
    JOIN push_evaluator_template_versions version
      ON version.id=(seed.payload->>'versionId')::uuid
  ) THEN
    RAISE EXCEPTION 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS already exists before V639'
      USING ERRCODE='23514';
  END IF;
END
$guard_pcqg_russian_language_v639$;

INSERT INTO push_evaluator_template_definitions (
    evaluator_code, family_code, label, description, lifecycle_state,
    definition_revision, current_version_id, production_version_id,
    idempotency_key_hash, request_fingerprint,
    created_by, created_at, updated_by, updated_at
)
SELECT seed.payload->>'evaluatorCode',
       seed.payload->>'familyCode',
       seed.payload->>'label',
       seed.payload->>'description',
       'ACTIVE', 1, NULL, NULL,
       seed.payload->>'definitionIdempotencyKeyHash',
       seed.payload->>'definitionRequestFingerprint',
       'pcqg-v639-russian-language-correctness', statement_timestamp(),
       'pcqg-v639-russian-language-correctness', statement_timestamp()
FROM push_russian_language_v639 seed;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT (seed.payload->>'versionId')::uuid,
       seed.payload->>'evaluatorCode',
       1, NULL,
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
       'pcqg-v639-russian-language-correctness', statement_timestamp()
FROM push_russian_language_v639 seed;

UPDATE push_evaluator_template_definitions definition
SET current_version_id=(seed.payload->>'versionId')::uuid,
    production_version_id=(seed.payload->>'versionId')::uuid,
    definition_revision=2,
    updated_by='pcqg-v639-russian-language-correctness',
    updated_at=statement_timestamp()
FROM push_russian_language_v639 seed
WHERE definition.evaluator_code=seed.payload->>'evaluatorCode'
  AND definition.current_version_id IS NULL
  AND definition.production_version_id IS NULL;

DO $verify_pcqg_russian_language_v639$
BEGIN
  IF NOT EXISTS (
    SELECT 1
    FROM push_russian_language_v639 seed
    JOIN push_evaluator_template_definitions definition
      ON definition.evaluator_code=seed.payload->>'evaluatorCode'
    JOIN push_evaluator_template_versions version
      ON version.id=(seed.payload->>'versionId')::uuid
     AND version.evaluator_code=definition.evaluator_code
    WHERE definition.lifecycle_state='ACTIVE'
      AND definition.family_code='STYLE'
      AND definition.label=seed.payload->>'label'
      AND definition.description=seed.payload->>'description'
      AND definition.current_version_id=version.id
      AND definition.production_version_id=version.id
      AND version.version_number=1
      AND version.base_version_id IS NULL
      AND version.content_digest=seed.payload->>'contentDigest'
      AND version.prompt_digest=seed.payload->>'promptDigest'
      AND version.content_json->'requiredReferenceTypes'='[]'::jsonb
      AND version.content_json->>'missingContextOutcome'='NO_CONTEXT_REQUIRED'
      AND version.content_json->'sourceTrace'->'sourceClauseIds' @> '["PUSH-008"]'::jsonb
      AND version.content_json->'examples'->2->>'expectedScore'='0.5'
      AND jsonb_array_length(version.content_json->'examples'->2->'expectedEvidence')=2
      AND version.runtime_configuration_json->>'mechanism'='LLM'
      AND NOT EXISTS (
        SELECT 1
        FROM jsonb_array_elements(version.runtime_configuration_json->'inputs') input
        WHERE input->>'source'='PROJECT_REFERENCE'
      )
      AND char_length(version.compiled_prompt)<=4000
      AND octet_length(version.compiled_prompt)<=16384
      AND version.compiled_prompt LIKE '%Итог=(O+G+L+S)/4%'
      AND version.compiled_prompt LIKE '%Восточная быстрая еда%'
      AND version.compiled_prompt LIKE '%Привезём новое в азиатской готовой кухне%'
      AND version.compiled_prompt LIKE '%итог=(1+0+0+1)/4=0,5%'
  ) THEN
    RAISE EXCEPTION 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS seed failed integrity checks'
      USING ERRCODE='23514';
  END IF;
END
$verify_pcqg_russian_language_v639$;
