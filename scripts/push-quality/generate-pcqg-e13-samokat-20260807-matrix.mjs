import { createHash } from "node:crypto";
import { readFileSync, writeFileSync } from "node:fs";

const args = new Map();
for (let index = 2; index < process.argv.length; index += 2) {
  args.set(process.argv[index], process.argv[index + 1]);
}

const inputPath = args.get("--input");
const analysisPath = args.get("--analysis");
const mergeInputPath = args.get("--merge-input");
const outputPath = args.get("--output");
if (!inputPath || !analysisPath || !mergeInputPath || !outputPath) {
  throw new Error(
    "Usage: node generate-pcqg-e13-samokat-20260807-matrix.mjs --input <labeled-rows.json> --analysis <workbook-analysis.json> --merge-input <merge labeled-rows.json> --output <matrix.md>",
  );
}

const sourceSha256 = "9c29a7a824868a2f23fb0699b3a772b71513fc5af13e4e018d926d9e3c57fc07";
const input = JSON.parse(readFileSync(inputPath, "utf8"));
const analysis = JSON.parse(readFileSync(analysisPath, "utf8"));
const mergeInput = JSON.parse(readFileSync(mergeInputPath, "utf8"));
if (!Array.isArray(input.labeled) || !Array.isArray(mergeInput.labeled)) {
  throw new Error("Both input files must expose a labeled array");
}

const normalize = (value) => String(value ?? "").trim();
const identity = (title, description, quality, comment) =>
  [title, description, quality, comment].map(normalize).join("\u0000");
const mergeIdentities = new Set(
  mergeInput.labeled.map((row) => identity(row.title, row.description, row.quality, row.comment)),
);
const threadLines = normalize(analysis.threads)
  .split(/\r?\n/u)
  .filter(Boolean);
const threads = threadLines.map((line) => JSON.parse(line));

const rules = [
  {
    tag: "PUNCTUATION_SPACING",
    pattern: /пробел после запятой|пробел после знака|пунктуац.*пробел/iu,
    owners: ["TOV_PUNCTUATION_SPACING"],
    action: "ADD_DETERMINISTIC",
  },
  {
    tag: "SENSITIVE_BODY_BIOLOGY_ETHICS",
    pattern: /рпп|беремен|сол[её]неньк|люди не машины|не поддерживаем|физиолог|тело/iu,
    owners: ["TOV_SENSITIVE_BODY_ETHICS", "TOV_INCLUSIVE_LANGUAGE"],
    action: "REFORMULATE_AND_CALIBRATE",
  },
  {
    tag: "TONE_FAMILIARITY",
    pattern: /фамильяр|обращаемся на ты|переходим границ|звучит грубо/iu,
    owners: ["TOV_FRIENDLY_TONE", "TOV_POLITE_YOU"],
    action: "REFORMULATE_AND_CALIBRATE",
  },
  {
    tag: "QUESTION_ORACLE_PRECEDENCE",
    pattern: /вопрос(?:а|ов)? (?:без смысла|в заголовке)|некорректн.*вопрос|если есть вопрос|заголовок заявляет тему|зада[её]м вопрос|можем только предполагать|кофе кончается|молоко кончилось|планы на август/iu,
    owners: ["TOV_QUESTION_MARK", "TOV_PART_COHERENCE", "TOV_AUDIENCE_ASSUMPTION_GROUNDING"],
    action: "APPLY_E13_D01_AND_SEMANTIC_ORACLE",
  },
  {
    tag: "OCCASION_CONTEXT_GROUNDING",
    pattern: /о каком празднике|не только на праздник|пользователь что-то празднует|определ[её]нный пользователь.*праздн/iu,
    owners: ["TOV_HOLIDAY_REFERENCE", "TOV_SITUATIONAL_FACT_GROUNDING", "TOV_AUDIENCE_ASSUMPTION_GROUNDING"],
    action: "REFERENCE_REFRESH_AND_CALIBRATE",
  },
  {
    tag: "CHANNEL_AND_CAPABILITY_GROUNDING",
    pattern: /нет такого раздела|в корзин|повторить не можем|вау-поиск|поиск товаров|ии-ассистент|приложение нельзя открыть|работаем до|технически|предсобранн/iu,
    owners: ["TOV_NO_DECEPTION", "TOV_EDITORIAL_LEXICON", "TOV_SITUATIONAL_FACT_GROUNDING"],
    action: "REFERENCE_REFRESH_AND_CALIBRATE",
  },
  {
    tag: "FACT_OR_CLAIM_GROUNDING",
    pattern: /нет не свеж|нет несвеж|свеж(?:ие|их)|не привозим|не все|фактическ.*ошиб|готовые полуфабрикат|полуфабрикат.*нужно|ждать пользователя|в приложении.*всегда|праздник.*пользователь|доставляем заказы/iu,
    owners: ["TOV_NO_DECEPTION", "TOV_SITUATIONAL_FACT_GROUNDING", "TOV_POSITIONING_CLAIM"],
    action: "REFERENCE_REFRESH_AND_CALIBRATE",
  },
  {
    tag: "EDITORIAL_LEXICON_AND_LEGAL_WORDING",
    pattern: /не используем|уменьшительно|нет в словар|словар.*ран|штраф|правильно:|обезжиренн|сувенир|идеальн|слово .* нет|не называем/iu,
    owners: ["TOV_EDITORIAL_LEXICON", "TOV_UNFAMILIAR_EXPLANATION", "TOV_DISPUTED_WORD"],
    action: "REFERENCE_REFRESH_AND_CALIBRATE",
  },
  {
    tag: "PRODUCT_TAXONOMY_AND_NAMING",
    pattern: /определи.*слова|плитк.*для пола|часть из|вид рыбы|стейки? .* часть|союз или|не тот союз|или .* или|горячее это|паста и лапша|сорбет|щербет|шербет|кашу.*ужин|дрип-пакет/iu,
    owners: ["TOV_PRODUCT_NAME_WORD_ORDER", "TOV_PART_COHERENCE", "TOV_EDITORIAL_LEXICON"],
    action: "REFORMULATE_AND_REFERENCE_REFRESH",
  },
  {
    tag: "METAPHOR_NATURALNESS",
    pattern: /аналогия|двусмыс|мяу-сигнал|аллогизм|бессмыс|неодушев|не могут .*ждать|не может .*ждать|набор слов|человеческим языком|ощущение, что|хрум|хруст-хруст|непонятно,? что значит|не очень ясно|как будто.*съесть|комич.*подтекст|где нас ждут|без готовки/iu,
    owners: ["TOV_METAPHOR_NATURALNESS", "TOV_SIMPLE_LANGUAGE"],
    action: "REFORMULATE_AND_CALIBRATE",
  },
  {
    tag: "PART_OR_ASSORTMENT_COHERENCE",
    pattern: /не связ|нет логическ|логическ.*связ|несостыковк|нелогич|как связан|почему .* предлагаем|разные по смыслу|наполнения|отражает сути|набор несочетаем|смысловая неточность|подмена понятий|не хватает слов|обрываем/iu,
    owners: ["TOV_PART_COHERENCE", "TOV_FORMAT_FIT", "TOV_INFORMATION_ORDER"],
    action: "REFORMULATE_AND_CALIBRATE",
  },
  {
    tag: "PURPOSE_ACTION_BENEFIT",
    pattern: /нет cta|нет ста|отсутствует .*cta|не призывает|что требуется от пользователя|нет оффера|просто перечисление|перейти в подборку|для чего|закажите|возьмите/iu,
    owners: ["TOV_USER_BENEFIT", "TOV_INFORMATION_ORDER", "TOV_FORMAT_FIT"],
    action: "REFORMULATE_AND_CALIBRATE",
  },
  {
    tag: "REPETITION_TAUTOLOGY",
    pattern: /повтор|однокоренн|дублируется|такой же заг|заг .* в 1|конструкции/iu,
    owners: ["TOV_WORD_REPETITION", "AUDIT_DUPLICATE_CONTENT"],
    action: "REFORMULATE_AND_CALIBRATE",
  },
  {
    tag: "EMOJI",
    pattern: /эмодзи|emoji/iu,
    owners: ["TOV_EMOJI_SEMANTIC_FIT", "TOV_EMOJI_WORD_REPLACEMENT", "TOV_EMOJI_COUNT", "TOV_EMOJI_SPACING"],
    action: "REFORMULATE_AND_CALIBRATE",
  },
  {
    tag: "AUDIENCE_ASSUMPTION",
    pattern: /для пользователя|у пользователя|пользователь.*праздн|после работы|ваше горячее|любим|для вас|нам ждут|нас ждут/iu,
    owners: ["TOV_AUDIENCE_ASSUMPTION_GROUNDING"],
    action: "REFORMULATE_AND_CALIBRATE",
  },
];

const rows = input.labeled.map((source) => {
  const title = normalize(source.title);
  const description = normalize(source.description);
  const quality = normalize(source.quality);
  const comment = normalize(source.comment);
  const matches = rules.filter((rule) => rule.pattern.test(comment));
  const tags = [...new Set(matches.map((rule) => rule.tag))];
  const owners = [...new Set(matches.flatMap((rule) => rule.owners))].sort();
  const actions = [...new Set(matches.map((rule) => rule.action))].sort();
  if (quality === "0" && tags.length === 0) {
    tags.push("INDIVIDUAL_EDITORIAL_ADJUDICATION");
    actions.push("INDIVIDUAL_ADJUDICATION");
  }
  return {
    sourceRow: Number(source.excelRow),
    quality,
    disposition: quality === "1" ? "ADVISORY_POSITIVE_CONTROL" : "REVIEWED_FINDING",
    primaryGap: quality === "1" ? "POSITIVE_CONTROL" : tags[0],
    tags,
    owners,
    actions,
    exactMergeOverlap: mergeIdentities.has(identity(title, description, quality, comment)),
    rowDigest: createHash("sha256")
      .update(identity(title, description, quality, comment), "utf8")
      .digest("hex"),
  };
});

if (rows.length !== 35) throw new Error(`Expected 35 labeled rows, got ${rows.length}`);
const findings = rows.filter((row) => row.quality === "0");
const controls = rows.filter((row) => row.quality === "1");
const exactMergeOverlap = rows.filter((row) => row.exactMergeOverlap);
const manualRows = rows.filter((row) => row.primaryGap === "INDIVIDUAL_EDITORIAL_ADJUDICATION");
if (findings.length !== 32 || controls.length !== 3 || threads.length !== 10 || exactMergeOverlap.length !== 0) {
  throw new Error(
    `Unexpected inventory: findings=${findings.length}, controls=${controls.length}, threads=${threads.length}, exactMergeOverlap=${exactMergeOverlap.length}`,
  );
}

const tagCounts = new Map();
for (const row of findings) {
  for (const tag of row.tags) tagCounts.set(tag, (tagCounts.get(tag) ?? 0) + 1);
}
const decisionForTag = (tag) =>
  rules.find((rule) => rule.tag === tag)?.action ?? "INDIVIDUAL_ADJUDICATION";
const threadRows = threads.map((thread) => ({
  target: normalize(thread.target),
  digest: createHash("sha256").update(normalize(thread.text), "utf8").digest("hex"),
}));

const lines = [
  "# 51p. Матрица замечаний `2026.08.07 Самокат.xlsx`",
  "",
  "> Scope: `SCOPE-011` / additive corrective pass `PCQG-E13-23…25`  ",
  `> Source SHA-256: \`${sourceSha256}\`  `,
  "> Worksheet: `Лист1`  ",
  "> Contract: `pcqg-e13-samokat-20260807-remarks-matrix-v1`  ",
  "> Сырые push-тексты, замечания и thread-комментарии не копируются в tracked-документ; identity закреплена номером строки/ячейкой и SHA-256.",
  "",
  "## 1. Инвентаризация",
  "",
  `- фактических строк данных: \`${rows.length}\`; форматирование ниже строки 36 не считается данными;`,
  `- reviewed findings с quality=0: \`${findings.length}\`;`,
  `- quality=1 с редакционной оговоркой: \`${controls.length}\`; чистых безусловных controls в книге нет;`,
  `- thread-комментариев Excel: \`${threads.length}\`; они привязаны к exact cell и учитываются как дополнительная provenance, а не отдельные push-строки;`,
  `- exact identity overlap с \`2026.07.31 merge_push.xlsx\`: \`${exactMergeOverlap.length}\`; все 35 строк являются новым row-level corpus;`,
  `- findings с явным тематическим owner: \`${findings.length - manualRows.length}/${findings.length}\`; индивидуальный disposition сохранён для \`${manualRows.length}\` строк вместо молчаливого пропуска.`,
  "",
  "## 2. Решение по каталогу",
  "",
  "Книга подтверждает большую часть владельцев target-каталога и обнаруживает один самостоятельный формальный пробел: обычный пробел после знака препинания не покрывается `TOV_EMOJI_SPACING`, `TOV_DASH_HYPHEN` или `TOV_COMPOUND_TITLE_PUNCTUATION`.",
  "",
  "### 2.1. Решение `E13-D15`: добавить `TOV_PUNCTUATION_SPACING`",
  "",
  "- mechanism: `DETERMINISTIC`; score: continuous fraction `[0,1]` по наблюдаемым границам;",
  "- проверяет отсутствие требуемого пробела после запятой/точки с запятой/двоеточия и аналогичные формальные границы;",
  "- исключает десятичные разделители, время, URL, многоточия, emoji-sequences, сокращения, тире/дефисы и прочие случаи, уже имеющие отдельного владельца;",
  "- evidence вычисляется backend по exact offsets; LLM не вызывается;",
  "- source-adjudication принято: проверка входит в target catalog 75 и default profile после positive/negative/boundary/property calibration.",
  "",
  "### 2.2. Обязательные доработки существующих проверок",
  "",
  "1. Для трёх quality=1 строк применяется уже принятое `E13-D01`: `PUSH-012` запрещает `?` в push, поэтому общий quality label не является positive oracle для `TOV_QUESTION_MARK`. Смысловую связь вопроса и subtitle отдельно оценивают `TOV_PART_COHERENCE`/`TOV_AUDIENCE_ASSUMPTION_GROUNDING`.",
  "2. `TOV_NO_DECEPTION`/`TOV_SITUATIONAL_FACT_GROUNDING` получают exact platform-capability context: приложение, поиск и пользователь управляют корзиной; модель не должна выдумывать автосбор, повтор заказа, наличие раздела или режим работы.",
  "3. `TOV_EDITORIAL_LEXICON` и legal references покрывают уменьшительные формы, нормативные product terms и запрещённые неподтверждённые интерфейсные слова без external-world guessing.",
  "4. `TOV_METAPHOR_NATURALNESS`, `TOV_PART_COHERENCE`, `TOV_PRODUCT_NAME_WORD_ORDER` различают творческую формулировку, бессмысленную агентность, таксономию продукта и связь title/description.",
  "5. `TOV_USER_BENEFIT`/`TOV_FORMAT_FIT` оценивают понятность действия; CTA не становится универсально обязательным только из corpus-комментария.",
  "6. `TOV_WORD_REPETITION` и audit-level duplicate metric разделяют внутрипушевые повторы, повтор конструкции и дубликаты строк между книгами.",
  "7. `TOV_SENSITIVE_BODY_ETHICS`/`TOV_INCLUSIVE_LANGUAGE` получают boundary вокруг уменьшительных форм и потенциального намёка на беременность/RPP, не превращая нейтральный food preference в нарушение.",
  "8. Emoji owners сохраняют независимые измерения semantic fit, word replacement, count и spacing; общий quality label не назначается всем четырём проверкам.",
  "",
  "## 3. Классы замечаний",
  "",
  "| Класс | Findings | Решение |",
  "|---|---:|---|",
  ...[...tagCounts.entries()]
    .sort(([left], [right]) => left.localeCompare(right))
    .map(([tag, count]) => `| \`${tag}\` | ${count} | \`${decisionForTag(tag)}\` |`),
  "",
  "## 4. Row-level disposition",
  "",
  "| Строка XLSX | Quality | Disposition | Primary gap | Owners | Required action | Row digest |",
  "|---:|---:|---|---|---|---|---|",
  ...rows.map((row) => `| ${row.sourceRow} | ${row.quality} | \`${row.disposition}\` | \`${row.primaryGap}\` | ${row.owners.map((owner) => `\`${owner}\``).join("<br>") || "—"} | ${row.actions.map((action) => `\`${action}\``).join("<br>") || "ORACLE_ONLY"} | \`${row.rowDigest.slice(0, 16)}…\` |`),
  "",
  "## 5. Thread provenance",
  "",
  "| Target cell | Thread digest | Назначение |",
  "|---|---|---|",
  ...threadRows.map((thread) => `| \`${thread.target}\` | \`${thread.digest.slice(0, 16)}…\` | duplicate/source-link evidence; не отдельный oracle row |`),
  "",
  "## 6. Oracle policy",
  "",
  "1. Quality=0 требует ожидаемый сигнал только от назначенных owner-проверок, а не score=0 от всего каталога.",
  "2. Все три quality=1 строки являются advisory positive controls: одобрен общий смысл, но комментарий сохраняет boundary; они не считаются полностью compliant по каждому правилу.",
  "3. Corpus не выше нормативного source. Для вопросов применяется `E13-D01`; CTA, уменьшительные формы и platform claims получают явную per-evaluator policy/oracle до публикации.",
  "4. Technical missing/invalid/model error никогда не становится score=0.",
  "5. Continuous LLM score остаётся произвольным decimal `[0,1]`; четверти — anchors, не enum. Deterministic spacing score равен точной доле корректных наблюдаемых границ.",
  "",
  "## 7. План реализации и ретеста",
  "",
  "- [x] **PCQG-E13-23** — закрепить две новые workbook-матрицы: 183/183 строк `merge_push`, 35/35 строк + 10/10 threads `Самокат 07.08`, overlap/digests и owner dispositions; `rows_without_disposition=0`.",
  "- [ ] **PCQG-E13-24** — применить `E13-D01` к question-oracles, реализовать принятое `E13-D15` как deterministic `TOV_PUNCTUATION_SPACING`, закрепить platform capabilities и обновить затронутые prompts/references/reviewed corpus, сохранив `reason → evidence → score`.",
  "- [ ] **PCQG-E13-25** — выполнить differential calibration и authenticated multipart/IAB retest обеих книг: expected owner signal на findings, отсутствие необъяснимого endpoint-zero на controls, полный numeric coverage, отсутствие partial/budget loss и read-only SQL trace proof.",
  "",
  "## 8. Completion gates",
  "",
  "- `samokat_20260807_rows_without_disposition = 0`;",
  "- `samokat_20260807_threads_without_provenance = 0`;",
  "- `samokat_20260807_findings_without_expected_owner_signal = 0`;",
  "- `samokat_20260807_controls_with_unexplained_zero = 0`;",
  "- `question_mark_oracles_violating_e13_d01 = 0`;",
  "- `punctuation_spacing_target_without_implementation = 0`;",
  "- `llm_responses_not_reason_evidence_score = 0`;",
  "- `accepted_results != expected_results = false`;",
  "- `partial_failure_count = 0`;",
  "- финальные UI, API и read-only SQL evidence сохранены в E13 progress journal.",
  "",
];

writeFileSync(outputPath, `${lines.join("\n")}\n`, "utf8");
console.log(JSON.stringify({
  rows: rows.length,
  findings: findings.length,
  advisoryControls: controls.length,
  threads: threads.length,
  exactMergeOverlap: exactMergeOverlap.length,
  manualRows: manualRows.length,
  tagCounts: Object.fromEntries([...tagCounts.entries()].sort(([left], [right]) => left.localeCompare(right))),
}));
