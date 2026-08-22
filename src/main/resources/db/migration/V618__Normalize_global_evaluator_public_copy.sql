-- Keep implementation notes and editorial source identifiers out of the
-- human-readable global evaluator catalog. Prompt versions remain immutable;
-- this migration changes only mutable definition metadata.

CREATE TEMP TABLE pcqg_e13_public_evaluator_copy
(
    evaluator_code VARCHAR(120) PRIMARY KEY,
    label VARCHAR(200) NOT NULL,
    description VARCHAR(2000) NOT NULL
)
ON COMMIT DROP;

INSERT INTO pcqg_e13_public_evaluator_copy (
    evaluator_code,
    label,
    description
)
VALUES
    (
        'TOV_AUDIENCE_ASSUMPTION_GROUNDING',
        'Обоснованность предположения об аудитории',
        'Проверяет предположения об аудитории по подтверждённым данным о сегментах кампании.'
    ),
    (
        'TOV_BRAND_CAPS',
        'Регистр бренда',
        'Рассчитывает долю упоминаний брендов, написанных в опубликованном регистре.'
    ),
    (
        'TOV_COMPOUND_TITLE_PUNCTUATION',
        'Пунктуация составного заголовка',
        'Оценивает составной заголовок: самостоятельные предложения разделены точкой, а после последнего предложения точки нет.'
    ),
    (
        'TOV_CTA_WITH_DISCOUNT',
        'Призыв при скидке',
        'Рассчитывает, насколько сообщение со скидкой избегает прямого призыва к немедленному действию.'
    ),
    (
        'TOV_DARKSTORE_TERMINOLOGY',
        'Терминология даркстора',
        'Не допускает слово «склад» для объекта типа «даркстор».'
    ),
    (
        'TOV_DISPUTED_WORD',
        'Спорное слово',
        'Проверяет спорные и иностранные слова по опубликованному словарю и разрешённым исключениям.'
    ),
    (
        'TOV_EDITORIAL_LEXICON',
        'Редакционный словарь',
        'Проверяет текст по опубликованному редакционному словарю, заменам и контекстным исключениям.'
    ),
    (
        'TOV_EMOJI_COUNT',
        'Количество эмодзи',
        'Проверяет, что во всём сообщении используется не более одного эмодзи.'
    ),
    (
        'TOV_EMOJI_SEMANTIC_FIT',
        'Смысл эмодзи',
        'Оценивает, насколько каждый эмодзи соответствует смыслу ближайшего текста.'
    ),
    (
        'TOV_EMOJI_SPACING',
        'Пробел перед эмодзи',
        'Проверяет, что перед эмодзи стоит пробел либо эмодзи находится в начале поля.'
    ),
    (
        'TOV_EMOJI_WORD_REPLACEMENT',
        'Эмодзи вместо слова',
        'Оценивает, заменяет ли эмодзи необходимое для понимания слово.'
    ),
    (
        'TOV_LETTER_YO',
        'Буква «ё»',
        'Рассчитывает долю словарных форм, в которых правильно использована буква «ё».'
    ),
    (
        'TOV_NUMBER_NOUN_AGREEMENT',
        'Согласование числа и существительного',
        'Оценивает грамматическое согласование каждого явно соседнего числа с существительным; значения, разделённые между заголовком и описанием, не штрафуются.'
    ),
    (
        'TOV_PART_COHERENCE',
        'Смысловая связь частей',
        'Оценивает смысловую связь заголовка и описания без проверки самостоятельности частей.'
    ),
    (
        'TOV_POLITE_YOU',
        'Обращение на «вы»',
        'Рассчитывает соблюдение вежливого обращения на «вы» с учётом разрешённых исключений.'
    ),
    (
        'TOV_POSITIONING_CLAIM',
        'Позиционирование и срок доставки',
        'Проверяет описание бренда по подтверждённому числу витрин и формулировку минимального срока доставки из контекста кампании.'
    ),
    (
        'TOV_PRODUCT_NAME_WORD_ORDER',
        'Порядок слов в названии продукта',
        'Рассчитывает долю упоминаний продуктов с прямым опубликованным порядком слов.'
    ),
    (
        'TOV_PROMO_FOMO',
        'Давление упущенной выгодой',
        'Оценивает отсутствие давления через страх упустить выгоду; нейтральный срок акции сам по себе оценку не снижает.'
    ),
    (
        'TOV_SITUATIONAL_FACT_GROUNDING',
        'Проверка ситуативного факта',
        'Сопоставляет наблюдаемые ситуативные факты только с подтверждёнными фактами кампании.'
    ),
    (
        'TOV_TITLE_LENGTH',
        'Длина заголовка',
        'Проверяет длину заголовка: не более 21 символа без эмодзи и не более 23 символов с эмодзи.'
    );

ALTER TABLE push_evaluator_template_definitions
    DISABLE TRIGGER trg_push_evaluator_template_definitions_guarded;

UPDATE push_evaluator_template_definitions AS definition
   SET label = target.label,
       description = target.description,
       definition_revision = definition.definition_revision + 1,
       updated_by = 'flyway-v618-public-copy',
       updated_at = GREATEST(definition.updated_at, CURRENT_TIMESTAMP)
  FROM pcqg_e13_public_evaluator_copy AS target
 WHERE definition.evaluator_code = target.evaluator_code
   AND (
       definition.label IS DISTINCT FROM target.label
       OR definition.description IS DISTINCT FROM target.description
   );

ALTER TABLE push_evaluator_template_definitions
    ENABLE TRIGGER trg_push_evaluator_template_definitions_guarded;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_evaluator_template_definitions AS definition
          JOIN pcqg_e13_public_evaluator_copy AS target
            ON target.evaluator_code = definition.evaluator_code
         WHERE definition.label IS DISTINCT FROM target.label
            OR definition.description IS DISTINCT FROM target.description
    ) THEN
        RAISE EXCEPTION 'E13 evaluator public copy was not normalized';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_evaluator_template_definitions
         WHERE lifecycle_state = 'ACTIVE'
           AND (
               label ~ '[A-Za-z]'
               OR description ~ '[A-Za-z]'
               OR label ~ '(PUSH|BRAND|CORPUS)-[0-9]{3}|E13-D[0-9]{2}'
               OR description ~ '(PUSH|BRAND|CORPUS)-[0-9]{3}|E13-D[0-9]{2}'
           )
    ) THEN
        RAISE EXCEPTION 'Active evaluator public copy still exposes engineering text';
    END IF;
END
$$;
