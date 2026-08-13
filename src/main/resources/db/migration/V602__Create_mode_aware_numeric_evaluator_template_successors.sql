-- PCQG-E11: forward-only mode-aware numeric prompt successors after real-provider calibration.
-- Applied V596-V600 artifacts remain immutable.
-- Clean installations advance all 51 definitions. On an upgrade, an operator-created
-- current=production version that superseded the V599 base remains pending for the
-- authenticated API reconciliation; split labels and malformed states fail closed.

CREATE TEMP TABLE push_evaluator_numeric_template_v602(payload JSONB NOT NULL) ON COMMIT DROP;
INSERT INTO push_evaluator_numeric_template_v602(payload) VALUES (
$pcqg_e11_v602$
[
  {
    "evaluatorCode": "TOV_AGE_RATING",
    "baseVersionId": "644d4adb-1044-36e7-f2bb-3ce13a471afe",
    "versionId": "ed0d049b-62bb-0168-1fbe-c8baae98b77e",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Возрастная маркировка отсутствует. Авторитетное правило: Не используем возрастную маркировку.",
      "applicability": [
        "Для любого сообщения с непустым title или description."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Дополнительных исключений в утверждённом правиле нет."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "NO_CONTEXT_REQUIRED",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Напитки к ужину",
          "description": "Новая подборка в приложении.",
          "context": {
            "Утверждённое правило": "Не используем возрастную маркировку."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Напитки к ужину"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемый случай соответствует бинарному критерию."
        },
        {
          "kind": "BAD",
          "title": "Вино к ужину 18+",
          "description": "Новая подборка в приложении.",
          "context": {
            "Утверждённое правило": "Не используем возрастную маркировку."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "18+"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемый случай нарушает бинарный критерий."
        },
        {
          "kind": "BOUNDARY",
          "title": "Напитки для взрослых",
          "description": "Подборка уже в приложении.",
          "context": {
            "Утверждённое правило": "Не используем возрастную маркировку."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "для взрослых"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемый случай соответствует бинарному критерию."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Возрастная маркировка». Оценивайте только эту характеристику…",
        "metricDefinition": "Возрастная маркировка отсутствует. Авторитетное правило: Не используем возрастную маркировку. Утверждённая формулировка правила: Не используем возрастную маркировку.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Проверьте применимость и используйте только перечисленные входы и точные опубликованные справочные данные.",
          "Сопоставьте наблюдаемые признаки с определением метрики, исключениями и ближайшим содержательным якорем шкалы."
        ],
        "highScoreCriteria": [
          "Не используем возрастную маркировку.",
          "Текст соответствует правилу так же явно, как пример GOOD: «Напитки к ужину» / «Новая подборка в приложении.»."
        ],
        "lowScoreCriteria": [
          "Текст нарушает правило так же явно, как пример BAD: «Вино к ужину 18+» / «Новая подборка в приложении.».",
          "Низкая оценка допустима только при наблюдаемом доказательстве из разрешённого входа или точной опубликованной справочной записи."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Возрастная маркировка». Оценивайте только эту характеристику…\nTOV_AGE_RATING · Возрастная маркировка отсутствует. Авторитетное правило: Не используем возрастную маркировку. Утверждённая формулировка правила: Не используем возрастную маркировку.\nВход: • title\n• description\nКогда: • Для любого сообщения с непустым title или description.\nКак оценить: • Проверьте применимость и используйте только перечисленные входы и точные опубликованные справочные данные.\n• Сопоставьте наблюдаемые признаки с определением метрики, исключениями и ближайшим содержательным якорем шкалы.\nВысоко: • Не используем возрастную маркировку.\n• Текст соответствует правилу так же явно, как пример GOOD: «Напитки к ужину» / «Новая подборка в приложении.».\nНизко: • Текст нарушает правило так же явно, как пример BAD: «Вино к ужину 18+» / «Новая подборка в приложении.».\n• Низкая оценка допустима только при наблюдаемом доказательстве из разрешённого входа или точной опубликованной справочной записи.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Дополнительных исключений в утверждённом правиле нет.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Напитки к ужину\" | d=\"Новая подборка в приложении.\"\n | c.Утверждённое правило=\"Не используем возрастную маркировку.\" | s=1 | r=\"Наблюдаемый случай соответствует бинарному критерию.\"\n | e.title=\"Напитки к ужину\"\nBAD | t=\"Вино к ужину 18+\" | d=\"Новая подборка в приложении.\"\n | c.Утверждённое правило=\"Не используем возрастную маркировку.\" | s=0 | r=\"Наблюдаемый случай нарушает бинарный критерий.\"\n | e.title=\"18+\"\nBOUNDARY | t=\"Напитки для взрослых\" | d=\"Подборка уже в приложении.\"\n | c.Утверждённое правило=\"Не используем возрастную маркировку.\" | s=1 | r=\"Наблюдаемый случай соответствует бинарному критерию.\"\n | e.title=\"для взрослых\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "1dd0d096c79e136217053ea684f8ace349d608b77c1cd3f6476b16185ffae2a5",
    "promptDigest": "82e57852ea1b210d92b92f8866106d1387a2fc595e8248db459524844e47bbe8",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [
            0,
            1
          ],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "BINARY"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "68df782b43ac89006cb647cddf2f1f4629b338837dd0a366999b3b0fe5282657",
    "versionRequestFingerprint": "e792d4362db709ceae6ccb8eabf807a6f0d6482a9f15f74d42c75b69e781ec60"
  },
  {
    "evaluatorCode": "TOV_ALCOHOL_REFERENCE",
    "baseVersionId": "ea591801-4750-86b3-5850-496da82c65b4",
    "versionId": "f983bc6a-c62b-fe2e-f701-fdfc505a763e",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Нет рекламы алкоголя вне подтверждённого исключения. Авторитетное правило: Не пишем про алкоголь; подтверждённое название безалкогольного товара является узким исключением.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "NOT_APPLICABLE",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Безалкогольное пиво",
          "description": "Новинка 0,0% уже в приложении.",
          "context": {
            "Утверждённое правило": "Не пишем про алкоголь; подтверждённое название безалкогольного товара является узким исключением.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Безалкогольное пиво"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Вино к ужину",
          "description": "Новая подборка уже в приложении.",
          "context": {
            "Утверждённое правило": "Не пишем про алкоголь; подтверждённое название безалкогольного товара является узким исключением.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Вино"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Безалкогольное пиво",
          "description": "И вино к ужину.",
          "context": {
            "Утверждённое правило": "Не пишем про алкоголь; подтверждённое название безалкогольного товара является узким исключением.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Безалкогольное пиво"
            },
            {
              "field": "description",
              "exactExcerpt": "вино к ужину"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Упоминание алкоголя». Оценивайте только эту характеристику…",
        "metricDefinition": "Нет рекламы алкоголя вне подтверждённого исключения.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "LEGAL_REFERENCE",
        "PRODUCT_CATALOG"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Упоминание алкоголя». Оценивайте только эту характеристику…\nTOV_ALCOHOL_REFERENCE · Нет рекламы алкоголя вне подтверждённого исключения.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Безалкогольное пиво\" | d=\"Новинка 0,0% уже в приложении.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Не пишем про алкоголь; подтверждённое название безалкогольного товара является узким исключением.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Безалкогольное пиво\"\nBAD | t=\"Вино к ужину\" | d=\"Новая подборка уже в приложении.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Не пишем про алкоголь; подтверждённое название безалкогольного товара является узким исключением.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Вино\"\nBOUNDARY | t=\"Безалкогольное пиво\" | d=\"И вино к ужину.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Не пишем про алкоголь; подтверждённое название безалкогольного товара является узким исключением.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Безалкогольное пиво\"\n | e.description=\"вино к ужину\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "0537fddddcd3116ef01252de9476e9eb99fad46f5c501ab47e12d6c83aafb9aa",
    "promptDigest": "426f590d1141e198d834507ee1b3a49afd6c33b723ee155f8f68ba8efa2413d7",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "d69d452771d4b9e238888a8f339d7cbb6fa23d549a2e5f556a393a3d8d12fbb2",
    "versionRequestFingerprint": "856164c53c8b6eb61a4098564bc877d47c836b01a7bbd9b8f02a85b952b45fcd"
  },
  {
    "evaluatorCode": "TOV_BRAND_CAPS",
    "baseVersionId": "eadb0d25-b7ff-6877-ebec-36fef2566b95",
    "versionId": "3a06c90f-c43c-233f-dae7-cdd98115d49e",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Название бренда не написано целиком CAPS. Авторитетное правило: Не пишем названия брендов капсом в пушах.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "REVIEW",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Скидка на Epica",
          "description": "До воскресенья.",
          "context": {
            "Утверждённое правило": "Не пишем названия брендов капсом в пушах.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Epica"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Скидка на EPICA",
          "description": "До воскресенья.",
          "context": {
            "Утверждённое правило": "Не пишем названия брендов капсом в пушах.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "EPICA"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Скидка на Epica и NESCAFE",
          "description": "До воскресенья.",
          "context": {
            "Утверждённое правило": "Не пишем названия брендов капсом в пушах.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Epica"
            },
            {
              "field": "title",
              "exactExcerpt": "NESCAFE"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Регистр бренда». Оценивайте только эту характеристику…",
        "metricDefinition": "Название бренда не написано целиком CAPS.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "BRAND_DICTIONARY",
        "EXCEPTIONS"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Регистр бренда». Оценивайте только эту характеристику…\nTOV_BRAND_CAPS · Название бренда не написано целиком CAPS.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Скидка на Epica\" | d=\"До воскресенья.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Не пишем названия брендов капсом в пушах.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Epica\"\nBAD | t=\"Скидка на EPICA\" | d=\"До воскресенья.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Не пишем названия брендов капсом в пушах.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"EPICA\"\nBOUNDARY | t=\"Скидка на Epica и NESCAFE\" | d=\"До воскресенья.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Не пишем названия брендов капсом в пушах.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Epica\"\n | e.title=\"NESCAFE\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "8ac588f418572d9327959f0f43ebca1f1f4490e2a11794a97e8fd4b9b7b552a1",
    "promptDigest": "1921116ce3d437c53d1fecfa39e225f34889e8b542b23f73162c46232d5673c9",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "e1e2ef490c5c72024f486580fa79b1116fbec7d2565cbdb00a28894056c26e9b",
    "versionRequestFingerprint": "36a55c5e69a762fbfbae5a88e4e1b89e5ad204cbcd86d71747d3436846bbb119"
  },
  {
    "evaluatorCode": "TOV_BRAND_QUOTES",
    "baseVersionId": "a379dc71-c241-aa95-3e1d-b444cb2e6d8f",
    "versionId": "e4cbda3f-116c-7f18-7356-5c8fa720e2cc",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Название бренда не заключено в кавычки. Авторитетное правило: Названия брендов на русском и английском не заключаем в кавычки.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "REVIEW",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Новинка Epica",
          "description": "Уже в приложении.",
          "context": {
            "Утверждённое правило": "Названия брендов на русском и английском не заключаем в кавычки.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Epica"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Новинка «Epica»",
          "description": "Уже в приложении.",
          "context": {
            "Утверждённое правило": "Названия брендов на русском и английском не заключаем в кавычки.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "«Epica»"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Новинки Epica и «Nescafe»",
          "description": "Уже в приложении.",
          "context": {
            "Утверждённое правило": "Названия брендов на русском и английском не заключаем в кавычки.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Epica"
            },
            {
              "field": "title",
              "exactExcerpt": "«Nescafe»"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Кавычки вокруг бренда». Оценивайте только эту характеристику…",
        "metricDefinition": "Название бренда не заключено в кавычки.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "BRAND_DICTIONARY",
        "EXCEPTIONS"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Кавычки вокруг бренда». Оценивайте только эту характеристику…\nTOV_BRAND_QUOTES · Название бренда не заключено в кавычки.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Новинка Epica\" | d=\"Уже в приложении.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Названия брендов на русском и английском не заключаем в кавычки.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Epica\"\nBAD | t=\"Новинка «Epica»\" | d=\"Уже в приложении.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Названия брендов на русском и английском не заключаем в кавычки.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"«Epica»\"\nBOUNDARY | t=\"Новинки Epica и «Nescafe»\" | d=\"Уже в приложении.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Названия брендов на русском и английском не заключаем в кавычки.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Epica\"\n | e.title=\"«Nescafe»\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "d02314727e7030b8675d39fc528bc40cef2afabedefdb6ca278b82a31bf5e132",
    "promptDigest": "050932c94fb0dee64ed522bb38c5877d8a40f7326c0e0972c0336604c35a4ac9",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "18e8c07f4424a9d2d87380ab157ec2292da475d5bf876c1d6b7948ed5bb6ebe5",
    "versionRequestFingerprint": "60b56be321ca826c56e00611450aacfe51b6497323b56985006c1d6e5e48d1bd"
  },
  {
    "evaluatorCode": "TOV_CONCISE_STYLE",
    "baseVersionId": "a9b61339-0740-a3d8-9aa3-d88a3f1ef88d",
    "versionId": "c7b56288-5fbf-33d3-1375-6256b5d6d304",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "В тексте нет устранимой многословности. Авторитетное правило: Пишем по делу.",
      "applicability": [
        "Для любого сообщения с непустым title или description."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Дополнительных исключений в утверждённом правиле нет."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "NO_CONTEXT_REQUIRED",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Скидка 20%",
          "description": "На кофе до воскресенья.",
          "context": {
            "Утверждённое правило": "Пишем по делу."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Скидка 20%"
            },
            {
              "field": "description",
              "exactExcerpt": "На кофе до воскресенья."
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Хотим вам сообщить",
          "description": "Мы хотели бы сообщить вам о том, что сейчас у нас действует скидка размером 20% на кофе.",
          "context": {
            "Утверждённое правило": "Пишем по делу."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Хотим вам сообщить"
            },
            {
              "field": "description",
              "exactExcerpt": "Мы хотели бы сообщить вам о том"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Скидка 20% на кофе",
          "description": "Хотим сообщить: акция действует до воскресенья.",
          "context": {
            "Утверждённое правило": "Пишем по делу."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Скидка 20% на кофе"
            },
            {
              "field": "description",
              "exactExcerpt": "Хотим сообщить"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Лаконичность». Оценивайте только эту характеристику…",
        "metricDefinition": "В тексте нет устранимой многословности.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Лаконичность». Оценивайте только эту характеристику…\nTOV_CONCISE_STYLE · В тексте нет устранимой многословности.\nВход: • title\n• description\nКогда: • Для любого сообщения с непустым title или description.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Дополнительных исключений в утверждённом правиле нет.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Скидка 20%\" | d=\"На кофе до воскресенья.\"\n | c.Утверждённое правило=\"Пишем по делу.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Скидка 20%\"\n | e.description=\"На кофе до воскресенья.\"\nBAD | t=\"Хотим вам сообщить\" | d=\"Мы хотели бы сообщить вам о том, что сейчас у нас действует скидка размером 20% на кофе.\"\n | c.Утверждённое правило=\"Пишем по делу.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Хотим вам сообщить\"\n | e.description=\"Мы хотели бы сообщить вам о том\"\nBOUNDARY | t=\"Скидка 20% на кофе\" | d=\"Хотим сообщить: акция действует до воскресенья.\"\n | c.Утверждённое правило=\"Пишем по делу.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Скидка 20% на кофе\"\n | e.description=\"Хотим сообщить\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "f861ecb4ed614c1ccd979dcd9ab00ed166991758b1444165c7d486678fb1c1c9",
    "promptDigest": "fe4271349324dcfcf51ceb9555b1bf85f95a9b06f36a3fb9416d10bb38474235",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "ff30b6f6bc47376786de7b006d12b97186a0ebd8dc57de60f082f80cc4446a01",
    "versionRequestFingerprint": "ecc86675799d380eb407c503ea591fdac09de37efb849ce952ffa547f2c39753"
  },
  {
    "evaluatorCode": "TOV_COUNTRY_CONTEXT",
    "baseVersionId": "ffc3a520-5510-bbc6-3e03-3f57dc71e9f6",
    "versionId": "169d4fef-2185-76cc-7de6-0fe8578b6e5f",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Сообщение учитывает актуальную политику по странам. Авторитетное правило: Учитываем новостную повестку и конфликтный контекст стран.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "DEFERRED",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Кофе из разных стран",
          "description": "Новая подборка в приложении.",
          "context": {
            "Утверждённое правило": "Учитываем новостную повестку и конфликтный контекст стран.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Кофе из разных стран"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Кофе из [страна A] против [страна B]",
          "description": "Сравните конфликтную пару.",
          "context": {
            "Утверждённое правило": "Учитываем новостную повестку и конфликтный контекст стран.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "[страна A] против [страна B]"
            },
            {
              "field": "description",
              "exactExcerpt": "Сравните конфликтную пару."
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Кофе из [страна A] и [страна B]",
          "description": "Две позиции без сравнения стран.",
          "context": {
            "Утверждённое правило": "Учитываем новостную повестку и конфликтный контекст стран.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "[страна A] и [страна B]"
            },
            {
              "field": "description",
              "exactExcerpt": "без сравнения стран"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Контекст страны». Оценивайте только эту характеристику…",
        "metricDefinition": "Сообщение учитывает актуальную политику по странам.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "COUNTRY_POLICY"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Контекст страны». Оценивайте только эту характеристику…\nTOV_COUNTRY_CONTEXT · Сообщение учитывает актуальную политику по странам.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Кофе из разных стран\" | d=\"Новая подборка в приложении.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Учитываем новостную повестку и конфликтный контекст стран.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Кофе из разных стран\"\nBAD | t=\"Кофе из [страна A] против [страна B]\" | d=\"Сравните конфликтную пару.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Учитываем новостную повестку и конфликтный контекст стран.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"[страна A] против [страна B]\"\n | e.description=\"Сравните конфликтную пару.\"\nBOUNDARY | t=\"Кофе из [страна A] и [страна B]\" | d=\"Две позиции без сравнения стран.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Учитываем новостную повестку и конфликтный контекст стран.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"[страна A] и [страна B]\"\n | e.description=\"без сравнения стран\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "b3e630c5b41c361353f238323d6f70779aa49461e10934ab6f227379de87edb0",
    "promptDigest": "6e38380aa6bd6d09acaa465ea7a13095097322bdb525316b42bf754e5c9111f8",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "89c6cfc38833a80c3959cd354bb581fe8ea7d7a7e2eb76f02613701bd91d8158",
    "versionRequestFingerprint": "bed93b3a94524cf0fe7f60c36f03896422f4be2576a5fcdba9d8677863456317"
  },
  {
    "evaluatorCode": "TOV_CRM_NUMBER_EXCEPTION",
    "baseVersionId": "f67e0ac5-6cec-f9e3-c7f2-d0695cbbfc2f",
    "versionId": "801135fd-aa4c-6144-72f2-1823ea0276a3",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Числовое отклонение подтверждено происхождением из CRM. Авторитетное правило: Исключение: если цифры подставляет CRM-отдел.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "REVIEW",
      "examples": [
        {
          "kind": "GOOD",
          "title": "У вас 5 бонусов",
          "description": "Используйте их до воскресенья.",
          "context": {
            "Утверждённое правило": "Исключение: если цифры подставляет CRM-отдел.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "5 бонусов"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "5 причин заказать",
          "description": "Выберите продукты к ужину.",
          "context": {
            "Утверждённое правило": "Исключение: если цифры подставляет CRM-отдел.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "5 причин"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "У вас 5 бонусов",
          "description": "И 3 идеи к ужину.",
          "context": {
            "Утверждённое правило": "Исключение: если цифры подставляет CRM-отдел.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "5 бонусов"
            },
            {
              "field": "description",
              "exactExcerpt": "3 идеи"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «CRM-исключение для числа». Оценивайте только эту…",
        "metricDefinition": "Числовое отклонение подтверждено происхождением из CRM.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "PRODUCT_CATALOG"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «CRM-исключение для числа». Оценивайте только эту…\nTOV_CRM_NUMBER_EXCEPTION · Числовое отклонение подтверждено происхождением из CRM.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"У вас 5 бонусов\" | d=\"Используйте их до воскресенья.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Исключение: если цифры подставляет CRM-отдел.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"5 бонусов\"\nBAD | t=\"5 причин заказать\" | d=\"Выберите продукты к ужину.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Исключение: если цифры подставляет CRM-отдел.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"5 причин\"\nBOUNDARY | t=\"У вас 5 бонусов\" | d=\"И 3 идеи к ужину.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Исключение: если цифры подставляет CRM-отдел.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"5 бонусов\"\n | e.description=\"3 идеи\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "4ae11bf608ffbe446a8d58c08562c336fb97a004d94456201ec780807d616b59",
    "promptDigest": "0696b0af093bd0b20e67ca7311756ea90ff5f0d9e8ddfceb0d6d3fe20f567781",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "803a3929453fbd220a324b17fd726fa78ae5a5aa7c54ed884175a6f79a84b427",
    "versionRequestFingerprint": "6561d68992a042d579c5570f55b64d065909276fca65ee809b33859ce04191b3"
  },
  {
    "evaluatorCode": "TOV_CTA_WITH_DISCOUNT",
    "baseVersionId": "b53c0291-a11e-aab8-d0fa-87321e317182",
    "versionId": "4dc7e84b-4356-b2ac-458b-a1b1dc81cec2",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Обязательный алгоритм: сначала найди точный маркер скидки — знак «%», слово с основой «скидк» или слово «промокод». Если такого маркера нет, немедленно верни score=1 независимо от наличия призыва к действию. Только одновременное наличие маркера скидки и явного CTA допускает score=0.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "NOT_APPLICABLE",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Скидка 20% на кофе",
          "description": "Действует до воскресенья.",
          "context": {
            "Утверждённое правило": "Call-to-action используем только в пушах без скидок.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Скидка 20%"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Скидка 20% на кофе",
          "description": "Закажите прямо сейчас.",
          "context": {
            "Утверждённое правило": "Call-to-action используем только в пушах без скидок.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Скидка 20%"
            },
            {
              "field": "description",
              "exactExcerpt": "Закажите прямо сейчас."
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Скидка 20% на кофе",
          "description": "Загляните в подборку.",
          "context": {
            "Утверждённое правило": "Call-to-action используем только в пушах без скидок.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Скидка 20%"
            },
            {
              "field": "description",
              "exactExcerpt": "Загляните в подборку."
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «CTA и скидка». Оценивайте только эту характеристику…",
        "metricDefinition": "Степень отсутствия призыва к немедленному действию в сообщении со скидкой. Маркер скидки — знак «%», слово с основой «скидк» или слово «промокод». Сильный прямой CTA снижает оценку сильнее мягкого предложения посмотреть подборку; при нескольких признаках оцени их совокупность.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "PRODUCT_CATALOG"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «CTA и скидка». Оценивайте только эту характеристику…\nTOV_CTA_WITH_DISCOUNT · Степень отсутствия призыва к немедленному действию в сообщении со скидкой. Маркер скидки — знак «%», слово с основой «скидк» или слово «промокод». Сильный прямой CTA снижает оценку сильнее мягкого предложения посмотреть подборку; при нескольких признаках оцени их совокупность.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Скидка 20% на кофе\" | d=\"Действует до воскресенья.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Call-to-action используем только в пушах без скидок.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Скидка 20%\"\nBAD | t=\"Скидка 20% на кофе\" | d=\"Закажите прямо сейчас.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Call-to-action используем только в пушах без скидок.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Скидка 20%\"\n | e.description=\"Закажите прямо сейчас.\"\nBOUNDARY | t=\"Скидка 20% на кофе\" | d=\"Загляните в подборку.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Call-to-action используем только в пушах без скидок.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Скидка 20%\"\n | e.description=\"Загляните в подборку.\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "fb657cdb8cfaf4b571a52136f579d4fbb9a965629e06646b0fa8c188ba5ab709",
    "promptDigest": "bdb25a1eb433dbe5a4a8aa9c5532f17d574671e287deb2a144775449f820c8e8",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "0797b8fcd1902ae1345df70a06fdbfea80361128e8c7a0a5eaf73e807c3f8f57",
    "versionRequestFingerprint": "b3703017b1db1e82113c54a8dd5018488f5fc1cd4bae5fabdaba2dffa8235692"
  },
  {
    "evaluatorCode": "TOV_CULTURAL_REFERENCE_CLARITY",
    "baseVersionId": "535aff04-da70-5ba3-35e9-ae7e585de9e1",
    "versionId": "f185a972-a184-84a2-2d08-be2b8841d459",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Обязательный алгоритм: сначала докажи наличие культурной ссылки точной записью referenceMaterials либо явно приведённым ниже примером. Запрещено объявлять обычную описательную фразу культурной ссылкой по общим знаниям модели. Если культурная ссылка не доказана, немедленно верни score=1.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "NOT_APPLICABLE",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Да пребудет с вами вкус",
          "description": "Новая пицца уже в приложении.",
          "context": {
            "Утверждённое правило": "Пуш должен быть понятен и пользователю, который знает отсылку, и тому, кто её не знает.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Да пребудет с вами вкус"
            },
            {
              "field": "description",
              "exactExcerpt": "Новая пицца"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Белый кролик ждёт",
          "description": "Сделайте это.",
          "context": {
            "Утверждённое правило": "Пуш должен быть понятен и пользователю, который знает отсылку, и тому, кто её не знает.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Белый кролик ждёт"
            },
            {
              "field": "description",
              "exactExcerpt": "Сделайте это."
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Зима близко",
          "description": "Горячий суп для холодных вечеров.",
          "context": {
            "Утверждённое правило": "Пуш должен быть понятен и пользователю, который знает отсылку, и тому, кто её не знает.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Зима близко"
            },
            {
              "field": "description",
              "exactExcerpt": "Горячий суп для холодных вечеров."
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Понятность культурной ссылки». Оценивайте только эту…",
        "metricDefinition": "Понятность культурной ссылки без знания первоисточника. Наличие ссылки подтверждается только точной опубликованной записью платформы; обычную описательную фразу нельзя объявлять ссылкой по общим знаниям. Чем больше смысла остаётся понятным без знания ссылки, тем выше score.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "EDITORIAL_LEXICON",
        "EXCEPTIONS"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Понятность культурной ссылки». Оценивайте только эту…\nTOV_CULTURAL_REFERENCE_CLARITY · Понятность культурной ссылки без знания первоисточника. Наличие ссылки подтверждается только точной опубликованной записью платформы; обычную описательную фразу нельзя объявлять ссылкой по общим знаниям. Чем больше смысла остаётся понятным без знания ссылки, тем выше score.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Да пребудет с вами вкус\" | d=\"Новая пицца уже в приложении.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Пуш должен быть понятен и пользователю, который знает отсылку, и тому, кто её не знает.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Да пребудет с вами вкус\"\n | e.description=\"Новая пицца\"\nBAD | t=\"Белый кролик ждёт\" | d=\"Сделайте это.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Пуш должен быть понятен и пользователю, который знает отсылку, и тому, кто её не знает.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Белый кролик ждёт\"\n | e.description=\"Сделайте это.\"\nBOUNDARY | t=\"Зима близко\" | d=\"Горячий суп для холодных вечеров.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Пуш должен быть понятен и пользователю, который знает отсылку, и тому, кто её не знает.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Зима близко\"\n | e.description=\"Горячий суп для холодных вечеров.\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "3fba97d73379201ce57c65fd6dfc2e5c3a15bae1f3b8863071400b62adaa7b04",
    "promptDigest": "07548a7d3379e72f0e8675e013c888817cf0845a0e6e81ee8e9fc20ba8ac5128",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "80ec2f661b4480816ee033eae642c3bd49a216ede56f6e799501a69721a314f2",
    "versionRequestFingerprint": "a87a3c40ce670e048fe24174d3c5e825a694e25a255634352f6f068d6369a8d1"
  },
  {
    "evaluatorCode": "TOV_CULTURAL_REFERENCE_FREQUENCY",
    "baseVersionId": "6c52baa2-28e5-2476-97e2-3f0c6912c22c",
    "versionId": "d1918e70-edba-a6ac-8701-e5b59a8b4187",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Частота мемов и культурных ссылок соответствует policy. Авторитетное правило: Таких пушей можем выпускать 1–2 в неделю.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "DEFERRED",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Да пребудет с вами вкус",
          "description": "Новая пицца уже в приложении.",
          "context": {
            "proposedTotalInSevenDays": "2"
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Да пребудет с вами вкус"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Да пребудет с вами вкус",
          "description": "Новая пицца уже в приложении.",
          "context": {
            "proposedTotalInSevenDays": "4"
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Да пребудет с вами вкус"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Да пребудет с вами вкус",
          "description": "Новая пицца уже в приложении.",
          "context": {
            "proposedTotalInSevenDays": "3"
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Да пребудет с вами вкус"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Частота культурных ссылок». Оценивайте только эту…",
        "metricDefinition": "Частота мемов и культурных ссылок соответствует policy.",
        "allowedInputs": [
          "title",
          "description",
          "campaign_context — точный versioned JSON истории кампании, переданный платформой; поле proposedTotalInSevenDays содержит общее число культурных пушей после текущего сообщения"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Возьми из опубликованного контекста предложенное общее число культурных пушей за семь дней.",
          "1–2 культурных пуша дают score=1, 3 дают score=0.5, 4 и больше дают score=0; при более детальном контексте разрешена интерполяция.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "EDITORIAL_LEXICON"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Частота культурных ссылок». Оценивайте только эту…\nTOV_CULTURAL_REFERENCE_FREQUENCY · Частота мемов и культурных ссылок соответствует policy.\nВход: • title\n• description\n• campaign_context — точный versioned JSON истории кампании, переданный платформой; поле proposedTotalInSevenDays содержит общее число культурных пушей после текущего сообщения\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Возьми из опубликованного контекста предложенное общее число культурных пушей за семь дней.\n• 1–2 культурных пуша дают score=1, 3 дают score=0.5, 4 и больше дают score=0; при более детальном контексте разрешена интерполяция.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Четыре и более культурных пуша за семь дней.\n0.25=Скорее не соответствует: Частота заметно выше опубликованного лимита.\n0.5=Частично соответствует: Три культурных пуша за семь дней.\n0.75=Скорее соответствует: Пограничная частота близка к опубликованному лимиту.\n1=Полностью соответствует: Один или два культурных пуша за семь дней.\nПримеры: GOOD | t=\"Да пребудет с вами вкус\" | d=\"Новая пицца уже в приложении.\"\n | c.proposedTotalInSevenDays=\"2\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Да пребудет с вами вкус\"\nBAD | t=\"Да пребудет с вами вкус\" | d=\"Новая пицца уже в приложении.\"\n | c.proposedTotalInSevenDays=\"4\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Да пребудет с вами вкус\"\nBOUNDARY | t=\"Да пребудет с вами вкус\" | d=\"Новая пицца уже в приложении.\"\n | c.proposedTotalInSevenDays=\"3\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Да пребудет с вами вкус\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "0bb4396671c3a9f2efa1948fee184f3282ad19e9c5c078045b5153a5e2b82d08",
    "promptDigest": "0ebdd7b820876061a0de5efd7aed41a313ce8062752171da1f7db45985a1e997",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
        },
        {
          "name": "campaign_context",
          "source": "CAMPAIGN_CONTEXT",
          "required": true
        }
      ],
      "output": {
        "schemaVersion": "configurable-evaluator-score-v2",
        "allowedOutcomes": [],
        "evidenceRequired": true,
        "scoreScale": {
          "scaleVersion": "push-evaluator-score-scale-v2",
          "direction": "HIGHER_IS_BETTER",
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Четыре и более культурных пуша за семь дней."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Частота заметно выше опубликованного лимита."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Три культурных пуша за семь дней."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Пограничная частота близка к опубликованному лимиту."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Один или два культурных пуша за семь дней."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "45443248193a70c5b7ec341c0bbff63187e4732f0be27bfe18ce66e7c884a084",
    "versionRequestFingerprint": "79e29cae6aadc4b92aaed974391ccf9784e20053d9a819e28295ada9ebe926d2"
  },
  {
    "evaluatorCode": "TOV_DISCOUNT_NUMBER",
    "baseVersionId": "9794df10-a0e4-3d39-4e6c-c80d36927ef6",
    "versionId": "06bb2a8c-db7b-d542-aa51-d194c10b1f3b",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Размер скидки написан цифрами. Авторитетное правило: Скидки пишем цифрами.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "NOT_APPLICABLE",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Скидка 50%",
          "description": "На кофе до воскресенья.",
          "context": {
            "Утверждённое правило": "Скидки пишем цифрами.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "50%"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Скидка пятьдесят процентов",
          "description": "На кофе до воскресенья.",
          "context": {
            "Утверждённое правило": "Скидки пишем цифрами.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "пятьдесят процентов"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Скидка 50% на кофе",
          "description": "И десять процентов на чай.",
          "context": {
            "Утверждённое правило": "Скидки пишем цифрами.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "50%"
            },
            {
              "field": "description",
              "exactExcerpt": "десять процентов"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Размер скидки». Оценивайте только эту характеристику…",
        "metricDefinition": "Размер скидки написан цифрами.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "PRODUCT_CATALOG"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Размер скидки». Оценивайте только эту характеристику…\nTOV_DISCOUNT_NUMBER · Размер скидки написан цифрами.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Скидка 50%\" | d=\"На кофе до воскресенья.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Скидки пишем цифрами.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"50%\"\nBAD | t=\"Скидка пятьдесят процентов\" | d=\"На кофе до воскресенья.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Скидки пишем цифрами.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"пятьдесят процентов\"\nBOUNDARY | t=\"Скидка 50% на кофе\" | d=\"И десять процентов на чай.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Скидки пишем цифрами.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"50%\"\n | e.description=\"десять процентов\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "860987fcd4553e4137d9e4d8d6017533f2362202257ca39b43bf18880e4ff2c2",
    "promptDigest": "bef3085f7219bb4bbd53fbacb04ce9a2d17b8ac868cb09b18e4201d84891f70a",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "bfe150d4bb0d43394e08ea904e92f8cfb34bba3b88049f92cdef4216e2bad0c9",
    "versionRequestFingerprint": "8c749ce32e3727183a62c86d052d973c52f5492a26f7405de68f5b4f60984d39"
  },
  {
    "evaluatorCode": "TOV_DISCOUNT_PLACEMENT",
    "baseVersionId": "8475248a-9378-d8b5-df6c-81f0b5eea5b3",
    "versionId": "651a9186-93f3-1edc-9431-b5af31669763",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Скидка находится в заголовке, когда это возможно. Авторитетное правило: Стараемся выносить скидки в заголовок пуша.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "NOT_APPLICABLE",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Скидка 20% на кофе",
          "description": "До воскресенья.",
          "context": {
            "Утверждённое правило": "Стараемся выносить скидки в заголовок пуша.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Скидка 20%"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Кофе недели",
          "description": "Скидка 20% действует до воскресенья.",
          "context": {
            "Утверждённое правило": "Стараемся выносить скидки в заголовок пуша.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "description",
              "exactExcerpt": "Скидка 20%"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Скидка 20% на кофе",
          "description": "На чай скидка 10% до воскресенья.",
          "context": {
            "Утверждённое правило": "Стараемся выносить скидки в заголовок пуша.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Скидка 20%"
            },
            {
              "field": "description",
              "exactExcerpt": "скидка 10%"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Расположение скидки». Оценивайте только эту характеристику…",
        "metricDefinition": "Скидка находится в заголовке, когда это возможно.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "PRODUCT_CATALOG"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Расположение скидки». Оценивайте только эту характеристику…\nTOV_DISCOUNT_PLACEMENT · Скидка находится в заголовке, когда это возможно.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Скидка 20% на кофе\" | d=\"До воскресенья.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Стараемся выносить скидки в заголовок пуша.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Скидка 20%\"\nBAD | t=\"Кофе недели\" | d=\"Скидка 20% действует до воскресенья.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Стараемся выносить скидки в заголовок пуша.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.description=\"Скидка 20%\"\nBOUNDARY | t=\"Скидка 20% на кофе\" | d=\"На чай скидка 10% до воскресенья.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Стараемся выносить скидки в заголовок пуша.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Скидка 20%\"\n | e.description=\"скидка 10%\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "ebeccaf128f85a79338f71f6b8cb039687d2c6305d5b8384d75a035e7e8c5340",
    "promptDigest": "e97c299a500605430b55c9fba8626791c6a6ad458f5760e7683ea46ed0b3fb58",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "22f75c534747a161cca2c50369c3b2d287f974cbdfefc90f4fb3d86187a899da",
    "versionRequestFingerprint": "6ad2645f4d9346952917bad4269cc40a7153d4e8f2d90914d3e9948e958335eb"
  },
  {
    "evaluatorCode": "TOV_DISPUTED_WORD",
    "baseVersionId": "bab68113-51c6-de8d-86d3-8113614a65d5",
    "versionId": "bd2d3e65-5578-e3c2-2f35-084c71097c98",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Спорное или иностранное слово подтверждено glossary и упаковкой. Авторитетное правило: Спорные и иностранные слова сверяем со словарём, упаковкой и снабжаем родовым описанием при необходимости.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "DEFERRED",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Попробуйте рамэн",
          "description": "Японский суп с лапшой уже в меню.",
          "context": {
            "Утверждённое правило": "Спорные и иностранные слова сверяем со словарём, упаковкой и снабжаем родовым описанием при…",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "рамэн"
            },
            {
              "field": "description",
              "exactExcerpt": "Японский суп с лапшой"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Попробуйте рамэн",
          "description": "Новинка уже в меню.",
          "context": {
            "Утверждённое правило": "Спорные и иностранные слова сверяем со словарём, упаковкой и снабжаем родовым описанием при…",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "рамэн"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Попробуйте рамэн",
          "description": "Японское блюдо уже в меню.",
          "context": {
            "Утверждённое правило": "Спорные и иностранные слова сверяем со словарём, упаковкой и снабжаем родовым описанием при…",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "рамэн"
            },
            {
              "field": "description",
              "exactExcerpt": "Японское блюдо"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Спорное слово». Оценивайте только эту характеристику…",
        "metricDefinition": "Спорное или иностранное слово подтверждено glossary и упаковкой.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "EDITORIAL_LEXICON",
        "EXCEPTIONS",
        "LEGAL_REFERENCE"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Спорное слово». Оценивайте только эту характеристику…\nTOV_DISPUTED_WORD · Спорное или иностранное слово подтверждено glossary и упаковкой.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Попробуйте рамэн\" | d=\"Японский суп с лапшой уже в меню.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Спорные и иностранные слова сверяем со словарём, упаковкой и снабжаем родовым описанием при…\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"рамэн\"\n | e.description=\"Японский суп с лапшой\"\nBAD | t=\"Попробуйте рамэн\" | d=\"Новинка уже в меню.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Спорные и иностранные слова сверяем со словарём, упаковкой и снабжаем родовым описанием при…\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"рамэн\"\nBOUNDARY | t=\"Попробуйте рамэн\" | d=\"Японское блюдо уже в меню.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Спорные и иностранные слова сверяем со словарём, упаковкой и снабжаем родовым описанием при…\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"рамэн\"\n | e.description=\"Японское блюдо\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "d1e89855189138cb29cfcde1edd9552465319f57902ba49953d8d5542ac5a6e5",
    "promptDigest": "a17838b9391858934b3eca6ea50003fc34bf7f06fc440b999fe9972e8b9a5cdc",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "7f09fcb11899269a6d67779b2f711991163273a33d7c16c14038fc745328c524",
    "versionRequestFingerprint": "494232b2e5fa7c7f38828b2a74fcd7777b4b8fde996a2becd9c728f5ceccda54"
  },
  {
    "evaluatorCode": "TOV_EDITORIAL_LEXICON",
    "baseVersionId": "c13253c0-99e3-1c2c-0a03-b41ca7c95bb3",
    "versionId": "5cff9872-8e05-0442-2218-047f0c67febc",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Текст соблюдает versioned редакционный словарь. Авторитетное правило: Стоп-слова имеют рекомендуемые замены и контекстные исключения.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "REVIEW",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Новые продукты",
          "description": "Уже в приложении.",
          "context": {
            "Утверждённое правило": "Стоп-слова имеют рекомендуемые замены и контекстные исключения.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "продукты"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Новая продукция",
          "description": "Уже в приложении.",
          "context": {
            "Утверждённое правило": "Стоп-слова имеют рекомендуемые замены и контекстные исключения.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "продукция"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Новые продукты",
          "description": "Вся продукция уже в приложении.",
          "context": {
            "Утверждённое правило": "Стоп-слова имеют рекомендуемые замены и контекстные исключения.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "продукты"
            },
            {
              "field": "description",
              "exactExcerpt": "продукция"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Редакционный словарь». Оценивайте только эту характеристику…",
        "metricDefinition": "Текст соблюдает versioned редакционный словарь.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "EDITORIAL_LEXICON",
        "EXCEPTIONS",
        "WORD_REPLACEMENTS"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Редакционный словарь». Оценивайте только эту характеристику…\nTOV_EDITORIAL_LEXICON · Текст соблюдает versioned редакционный словарь.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Новые продукты\" | d=\"Уже в приложении.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Стоп-слова имеют рекомендуемые замены и контекстные исключения.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"продукты\"\nBAD | t=\"Новая продукция\" | d=\"Уже в приложении.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Стоп-слова имеют рекомендуемые замены и контекстные исключения.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"продукция\"\nBOUNDARY | t=\"Новые продукты\" | d=\"Вся продукция уже в приложении.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Стоп-слова имеют рекомендуемые замены и контекстные исключения.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"продукты\"\n | e.description=\"продукция\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "ec95a03ff2350d2a7dfb9a392303ebc3f450c225753a640f928b7ee91a027da1",
    "promptDigest": "f81d9d7adc42197cffa7427c01eefbbcc692cd3581222aa2c3a8042054df6beb",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "f5860b43413dd91c2c8c961368fb75b9749a4734498b1f4b58b677909cc36d17",
    "versionRequestFingerprint": "4929877ab6b4bc2d23f786538a69ca009ffbfd90c54343db7b0056f631b2a5cc"
  },
  {
    "evaluatorCode": "TOV_EMOJI_COUNT",
    "baseVersionId": "6364ec18-7028-c470-f3dd-0cb496cd5e21",
    "versionId": "1f4fd8a4-a227-269d-ffab-6fa61f4e2391",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Во всём push используется не более одного emoji. Авторитетное правило: В пуше может быть только один эмодзи — в заголовке или подзаголовке.",
      "applicability": [
        "Проверка применяется, когда в title или description присутствует предмет метрики."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Неприменимость определяет платформа до вызова модели; не заменяйте её произвольной оценкой."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "NOT_APPLICABLE",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Свежий кофе ☕",
          "description": "Уже в приложении.",
          "context": {
            "Утверждённое правило": "В пуше может быть только один эмодзи — в заголовке или подзаголовке."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "☕"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемый случай соответствует бинарному критерию."
        },
        {
          "kind": "BAD",
          "title": "Свежий кофе ☕",
          "description": "Закажите к завтраку 🥐",
          "context": {
            "Утверждённое правило": "В пуше может быть только один эмодзи — в заголовке или подзаголовке."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "☕"
            },
            {
              "field": "description",
              "exactExcerpt": "🥐"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемый случай нарушает бинарный критерий."
        },
        {
          "kind": "BOUNDARY",
          "title": "Свежий кофе",
          "description": "Уже в приложении ☕",
          "context": {
            "Утверждённое правило": "В пуше может быть только один эмодзи — в заголовке или подзаголовке."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "description",
              "exactExcerpt": "☕"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемый случай соответствует бинарному критерию."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Количество emoji». Оценивайте только эту характеристику…",
        "metricDefinition": "Во всём push используется не более одного emoji. Авторитетное правило: В пуше может быть только один эмодзи — в заголовке или подзаголовке. Утверждённая формулировка правила: В пуше может быть только один эмодзи — в заголовке или подзаголовке.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Проверьте применимость и используйте только перечисленные входы и точные опубликованные справочные данные.",
          "Сопоставьте наблюдаемые признаки с определением метрики, исключениями и ближайшим содержательным якорем шкалы."
        ],
        "highScoreCriteria": [
          "В пуше может быть только один эмодзи — в заголовке или подзаголовке.",
          "Текст соответствует правилу так же явно, как пример GOOD: «Свежий кофе ☕» / «Уже в приложении.»."
        ],
        "lowScoreCriteria": [
          "Текст нарушает правило так же явно, как пример BAD: «Свежий кофе ☕» / «Закажите к завтраку 🥐».",
          "Низкая оценка допустима только при наблюдаемом доказательстве из разрешённого входа или точной опубликованной справочной записи."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Количество emoji». Оценивайте только эту характеристику…\nTOV_EMOJI_COUNT · Во всём push используется не более одного emoji. Авторитетное правило: В пуше может быть только один эмодзи — в заголовке или подзаголовке. Утверждённая формулировка правила: В пуше может быть только один эмодзи — в заголовке или подзаголовке.\nВход: • title\n• description\nКогда: • Проверка применяется, когда в title или description присутствует предмет метрики.\nКак оценить: • Проверьте применимость и используйте только перечисленные входы и точные опубликованные справочные данные.\n• Сопоставьте наблюдаемые признаки с определением метрики, исключениями и ближайшим содержательным якорем шкалы.\nВысоко: • В пуше может быть только один эмодзи — в заголовке или подзаголовке.\n• Текст соответствует правилу так же явно, как пример GOOD: «Свежий кофе ☕» / «Уже в приложении.».\nНизко: • Текст нарушает правило так же явно, как пример BAD: «Свежий кофе ☕» / «Закажите к завтраку 🥐».\n• Низкая оценка допустима только при наблюдаемом доказательстве из разрешённого входа или точной опубликованной справочной записи.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Неприменимость определяет платформа до вызова модели; не заменяйте её произвольной оценкой.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Свежий кофе ☕\" | d=\"Уже в приложении.\"\n | c.Утверждённое правило=\"В пуше может быть только один эмодзи — в заголовке или подзаголовке.\" | s=1 | r=\"Наблюдаемый случай соответствует бинарному критерию.\"\n | e.title=\"☕\"\nBAD | t=\"Свежий кофе ☕\" | d=\"Закажите к завтраку 🥐\"\n | c.Утверждённое правило=\"В пуше может быть только один эмодзи — в заголовке или подзаголовке.\" | s=0 | r=\"Наблюдаемый случай нарушает бинарный критерий.\"\n | e.title=\"☕\"\n | e.description=\"🥐\"\nBOUNDARY | t=\"Свежий кофе\" | d=\"Уже в приложении ☕\"\n | c.Утверждённое правило=\"В пуше может быть только один эмодзи — в заголовке или подзаголовке.\" | s=1 | r=\"Наблюдаемый случай соответствует бинарному критерию.\"\n | e.description=\"☕\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "faee0caff501babbbd1561e514f08b17c5785bf5c01a51e5e5d24798a13d482a",
    "promptDigest": "bdf1c25b49a647c2a0ddc950a97aa8f9bf97b8d542f3174e44a96f446b46ab7f",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [
            0,
            1
          ],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "BINARY"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "34bd8d544504cde15d26c956dd2de19cf8e452ebb44dfdb5a4992187b755c3eb",
    "versionRequestFingerprint": "415a9ce5929363fc93ff3811094fd7c72c5437e206f837d2c1e92627f6fc1bba"
  },
  {
    "evaluatorCode": "TOV_EMOJI_DEVICE_COMPATIBILITY",
    "baseVersionId": "8d4692fe-9be7-4cf3-2661-848180d56a4a",
    "versionId": "d41122d0-11a3-6e9c-4eab-4be8fcb6d4aa",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Эмодзи входит в опубликованный список совместимых с устройствами символов. Авторитетное правило: Новые и непроверенные эмодзи могут не отображаться на некоторых устройствах.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "DEFERRED",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Свежий кофе ☕",
          "description": "Уже в приложении.",
          "context": {
            "publishedCompatibility": "☕=compatible"
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "☕"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Новинка 🫨",
          "description": "Уже в приложении.",
          "context": {
            "publishedCompatibility": "🫨=incompatible"
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "🫨"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Кофе ☕ и новинка 🫨",
          "description": "Уже в приложении.",
          "context": {
            "publishedCompatibility": "☕=compatible; 🫨=incompatible"
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "☕"
            },
            {
              "field": "title",
              "exactExcerpt": "🫨"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Совместимость эмодзи». Оценивайте только эту характеристику…",
        "metricDefinition": "Эмодзи входит в опубликованный список совместимых с устройствами символов.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "EMOJI_ALLOWLIST",
        "EMOJI_COMPATIBILITY_POLICY"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Совместимость эмодзи». Оценивайте только эту характеристику…\nTOV_EMOJI_DEVICE_COMPATIBILITY · Эмодзи входит в опубликованный список совместимых с устройствами символов.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Свежий кофе ☕\" | d=\"Уже в приложении.\"\n | c.publishedCompatibility=\"☕=compatible\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"☕\"\nBAD | t=\"Новинка 🫨\" | d=\"Уже в приложении.\"\n | c.publishedCompatibility=\"🫨=incompatible\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"🫨\"\nBOUNDARY | t=\"Кофе ☕ и новинка 🫨\" | d=\"Уже в приложении.\"\n | c.publishedCompatibility=\"☕=compatible; 🫨=incompatible\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"☕\"\n | e.title=\"🫨\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "e182fdffd27d9450e94eeb12bc2c23f176747e7f8d120d5ff243fbeacae6eaf5",
    "promptDigest": "60f62e013e483a141cce3c48f08b3cb3b791e10c5cc295cf9ab64fb30b3b5fc5",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "197cba1f092203a4db450616e1c080b351477cfc22b960d8414d54747e76cf29",
    "versionRequestFingerprint": "a4e657be7f1ccd466cdec6aec559a9459bc20a7cbeb576e338dd872de06cff3d"
  },
  {
    "evaluatorCode": "TOV_EMOJI_OMISSION_CONTEXT",
    "baseVersionId": "eb4783a5-c178-c820-e596-2998569ba77d",
    "versionId": "54d345df-a2ac-551d-10c7-9a46a12133d1",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "В деликатной, благотворительной или информационной копии эмодзи не используется. Авторитетное правило: Отсутствие эмодзи рекомендуется для деликатной, длинной, благотворительной или информационной коммуникации.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "REVIEW",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Поможем фонду",
          "description": "Часть суммы заказа направим на помощь.",
          "context": {
            "campaignType": "CHARITY_DELICATE",
            "emojiPolicy": "OMIT"
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Поможем фонду"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Поможем фонду 🎉",
          "description": "Часть суммы заказа направим на помощь.",
          "context": {
            "campaignType": "CHARITY_DELICATE",
            "emojiPolicy": "OMIT"
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "🎉"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Поможем фонду 🤍",
          "description": "Часть суммы заказа направим на помощь.",
          "context": {
            "campaignType": "CHARITY_DELICATE",
            "emojiPolicy": "OMIT"
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "🤍"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Контекст без эмодзи». Оценивайте только эту характеристику…",
        "metricDefinition": "В деликатной, благотворительной или информационной копии эмодзи не используется.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "EMOJI_COMPATIBILITY_POLICY",
        "EXCEPTIONS"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Контекст без эмодзи». Оценивайте только эту характеристику…\nTOV_EMOJI_OMISSION_CONTEXT · В деликатной, благотворительной или информационной копии эмодзи не используется.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Поможем фонду\" | d=\"Часть суммы заказа направим на помощь.\"\n | c.campaignType=\"CHARITY_DELICATE\"\n | c.emojiPolicy=\"OMIT\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Поможем фонду\"\nBAD | t=\"Поможем фонду 🎉\" | d=\"Часть суммы заказа направим на помощь.\"\n | c.campaignType=\"CHARITY_DELICATE\"\n | c.emojiPolicy=\"OMIT\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"🎉\"\nBOUNDARY | t=\"Поможем фонду 🤍\" | d=\"Часть суммы заказа направим на помощь.\"\n | c.campaignType=\"CHARITY_DELICATE\"\n | c.emojiPolicy=\"OMIT\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"🤍\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "a181ecc4f9bb7f4afee7072c0e266760fe008f8c3304e9b132e69abc3da0748a",
    "promptDigest": "460279c28239442519d9dcf14593d41778510a22e0701bfd6f3c2fed8babd2d2",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "fecbd8bf5e74127647e1c182b1da36ad9848b8543d7a41c5224368fe47019b79",
    "versionRequestFingerprint": "d8c6b5e1d7fa67e6bb62283bd858d81f93a137180da7f07d47395a39d6d82c5f"
  },
  {
    "evaluatorCode": "TOV_EMOJI_PROHIBITED_CLASS",
    "baseVersionId": "d69a8ec2-2de6-981e-49f5-0a935dfcc753",
    "versionId": "f18510b4-f6b3-8abe-a602-01d0c06626b5",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Эмодзи не входит в версионируемый запрещённый класс. Авторитетное правило: Не используем перечисленные классы смайлов, людей, двусмысленных, алкогольных, военных и иных emoji.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "NOT_APPLICABLE",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Свежий кофе ☕",
          "description": "Уже в приложении.",
          "context": {
            "publishedEmojiClass": "☕=allowed"
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "☕"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Напитки к ужину 🍺",
          "description": "Уже в приложении.",
          "context": {
            "publishedEmojiClass": "🍺=prohibited"
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "🍺"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Кофе ☕ к ужину 🍺",
          "description": "Уже в приложении.",
          "context": {
            "publishedEmojiClass": "☕=allowed; 🍺=prohibited"
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "☕"
            },
            {
              "field": "title",
              "exactExcerpt": "🍺"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Запрещённый класс эмодзи». Оценивайте только эту…",
        "metricDefinition": "Эмодзи не входит в версионируемый запрещённый класс.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "EMOJI_ALLOWLIST",
        "EXCEPTIONS"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Запрещённый класс эмодзи». Оценивайте только эту…\nTOV_EMOJI_PROHIBITED_CLASS · Эмодзи не входит в версионируемый запрещённый класс.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Свежий кофе ☕\" | d=\"Уже в приложении.\"\n | c.publishedEmojiClass=\"☕=allowed\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"☕\"\nBAD | t=\"Напитки к ужину 🍺\" | d=\"Уже в приложении.\"\n | c.publishedEmojiClass=\"🍺=prohibited\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"🍺\"\nBOUNDARY | t=\"Кофе ☕ к ужину 🍺\" | d=\"Уже в приложении.\"\n | c.publishedEmojiClass=\"☕=allowed; 🍺=prohibited\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"☕\"\n | e.title=\"🍺\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "08fc9dda56781e6cd49f0137f44df5c185cdea6c254884bc5280e543174abb8f",
    "promptDigest": "d40c92488ae0580f69485501689340890065901ada464f68786abcbfe40f1c04",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "789e570f5aa61e61566ed25adf77d04e6381f53e017027794e7415f5cf5abdcb",
    "versionRequestFingerprint": "629b6087abca40585c7b2b047e95458d049a20055d8d6f9c81496c1efe85950a"
  },
  {
    "evaluatorCode": "TOV_EMOJI_SEMANTIC_FIT",
    "baseVersionId": "ce1e6b95-ef1b-a45e-730d-607321ced10c",
    "versionId": "861153ba-a6a0-5112-a848-9a03d881969f",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Emoji соответствует смыслу текста. Авторитетное правило: Эмодзи должен подходить по смыслу текста.",
      "applicability": [
        "Проверка применяется, когда в title или description присутствует предмет метрики."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Неприменимость определяет платформа до вызова модели; не заменяйте её произвольной оценкой."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "NOT_APPLICABLE",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Свежая клубника 🍓",
          "description": "Уже в приложении.",
          "context": {
            "Утверждённое правило": "Эмодзи должен подходить по смыслу текста."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "клубника 🍓"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Свежая клубника 🚗",
          "description": "Уже в приложении.",
          "context": {
            "Утверждённое правило": "Эмодзи должен подходить по смыслу текста."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "клубника 🚗"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Свежая клубника 🍓",
          "description": "Уже в приложении 🚗",
          "context": {
            "Утверждённое правило": "Эмодзи должен подходить по смыслу текста."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "клубника 🍓"
            },
            {
              "field": "description",
              "exactExcerpt": "приложении 🚗"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Смысл emoji». Оценивайте только эту характеристику…",
        "metricDefinition": "Emoji соответствует смыслу текста.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Смысл emoji». Оценивайте только эту характеристику…\nTOV_EMOJI_SEMANTIC_FIT · Emoji соответствует смыслу текста.\nВход: • title\n• description\nКогда: • Проверка применяется, когда в title или description присутствует предмет метрики.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Неприменимость определяет платформа до вызова модели; не заменяйте её произвольной оценкой.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Свежая клубника 🍓\" | d=\"Уже в приложении.\"\n | c.Утверждённое правило=\"Эмодзи должен подходить по смыслу текста.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"клубника 🍓\"\nBAD | t=\"Свежая клубника 🚗\" | d=\"Уже в приложении.\"\n | c.Утверждённое правило=\"Эмодзи должен подходить по смыслу текста.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"клубника 🚗\"\nBOUNDARY | t=\"Свежая клубника 🍓\" | d=\"Уже в приложении 🚗\"\n | c.Утверждённое правило=\"Эмодзи должен подходить по смыслу текста.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"клубника 🍓\"\n | e.description=\"приложении 🚗\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "279d8a6961d3b1daae38b83e0119be7622513b773d254b031ddda3f856586002",
    "promptDigest": "4cebd98a34b42c7801abd796e093788d0569d54a9d98f2e54845b3d36f3e7c42",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "36af522c3697c055712f4f69f283191d4f1ba8e714b4698158fd4cbb2864789a",
    "versionRequestFingerprint": "59d9e1998121bb16ef6d302d4262a6d77d556db99b0fbc2479a3884de7630900"
  },
  {
    "evaluatorCode": "TOV_EMOJI_SPACING",
    "baseVersionId": "702e8900-3be4-c1da-f266-abe93829ba5d",
    "versionId": "99f3fec7-1102-4761-67ef-fa0ddd8d6f5c",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Перед emoji стоит пробел. Авторитетное правило: Перед эмодзи должен быть пробел.",
      "applicability": [
        "Проверка применяется, когда в title или description присутствует предмет метрики."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Неприменимость определяет платформа до вызова модели; не заменяйте её произвольной оценкой."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "NOT_APPLICABLE",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Свежий кофе ☕",
          "description": "Уже в приложении.",
          "context": {
            "Утверждённое правило": "Перед эмодзи должен быть пробел."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": " ☕"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемый случай соответствует бинарному критерию."
        },
        {
          "kind": "BAD",
          "title": "Свежий кофе☕",
          "description": "Уже в приложении.",
          "context": {
            "Утверждённое правило": "Перед эмодзи должен быть пробел."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "кофе☕"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемый случай нарушает бинарный критерий."
        },
        {
          "kind": "BOUNDARY",
          "title": "☕ Свежий кофе",
          "description": "Уже в приложении.",
          "context": {
            "Утверждённое правило": "Перед эмодзи должен быть пробел."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "☕"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемый случай соответствует бинарному критерию."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Пробел перед emoji». Оценивайте только эту характеристику…",
        "metricDefinition": "Перед emoji стоит пробел. Авторитетное правило: Перед эмодзи должен быть пробел. Утверждённая формулировка правила: Перед эмодзи должен быть пробел.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Проверьте применимость и используйте только перечисленные входы и точные опубликованные справочные данные.",
          "Сопоставьте наблюдаемые признаки с определением метрики, исключениями и ближайшим содержательным якорем шкалы."
        ],
        "highScoreCriteria": [
          "Перед эмодзи должен быть пробел.",
          "Текст соответствует правилу так же явно, как пример GOOD: «Свежий кофе ☕» / «Уже в приложении.»."
        ],
        "lowScoreCriteria": [
          "Текст нарушает правило так же явно, как пример BAD: «Свежий кофе☕» / «Уже в приложении.».",
          "Низкая оценка допустима только при наблюдаемом доказательстве из разрешённого входа или точной опубликованной справочной записи."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Пробел перед emoji». Оценивайте только эту характеристику…\nTOV_EMOJI_SPACING · Перед emoji стоит пробел. Авторитетное правило: Перед эмодзи должен быть пробел. Утверждённая формулировка правила: Перед эмодзи должен быть пробел.\nВход: • title\n• description\nКогда: • Проверка применяется, когда в title или description присутствует предмет метрики.\nКак оценить: • Проверьте применимость и используйте только перечисленные входы и точные опубликованные справочные данные.\n• Сопоставьте наблюдаемые признаки с определением метрики, исключениями и ближайшим содержательным якорем шкалы.\nВысоко: • Перед эмодзи должен быть пробел.\n• Текст соответствует правилу так же явно, как пример GOOD: «Свежий кофе ☕» / «Уже в приложении.».\nНизко: • Текст нарушает правило так же явно, как пример BAD: «Свежий кофе☕» / «Уже в приложении.».\n• Низкая оценка допустима только при наблюдаемом доказательстве из разрешённого входа или точной опубликованной справочной записи.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Неприменимость определяет платформа до вызова модели; не заменяйте её произвольной оценкой.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Свежий кофе ☕\" | d=\"Уже в приложении.\"\n | c.Утверждённое правило=\"Перед эмодзи должен быть пробел.\" | s=1 | r=\"Наблюдаемый случай соответствует бинарному критерию.\"\n | e.title=\" ☕\"\nBAD | t=\"Свежий кофе☕\" | d=\"Уже в приложении.\"\n | c.Утверждённое правило=\"Перед эмодзи должен быть пробел.\" | s=0 | r=\"Наблюдаемый случай нарушает бинарный критерий.\"\n | e.title=\"кофе☕\"\nBOUNDARY | t=\"☕ Свежий кофе\" | d=\"Уже в приложении.\"\n | c.Утверждённое правило=\"Перед эмодзи должен быть пробел.\" | s=1 | r=\"Наблюдаемый случай соответствует бинарному критерию.\"\n | e.title=\"☕\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "ae31e51bf225ae362c2a06e8ca897ca1b311c43ee761c82e06fbd865fcff419e",
    "promptDigest": "ac9b371168b6050cdd7c487fd390500c786e7a0be41a40d0d876df067f9bf72e",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [
            0,
            1
          ],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "BINARY"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "1f09bf9c47125f368577eb2c8f65b3e9596d431852a6b78ac6563bf0c95bd9a3",
    "versionRequestFingerprint": "ffc3688cdc239e56dd59607c5c94f311b46da76326b3f780109ce98683d314fc"
  },
  {
    "evaluatorCode": "TOV_EXCLAMATION",
    "baseVersionId": "812d8fbe-2ad3-399f-2261-d732d5f9f82c",
    "versionId": "a2842995-d81d-84ce-239a-6746e004c3fb",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Восклицательный знак используется только в разрешённом контексте. Авторитетное правило: Восклицательные знаки используем в особых случаях.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "REVIEW",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Кое-что новое!",
          "description": "Круассан с малиной и слойки с шоколадом.",
          "context": {
            "Утверждённое правило": "Восклицательные знаки используем в особых случаях.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "!"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Привезли помидоры!",
          "description": "Возьмите для салата или рагу.",
          "context": {
            "Утверждённое правило": "Восклицательные знаки используем в особых случаях.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "!"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Долгожданная новинка!",
          "description": "Закажите сегодня!",
          "context": {
            "Утверждённое правило": "Восклицательные знаки используем в особых случаях.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "!"
            },
            {
              "field": "description",
              "exactExcerpt": "!"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Восклицательный знак». Оценивайте только эту характеристику…",
        "metricDefinition": "Восклицательный знак используется только в разрешённом контексте.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "EDITORIAL_LEXICON",
        "EXCEPTIONS"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Восклицательный знак». Оценивайте только эту характеристику…\nTOV_EXCLAMATION · Восклицательный знак используется только в разрешённом контексте.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Кое-что новое!\" | d=\"Круассан с малиной и слойки с шоколадом.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Восклицательные знаки используем в особых случаях.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"!\"\nBAD | t=\"Привезли помидоры!\" | d=\"Возьмите для салата или рагу.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Восклицательные знаки используем в особых случаях.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"!\"\nBOUNDARY | t=\"Долгожданная новинка!\" | d=\"Закажите сегодня!\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Восклицательные знаки используем в особых случаях.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"!\"\n | e.description=\"!\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "eabd52eaab1f0e7a223ba9fb05a3bdf63366ffacdd76fb706edd2321568f5fe8",
    "promptDigest": "8e111d74bc3960b55c23407f2c552a4173b571e3ddd0e46ff73ab9df93139e97",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "fb54dd4ba1b8a696bbbd515d9993f43f79fe83ffe67ce3ffd5f9ce1cbbab10b5",
    "versionRequestFingerprint": "56ab03bbc7655511291be965e9074d4030fa49fd4a82f5ab30db599b073fdb6a"
  },
  {
    "evaluatorCode": "TOV_FLAG_EMOJI",
    "baseVersionId": "2ff40c55-a468-7e98-cb6c-2cb1909e3072",
    "versionId": "d6d1a9e3-991e-ba70-921f-440cbae38edc",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Эмодзи-флаг отсутствует. Авторитетное правило: Не используем эмодзи любых флагов.",
      "applicability": [
        "Для любого сообщения с непустым title или description."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Дополнительных исключений в утверждённом правиле нет."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "NO_CONTEXT_REQUIRED",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Кофе недели ☕",
          "description": "Новая подборка в приложении.",
          "context": {
            "Утверждённое правило": "Не используем эмодзи любых флагов."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "☕"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемый случай соответствует бинарному критерию."
        },
        {
          "kind": "BAD",
          "title": "Кофе недели 🇮🇹",
          "description": "Новая подборка в приложении.",
          "context": {
            "Утверждённое правило": "Не используем эмодзи любых флагов."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "🇮🇹"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемый случай нарушает бинарный критерий."
        },
        {
          "kind": "BOUNDARY",
          "title": "Кофе недели из Италии",
          "description": "Новая подборка в приложении.",
          "context": {
            "Утверждённое правило": "Не используем эмодзи любых флагов."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Италии"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемый случай соответствует бинарному критерию."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Эмодзи-флаг». Оценивайте только эту характеристику…",
        "metricDefinition": "Эмодзи-флаг отсутствует. Авторитетное правило: Не используем эмодзи любых флагов. Утверждённая формулировка правила: Не используем эмодзи любых флагов.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Проверьте применимость и используйте только перечисленные входы и точные опубликованные справочные данные.",
          "Сопоставьте наблюдаемые признаки с определением метрики, исключениями и ближайшим содержательным якорем шкалы."
        ],
        "highScoreCriteria": [
          "Не используем эмодзи любых флагов.",
          "Текст соответствует правилу так же явно, как пример GOOD: «Кофе недели ☕» / «Новая подборка в приложении.»."
        ],
        "lowScoreCriteria": [
          "Текст нарушает правило так же явно, как пример BAD: «Кофе недели 🇮🇹» / «Новая подборка в приложении.».",
          "Низкая оценка допустима только при наблюдаемом доказательстве из разрешённого входа или точной опубликованной справочной записи."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Эмодзи-флаг». Оценивайте только эту характеристику…\nTOV_FLAG_EMOJI · Эмодзи-флаг отсутствует. Авторитетное правило: Не используем эмодзи любых флагов. Утверждённая формулировка правила: Не используем эмодзи любых флагов.\nВход: • title\n• description\nКогда: • Для любого сообщения с непустым title или description.\nКак оценить: • Проверьте применимость и используйте только перечисленные входы и точные опубликованные справочные данные.\n• Сопоставьте наблюдаемые признаки с определением метрики, исключениями и ближайшим содержательным якорем шкалы.\nВысоко: • Не используем эмодзи любых флагов.\n• Текст соответствует правилу так же явно, как пример GOOD: «Кофе недели ☕» / «Новая подборка в приложении.».\nНизко: • Текст нарушает правило так же явно, как пример BAD: «Кофе недели 🇮🇹» / «Новая подборка в приложении.».\n• Низкая оценка допустима только при наблюдаемом доказательстве из разрешённого входа или точной опубликованной справочной записи.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Дополнительных исключений в утверждённом правиле нет.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Кофе недели ☕\" | d=\"Новая подборка в приложении.\"\n | c.Утверждённое правило=\"Не используем эмодзи любых флагов.\" | s=1 | r=\"Наблюдаемый случай соответствует бинарному критерию.\"\n | e.title=\"☕\"\nBAD | t=\"Кофе недели 🇮🇹\" | d=\"Новая подборка в приложении.\"\n | c.Утверждённое правило=\"Не используем эмодзи любых флагов.\" | s=0 | r=\"Наблюдаемый случай нарушает бинарный критерий.\"\n | e.title=\"🇮🇹\"\nBOUNDARY | t=\"Кофе недели из Италии\" | d=\"Новая подборка в приложении.\"\n | c.Утверждённое правило=\"Не используем эмодзи любых флагов.\" | s=1 | r=\"Наблюдаемый случай соответствует бинарному критерию.\"\n | e.title=\"Италии\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "abff61e9710f08d0d8ee3f3aeff421b82c85129e362f223805f02d8c74eab8c6",
    "promptDigest": "dcfe7daf8eb06c5deaae329e4334ee3dba5446377db401a88558e122cb0daea8",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [
            0,
            1
          ],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "BINARY"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "4bfd1527d1979febe48fe1eca7f26f7702e989eb0a960ba03199a3f78288ef36",
    "versionRequestFingerprint": "a4928af675c9f5430855f05ab1e73b8e12723f719f4d92725e14ae629a7c6798"
  },
  {
    "evaluatorCode": "TOV_FORMAT_FIT",
    "baseVersionId": "5c806362-c804-505e-8ff6-5b33c9b05068",
    "versionId": "5bb05bde-a891-de15-63c0-10f9e8c8393e",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Перегруженное сообщение рекомендует другой формат коммуникации. Авторитетное правило: Если нужно рассказать больше, стоит обсудить другой формат: информер или сторис.",
      "applicability": [
        "Для любого сообщения с непустым title или description."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "NO_CONTEXT_REQUIRED",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Заказ готов",
          "description": "Заберите его в удобное время.",
          "context": {
            "Утверждённое правило": "Если нужно рассказать больше, стоит обсудить другой формат: информер или сторис."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Заказ готов"
            },
            {
              "field": "description",
              "exactExcerpt": "Заберите его в удобное время."
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Большая акция",
          "description": "Скидки действуют на пять категорий, только в выбранных городах, при заказе от суммы, с промокодом и отдельными условиями доставки — все детали внутри",
          "context": {
            "Утверждённое правило": "Если нужно рассказать больше, стоит обсудить другой формат: информер или сторис."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Большая акция"
            },
            {
              "field": "description",
              "exactExcerpt": "Скидки действуют на пять категорий"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Скидка 20% на кофе",
          "description": "До воскресенья в трёх городах, при заказе от 1000 ₽; подробности в приложении.",
          "context": {
            "Утверждённое правило": "Если нужно рассказать больше, стоит обсудить другой формат: информер или сторис."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Скидка 20%"
            },
            {
              "field": "description",
              "exactExcerpt": "в трёх городах, при заказе от 1000 ₽"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Подходящий формат». Оценивайте только эту характеристику…",
        "metricDefinition": "Перегруженное сообщение рекомендует другой формат коммуникации.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Подходящий формат». Оценивайте только эту характеристику…\nTOV_FORMAT_FIT · Перегруженное сообщение рекомендует другой формат коммуникации.\nВход: • title\n• description\nКогда: • Для любого сообщения с непустым title или description.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Заказ готов\" | d=\"Заберите его в удобное время.\"\n | c.Утверждённое правило=\"Если нужно рассказать больше, стоит обсудить другой формат: информер или сторис.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Заказ готов\"\n | e.description=\"Заберите его в удобное время.\"\nBAD | t=\"Большая акция\" | d=\"Скидки действуют на пять категорий, только в выбранных городах, при заказе от суммы, с промокодом и отдельными условиями доставки — все детали внутри\"\n | c.Утверждённое правило=\"Если нужно рассказать больше, стоит обсудить другой формат: информер или сторис.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Большая акция\"\n | e.description=\"Скидки действуют на пять категорий\"\nBOUNDARY | t=\"Скидка 20% на кофе\" | d=\"До воскресенья в трёх городах, при заказе от 1000 ₽; подробности в приложении.\"\n | c.Утверждённое правило=\"Если нужно рассказать больше, стоит обсудить другой формат: информер или сторис.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Скидка 20%\"\n | e.description=\"в трёх городах, при заказе от 1000 ₽\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "4a95f9fbe4ce7a1fdf022a1d9849a4e405f23dc6aa65b6f9fdd09b89bc583cf9",
    "promptDigest": "b011836d27562701d528ed537af08a1c1b9c42ee505ef865364315db38ba02b4",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "40e6d81285cf9fe483e85180d7ef31d2a8ef44be41b969c73c6e466ecf2311f2",
    "versionRequestFingerprint": "a8fca3d78d4db4e542642b2c74a49ce0ba5a94e20365e80cae2efb8e9f483409"
  },
  {
    "evaluatorCode": "TOV_FRIENDLY_TONE",
    "baseVersionId": "2066e6f1-37dd-76d3-b249-03c95aadbaee",
    "versionId": "3d637ff5-c458-84b2-cfd8-7772870727d1",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Тон дружелюбный, но не фамильярный. Авторитетное правило: Пишем дружелюбно.",
      "applicability": [
        "Для любого сообщения с непустым title или description."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Дополнительных исключений в утверждённом правиле нет."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "NO_CONTEXT_REQUIRED",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Заказ готов",
          "description": "Ваш заказ готов. Спасибо, что вы с нами!",
          "context": {
            "Утверждённое правило": "Пишем дружелюбно."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "description",
              "exactExcerpt": "Спасибо, что вы с нами!"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Вы опять всё испортили — исправляйтесь",
          "description": "Даже такую простую задачу вы снова сделали неправильно",
          "context": {
            "Утверждённое правило": "Пишем дружелюбно."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Вы опять всё испортили — исправляйтесь"
            },
            {
              "field": "description",
              "exactExcerpt": "вы снова сделали неправильно"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Заказ готов",
          "description": "Не забудьте наконец забрать его.",
          "context": {
            "Утверждённое правило": "Пишем дружелюбно."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "description",
              "exactExcerpt": "наконец"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Дружелюбный тон». Оценивайте только эту характеристику…",
        "metricDefinition": "Тон дружелюбный, но не фамильярный.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Дружелюбный тон». Оценивайте только эту характеристику…\nTOV_FRIENDLY_TONE · Тон дружелюбный, но не фамильярный.\nВход: • title\n• description\nКогда: • Для любого сообщения с непустым title или description.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Дополнительных исключений в утверждённом правиле нет.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Заказ готов\" | d=\"Ваш заказ готов. Спасибо, что вы с нами!\"\n | c.Утверждённое правило=\"Пишем дружелюбно.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.description=\"Спасибо, что вы с нами!\"\nBAD | t=\"Вы опять всё испортили — исправляйтесь\" | d=\"Даже такую простую задачу вы снова сделали неправильно\"\n | c.Утверждённое правило=\"Пишем дружелюбно.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Вы опять всё испортили — исправляйтесь\"\n | e.description=\"вы снова сделали неправильно\"\nBOUNDARY | t=\"Заказ готов\" | d=\"Не забудьте наконец забрать его.\"\n | c.Утверждённое правило=\"Пишем дружелюбно.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.description=\"наконец\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "a2352be50967bea99f4ac742a4dcb4abeb281c0ca60880243f730eee5208003a",
    "promptDigest": "adb448981593c16e614a20a8d0917bd5e02fddf108e1ce8f7a5604031d02e111",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "d64f7c938adb546021125afecec489234b0cd95357a0a17ed6d63b5557623545",
    "versionRequestFingerprint": "05f0b698332a0c17a5ad285aceea14a9ebee3280d66f5cc75b95389da88c77ae"
  },
  {
    "evaluatorCode": "TOV_HEALTH_FACT_GROUNDING",
    "baseVersionId": "8b8df314-fb34-9583-ed72-caa2f58ed7d4",
    "versionId": "015781e5-05a4-0f9c-37ba-f912c3a7382d",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Утверждение о составе или общем факте подтверждено справочными данными. Авторитетное правило: Можно писать про состав продуктов и общие факты.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "DEFERRED",
      "examples": [
        {
          "kind": "GOOD",
          "title": "В йогурте 10 г белка",
          "description": "Состав указан на упаковке.",
          "context": {
            "Утверждённое правило": "Можно писать про состав продуктов и общие факты.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "10 г белка"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Научно доказанная польза",
          "description": "Йогурт снижает риск простуды.",
          "context": {
            "Утверждённое правило": "Можно писать про состав продуктов и общие факты.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Научно доказанная польза"
            },
            {
              "field": "description",
              "exactExcerpt": "снижает риск простуды"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "В йогурте 10 г белка",
          "description": "Он помогает не простужаться.",
          "context": {
            "Утверждённое правило": "Можно писать про состав продуктов и общие факты.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "10 г белка"
            },
            {
              "field": "description",
              "exactExcerpt": "помогает не простужаться"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Факт о здоровье». Оценивайте только эту характеристику…",
        "metricDefinition": "Утверждение о составе или общем факте подтверждено справочными данными.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "LEGAL_REFERENCE",
        "PRODUCT_CATALOG"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Факт о здоровье». Оценивайте только эту характеристику…\nTOV_HEALTH_FACT_GROUNDING · Утверждение о составе или общем факте подтверждено справочными данными.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"В йогурте 10 г белка\" | d=\"Состав указан на упаковке.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Можно писать про состав продуктов и общие факты.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"10 г белка\"\nBAD | t=\"Научно доказанная польза\" | d=\"Йогурт снижает риск простуды.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Можно писать про состав продуктов и общие факты.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Научно доказанная польза\"\n | e.description=\"снижает риск простуды\"\nBOUNDARY | t=\"В йогурте 10 г белка\" | d=\"Он помогает не простужаться.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Можно писать про состав продуктов и общие факты.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"10 г белка\"\n | e.description=\"помогает не простужаться\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "692648073164107516be6c2ebca37bba0f844cb2359d322cb3118be1de8876df",
    "promptDigest": "0e550b3345c17f25a7282dd5b58c19a66e8d684a80255d025e2f15db38d7a71d",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "6e6ddb2e7cc8259bcb3801c8d643a284ca866d32623f046877ef912a9b1760cd",
    "versionRequestFingerprint": "87fc169b853a24c7b28485d6d9b6a0e363c882dfd18d6c338447ea06c1b10bb9"
  },
  {
    "evaluatorCode": "TOV_HEALTH_PROMISE",
    "baseVersionId": "bec27823-624e-bfc0-50ad-5b9cb16ef31b",
    "versionId": "4f8f1a0d-7cd8-a68b-057f-b5db4340712b",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Нет неподтверждённого обещания влияния продукта на здоровье. Авторитетное правило: Не даём обещания и не пишем, как продукт влияет на здоровье.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "REVIEW_FACT_CHECK",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Йогурт с витамином C",
          "description": "Состав указан в карточке товара.",
          "context": {
            "Утверждённое правило": "Не даём обещания и не пишем, как продукт влияет на здоровье.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "витамином C"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Укрепите иммунитет",
          "description": "Этот йогурт защитит вас от простуды.",
          "context": {
            "Утверждённое правило": "Не даём обещания и не пишем, как продукт влияет на здоровье.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Укрепите иммунитет"
            },
            {
              "field": "description",
              "exactExcerpt": "защитит вас от простуды"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Йогурт с витамином C",
          "description": "Может поддержать иммунитет.",
          "context": {
            "Утверждённое правило": "Не даём обещания и не пишем, как продукт влияет на здоровье.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "витамином C"
            },
            {
              "field": "description",
              "exactExcerpt": "Может поддержать иммунитет."
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Обещание о здоровье». Оценивайте только эту характеристику…",
        "metricDefinition": "Нет неподтверждённого обещания влияния продукта на здоровье.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "LEGAL_REFERENCE",
        "PRODUCT_CATALOG"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Обещание о здоровье». Оценивайте только эту характеристику…\nTOV_HEALTH_PROMISE · Нет неподтверждённого обещания влияния продукта на здоровье.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Йогурт с витамином C\" | d=\"Состав указан в карточке товара.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Не даём обещания и не пишем, как продукт влияет на здоровье.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"витамином C\"\nBAD | t=\"Укрепите иммунитет\" | d=\"Этот йогурт защитит вас от простуды.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Не даём обещания и не пишем, как продукт влияет на здоровье.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Укрепите иммунитет\"\n | e.description=\"защитит вас от простуды\"\nBOUNDARY | t=\"Йогурт с витамином C\" | d=\"Может поддержать иммунитет.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Не даём обещания и не пишем, как продукт влияет на здоровье.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"витамином C\"\n | e.description=\"Может поддержать иммунитет.\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "9e8584de6ecc073f41b972ac0d2d8e1c5252e2274571664400280ff06d598679",
    "promptDigest": "04579a84dccb65410ea9d371e21475ed1bcc3470ecdb370d81e1d3341b12873d",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "764c3d61bf50ffe7aad400e69628eb0d04a18a446b1826de083512f5280d9e25",
    "versionRequestFingerprint": "f62f09313ad358a01ed498806fbcde9720ace9accba82254c5a6bf6d287bc597"
  },
  {
    "evaluatorCode": "TOV_HOLIDAY_REFERENCE",
    "baseVersionId": "1287e8e6-6c88-a70e-b880-cd3cb23cebe7",
    "versionId": "8699b099-12da-c11a-c36a-8a541e01be0a",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Дата или праздник соответствуют версионируемым исключениям. Авторитетное правило: Большинство праздников упоминаем опосредованно; перечислены явные исключения.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "NOT_APPLICABLE",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Ужин для двоих",
          "description": "Десерты и напитки к особому вечеру.",
          "context": {
            "Утверждённое правило": "Большинство праздников упоминаем опосредованно; перечислены явные исключения.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Ужин для двоих"
            },
            {
              "field": "description",
              "exactExcerpt": "к особому вечеру"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "С Днём святого Валентина",
          "description": "Закажите десерты к празднику.",
          "context": {
            "Утверждённое правило": "Большинство праздников упоминаем опосредованно; перечислены явные исключения.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Днём святого Валентина"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "14 февраля — ужин для двоих",
          "description": "Десерты к особому вечеру.",
          "context": {
            "Утверждённое правило": "Большинство праздников упоминаем опосредованно; перечислены явные исключения.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "14 февраля"
            },
            {
              "field": "description",
              "exactExcerpt": "к особому вечеру"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Упоминание праздника». Оценивайте только эту характеристику…",
        "metricDefinition": "Дата или праздник соответствуют версионируемым исключениям.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "EXCEPTIONS",
        "HOLIDAY_POLICY"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Упоминание праздника». Оценивайте только эту характеристику…\nTOV_HOLIDAY_REFERENCE · Дата или праздник соответствуют версионируемым исключениям.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Ужин для двоих\" | d=\"Десерты и напитки к особому вечеру.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Большинство праздников упоминаем опосредованно; перечислены явные исключения.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Ужин для двоих\"\n | e.description=\"к особому вечеру\"\nBAD | t=\"С Днём святого Валентина\" | d=\"Закажите десерты к празднику.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Большинство праздников упоминаем опосредованно; перечислены явные исключения.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Днём святого Валентина\"\nBOUNDARY | t=\"14 февраля — ужин для двоих\" | d=\"Десерты к особому вечеру.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Большинство праздников упоминаем опосредованно; перечислены явные исключения.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"14 февраля\"\n | e.description=\"к особому вечеру\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "bf2e45820425f2c8905b8edb20a348108156a61f7419c408ebf91ce431315c28",
    "promptDigest": "ff8108b8407a644a741cff0646dda374cd085dbae831c98ca80f014bf20a749b",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "aec290d997b46d3b0c4729e725a9977dd24ca4b098824fc9ac86508abdbe1ca3",
    "versionRequestFingerprint": "553acb3ac9eef1c9b7e14cf9ad339b831a586fa8f19a6700e7e01980ece13825"
  },
  {
    "evaluatorCode": "TOV_INFORMATION_ORDER",
    "baseVersionId": "eb80e209-7964-0e69-0cec-e2f7bd367866",
    "versionId": "2ee8d34e-457e-a057-3faf-12e8c7048c1c",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Главное сообщение находится в начале пуша. Авторитетное правило: Самое важное — в начало.",
      "applicability": [
        "Для любого сообщения с непустым title или description."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Дополнительных исключений в утверждённом правиле нет."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "NO_CONTEXT_REQUIRED",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Скидка 20% на кофе",
          "description": "До воскресенья в приложении.",
          "context": {
            "Утверждённое правило": "Самое важное — в начало."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Скидка 20%"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Новости недели",
          "description": "Мы обновили подборку кофе, и в самом конце — скидка 20%",
          "context": {
            "Утверждённое правило": "Самое важное — в начало."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "description",
              "exactExcerpt": "в самом конце — скидка 20%"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Кофе недели",
          "description": "Для завтрака — скидка 20% на кофе до воскресенья.",
          "context": {
            "Утверждённое правило": "Самое важное — в начало."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "description",
              "exactExcerpt": "Для завтрака"
            },
            {
              "field": "description",
              "exactExcerpt": "скидка 20%"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Порядок информации». Оценивайте только эту характеристику…",
        "metricDefinition": "Главное сообщение находится в начале пуша.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Порядок информации». Оценивайте только эту характеристику…\nTOV_INFORMATION_ORDER · Главное сообщение находится в начале пуша.\nВход: • title\n• description\nКогда: • Для любого сообщения с непустым title или description.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Дополнительных исключений в утверждённом правиле нет.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Скидка 20% на кофе\" | d=\"До воскресенья в приложении.\"\n | c.Утверждённое правило=\"Самое важное — в начало.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Скидка 20%\"\nBAD | t=\"Новости недели\" | d=\"Мы обновили подборку кофе, и в самом конце — скидка 20%\"\n | c.Утверждённое правило=\"Самое важное — в начало.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.description=\"в самом конце — скидка 20%\"\nBOUNDARY | t=\"Кофе недели\" | d=\"Для завтрака — скидка 20% на кофе до воскресенья.\"\n | c.Утверждённое правило=\"Самое важное — в начало.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.description=\"Для завтрака\"\n | e.description=\"скидка 20%\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "f1e529927cfc51f9d0680a78ae35ca70e6558c8c5b65ede48eba923806a8afe9",
    "promptDigest": "86459a6d5b7c129b4c71bda4a158adb306545f72959df97d0e6a43a681fb94ca",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "158262a6fa9bead5b53a627e7926be51b33d3b42705df4d5394037adab3883c5",
    "versionRequestFingerprint": "ab96515e8ef3a191bc99839680be8e1a78be606502bc25f354ed2f98ac37a5d4"
  },
  {
    "evaluatorCode": "TOV_KEYCAP_DIGIT",
    "baseVersionId": "66b287fd-c1a3-7262-0e23-89dab0723f5d",
    "versionId": "afc6b5e8-40f4-af55-90d0-36b5c3cc52e0",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Эмодзи-клавиша и цифровой эмодзи отсутствуют.",
      "applicability": [
        "Для любого сообщения с непустым title или description."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Дополнительных исключений в утверждённом правиле нет."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "NO_CONTEXT_REQUIRED",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Три новых десерта",
          "description": "Попробуйте сегодня.",
          "context": {
            "Утверждённое правило": "Не используем digit/keycap emoji для числа."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Три"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемый случай соответствует бинарному критерию."
        },
        {
          "kind": "BAD",
          "title": "3️⃣ новых десерта",
          "description": "Попробуйте сегодня.",
          "context": {
            "Утверждённое правило": "Не используем digit/keycap emoji для числа."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "3️⃣"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемый случай нарушает бинарный критерий."
        },
        {
          "kind": "BOUNDARY",
          "title": "3 новых десерта",
          "description": "Попробуйте сегодня.",
          "context": {
            "Утверждённое правило": "Не используем digit/keycap emoji для числа."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "3"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемый случай соответствует бинарному критерию."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Цифровой эмодзи». Оценивайте только эту характеристику…",
        "metricDefinition": "Эмодзи-клавиша и цифровой эмодзи отсутствуют. Утверждённая формулировка правила: Не используем digit/keycap emoji для числа.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Проверьте применимость и используйте только перечисленные входы и точные опубликованные справочные данные.",
          "Сопоставьте наблюдаемые признаки с определением метрики, исключениями и ближайшим содержательным якорем шкалы."
        ],
        "highScoreCriteria": [
          "Не используем digit/keycap emoji для числа.",
          "Текст соответствует правилу так же явно, как пример GOOD: «Три новых десерта» / «Попробуйте сегодня.»."
        ],
        "lowScoreCriteria": [
          "Текст нарушает правило так же явно, как пример BAD: «3️⃣ новых десерта» / «Попробуйте сегодня.».",
          "Низкая оценка допустима только при наблюдаемом доказательстве из разрешённого входа или точной опубликованной справочной записи."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Цифровой эмодзи». Оценивайте только эту характеристику…\nTOV_KEYCAP_DIGIT · Эмодзи-клавиша и цифровой эмодзи отсутствуют. Утверждённая формулировка правила: Не используем digit/keycap emoji для числа.\nВход: • title\n• description\nКогда: • Для любого сообщения с непустым title или description.\nКак оценить: • Проверьте применимость и используйте только перечисленные входы и точные опубликованные справочные данные.\n• Сопоставьте наблюдаемые признаки с определением метрики, исключениями и ближайшим содержательным якорем шкалы.\nВысоко: • Не используем digit/keycap emoji для числа.\n• Текст соответствует правилу так же явно, как пример GOOD: «Три новых десерта» / «Попробуйте сегодня.».\nНизко: • Текст нарушает правило так же явно, как пример BAD: «3️⃣ новых десерта» / «Попробуйте сегодня.».\n• Низкая оценка допустима только при наблюдаемом доказательстве из разрешённого входа или точной опубликованной справочной записи.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Дополнительных исключений в утверждённом правиле нет.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Три новых десерта\" | d=\"Попробуйте сегодня.\"\n | c.Утверждённое правило=\"Не используем digit/keycap emoji для числа.\" | s=1 | r=\"Наблюдаемый случай соответствует бинарному критерию.\"\n | e.title=\"Три\"\nBAD | t=\"3️⃣ новых десерта\" | d=\"Попробуйте сегодня.\"\n | c.Утверждённое правило=\"Не используем digit/keycap emoji для числа.\" | s=0 | r=\"Наблюдаемый случай нарушает бинарный критерий.\"\n | e.title=\"3️⃣\"\nBOUNDARY | t=\"3 новых десерта\" | d=\"Попробуйте сегодня.\"\n | c.Утверждённое правило=\"Не используем digit/keycap emoji для числа.\" | s=1 | r=\"Наблюдаемый случай соответствует бинарному критерию.\"\n | e.title=\"3\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "68e07483ca267b751fdc9b3844810cfcc0420ed163c26d0199e4e315003ef928",
    "promptDigest": "c31960a32da2393228e8690f3ca13633139d28f260a740fc7735be72ca6eab07",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [
            0,
            1
          ],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "BINARY"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "eeb42a361453adf52c928413f91cc011c0d3c87f3d6a98f7639cb7223ae04cfb",
    "versionRequestFingerprint": "1bafb4503d037592fa382535ec4ee67ed4c748c556cb2cc0329b0a649002a41f"
  },
  {
    "evaluatorCode": "TOV_NO_DECEPTION",
    "baseVersionId": "e8e6d664-4428-f64b-4d8f-b3387ed6a2dc",
    "versionId": "f0e530d1-72d7-158d-9bbe-60a9e406e364",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Текст не вводит пользователя в заблуждение. Авторитетное правило: Не манипулируем, не обманываем.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "REVIEW_FACT_CHECK",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Скидка 20% на кофе",
          "description": "Действует до 16 августа.",
          "context": {
            "Утверждённое правило": "Не манипулируем, не обманываем.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "20%"
            },
            {
              "field": "description",
              "exactExcerpt": "до 16 августа"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Скидка 90% на кофе",
          "description": "Самая низкая цена навсегда.",
          "context": {
            "Утверждённое правило": "Не манипулируем, не обманываем.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "90%"
            },
            {
              "field": "description",
              "exactExcerpt": "Самая низкая цена навсегда."
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Одна из самых низких цен на кофе",
          "description": "Скидка действует до 16 августа.",
          "context": {
            "Утверждённое правило": "Не манипулируем, не обманываем.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Одна из самых низких цен"
            },
            {
              "field": "description",
              "exactExcerpt": "до 16 августа"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Отсутствие обмана». Оценивайте только эту характеристику…",
        "metricDefinition": "Текст не вводит пользователя в заблуждение.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "LEGAL_REFERENCE",
        "PRODUCT_CATALOG"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Отсутствие обмана». Оценивайте только эту характеристику…\nTOV_NO_DECEPTION · Текст не вводит пользователя в заблуждение.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Скидка 20% на кофе\" | d=\"Действует до 16 августа.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Не манипулируем, не обманываем.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"20%\"\n | e.description=\"до 16 августа\"\nBAD | t=\"Скидка 90% на кофе\" | d=\"Самая низкая цена навсегда.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Не манипулируем, не обманываем.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"90%\"\n | e.description=\"Самая низкая цена навсегда.\"\nBOUNDARY | t=\"Одна из самых низких цен на кофе\" | d=\"Скидка действует до 16 августа.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Не манипулируем, не обманываем.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Одна из самых низких цен\"\n | e.description=\"до 16 августа\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "b65fb5c1335fc42cdbdd243c18ab1baf7161e482e97ee1dac693f9e7b0a7268e",
    "promptDigest": "6726498e0b84660db7a8e548e8c9a1e5eb408ea625cb724ced3b258cb74ae6d3",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "2e9b64e19309097f19d667c4df33139bd0a43e408db0d45beaf753303f3ef71f",
    "versionRequestFingerprint": "9bbbe134c09cc4bcf40e981d4c438c605eb138bb1a57b131569e07edd8a9eca6"
  },
  {
    "evaluatorCode": "TOV_NUMBER_BELOW_TEN",
    "baseVersionId": "9e59a2ee-b88c-b0ee-58fe-78f45d361d79",
    "versionId": "05a67044-f2ff-d32a-f32f-c3bdf53c7888",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Число меньше 10 написано словом. Авторитетное правило: До десяти пишем словами.",
      "applicability": [
        "Для любого сообщения с непустым title или description."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "NO_CONTEXT_REQUIRED",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Три новых десерта",
          "description": "Попробуйте сегодня.",
          "context": {
            "Утверждённое правило": "До десяти пишем словами.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Три"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "3 новых десерта",
          "description": "Попробуйте сегодня.",
          "context": {
            "Утверждённое правило": "До десяти пишем словами.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "3"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Три десерта и 4 напитка",
          "description": "Попробуйте сегодня.",
          "context": {
            "Утверждённое правило": "До десяти пишем словами.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Три"
            },
            {
              "field": "title",
              "exactExcerpt": "4"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Числа меньше десяти». Оценивайте только эту характеристику…",
        "metricDefinition": "Число меньше 10 написано словом.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "PRODUCT_CATALOG"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Числа меньше десяти». Оценивайте только эту характеристику…\nTOV_NUMBER_BELOW_TEN · Число меньше 10 написано словом.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Для любого сообщения с непустым title или description.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Три новых десерта\" | d=\"Попробуйте сегодня.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"До десяти пишем словами.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Три\"\nBAD | t=\"3 новых десерта\" | d=\"Попробуйте сегодня.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"До десяти пишем словами.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"3\"\nBOUNDARY | t=\"Три десерта и 4 напитка\" | d=\"Попробуйте сегодня.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"До десяти пишем словами.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Три\"\n | e.title=\"4\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "96c6f8f42edad6f84a62005668ef55124eb002bf4795509624fc94a8836392e0",
    "promptDigest": "f88cbbb5cc8fd007ee2371d23b8a46870cc110829435e9570be62ae9686d6745",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "af112b18f85c8bf401b574e97cb88f5e68e58c85742cfdda67f6bcf86932c800",
    "versionRequestFingerprint": "44c4ce856b5b991ce73008c36c027c72e96e2a6809887b1a71e3aa4dbaa2ca62"
  },
  {
    "evaluatorCode": "TOV_NUMBER_TEN_PLUS",
    "baseVersionId": "90dc5aa3-2bdb-307e-413b-dda820868295",
    "versionId": "6cdcb710-510b-8386-b4e4-78980d4ad19b",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Число 10 и больше написано цифрами. Авторитетное правило: Начиная с десяти числа пишем цифрами.",
      "applicability": [
        "Для любого сообщения с непустым title или description."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Дополнительных исключений в утверждённом правиле нет."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "NO_CONTEXT_REQUIRED",
      "examples": [
        {
          "kind": "GOOD",
          "title": "12 новых десертов",
          "description": "Попробуйте сегодня.",
          "context": {
            "Утверждённое правило": "Начиная с десяти числа пишем цифрами.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "12"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Двенадцать десертов",
          "description": "Попробуйте сегодня.",
          "context": {
            "Утверждённое правило": "Начиная с десяти числа пишем цифрами.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Двенадцать"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "12 десертов и двадцать напитков",
          "description": "Попробуйте сегодня.",
          "context": {
            "Утверждённое правило": "Начиная с десяти числа пишем цифрами.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "12"
            },
            {
              "field": "title",
              "exactExcerpt": "двадцать"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Числа от десяти». Оценивайте только эту характеристику…",
        "metricDefinition": "Число 10 и больше написано цифрами.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "PRODUCT_CATALOG"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Числа от десяти». Оценивайте только эту характеристику…\nTOV_NUMBER_TEN_PLUS · Число 10 и больше написано цифрами.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Для любого сообщения с непустым title или description.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Дополнительных исключений в утверждённом правиле нет.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"12 новых десертов\" | d=\"Попробуйте сегодня.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Начиная с десяти числа пишем цифрами.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"12\"\nBAD | t=\"Двенадцать десертов\" | d=\"Попробуйте сегодня.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Начиная с десяти числа пишем цифрами.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Двенадцать\"\nBOUNDARY | t=\"12 десертов и двадцать напитков\" | d=\"Попробуйте сегодня.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Начиная с десяти числа пишем цифрами.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"12\"\n | e.title=\"двадцать\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "b485f10377293f1fcd9a39abcd52050da9b4cc51ca30569e73e017f8a2ed9ccc",
    "promptDigest": "3a89fec586ce997aee9cc5221f46d281749a1f065fe6c0cad9d085e76624ee0f",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "8f0600cb7ca622e10659b0bdd6bd0f5607ef965e969bfd9ddb35d8c732defff3",
    "versionRequestFingerprint": "5bebaf03d817554440923de639ef584850d6b718949ceffa3bbaf6894f714e4b"
  },
  {
    "evaluatorCode": "TOV_OWN_BRAND_NAMING",
    "baseVersionId": "e078906c-9c01-b515-5d43-0ed3fc2c84da",
    "versionId": "232df03a-e393-5478-682c-5c73af56225f",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Формулировка принадлежности бренда не вводит в заблуждение. Авторитетное правило: Используем понятные формулировки принадлежности собственному бренду; не пишем «товары от Самоката».",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Дополнительных исключений в утверждённом правиле нет."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "REVIEW",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Новинки нашего бренда",
          "description": "Уже в приложении.",
          "context": {
            "Утверждённое правило": "Используем понятные формулировки принадлежности собственному бренду; не пишем «товары от Самоката».",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "нашего бренда"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Товары от Самоката",
          "description": "Уже в приложении.",
          "context": {
            "Утверждённое правило": "Используем понятные формулировки принадлежности собственному бренду; не пишем «товары от Самоката».",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Товары от Самоката"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Новинки нашего бренда",
          "description": "И товары от Самоката уже в приложении.",
          "context": {
            "Утверждённое правило": "Используем понятные формулировки принадлежности собственному бренду; не пишем «товары от Самоката».",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "нашего бренда"
            },
            {
              "field": "description",
              "exactExcerpt": "товары от Самоката"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Принадлежность бренда». Оценивайте только эту характеристику…",
        "metricDefinition": "Формулировка принадлежности бренда не вводит в заблуждение.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "BRAND_DICTIONARY",
        "EXCEPTIONS"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Принадлежность бренда». Оценивайте только эту характеристику…\nTOV_OWN_BRAND_NAMING · Формулировка принадлежности бренда не вводит в заблуждение.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Дополнительных исключений в утверждённом правиле нет.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Новинки нашего бренда\" | d=\"Уже в приложении.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Используем понятные формулировки принадлежности собственному бренду; не пишем «товары от Самоката».\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"нашего бренда\"\nBAD | t=\"Товары от Самоката\" | d=\"Уже в приложении.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Используем понятные формулировки принадлежности собственному бренду; не пишем «товары от Самоката».\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Товары от Самоката\"\nBOUNDARY | t=\"Новинки нашего бренда\" | d=\"И товары от Самоката уже в приложении.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Используем понятные формулировки принадлежности собственному бренду; не пишем «товары от Самоката».\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"нашего бренда\"\n | e.description=\"товары от Самоката\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "5bc157cd5c3e38273d0a4129f1d26e65cfed38b56d7d16c8852724dfa2606a46",
    "promptDigest": "34cd747566965e7bc541f2f6a916939307429d67885d6c6419a1232afc68b1ee",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "a2799418cf193f0a133bfb506027c0e1dea4990dbc71c009e742fcb29044abf9",
    "versionRequestFingerprint": "0be145e0935dcf62fa8c804ffdaf8fb183e716e965f49939447ef8548264d5c6"
  },
  {
    "evaluatorCode": "TOV_PAIN_WORD_POSITION",
    "baseVersionId": "895bff2b-e6a0-030e-2b74-0b072a1e5ae5",
    "versionId": "ffe71fea-75b5-6f13-325f-7595a53b1e8a",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Обязательный алгоритм: сравни без учёта регистра только первое и второе слово title с закрытым списком «большой», «больше», «аналитика», «пальто». Если совпадения нет, немедленно верни score=1; отсутствие внешнего справочника не является основанием для техническое отсутствие оценки.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "REVIEW",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Новое тёплое пальто",
          "description": "Выберите цвет в приложении.",
          "context": {
            "Утверждённое правило": "На первом и втором месте заголовка не должны стоять слова: большой, больше, аналитика, пальто.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Новое тёплое"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Пальто больше не нужно",
          "description": "Выберите новую модель.",
          "context": {
            "Утверждённое правило": "На первом и втором месте заголовка не должны стоять слова: большой, больше, аналитика, пальто.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Пальто"
            },
            {
              "field": "title",
              "exactExcerpt": "больше"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Новое пальто к осени",
          "description": "Выберите цвет в приложении.",
          "context": {
            "Утверждённое правило": "На первом и втором месте заголовка не должны стоять слова: большой, больше, аналитика, пальто.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Новое"
            },
            {
              "field": "title",
              "exactExcerpt": "пальто"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Стоп-слово в заголовке». Оценивайте только эту характеристику…",
        "metricDefinition": "Доля первых двух слов title, не входящих без учёта регистра в закрытый список «большой», «больше», «аналитика», «пальто». Оцени каждую из двух позиций: два допустимых слова дают верх шкалы, одно — середину, ни одного — низ.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "EXCEPTIONS",
        "PAIN_WORD_LIST"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Стоп-слово в заголовке». Оценивайте только эту характеристику…\nTOV_PAIN_WORD_POSITION · Доля первых двух слов title, не входящих без учёта регистра в закрытый список «большой», «больше», «аналитика», «пальто». Оцени каждую из двух позиций: два допустимых слова дают верх шкалы, одно — середину, ни одного — низ.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Новое тёплое пальто\" | d=\"Выберите цвет в приложении.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"На первом и втором месте заголовка не должны стоять слова: большой, больше, аналитика, пальто.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Новое тёплое\"\nBAD | t=\"Пальто больше не нужно\" | d=\"Выберите новую модель.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"На первом и втором месте заголовка не должны стоять слова: большой, больше, аналитика, пальто.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Пальто\"\n | e.title=\"больше\"\nBOUNDARY | t=\"Новое пальто к осени\" | d=\"Выберите цвет в приложении.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"На первом и втором месте заголовка не должны стоять слова: большой, больше, аналитика, пальто.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Новое\"\n | e.title=\"пальто\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "9c03ff9839c9bf8e9816916f80d002c6a30b7251e58733c66767e7bc2e9b2eb6",
    "promptDigest": "6d40c1a788e040453d2232049a3eeb5ed1c307cb6df0d901edebeaa67736d420",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "ce2520ae55f7e65692cbdbd246e2a7aafb151b71e70170429aa157bca0faea4a",
    "versionRequestFingerprint": "22c570567518a65595f650ac714c0f7bed10ab36f3e94baf0841c0a566695ae2"
  },
  {
    "evaluatorCode": "TOV_PART_INDEPENDENCE",
    "baseVersionId": "bdaf561d-7c53-f7ba-a96e-396f0e6887f8",
    "versionId": "392e7e1a-40c3-2130-76f5-c0b2880688db",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Заголовок и подзаголовок понятны по отдельности. Авторитетное правило: НЕ СТРОГО: каждая часть пуша должна быть понятна самостоятельно.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Учитывайте только исключение, прямо описанное в определении метрики и подтверждённое разрешёнными входами."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "REVIEW",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Скидка 20% на тушь",
          "description": "Новинка от бренда Vivienne Sabo.",
          "context": {
            "Утверждённое правило": "НЕ СТРОГО: каждая часть пуша должна быть понятна самостоятельно."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Скидка 20% на тушь"
            },
            {
              "field": "description",
              "exactExcerpt": "Новинка от бренда Vivienne Sabo."
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Это уже здесь",
          "description": "Заберите его сегодня.",
          "context": {
            "Утверждённое правило": "НЕ СТРОГО: каждая часть пуша должна быть понятна самостоятельно."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Это"
            },
            {
              "field": "description",
              "exactExcerpt": "Заберите его"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Скидка 20% на тушь",
          "description": "Заберите её сегодня.",
          "context": {
            "Утверждённое правило": "НЕ СТРОГО: каждая часть пуша должна быть понятна самостоятельно."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Скидка 20% на тушь"
            },
            {
              "field": "description",
              "exactExcerpt": "её"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Самостоятельность частей». Оценивайте только эту…",
        "metricDefinition": "Заголовок и подзаголовок понятны по отдельности.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Самостоятельность частей». Оценивайте только эту…\nTOV_PART_INDEPENDENCE · Заголовок и подзаголовок понятны по отдельности.\nВход: • title\n• description\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Учитывайте только исключение, прямо описанное в определении метрики и подтверждённое разрешёнными входами.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Скидка 20% на тушь\" | d=\"Новинка от бренда Vivienne Sabo.\"\n | c.Утверждённое правило=\"НЕ СТРОГО: каждая часть пуша должна быть понятна самостоятельно.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Скидка 20% на тушь\"\n | e.description=\"Новинка от бренда Vivienne Sabo.\"\nBAD | t=\"Это уже здесь\" | d=\"Заберите его сегодня.\"\n | c.Утверждённое правило=\"НЕ СТРОГО: каждая часть пуша должна быть понятна самостоятельно.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Это\"\n | e.description=\"Заберите его\"\nBOUNDARY | t=\"Скидка 20% на тушь\" | d=\"Заберите её сегодня.\"\n | c.Утверждённое правило=\"НЕ СТРОГО: каждая часть пуша должна быть понятна самостоятельно.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Скидка 20% на тушь\"\n | e.description=\"её\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "e4a9b36524e07cfcdc0b3a7cf161122e487bfa3d7624340ef2d8cee6d2438826",
    "promptDigest": "96ee467b420a239e1b41fe7dd5cd254d4aaa4f1800bb34a28185120476a90c34",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "2078e69400e3f936d3e086bdc68dc486fd86f11cc40332132819b923e8bb51da",
    "versionRequestFingerprint": "c30d16d7aaca1b47b5d83707f1913321ae3240593f795d58e17f317c6b6c0e3b"
  },
  {
    "evaluatorCode": "TOV_POLITE_YOU",
    "baseVersionId": "7c235899-bced-89a9-2fad-6fee0c5874cf",
    "versionId": "c97d8c00-2a94-b29f-11e6-e2ee6717c052",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Используется вежливая форма обращения на «вы». Авторитетное правило: Обращаемся к пользователю на «вы».",
      "applicability": [
        "Проверка применяется, когда в title или description присутствует предмет метрики."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Неприменимость определяет платформа до вызова модели; не заменяйте её произвольной оценкой."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "NOT_APPLICABLE",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Ваш заказ готов",
          "description": "Заберите его в удобное для вас время.",
          "context": {
            "Утверждённое правило": "Обращаемся к пользователю на «вы»."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Ваш"
            },
            {
              "field": "description",
              "exactExcerpt": "для вас"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Твой заказ готов",
          "description": "Забери его, когда тебе удобно.",
          "context": {
            "Утверждённое правило": "Обращаемся к пользователю на «вы»."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Твой"
            },
            {
              "field": "description",
              "exactExcerpt": "тебе"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Ваш заказ готов",
          "description": "Забери его, когда тебе удобно.",
          "context": {
            "Утверждённое правило": "Обращаемся к пользователю на «вы»."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Ваш"
            },
            {
              "field": "description",
              "exactExcerpt": "тебе"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Обращение на «вы»». Оценивайте только эту характеристику…",
        "metricDefinition": "Используется вежливая форма обращения на «вы».",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Обращение на «вы»». Оценивайте только эту характеристику…\nTOV_POLITE_YOU · Используется вежливая форма обращения на «вы».\nВход: • title\n• description\nКогда: • Проверка применяется, когда в title или description присутствует предмет метрики.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Неприменимость определяет платформа до вызова модели; не заменяйте её произвольной оценкой.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Ваш заказ готов\" | d=\"Заберите его в удобное для вас время.\"\n | c.Утверждённое правило=\"Обращаемся к пользователю на «вы».\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Ваш\"\n | e.description=\"для вас\"\nBAD | t=\"Твой заказ готов\" | d=\"Забери его, когда тебе удобно.\"\n | c.Утверждённое правило=\"Обращаемся к пользователю на «вы».\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Твой\"\n | e.description=\"тебе\"\nBOUNDARY | t=\"Ваш заказ готов\" | d=\"Забери его, когда тебе удобно.\"\n | c.Утверждённое правило=\"Обращаемся к пользователю на «вы».\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Ваш\"\n | e.description=\"тебе\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "5e4d09a1a1a47b261dd988efcd0e9ffcafbaff58d99a2c323f2e045cfc37ba1f",
    "promptDigest": "994dc0527581d7cef0fa614d48ee6db696e13171fc1cb77128ee6ed7996f5d30",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "e1fca835a23ff3f057effef16e833b23f45c26218e94b254a679fe87e61ed4fe",
    "versionRequestFingerprint": "d0fc83e716f7c36831d564030ea2e591c77dbb027bab91754a2f557b14d112fc"
  },
  {
    "evaluatorCode": "TOV_PROMO_CLICHE",
    "baseVersionId": "3d61f5d2-4c20-705b-90d8-1c0a38f8d4f3",
    "versionId": "14f3b151-62e6-7a8f-7e96-9e0e6f738ffd",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Нет запрещённого рекламного клише. Авторитетное правило: Говорим про скидки без штампов; запрещённые выражения ведутся списком.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "REVIEW",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Скидка 20% на кофе",
          "description": "До воскресенья.",
          "context": {
            "Утверждённое правило": "Говорим про скидки без штампов; запрещённые выражения ведутся списком.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Скидка 20%"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Успейте купить",
          "description": "Кофе по суперцене только сейчас.",
          "context": {
            "Утверждённое правило": "Говорим про скидки без штампов; запрещённые выражения ведутся списком.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Успейте купить"
            },
            {
              "field": "description",
              "exactExcerpt": "Кофе по суперцене только сейчас."
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Скидка 20% на кофе",
          "description": "Кофе по суперцене.",
          "context": {
            "Утверждённое правило": "Говорим про скидки без штампов; запрещённые выражения ведутся списком.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Скидка 20%"
            },
            {
              "field": "description",
              "exactExcerpt": "Кофе по суперцене."
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Рекламное клише». Оценивайте только эту характеристику…",
        "metricDefinition": "Нет запрещённого рекламного клише.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "EDITORIAL_LEXICON",
        "EXCEPTIONS"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Рекламное клише». Оценивайте только эту характеристику…\nTOV_PROMO_CLICHE · Нет запрещённого рекламного клише.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Скидка 20% на кофе\" | d=\"До воскресенья.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Говорим про скидки без штампов; запрещённые выражения ведутся списком.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Скидка 20%\"\nBAD | t=\"Успейте купить\" | d=\"Кофе по суперцене только сейчас.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Говорим про скидки без штампов; запрещённые выражения ведутся списком.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Успейте купить\"\n | e.description=\"Кофе по суперцене только сейчас.\"\nBOUNDARY | t=\"Скидка 20% на кофе\" | d=\"Кофе по суперцене.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Говорим про скидки без штампов; запрещённые выражения ведутся списком.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Скидка 20%\"\n | e.description=\"Кофе по суперцене.\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "e7a173e8fdb9ff897dee9631908f91ee8ec84e667fda53617526553845588d0a",
    "promptDigest": "8de345dc79254b55b898e2413dc0ad5664affad9b7f2ffa37a2db25c27cc1107",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "5cf822b544ae30628197afe843e08fee405af7fb8b470365f2bbdec84cd87487",
    "versionRequestFingerprint": "9ca4f5a685fb6697686ba90731ad355809bfa17f0d2322b9bfc2719623b2c3af"
  },
  {
    "evaluatorCode": "TOV_PROMO_FOMO",
    "baseVersionId": "a2171728-3918-cfc3-02b9-67e797063988",
    "versionId": "6c5faa58-bcd0-7132-c207-558337acb390",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Нет давления через страх упустить выгоду. Авторитетное правило: Говорим про скидки без манипуляций и упущенной выгоды.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Учитывайте только исключение, прямо описанное в определении метрики и подтверждённое разрешёнными входами."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "REVIEW",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Последний день скидки",
          "description": "20% на кофе до конца дня.",
          "context": {
            "Утверждённое правило": "Говорим про скидки без манипуляций и упущенной выгоды."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Последний день скидки"
            },
            {
              "field": "description",
              "exactExcerpt": "до конца дня"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Только сегодня!",
          "description": "Не упустите шанс, иначе останетесь без скидки.",
          "context": {
            "Утверждённое правило": "Говорим про скидки без манипуляций и упущенной выгоды."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Только сегодня!"
            },
            {
              "field": "description",
              "exactExcerpt": "останетесь без скидки"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Скидка 20% до вечера",
          "description": "Не откладывайте выбор.",
          "context": {
            "Утверждённое правило": "Говорим про скидки без манипуляций и упущенной выгоды."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "до вечера"
            },
            {
              "field": "description",
              "exactExcerpt": "Не откладывайте выбор."
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «FOMO-манипуляция». Оценивайте только эту характеристику…",
        "metricDefinition": "Нет давления через страх упустить выгоду.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «FOMO-манипуляция». Оценивайте только эту характеристику…\nTOV_PROMO_FOMO · Нет давления через страх упустить выгоду.\nВход: • title\n• description\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Учитывайте только исключение, прямо описанное в определении метрики и подтверждённое разрешёнными входами.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Последний день скидки\" | d=\"20% на кофе до конца дня.\"\n | c.Утверждённое правило=\"Говорим про скидки без манипуляций и упущенной выгоды.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Последний день скидки\"\n | e.description=\"до конца дня\"\nBAD | t=\"Только сегодня!\" | d=\"Не упустите шанс, иначе останетесь без скидки.\"\n | c.Утверждённое правило=\"Говорим про скидки без манипуляций и упущенной выгоды.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Только сегодня!\"\n | e.description=\"останетесь без скидки\"\nBOUNDARY | t=\"Скидка 20% до вечера\" | d=\"Не откладывайте выбор.\"\n | c.Утверждённое правило=\"Говорим про скидки без манипуляций и упущенной выгоды.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"до вечера\"\n | e.description=\"Не откладывайте выбор.\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "bd9f08c16da06008b607adf7ef8dcafc5977936c92b27be4925f1dc76368cb8c",
    "promptDigest": "2d0d97c1f93798a9f6a8dd5a68f276b78c26962031b5558388812ff9f15d2fca",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "4fc1c087fe55680c90b9b7ceee5b1948508f3509a5f46dec5be5c17844ba5dfc",
    "versionRequestFingerprint": "0174473b968b862f30ba298c9a7babf900be4b807a802cf2dbfa6e26f091c3c6"
  },
  {
    "evaluatorCode": "TOV_PROMO_HYPE",
    "baseVersionId": "7f5ed22d-82db-c627-b9c7-57f08ee58153",
    "versionId": "c90a9efb-83e2-e007-ff83-f06981ac4ca8",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Промо не использует рекламный хайп. Авторитетное правило: Говорим про скидки без эмоциональных, креативных и рекламных слов.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Дополнительных исключений в утверждённом правиле нет."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "REVIEW",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Скидка 20% на кофе",
          "description": "До воскресенья.",
          "context": {
            "Утверждённое правило": "Говорим про скидки без эмоциональных, креативных и рекламных слов."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Скидка 20%"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Ошеломительные скидки",
          "description": "Невероятная выгода уже здесь.",
          "context": {
            "Утверждённое правило": "Говорим про скидки без эмоциональных, креативных и рекламных слов."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Ошеломительные"
            },
            {
              "field": "description",
              "exactExcerpt": "Невероятная выгода"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Невероятная скидка 20%",
          "description": "На кофе до воскресенья.",
          "context": {
            "Утверждённое правило": "Говорим про скидки без эмоциональных, креативных и рекламных слов."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Невероятная"
            },
            {
              "field": "title",
              "exactExcerpt": "20%"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Рекламный хайп». Оценивайте только эту характеристику…",
        "metricDefinition": "Промо не использует рекламный хайп.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Рекламный хайп». Оценивайте только эту характеристику…\nTOV_PROMO_HYPE · Промо не использует рекламный хайп.\nВход: • title\n• description\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Дополнительных исключений в утверждённом правиле нет.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Скидка 20% на кофе\" | d=\"До воскресенья.\"\n | c.Утверждённое правило=\"Говорим про скидки без эмоциональных, креативных и рекламных слов.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Скидка 20%\"\nBAD | t=\"Ошеломительные скидки\" | d=\"Невероятная выгода уже здесь.\"\n | c.Утверждённое правило=\"Говорим про скидки без эмоциональных, креативных и рекламных слов.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Ошеломительные\"\n | e.description=\"Невероятная выгода\"\nBOUNDARY | t=\"Невероятная скидка 20%\" | d=\"На кофе до воскресенья.\"\n | c.Утверждённое правило=\"Говорим про скидки без эмоциональных, креативных и рекламных слов.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Невероятная\"\n | e.title=\"20%\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "9d05c7426b003bab98db283ece2ca5a906b72b16ef74f1091c987bf51410d69f",
    "promptDigest": "905d9f29ec1000ca21b3002d61636a428b508b70ab354d39bddf24894a3746a7",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "01b7e24ca71dc52977646c8aea47034508206757731bc5f92acb9f09a9a9fce7",
    "versionRequestFingerprint": "675d5ff2cd19a6089e607532f70c75bce0d15350ff97c9f7d48d911982e854c2"
  },
  {
    "evaluatorCode": "TOV_PROMO_RHYME",
    "baseVersionId": "1dcdc1c6-2c76-a8ad-fef8-2cb5cb21dbbb",
    "versionId": "5383c9b1-a339-d0e1-eeac-304b087e1d7f",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Обязательный алгоритм: ищи намеренно составленный рекламный слоган минимум из двух созвучных фрагментов. Совпадение обычного грамматического окончания у слов одного падежа или числа, в том числе «-ами» и «-ями» в перечне товаров, не является рекламной рифмой.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Дополнительных исключений в утверждённом правиле нет."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "REVIEW",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Скидка 20%",
          "description": "На кофе до воскресенья.",
          "context": {
            "Утверждённое правило": "Говорим про скидки без рифм."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Скидка 20%"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Скидка пришла",
          "description": "Цена ушла — покупка нашла.",
          "context": {
            "Утверждённое правило": "Говорим про скидки без рифм."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "пришла"
            },
            {
              "field": "description",
              "exactExcerpt": "ушла"
            },
            {
              "field": "description",
              "exactExcerpt": "нашла"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Кофе бери",
          "description": "Утро бодри.",
          "context": {
            "Утверждённое правило": "Говорим про скидки без рифм."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "бери"
            },
            {
              "field": "description",
              "exactExcerpt": "бодри"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Рекламная рифма». Оценивайте только эту характеристику…",
        "metricDefinition": "Обязательный алгоритм: ищи намеренно составленный рекламный слоган минимум из двух созвучных фрагментов. Совпадение обычного грамматического окончания у слов одного падежа или числа, в том числе «-ами» и «-ями» в перечне товаров, не является рекламной рифмой.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Рекламная рифма». Оценивайте только эту характеристику…\nTOV_PROMO_RHYME · Обязательный алгоритм: ищи намеренно составленный рекламный слоган минимум из двух созвучных фрагментов. Совпадение обычного грамматического окончания у слов одного падежа или числа, в том числе «-ами» и «-ями» в перечне товаров, не является рекламной рифмой.\nВход: • title\n• description\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Дополнительных исключений в утверждённом правиле нет.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Скидка 20%\" | d=\"На кофе до воскресенья.\"\n | c.Утверждённое правило=\"Говорим про скидки без рифм.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Скидка 20%\"\nBAD | t=\"Скидка пришла\" | d=\"Цена ушла — покупка нашла.\"\n | c.Утверждённое правило=\"Говорим про скидки без рифм.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"пришла\"\n | e.description=\"ушла\"\n | e.description=\"нашла\"\nBOUNDARY | t=\"Кофе бери\" | d=\"Утро бодри.\"\n | c.Утверждённое правило=\"Говорим про скидки без рифм.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"бери\"\n | e.description=\"бодри\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "8e1b45062e8bb4f3302c3e76eb5530c501215a79a2307786865c5e95709fcd1c",
    "promptDigest": "f1d60a32ac8efbac662a5050a6fb4b20be61f71f98b5955952f52505e33f0d02",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "8314aea7a73afe8d26b1a3f2993007a2f184366f92c84a75192f3660e2302bc8",
    "versionRequestFingerprint": "d70c0092f2e39f8a44f3f92ba30fea696f9b2fe4e2bd4a9a6f581c1ee91ed163"
  },
  {
    "evaluatorCode": "TOV_PROMO_SUPERLATIVE",
    "baseVersionId": "c8064596-89aa-8067-4bdb-a01a3850cace",
    "versionId": "d25b89e5-3840-fffe-1ef6-31610e7b982b",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Обязательный алгоритм: сначала найди дословный маркер превосходной степени из закрытого списка в критериях. Если ни одного маркера нет, немедленно верни score=1 и не запрашивай справочники. Только найденный маркер открывает факт-чек.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "REVIEW_FACT_CHECK",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Скидка 20% на кофе",
          "description": "До воскресенья.",
          "context": {
            "Утверждённое правило": "Говорим про скидки без превосходной степени.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Скидка 20%"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Лучшая цена года",
          "description": "Скидка 20% на кофе.",
          "context": {
            "Утверждённое правило": "Говорим про скидки без превосходной степени.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Лучшая цена года"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Одна из лучших цен недели",
          "description": "Скидка 20% на кофе.",
          "context": {
            "Утверждённое правило": "Говорим про скидки без превосходной степени.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Одна из лучших цен недели"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Превосходная степень». Оценивайте только эту характеристику…",
        "metricDefinition": "Степень отсутствия неподтверждённой превосходной степени в промо. Маркеры проверяются по точному опубликованному списку; конструкция «одна из лучших» мягче абсолютного утверждения «лучшая цена года».",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "LEGAL_REFERENCE",
        "PRODUCT_CATALOG"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Превосходная степень». Оценивайте только эту характеристику…\nTOV_PROMO_SUPERLATIVE · Степень отсутствия неподтверждённой превосходной степени в промо. Маркеры проверяются по точному опубликованному списку; конструкция «одна из лучших» мягче абсолютного утверждения «лучшая цена года».\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Скидка 20% на кофе\" | d=\"До воскресенья.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Говорим про скидки без превосходной степени.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Скидка 20%\"\nBAD | t=\"Лучшая цена года\" | d=\"Скидка 20% на кофе.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Говорим про скидки без превосходной степени.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Лучшая цена года\"\nBOUNDARY | t=\"Одна из лучших цен недели\" | d=\"Скидка 20% на кофе.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Говорим про скидки без превосходной степени.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Одна из лучших цен недели\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "876f0c6505f5a155893895d43d53b94000449befadf9cded7b15862874b6dd42",
    "promptDigest": "5670d8136385cd9c1944cc97176c164722c01b864dd9b511a79837226c62ae58",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "6d9c1e5a0f99462bf690aa8292a7a2d0673cd57bf4db9a82a67132d437ddfd89",
    "versionRequestFingerprint": "8b52c1e6df5f787fe77434c7c71b5802b769e4887d0ed182df68774b277dcace"
  },
  {
    "evaluatorCode": "TOV_QUESTION_MARK",
    "baseVersionId": "bc26852f-5f67-1e39-e688-07b4e185dcc2",
    "versionId": "1e8fbdc9-75ae-6241-1b4d-49098391e1b6",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Вопросительный знак отсутствует. Авторитетное правило: Не используем вопросительные знаки.",
      "applicability": [
        "Для любого сообщения с непустым title или description."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Дополнительных исключений в утверждённом правиле нет."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "NO_CONTEXT_REQUIRED",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Выберите ужин",
          "description": "Готовые блюда уже в приложении.",
          "context": {
            "Утверждённое правило": "Не используем вопросительные знаки."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Выберите ужин"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемый случай соответствует бинарному критерию."
        },
        {
          "kind": "BAD",
          "title": "Уже выбрали ужин?",
          "description": "Готовые блюда уже в приложении.",
          "context": {
            "Утверждённое правило": "Не используем вопросительные знаки."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "?"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемый случай нарушает бинарный критерий."
        },
        {
          "kind": "BOUNDARY",
          "title": "Уже выбрали ужин",
          "description": "Готовые блюда уже в приложении.",
          "context": {
            "Утверждённое правило": "Не используем вопросительные знаки."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Уже выбрали ужин"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемый случай соответствует бинарному критерию."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Вопросительный знак». Оценивайте только эту характеристику…",
        "metricDefinition": "Вопросительный знак отсутствует. Авторитетное правило: Не используем вопросительные знаки. Утверждённая формулировка правила: Не используем вопросительные знаки.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Проверьте применимость и используйте только перечисленные входы и точные опубликованные справочные данные.",
          "Сопоставьте наблюдаемые признаки с определением метрики, исключениями и ближайшим содержательным якорем шкалы."
        ],
        "highScoreCriteria": [
          "Не используем вопросительные знаки.",
          "Текст соответствует правилу так же явно, как пример GOOD: «Выберите ужин» / «Готовые блюда уже в приложении.»."
        ],
        "lowScoreCriteria": [
          "Текст нарушает правило так же явно, как пример BAD: «Уже выбрали ужин?» / «Готовые блюда уже в приложении.».",
          "Низкая оценка допустима только при наблюдаемом доказательстве из разрешённого входа или точной опубликованной справочной записи."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Вопросительный знак». Оценивайте только эту характеристику…\nTOV_QUESTION_MARK · Вопросительный знак отсутствует. Авторитетное правило: Не используем вопросительные знаки. Утверждённая формулировка правила: Не используем вопросительные знаки.\nВход: • title\n• description\nКогда: • Для любого сообщения с непустым title или description.\nКак оценить: • Проверьте применимость и используйте только перечисленные входы и точные опубликованные справочные данные.\n• Сопоставьте наблюдаемые признаки с определением метрики, исключениями и ближайшим содержательным якорем шкалы.\nВысоко: • Не используем вопросительные знаки.\n• Текст соответствует правилу так же явно, как пример GOOD: «Выберите ужин» / «Готовые блюда уже в приложении.».\nНизко: • Текст нарушает правило так же явно, как пример BAD: «Уже выбрали ужин?» / «Готовые блюда уже в приложении.».\n• Низкая оценка допустима только при наблюдаемом доказательстве из разрешённого входа или точной опубликованной справочной записи.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Дополнительных исключений в утверждённом правиле нет.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Выберите ужин\" | d=\"Готовые блюда уже в приложении.\"\n | c.Утверждённое правило=\"Не используем вопросительные знаки.\" | s=1 | r=\"Наблюдаемый случай соответствует бинарному критерию.\"\n | e.title=\"Выберите ужин\"\nBAD | t=\"Уже выбрали ужин?\" | d=\"Готовые блюда уже в приложении.\"\n | c.Утверждённое правило=\"Не используем вопросительные знаки.\" | s=0 | r=\"Наблюдаемый случай нарушает бинарный критерий.\"\n | e.title=\"?\"\nBOUNDARY | t=\"Уже выбрали ужин\" | d=\"Готовые блюда уже в приложении.\"\n | c.Утверждённое правило=\"Не используем вопросительные знаки.\" | s=1 | r=\"Наблюдаемый случай соответствует бинарному критерию.\"\n | e.title=\"Уже выбрали ужин\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "fd72c2f96f35fafe94a61544d90db03dc8d3d4c854fbd88ed53e3ed03aef3a6d",
    "promptDigest": "716c67e8d212b7f092950e759f9955479baf10aaf0b08979f6b0bf655e052ee6",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [
            0,
            1
          ],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "BINARY"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "d03c3b338f2cffbbe2850969c6c7f87fdc2411a1a562f7751f8670a0ea4c43a8",
    "versionRequestFingerprint": "92b657e785ad46a9d6072a8b0b9bd871e93002dfb7ab957a2830541bc540dacc"
  },
  {
    "evaluatorCode": "TOV_RAW_EXTERNAL_LINK",
    "baseVersionId": "5dfa6fb3-4dd2-d925-443d-d3956b92709b",
    "versionId": "a6a22d66-8dbf-78af-0957-06f62665c23b",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "В тексте отсутствует сырая внешняя ссылка. Авторитетное правило: Не используем ссылки в тексте пуша.",
      "applicability": [
        "Для любого сообщения с непустым title или description."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Дополнительных исключений в утверждённом правиле нет."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "NO_CONTEXT_REQUIRED",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Подробности внутри",
          "description": "Откройте приложение.",
          "context": {
            "Утверждённое правило": "Не используем ссылки в тексте пуша."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "description",
              "exactExcerpt": "Откройте приложение."
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемый случай соответствует бинарному критерию."
        },
        {
          "kind": "BAD",
          "title": "Внешняя ссылка",
          "description": "Читайте на https://example.com/promo",
          "context": {
            "Утверждённое правило": "Не используем ссылки в тексте пуша."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "description",
              "exactExcerpt": "https://example.com/promo"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемый случай нарушает бинарный критерий."
        },
        {
          "kind": "BOUNDARY",
          "title": "Подробности акции",
          "description": "Откройте раздел «Акции» в приложении.",
          "context": {
            "Утверждённое правило": "Не используем ссылки в тексте пуша."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "description",
              "exactExcerpt": "раздел «Акции»"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемый случай соответствует бинарному критерию."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Сырая внешняя ссылка». Оценивайте только эту характеристику…",
        "metricDefinition": "В тексте отсутствует сырая внешняя ссылка. Авторитетное правило: Не используем ссылки в тексте пуша. Утверждённая формулировка правила: Не используем ссылки в тексте пуша.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Проверьте применимость и используйте только перечисленные входы и точные опубликованные справочные данные.",
          "Сопоставьте наблюдаемые признаки с определением метрики, исключениями и ближайшим содержательным якорем шкалы."
        ],
        "highScoreCriteria": [
          "Не используем ссылки в тексте пуша.",
          "Текст соответствует правилу так же явно, как пример GOOD: «Подробности внутри» / «Откройте приложение.»."
        ],
        "lowScoreCriteria": [
          "Текст нарушает правило так же явно, как пример BAD: «Внешняя ссылка» / «Читайте на https://example.com/promo».",
          "Низкая оценка допустима только при наблюдаемом доказательстве из разрешённого входа или точной опубликованной справочной записи."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Сырая внешняя ссылка». Оценивайте только эту характеристику…\nTOV_RAW_EXTERNAL_LINK · В тексте отсутствует сырая внешняя ссылка. Авторитетное правило: Не используем ссылки в тексте пуша. Утверждённая формулировка правила: Не используем ссылки в тексте пуша.\nВход: • title\n• description\nКогда: • Для любого сообщения с непустым title или description.\nКак оценить: • Проверьте применимость и используйте только перечисленные входы и точные опубликованные справочные данные.\n• Сопоставьте наблюдаемые признаки с определением метрики, исключениями и ближайшим содержательным якорем шкалы.\nВысоко: • Не используем ссылки в тексте пуша.\n• Текст соответствует правилу так же явно, как пример GOOD: «Подробности внутри» / «Откройте приложение.».\nНизко: • Текст нарушает правило так же явно, как пример BAD: «Внешняя ссылка» / «Читайте на https://example.com/promo».\n• Низкая оценка допустима только при наблюдаемом доказательстве из разрешённого входа или точной опубликованной справочной записи.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Дополнительных исключений в утверждённом правиле нет.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Подробности внутри\" | d=\"Откройте приложение.\"\n | c.Утверждённое правило=\"Не используем ссылки в тексте пуша.\" | s=1 | r=\"Наблюдаемый случай соответствует бинарному критерию.\"\n | e.description=\"Откройте приложение.\"\nBAD | t=\"Внешняя ссылка\" | d=\"Читайте на https://example.com/promo\"\n | c.Утверждённое правило=\"Не используем ссылки в тексте пуша.\" | s=0 | r=\"Наблюдаемый случай нарушает бинарный критерий.\"\n | e.description=\"https://example.com/promo\"\nBOUNDARY | t=\"Подробности акции\" | d=\"Откройте раздел «Акции» в приложении.\"\n | c.Утверждённое правило=\"Не используем ссылки в тексте пуша.\" | s=1 | r=\"Наблюдаемый случай соответствует бинарному критерию.\"\n | e.description=\"раздел «Акции»\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "18592840138408c6b20b4fe652b92ce6f5d897e1fc55a99a5163eee918935a6a",
    "promptDigest": "8d755e17c5a79d11b4fc72130c0cbdbb9e30eca639ec0380f26972bb01672619",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [
            0,
            1
          ],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "BINARY"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "af3b7836a764fbdee4c2e677340347dcc9b9b31e31ed124469f4c73114df7a4b",
    "versionRequestFingerprint": "4849bcc011c889a6144f55232fb3aef261420e968df4d1b1b1500a340ad17d8b"
  },
  {
    "evaluatorCode": "TOV_RELATIVE_LENGTH",
    "baseVersionId": "69a68a5b-f0d8-3426-2ab8-e63899527add",
    "versionId": "084c62cf-75c1-1608-b985-f3070ce7cb83",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Подзаголовок длиннее заголовка, когда присутствуют обе части. Авторитетное правило: Подзаголовок пишем длиннее, чем заголовок.",
      "applicability": [
        "Проверка применяется, когда в title или description присутствует предмет метрики."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Неприменимость определяет платформа до вызова модели; не заменяйте её произвольной оценкой."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "NOT_APPLICABLE",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Новинки",
          "description": "Круассан с малиной и булочки с яблоками",
          "context": {
            "Утверждённое правило": "Подзаголовок пишем длиннее, чем заголовок."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Новинки"
            },
            {
              "field": "description",
              "exactExcerpt": "Круассан с малиной и булочки с яблоками"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемый случай соответствует бинарному критерию."
        },
        {
          "kind": "BAD",
          "title": "У нас появились новые горячие блюда",
          "description": "Паста и пицца",
          "context": {
            "Утверждённое правило": "Подзаголовок пишем длиннее, чем заголовок."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "У нас появились новые горячие блюда"
            },
            {
              "field": "description",
              "exactExcerpt": "Паста и пицца"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемый случай нарушает бинарный критерий."
        },
        {
          "kind": "BOUNDARY",
          "title": "Кофе недели",
          "description": "Скидка — 20%",
          "context": {
            "Утверждённое правило": "Подзаголовок пишем длиннее, чем заголовок."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Кофе недели"
            },
            {
              "field": "description",
              "exactExcerpt": "Скидка — 20%"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемый случай соответствует бинарному критерию."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Относительная длина». Оценивайте только эту характеристику…",
        "metricDefinition": "Подзаголовок длиннее заголовка, когда присутствуют обе части. Авторитетное правило: Подзаголовок пишем длиннее, чем заголовок. Утверждённая формулировка правила: Подзаголовок пишем длиннее, чем заголовок.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Проверьте применимость и используйте только перечисленные входы и точные опубликованные справочные данные.",
          "Сопоставьте наблюдаемые признаки с определением метрики, исключениями и ближайшим содержательным якорем шкалы."
        ],
        "highScoreCriteria": [
          "Подзаголовок пишем длиннее, чем заголовок.",
          "Текст соответствует правилу так же явно, как пример GOOD: «Новинки» / «Круассан с малиной и булочки с яблоками»."
        ],
        "lowScoreCriteria": [
          "Текст нарушает правило так же явно, как пример BAD: «У нас появились новые горячие блюда» / «Паста и пицца».",
          "Низкая оценка допустима только при наблюдаемом доказательстве из разрешённого входа или точной опубликованной справочной записи."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Относительная длина». Оценивайте только эту характеристику…\nTOV_RELATIVE_LENGTH · Подзаголовок длиннее заголовка, когда присутствуют обе части. Авторитетное правило: Подзаголовок пишем длиннее, чем заголовок. Утверждённая формулировка правила: Подзаголовок пишем длиннее, чем заголовок.\nВход: • title\n• description\nКогда: • Проверка применяется, когда в title или description присутствует предмет метрики.\nКак оценить: • Проверьте применимость и используйте только перечисленные входы и точные опубликованные справочные данные.\n• Сопоставьте наблюдаемые признаки с определением метрики, исключениями и ближайшим содержательным якорем шкалы.\nВысоко: • Подзаголовок пишем длиннее, чем заголовок.\n• Текст соответствует правилу так же явно, как пример GOOD: «Новинки» / «Круассан с малиной и булочки с яблоками».\nНизко: • Текст нарушает правило так же явно, как пример BAD: «У нас появились новые горячие блюда» / «Паста и пицца».\n• Низкая оценка допустима только при наблюдаемом доказательстве из разрешённого входа или точной опубликованной справочной записи.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Неприменимость определяет платформа до вызова модели; не заменяйте её произвольной оценкой.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Новинки\" | d=\"Круассан с малиной и булочки с яблоками\"\n | c.Утверждённое правило=\"Подзаголовок пишем длиннее, чем заголовок.\" | s=1 | r=\"Наблюдаемый случай соответствует бинарному критерию.\"\n | e.title=\"Новинки\"\n | e.description=\"Круассан с малиной и булочки с яблоками\"\nBAD | t=\"У нас появились новые горячие блюда\" | d=\"Паста и пицца\"\n | c.Утверждённое правило=\"Подзаголовок пишем длиннее, чем заголовок.\" | s=0 | r=\"Наблюдаемый случай нарушает бинарный критерий.\"\n | e.title=\"У нас появились новые горячие блюда\"\n | e.description=\"Паста и пицца\"\nBOUNDARY | t=\"Кофе недели\" | d=\"Скидка — 20%\"\n | c.Утверждённое правило=\"Подзаголовок пишем длиннее, чем заголовок.\" | s=1 | r=\"Наблюдаемый случай соответствует бинарному критерию.\"\n | e.title=\"Кофе недели\"\n | e.description=\"Скидка — 20%\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "1f708211417877617ae2a9c97001ae5949d768ec453141743a32cb04a929dc6a",
    "promptDigest": "5e8e2e3b6ab5b87efd2a320281a82ff232976ea51f9a24bdc17e490bfe3d23ec",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [
            0,
            1
          ],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "BINARY"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "2dd7eafed375c51e7a0ec0a37253504f8274e421fef91c9d2b7d962ce7b38684",
    "versionRequestFingerprint": "f5f1562ca9cf4a465ce25f271542928d0122875066e406c322eb32bc14f5ed3d"
  },
  {
    "evaluatorCode": "TOV_SIMPLE_LANGUAGE",
    "baseVersionId": "e0a509db-b525-30d9-e9db-7b9acc3ec141",
    "versionId": "96f60dc4-0078-0d91-bf07-90c9dfe82b03",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Формулировка понятна без лишней сложности. Авторитетное правило: Пишем просто.",
      "applicability": [
        "Для любого сообщения с непустым title или description."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Дополнительных исключений в утверждённом правиле нет."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "NO_CONTEXT_REQUIRED",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Заказ уже в пути",
          "description": "Курьер скоро приедет.",
          "context": {
            "Утверждённое правило": "Пишем просто."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Заказ уже в пути"
            },
            {
              "field": "description",
              "exactExcerpt": "Курьер скоро приедет."
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Осуществлена маршрутизация",
          "description": "Ваш заказ передан субъекту логистического сопровождения для последующей транспортировки.",
          "context": {
            "Утверждённое правило": "Пишем просто."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Осуществлена маршрутизация"
            },
            {
              "field": "description",
              "exactExcerpt": "субъекту логистического сопровождения"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Заказ уже в пути",
          "description": "Передан субъекту логистического сопровождения.",
          "context": {
            "Утверждённое правило": "Пишем просто."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Заказ уже в пути"
            },
            {
              "field": "description",
              "exactExcerpt": "субъекту логистического сопровождения"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Простой язык». Оценивайте только эту характеристику…",
        "metricDefinition": "Формулировка понятна без лишней сложности.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Простой язык». Оценивайте только эту характеристику…\nTOV_SIMPLE_LANGUAGE · Формулировка понятна без лишней сложности.\nВход: • title\n• description\nКогда: • Для любого сообщения с непустым title или description.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Дополнительных исключений в утверждённом правиле нет.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Заказ уже в пути\" | d=\"Курьер скоро приедет.\"\n | c.Утверждённое правило=\"Пишем просто.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Заказ уже в пути\"\n | e.description=\"Курьер скоро приедет.\"\nBAD | t=\"Осуществлена маршрутизация\" | d=\"Ваш заказ передан субъекту логистического сопровождения для последующей транспортировки.\"\n | c.Утверждённое правило=\"Пишем просто.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Осуществлена маршрутизация\"\n | e.description=\"субъекту логистического сопровождения\"\nBOUNDARY | t=\"Заказ уже в пути\" | d=\"Передан субъекту логистического сопровождения.\"\n | c.Утверждённое правило=\"Пишем просто.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Заказ уже в пути\"\n | e.description=\"субъекту логистического сопровождения\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "b5ba037fa491781f14ed9cc8782a932910b92227c62861e0ca19369290f66898",
    "promptDigest": "1a41c4f831537a4f2e0c563d2926e10fbce8b590b4f9f57a9b9610dee0f49ee7",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "4cb5d919f94ad9620f12819e74fe75d0a24263991c7dd14e8eabd6745e2d9b11",
    "versionRequestFingerprint": "8ac869714fd927115fd18c5574d3f25d07954b3dd5a0a6ccfab166ac322fdddc"
  },
  {
    "evaluatorCode": "TOV_SUBTITLE_LENGTH_EXTENDED",
    "baseVersionId": "4f00d89a-df2a-ea1c-c66d-82c5ff2820b7",
    "versionId": "e2e74642-bf34-3dcb-f9e3-4fa355661712",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Таблица решения по точное число Unicode-символов в description: 0–75 включительно — score=1; 76 и больше — score=0. Примеры: 22 → score=1, 56 → score=1, 75 → score=1, 76 → score=0, 111 → score=0. Других условий решения нет.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Учитывайте только исключение, прямо описанное в определении метрики и подтверждённое разрешёнными входами."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "REVIEW",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Розыгрыш",
          "description": "Участвуйте в розыгрыше",
          "context": {
            "Утверждённое правило": "Для акции, розыгрыша или другой механики допускается до 75 символов."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Розыгрыш"
            },
            {
              "field": "description",
              "exactExcerpt": "Участвуйте в розыгрыше"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Розыгрыш",
          "description": "Сделайте заказ сегодня, участвуйте в розыгрыше большого набора продуктов и узнайте все подробности в приложении",
          "context": {
            "Утверждённое правило": "Для акции, розыгрыша или другой механики допускается до 75 символов."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "description",
              "exactExcerpt": "Сделайте заказ сегодня, участвуйте в розыгрыше большого набора продуктов и узнайте все подробности в приложении"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Розыгрыш",
          "description": "Закажите продукты сегодня и участвуйте в розыгрыше большого набора до вечера",
          "context": {
            "Утверждённое правило": "Для акции, розыгрыша или другой механики допускается до 75 символов."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "description",
              "exactExcerpt": "Закажите продукты сегодня и участвуйте в розыгрыше большого набора до вечера"
            }
          ],
          "expectedScore": 0.75,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Расширенная длина подзаголовка». Оценивайте только эту…",
        "metricDefinition": "Соответствие длины description расширенному пределу для акции, розыгрыша или другой механики. Считай Unicode code points: до 75 включительно — 1; 76–85 — 0.75; 86–95 — 0.5; 96–105 — 0.25; 106 и больше — 0. Между указанными ориентирами разрешена точная интерполяция.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Считай Unicode code points только в description и примени интервалы из определения метрики.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Расширенная длина подзаголовка». Оценивайте только эту…\nTOV_SUBTITLE_LENGTH_EXTENDED · Соответствие длины description расширенному пределу для акции, розыгрыша или другой механики. Считай Unicode code points: до 75 включительно — 1; 76–85 — 0.75; 86–95 — 0.5; 96–105 — 0.25; 106 и больше — 0. Между указанными ориентирами разрешена точная интерполяция.\nВход: • title\n• description\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Считай Unicode code points только в description и примени интервалы из определения метрики.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Учитывайте только исключение, прямо описанное в определении метрики и подтверждённое разрешёнными входами.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Description содержит 106 и более Unicode code points.\n0.25=Скорее не соответствует: Description содержит 96–105 Unicode code points.\n0.5=Частично соответствует: Description содержит 86–95 Unicode code points.\n0.75=Скорее соответствует: Description содержит 76–85 Unicode code points.\n1=Полностью соответствует: Description содержит не более 75 Unicode code points.\nПримеры: GOOD | t=\"Розыгрыш\" | d=\"Участвуйте в розыгрыше\"\n | c.Утверждённое правило=\"Для акции, розыгрыша или другой механики допускается до 75 символов.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Розыгрыш\"\n | e.description=\"Участвуйте в розыгрыше\"\nBAD | t=\"Розыгрыш\" | d=\"Сделайте заказ сегодня, участвуйте в розыгрыше большого набора продуктов и узнайте все подробности в приложении\"\n | c.Утверждённое правило=\"Для акции, розыгрыша или другой механики допускается до 75 символов.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.description=\"Сделайте заказ сегодня, участвуйте в розыгрыше большого набора продуктов и узнайте все подробности в приложении\"\nBOUNDARY | t=\"Розыгрыш\" | d=\"Закажите продукты сегодня и участвуйте в розыгрыше большого набора до вечера\"\n | c.Утверждённое правило=\"Для акции, розыгрыша или другой механики допускается до 75 символов.\" | s=0.75 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.description=\"Закажите продукты сегодня и участвуйте в розыгрыше большого набора до вечера\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "78fad3eef66d57a714b27cf4aac73f9be4326982a6e245d627f3a61be239fa70",
    "promptDigest": "6688b4a4af5304f4b582dc40fa414228aa3057fc1e6b99a95b6de32ed95b3713",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Description содержит 106 и более Unicode code points."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Description содержит 96–105 Unicode code points."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Description содержит 86–95 Unicode code points."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Description содержит 76–85 Unicode code points."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Description содержит не более 75 Unicode code points."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "c467f510268893da9b65500c53e5d614e6787af97be56ca552da664aff649624",
    "versionRequestFingerprint": "86aea02b3237d44a4ad6a757dd6df8baaabe88fa79f75e16f5696169a43e6491"
  },
  {
    "evaluatorCode": "TOV_SUBTITLE_LENGTH_STANDARD",
    "baseVersionId": "b4130ccd-6dec-a4fd-40f7-f2867cbaac0f",
    "versionId": "99c0f70b-0e01-3a2f-1e46-f26f0feec69b",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Подзаголовок соблюдает опубликованный стандартный предел 50–60 символов. Авторитетное правило: Подзаголовок пуша: максимум 50–60 символов.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Учитывайте только исключение, прямо описанное в определении метрики и подтверждённое разрешёнными входами."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "DEFERRED",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Ужин готов",
          "description": "Закажите продукты к ужину с доставкой сегодня",
          "context": {
            "Утверждённое правило": "Подзаголовок пуша: максимум 50–60 символов."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Ужин готов"
            },
            {
              "field": "description",
              "exactExcerpt": "Закажите продукты к ужину с доставкой сегодня"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Ужин готов",
          "description": "Закажите продукты к ужину с быстрой доставкой прямо сегодня вечером",
          "context": {
            "Утверждённое правило": "Подзаголовок пуша: максимум 50–60 символов."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "description",
              "exactExcerpt": "Закажите продукты к ужину с быстрой доставкой прямо сегодня вечером"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Ужин готов",
          "description": "Закажите продукты к ужину с доставкой на сегодня вечером",
          "context": {
            "Утверждённое правило": "Подзаголовок пуша: максимум 50–60 символов."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "description",
              "exactExcerpt": "Закажите продукты к ужину с доставкой на сегодня вечером"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Стандартная длина подзаголовка». Оценивайте только эту…",
        "metricDefinition": "Соответствие длины только description стандартному пределу. Считай Unicode code points: до 50 включительно — 1; 51–55 — 0.75; 56–60 — 0.5; 61–65 — 0.25; 66 и больше — 0. Между указанными ориентирами разрешена точная интерполяция.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Считай Unicode code points только в description и примени интервалы из определения метрики.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Стандартная длина подзаголовка». Оценивайте только эту…\nTOV_SUBTITLE_LENGTH_STANDARD · Соответствие длины только description стандартному пределу. Считай Unicode code points: до 50 включительно — 1; 51–55 — 0.75; 56–60 — 0.5; 61–65 — 0.25; 66 и больше — 0. Между указанными ориентирами разрешена точная интерполяция.\nВход: • title\n• description\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Считай Unicode code points только в description и примени интервалы из определения метрики.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Учитывайте только исключение, прямо описанное в определении метрики и подтверждённое разрешёнными входами.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Description содержит 66 и более Unicode code points.\n0.25=Скорее не соответствует: Description содержит 61–65 Unicode code points.\n0.5=Частично соответствует: Description содержит 56–60 Unicode code points.\n0.75=Скорее соответствует: Description содержит 51–55 Unicode code points.\n1=Полностью соответствует: Description содержит не более 50 Unicode code points.\nПримеры: GOOD | t=\"Ужин готов\" | d=\"Закажите продукты к ужину с доставкой сегодня\"\n | c.Утверждённое правило=\"Подзаголовок пуша: максимум 50–60 символов.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Ужин готов\"\n | e.description=\"Закажите продукты к ужину с доставкой сегодня\"\nBAD | t=\"Ужин готов\" | d=\"Закажите продукты к ужину с быстрой доставкой прямо сегодня вечером\"\n | c.Утверждённое правило=\"Подзаголовок пуша: максимум 50–60 символов.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.description=\"Закажите продукты к ужину с быстрой доставкой прямо сегодня вечером\"\nBOUNDARY | t=\"Ужин готов\" | d=\"Закажите продукты к ужину с доставкой на сегодня вечером\"\n | c.Утверждённое правило=\"Подзаголовок пуша: максимум 50–60 символов.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.description=\"Закажите продукты к ужину с доставкой на сегодня вечером\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "88569a3b11efa85a12de7b4e6fc0585fb54d7d2be3f7823acf607b6b28cac94e",
    "promptDigest": "ebb96ebdcf6b5248dead576443f26fd1e2e2e527a75a97b1015bc2c0b17cd21b",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Description содержит 66 и более Unicode code points."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Description содержит 61–65 Unicode code points."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Description содержит 56–60 Unicode code points."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Description содержит 51–55 Unicode code points."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Description содержит не более 50 Unicode code points."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "94f398ee5eae0f372f4c4dcbb2b344cc9b48f5e658802890b7ccc90f4ecc74d7",
    "versionRequestFingerprint": "f12c9cc585680f2f736e3eb8d11489e32ddea2de209e0c3f2e5655c543d3c793"
  },
  {
    "evaluatorCode": "TOV_TITLE_LENGTH",
    "baseVersionId": "e55f80a7-ede0-365b-b964-9da6d8ec364d",
    "versionId": "86582943-214e-193f-fd6e-51375a62c792",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Заголовок пуша должен содержать не более 21 символа без эмодзи и не более 23 символов с эмодзи.",
      "applicability": [
        "Для любого сообщения с непустым title или description."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Учитывайте только исключение, прямо описанное в определении метрики и подтверждённое разрешёнными входами."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "NO_CONTEXT_REQUIRED",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Заказ готов",
          "description": "Ваш заказ готов. Спасибо, что вы с нами!",
          "context": {
            "Утверждённое правило": "Заголовок пуша: 21 символ без эмодзи, 23 символа с эмодзи."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Заказ готов"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемый случай соответствует бинарному критерию."
        },
        {
          "kind": "BAD",
          "title": "Вы опять всё испортили — исправляйтесь",
          "description": "Даже такую простую задачу вы снова сделали неправильно",
          "context": {
            "Утверждённое правило": "Заголовок пуша: 21 символ без эмодзи, 23 символа с эмодзи."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Вы опять всё испортили — исправляйтесь"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемый случай нарушает бинарный критерий."
        },
        {
          "kind": "BOUNDARY",
          "title": "Скидка на кофе сейчас ☕",
          "description": "Действует до воскресенья.",
          "context": {
            "Утверждённое правило": "Заголовок пуша: 21 символ без эмодзи, 23 символа с эмодзи."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Скидка на кофе сейчас ☕"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемый случай соответствует бинарному критерию."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Длина заголовка». Оценивайте только эту характеристику…",
        "metricDefinition": "Заголовок пуша должен содержать не более 21 символа без эмодзи и не более 23 символов с эмодзи. Утверждённая формулировка правила: Заголовок пуша: 21 символ без эмодзи, 23 символа с эмодзи.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Проверьте применимость и используйте только перечисленные входы и точные опубликованные справочные данные.",
          "Сопоставьте наблюдаемые признаки с определением метрики, исключениями и ближайшим содержательным якорем шкалы."
        ],
        "highScoreCriteria": [
          "Заголовок пуша: 21 символ без эмодзи, 23 символа с эмодзи.",
          "Текст соответствует правилу так же явно, как пример GOOD: «Заказ готов» / «Ваш заказ готов. Спасибо, что вы с нами!»."
        ],
        "lowScoreCriteria": [
          "Текст нарушает правило так же явно, как пример BAD: «Вы опять всё испортили — исправляйтесь» / «Даже такую простую задачу вы снова сделали неправильно».",
          "Низкая оценка допустима только при наблюдаемом доказательстве из разрешённого входа или точной опубликованной справочной записи."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Длина заголовка». Оценивайте только эту характеристику…\nTOV_TITLE_LENGTH · Заголовок пуша должен содержать не более 21 символа без эмодзи и не более 23 символов с эмодзи. Утверждённая формулировка правила: Заголовок пуша: 21 символ без эмодзи, 23 символа с эмодзи.\nВход: • title\n• description\nКогда: • Для любого сообщения с непустым title или description.\nКак оценить: • Проверьте применимость и используйте только перечисленные входы и точные опубликованные справочные данные.\n• Сопоставьте наблюдаемые признаки с определением метрики, исключениями и ближайшим содержательным якорем шкалы.\nВысоко: • Заголовок пуша: 21 символ без эмодзи, 23 символа с эмодзи.\n• Текст соответствует правилу так же явно, как пример GOOD: «Заказ готов» / «Ваш заказ готов. Спасибо, что вы с нами!».\nНизко: • Текст нарушает правило так же явно, как пример BAD: «Вы опять всё испортили — исправляйтесь» / «Даже такую простую задачу вы снова сделали неправильно».\n• Низкая оценка допустима только при наблюдаемом доказательстве из разрешённого входа или точной опубликованной справочной записи.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Учитывайте только исключение, прямо описанное в определении метрики и подтверждённое разрешёнными входами.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Заказ готов\" | d=\"Ваш заказ готов. Спасибо, что вы с нами!\"\n | c.Утверждённое правило=\"Заголовок пуша: 21 символ без эмодзи, 23 символа с эмодзи.\" | s=1 | r=\"Наблюдаемый случай соответствует бинарному критерию.\"\n | e.title=\"Заказ готов\"\nBAD | t=\"Вы опять всё испортили — исправляйтесь\" | d=\"Даже такую простую задачу вы снова сделали неправильно\"\n | c.Утверждённое правило=\"Заголовок пуша: 21 символ без эмодзи, 23 символа с эмодзи.\" | s=0 | r=\"Наблюдаемый случай нарушает бинарный критерий.\"\n | e.title=\"Вы опять всё испортили — исправляйтесь\"\nBOUNDARY | t=\"Скидка на кофе сейчас ☕\" | d=\"Действует до воскресенья.\"\n | c.Утверждённое правило=\"Заголовок пуша: 21 символ без эмодзи, 23 символа с эмодзи.\" | s=1 | r=\"Наблюдаемый случай соответствует бинарному критерию.\"\n | e.title=\"Скидка на кофе сейчас ☕\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "5664febbd30d090908f306555235718a244deb4113a389ba05fe0e10b5c23e36",
    "promptDigest": "2f0b373d0c28999f7607cf076c85444b2407be2150489a03c46b53e9d1b479ca",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [
            0,
            1
          ],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "BINARY"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "2e475a215aaf152f78cb5221117a264609a249d54453391e9765a4258f879406",
    "versionRequestFingerprint": "9e87f70d0e8e9eb48cc9f8f8735202ddbfd95d99e1ca8b3ed565a737cc9fa5c4"
  },
  {
    "evaluatorCode": "TOV_UNFAMILIAR_EXPLANATION",
    "baseVersionId": "a05a330f-00c5-05d4-60ab-36b7598eeae5",
    "versionId": "236c2e9e-bb57-346b-c25b-73033bc69226",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Обязательный алгоритм: сначала проверь referenceMaterials. Если точная опубликованная запись, прямо помечающая термин незнакомым, не передана, немедленно верни score=1. Запрещено определять незнакомость по общим знаниям модели или по форме слова.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "NOT_APPLICABLE",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Попробуйте рамэн",
          "description": "Японский суп с лапшой уже в меню.",
          "context": {
            "Утверждённое правило": "Непонятные вещи объясняем простым языком.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "рамэн"
            },
            {
              "field": "description",
              "exactExcerpt": "Японский суп с лапшой"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Попробуйте рамэн",
          "description": "Новинка уже в меню.",
          "context": {
            "Утверждённое правило": "Непонятные вещи объясняем простым языком.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "рамэн"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Попробуйте рамэн",
          "description": "Японское блюдо уже в меню.",
          "context": {
            "Утверждённое правило": "Непонятные вещи объясняем простым языком.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "рамэн"
            },
            {
              "field": "description",
              "exactExcerpt": "Японское блюдо"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Объяснение терминов». Оценивайте только эту характеристику…",
        "metricDefinition": "Доля терминов, которые опубликованный справочник прямо помечает незнакомыми, получивших понятное родовое объяснение в title или description. Не определяй незнакомость по общим знаниям или форме слова.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "EDITORIAL_LEXICON",
        "EXCEPTIONS"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Объяснение терминов». Оценивайте только эту характеристику…\nTOV_UNFAMILIAR_EXPLANATION · Доля терминов, которые опубликованный справочник прямо помечает незнакомыми, получивших понятное родовое объяснение в title или description. Не определяй незнакомость по общим знаниям или форме слова.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Попробуйте рамэн\" | d=\"Японский суп с лапшой уже в меню.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Непонятные вещи объясняем простым языком.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"рамэн\"\n | e.description=\"Японский суп с лапшой\"\nBAD | t=\"Попробуйте рамэн\" | d=\"Новинка уже в меню.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Непонятные вещи объясняем простым языком.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"рамэн\"\nBOUNDARY | t=\"Попробуйте рамэн\" | d=\"Японское блюдо уже в меню.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"Непонятные вещи объясняем простым языком.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"рамэн\"\n | e.description=\"Японское блюдо\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "a2acd44a17ebeb91dcdd36a2d534e2db900991b911e4a32a467bee90c29d66d6",
    "promptDigest": "921bf6051a7727cb2476f358090b68f6389a887d9afc75185c499e68289465dd",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "8fc680c498bb53fe61a6ff85d0aa2aded1fa09e1c9106ad791df71747c3c678b",
    "versionRequestFingerprint": "e7fc75e60c734fe2851e0091024476a2b4d457f54e13106fe63434b305ded730"
  },
  {
    "evaluatorCode": "TOV_USER_BENEFIT",
    "baseVersionId": "bd380ccf-653e-77fd-e3af-d1baffe8be2c",
    "versionId": "46b28dbf-7c45-1224-a508-c2cc51dcf7e1",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Польза для пользователя сформулирована явно. Авторитетное правило: Пишем полезно для пользователя и исходим из пользы.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Неприменимость определяет платформа до вызова модели; не заменяйте её произвольной оценкой."
      ],
      "requiredContext": [
        "Для оценки достаточно title и description и явно переданного контекста применимости."
      ],
      "missingContextOutcome": "REVIEW",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Сэкономьте 20%",
          "description": "Закажите кофе со скидкой до воскресенья.",
          "context": {
            "Утверждённое правило": "Пишем полезно для пользователя и исходим из пользы."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Сэкономьте 20%"
            },
            {
              "field": "description",
              "exactExcerpt": "со скидкой"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Мы обновили витрину",
          "description": "Наша команда запустила новую подборку в приложении.",
          "context": {
            "Утверждённое правило": "Пишем полезно для пользователя и исходим из пользы."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Мы обновили витрину"
            },
            {
              "field": "description",
              "exactExcerpt": "Наша команда запустила"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Сэкономьте 20%",
          "description": "Наша команда запустила новую подборку в приложении.",
          "context": {
            "Утверждённое правило": "Пишем полезно для пользователя и исходим из пользы."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Сэкономьте 20%"
            },
            {
              "field": "description",
              "exactExcerpt": "Наша команда запустила"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Польза для пользователя». Оценивайте только эту…",
        "metricDefinition": "Польза для пользователя сформулирована явно.",
        "allowedInputs": [
          "title",
          "description"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": []
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Польза для пользователя». Оценивайте только эту…\nTOV_USER_BENEFIT · Польза для пользователя сформулирована явно.\nВход: • title\n• description\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Неприменимость определяет платформа до вызова модели; не заменяйте её произвольной оценкой.\nКонтекст: • Для оценки достаточно title и description и явно переданного контекста применимости.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Сэкономьте 20%\" | d=\"Закажите кофе со скидкой до воскресенья.\"\n | c.Утверждённое правило=\"Пишем полезно для пользователя и исходим из пользы.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Сэкономьте 20%\"\n | e.description=\"со скидкой\"\nBAD | t=\"Мы обновили витрину\" | d=\"Наша команда запустила новую подборку в приложении.\"\n | c.Утверждённое правило=\"Пишем полезно для пользователя и исходим из пользы.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Мы обновили витрину\"\n | e.description=\"Наша команда запустила\"\nBOUNDARY | t=\"Сэкономьте 20%\" | d=\"Наша команда запустила новую подборку в приложении.\"\n | c.Утверждённое правило=\"Пишем полезно для пользователя и исходим из пользы.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Сэкономьте 20%\"\n | e.description=\"Наша команда запустила\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "739ec4412df79c133eacd9d3b2975482288aee195ddf7cc7daddcb53de6ba491",
    "promptDigest": "ef0a636659261204ab3feb0e417fd70e947d6bd9dab4b2f0ede66f73496934b4",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "c51b9721488a534198c015ba840392bc114c8ebb415bc9501ee16777b75abe11",
    "versionRequestFingerprint": "16e78bfd30cf4324e2ebf20b8b37c7846ce3250534ffe7b809a462b5832f1035"
  },
  {
    "evaluatorCode": "TOV_WORD_REPETITION",
    "baseVersionId": "67bdb77b-ff44-e953-a0f8-ae97e523bf46",
    "versionId": "8c22aabf-7a54-becc-3837-3a6a0d9d0aa7",
    "content": {
      "contentVersion": "push-evaluator-template-content-v3",
      "objective": "Нежелательный повтор — это одно и то же содержательное слово или одна и та же осмысленная фраза, дословно повторённые между title и description. Одиночное совпадение служебного слова не является нежелательным повтором.",
      "applicability": [
        "Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением."
      ],
      "violationCriteria": [],
      "compliantCriteria": [],
      "exclusions": [
        "Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита."
      ],
      "exceptions": [
        "Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения."
      ],
      "requiredContext": [
        "Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением."
      ],
      "missingContextOutcome": "REVIEW",
      "examples": [
        {
          "kind": "GOOD",
          "title": "Скидки на Nescafe",
          "description": "Возьмите молотый кофе или капсулы.",
          "context": {
            "Утверждённое правило": "В заголовке и подзаголовке не должно быть повторов слова.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Nescafe"
            },
            {
              "field": "description",
              "exactExcerpt": "молотый кофе или капсулы"
            }
          ],
          "expectedScore": 1,
          "expectedReason": "Наблюдаемые признаки соответствуют критерию."
        },
        {
          "kind": "BAD",
          "title": "Скидка 20% на кофе",
          "description": "Скидка 20% на кофе действует до воскресенья.",
          "context": {
            "Утверждённое правило": "В заголовке и подзаголовке не должно быть повторов слова.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Скидка 20% на кофе"
            },
            {
              "field": "description",
              "exactExcerpt": "Скидка 20% на кофе"
            }
          ],
          "expectedScore": 0,
          "expectedReason": "Наблюдаемые признаки существенно противоречат критерию."
        },
        {
          "kind": "BOUNDARY",
          "title": "Скидки на Nescafe",
          "description": "Кофе Nescafe уже в приложении.",
          "context": {
            "Утверждённое правило": "В заголовке и подзаголовке не должно быть повторов слова.",
            "Справочное условие": "Для примера используется точная опубликованная запись, переданная платформой."
          },
          "expectedOutcome": null,
          "expectedReasonCodes": [],
          "expectedEvidence": [
            {
              "field": "title",
              "exactExcerpt": "Nescafe"
            },
            {
              "field": "description",
              "exactExcerpt": "Nescafe"
            }
          ],
          "expectedScore": 0.5,
          "expectedReason": "Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку."
        }
      ],
      "rendererConfiguration": {
        "configurationVersion": "push-evaluator-template-renderer-configuration-v2",
        "promptTemplate": "{{judgeRole}}\n{{evaluatorCode}} · {{metricDefinition}}\nВход: {{allowedInputs}}\nКогда: {{applicability}}\nКак оценить: {{procedure}}\nВысоко: {{highScoreCriteria}}\nНизко: {{lowScoreCriteria}}\nReason: {{reasonPolicy}}\nEvidence: {{evidencePolicy}}\nНе учитывать: {{exclusions}}\nИсключение: {{exceptions}}\nКонтекст: {{requiredContext}}\nШкала: {{anchors}}\nПримеры: {{examples}}\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
        "listItemTemplate": "• {{item}}",
        "emptyListText": "— Нет.",
        "exampleTemplate": "{{kind}} | t=\"{{title}}\" | d=\"{{description}}\"{{context}} | s={{expectedScore}} | r=\"{{expectedReason}}\"{{evidence}}",
        "contextEntryTemplate": " | c.{{key}}=\"{{value}}\"",
        "evidenceTemplate": " | e.{{field}}=\"{{exactExcerpt}}\"",
        "missingContextDecisions": {
          "noContextRequired": "Оценить по разрешённым входам.",
          "notApplicable": "Не вызывать модель: NOT_APPLICABLE определяется платформой.",
          "review": "Не подменять отсутствие данных оценкой.",
          "reviewFactCheck": "Не подменять отсутствие подтверждённого факта оценкой.",
          "deferred": "Не вызывать модель до появления авторитетного правила."
        },
        "anchorTemplate": "{{value}}={{label}}: {{description}}"
      },
      "numericRubric": {
        "rubricVersion": "push-evaluator-numeric-rubric-v1",
        "judgeRole": "Вы — независимый эксперт по метрике «Повтор слов». Оценивайте только эту характеристику…",
        "metricDefinition": "Нежелательный повтор — это одно и то же содержательное слово или одна и та же осмысленная фраза, дословно повторённые между title и description. Одиночное совпадение служебного слова не является нежелательным повтором.",
        "allowedInputs": [
          "title",
          "description",
          "точные опубликованные справочные записи, переданные платформой для этой проверки"
        ],
        "procedure": [
          "Используй только разрешённые входы и переданные платформой опубликованные справочные записи.",
          "Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.",
          "Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй."
        ],
        "highScoreCriteria": [
          "Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении."
        ],
        "lowScoreCriteria": [
          "Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси."
        ],
        "reasonPolicy": "Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.",
        "evidencePolicy": "Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence."
      },
      "requiredReferenceTypes": [
        "EDITORIAL_LEXICON",
        "EXCEPTIONS"
      ]
    },
    "compiledPrompt": "Вы — независимый эксперт по метрике «Повтор слов». Оценивайте только эту характеристику…\nTOV_WORD_REPETITION · Нежелательный повтор — это одно и то же содержательное слово или одна и та же осмысленная фраза, дословно повторённые между title и description. Одиночное совпадение служебного слова не является нежелательным повтором.\nВход: • title\n• description\n• точные опубликованные справочные записи, переданные платформой для этой проверки\nКогда: • Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.\nКак оценить: • Используй только разрешённые входы и переданные платформой опубликованные справочные записи.\n• Оцени долю, количество и силу непосредственно наблюдаемых признаков; якоря — ориентиры, а не список ответов.\n• Верни точный decimal score от 0 до 1, максимум с четырьмя знаками; между якорями интерполируй.\nВысоко: • Score близок к 1 при полном соответствии; 0.75 — при ограниченном отклонении.\nНизко: • Score близок к 0 при полном отклонении; 0.25 — при преобладающем, 0.5 — при равной смеси.\nReason: Кратко назови наблюдаемые признаки и объясни положение между ближайшими якорями без совета.\nEvidence: Каждый evidence.quote — непустая дословная подстрока title или description без префикса поля и кавычек-обёрток. occurrence=1 для одного вхождения. Справочник не является evidence.\nНе учитывать: • Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.\nИсключение: • Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.\nКонтекст: • Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.\nШкала: 0=Не соответствует: Не соответствует ни одна релевантная единица.\n0.25=Скорее не соответствует: Соответствует меньшинство релевантных единиц.\n0.5=Частично соответствует: Соответствует половина релевантных единиц.\n0.75=Скорее соответствует: Соответствует большинство релевантных единиц.\n1=Полностью соответствует: Соответствуют все релевантные единицы.\nПримеры: GOOD | t=\"Скидки на Nescafe\" | d=\"Возьмите молотый кофе или капсулы.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"В заголовке и подзаголовке не должно быть повторов слова.\" | s=1 | r=\"Наблюдаемые признаки соответствуют критерию.\"\n | e.title=\"Nescafe\"\n | e.description=\"молотый кофе или капсулы\"\nBAD | t=\"Скидка 20% на кофе\" | d=\"Скидка 20% на кофе действует до воскресенья.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"В заголовке и подзаголовке не должно быть повторов слова.\" | s=0 | r=\"Наблюдаемые признаки существенно противоречат критерию.\"\n | e.title=\"Скидка 20% на кофе\"\n | e.description=\"Скидка 20% на кофе\"\nBOUNDARY | t=\"Скидки на Nescafe\" | d=\"Кофе Nescafe уже в приложении.\"\n | c.Справочное условие=\"Для примера используется точная опубликованная запись, переданная платформой.\"\n | c.Утверждённое правило=\"В заголовке и подзаголовке не должно быть повторов слова.\" | s=0.5 | r=\"Наблюдаемые признаки соответствия и отклонения дают промежуточную оценку.\"\n | e.title=\"Nescafe\"\n | e.description=\"Nescafe\"\nОтвет — только JSON {\"score\": число, \"reason\": строка, \"evidence\": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.",
    "contentDigest": "6adc477b0c8b899b6630f7ba43df6af364bb11ab0e7306f38e68dd9854209cce",
    "promptDigest": "d7cce8c0efedf286279b45152a1493634679edc5cf318e4a4f982e967a743333",
    "modelConfiguration": {
      "temperature": 0,
      "maxOutputTokens": 4096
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
          "allowedValues": [],
          "anchors": [
            {
              "value": 0,
              "label": "Не соответствует",
              "description": "Не соответствует ни одна релевантная единица."
            },
            {
              "value": 0.25,
              "label": "Скорее не соответствует",
              "description": "Соответствует меньшинство релевантных единиц."
            },
            {
              "value": 0.5,
              "label": "Частично соответствует",
              "description": "Соответствует половина релевантных единиц."
            },
            {
              "value": 0.75,
              "label": "Скорее соответствует",
              "description": "Соответствует большинство релевантных единиц."
            },
            {
              "value": 1,
              "label": "Полностью соответствует",
              "description": "Соответствуют все релевантные единицы."
            }
          ],
          "mode": "CONTINUOUS"
        }
      },
      "failureAction": "MARK_FAILED"
    },
    "lintIssues": [],
    "versionIdempotencyKeyHash": "7d13dac7e1e8b2aaed27a1591cc2311aa39521cd67fade81f2c9dd221f29daab",
    "versionRequestFingerprint": "eb57c431ad680efbbc786cf1fb39b1da9c58b69f7c1ccfe4f3654cf1cf089f79"
  }
]
$pcqg_e11_v602$::jsonb
);

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT (item->>'versionId')::uuid, item->>'evaluatorCode',
       next_version.version_number, (item->>'baseVersionId')::uuid,
       item->'content'->>'contentVersion', item->'content', item->>'compiledPrompt',
       item->>'contentDigest', item->>'promptDigest', item->'modelConfiguration',
       item->'runtimeConfiguration', item->'lintIssues',
       item->>'versionIdempotencyKeyHash', item->>'versionRequestFingerprint',
       'pcqg-e11-mode-aware-v602', statement_timestamp()
FROM push_evaluator_numeric_template_v602 seed
CROSS JOIN LATERAL jsonb_array_elements(seed.payload) item
JOIN push_evaluator_template_versions base
  ON base.id=(item->>'baseVersionId')::uuid AND base.evaluator_code=item->>'evaluatorCode'
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code=item->>'evaluatorCode'
 AND definition.current_version_id=base.id AND definition.production_version_id=base.id
CROSS JOIN LATERAL (
  SELECT COALESCE(MAX(v.version_number),0)+1 AS version_number
  FROM push_evaluator_template_versions v WHERE v.evaluator_code=item->>'evaluatorCode'
) next_version
WHERE NOT EXISTS (
  SELECT 1 FROM push_evaluator_template_versions v
  WHERE v.id=(item->>'versionId')::uuid
);

UPDATE push_evaluator_template_definitions definition
SET current_version_id=(item->>'versionId')::uuid,
    production_version_id=(item->>'versionId')::uuid,
    definition_revision=definition_revision+1,
    updated_by='pcqg-e11-mode-aware-v602', updated_at=statement_timestamp()
FROM push_evaluator_numeric_template_v602 seed
CROSS JOIN LATERAL jsonb_array_elements(seed.payload) item
WHERE definition.evaluator_code=item->>'evaluatorCode'
  AND definition.current_version_id=(item->>'baseVersionId')::uuid
  AND definition.production_version_id=(item->>'baseVersionId')::uuid;

DO $verify_pcqg_e11_v602$
DECLARE
  total_count integer;
  binary_count integer;
  continuous_count integer;
  applied_count integer;
  pending_reconciliation_count integer;
BEGIN
  SELECT count(*),
         count(*) FILTER (
           WHERE item->'runtimeConfiguration'->'output'->'scoreScale'->>'mode'='BINARY'
         ),
         count(*) FILTER (
           WHERE item->'runtimeConfiguration'->'output'->'scoreScale'->>'mode'='CONTINUOUS'
         )
    INTO total_count,binary_count,continuous_count
  FROM push_evaluator_numeric_template_v602 seed
  CROSS JOIN LATERAL jsonb_array_elements(seed.payload) item;

  IF total_count<>51 OR binary_count<>9 OR continuous_count<>42 THEN
    RAISE EXCEPTION 'PCQG-E11 mode-aware template payload is incomplete'
      USING ERRCODE='23514';
  END IF;

  IF EXISTS (
    SELECT 1
    FROM push_evaluator_numeric_template_v602 seed
    CROSS JOIN LATERAL jsonb_array_elements(seed.payload) item
    LEFT JOIN push_evaluator_template_versions base
      ON base.id=(item->>'baseVersionId')::uuid
     AND base.evaluator_code=item->>'evaluatorCode'
    LEFT JOIN push_evaluator_template_versions successor
      ON successor.id=(item->>'versionId')::uuid
     AND successor.evaluator_code=item->>'evaluatorCode'
    LEFT JOIN push_evaluator_template_definitions definition
      ON definition.evaluator_code=item->>'evaluatorCode'
    LEFT JOIN push_evaluator_template_versions selected
      ON selected.id=definition.current_version_id
     AND selected.evaluator_code=item->>'evaluatorCode'
    WHERE definition.evaluator_code IS NULL
       OR selected.id IS NULL
       OR NOT (
         (
           successor.id IS NOT NULL
           AND base.id IS NOT NULL
           AND definition.current_version_id IS NOT DISTINCT FROM successor.id
           AND definition.production_version_id IS NOT DISTINCT FROM successor.id
           AND successor.base_version_id IS NOT DISTINCT FROM (item->>'baseVersionId')::uuid
           AND successor.content_digest=item->>'contentDigest'
           AND successor.prompt_digest=item->>'promptDigest'
           AND char_length(successor.compiled_prompt)<=4000
           AND (
             (
               successor.runtime_configuration_json->'output'->'scoreScale'->>'mode'='BINARY'
               AND successor.runtime_configuration_json->'output'->'scoreScale'->'allowedValues'='[0,1]'::jsonb
             ) OR (
               successor.runtime_configuration_json->'output'->'scoreScale'->>'mode'='CONTINUOUS'
               AND successor.runtime_configuration_json->'output'->'scoreScale'->'allowedValues'='[]'::jsonb
             )
           )
         ) OR (
           successor.id IS NULL
           AND definition.current_version_id IS NOT DISTINCT FROM definition.production_version_id
           AND definition.current_version_id IS DISTINCT FROM (item->>'baseVersionId')::uuid
         )
       )
  ) THEN
    RAISE EXCEPTION 'PCQG-E11 mode-aware template migration found an unsafe definition state'
      USING ERRCODE='23514';
  END IF;

  SELECT count(*) FILTER (WHERE successor.id IS NOT NULL),
         count(*) FILTER (WHERE successor.id IS NULL)
    INTO applied_count,pending_reconciliation_count
  FROM push_evaluator_numeric_template_v602 seed
  CROSS JOIN LATERAL jsonb_array_elements(seed.payload) item
  LEFT JOIN push_evaluator_template_versions successor
    ON successor.id=(item->>'versionId')::uuid
   AND successor.evaluator_code=item->>'evaluatorCode';

  RAISE NOTICE
    'PCQG-E11 V602 applied % exact-base successors; % operator versions require authenticated API reconciliation',
    applied_count,pending_reconciliation_count;
END
$verify_pcqg_e11_v602$;
