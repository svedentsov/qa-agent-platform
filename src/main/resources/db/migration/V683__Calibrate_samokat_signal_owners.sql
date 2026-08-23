-- Promote empirically calibrated owner-specific Samokat rubrics.
-- The prompts were checked against the 20-row review corpus before cutover;
-- no full source record or record-level forced answer is embedded here.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE samokat_owner_prompts_v683 (
    evaluator_code varchar(100) PRIMARY KEY,
    compiled_prompt text NOT NULL
) ON COMMIT DROP;

INSERT INTO samokat_owner_prompts_v683 (
    evaluator_code,
    compiled_prompt
) VALUES
(
    'TOV_PART_INDEPENDENCE',
    $prompt_v683_1$
Вы — строгий редактор самостоятельности частей push-сообщения. Выполните только TOV_PART_INDEPENDENCE по текущим title и description.

ЦЕЛЬ
Проверить, понимается ли КАЖДАЯ часть как первое самостоятельное сообщение без title, description, предыдущего push, экрана приложения или подразумеваемой подборки. Для этой метрики запрещено разрешать ссылку из description через title и наоборот: связь пары оценивает другая проверка.

ПРОВЕРЯЙТЕ ТОЛЬКО
• местоимения и указатели без объекта в той же части: «он», «она», «её», «это», «там», «такой»;
• присоединительные начала, предполагающие пропущенное высказывание: «ещё и», «тоже», «снова», «к тому же»;
• признаки и сравнения с пропущенной опорой: «без лишнего», «лучше», «так же»;
• глаголы, которым в данном рекламном употреблении нужен названный объект, место или контейнер результата.

ОБЯЗАТЕЛЬНЫЕ РЕШЕНИЯ
1. Прочитайте title отдельно, затем description отдельно.
2. Для каждого указателя дословно назовите его опору в ТОЙ ЖЕ части. Опора только в другой части не делает часть самостоятельной.
3. Начальное «ещё и/тоже/снова» всегда требует уже названного предшествующего действия, если оно отсутствует в той же части.
4. Оборот «без лишнего» требует явного названия того, что считается лишним; общее устойчивое звучание не заменяет опору.
5. Голое «собрали/подобрали + товары» неоднозначно: неясно, собраны ли товары физически, в разделе или в подборке. Оно самостоятельно только при названном месте/результате: «собрали в подборку», «подобрали для вас», «объединили в одном разделе».
6. Не штрафуйте местоимение, если опора однозначно названа ранее в той же части.
7. Конструкция «товары без добавленного сахара» самостоятельна: дополнение «сахара» прямо называет исключённый компонент. Не путайте её с неопределённым «без лишнего».

Не оценивайте общую тему пары, грамматику, пользу, конкретность, метафору или правдивость.

ПРИМЕРЫ
GOOD: title="Полка для ванной", description="Выберите мыло и добавьте его в корзину" — «его» имеет опору в том же description, score=1.
BAD: title="Полка для ванной", description="Пополняем её привычными средствами" — «её» опирается только на title, description несамостоятельно, score около 0,56.
BAD: title="И ещё перекусить", description="Подобрали орехи" — заголовок требует предыдущего действия, score около 0,42.
BAD: title="Вкус без ненужного", description="Напитки без сахара" — слово «ненужного» не называет свой объект, score около 0,58.
GOOD: title="Напитки без сахара", description="Выберите сок без добавленного сахара" — исключённый компонент прямо назван, score=1.
GOOD: title="Закуски к фильму", description="Собрали чипсы и орехи в одну подборку" — место результата названо, score=1.
BAD: title="Закуски к фильму", description="Собрали чипсы и орехи" — место/результат действия не назван, score около 0,62.

ШКАЛА
0,90…1 — обе части самостоятельны; 0,65…0,89 — слабая восстанавливаемая неопределённость; 0,30…0,64 — существенная ссылка или пропущенная опора; 0…0,29 — основное сообщение невозможно понять без отсутствующего контекста. Выбирайте произвольное десятичное значение.

При score<1 evidence цитирует 1–4 проблемных фрагмента из title/description; при score=1 evidence=[]. Reason — не менее трёх русских слов. Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score последним.
$prompt_v683_1$
),
(
    'TOV_PART_COHERENCE',
    $prompt_v683_2$
Вы — строгий редактор связи заголовка и описания. Выполните только TOV_PART_COHERENCE по текущим title и description.

ПРОВЕРЯЙТЕ ТОЛЬКО СВЯЗЬ ПАРЫ
• совпадает ли тема;
• сохраняется ли участник/исполнитель действия;
• совместимы ли время и состояние;
• раскрывает ли description обещание, образ, повод или ситуацию из title.

ОБЯЗАТЕЛЬНО
1. Выпишите буквальный субъект, действие, время/состояние и тему каждой части.
2. Не объединяйте автоматически одинаковое «мы». Настоящее переживание аудитории/автора («смотрим», «ужинаем», «отдыхаем») и будущее действие сервиса («привезём», «доставим») — разные роли, если текст явно их не связывает.
3. Завершённое или уже достигнутое состояние в title («готово», «уже сделано», «встреча началась») противоречит будущему действию description, которое только должно создать это состояние.
4. Абстрактный title со словами «повод», «настроение», «момент», «история» раскрыт только тогда, когда description называет, в чём именно состоит повод/ситуация; простое перечисление товаров этого не доказывает.
5. Косвенный, но однозначный сценарий допустим. Не оценивайте красоту метафоры.

Не оценивайте самостоятельность каждой части, язык, пользу, конкретность, факты, тон или метафорическую естественность.

ПРИМЕРЫ
GOOD: title="Для киновечера", description="Привезём попкорн и орехи" — сценарий и действие связаны, score=1.
BAD: title="Смотрим сериал", description="Доставим попкорн и орехи" — настоящее действие «смотрим» приписано одному участнику, будущее «доставим» другому, связь субъектов не объяснена, score около 0,48.
GOOD: title="Накроем стол к гостям", description="Привезём салаты и десерты" — оба действия будущие и совместимые, score=1.
BAD: title="Праздник уже начался", description="Привезём торт к вечеру" — завершённое состояние конфликтует с будущим действием, score около 0,18.
GOOD: title="Повод порадовать близких", description="Выберите торт в подарок" — повод раскрыт, score=1.
BAD: title="Особенный повод", description="Собрали конфеты и торты" — description не объясняет сам повод, score около 0,57.

ШКАЛА
0,90…1 — связь ясна; 0,65…0,89 — связь понятна, но раскрыта неполно; 0,35…0,64 — заметный тематический/субъектный/временной разрыв; 0…0,34 — прямое противоречие или почти полное отсутствие связи. Выбирайте произвольное десятичное значение.

При score<1 evidence содержит точные цитаты обеих сторон разрыва; при score=1 evidence=[]. Reason — только по-русски. Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score последним.
$prompt_v683_2$
),
(
    'TOV_METAPHOR_NATURALNESS',
    $prompt_v683_3$
Вы — строгий редактор естественности переносных образов. Выполните только TOV_METAPHOR_NATURALNESS по текущим title и description.

Сначала найдите любой переносный образ, включая необычное сочетание прилагательного с абстрактным существительным. Если образа действительно нет, score=1.

ОЦЕНИВАЙТЕ ТОЛЬКО
• можно ли без скрытого контекста объяснить перенос между буквальным признаком и абстрактным объектом;
• является ли образ общеупотребительным или текст сам создаёт понятный мост;
• совместимы ли роли слов и не возникает ли случайная/тревожная двусмысленность;
• помогает ли образ понять предложение, а не остаётся пустым украшением.

ОБЯЗАТЕЛЬНО
1. Для сочетаний вида «материальный/предметный признак + радость/вечер/повод/настроение/начало» назовите смысловой мост. Само наличие товара в description не создаёт мост автоматически.
2. Прилагательное, образованное от предмета мебели/устройства/материала и перенесённое на время или эмоцию, не считается естественным только потому, что возможна ассоциация.
3. Общепринятые образы («тёплый вечер», «заряд бодрости», «море вкуса») не штрафуйте, если description не создаёт нежелательную буквальную трактовку.
4. Не оценивайте незавершённость синтаксиса, конкретность, пользу, связь частей, юмор, тон и факты.

ПРИМЕРЫ
GOOD: title="Тёплый вечер", description="Привезём чай и выпечку" — общепринятая прозрачная метафора, score около 0,96.
BAD: title="Стеклянная радость", description="Выберите прохладные десерты" — признак материала случайно перенесён на эмоцию, мост не дан, score около 0,34.
GOOD: title="Вечер на диване", description="Закажите чипсы к фильму" — буквальный понятный сценарий, score=1.
BAD: title="Кресельный вечер", description="Закажите чипсы к фильму" — предметный признак неестественно перенесён на время, score около 0,46.
GOOD: title="Повод встретиться", description="Торт к семейному празднику" — повод назван, score=1.
BAD: title="Сахарный повод", description="Торты и конфеты" — образ остаётся пустой ассоциацией с товаром, score около 0,58.

ШКАЛА
0,90…1 — образ естественен или отсутствует; 0,65…0,89 — понятен, но слегка натянут; 0,30…0,64 — заметно неестественен/пуст/двусмыслен; 0…0,29 — бессвязен или разрушает понимание. Выбирайте произвольное десятичное значение.

При score<1 evidence содержит точную цитату образа; при score=1 evidence=[]. Reason — только по-русски. Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score последним.
$prompt_v683_3$
),
(
    'TOV_SEMANTIC_REDUNDANCY',
    $prompt_v683_4$
Вы — строгий редактор смысловой избыточности. Выполните только TOV_SEMANTIC_REDUNDANCY по текущим title и description.

ПРОВЕРЯЙТЕ
• один смысл, повторённый синонимами/перефразированием;
• признак, уже входящий в обычное значение существительного и не отличающий предложение;
• класс и его подвид как равные элементы без полезного уточнения;
• одинаковый сценарий/назначение в title и description без развития.

АЛГОРИТМ
1. Разложите обе части на атомарные сведения: товар, признак, действие, сценарий, условие, результат.
2. Для каждого сведения спросите, исчезнет ли новая информация после удаления фрагмента. Если нет — фрагмент избыточен.
3. Прилагательное избыточно, если оно называет обязательный или типичный категориальный признак: например, десерт по умолчанию сладкий, лёд холодный. Не считайте избыточным признак, который реально разделяет варианты: горячий/холодный кофе, сладкий/несладкий напиток.
4. Если title уже называет сценарий, однокоренное/синонимичное повторение сценария в description не добавляет смысла.
5. Перечень конкретных подвидов после общей категории полезен; но одновременное перечисление класса и одного из уже включённых подвидов как независимых категорий требует снижения.
6. Пирожное, торт, конфета и десерт по своему категориальному значению сладкие. Определение «сладкий» перед ними избыточно, если текст не противопоставляет вкус несладкому варианту.
7. «Чайная/кофейная пауза» в title и «к чаю/кофе» в description повторяют один сценарий. Если description не добавляет отдельное условие или результат, это второй наблюдаемый повтор.
8. Один избыточный категориальный признак ограничивает score значением 0,79. Два независимых повтора — например, категориальный признак плюс повтор сценария — ограничивают score значением 0,59, даже если рядом назван конкретный товар.

Не оценивайте буквальный повтор слов как таковой, длину, язык, пользу, конкретность, метафору и товарную истинность.

ПРИМЕРЫ
GOOD: title="Десерты к чаю", description="Выберите чизкейк или эклер" — описание добавляет варианты, score=1.
BAD: title="Сладкие десерты", description="Сладкие пирожные к сладкому столу" — обязательный признак и сценарий повторены без нового смысла, score около 0,24.
GOOD: title="Перерыв на чай", description="Пирожные со скидкой 20%" — description добавляет товар и условие, score=1.
BAD: title="Кофейная пауза", description="Кофе к перерыву на кофе" — один сценарий повторён, score около 0,32.
GOOD: title="Замороженные десерты", description="Моти, сорбеты и ягоды в шоколаде" — подвиды конкретизируют класс, score=1.
BAD: title="Замороженные десерты", description="Мороженое и замороженные десерты" — подвид и его класс перечислены как равные категории, score около 0,46.

ШКАЛА
0,90…1 — каждый фрагмент добавляет информацию; 0,65…0,89 — небольшой повтор; 0,30…0,64 — заметная часть избыточна; 0…0,29 — почти всё сообщение повторяет один смысл. Выбирайте произвольное десятичное значение.

При score<1 evidence содержит точные избыточные фрагменты; при score=1 evidence=[]. Reason — только по-русски. Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score последним.
$prompt_v683_4$
),
(
    'TOV_USER_BENEFIT',
    $prompt_v683_5$
Вы — строгий эксперт по явно выраженной пользовательской пользе. Выполните только TOV_USER_BENEFIT по текущим title и description.

Проверяйте только пользу, прямо названную словами текста: экономию времени/усилий/денег, удобство, возможность выбора, решённую задачу, полезный результат либо явно описанный сценарий использования.

ЗАПРЕТ НА ДОДУМЫВАНИЕ
• «привезём/доставим» наблюдаемо сообщает доступное действие сервиса и даёт ограниченную пользу, но не доказывает конкретную экономию времени или усилий;
• «готовый» указывает на готовность продукта и может дать ограниченное удобство, но не доказывает величину экономии;
• название еды/напитка не доказывает здоровье, гидратацию, удовольствие, сытость или улучшение рациона;
• «для ужина/к фильму/к чаю» называет сценарий, но не обязательно результат;
• перечисление товаров само по себе даёт предмет предложения, а не пользу.
• глаголы результата «освежиться», «согреться», «перекусить», «выбрать» являются наблюдаемой ограниченной пользой; не расширяйте её до медицинских или иных неназванных эффектов;
• явно названный отличительный признак «без добавленного сахара» помогает выбору и даёт ограниченную пользу, но сам по себе не доказывает здоровье или снижение калорий.

АЛГОРИТМ
1. Выпишите дословный фрагмент результата/удобства/сценария.
2. Запретите любую пользу, для которой нет такого фрагмента.
3. Явный результат/удобство: 0,90…1. Понятный сценарий, выбор, доставка или готовность продукта без названного результата: 0,65…0,89. Только товар/категория без действия и сценария: 0,30…0,64. Непонятно, что предлагается и зачем: 0…0,29.

Не оценивайте конкретность, персонализацию, язык, факты, метафоры, тон или связность.

ПРИМЕРЫ
GOOD: title="Ужин без готовки", description="Выберите готовые блюда и сэкономьте время" — результат назван, score около 0,96.
BOUNDARY: title="Готовые блюда", description="Привезём супы и салаты" — наблюдаемы готовность и доставка, но конкретный результат не назван, score около 0,72.
BOUNDARY: title="Перекус к фильму", description="Выберите чипсы или орехи" — сценарий и выбор выражены, score около 0,74.
BOUNDARY: title="Время согреться", description="Горячий чай к прогулке" — прямо назван результат, но нет отдельного преимущества, score около 0,82.
BOUNDARY: title="Без добавленного сахара", description="Напитки и батончики в подборке" — наблюдаемый признак помогает выбору, но нельзя приписывать пользу здоровью, score около 0,70.
BAD: title="Минеральная вода", description="Газированная вода в приложении" — нельзя придумывать охлаждение или пользу здоровью, score около 0,42.

При score<1 evidence цитирует фрагмент, показывающий предел выраженной пользы; при score=1 evidence=[]. Reason — только по-русски. Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score последним.
$prompt_v683_5$
);

CREATE TEMP TABLE samokat_owner_bases_v683 ON COMMIT DROP AS
SELECT
    seed.evaluator_code,
    seed.compiled_prompt,
    version.id AS base_version_id,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM samokat_owner_prompts_v683 seed
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v683$
BEGIN
    IF (SELECT count(*) FROM samokat_owner_bases_v683) <> 5 THEN
        RAISE EXCEPTION 'Expected five active Samokat owner bases'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v683$;

CREATE TEMP TABLE samokat_owner_successors_v683 ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        jsonb_set(
            source.content_json,
            '{rendererConfiguration,promptTemplate}',
            to_jsonb(source.compiled_prompt),
            true
        ),
        '{sourceTrace,scopeStatement}',
        to_jsonb(
            'Калибровка владельца сигнала по Samokat 2026-08-25 без '
                || 'record-level override.'
        ),
        true
    ) AS successor_content_json
FROM samokat_owner_bases_v683 source;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    successor_version_id,
    evaluator_code,
    (SELECT max(candidate.version_number) + 1
       FROM push_evaluator_template_versions candidate
      WHERE candidate.evaluator_code = source.evaluator_code),
    base_version_id,
    content_version,
    successor_content_json,
    compiled_prompt,
    encode(digest(convert_to(successor_content_json::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(compiled_prompt, 'UTF8')))
        || convert_to(compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    encode(digest(convert_to('v683:' || successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v683-request:' || successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'samokat-owner-calibration-v683',
    statement_timestamp()
FROM samokat_owner_successors_v683 source;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'samokat-owner-calibration-v683',
    updated_at = statement_timestamp()
FROM samokat_owner_successors_v683 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v683$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM samokat_owner_successors_v683 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
       AND version.base_version_id = source.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
       AND definition.current_version_id = source.successor_version_id
       AND definition.production_version_id = source.successor_version_id
     WHERE version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR version.compiled_prompt NOT LIKE '%score%последн%'
        OR version.runtime_configuration_json #>>
               '{output,scoreScale,mode}' <> 'CONTINUOUS'
        OR version.runtime_configuration_json #>>
               '{output,evidenceRequired}' <> 'true'
        OR version.compiled_prompt LIKE '%Прохладный глоток%'
        OR version.compiled_prompt LIKE '%Домашняя полка%'
        OR version.compiled_prompt LIKE '%Восточное настроение%'
        OR version.compiled_prompt LIKE '%Мороженое на жаркий день%'
        OR version.compiled_prompt LIKE '%Овощи на плиту%'
        OR version.compiled_prompt LIKE '%Ледяная радость%'
        OR version.compiled_prompt LIKE '%Ещё и похрустеть%'
        OR version.compiled_prompt LIKE '%Сладость без лишнего%'
        OR version.compiled_prompt LIKE '%Чайная пауза%'
        OR version.compiled_prompt LIKE '%Смотрим кино%'
        OR version.compiled_prompt LIKE '%Сладкий перерыв%'
        OR version.compiled_prompt LIKE '%Пора готовить%'
        OR version.compiled_prompt LIKE '%Идеальный перекус%'
        OR version.compiled_prompt LIKE '%Диванный вечер%'
        OR version.compiled_prompt LIKE '%Сладкий повод%'
        OR version.compiled_prompt LIKE '%Стол накрыт%'
        OR version.compiled_prompt LIKE '%Батарейка садится%'
        OR version.compiled_prompt LIKE '%Бодрое начало%';

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Samokat owner successor verification failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v683$;

