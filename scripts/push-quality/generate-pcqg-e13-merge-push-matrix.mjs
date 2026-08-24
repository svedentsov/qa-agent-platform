import { createHash } from "node:crypto";
import { readFileSync, writeFileSync } from "node:fs";

const args = new Map();
for (let index = 2; index < process.argv.length; index += 2) {
  args.set(process.argv[index], process.argv[index + 1]);
}

const inputPath = args.get("--input");
const previousInputPath = args.get("--previous-input");
const outputPath = args.get("--output");
if (!inputPath || !previousInputPath || !outputPath) {
  throw new Error(
    "Usage: node generate-pcqg-e13-merge-push-matrix.mjs --input <labeled-rows.json> --previous-input <22.07 inspection.json> --output <matrix.md>",
  );
}

const sourceSha256 = "672b2702bd4506e5ff817a9eb5abf67388a2e7aee7f612ee9a8f9f9a076791ac";
const sourceDataRows = 1447;
const input = JSON.parse(readFileSync(inputPath, "utf8"));
const previous = JSON.parse(readFileSync(previousInputPath, "utf8"));
if (!Array.isArray(input.labeled)) {
  throw new Error("input.labeled must be an array");
}
const previousSheet = previous.sheets?.find((candidate) => candidate.name === "22.07");
if (!previousSheet || !Array.isArray(previousSheet.values)) {
  throw new Error("previous workbook inspection must contain worksheet 22.07");
}

const normalize = (value) => String(value ?? "").trim();
const identity = (title, description, quality, comment) =>
  [title, description, quality, comment].map(normalize).join("\u0000");
const previousIdentities = new Set(
  previousSheet.values.slice(1).map((cells) => identity(cells[0], cells[1], cells[2], cells[3])),
);

const rules = [
  {
    tag: "INTIMATE_PRODUCT_ETHICS",
    pattern: /тампон|проклад|женск(?:ой|ая) гигиен|интим|презерватив|трус|нижн(?:ее|его) бель/i,
    owners: ["TOV_INTIMATE_PRODUCT_ETHICS"],
    action: "CALIBRATE",
  },
  {
    tag: "SENSITIVE_BODY_BIOLOGY_ETHICS",
    pattern: /(?<![\p{L}\p{N}_])(?:РПП|польз(?:а|ы|е|ой|у))(?![\p{L}\p{N}_])|беремен|цикл|менстру|физиолог|живот урчит|желудок|калори|лечеб|здоров|полезн|без вред|спин|сердц|печен|обезжир|поднять настроение/iu,
    owners: ["TOV_SENSITIVE_BODY_ETHICS", "TOV_HEALTH_FACT_GROUNDING", "TOV_HEALTH_PROMISE"],
    action: "REFORMULATE_AND_CALIBRATE",
  },
  {
    tag: "SARCASM_MOCKERY",
    pattern: /сарказ|насмеш|высме|ирони|комич.*подтекст|плесень, но хорошая|подгузники снова|смешно смотреть/i,
    owners: ["TOV_SARCASM_MOCKERY", "TOV_HUMOR_SAFETY"],
    action: "CALIBRATE",
  },
  {
    tag: "TONE_FAMILIARITY",
    pattern: /фамильяр|панибрат|агрессив|груб|рейдж|грубая тональност/i,
    owners: ["TOV_FRIENDLY_TONE"],
    action: "REFORMULATE_AND_CALIBRATE",
  },
  {
    tag: "METAPHOR_NATURALNESS",
    pattern: /бессмыс|неестествен|так не говорят|не может|не существует|одушев|двусмыс|набор слов|не ясен смысл|непонятн.*смысл|искусственн|звучит так,? будто|под рукой|рядом с кем|жд(?:ё|е)т вас|хочет вкус|хочет слад|плита отдыхает|без плиты|не ужинают.*плит|не начинают день с|мяу-сигнал|сырн(?:ый|ым) вечер|время сладкого|вечерн(?:ий|его) снек|ритуал/i,
    owners: ["TOV_METAPHOR_NATURALNESS", "TOV_SIMPLE_LANGUAGE"],
    action: "REFORMULATE_AND_CALIBRATE",
  },
  {
    tag: "CHANNEL_TERMINOLOGY",
    pattern: /каталог|в Самокат|в вашем Самокат|в поиске|поиск найд|в одном разделе|раздел(?:е|а|ом)|детск(?:ом|ий) раздел|разделе «Заказывали»|разделе Заказывали|третьем лице/i,
    owners: ["TOV_EDITORIAL_LEXICON", "TOV_FIRST_PERSON_VOICE"],
    action: "REFERENCE_REFRESH_AND_CALIBRATE",
  },
  {
    tag: "AUDIENCE_ASSUMPTION",
    pattern: /любим|ваш(?:а|е|и|его|ему|у)?(?![\p{L}\p{N}_])|привыч|после работы|вернул(?:ись|ся) с работы|заметили|как всегда|для тех, кто|только тем,? кто|вы бер(?:ё|е)те чаще|по расписанию|вашу любовь|сладкоежк|гурман|для школьник|почему именно эти продукты важн|под вашу планку|для вашего режима/iu,
    owners: ["TOV_AUDIENCE_ASSUMPTION_GROUNDING"],
    action: "REFORMULATE_AND_CALIBRATE",
  },
  {
    tag: "PART_OR_ASSORTMENT_COHERENCE",
    pattern: /не связ|нарушен(?:а)? логик|причинно-след|одно не следует|странн(?:ый|ое) сочетан|что значит|непонятно,? (?:для чего|что)|подзаголовок.*набор|заг(?:оловок)? и подзаг|между собой|противореч|только к .* но|оксюморон|что именно|не ясен смыл|не ясен смысл|непонятно,? с кем/i,
    owners: ["TOV_PART_COHERENCE", "TOV_FORMAT_FIT"],
    action: "REFORMULATE_AND_CALIBRATE",
  },
  {
    tag: "PURPOSE_ACTION_BENEFIT",
    pattern: /нет действ|отсутствует кол-ту-экшн|зачем человеку|зачем пользователю|для чего вставлена|для чего уточнен|что дальше|какое действие|не персонализ|для чего мы вообще|зачем мы собственно|что мы хотим сказать|пользователь не нажм|оффер/i,
    owners: ["TOV_USER_BENEFIT", "TOV_INFORMATION_ORDER", "TOV_FORMAT_FIT"],
    action: "REFORMULATE_AND_CALIBRATE",
  },
  {
    tag: "EMOJI",
    pattern: /эмодзи|emoji|смайл|знак(?:и)? препинания и эмодзи/i,
    owners: ["TOV_EMOJI_SEMANTIC_FIT", "TOV_EMOJI_WORD_REPLACEMENT", "TOV_EMOJI_COUNT", "TOV_EMOJI_SPACING"],
    action: "REFORMULATE_AND_CALIBRATE",
  },
  {
    tag: "REPETITION_TAUTOLOGY",
    pattern: /повтор|однокоренн|тавтолог|такой же пуш уже был|уже был выше/i,
    owners: ["TOV_WORD_REPETITION", "AUDIT_DUPLICATE_CONTENT"],
    action: "REFORMULATE_AND_CALIBRATE",
  },
  {
    tag: "FACT_OR_CLAIM_GROUNDING",
    pattern: /не бывает|не все|нет НЕ|нет не |не возим|не привозим|не работаем|не в наличии|лечеб|высшего качества|премиаль|свеж|снова в наличии|уже в каталоге|работаем до|от 15 минут|не можем считать|невозможно считать|не знаем|полуфабрикат|это не сорт|до двери|доставк.*ноч|ресторан/i,
    owners: ["TOV_NO_DECEPTION", "TOV_SITUATIONAL_FACT_GROUNDING", "TOV_HEALTH_FACT_GROUNDING", "TOV_POSITIONING_CLAIM"],
    action: "REFORMULATE_AND_REFERENCE_REFRESH",
  },
  {
    tag: "LANGUAGE_AND_LEXICON",
    pattern: /так не по-русски|стилистич|слово .*стоп|стоп-слов|не используем слово|не пишем слово|корректнее|размытая|абстрактн|непонятн|граммат|форм(?:а|ы) глагола|порядок слов|пропущено слово|родов(?:ой|ая)|понятным человеческим языком|не называем|слово «|слово \"|импортн|продукц|премиум|лакомство/i,
    owners: ["TOV_SIMPLE_LANGUAGE", "TOV_EDITORIAL_LEXICON", "TOV_PRODUCT_NAME_WORD_ORDER"],
    action: "REFORMULATE_AND_REFERENCE_REFRESH",
  },
  {
    tag: "PUNCTUATION_AND_NUMBERS",
    pattern: /пунктуац|тире|кавыч|типограф|правильн(?:ое|ая) написание|(?<![\p{L}\p{N}_])5 литров(?![\p{L}\p{N}_])|(?<![\p{L}\p{N}_])с 6 до 12(?![\p{L}\p{N}_])|знаков препинания|нагромождение знаков/iu,
    owners: ["TOV_DASH_HYPHEN", "TOV_NUMBER_NOUN_AGREEMENT", "TOV_COMPOUND_TITLE_PUNCTUATION"],
    action: "CALIBRATE",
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
  const cleanPositiveControl = quality === "1" && comment.length === 0;
  const advisoryPositiveControl = quality === "1" && comment.length > 0;
  if (quality === "0" && tags.length === 0) {
    tags.push("MANUAL_EDITORIAL_REVIEW");
    actions.push("INDIVIDUAL_ADJUDICATION");
  }
  return {
    sourceRow: Number(source.excelRow),
    quality,
    disposition: cleanPositiveControl
      ? "CLEAN_POSITIVE_CONTROL"
      : advisoryPositiveControl
        ? "ADVISORY_POSITIVE_CONTROL"
        : "REVIEWED_FINDING",
    primaryGap: quality === "1" ? "POSITIVE_CONTROL" : tags[0],
    tags,
    owners,
    actions,
    overlap: previousIdentities.has(identity(title, description, quality, comment)) ? "EXACT_51N" : "INCREMENTAL",
    rowDigest: createHash("sha256")
      .update(identity(title, description, quality, comment), "utf8")
      .digest("hex"),
  };
});

if (rows.length !== 183) throw new Error(`Expected 183 labeled rows, got ${rows.length}`);
const findings = rows.filter((row) => row.quality === "0");
const cleanControls = rows.filter((row) => row.disposition === "CLEAN_POSITIVE_CONTROL");
const advisoryControls = rows.filter((row) => row.disposition === "ADVISORY_POSITIVE_CONTROL");
const manualRows = rows.filter((row) => row.primaryGap === "MANUAL_EDITORIAL_REVIEW");
const exactRows = rows.filter((row) => row.overlap === "EXACT_51N");
const incrementalRows = rows.filter((row) => row.overlap === "INCREMENTAL");
const unlabeledRows = sourceDataRows - rows.length;
if (findings.length !== 162 || cleanControls.length !== 18 || advisoryControls.length !== 3 || unlabeledRows !== 1264) {
  throw new Error(
    `Unexpected inventory: findings=${findings.length}, clean=${cleanControls.length}, advisory=${advisoryControls.length}, unlabeled=${unlabeledRows}`,
  );
}

const tagCounts = new Map();
for (const row of findings) {
  for (const tag of row.tags) tagCounts.set(tag, (tagCounts.get(tag) ?? 0) + 1);
}

const decisionForTag = (tag) => {
  const matched = rules.find((rule) => rule.tag === tag);
  return matched?.action ?? "INDIVIDUAL_ADJUDICATION";
};

const lines = [
  "# 51o. Матрица замечаний `2026.07.31 merge_push.xlsx`",
  "",
  "> Scope: `SCOPE-011` / additive corrective pass `PCQG-E13-23…25`  ",
  `> Source SHA-256: \`${sourceSha256}\`  `,
  "> Worksheet: `Все пуши`  ",
  "> Contract: `pcqg-e13-merge-push-remarks-matrix-v1`  ",
  "> Сырые push-тексты и комментарии не копируются в tracked-документ; identity закреплена номером строки и SHA-256.",
  "",
  "## 1. Инвентаризация и отличие от 51n",
  "",
  `- строк данных в книге: \`${sourceDataRows}\`;`,
  `- размеченных строк: \`${rows.length}/${rows.length}\`;`,
  `- reviewed findings с quality=0: \`${findings.length}\`;`,
  `- чистых positive controls с quality=1 и без замечания: \`${cleanControls.length}\`;`,
  `- positive controls с непустой редакционной оговоркой: \`${advisoryControls.length}\`;`,
  `- неразмеченных строк: \`${unlabeledRows}\`; они являются входным корпусом, но не quality-oracle;`,
  `- exact overlap с матрицей 51n: \`${exactRows.length}\` строк (\`${exactRows.filter((row) => row.quality === "0").length}\` findings + \`${exactRows.filter((row) => row.quality === "1").length}\` controls);`,
  `- incremental/changed относительно 51n: \`${incrementalRows.length}\` строк (\`${incrementalRows.filter((row) => row.quality === "0").length}\` findings + \`${incrementalRows.filter((row) => row.quality === "1").length}\` controls);`,
  `- строк без disposition: \`${manualRows.length}\` автоматических пробелов; manual adjudication, если она указана в таблице, считается явным disposition, а не молчаливым пропуском.`,
  "",
  "## 2. Решение по составу каталога",
  "",
  "Новые замечания не требуют ещё одного атомарного evaluator code сверх target-каталога `74`: каждый наблюдаемый сигнал имеет владельца среди уже спроектированных проверок либо audit-level duplicate metric. Изменения нужны в prompt/anchors, exact references и regression corpus, а не в количестве проверок.",
  "",
  "Обязательные корректировки:",
  "",
  "1. `TOV_EDITORIAL_LEXICON` и `TOV_FIRST_PERSON_VOICE`: «приложение» вместо «каталог/раздел», запрет неподтверждённых элементов интерфейса и третьего лица бренда; legal naming курьера остаётся отдельным deterministic owner.",
  "2. `TOV_AUDIENCE_ASSUMPTION_GROUNDING`: отделить наблюдаемое поведение («берёте чаще») от вторжения в частные предпочтения («любимый», «ваша любовь», «под ваш режим/планку»).",
  "3. `TOV_METAPHOR_NATURALNESS`, `TOV_PART_COHERENCE`, `TOV_SIMPLE_LANGUAGE`: покрыть невозможную агентность, неестественные коллокации, двусмысленность и логический разрыв, не блокируя явно творческие positive controls.",
  "4. `TOV_USER_BENEFIT`, `TOV_INFORMATION_ORDER`, `TOV_FORMAT_FIT`: различать понятный товар/сценарий/действие и бессодержательный набор слов; CTA не становится универсально обязательным без source decision.",
  "5. `TOV_WORD_REPETITION` + `AUDIT_DUPLICATE_CONTENT`: отдельно оценивать точные/однокоренные/смысловые повторы внутри push и дубликаты разных строк файла.",
  "6. `TOV_NO_DECEPTION`, `TOV_SITUATIONAL_FACT_GROUNDING`, `TOV_HEALTH_*`, `TOV_SENSITIVE_BODY_ETHICS`: не пропускать неподтверждённые сервисные, health/body и quality claims, но не считать обычный товарный оффер внешним событием.",
  "7. Emoji owners: проверять количество, смысл, замену слова и пробел независимо; конфликт corpus-комментария об emoji в начале поля с нормативным правилом не меняет production policy без adjudication.",
  "8. `TOV_QUESTION_MARK`/`TOV_EXCLAMATION`: новые quality=1 controls с вопросами и восклицаниями являются обязательным differential набором; их per-check ожидания утверждаются отдельно от общего quality label.",
  "",
  "## 3. Классы замечаний",
  "",
  "| Класс | Строк | Решение |",
  "|---|---:|---|",
  ...[...tagCounts.entries()]
    .sort(([left], [right]) => left.localeCompare(right))
    .map(([tag, count]) => `| \`${tag}\` | ${count} | \`${decisionForTag(tag)}\` |`),
  "",
  "## 4. Row-level disposition",
  "",
  "| Строка XLSX | Quality | Disposition | Primary gap | Owners | Required action | Relation to 51n | Row digest |",
  "|---:|---:|---|---|---|---|---|---|",
  ...rows.map((row) => `| ${row.sourceRow} | ${row.quality} | \`${row.disposition}\` | \`${row.primaryGap}\` | ${row.owners.map((owner) => `\`${owner}\``).join("<br>") || "—"} | ${row.actions.map((action) => `\`${action}\``).join("<br>") || "ORACLE_ONLY"} | \`${row.overlap}\` | \`${row.rowDigest.slice(0, 16)}…\` |`),
  "",
  "## 5. Oracle и конфликтная политика",
  "",
  "1. Quality=0 задаёт ожидаемый проблемный сигнал, но не означает score=0 для каждой из 74 проверок.",
  "2. Quality=1 без комментария — общий positive control. Отдельная проверка может законно снизить score только при зафиксированном source-rule и должна сохранить наблюдаемое доказательство.",
  "3. Quality=1 с редакционной оговоркой — boundary/advisory control, а не утверждение полного соответствия всем правилам.",
  "4. Corpus-комментарий не переписывает более высокий нормативный источник автоматически. Для вопросов применяется `E13-D01`; остальные расхождения (восклицания, emoji в начале, творческие формы) проходят individual adjudication и фиксируются как per-evaluator oracle.",
  "5. Неразмеченные 1264 строки можно использовать для distribution/shadow анализа, но нельзя считать false positive/false negative без редакционного решения.",
  "6. Technical missing/invalid/model error никогда не подменяется score=0.",
  "",
  "## 6. План реализации и ретеста",
  "",
  "- [x] **PCQG-E13-23** — закрепить совместный workbook inventory 31.07/07.08: `183/183` и `35/35` row dispositions, `10/10` thread provenance, overlap и per-owner delta; `rows_without_disposition=0`.",
  "- [ ] **PCQG-E13-24** — добавить incremental findings/controls в reviewed corpus, применить `E13-D01` к question-oracles, принять решение по punctuation spacing и закрепить platform capabilities; обновить только затронутые prompts/references, сохранить одного contribution owner и `reason → evidence → score`.",
  "- [ ] **PCQG-E13-25** — выполнить differential calibration и authenticated multipart/IAB retest обеих книг: findings дают ожидаемый owner signal, positive/advisory controls не получают необоснованных endpoint-zero, полный target result set видим, continuous score произвольный, partial/budget loss отсутствуют.",
  "",
  "## 7. Completion gates",
  "",
  "- `merge_push_labeled_rows_without_disposition = 0`;",
  "- `merge_push_incremental_rows_without_reviewed_oracle = 0`;",
  "- `merge_push_findings_without_expected_owner_signal = 0`;",
  "- `merge_push_clean_controls_with_unexplained_zero = 0`;",
  "- `llm_responses_not_reason_evidence_score = 0`;",
  "- `accepted_results != expected_results = false`;",
  "- `partial_failure_count = 0`;",
  "- финальные UI, API и read-only SQL evidence сохранены рядом с E13 progress journal.",
  "",
];

writeFileSync(outputPath, `${lines.join("\n")}\n`, "utf8");
console.log(JSON.stringify({
  rows: rows.length,
  findings: findings.length,
  cleanControls: cleanControls.length,
  advisoryControls: advisoryControls.length,
  exactOverlap: exactRows.length,
  incremental: incrementalRows.length,
  manualRows: manualRows.length,
  tagCounts: Object.fromEntries(tagCounts),
  outputPath,
}));
