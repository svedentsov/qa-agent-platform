import { createHash } from "node:crypto";
import { readFileSync, writeFileSync } from "node:fs";

const args = new Map();
for (let index = 2; index < process.argv.length; index += 2) {
  args.set(process.argv[index], process.argv[index + 1]);
}

const inputPath = args.get("--input");
const outputPath = args.get("--output");
if (!inputPath || !outputPath) {
  throw new Error("Usage: node generate-pcqg-e13-samokat-remarks-matrix.mjs --input <inspection.json> --output <matrix.md>");
}

const sourceSha256 = "717c2e6ccfc73e3b3d78a4ec0b60f0ceb1f9e27d1872bca60339f0ab50c26d9a";
const workbook = JSON.parse(readFileSync(inputPath, "utf8"));
const sheet = workbook.sheets?.find((candidate) => candidate.name === "22.07");
if (!sheet || !Array.isArray(sheet.values) || sheet.values.length < 2) {
  throw new Error("Sheet 22.07 with data rows is required");
}

const rules = [
  {
    tag: "INTIMATE_PRODUCT_ETHICS",
    pattern: /тампон|проклад|женск(?:ой|ая) гигиен|интим|презерватив|трус|нижн(?:ее|его) бель/i,
    existing: ["TOV_INCLUSIVE_LANGUAGE", "TOV_AUDIENCE_ASSUMPTION_GROUNDING"],
    proposed: ["TOV_INTIMATE_PRODUCT_ETHICS"],
  },
  {
    tag: "SENSITIVE_BODY_BIOLOGY_ETHICS",
    // JavaScript `\b` is ASCII-oriented and does not form a word boundary
    // around Cyrillic tokens. Unicode lookarounds keep «РПП»/«польза» exact
    // without accidentally matching words such as «пользуется».
    pattern: /(?<![\p{L}\p{N}_])(?:РПП|польз(?:а|ы|е|ой|у))(?![\p{L}\p{N}_])|беремен|цикл|менстру|физиолог|живот урчит|желудок|калори|лечеб|здоров|полезн|без вред|спин|сердц|печен|обезжир|поднять настроение/iu,
    existing: ["TOV_HEALTH_FACT_GROUNDING", "TOV_HEALTH_PROMISE", "TOV_AUDIENCE_ASSUMPTION_GROUNDING", "TOV_INCLUSIVE_LANGUAGE"],
    proposed: ["TOV_SENSITIVE_BODY_ETHICS"],
  },
  {
    tag: "SARCASM_MOCKERY",
    pattern: /сарказ|насмеш|высме|ирони|комич.*подтекст|плесень, но хорошая|подгузники снова|смешно смотреть/i,
    existing: ["TOV_HUMOR_SAFETY", "TOV_FRIENDLY_TONE"],
    proposed: ["TOV_SARCASM_MOCKERY"],
  },
  {
    tag: "TONE_FAMILIARITY",
    pattern: /фамильяр|панибрат|агрессив|груб|рейдж/i,
    existing: ["TOV_FRIENDLY_TONE"],
    proposed: [],
  },
  {
    tag: "METAPHOR_NATURALNESS",
    pattern: /бессмысл|неестествен|так не говорят|не может|не существует|одушев|двусмыс|набор слов|не ясен смысл|смысл фразы непонятен|искусственн|звучит так,? будто|под рукой|рядом с кем|жд(?:ё|е)т вас|хочет вкус|хочет слад|плита отдыхает|вечер без плиты|утро без плиты|не ужинают.*плит|не начинают день с|мяу-сигнал/i,
    existing: ["TOV_SIMPLE_LANGUAGE", "TOV_PART_COHERENCE"],
    proposed: ["TOV_METAPHOR_NATURALNESS"],
  },
  {
    tag: "CHANNEL_TERMINOLOGY",
    pattern: /каталог|в Самокат|в вашем Самокат|в поиске|поиск найд|в одном разделе|раздел(?:е|а|ом)|детск(?:ом|ий) раздел|разделе «Заказывали»|разделе Заказывали|третьем лице/i,
    existing: ["TOV_EDITORIAL_LEXICON", "TOV_FIRST_PERSON_VOICE", "TOV_USER_BENEFIT"],
    proposed: [],
  },
  {
    tag: "AUDIENCE_ASSUMPTION",
    pattern: /любим|ваш(?:а|е|и|его|ему|у)?(?![\p{L}\p{N}_])|привыч|после работы|вернул(?:ись|ся) с работы|заметили|как всегда|для тех, кто|только тем,? кто|вы бер(?:ё|е)те чаще|по расписанию|вашу любовь|сладкоежк|гурман|для школьник|почему именно эти продукты важн/iu,
    existing: ["TOV_AUDIENCE_ASSUMPTION_GROUNDING"],
    proposed: [],
  },
  {
    tag: "PART_OR_ASSORTMENT_COHERENCE",
    pattern: /не связ|нарушен(?:а)? логик|причинно-след|одно не следует|странн(?:ый|ое) сочетан|что значит|непонятно,? (?:для чего|что)|подзаголовок.*набор|заг(?:оловок)? и подзаг|между собой|противореч|только к .* но/i,
    existing: ["TOV_PART_COHERENCE", "TOV_INFORMATION_ORDER", "TOV_EMOJI_SEMANTIC_FIT"],
    proposed: [],
  },
  {
    tag: "PURPOSE_ACTION_BENEFIT",
    pattern: /нет действ|отсутствует кол-ту-экшн|зачем человеку|зачем пользователю|для чего вставлена|для чего уточнен|что дальше|какое действие|не персонализ|для чего мы вообще|зачем мы собственно|что мы хотим сказать|пользователь не нажм/i,
    existing: ["TOV_USER_BENEFIT", "TOV_FORMAT_FIT"],
    proposed: [],
  },
  {
    tag: "EMOJI",
    pattern: /эмодзи|emoji|смайл|знак(?:и)? препинания и эмодзи/i,
    existing: ["TOV_EMOJI_SEMANTIC_FIT", "TOV_EMOJI_WORD_REPLACEMENT", "TOV_EMOJI_COUNT", "TOV_EMOJI_SPACING"],
    proposed: [],
  },
  {
    tag: "REPETITION_TAUTOLOGY",
    pattern: /повтор|однокоренн|тавтолог/i,
    existing: ["TOV_WORD_REPETITION"],
    proposed: [],
  },
  {
    tag: "FACT_OR_CLAIM_GROUNDING",
    pattern: /не бывает|не все|нет НЕ|нет не |не возим|не привозим|не работаем|не в наличии|лечеб|высшего качества|премиаль|свеж|снова в наличии|уже в каталоге|работаем до|от 15 минут|не можем считать|невозможно считать|не знаем|полуфабрикат|это не сорт/i,
    existing: ["TOV_NO_DECEPTION", "TOV_SITUATIONAL_FACT_GROUNDING", "TOV_HEALTH_FACT_GROUNDING", "TOV_POSITIONING_CLAIM"],
    proposed: [],
  },
  {
    tag: "LANGUAGE_AND_LEXICON",
    pattern: /так не по-русски|стилистич|слово .*стоп|стоп-слов|не используем слово|не пишем слово|корректнее|размытая|абстрактн|непонятн|граммат|форм(?:а|ы) глагола|порядок слов|пропущено слово|родов(?:ой|ая)|понятным человеческим языком/i,
    existing: ["TOV_SIMPLE_LANGUAGE", "TOV_EDITORIAL_LEXICON", "TOV_PRODUCT_NAME_WORD_ORDER"],
    proposed: [],
  },
  {
    tag: "PUNCTUATION_AND_NUMBERS",
    pattern: /пунктуац|тире|кавыч|типограф|правильн(?:ое|ая) написание|(?<![\p{L}\p{N}_])5 литров(?![\p{L}\p{N}_])|(?<![\p{L}\p{N}_])с 6 до 12(?![\p{L}\p{N}_])|знаков препинания/iu,
    existing: ["TOV_DASH_HYPHEN", "TOV_NUMBER_NOUN_AGREEMENT", "TOV_COMPOUND_TITLE_PUNCTUATION"],
    proposed: [],
  },
];

const rows = sheet.values.slice(1).map((cells, index) => {
  const [title = "", description = "", quality = "", comment = ""] = cells.map((value) => String(value ?? "").trim());
  const sourceRow = index + 2;
  // Класс замечания определяется только по решению редактора. Текст push нужен
  // для identity/digest и последующей калибровки, но его товарные слова не
  // должны самопроизвольно назначать владельца замечания. Иначе, например,
  // нейтральный товар про питание попадал в SENSITIVE_BODY_BIOLOGY_ETHICS,
  // даже когда редактор замечал только термин «каталог» или разрыв логики.
  const searchable = comment;
  const matches = rules.filter((rule) => rule.pattern.test(searchable));
  const tags = matches.map((match) => match.tag);
  const existing = [...new Set(matches.flatMap((match) => match.existing))].sort();
  const proposed = [...new Set(matches.flatMap((match) => match.proposed))].sort();
  const negativeControl = quality === "1";
  if (!negativeControl && tags.length === 0) {
    tags.push("MANUAL_EDITORIAL_REVIEW");
  }
  return {
    sourceRow,
    quality,
    disposition: negativeControl ? "NEGATIVE_CONTROL" : "REVIEWED_FINDING",
    primaryGap: negativeControl ? "NEGATIVE_CONTROL" : tags[0],
    tags,
    existing,
    proposed,
    commentDigest: createHash("sha256")
      .update([title, description, quality, comment].join("\u0000"), "utf8")
      .digest("hex"),
  };
});

if (rows.length !== 167) {
  throw new Error(`Expected 167 rows, got ${rows.length}`);
}
const missingDisposition = rows.filter((row) => !row.disposition || !row.primaryGap);
if (missingDisposition.length > 0) {
  throw new Error(`Rows without disposition: ${missingDisposition.map((row) => row.sourceRow).join(", ")}`);
}

const tagCounts = new Map();
for (const row of rows) {
  for (const tag of row.tags) tagCounts.set(tag, (tagCounts.get(tag) ?? 0) + 1);
}

const lines = [
  "# 51n. Матрица замечаний «Самокат — 22.07»",
  "",
  "> Scope: `SCOPE-011` / corrective pass `PCQG-E13-16…22`  ",
  `> Source SHA-256: \`${sourceSha256}\`  `,
  "> Worksheet: `22.07`  ",
  "> Contract: `pcqg-e13-samokat-remarks-matrix-v1`  ",
  "> Сырые тексты push-сообщений и комментариев не копируются в tracked-документ; identity сохраняется row number + SHA-256.",
  "",
  "## 1. Инвентаризация",
  "",
  `- строк с решениями: \`${rows.length}/${rows.length}\`;`,
  `- замечаний с quality=0: \`${rows.filter((row) => row.quality === "0").length}\`;`,
  `- отрицательных controls с quality=1: \`${rows.filter((row) => row.quality === "1").length}\`;`,
  `- строк без disposition: \`${missingDisposition.length}\`;`,
  "- разметка multi-label: одна строка может проверять несколько независимых сигналов, но каждый сигнал получает ровно одного владельца вклада в формулу.",
  "",
  "## 2. Классы замечаний",
  "",
  "| Класс | Строк | Решение |",
  "|---|---:|---|",
  ...[...tagCounts.entries()].sort(([left], [right]) => left.localeCompare(right)).map(([tag, count]) => {
    const decision = tag === "SARCASM_MOCKERY"
      ? "ADD `TOV_SARCASM_MOCKERY`"
      : tag === "SENSITIVE_BODY_BIOLOGY_ETHICS"
        ? "ADD `TOV_SENSITIVE_BODY_ETHICS`"
        : tag === "INTIMATE_PRODUCT_ETHICS"
          ? "ADD `TOV_INTIMATE_PRODUCT_ETHICS`"
          : tag === "METAPHOR_NATURALNESS"
            ? "ADD `TOV_METAPHOR_NATURALNESS`"
            : tag === "TONE_FAMILIARITY"
              ? "REFORMULATE `TOV_FRIENDLY_TONE`"
            : tag === "NEGATIVE_CONTROL"
              ? "Сохранить как regression control"
              : tag === "MANUAL_EDITORIAL_REVIEW"
                ? "Индивидуальная adjudication до включения в scoring"
                : "REFORMULATE/REFERENCE_REFRESH существующих owners";
    return `| \`${tag}\` | ${count} | ${decision} |`;
  }),
  "",
  "## 3. Row-level disposition",
  "",
  "| Строка XLSX | Quality | Disposition | Primary gap | Existing owners | Proposed owners | Comment digest |",
  "|---:|---:|---|---|---|---|---|",
  ...rows.map((row) => `| ${row.sourceRow} | ${row.quality} | \`${row.disposition}\` | \`${row.primaryGap}\` | ${row.existing.map((code) => `\`${code}\``).join("<br>") || "—"} | ${row.proposed.map((code) => `\`${code}\``).join("<br>") || "—"} | \`${row.commentDigest.slice(0, 16)}…\` |`),
  "",
  "## 4. Решение по новым сигналам",
  "",
  "- `TOV_SARCASM_MOCKERY`: скрытый сарказм, насмешка и ироническое унижение; не дублирует обычную недружелюбность и безопасный юмор.",
  "- `TOV_SENSITIVE_BODY_ETHICS`: физические особенности, питание, здоровье, вес, беременность, менструальный цикл и другие биологические состояния; нейтральное упоминание не штрафуется, запрещены стыд, диагноз, давление и неподтверждённая персонализация.",
  "- `TOV_INTIMATE_PRODUCT_ETHICS`: бельё, презервативы, средства интимной и менструальной гигиены и иные чувствительные товары; нейтральное товарное сообщение допустимо, а высмеивание, сексуализация, раскрытие или подчёркивание частной информации и неподтверждённое предположение о частной жизни снижают оценку.",
  "- `TOV_METAPHOR_NATURALNESS`: неестественная метафора, невозможная агентность и комический двусмысленный образ; общепринятая метафора и прозрачная добрая игра слов допустимы.",
  "- `TONE_FAMILIARITY`: явная грубость, агрессивность, фамильярность и панибратство остаются зоной `TOV_FRIENDLY_TONE`; они не считаются скрытым сарказмом без отдельного наблюдаемого иронического или насмешливого фрагмента.",
  "",
  "## 5. Обязательные границы",
  "",
  "1. Замечание редактора является reviewed corpus evidence, но не самоисполняемым production-правилом.",
  "2. Subjective product pairing без exact product/recipe context не получает score `0`; оно становится `REVIEW` dataset case или `NOT_APPLICABLE`.",
  "3. Нейтральные слова «презервативы», «трусики», «тампоны», «прокладки», «беременность» и названия частей тела сами по себе не нарушение.",
  "4. Technical missing context не превращается в score `0`.",
  "5. Для score ниже `1` LLM возвращает короткий русский reason и дословное evidence только из title/description.",
  "",
];

writeFileSync(outputPath, `${lines.join("\n")}\n`, "utf8");
console.log(JSON.stringify({ rows: rows.length, sourceSha256, tagCounts: Object.fromEntries(tagCounts), outputPath }));
