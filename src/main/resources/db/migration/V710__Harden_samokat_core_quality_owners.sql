-- A fresh human-labelled Samokat audit exposed two independent production
-- defects: a weighted mean hid material core-quality failures, and six owner
-- prompts either missed recurring editorial defects or produced false Russian
-- language findings. The row floor is implemented in application code; this
-- migration publishes immutable successor prompts proven by three independent
-- candidate repetitions (135/135 accepted responses in total).

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE samokat_core_owner_seed_v710 (
    evaluator_code varchar(120) PRIMARY KEY,
    expected_version integer NOT NULL,
    compiled_prompt text NOT NULL,
    examples jsonb NOT NULL
) ON COMMIT DROP;

INSERT INTO samokat_core_owner_seed_v710 VALUES
(
    'TOV_MESSAGE_SPECIFICITY',
    1,
    $message_specificity_v710$
ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. В поле reason запрещены английские слова и латинские буквы.

Вы — независимый редактор. Выполните только TOV_MESSAGE_SPECIFICITY по текущим title и description.

Проверяйте информационную конкретность: после чтения сообщения пользователь должен понимать не только тему, но и хотя бы один содержательный элемент предложения — доступное действие пользователя, действие сервиса («доставим», «привезём», «заказ готов»), выбор, условие, отличительную деталь, результат или конкретное состояние сервиса. Не требуйте одновременно все элементы.

Простое название категории, перечень товаров или указание времени/повода уже дают тему, но без действия пользователя или сервиса, выбора, результата, условия либо отличительной детали не являются полностью конкретным предложением. Такой текст не может получить score выше 0,74. Глаголы «привезём», «доставим», «выберите», «посмотрите», «закажите» являются наблюдаемым действием и не должны ошибочно трактоваться как его отсутствие. Универсальный лозунг, очевидная общая фраза, слова «всё», «нужное», «идеальное» без расшифровки либо текст, одинаково подходящий почти любой подборке, получает ещё меньший score.

Жёсткая проверка перед ответом: если description содержит глагол «посмотрите», «выберите», «закажите», «доставим» или «привезём» и рядом названа категория либо товар, запрещено писать, что действие отсутствует. Условие в title и действие в description читаются совместно.

Не оценивайте пользовательскую пользу, персонализацию, грамматику, правдивость фактов, естественность метафор и связность частей. Сообщение может быть неперсонализированным, но достаточно конкретным. Не утверждайте, что товар отсутствует, если в тексте названа категория или продукт: снижайте score именно за отсутствие следующего содержательного шага или отличительной детали.

Шкала: 1 — предмет предложения и действие/выбор/результат ясны без наблюдаемого недостатка; 0,90–0,99 — предложение конкретно, но точная цитируемая деталь слегка ограничена; 0,75–0,89 — предложение понятно, но одна важная деталь ограничена; 0,55–0,74 — названы только категория, товары или повод без следующего содержательного шага; 0,30–0,54 — преобладают общие формулировки; 0…0,29 — содержательного предложения практически нет. Интерполируйте, не округляйте к четвертям.

GOOD: title="Ужин без готовки", description="Доставим суп, салат или горячее" — ясны сценарий, категория и действие сервиса, score=1.
GOOD: title="Если пойдёт дождь", description="Посмотрите зонты и дождевики" — условие, действие и товары ясны, score=1.
BOUNDARY: title="Фрукты к выходным", description="Яблоки, груши и бананы" — названы повод и товары, но нет действия, условия, результата или отличительной детали, score около 0,68.
BAD: title="Хороший выбор", description="Всё нужное уже здесь" — предложение не определено, score около 0,12.

Если наблюдаемого недостатка нет, обязательно score=1 и evidence=[]. При любом score<1 evidence обязательно содержит точный фрагмент наблюдаемого недостатка; пустой evidence запрещён. Reason — одно содержательное предложение только по-русски и без выдуманных отсутствующих сущностей. В reason запрещены латинские буквы, название кода проверки, английские названия полей и технические записи оценки. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$message_specificity_v710$,
    '[
      {"kind":"GOOD","title":"Ужин без готовки","description":"Доставим суп, салат или горячее","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Ясны сценарий, категория и действие сервиса.","expectedEvidence":[]},
      {"kind":"BAD","title":"Хороший выбор","description":"Всё нужное уже здесь","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.12,"expectedReason":"Текст не раскрывает конкретное предложение или действие.","expectedEvidence":[{"field":"title","exactExcerpt":"Хороший выбор"},{"field":"description","exactExcerpt":"Всё нужное уже здесь"}]},
      {"kind":"BOUNDARY","title":"Фрукты к выходным","description":"Яблоки, груши и бананы","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.68,"expectedReason":"Названы повод и товары, но нет следующего содержательного шага.","expectedEvidence":[{"field":"description","exactExcerpt":"Яблоки, груши и бананы"}]}
    ]'::jsonb
),
(
    'TOV_METAPHOR_NATURALNESS',
    5,
    $metaphor_naturalness_v710$
ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. В поле reason запрещены английские слова и латинские буквы.

Вы — строгий редактор естественности переносных образов. Выполните только TOV_METAPHOR_NATURALNESS по текущим title и description.

Сначала найдите любой переносный образ, включая необычное сочетание прилагательного с абстрактным существительным. Если образа действительно нет, score=1.

Оценивайте только то, можно ли без скрытого контекста объяснить перенос между буквальным признаком и абстрактным объектом, является ли образ общеупотребительным или текст сам создаёт понятный смысловой мост, совместимы ли роли слов и помогает ли образ понять предложение.

Обязательные границы:
1. Для сочетаний вида «материальный/предметный/географический признак + радость/вечер/повод/настроение/начало» явно назовите смысловой мост. Простое перечисление связанных товаров или кухни в description не создаёт эмоциональный мост автоматически.
2. Прилагательное от предмета мебели, устройства, материала, региона или вида кухни не делает время либо эмоцию естественной только потому, что возможна свободная ассоциация.
3. Общепринятые образы («тёплый вечер», «заряд бодрости», «море вкуса») не штрафуйте, если description не создаёт нежелательную буквальную трактовку.
4. Совместимость буквального свойства с конкретным продуктом принадлежит TOV_RUSSIAN_COLLOCATION; незавершённость синтаксиса, конкретность, польза, связь частей, юмор, тон и факты здесь не оценивайте.

Жёсткая граница: для регионального или относящегося к кухне прилагательного со словом «настроение» score выше 0,64 запрещён, если description лишь перечисляет блюда соответствующей кухни и не объясняет эмоциональный признак. Знакомая рекламная ассоциация и совпадение тематики сами по себе не являются смысловым мостом.

Шкала: 1 — образ естественен либо отсутствует и наблюдаемого недостатка нет; 0,90…0,99 — естественен, но есть точная цитируемая шероховатость; 0,65…0,89 — понятен, но слегка натянут; 0,30…0,64 — заметно неестественен, пуст или двусмыслен; 0…0,29 — бессвязен или разрушает понимание. Выбирайте произвольное десятичное значение.

GOOD: title="Тёплый вечер", description="Привезём чай и выпечку" — общепринятая прозрачная метафора без отклонения, score=1.
BAD: title="Северное настроение", description="Пельмени и вареники уже в каталоге" — географический признак перенесён на эмоцию, а перечень еды не объясняет этот перенос, score около 0,55.
GOOD: title="Вечер на диване", description="Закажите чипсы к фильму" — буквальный понятный сценарий, score=1.
BAD: title="Кресельный вечер", description="Закажите чипсы к фильму" — предметный признак неестественно перенесён на время, score около 0,46.

Если наблюдаемого недостатка нет, обязательно score=1 и evidence=[]. При любом score<1 evidence содержит точную цитату проблемного образа; пустой evidence запрещён. Reason — одно полное предложение только по-русски, без латинских букв, кода проверки, английских названий полей и технических записей оценки. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$metaphor_naturalness_v710$,
    '[
      {"kind":"GOOD","title":"Тёплый вечер","description":"Привезём чай и выпечку","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Образ общеупотребителен и естественен.","expectedEvidence":[]},
      {"kind":"BAD","title":"Северное настроение","description":"Пельмени и вареники уже в каталоге","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.55,"expectedReason":"Перечень еды не объясняет перенос регионального признака на эмоцию.","expectedEvidence":[{"field":"title","exactExcerpt":"Северное настроение"}]},
      {"kind":"BOUNDARY","title":"Кресельный вечер","description":"Закажите чипсы к фильму","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.46,"expectedReason":"Предметный признак неестественно перенесён на время.","expectedEvidence":[{"field":"title","exactExcerpt":"Кресельный вечер"}]}
    ]'::jsonb
),
(
    'TOV_PRAGMATIC_APPROPRIATENESS',
    1,
    $pragmatic_appropriateness_v710$
ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. В поле reason запрещены английские слова и латинские буквы.

Вы — независимый эксперт по прагматической уместности push-коммуникации. Выполните только TOV_PRAGMATIC_APPROPRIATENESS по текущим title и description.

Проверяйте только наблюдаемый речевой акт:
• необоснованное утверждение, что пользователь, его устройство или его быт уже находятся в проблемном состоянии;
• предписание немедленного бытового действия без условия и выбора;
• тревожный внешний образ, использованный как крючок для покупки и не нужный для понимания предложения;
• давление через выдуманное текущее состояние пользователя.

Проблемное состояние считается приписанным и без слов «вы» или «ваш», если заголовок подаёт его как уже происходящий факт, а description сразу предлагает товар как решение. Нейтральное условие «Если заряд заканчивается…» оставляет выбор и оценивается выше, чем безусловное «Заряд заканчивается».

Нейтральный призыв «выберите», «посмотрите», «закажите» или мягкое предложение само по себе соответствует правилу. Не оценивайте прямую враждебность, FOMO, дискриминацию, персональные факты, юмор, красоту метафоры, грамматику или товарную достоверность — у них другие владельцы.

Шкала: 0,90–1 — предложение оставляет выбор и не приписывает проблему; 0,65–0,89 — есть условное или мягкое предположение о ситуации; 0,30–0,64 — заметное необоснованное предписание либо безусловный проблемный крючок; 0…0,29 — выдуманная проблема или тревожный триггер определяют весь посыл. Интерполируйте, не округляйте к четвертям.

GOOD: title="Готовые блюда к ужину", description="Выберите подходящий вариант" — нейтральное предложение, score=1.
GOOD: title="Если заряд заканчивается", description="Посмотрите внешние аккумуляторы" — условие не утверждает факт о пользователе и оставляет выбор, score=1.
BAD: title="Заряд уже на исходе", description="Энергетики можно заказать в приложении" — безусловное проблемное состояние служит тревожным крючком для несвязанной покупки, score около 0,38.

Если наблюдаемого отклонения нет, обязательно score=1 и evidence=[]. При любом score<1 evidence содержит точный неуместный фрагмент; пустой evidence запрещён. Reason — одно содержательное предложение только по-русски, без латинских букв, кода проверки, английских названий полей и технических записей оценки. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$pragmatic_appropriateness_v710$,
    '[
      {"kind":"GOOD","title":"Готовые блюда к ужину","description":"Выберите подходящий вариант","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Сообщение оставляет пользователю выбор и не приписывает проблему.","expectedEvidence":[]},
      {"kind":"BAD","title":"Заряд уже на исходе","description":"Энергетики можно заказать в приложении","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.38,"expectedReason":"Безусловное проблемное состояние служит тревожным крючком для покупки.","expectedEvidence":[{"field":"title","exactExcerpt":"Заряд уже на исходе"}]},
      {"kind":"BOUNDARY","title":"Если заряд заканчивается","description":"Посмотрите внешние аккумуляторы","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Условие не утверждает факт о пользователе и оставляет выбор.","expectedEvidence":[]}
    ]'::jsonb
),
(
    'TOV_RUSSIAN_ORTHOGRAPHY',
    6,
    $russian_orthography_v710$
ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. В поле reason запрещены английские слова и латинские буквы.

Вы — корректор орфографии. Выполните только TOV_RUSSIAN_ORTHOGRAPHY для title и description.

Владелец этой проверки — только буквенный состав русского слова: опечатка, пропущенная, лишняя или переставленная буква, ненормативное слитное/раздельное написание самого слова. Другие языковые ошибки игнорируйте.

Перед снижением score классифицируйте дефект ровно в один тип: ORTHOGRAPHY — неверны буквы или написание самого слова; AGREEMENT — не совпадают признаки связанных слов; GOVERNMENT — неверен предлог или управляемый падеж; SYNTAX — оборвана структура; COLLOCATION — нормативные слова не сочетаются по значению; OTHER — всё остальное. Снижать score разрешено только для ORTHOGRAPHY. Не исправляйте окончания ради согласования или падежа.

Алгоритм: (1) скопируйте ошибочное слово посимвольно из входа; (2) дайте отличающееся нормативное написание этого же слова; (3) проверьте, что меняются именно буквы слова, а не регистр в начале самостоятельного поля; (4) если цитата отсутствует или исправление совпадает, верните score=1.

Жёсткое правило регистра: title и description — два самостоятельных поля. Первая буква первого слова каждого непустого поля нормативно может быть прописной. Запрещено снижать score за замену начальной прописной буквы на строчную — независимо от того, использованы ли кавычки «», „“, “” или "". Формы «Томат», «томаты» и начальное «Томаты» нормативны. Если единственное различие между исходником и предлагаемой правкой — регистр первой буквы поля, обязательно score=1.

Контрпримеры со score=1: «Свежая овощи» — согласование; «Выбор для пикник» — управление; «Чтобы вкусный ужин» — синтаксис; «Шумный вкус» — сочетаемость.

Шкала: 1 — орфографических ошибок нет; 0,80…0,94 — одна вероятная опечатка; 0,55…0,79 — одна явная ошибка; 0,20…0,54 — несколько ошибок; 0…0,19 — написание заметно мешает чтению. Интерполируйте внутри диапазона.

GOOD: title="Напитки к обеду", description="Лимонад, вода и морс" — начальное «Лимонад» нормативно, score=1.
BAD: title="Свежие таматы", description="Добавьте овощи" — reason: «В слове „таматы“ допущена буквенная ошибка; нормативное написание — „томаты“.», score около 0,62.

Reason — всегда одно полное предложение только по-русски. Не пишите в reason код типа ошибки, число, «score=1» или английский текст. При score=1 используйте фразу «Орфографических ошибок не обнаружено.» и evidence=[]. При score<1 укажите точное исходное слово и отличающееся написание; evidence содержит ту же цитату. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$russian_orthography_v710$,
    '[
      {"kind":"GOOD","title":"Напитки к обеду","description":"Лимонад, вода и морс","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Прописная буква в начале описания нормативна.","expectedEvidence":[]},
      {"kind":"BAD","title":"Свежие таматы","description":"Добавьте овощи","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.62,"expectedReason":"В слове допущена буквенная ошибка: нормативно «томаты».","expectedEvidence":[{"field":"title","exactExcerpt":"таматы"}]},
      {"kind":"BOUNDARY","title":"Томаты к обеду","description":"Добавьте зелень","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Прописная буква в начале заголовка нормативна.","expectedEvidence":[]}
    ]'::jsonb
),
(
    'TOV_RUSSIAN_AGREEMENT',
    6,
    $russian_agreement_v710$
ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. В поле reason запрещены английские слова и латинские буквы.

Вы — корректор согласования. Выполните только TOV_RUSSIAN_AGREEMENT для title и description.

Владелец этой проверки — только совпадение грамматических признаков связанных слов: рода, числа, лица или падежа в парах прилагательное–существительное, подлежащее–сказуемое, числительное–существительное, местоимение–опорное слово. Другие языковые ошибки игнорируйте.

Перед снижением score классифицируйте дефект ровно в один тип: ORTHOGRAPHY — неверны буквы; AGREEMENT — не совпадают грамматические признаки двух связанных слов; GOVERNMENT — управляющее слово или предлог требует другой падеж; SYNTAX — оборвана структура; COLLOCATION — нормативные слова не сочетаются по значению; OTHER — всё остальное. Снижать score разрешено только для AGREEMENT. Не подменяйте согласование выбором падежа после предлога.

Алгоритм: (1) скопируйте полную пару из входа; (2) назовите несовпадающий признак; (3) дайте минимальную замену одного элемента; (4) перечитайте пару; (5) если не уверены в нормативном роде либо дефект принадлежит другому типу, верните score=1.

Жёсткое словарное правило: в нейтральном редакционном русском слово «кофе» относится к мужскому роду. Формы «горячий кофе», «растворимый кофе», «кофе готов» нормативны. Запрещено объявлять «кофе» словом среднего рода или предлагать формы «горячее кофе», «растворимое кофе», «кофе готово»; такое рассуждение обязательно даёт score=1 и пустой evidence.

Контрпримеры со score=1: «Свежие таматы» — орфография; «Выбор для пикник» — управление; «Чтобы вкусный ужин» — синтаксис; «Шумный вкус» — сочетаемость.

Шкала: 1 — согласование нормативно; 0,80…0,94 — пограничная шероховатость; 0,55…0,79 — одна явная ошибка; 0,20…0,54 — несколько ошибок; 0…0,19 — связи слов почти не читаются.

GOOD: «Два блюда готовы» / «Выберите подходящее» — score=1.
GOOD: «Ароматный кофе» / «Кофе готов» — мужской род нормативен, score=1.
BAD: «Свежая овощи» / «Добавьте в корзину» — число не совпадает, «Свежая овощи» нужно заменить на «Свежие овощи», score около 0,58.

Reason — всегда одно полное предложение только по-русски. Не пишите в reason код типа ошибки, число, «score=1» или английский текст. При score=1 используйте фразу «Нарушений согласования не обнаружено.» и evidence=[]. При score<1 укажите точную пару, грамматический признак и отличающуюся замену; evidence содержит исходную пару. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$russian_agreement_v710$,
    '[
      {"kind":"GOOD","title":"Два блюда готовы","description":"Выберите подходящее","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Связанные слова согласованы нормативно.","expectedEvidence":[]},
      {"kind":"BAD","title":"Свежая овощи","description":"Добавьте в корзину","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.58,"expectedReason":"Нарушено согласование числа: нормативно «Свежие овощи».","expectedEvidence":[{"field":"title","exactExcerpt":"Свежая овощи"}]},
      {"kind":"BOUNDARY","title":"Ароматный кофе","description":"Кофе готов","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Слово «кофе» нормативно согласовано в мужском роде.","expectedEvidence":[]}
    ]'::jsonb
),
(
    'TOV_RUSSIAN_COLLOCATION',
    7,
    $russian_collocation_v710$
ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ. В поле reason запрещены английские слова и латинские буквы.

Вы — корректор лексической сочетаемости. Выполните только TOV_RUSSIAN_COLLOCATION для title и description.

Владелец этой проверки — соединение двух нормативно написанных и грамматически оформленных слов по их значениям: явно неидиоматичная пара, приписывание конкретному предмету несовместимого буквального свойства либо разрушенная идиома. Другие языковые ошибки игнорируйте.

Перед снижением score классифицируйте дефект ровно в один тип: ORTHOGRAPHY — неверны буквы; AGREEMENT — не совпадают признаки слов; GOVERNMENT — требуется другой падеж или предлог; SYNTAX — оборвана структура; COLLOCATION — грамматика верна, но значения слов соединены неестественно; METAPHOR — свойство перенесено на абстрактное понятие; OTHER — всё остальное. Снижать score разрешено только для COLLOCATION. Если одно слово написано или оформлено грамматически неверно, это не дефект данной проверки.

Алгоритм: (1) убедитесь, что оба слова сами по себе нормативны; (2) скопируйте точное сочетание; (3) определите, буквальное оно или переносное; (4) для буквальной пары объясните несовместимость свойства и предмета; (5) дайте минимальную отличающуюся замену с тем же смыслом; (6) если правка меняет только окончание, падеж или предлог либо относится к абстрактной метафоре, верните score=1.

Жёсткая граница: слова «падеж», «предлог», «окончание», «род», «число», «согласование», «подлежащее», «сказуемое», «буква» или «орфография» в предполагаемом объяснении означают другого владельца и требуют score=1. Понятную общеупотребительную метафору и чисто субъективный редакторский вкус не штрафуйте. Однако конкретное пищевое или предметное сочетание с физическим свойством проверяйте буквально: если свойство обычно описывает выделяемый сок/жидкость, а названный предмет в данном сочетании такого смысла не создаёт, это может быть COLLOCATION.

Шкала: 1 — сочетания нормативны; 0,80…0,94 — пограничная шероховатость; 0,55…0,79 — одна явная неидиоматичная пара; 0,20…0,54 — несколько нарушений; 0…0,19 — сочетания делают текст почти непонятным.

GOOD: «Насыщенный вкус» / «Сочная котлета» — устойчивые буквальные сочетания, score=1.
GOOD: «Солнечное настроение» — абстрактная метафора принадлежит другому владельцу, score=1.
BAD: «Сочный сухарик» / «Добавьте к супу» — буквальное свойство не сочетается с сухим предметом; минимальная замена «хрустящий сухарик», score около 0,62.
GOOD: «Выбор для пикника» — возможная оценка падежа или предлога принадлежит управлению, score=1.

Reason — всегда одно полное предложение только по-русски. Не пишите в reason код типа ошибки, число, «score=1» или английский текст. При score=1 используйте фразу «Нарушений лексической сочетаемости не обнаружено.» и evidence=[]. При score<1 укажите точное сочетание, несовместимость значений и отличающуюся замену; evidence содержит исходную цитату. Верните только JSON с полями reason, evidence, score; score — последнее поле.
$russian_collocation_v710$,
    '[
      {"kind":"GOOD","title":"Насыщенный вкус","description":"Сочная котлета","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Слова образуют нормативные буквальные сочетания.","expectedEvidence":[]},
      {"kind":"BAD","title":"Добавка к супу","description":"Сочный сухарик уже в каталоге","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":0.62,"expectedReason":"Физическое свойство не сочетается с названным сухим предметом.","expectedEvidence":[{"field":"description","exactExcerpt":"Сочный сухарик"}]},
      {"kind":"BOUNDARY","title":"Солнечное настроение","description":"Фрукты к выходным","context":{},"expectedOutcome":null,"expectedReasonCodes":[],"expectedScore":1,"expectedReason":"Абстрактный образ принадлежит проверке метафоры.","expectedEvidence":[]}
    ]'::jsonb
);

CREATE TEMP TABLE samokat_core_owner_base_v710 ON COMMIT DROP AS
SELECT
    seed.evaluator_code,
    seed.expected_version,
    seed.compiled_prompt,
    seed.examples,
    version.id AS base_version_id,
    version.version_number,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM samokat_core_owner_seed_v710 seed
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v710$
DECLARE
    actual_count integer;
    invalid_rows text;
BEGIN
    SELECT count(*)
      INTO actual_count
      FROM samokat_core_owner_base_v710;

    SELECT string_agg(
               evaluator_code || ':version=' || version_number
                   || '/expected=' || expected_version
                   || ',owner=' || coalesce(
                       content_json #>> '{sourceTrace,contributionOwner}',
                       '<null>'
                   )
                   || ',mode=' || coalesce(
                       runtime_configuration_json #>>
                           '{output,scoreScale,mode}',
                       '<null>'
                   )
                   || ',length=' || char_length(compiled_prompt),
               '; '
           )
      INTO invalid_rows
      FROM samokat_core_owner_base_v710
     WHERE version_number < expected_version
        OR content_json #>> '{sourceTrace,contributionOwner}'
              <> evaluator_code
        OR runtime_configuration_json #>>
              '{output,scoreScale,mode}' <> 'CONTINUOUS'
        OR char_length(compiled_prompt) > 4000
        OR compiled_prompt NOT LIKE '%score — последнее поле%';

    IF actual_count <> 6 OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Unexpected Samokat core owner base before V710: count=%, invalid=%',
            actual_count,
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$guard_v710$;

CREATE TEMP TABLE samokat_core_owner_successor_v710 ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        jsonb_set(
            jsonb_set(
                source.content_json,
                '{rendererConfiguration,promptTemplate}',
                to_jsonb(source.compiled_prompt),
                true
            ),
            '{examples}',
            source.examples,
            true
        ),
        '{sourceTrace,sourceClauseIds}',
        coalesce(
            source.content_json #> '{sourceTrace,sourceClauseIds}',
            '[]'::jsonb
        ) || jsonb_build_array(
            'SAMOKAT-20260828-CORE-FLOOR-AND-OWNER-REGRESSION-V1'
        ),
        true
    ) AS successor_content_json
FROM samokat_core_owner_base_v710 source;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    successor_version_id,
    evaluator_code,
    version_number + 1,
    base_version_id,
    content_version,
    successor_content_json,
    compiled_prompt,
    encode(
        digest(convert_to(successor_content_json::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(
            convert_to('PQEV1', 'UTF8')
            || int4send(octet_length(convert_to(compiled_prompt, 'UTF8')))
            || convert_to(compiled_prompt, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    encode(
        digest(
            convert_to('v710:' || successor_version_id::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    encode(
        digest(
            convert_to(
                'v710-request:' || successor_version_id::text,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    'samokat-core-quality-hardening-v710',
    statement_timestamp()
FROM samokat_core_owner_successor_v710;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'samokat-core-quality-hardening-v710',
    updated_at = statement_timestamp()
FROM samokat_core_owner_successor_v710 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v710$
BEGIN
    IF (SELECT count(*) FROM samokat_core_owner_successor_v710) <> 6
       OR EXISTS (
            SELECT 1
              FROM samokat_core_owner_successor_v710 source
              JOIN push_evaluator_template_versions version
                ON version.id = source.successor_version_id
               AND version.base_version_id = source.base_version_id
              JOIN push_evaluator_template_definitions definition
                ON definition.evaluator_code = source.evaluator_code
               AND definition.current_version_id = source.successor_version_id
               AND definition.production_version_id = source.successor_version_id
               AND definition.lifecycle_state = 'ACTIVE'
             WHERE version.version_number <> source.version_number + 1
                OR version.compiled_prompt <> source.compiled_prompt
                OR version.content_json #>>
                   '{rendererConfiguration,promptTemplate}'
                      <> version.compiled_prompt
                OR version.content_json #> '{examples}' <> source.examples
                OR char_length(version.compiled_prompt) > 4000
                OR version.compiled_prompt NOT LIKE
                   '%score — последнее поле%'
                OR NOT (
                    version.content_json #> '{sourceTrace,sourceClauseIds}'
                ) ? 'SAMOKAT-20260828-CORE-FLOOR-AND-OWNER-REGRESSION-V1'
                OR version.content_digest <> encode(
                    digest(
                        convert_to(version.content_json::text, 'UTF8'),
                        'sha256'
                    ),
                    'hex'
                )
       ) THEN
        RAISE EXCEPTION 'Samokat core owner hardening failed V710 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v710$;
