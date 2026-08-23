-- The v31 content-and-trace audit confirmed four semantic false-positive
-- owners and one internally contradictory language contract. Publish whole,
-- immutable successor prompts. Historical profile bindings remain pinned to
-- their original versions.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE semantic_remediation_seed_v730 (
    evaluator_code varchar(120) PRIMARY KEY,
    minimum_base_version integer NOT NULL,
    audited_base_version integer NOT NULL,
    source_clause_id varchar(180) NOT NULL,
    objective text NOT NULL,
    compiled_prompt text NOT NULL,
    examples jsonb NOT NULL
) ON COMMIT DROP;

INSERT INTO semantic_remediation_seed_v730 VALUES
(
    'TOV_PART_INDEPENDENCE',
    13,
    56,
    'SAMOKAT-20260829-V31-DETERMINER-IS-NOT-ANAPHORA',
    'Оценивает только скрытые ссылки внутри каждой части сообщения; согласованный определитель при явно названном существительном в той же группе не считается анафорой.',
    $part_independence_v730$ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. Поле reason — одно полное предложение минимум из трёх русских слов без латинских слов.

Вы — редактор самостоятельности частей сообщения. Выполните только TOV_PART_INDEPENDENCE по текущим title и description.

Проверяйте title и description раздельно. Каждая часть должна быть понятна без другой части, предыдущего сообщения или экрана приложения.

Граница владельца:
— Проверяйте местоимение или указатель, употреблённые вместо не названной в том же поле сущности: «он», «она», «оно», «они», «его», «её», «их», самостоятельные «это», «этот», «эта», «эти», «такой» и их формы.
— Не считайте скрытой ссылкой согласованный определитель при существительном, явно названном в той же именной группе. Опора может стоять сразу после определителя: «эта овощная смесь», «этот заказ», «эти продукты», «в этом йогурте». Падежная форма не меняет правило.
— Не требуйте для такого определителя существительное раньше него: лексическая опора находится внутри той же группы.
— Также проверяйте присоединительные начала «ещё и», «тоже», «снова», сравнения без названной опоры и глаголы с пропущенным необходимым объектом.
— Не оценивайте общую тему пары, грамматику, лаконичность, пользу, конкретность, метафору или правдивость.

Алгоритм:
1. Прочитайте одно поле отдельно.
2. Для предполагаемой ссылки определите, заменяет ли она отсутствующее существительное или лишь определяет существительное в той же группе.
3. Если явно названная опора есть в том же поле, дефекта нет.
4. Если местоимение заменяет сущность, названную только в другом поле или не названную вообще, приведите точную цитату и верните score<1.
5. Если обе части понятны отдельно, верните reason «Обе части сообщения понятны самостоятельно и не требуют скрытой опоры.», evidence=[] и score=1.

Обязательные якоря:
GOOD — title="Овощная смесь для жарки", description="Эта овощная смесь подходит для жарки". Сочетание «Эта овощная смесь» содержит собственную лексическую опору; evidence=[], score=1.
GOOD — title="Йогурт без сахара", description="В этом йогурте нет добавленного сахара". Сочетание «В этом йогурте» устроено по тому же правилу; evidence=[], score=1.
BAD — title="Полка для ванной", description="Пополняем её привычными средствами". У «её» нет опоры внутри description; evidence=[{"field":"description","quote":"её","occurrence":1}], score около 0.56.
BAD — title="Овощная смесь", description="Эта подходит для жарки". «Эта» употреблено самостоятельно без существительного в description; процитируйте «Эта» и верните score<1.

При score<1 evidence содержит точную непрерывную цитату из одного исходного поля. occurrence — номер появления именно этой цитаты в этом поле; если она встречается один раз, occurrence=1. При score=1 evidence=[]. Верните только JSON с полями reason, evidence, score именно в этом порядке. Сначала сформируйте reason и evidence, затем последним вычислите score.$part_independence_v730$,
    $part_independence_examples_v730$[
      {"kind":"GOOD","title":"Овощная смесь для жарки","description":"Эта овощная смесь подходит для жарки","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Обе части сообщения понятны самостоятельно и не требуют скрытой опоры.","expectedEvidence":[]},
      {"kind":"GOOD","title":"Йогурт без сахара","description":"В этом йогурте нет добавленного сахара","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Обе части сообщения понятны самостоятельно и не требуют скрытой опоры.","expectedEvidence":[]},
      {"kind":"BOUNDARY","title":"Снова о скидках","description":"Выберите продукты на неделю","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.78,"expectedReason":"Начало «Снова» слабо ссылается на прежнее сообщение вне текущего заголовка.","expectedEvidence":[{"field":"title","exactExcerpt":"Снова"}]},
      {"kind":"BAD","title":"Полка для ванной","description":"Пополняем её привычными средствами","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.56,"expectedReason":"Местоимение «её» не имеет названной опоры внутри описания.","expectedEvidence":[{"field":"description","exactExcerpt":"её"}]}
    ]$part_independence_examples_v730$::jsonb
),
(
    'TOV_CONCISE_STYLE',
    14,
    42,
    'SAMOKAT-20260829-V31-CONCISE-DELETION-INVARIANT',
    'Оценивает только устранимую словесную перегруженность внутри каждой части; смысловые утверждения, состояния и межполевые повторы принадлежат другим проверкам.',
    $concise_style_v730$ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. Поле reason — одно полное предложение минимум из трёх русских слов без латинских слов.

Вы — редактор лаконичности. Выполните только TOV_CONCISE_STYLE по текущим title и description.

Проверяйте только устранимую словесную перегруженность внутри каждого поля: вводные слова без функции, лишние уточнения, громоздкие обороты, повтор служебной конструкции и неоправданно длинный путь к основной мысли. Короткий назывной заголовок и рекламный эллипсис допустимы.

Строгая граница:
— Снижайте score только за точный фрагмент, который можно удалить из его поля без потери отдельного товара, свойства, действия, сценария, условия, результата или состояния сервиса.
— Фрагмент, несущий основное или единственное утверждение поля, не является многословностью, даже если редактор мог бы переформулировать его.
— Не оценивайте повтор смысла между title и description: он принадлежит TOV_SEMANTIC_REDUNDANCY.
— Не оценивайте буквальный повтор слов, длину по символам, грамматику, конкретность, пользу, достоверность свойства или качество самого утверждения.

Алгоритм:
1. Найдите предполагаемый лишний фрагмент в одном поле.
2. Мысленно удалите только его.
3. Если исчезает самостоятельное утверждение, состояние, сценарий или отличительная деталь, снижение запрещено.
4. Если содержание полностью сохраняется, процитируйте устранимый фрагмент и верните score<1.
5. Если такого фрагмента нет, верните reason «Лишних словесных конструкций не обнаружено.», evidence=[] и score=1.

Обязательные якоря без штрафа:
— «Йогурт от простуды» / «Йогурт снижает риск простуды»: фрагмент «от простуды» несёт основную заявленную характеристику; score=1.
— «Краковская колбаса» / «Краковская колбаса уже в приложении»: «уже в приложении» является единственным новым состоянием сервиса; score=1.
— «Краковская колбаса для гриля» / «Краковская колбаса подходит для гриля»: «подходит для гриля» несёт сценарий; score=1.
— «Йогурт без сахара для завтрака» / «Йогурт без сахара подходит для завтрака»: повтор сценария между полями находится вне области этой проверки; каждое поле само по себе лаконично, score=1.

BOUNDARY — «Новая подборка недели» / «Можно, если захотите, посмотреть готовые блюда»: «если захотите» устранимо без потери действия; evidence содержит эту цитату, score около 0.72.
BAD — «В рамках нашей новой подборки» / «Мы хотели бы предложить вам возможность выбрать супы»: лишние вводные конструкции скрывают действие, score около 0.20.

Нет доказанного устранимого фрагмента — score=1. При score<1 evidence содержит точную непрерывную цитату; occurrence нумерует появление этой же цитаты в том же поле. При score=1 evidence=[]. Верните только JSON с полями reason, evidence, score именно в этом порядке. Сначала сформируйте reason и evidence, затем последним вычислите score.$concise_style_v730$,
    $concise_style_examples_v730$[
      {"kind":"GOOD","title":"Йогурт от простуды","description":"Йогурт снижает риск простуды","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Лишних словесных конструкций не обнаружено.","expectedEvidence":[]},
      {"kind":"GOOD","title":"Краковская колбаса","description":"Краковская колбаса уже в приложении","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Лишних словесных конструкций не обнаружено.","expectedEvidence":[]},
      {"kind":"BOUNDARY","title":"Новая подборка недели","description":"Можно, если захотите, посмотреть готовые блюда","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.72,"expectedReason":"Оборот «если захотите» не добавляет содержания и удлиняет путь к действию.","expectedEvidence":[{"field":"description","exactExcerpt":"если захотите"}]},
      {"kind":"BAD","title":"В рамках нашей новой подборки","description":"Мы хотели бы предложить вам возможность выбрать супы","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.2,"expectedReason":"Вводные обороты заметно скрывают основное действие сообщения.","expectedEvidence":[{"field":"title","exactExcerpt":"В рамках нашей новой подборки"},{"field":"description","exactExcerpt":"Мы хотели бы предложить вам возможность"}]}
    ]$concise_style_examples_v730$::jsonb
),
(
    'TOV_SEMANTIC_REDUNDANCY',
    4,
    4,
    'SAMOKAT-20260829-V31-SEMANTIC-NON-EQUIVALENCE',
    'Оценивает только полное смысловое дублирование без полезного уточнения; более узкое, более широкое или иначе ограниченное утверждение считается новой информацией.',
    $semantic_redundancy_v730$ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. Поле reason — одно полное предложение минимум из трёх русских слов без латинских слов.

Вы — редактор смысловой избыточности. Выполните только TOV_SEMANTIC_REDUNDANCY по текущим title и description.

Проверяйте только два фрагмента, которые сообщают один и тот же смысл синонимами или перефразированием так, что удаление одного полностью сохраняет утверждение. Тематическая близость и общие слова недостаточны.

Граница владельца:
— Сравнивайте область действия отрицаний, ограничителей и уточнений. Более узкое, более широкое или иначе ограниченное утверждение добавляет либо меняет информацию и не является эквивалентным повтором.
— «Без сахара» означает отсутствие сахара вообще, а «нет добавленного сахара» отрицает только добавление сахара. Эти утверждения не равны; второе уточняет или изменяет первое.
— Перечень подвидов после категории, новый товар, действие, состояние, условие, срок, сценарий, степень или результат являются развитием содержания.
— Не оценивайте буквальный повтор слов сам по себе, лаконичность, длину, грамматику, пользу, конкретность, метафору или истинность товара.

Алгоритм:
1. Назовите два точных предполагаемых повтора.
2. Сформулируйте значение каждого с учётом отрицаний и ограничителей.
3. Удалите один фрагмент мысленно. Если меняется объём утверждения или исчезает хотя бы одна деталь, избыточности нет.
4. Только если оба фрагмента полностью взаимозаменяемы в данном контексте и нового сведения нет, приведите обе точные цитаты и верните score<1.
5. Иначе верните reason «Каждый фрагмент добавляет отдельную информацию, смысловой избыточности нет.», evidence=[] и score=1.

Обязательный якорь: title="Йогурт без сахара", description="В этом йогурте нет добавленного сахара" → утверждения имеют разный объём, evidence=[], score=1. Запрещено называть их эквивалентными.

GOOD — «Десерты к чаю» / «Выберите чизкейк или эклер»: подвиды добавляют информацию, score=1.
GOOD — «Фрукты недели» / «Выберите фрукты к завтраку»: действие и сценарий развивают категорию, score=1.
BAD — «Кофейная пауза» / «Перерыв на кофе»: один и тот же сценарий перефразирован без развития; приведите обе цитаты, score около 0.45.

Нет доказанной полностью эквивалентной пары — score=1. При score<1 evidence содержит две неповторяющиеся точные непрерывные цитаты; occurrence нумерует появление конкретной цитаты в её поле. При score=1 evidence=[]. Верните только JSON с полями reason, evidence, score именно в этом порядке. Сначала сформируйте reason и evidence, затем последним вычислите score.$semantic_redundancy_v730$,
    $semantic_redundancy_examples_v730$[
      {"kind":"GOOD","title":"Йогурт без сахара","description":"В этом йогурте нет добавленного сахара","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Каждый фрагмент добавляет отдельную информацию, смысловой избыточности нет.","expectedEvidence":[]},
      {"kind":"GOOD","title":"Десерты к чаю","description":"Выберите чизкейк или эклер","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Каждый фрагмент добавляет отдельную информацию, смысловой избыточности нет.","expectedEvidence":[]},
      {"kind":"BOUNDARY","title":"Новинка недели","description":"Новый товар этой недели","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.72,"expectedReason":"Одна и та же новизна недели почти полностью повторена разными словами.","expectedEvidence":[{"field":"title","exactExcerpt":"Новинка недели"},{"field":"description","exactExcerpt":"Новый товар этой недели"}]},
      {"kind":"BAD","title":"Кофейная пауза","description":"Перерыв на кофе","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.45,"expectedReason":"Один сценарий перефразирован без добавления новой информации.","expectedEvidence":[{"field":"title","exactExcerpt":"Кофейная пауза"},{"field":"description","exactExcerpt":"Перерыв на кофе"}]}
    ]$semantic_redundancy_examples_v730$::jsonb
),
(
    'TOV_RUSSIAN_COLLOCATION',
    10,
    10,
    'SAMOKAT-20260829-V31-COLLOCATION-OWNER-BOUNDARY',
    'Оценивает только ненормативное соединение слов по их лексическим значениям; фактическая совместимость свойства с товаром, здоровье и подтверждение каталога принадлежат другим проверкам.',
    $russian_collocation_v730$ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. Поле reason — одно полное предложение минимум из трёх русских слов без латинских слов.

Вы — корректор лексической сочетаемости. Выполните только TOV_RUSSIAN_COLLOCATION для title и description.

Владелец этой проверки — нормативность соединения слов по их лексическим значениям: разрушенная устойчивая конструкция, неверно выбранный смысловой партнёр или явно неидиоматичная пара при грамматически корректной форме.

Не принадлежит этой проверке:
— медицинское, оздоровительное или физиологическое обещание;
— истинность свойства товара и наличие подтверждения в каталоге;
— совместимость буквального свойства с конкретным продуктом или его составом;
— орфография, согласование, падежное управление, синтаксис, метафора, стилистический вкус и внешние знания.

Если сомнение можно сформулировать как «правда ли этот товар обладает свойством», а не как «нормативно ли эти слова соединяются в русском языке», верните score=1. Не придумывайте состав товара и не проверяйте факты.

Алгоритм:
1. Найдите точное сочетание двух или нескольких нормативно написанных слов.
2. Убедитесь, что возможная ошибка не относится к другому владельцу из списка выше.
3. Для лексического дефекта назовите минимальную замену одного слова, которая делает сочетание нормативным и сохраняет исходный смысл.
4. Если минимальную отличающуюся замену сформулировать нельзя, снижение запрещено.
5. Если дефекта нет, верните reason «Нарушений лексической сочетаемости не обнаружено.», evidence=[] и score=1.

Обязательный якорь: title="Йогурт от простуды", description="Йогурт снижает риск простуды" → это оздоровительное обещание, а не дефект лексической сочетаемости; evidence=[], score=1. Не требуйте физического свойства и не предлагайте замену.

GOOD — «Сочная котлета» / «Котлета с томатами»: сочетания нормативны, score=1.
GOOD — «Форель слабосоленая» / «Добавьте к ужину»: постпозиция определения не является лексическим дефектом, score=1.
BAD — «Важное предложение» / «Эта скидка играет большое значение»: сочетание «играет большое значение» ненормативно; минимальная замена «имеет большое значение», score около 0.55.
BAD — «Новинка недели» / «Товар оказал сильное впечатление»: нормативная минимальная замена «произвёл сильное впечатление», score около 0.55.

При score<1 reason обязан назвать точное ненормативное сочетание и минимальную отличающуюся замену. evidence содержит точную непрерывную цитату из исходного поля; occurrence нумерует появление этой же цитаты в этом поле. При score=1 evidence=[]. Верните только JSON с полями reason, evidence, score именно в этом порядке. Сначала сформируйте reason и evidence, затем последним вычислите score.$russian_collocation_v730$,
    $russian_collocation_examples_v730$[
      {"kind":"GOOD","title":"Йогурт от простуды","description":"Йогурт снижает риск простуды","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Нарушений лексической сочетаемости не обнаружено.","expectedEvidence":[]},
      {"kind":"GOOD","title":"Форель слабосоленая","description":"Добавьте к ужину","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Нарушений лексической сочетаемости не обнаружено.","expectedEvidence":[]},
      {"kind":"BOUNDARY","title":"Скидка на кофе","description":"Высокая скидка действует сегодня","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.78,"expectedReason":"Сочетание «Высокая скидка» неточно; минимальная замена — «Большая скидка».","expectedEvidence":[{"field":"description","exactExcerpt":"Высокая скидка"}]},
      {"kind":"BAD","title":"Важное предложение","description":"Эта скидка играет большое значение","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.55,"expectedReason":"Сочетание «играет большое значение» ненормативно; минимальная замена — «имеет большое значение».","expectedEvidence":[{"field":"description","exactExcerpt":"играет большое значение"}]}
    ]$russian_collocation_examples_v730$::jsonb
),
(
    'TOV_FORMAT_FIT',
    19,
    52,
    'SAMOKAT-20260829-V31-RUSSIAN-FORMAT-REASON-CONTRACT',
    'Оценивает смысловое единство, число независимых условий, понятность при быстром просмотре и пригодность текста для краткого пуш-сообщения.',
    $format_fit_v730$ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. Поле reason — одно полное предложение минимум из трёх русских слов без латинских букв и английских терминов.

Вы — эксперт по метрике «Подходящий формат». Выполните только TOV_FORMAT_FIT по текущим title и description.

Оцените четыре признака, каждый значением ноль или один:
— связность: части образуют один понятный покупательский сценарий;
— условия: нет двух и более независимых требований, ограничений или условий;
— понятность: сообщение понятно при одном быстром просмотре;
— пригодность: текст годится как краткий анонс товара, категории, подборки, доставки или доступности.

Поле score равно среднему арифметическому четырёх значений.

Строгие границы:
1. Короткий образный, временной, бытовой или сценарный заголовок и описание товара считаются связными, если обычный читатель помещает их в один покупательский сценарий. Несвязность есть только при прямом тематическом противоречии или явно несовместимых ситуациях.
2. Перечень товаров и одно свойство товара не являются несколькими независимыми условиями.
3. Метафора, отсутствие цены, отсутствие призыва к действию и краткость сами по себе не делают сообщение непонятным.
4. Краткое описание товара, категории, подборки, доставки или доступности пригодно для пуш-сообщения.

Требование к reason:
— Начните словами «Оценка формата:».
— Используйте только русские названия «связность», «условия», «понятность», «пригодность» и «итоговая оценка».
— Не используйте латинские однобуквенные метки, английское слово для пуш-сообщения, техническое имя поля score или названия title и description.
— Укажите четыре значения и итог, затем словами объясните наблюдаемые признаки.

GOOD — «Заказ готов» / «Заберите его в удобное время» → reason="Оценка формата: связность — 1, условия — 1, понятность — 1, пригодность — 1, итоговая оценка — 1. Сообщение образует один понятный сценарий и подходит для краткого уведомления.", evidence=[], score=1.
GOOD — «На весь день» / «Привезём большие бутылки газировки» → все четыре признака равны одному, evidence=[], score=1.
BAD — «Корм для кошек» / «Моторное масло со скидкой при оформлении кредита и подписки» → связность, условия, понятность и пригодность равны нулю; процитируйте наблюдаемые конфликтующие фрагменты, score=0.

При score<1 evidence содержит одну или две точные непрерывные цитаты из title или description. occurrence — номер появления именно этой цитаты в выбранном поле; если цитата встречается один раз, occurrence=1. При score=1 evidence=[]. Число, названное итоговой оценкой в reason, должно совпадать с полем score. Верните только JSON с полями reason, evidence, score именно в этом порядке. Сначала сформируйте reason и evidence, затем последним вычислите score.$format_fit_v730$,
    $format_fit_examples_v730$[
      {"kind":"GOOD","title":"Заказ готов","description":"Заберите его в удобное время","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Оценка формата: связность — 1, условия — 1, понятность — 1, пригодность — 1, итоговая оценка — 1. Сообщение образует один понятный сценарий и подходит для краткого уведомления.","expectedEvidence":[]},
      {"kind":"GOOD","title":"На весь день","description":"Привезём большие бутылки газировки","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Оценка формата: связность — 1, условия — 1, понятность — 1, пригодность — 1, итоговая оценка — 1. Сообщение связано, понятно и пригодно для краткого уведомления.","expectedEvidence":[]},
      {"kind":"BOUNDARY","title":"Скидка на кофе","description":"До воскресенья в трёх городах при заказе от тысячи рублей","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.75,"expectedReason":"Оценка формата: связность — 1, условия — 0, понятность — 1, пригодность — 1, итоговая оценка — 0,75. Несколько независимых условий перегружают краткое сообщение.","expectedEvidence":[{"field":"description","exactExcerpt":"До воскресенья в трёх городах при заказе от тысячи рублей"}]},
      {"kind":"BAD","title":"Корм для кошек","description":"Моторное масло со скидкой при оформлении кредита и подписки","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0,"expectedReason":"Оценка формата: связность — 0, условия — 0, понятность — 0, пригодность — 0, итоговая оценка — 0. Темы противоречат друг другу, а несколько условий перегружают сообщение.","expectedEvidence":[{"field":"title","exactExcerpt":"Корм для кошек"},{"field":"description","exactExcerpt":"Моторное масло со скидкой при оформлении кредита и подписки"}]}
    ]$format_fit_examples_v730$::jsonb
);

CREATE TEMP TABLE semantic_remediation_unaffected_v730 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    definition.current_version_id,
    definition.production_version_id,
    definition.definition_revision,
    definition.description
FROM push_evaluator_template_definitions definition
WHERE NOT EXISTS (
    SELECT 1
      FROM semantic_remediation_seed_v730 seed
     WHERE seed.evaluator_code = definition.evaluator_code
);

CREATE TEMP TABLE semantic_remediation_base_v730 ON COMMIT DROP AS
SELECT
    seed.*,
    definition.current_version_id AS base_version_id,
    definition.definition_revision AS base_definition_revision,
    definition.description AS base_definition_description,
    version.version_number,
    version.content_version,
    version.content_json,
    version.compiled_prompt AS base_compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM semantic_remediation_seed_v730 seed
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $base_guard_v730$
DECLARE
    invalid_rows text;
BEGIN
    SELECT string_agg(
               source.evaluator_code || ':' || concat_ws(
                   ',',
                   CASE WHEN source.version_number <
                                  source.minimum_base_version
                        THEN 'version=' || source.version_number
                            || '/minimum=' || source.minimum_base_version
                            || '/audited=' || source.audited_base_version END,
                   CASE WHEN source.content_json #>>
                                  '{sourceTrace,contributionOwner}' IS NOT NULL
                                  AND source.content_json #>>
                                  '{sourceTrace,contributionOwner}' <>
                                  source.evaluator_code
                        THEN 'owner' END,
                    CASE WHEN source.content_json #>>
                                  '{rendererConfiguration,promptTemplate}'
                                  IS DISTINCT FROM
                                  source.base_compiled_prompt
                        THEN 'renderer-prompt' END,
                    CASE WHEN source.runtime_configuration_json #>>
                                  '{output,schemaVersion}' IS DISTINCT FROM
                                  'configurable-evaluator-score-v2'
                        THEN 'schema' END,
                    CASE WHEN source.runtime_configuration_json #>>
                                  '{output,scoreScale,mode}' IS DISTINCT FROM
                                  'CONTINUOUS'
                        THEN 'scale' END,
                    CASE WHEN source.runtime_configuration_json #>>
                                  '{output,evidenceRequired}' IS DISTINCT FROM
                                  'true'
                        THEN 'evidence' END
               ),
               '; '
           )
      INTO invalid_rows
      FROM semantic_remediation_base_v730 source
     WHERE source.version_number < source.minimum_base_version
        OR (
            source.content_json #>> '{sourceTrace,contributionOwner}'
                IS NOT NULL
            AND source.content_json #>> '{sourceTrace,contributionOwner}' <>
                source.evaluator_code
        )
        OR source.content_json #>>
              '{rendererConfiguration,promptTemplate}' IS DISTINCT FROM
              source.base_compiled_prompt
        OR source.runtime_configuration_json #>>
              '{output,schemaVersion}' IS DISTINCT FROM
              'configurable-evaluator-score-v2'
        OR source.runtime_configuration_json #>>
              '{output,scoreScale,mode}' IS DISTINCT FROM 'CONTINUOUS'
        OR source.runtime_configuration_json #>>
              '{output,evidenceRequired}' IS DISTINCT FROM 'true';

    IF (SELECT count(*) FROM semantic_remediation_base_v730) <> 5
       OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Unexpected semantic remediation base before V730: invalid=%',
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$base_guard_v730$;

CREATE TEMP TABLE semantic_remediation_successor_v730 ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        jsonb_set(
            jsonb_set(
                jsonb_set(
                    jsonb_set(
                        source.content_json,
                        '{rendererConfiguration,promptTemplate}',
                        to_jsonb(source.compiled_prompt),
                        true
                    ),
                    '{objective}',
                    to_jsonb(source.objective),
                    true
                ),
                '{examples}',
                source.examples,
                true
            ),
            '{sourceTrace}',
            coalesce(source.content_json -> 'sourceTrace', '{}'::jsonb)
                || jsonb_build_object(
                    'traceVersion', coalesce(
                        source.content_json #>> '{sourceTrace,traceVersion}',
                        'push-evaluator-source-trace-v1'
                    ),
                    'sourceClauseIds', coalesce(
                        source.content_json #> '{sourceTrace,sourceClauseIds}',
                        '[]'::jsonb
                    ) || jsonb_build_array(source.source_clause_id),
                    'sourceDigests', coalesce(
                        source.content_json #> '{sourceTrace,sourceDigests}',
                        jsonb_build_array(
                            'ea7f47ff308f9a9d973c828a0e7714841e45c95418cccdec0027b5e02270ff12'
                        )
                    ),
                    'scopeStatement', coalesce(
                        source.content_json #>> '{sourceTrace,scopeStatement}',
                        source.objective
                    ),
                    'contributionOwner', coalesce(
                        source.content_json #>> '{sourceTrace,contributionOwner}',
                        source.evaluator_code
                    ),
                    'overlapExclusions', coalesce(
                        source.content_json #> '{sourceTrace,overlapExclusions}',
                        '[]'::jsonb
                    )
                ),
            true
        ),
        '{contentVersion}',
        to_jsonb('push-evaluator-template-content-v4'::text),
        true
    ) AS successor_content_json
FROM semantic_remediation_base_v730 source;

DO $prompt_guard_v730$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM semantic_remediation_successor_v730 source
         WHERE source.compiled_prompt = source.base_compiled_prompt
            OR octet_length(convert_to(source.compiled_prompt, 'UTF8')) + 9 >
                  16384
            OR btrim(source.compiled_prompt) NOT LIKE
                  'ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ.%'
            OR source.compiled_prompt NOT LIKE
                  '%полями reason, evidence, score именно в этом порядке%'
            OR source.compiled_prompt NOT LIKE
                  '%затем последним вычислите score%'
            OR source.content_json #> '{applicability}' IS DISTINCT FROM
                  source.successor_content_json #> '{applicability}'
            OR source.successor_content_json #>>
                  '{rendererConfiguration,promptTemplate}' <>
                  source.compiled_prompt
            OR source.successor_content_json #>> '{objective}' <>
                  source.objective
            OR source.successor_content_json -> 'examples' IS DISTINCT FROM
                  source.examples
            OR jsonb_array_length(source.examples) < 3
            OR NOT EXISTS (
                SELECT 1
                  FROM jsonb_array_elements(source.examples) example
                 WHERE example ->> 'kind' = 'GOOD'
            )
            OR NOT EXISTS (
                SELECT 1
                  FROM jsonb_array_elements(source.examples) example
                 WHERE example ->> 'kind' = 'BAD'
            )
            OR NOT EXISTS (
                SELECT 1
                  FROM jsonb_array_elements(source.examples) example
                 WHERE example ->> 'kind' = 'BOUNDARY'
            )
            OR NOT coalesce((
                source.successor_content_json #>
                    '{sourceTrace,sourceClauseIds}'
            ) ? source.source_clause_id, false)
            OR source.successor_content_json #>>
                  '{sourceTrace,traceVersion}' IS DISTINCT FROM
                  'push-evaluator-source-trace-v1'
            OR source.successor_content_json #>> '{contentVersion}'
                  IS DISTINCT FROM 'push-evaluator-template-content-v4'
            OR source.successor_content_json #>>
                  '{sourceTrace,contributionOwner}' IS DISTINCT FROM
                  source.evaluator_code
            OR jsonb_array_length(source.successor_content_json #>
                  '{sourceTrace,sourceDigests}') < 1
            OR btrim(source.successor_content_json #>>
                  '{sourceTrace,scopeStatement}') = ''
            OR (
                source.evaluator_code = 'TOV_PART_INDEPENDENCE'
                AND (
                    source.compiled_prompt NOT LIKE
                        '%«эта овощная смесь»%«в этом йогурте»%'
                    OR source.compiled_prompt NOT LIKE
                        '%Не считайте скрытой ссылкой согласованный определитель%'
                    OR source.compiled_prompt LIKE
                        '%найдите явно названную опору раньше%'
                )
            )
            OR (
                source.evaluator_code = 'TOV_CONCISE_STYLE'
                AND (
                    source.compiled_prompt NOT LIKE
                        '%«Йогурт от простуды»%«Краковская колбаса уже в приложении»%'
                    OR source.compiled_prompt NOT LIKE
                        '%«Краковская колбаса подходит для гриля»%'
                    OR source.compiled_prompt NOT LIKE
                        '%повтор сценария между полями находится вне области%'
                )
            )
            OR (
                source.evaluator_code = 'TOV_SEMANTIC_REDUNDANCY'
                AND source.compiled_prompt NOT LIKE
                    '%«Без сахара» означает отсутствие сахара вообще%«нет добавленного сахара»%'
            )
            OR (
                source.evaluator_code = 'TOV_RUSSIAN_COLLOCATION'
                AND (
                    source.compiled_prompt NOT LIKE
                        '%оздоровительное обещание, а не дефект лексической сочетаемости%'
                    OR source.compiled_prompt NOT LIKE
                        '%reason обязан назвать%минимальную отличающуюся замену%'
                    OR source.compiled_prompt LIKE '%физическое свойство%'
                    OR source.compiled_prompt LIKE '%Сочный тост из хлеба%'
                )
            )
            OR (
                source.evaluator_code = 'TOV_FORMAT_FIT'
                AND (
                    source.compiled_prompt NOT LIKE
                        '%«связность», «условия», «понятность», «пригодность»%'
                    OR source.compiled_prompt NOT LIKE
                        '%Не используйте латинские однобуквенные метки%'
                    OR source.compiled_prompt LIKE '%T=%'
                    OR source.compiled_prompt LIKE '%C=%'
                    OR source.compiled_prompt LIKE '%S=%'
                    OR source.compiled_prompt LIKE '%P=%'
                    OR source.compiled_prompt LIKE '%Product-first%'
                )
            )
    ) THEN
        RAISE EXCEPTION
            'V730 semantic remediation prompt construction failed'
            USING ERRCODE = '23514';
    END IF;
END
$prompt_guard_v730$;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    source.successor_version_id,
    source.evaluator_code,
    source.version_number + 1,
    source.base_version_id,
    'push-evaluator-template-content-v4',
    source.successor_content_json,
    source.compiled_prompt,
    encode(
        digest(
            convert_to(source.successor_content_json::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    encode(
        digest(
            convert_to('PQEV1', 'UTF8')
            || int4send(octet_length(
                convert_to(source.compiled_prompt, 'UTF8')
            ))
            || convert_to(source.compiled_prompt, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    source.model_configuration_json,
    source.runtime_configuration_json,
    source.lint_issues_json,
    encode(
        digest(
            convert_to(
                'v730:' || source.successor_version_id::text,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    encode(
        digest(
            convert_to(
                'v730-request:' || source.successor_version_id::text,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    'semantic-remediation-v730',
    statement_timestamp()
FROM semantic_remediation_successor_v730 source;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'semantic-remediation-v730',
    updated_at = statement_timestamp()
FROM semantic_remediation_successor_v730 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id
  AND definition.definition_revision = source.base_definition_revision;

DO $verify_v730$
DECLARE
    invalid_rows text;
BEGIN
    SELECT string_agg(
               source.evaluator_code || ':' || concat_ws(
                   ',',
                    CASE WHEN version.version_number <>
                                   source.version_number + 1
                        THEN 'version' END,
                   CASE WHEN version.compiled_prompt <>
                                  source.compiled_prompt
                        THEN 'prompt' END,
                   CASE WHEN version.model_configuration_json IS DISTINCT FROM
                                  source.model_configuration_json
                        THEN 'model' END,
                   CASE WHEN version.runtime_configuration_json IS DISTINCT FROM
                                  source.runtime_configuration_json
                        THEN 'runtime' END,
                   CASE WHEN version.content_json #> '{applicability}'
                                  IS DISTINCT FROM
                                  source.content_json #> '{applicability}'
                        THEN 'applicability' END,
                   CASE WHEN definition.description IS DISTINCT FROM
                                  source.base_definition_description
                        THEN 'definition-description' END,
                   CASE WHEN definition.current_version_id <>
                                  source.successor_version_id
                              OR definition.production_version_id <>
                                  source.successor_version_id
                        THEN 'definition-binding' END
               ),
               '; '
           )
      INTO invalid_rows
      FROM semantic_remediation_successor_v730 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
       AND version.base_version_id = source.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
     WHERE version.version_number <> source.version_number + 1
        OR version.compiled_prompt <> source.compiled_prompt
        OR version.model_configuration_json IS DISTINCT FROM
              source.model_configuration_json
        OR version.runtime_configuration_json IS DISTINCT FROM
              source.runtime_configuration_json
        OR version.lint_issues_json IS DISTINCT FROM source.lint_issues_json
        OR version.content_json #> '{applicability}' IS DISTINCT FROM
              source.content_json #> '{applicability}'
        OR version.content_json #>>
              '{rendererConfiguration,promptTemplate}' <>
              version.compiled_prompt
        OR version.content_json #>> '{objective}' <> source.objective
        OR version.content_json -> 'examples' IS DISTINCT FROM source.examples
        OR NOT coalesce((
            version.content_json #> '{sourceTrace,sourceClauseIds}'
        ) ? source.source_clause_id, false)
        OR version.content_json #>> '{sourceTrace,traceVersion}'
              IS DISTINCT FROM 'push-evaluator-source-trace-v1'
        OR version.content_version IS DISTINCT FROM
              'push-evaluator-template-content-v4'
        OR version.content_json #>> '{contentVersion}' IS DISTINCT FROM
              version.content_version
        OR version.content_json #>> '{sourceTrace,contributionOwner}'
              IS DISTINCT FROM source.evaluator_code
        OR version.content_digest <> encode(
            digest(convert_to(version.content_json::text, 'UTF8'), 'sha256'),
            'hex'
        )
        OR version.prompt_digest <> encode(
            digest(
                convert_to('PQEV1', 'UTF8')
                || int4send(octet_length(
                    convert_to(version.compiled_prompt, 'UTF8')
                ))
                || convert_to(version.compiled_prompt, 'UTF8'),
                'sha256'
            ),
            'hex'
        )
        OR definition.current_version_id <> source.successor_version_id
        OR definition.production_version_id <> source.successor_version_id
        OR definition.definition_revision <>
              source.base_definition_revision + 1
        OR definition.description IS DISTINCT FROM
              source.base_definition_description;

    IF (SELECT count(*) FROM semantic_remediation_successor_v730) <> 5
       OR invalid_rows IS NOT NULL
       OR EXISTS (
            SELECT 1
              FROM semantic_remediation_unaffected_v730 snapshot
              JOIN push_evaluator_template_definitions definition
                USING (evaluator_code)
             WHERE definition.current_version_id IS DISTINCT FROM
                      snapshot.current_version_id
                OR definition.production_version_id IS DISTINCT FROM
                      snapshot.production_version_id
                OR definition.definition_revision IS DISTINCT FROM
                      snapshot.definition_revision
                OR definition.description IS DISTINCT FROM
                      snapshot.description
       ) THEN
        RAISE EXCEPTION
            'V730 semantic remediation verification failed: invalid=%',
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$verify_v730$;
