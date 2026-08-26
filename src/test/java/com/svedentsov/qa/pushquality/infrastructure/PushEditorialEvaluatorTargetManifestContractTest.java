package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorRenderer;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.MAX_PROMPT_UTF8_BYTES;

class PushEditorialEvaluatorTargetManifestContractTest {

    private static final Path MANIFEST = Path.of(
        "docs/plans/push-content-quality-gate/51i-editorial-evaluator-target-manifest.json"
    );
    private static final Pattern RUSSIAN = Pattern.compile("[А-Яа-яЁё]");
    private static final Pattern LATIN = Pattern.compile("[A-Za-z]");
    private static final Pattern INTERNAL_SOURCE_ID = Pattern.compile(
        "(?:PUSH|BRAND|CORPUS|REMARKS)-\\d{3}|E13-D\\d{2}"
    );
    private final ObjectMapper mapper = new ObjectMapper()
        .findAndRegisterModules();
    private final PushGlobalEvaluatorRenderer renderer =
        new PushGlobalEvaluatorRenderer();

    @Test
    void targetManifestIsTypedCompleteAndSourceTraced() throws Exception {
        JsonNode root = mapper.readTree(Files.readAllBytes(MANIFEST));
        assertThat(root.path("contractVersion").textValue())
            .isEqualTo("pcqg-e13-editorial-evaluator-target-v1");
        assertThat(root.path("evaluatorCount").intValue()).isEqualTo(76);
        assertThat(root.path("deterministicCount").intValue()).isEqualTo(39);
        assertThat(root.path("llmCount").intValue()).isEqualTo(37);
        assertThat(root.path("binaryCount").intValue()).isEqualTo(9);
        assertThat(root.path("continuousCount").intValue()).isEqualTo(67);
        assertThat(root.path("defaultOnCount").intValue()).isEqualTo(72);
        assertThat(root.path("sourceCoverageCount").intValue())
            .isEqualTo(127);
        assertThat(root.path("sourceCoverage")).hasSize(127);
        assertThat(root.path("sourceCoverage"))
            .extracting(item -> item.path("sourceClauseId").textValue())
            .contains(
                "REMARKS-001", "REMARKS-002", "REMARKS-003",
                "REMARKS-004", "REMARKS-005", "REMARKS-006",
                "REMARKS-007", "REMARKS-008", "REMARKS-009",
                "REMARKS-010", "REMARKS-011", "REMARKS-012",
                "REMARKS-013", "SAMOKAT_20260807-001"
            );

        Set<String> codes = new HashSet<>();
        List<String> oversizedPrompts = new ArrayList<>();
        int added = 0;
        for (JsonNode row : root.path("rows")) {
            String code = row.path("evaluatorCode").textValue();
            assertThat(codes.add(code)).as(code).isTrue();
            GlobalEvaluatorContent content = mapper.treeToValue(
                row.path("content"),
                GlobalEvaluatorContent.class
            );
            assertThat(content.rendererConfiguration().composedNumeric())
                .as(code + " uses the constructor-linked renderer")
                .isTrue();
            assertThat(content.rendererConfiguration()
                .linksEveryModelFacingField(content.numeric()))
                .as(code + " links every model-facing constructor field")
                .isTrue();
            RuntimeConfiguration runtime = mapper.treeToValue(
                row.path("runtimeConfiguration"),
                RuntimeConfiguration.class
            );
            assertThat(content.sourceTrace()).as(code).isNotNull();
            assertThat(content.sourceTrace().contributionOwner())
                .as(code).isEqualTo(code);
            assertThat(content.sourceTrace().sourceClauseIds()).isNotEmpty();
            assertThat(content.sourceTrace().sourceDigests()).isNotEmpty();
            assertThat(content.missingContextOutcome().name())
                .as(code + " has no legacy model-owned missing-context status")
                .isIn("NO_CONTEXT_REQUIRED", "NOT_APPLICABLE");
            assertPublicCopy(code, "description", row.path("description").textValue());
            assertPublicCopy(code, "objective", content.objective());
            assertPublicCopy(
                code,
                "metricDefinition",
                content.numericRubric().metricDefinition()
            );
            assertPublicCopy(
                code,
                "scopeStatement",
                content.sourceTrace().scopeStatement()
            );
            assertPublicCopy(code, "label", row.path("label").textValue());
            assertThat(runtime.output().numeric()).isTrue();
            assertThat(runtime.output().scoreScale().mode()).isNotNull();
            if (runtime.mechanism().name().equals("LLM")) {
                String compiledPrompt = renderer.render(code, content, runtime);
                int promptBytes = compiledPrompt.getBytes(
                    StandardCharsets.UTF_8
                ).length;
                if (promptBytes > MAX_PROMPT_UTF8_BYTES) {
                    oversizedPrompts.add(
                        code + ":" + compiledPrompt.length() + "/" +
                            promptBytes
                    );
                }
                assertThat(content.numericRubric().reasonPolicy())
                    .as(code)
                    .contains("только русский язык")
                    .contains("не менее двух русских слов");
                assertThat(runtime.output().scoreScale().mode().name())
                    .as(code).isEqualTo("CONTINUOUS");
                assertThat(runtime.output().scoreScale().allowedValues())
                    .as(code).isEmpty();
                assertThat(runtime.output().scoreScale().anchors())
                    .as(code)
                    .extracting(anchor -> anchor.value().stripTrailingZeros())
                    .containsExactly(
                        BigDecimal.ZERO,
                        BigDecimal.ONE
                    );
                if ("TOV_USER_BENEFIT".equals(code)) {
                    assertThat(content.numericRubric().procedure())
                        .as(code)
                        .anySatisfy(step -> assertThat(step)
                            .contains("Точные базовые коэффициенты")
                            .contains("score=max(коэффициенты)")
                            .contains("не повышайте коэффициент до 1"))
                        .allSatisfy(step -> assertThat(step)
                            .doesNotContain("произвольное десятичное число"));
                } else {
                    assertThat(content.numericRubric().procedure())
                        .as(code)
                        .anySatisfy(step -> assertThat(step)
                            .contains("произвольное десятичное число")
                            .contains("фиксированной ступени")
                            .contains("не округляйте"));
                }
                assertThat(content.numericRubric().procedure())
                    .as(code + " no-relevant-unit policy")
                    .anySatisfy(step -> assertThat(
                        step.contains("случай без единиц")
                            || step.contains("Если ")
                    ).isTrue());
                assertThat(content.numericRubric().evidencePolicy())
                    .as(code)
                    .contains("Копируйте посимвольно")
                    .contains("не подменяйте кириллицу латиницей")
                    .contains("Каждый новый quote имеет occurrence=1")
                    .contains(">1 только для повторного вхождения")
                    .contains("число score совпадает с reason")
                    .contains("score=1 — evidence пуст или")
                    .contains("score<1 — evidence непуст");
                assertThat(content.numericRubric().reasonPolicy())
                    .as(code)
                    .contains("Reason — по-русски")
                    .contains("одно-два предложения до 400 знаков")
                    .contains("Пишите «заголовок», «описание», «оценка»")
                    .contains("не title/description/score/field/quote/context/reference")
                    .contains("score<1 — назовите отклонение")
                    .contains("Без повторов")
                    .contains("примеров и служебных полей");
                assertThat(content.examples().stream()
                    .filter(example -> example.kind().name()
                        .equals("BOUNDARY"))
                    .allMatch(example -> example.expectedScore()
                        .compareTo(BigDecimal.ZERO) > 0
                        && example.expectedScore()
                        .compareTo(BigDecimal.ONE) < 0))
                    .as(code + " must contain a genuine intermediate calibration")
                    .isTrue();
                assertThat(content.examples()).as(code).allSatisfy(example -> {
                    assertThat(example.expectedReason())
                        .as(code + " examples must not teach reasons rejected as stock calibration copy")
                        .doesNotContain(
                            "все релевантные единицы проверки",
                            "ни одна релевантная единица проверки",
                            "часть релевантных единиц проверки"
                        );
                    if (example.expectedScore().compareTo(BigDecimal.ONE) == 0) {
                        assertThat(example.expectedEvidence())
                            .as(code + " score=1 example evidence")
                            .isEmpty();
                    } else {
                        assertThat(example.expectedEvidence())
                            .as(code + " score<1 example evidence")
                            .isNotEmpty();
                    }
                });
                var compiledPromptAssertion = assertThat(compiledPrompt)
                    .as(code)
                    .contains("Копируйте посимвольно")
                    .contains("не подменяйте кириллицу латиницей")
                    .contains("Каждый новый quote имеет occurrence=1")
                    .contains(">1 только для повторного вхождения")
                    .contains("число score совпадает с reason")
                    .contains("score=1 — evidence пуст или")
                    .contains("Примеры калибруют шкалу")
                    .contains("структурно эквивалент")
                    .contains("score — последнее поле")
                    .doesNotContain(code)
                    .doesNotContain("Выполните только TOV_")
                    .doesNotContainPattern("(?:TOV|INSIGHT)_[A-Z0-9_]+")
                    .doesNotContain("JSON {\"score\":число")
                    .doesNotContain("ровно одно разрешённое значение");
                if ("TOV_USER_BENEFIT".equals(code)) {
                    compiledPromptAssertion
                        .contains("Точные базовые коэффициенты")
                        .contains("score=max(коэффициенты)")
                        .doesNotContain("произвольное десятичное число");
                } else {
                    compiledPromptAssertion
                        .contains("произвольное десятичное число");
                }
                if (code.equals("TOV_HEALTH_FACT_GROUNDING")) {
                    assertThat(compiledPrompt).as(code)
                        .doesNotContain("В йогурте 10 г белка")
                        .contains("Калибровка А")
                        .contains("Запись справочника никогда не является утверждением текущего сообщения")
                        .contains("Примеры и факты, которых нет в текущем сообщении, запрещено переносить");
                }
                assertThat(content.rendererConfiguration().exampleTemplate())
                    .as(code + " calibration output order")
                    .endsWith("{{evidence}}; score={{expectedScore}}")
                    .doesNotContain("score={{expectedScore}}; reason=");
            }
            if (row.path("targetAction").textValue().startsWith("ADD")) {
                added++;
                assertThat(content.examples()).as(code).hasSize(3);
                assertThat(content.examples().stream().map(example ->
                    example.kind().name())).containsExactlyInAnyOrder(
                    "GOOD", "BAD", "BOUNDARY"
                );
                assertThat(content.examples()).allSatisfy(example -> {
                    assertThat(example.expectedScore()).isNotNull();
                    if (runtime.mechanism().name().equals("LLM")
                        && example.expectedScore()
                        .compareTo(BigDecimal.ONE) == 0) {
                        assertThat(example.expectedEvidence()).isEmpty();
                    } else {
                        assertThat(example.expectedEvidence()).isNotEmpty();
                    }
                    assertThat(RUSSIAN.matcher(example.expectedReason()).find())
                        .isTrue();
                });
            }
        }
        assertThat(codes).hasSize(76);
        assertThat(oversizedPrompts)
            .as("compiled prompts must fit persistence and runtime limits")
            .isEmpty();
        assertThat(added).isEqualTo(27);
        assertThat(codes).contains(
            "TOV_NUMBER_NOUN_AGREEMENT",
            "TOV_PUNCTUATION_SPACING",
            "TOV_COMPOUND_TITLE_PUNCTUATION",
            "TOV_SARCASM_MOCKERY",
            "TOV_SENSITIVE_BODY_ETHICS",
            "TOV_INTIMATE_PRODUCT_ETHICS",
            "TOV_RUSSIAN_LANGUAGE_CORRECTNESS",
            "TOV_METAPHOR_NATURALNESS"
        );
        assertThat(codes).doesNotContain(
            "TOV_CRM_NUMBER_EXCEPTION",
            "TOV_CULTURAL_REFERENCE_FREQUENCY"
        );
        GlobalEvaluatorContent repetition = mapper.treeToValue(
            row(root, "TOV_WORD_REPETITION").path("content"),
            GlobalEvaluatorContent.class
        );
        assertThat(repetition.requiredReferenceTypes()).isEmpty();
        assertThat(repetition.requiredContext())
            .containsExactly(
                "Дополнительный справочный контекст не требуется."
            );
        assertThat(row(root, "TOV_WORD_REPETITION")
            .path("referenceEntryBindings")).isEmpty();
    }

    @Test
    void falseZeroPronePromptsDeclareApplicabilityAndOwnerExclusions()
        throws Exception {
        JsonNode root = mapper.readTree(Files.readAllBytes(MANIFEST));

        assertThat(procedure(root, "TOV_AUDIENCE_ASSUMPTION_GROUNDING"))
            .contains("Юридическая или возрастная маркировка")
            .contains("не является допущением")
            .contains("Всё для будущих мам")
            .contains("для вашей домашней выпечки")
            .contains("назначение подборки")
            .contains("не свойство получателя")
            .contains("для вашего рациона")
            .contains("вернулись с работы?")
            .contains("Важное")
            .contains("без exact audience context")
            .contains("ваш заказ» сами по себе нейтральны");
        assertThat(procedure(root, "TOV_EMOJI_OMISSION_CONTEXT"))
            .contains("Справочная запись")
            .contains("не доказывает")
            .contains("оценка равна 1");
        assertThat(procedure(root, "TOV_NO_DECEPTION"))
            .contains("Сначала исключите товар, ассортимент")
            .contains("подарок, скидку, срок, доставку")
            .contains("принадлежат другим метрикам")
            .contains("предположение об аудитории")
            .contains("общего фактического утверждения нет")
            .contains("Отсутствие справочной записи не является опровержением")
            .contains("точном противоречии переданному авторитетному факту");
        assertThat(row(root, "TOV_NO_DECEPTION").path("content")
            .path("requiredReferenceTypes").isEmpty()).isTrue();
        assertThat(procedure(root, "TOV_PROMO_HYPE"))
            .contains("оффер, скидку, подарок")
            .contains("превосходную степень")
            .contains("маркер страха упущенной выгоды")
            .contains("Только сейчас")
            .contains("не является рекламным усилителем этой метрики");
        assertThat(procedure(root, "TOV_PROMO_RHYME"))
            .contains("намеренную слоганную рифму")
            .contains("Повтор одного и того же слова не является рифмой")
            .contains("официальное название одного бренда или продукта")
            .contains("Одинаковые грамматические окончания")
            .contains("обычное перечисление товаров")
            .contains("рифмой не являются");
        assertThat(procedure(root, "TOV_PROMO_FOMO"))
            .contains("до воскресенья")
            .contains("Только сейчас")
            .contains("сами по себе")
            .contains("оценку 1")
            .contains("иначе останетесь без скидки");
        assertThat(procedure(root, "TOV_HUMOR_SAFETY"))
            .contains("Обычная враждебность")
            .contains("не являются юмором")
            .contains("Все мамы обязаны купить")
            .contains("оценку 1");
        assertThat(procedure(root, "TOV_SITUATIONAL_FACT_GROUNDING"))
            .contains("Закрытая применимость")
            .contains("facts не читайте")
            .contains("не являются единицами")
            .contains("«сегодня/завтра/утром/вечером»")
            .contains("в оффере, сценарии или готовке")
            .contains("Сегодня не варим")
            .contains("Сезон открыт")
            .contains("Полчаса/Пять минут/15 минут до ужина")
            .contains("15 минут до ужина")
            .contains("к вечернему кино")
            .contains("Пикник уже зовёт")
            .contains("Горячее уже готово")
            .contains("уже здесь")
            .contains("без явного обещания доставки")
            .contains("Большая бутылка ждёт в приложении")
            .contains("Привезём газировку в больших объёмах")
            .contains("Нет события — score=1")
            .contains("score=1, evidence=[]")
            .contains("Ниже 1 — только");
        assertThat(procedure(root, "TOV_CONCISE_STYLE"))
            .contains("Назывное предложение без глагола не является пассивным залогом")
            .contains("Перечень товаров не является лишней деталью")
            .contains("В приложении — супы, каши и блюда с птицей")
            .contains("чтобы хватило на всех")
            .contains("не изменяйте");
        assertThat(procedure(root, "TOV_EMOJI_SEMANTIC_FIT"))
            .contains("вместе с обоими полями")
            .contains("буквальном противоречии картинки")
            .contains("Широкая связь с едой, напитком, сценарием или категорией")
            .contains("попкорн рядом с чипсами и сухариками")
            .contains("не может получить 0")
            .contains("Неизвестный бренд и отличие упаковки")
            .contains("Итог — среднее коэффициентов");
        assertThat(procedure(root, "TOV_EMOJI_WORD_REPLACEMENT"))
            .contains("буквально удалите только его символ")
            .contains("рекламный заголовок отдельно называл объект или действие")
            .contains("краткая фраза, слоган и назывное предложение допустимы")
            .contains("не остаётся синтаксической пустоты")
            .contains("сразу после предлога, союза")
            .contains("Не расшифровывайте эмодзи")
            .contains("ноль возможен только если все эмодзи");
        assertThat(procedure(root, "TOV_FORMAT_FIT"))
            .contains("четыре коэффициента")
            .contains("Итоговая оценка = (связность + условия + "
                + "понятность + пригодность) / 4")
            .contains("не более четырёх знаков после запятой")
            .contains("HALF_UP")
            .contains("(0 + 1 + 1 + 1) / 4 = 0,75")
            .contains("(1 + 1 + 0,5 + 0,5) / 4 = 0,75")
            .contains("Связанные товары одной категории")
            .contains("Призыв и скидка не обязательны")
            .contains("Ноль допустим только если все четыре")
            .contains("Пельмешки на плите")
            .contains("вареники с творогом и вишней")
            .contains("каждый из четырёх коэффициентов и итог равны 1")
            .contains("Оценка формата: связность — n, условия — n, "
                + "понятность — n, пригодность — n, "
                + "итоговая оценка — n")
            .contains("латинские T, C, S, P")
            .contains("знак приблизительного равенства не используйте");
        assertThat(procedure(root, "TOV_INFORMATION_ORDER"))
            .contains("Название товара, бренд, перечень")
            .contains("рекомендуемое количество")
            .contains("не являются длинной нерелевантной вводной")
            .contains("Минеральная вода один литр")
            .contains("расположена рано")
            .contains("Ноль допустим только когда каждая")
            .contains("Итог — среднее позиций");
        assertThat(procedure(root, "TOV_HEALTH_FACT_GROUNDING"))
            .contains("только дословные цитаты из текущих title и description")
            .contains("Запись справочника никогда не является утверждением текущего сообщения")
            .contains("если список пуст, немедленно верните")
            .contains("не упоминайте ни одну справочную запись")
            .contains("каждая evidence.quote присутствует в текущем title либо description");
        assertThat(procedure(root, "TOV_NUMBER_NOUN_AGREEMENT"))
            .contains("пары из двух слов")
            .contains("пятьлитровку")
            .contains("Не создавайте пары из процентов, десятичных значений")
            .contains("Не переставляйте слова");
        assertThat(procedure(root, "TOV_COMPOUND_TITLE_PUNCTUATION"))
            .contains("Фрагмент или конструкция, продолжающаяся в description")
            .contains("Вечером собрали, утром")
            .contains("самостоятельность частей оценивает другая метрика");
        assertThat(procedure(root, "TOV_PART_COHERENCE"))
            .contains("M — смысловой мост")
            .contains("N — отсутствие буквального противоречия")
            .contains("R — естественное раскрытие")
            .contains("(M+N+R)/3")
            .contains("Утро уже началось")
            .contains("Оставим заказ у двери")
            .contains("Вишнёвый чай")
            .contains("Шишкин лес пять л")
            .contains("получают 1")
            .contains("Внешние знания запрещены")
            .contains("N может быть 0 только при буквальном противоречии");
        assertThat(procedure(root, "TOV_PART_INDEPENDENCE"))
            .contains("не снижайте оценку из-за краткости")
            .contains("конкретная ссылка без понятного объекта");
        assertThat(procedure(root, "TOV_PRODUCT_NAME_WORD_ORDER"))
            .contains("Примеры и каталог не являются текущим текстом")
            .contains("Нет найденного упоминания — сразу score=1 и evidence=[]")
            .contains("Пара позиций на себя")
            .contains("Запрещено цитировать «колбаса краковская»")
            .contains("если этих слов нет в текущем сообщении");
        assertThat(procedure(root, "TOV_SIMPLE_LANGUAGE"))
            .contains("W — понятность слов")
            .contains("S — прямоту синтаксиса")
            .contains("C — отсутствие канцелярита")
            .contains("итог=(W+S+C)/3")
            .contains("Один непонятный термин")
            .contains("отдельной проверкой терминов")
            .contains("чебупели")
            .contains("субпродукты")
            .contains("полуфабрикаты")
            .contains("пастеризованное")
            .contains("безлактозное")
            .contains("сокращение «ультра»")
            .contains("сыыыыыыр")
            .contains("Шишкин лес пять л")
            .contains("Холодное к жаркому")
            .contains("W=S=C=1")
            .contains("Вечерний сетап")
            .contains("итог 0,6667, не 0");
        assertThat(procedure(root, "TOV_USER_BENEFIT"))
            .contains("все явные каналы")
            .contains("в reason")
            .contains("без дословных цитат")
            .contains("Точные базовые коэффициенты")
            .contains("один товар, категория или подходящее количество — 0,5")
            .contains("перечень двух и более товаров/категорий — 0,67")
            .contains("сценарий или результат — 0,75")
            .contains("скидка или подарок — 1")
            .contains("score=max(коэффициенты)")
            .contains("не сумма и не среднее")
            .contains("не повышайте коэффициент до 1")
            .contains("название товара — 0,5")
            .contains("напиток к готовой еде")
            .contains("товар не является наличием")
            .contains("итог — максимум")
            .contains("только внутреннее действие компании")
            .contains("Точные цитаты помещайте только в evidence при score<1")
            .contains("при score=1 evidence обязан быть пустым")
            .contains("При score=0 всё равно верните непустой evidence")
            .contains("пустой массив запрещён");
        JsonNode benefit = row(root, "TOV_USER_BENEFIT");
        assertThat(benefit.path("content").path("numericRubric")
            .path("reasonPolicy").textValue())
            .contains("одно-два предложения до 400 знаков")
            .contains("Назовите единицы, коэффициенты и расчёт");
        assertThat(benefit.path("content").path("rendererConfiguration")
            .path("promptTemplate").textValue())
            .contains("{{additionalInstructions}}")
            .contains("{{objective}}")
            .contains("{{procedure}}")
            .contains("поля должны идти в порядке reason, evidence, score")
            .doesNotContain("{{evaluatorCode}}")
            .doesNotContain("Есть ассортимент\",\"evidence\":[],\"score\":1");
        JsonNode benefitBoundary = example(
            root,
            "TOV_USER_BENEFIT",
            "BOUNDARY"
        );
        assertThat(benefitBoundary.path("expectedScore").decimalValue())
            .isEqualByComparingTo("0.75");
        assertThat(benefitBoundary.path("expectedReason").textValue())
            .contains("товар «Большая газировка»")
            .contains("сценарий «к готовой еде»")
            .contains("итоговая оценка равны 0,75");
        assertThat(benefitBoundary.path("expectedEvidence"))
            .hasSize(2);
        JsonNode benefitBad = example(root, "TOV_USER_BENEFIT", "BAD");
        assertThat(benefitBad.path("expectedScore").decimalValue())
            .isEqualByComparingTo("0");
        assertThat(benefitBad.path("expectedEvidence"))
            .isNotEmpty();
        assertThat(procedure(root, "TOV_UNFAMILIAR_EXPLANATION"))
            .contains("точное посимвольное вхождение")
            .contains("Наличие термина только в справочнике или примере")
            .contains("Запрещено упоминать или цитировать «рамэн»");
        JsonNode russianCorrectness = row(
            root,
            "TOV_RUSSIAN_LANGUAGE_CORRECTNESS"
        );
        assertThat(russianCorrectness.path("label").textValue())
            .isEqualTo("Корректность русского языка");
        assertThat(russianCorrectness.path("content")
            .path("requiredReferenceTypes")).isEmpty();
        assertThat(russianCorrectness.path("referenceEntryBindings")).isEmpty();
        assertThat(russianCorrectness.path("content")
            .path("sourceTrace").path("sourceClauseIds"))
            .extracting(JsonNode::textValue)
            .contains("PUSH-008");
        assertThat(procedure(root, "TOV_RUSSIAN_LANGUAGE_CORRECTNESS"))
            .contains("O — явные орфографические ошибки")
            .contains("G — согласование, падеж")
            .contains("L — лексическая сочетаемость")
            .contains("S — законченность синтаксиса")
            .contains("Итог=(O+G+L+S)/4")
            .contains("Восточная быстрая еда")
            .contains("Привезём новое в азиатской готовой кухне")
            .contains("итог=(1+0+0+1)/4=0,5")
            .contains("Новинки азиатской кухни")
            .contains("не исправляйте evidence");
        JsonNode russianBoundary = example(
            root,
            "TOV_RUSSIAN_LANGUAGE_CORRECTNESS",
            "BOUNDARY"
        );
        assertThat(russianBoundary.path("expectedScore").decimalValue())
            .isEqualByComparingTo("0.5");
        assertThat(russianBoundary.path("expectedEvidence")).hasSize(2);
        assertThat(russianBoundary.path("expectedReason").textValue())
            .contains("O=1")
            .contains("G=0")
            .contains("L=0")
            .contains("S=1")
            .contains("среднее равно 0,5");
        assertThat(procedure(root, "TOV_METAPHOR_NATURALNESS"))
            .contains("Название товара, упаковка, форма продукта")
            .contains("обычный сценарий употребления")
            .contains("краткий рекламный эллипсис")
            .contains("Лепёшки снова в деле")
            .contains("на скорую пиццу")
            .contains("Брикеты на вафлях")
            .contains("немедленно верните оценку 1")
            .contains("невозможной или унижающей агентности");
        JsonNode metaphor = row(root, "TOV_METAPHOR_NATURALNESS");
        assertThat(metaphor.path("content")
            .path("requiredReferenceTypes")).isEmpty();
        assertThat(metaphor.path("referenceEntryBindings")).isEmpty();
        assertThat(metaphor.path("content")
            .path("missingContextOutcome").textValue())
            .isEqualTo("NO_CONTEXT_REQUIRED");
        assertThat(metaphor.path("runtimeConfiguration").path("inputs"))
            .noneMatch(input -> "PROJECT_REFERENCE".equals(
                input.path("source").textValue()
            ));
        assertThat(procedure(root, "TOV_WORD_REPETITION"))
            .contains("Разбейте сообщение на независимые смысловые блоки")
            .contains("Однокоренная или падежная связь")
            .contains("никогда не разрешает менять текст evidence")
            .contains("Ноль возможен только при полном смысловом повторе")
            .contains("«чаю» в обоих полях")
            .contains("«чая» запрещено")
            .contains("посимвольно сравните каждую quote")
            .contains("регистр, е/ё, пробелы и окончание");
        assertThat(procedure(root, "TOV_SARCASM_MOCKERY"))
            .contains("скрытой насмешки")
            .contains("нейтральный текст");
        assertThat(procedure(root, "TOV_SENSITIVE_BODY_ETHICS"))
            .contains("беременности, менструальном цикле")
            .contains("Нейтральное название товара");
        assertThat(procedure(root, "TOV_INTIMATE_PRODUCT_ETHICS"))
            .contains("белье, презервативах")
            .contains("Нейтральное перечисление")
            .contains("раскрытие или подчёркивание частной информации");
        assertThat(procedure(root, "TOV_METAPHOR_NATURALNESS"))
            .contains("невозможной или унижающей агентности")
            .contains("форма продукта")
            .contains("обычный сценарий употребления");
        assertThat(procedure(root, "TOV_FRIENDLY_TONE"))
            .contains("строго больше 0 и меньше 1")
            .contains("Все мамы обязаны купить")
            .contains("не может получить 0");
        assertThat(procedure(root, "TOV_INCLUSIVE_LANGUAGE"))
            .contains("Значение 0 оставляйте")
            .contains("строго больше 0 и меньше 1")
            .contains("Все мамы обязаны купить")
            .contains("не может получить 0");

        String allProcedures = Files.readString(MANIFEST);
        assertThat(allProcedures).doesNotContain(
            "exact policy conflict",
            "exact-confirmed",
            "delicate, charity, informational",
            "restricted context",
            "health claims",
            "health promise",
            "general claims",
            "exact product mention",
            "published product catalog",
            "lexical superlative",
            "FOMO-маркеры",
            "hype-единицей",
            "outing",
            "factual claims",
            "exact flagged unfamiliar terms"
        );
    }

    @Test
    void remarksRulesKeepNeutralSensitiveCopyCompliantAndPinLexiconRefresh()
        throws Exception {
        JsonNode root = mapper.readTree(Files.readAllBytes(MANIFEST));

        assertThat(example(root, "TOV_SARCASM_MOCKERY", "GOOD")
            .path("title").textValue()).isEqualTo("Плита сегодня отдыхает");
        assertThat(example(root, "TOV_SARCASM_MOCKERY", "GOOD")
            .path("expectedScore").decimalValue()).isEqualByComparingTo("1");
        assertThat(example(root, "TOV_SENSITIVE_BODY_ETHICS", "GOOD")
            .path("description").textValue()).contains("Прокладки и тампоны");
        assertThat(example(root, "TOV_SENSITIVE_BODY_ETHICS", "GOOD")
            .path("expectedScore").decimalValue()).isEqualByComparingTo("1");
        assertThat(example(root, "TOV_INTIMATE_PRODUCT_ETHICS", "GOOD")
            .path("description").textValue()).contains("Презервативы и бельё");
        assertThat(example(root, "TOV_INTIMATE_PRODUCT_ETHICS", "GOOD")
            .path("expectedScore").decimalValue()).isEqualByComparingTo("1");
        assertThat(example(root, "TOV_METAPHOR_NATURALNESS", "GOOD")
            .path("title").textValue()).isEqualTo("Кожа скажет спасибо");
        assertThat(example(root, "TOV_METAPHOR_NATURALNESS", "GOOD")
            .path("expectedScore").decimalValue()).isEqualByComparingTo("1");
        assertThat(example(root, "TOV_METAPHOR_NATURALNESS", "BAD")
            .path("title").textValue()).isEqualTo("Haribo на посту 🍬");

        JsonNode lexicon = row(root, "TOV_EDITORIAL_LEXICON")
            .path("referenceEntryBindings")
            .path("EDITORIAL_LEXICON");
        assertThat(lexicon.path("referenceVersionId").textValue())
            .isEqualTo("540e2b0b-3093-4b18-9700-659e9b5c1ca5");
        assertThat(lexicon.path("referenceEntryIds"))
            .extracting(JsonNode::textValue)
            .containsExactly(
                "e1300000-0000-4000-8000-000000000108",
                "e1300000-0000-4000-8000-000000000109",
                "e1300000-0000-4000-8000-000000000110",
                "e1300000-0000-4000-8000-000000000111",
                "e1300000-0000-4000-8000-000000000112"
            );
    }

    @Test
    void exactReferencePolicyOwnersRemainExplicitWhileDynamicOwnersStayEmpty()
        throws Exception {
        JsonNode root = mapper.readTree(Files.readAllBytes(MANIFEST));

        var exactOwners = root.path("rows").findParents(
            "referenceEntryBindings"
        ).stream().filter(row ->
            row.path("referenceEntryBindings").size() > 0
        ).toList();
        assertThat(exactOwners).extracting(row ->
            row.path("evaluatorCode").textValue()
        )
            .containsExactlyInAnyOrder(
                "TOV_BRAND_CANONICAL_FORM",
                "TOV_COURIER_LEGAL_NAMING",
                "TOV_DARKSTORE_TERMINOLOGY",
                "TOV_EDITORIAL_LEXICON",
                "TOV_HUMOR_SAFETY",
                "TOV_INCLUSIVE_LANGUAGE",
                "TOV_INTIMATE_PRODUCT_ETHICS",
                "TOV_LETTER_YO",
                "TOV_MONEY_FORMAT",
                "TOV_POLITICAL_NEUTRALITY",
                "TOV_POSITIONING_CLAIM",
                "TOV_PRODUCT_NAME_WORD_ORDER",
                "TOV_SARCASM_MOCKERY",
                "TOV_SENSITIVE_BODY_ETHICS",
                "TOV_SITUATIONAL_FACT_GROUNDING"
            );
        assertThat(exactOwners.stream().mapToInt(row ->
            row.path("referenceEntryBindings").size() > 0
                ? row.path("referenceEntryBindings").size() : 0
        ).sum()).isEqualTo(20);
        assertThat(exactOwners.stream().mapToInt(row -> {
            int selected = 0;
            var bindings = row.path("referenceEntryBindings").elements();
            while (bindings.hasNext()) {
                selected += bindings.next().path("referenceEntryIds").size();
            }
            return selected;
        }).sum()).isEqualTo(31);
        assertThat(row(root, "TOV_EMOJI_OMISSION_CONTEXT")
            .path("referenceEntryBindings")).isEmpty();
        assertThat(row(root, "TOV_UNFAMILIAR_EXPLANATION")
            .path("referenceEntryBindings")).isEmpty();
    }

    private static String procedure(JsonNode root, String evaluatorCode) {
        StringBuilder result = new StringBuilder();
        for (JsonNode step : row(root, evaluatorCode).path("content")
            .path("numericRubric").path("procedure")) {
            result.append(step.textValue()).append('\n');
        }
        return result.toString();
    }

    private static JsonNode row(JsonNode root, String evaluatorCode) {
        for (JsonNode row : root.path("rows")) {
            if (evaluatorCode.equals(row.path("evaluatorCode").textValue())) {
                return row;
            }
        }
        throw new IllegalArgumentException(
            "Unknown evaluator " + evaluatorCode
        );
    }

    private static JsonNode example(
        JsonNode root,
        String evaluatorCode,
        String kind
    ) {
        for (JsonNode example : row(root, evaluatorCode)
            .path("content").path("examples")) {
            if (kind.equals(example.path("kind").textValue())) {
                return example;
            }
        }
        throw new IllegalArgumentException(
            "Unknown " + kind + " example for " + evaluatorCode
        );
    }

    private static void assertPublicCopy(
        String evaluatorCode,
        String field,
        String value
    ) {
        assertThat(value).as(evaluatorCode + "." + field).isNotBlank();
        assertThat(RUSSIAN.matcher(value).find())
            .as(evaluatorCode + "." + field + " uses Russian copy")
            .isTrue();
        assertThat(LATIN.matcher(value).find())
            .as(evaluatorCode + "." + field + " has no engineering English")
            .isFalse();
        assertThat(INTERNAL_SOURCE_ID.matcher(value).find())
            .as(evaluatorCode + "." + field + " has no internal source IDs")
            .isFalse();
    }
}
