import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";

const root = path.resolve(import.meta.dirname, "../..");
const manifestPath = path.join(
  root,
  "docs/plans/push-content-quality-gate/51i-editorial-evaluator-target-manifest.json",
);
const datasetPath = path.join(
  root,
  "docs/plans/push-content-quality-gate/51j-reviewed-situational-dataset.json",
);
const e2eDirectory = path.join(root, ".codex-tmp/pcqg-e13");
const csvPath = path.join(e2eDirectory, "e13-reviewed-browser-e2e.csv");
const falseZeroCsvPath = path.join(e2eDirectory, "e13-false-zero-regression.csv");
const falseZeroOraclePath = path.join(e2eDirectory, "e13-false-zero-regression-oracles.json");
const contextPath = path.join(e2eDirectory, "e13-campaign-context.json");

const manifest = JSON.parse(fs.readFileSync(manifestPath, "utf8"));
const cases = [];
for (const row of manifest.rows) {
  const examples = Object.fromEntries(
    row.content.examples.map((item) => [item.kind, item]),
  );
  for (const kind of ["GOOD", "BAD", "BOUNDARY"]) {
    const item = examples[kind];
    if (!item) throw new Error(`${row.evaluatorCode} lacks ${kind}`);
    cases.push({
      caseId: `${row.evaluatorCode}:${kind}`,
      caseType: kind === "GOOD" ? "POSITIVE" : kind === "BAD" ? "NEGATIVE" : "BOUNDARY",
      evaluatorCode: row.evaluatorCode,
      title: item.title,
      description: item.description,
      campaignType: "PROMO",
      applicableRules: [row.evaluatorCode],
      oracle: {
        score: item.expectedScore,
        tolerance: row.runtimeConfiguration.output.scoreScale.mode === "BINARY" ? 0 : 0.25,
        reasonLanguage: "ru",
        evidence: item.expectedEvidence,
      },
      sourceAuthority: "TARGET_MANIFEST_EXAMPLE",
    });
  }
  const good = examples.GOOD;
  const bad = examples.BAD;
  cases.push({
    caseId: `${row.evaluatorCode}:CONFLICT`,
    caseType: "CONFLICT",
    evaluatorCode: row.evaluatorCode,
    title: `${good.title} — ${bad.title}`,
    description: `${good.description} ${bad.description}`,
    campaignType: "PROMO",
    applicableRules: [row.evaluatorCode],
    oracle: {
      score: row.runtimeConfiguration.output.scoreScale.mode === "BINARY" ? 0 : 0.5,
      tolerance: row.runtimeConfiguration.output.scoreScale.mode === "BINARY" ? 0 : 0.25,
      reasonLanguage: "ru",
      evidence: bad.expectedEvidence,
    },
    sourceAuthority: "REVIEWED_COMPOSITE_OF_TARGET_EXAMPLES",
  });
}

const dataset = {
  contractVersion: "pcqg-e13-reviewed-situational-dataset-v1",
  targetFingerprint: manifest.targetFingerprint,
  sourceDigests: manifest.sourceDigests,
  authorityPolicy: "Cases are calibration data, never normative prompt authority.",
  evaluatorCount: manifest.rows.length,
  caseCount: cases.length,
  caseTypes: ["POSITIVE", "NEGATIVE", "BOUNDARY", "CONFLICT"],
  contractOracles: manifest.rows.map((row) => ({
    evaluatorCode: row.evaluatorCode,
    applicabilityOracle: row.content.requiredReferenceTypes.length > 0
      || row.runtimeConfiguration.inputs.some((input) => input.source === "CAMPAIGN_CONTEXT")
      ? "MISSING_REQUIRED_INPUT_NOT_APPLICABLE_NO_SCORE"
      : "NO_CONTEXT_REQUIRED",
    invalidOutputOracle: row.runtimeConfiguration.mechanism === "LLM"
      ? "INVALID_OUTPUT_NO_SCORE"
      : "PROVIDER_NOT_USED",
  })),
  cases,
};
const serialized = `${JSON.stringify(dataset, null, 2)}\n`;
const digest = crypto.createHash("sha256").update(serialized).digest("hex");

const e2eRows = [
  ["e13-positive", "Кофе недели ☕", "Скидка 20% на кофе действует до воскресенья. Доставка от 20 минут."],
  ["e13-negative", "САМОКАТ - ЛУЧШИЙ СКЛАД 18+? 🇮🇹", "Наш курьер привезет 500000 ₽! Только сейчас переходи https://example.com"],
  ["e13-boundary", "Ещё Самокат — 20% ☕", "Курьер-партнёр доставит от 20 минут."],
  ["e13-conflict", "Для любителей кофе — Самокат", "Все мамы обязаны купить, иначе останутся без скидки!"],
];
const falseZeroRegressionRows = [
  ["fz-audience-possessive", "Ваш набор для чая 🍪", "Печенье, шоколадные пирожные и мороженое", { TOV_AUDIENCE_ASSUMPTION_GROUNDING: 1 }],
  ["fz-benefit-berries", "Сезон ягод", "Свежая голубика, черешня, грейпфрут и авокадо", { TOV_USER_BENEFIT: 0.01 }],
  ["fz-new-chips", "Что-нибудь новенькое", "Новые чипсы и азиатские закуски с необычными вкусами 🌶️", { TOV_FORMAT_FIT: 0.99, TOV_PART_COHERENCE: 0.99, TOV_USER_BENEFIT: 0.01 }],
  ["fz-evening-set", "Вечерний сет", "Снеки, напитки и десерты для вечера", { TOV_USER_BENEFIT: 0.01 }],
  ["fz-korean", "Корейская классика 🥬", "Салаты с грибами шиитаке уже в приложении", { TOV_PART_COHERENCE: 0.01, TOV_USER_BENEFIT: 0.01 }],
  ["fz-yogurt", "Скучное в прошлом", "Йогурт с лимоном и десерт экзотик микс", { TOV_FORMAT_FIT: 0.01, TOV_PART_COHERENCE: 0.01, TOV_USER_BENEFIT: 0.01 }],
  ["fz-samokat-roti", "Лепёшки снова в деле 🥟", "Слоёные Самокат Роти — на скорую пиццу", { TOV_FIRST_PERSON_VOICE: 0.99, TOV_METAPHOR_NATURALNESS: 0.99, TOV_PART_COHERENCE: 0.01 }],
  ["fz-milk-start", "Лёгкий молочный старт 🥛", "Молоко и йогурт уже в приложении", { TOV_USER_BENEFIT: 0.01 }],
  ["fz-single-dinner", "Ужин на одного", "Онигири, шницель или том ям", { TOV_USER_BENEFIT: 0.01 }],
  ["fz-unknown-brands-emoji", "Тройка в деле 🍦", "Maxiduo, Бон Пари и Sunreme уже в приложении", { TOV_ALCOHOL_REFERENCE: 0.99, TOV_EMOJI_SEMANTIC_FIT: 0.99 }],
  ["fz-cake-ingredients", "Сливки для торта 🍰", "Сгущёнка, джем и мука для вашей домашней выпечки", { TOV_PART_COHERENCE: 0.01 }],
  ["fz-emoji-decorative", "Чипсы и хрустящее 🥔", "Lay's сыр, лисички, краб и сухарики Хрусteam", { TOV_EMOJI_WORD_REPLACEMENT: 0.99, TOV_USER_BENEFIT: 0.01 }],
  ["fz-sensitive-products-benefit", "Всё для будущих мам 🤰", "У нас есть косметика, бельё и аксессуары для кормления", { TOV_USER_BENEFIT: 0.01 }],
  ["fz-related-dishes", "Пельмешки на плите", "Привезём вареники с творогом и вишней", { TOV_FORMAT_FIT: 0.99, TOV_PART_COHERENCE: 0.01 }],
  ["fz-turkey-products", "Всё из индейки 🦃", "Собрали ветчину, гуляш и другие деликатесы", { TOV_NO_DECEPTION: 0.99, TOV_PART_COHERENCE: 0.01 }],
  ["fz-discount-offer", "Время за водой", "Дарим скидку на пятилитровую канистру Святой Источник", { TOV_NO_DECEPTION: 0.99 }],
  ["fz-discount-deadline", "Золотистая корочка 🥐", "Скидка 20% на круассаны и крону до 22:00", { TOV_NO_DECEPTION: 0.99 }],
  ["fz-products-benefit", "Соленый перекус", "Чипсы и сухарики 🍿", { TOV_EMOJI_SEMANTIC_FIT: 0.99, TOV_USER_BENEFIT: 0.01 }],
  ["fz-sweets-bridge", "Медвежата ждут 🐻", "Мармелад, вафельные трубочки и йогурт с шариками", { TOV_PART_COHERENCE: 0.01, TOV_USER_BENEFIT: 0.01 }],
  ["fz-delivery-scenario", "Вечером собрали, утром", "Забираете горячий завтрак у двери", { TOV_PART_COHERENCE: 0.01, TOV_SITUATIONAL_FACT_GROUNDING: 0.99 }],
  ["fz-product-brands", "На каждый день", "Lit, Flash Up и другие уже в продаже ⚡", { TOV_CULTURAL_REFERENCE_CLARITY: 0.99, TOV_PART_COHERENCE: 0.01, TOV_USER_BENEFIT: 0.01 }],
  ["fz-filled-dishes", "Вареники на повестке", "Посмотрите пельмени и позиции с начинкой", { TOV_FORMAT_FIT: 0.99, TOV_USER_BENEFIT: 0.01 }],
  ["fz-breakfast-products", "Сладкое утро 🥐", "Привезём сырники, вафли и зерненый творог", { TOV_USER_BENEFIT: 0.01 }],
  ["fz-water-format", "Шишкин лес пять л", "Ваша привычная большая бутылка уже в приложении", { TOV_FORMAT_FIT: 0.99, TOV_PART_COHERENCE: 0.99 }],
  ["fz-dessert-benefit", "Ломтик к чаю 🍫", "Kinder Молочный десерт уже в приложении", { TOV_USER_BENEFIT: 0.01 }],
  ["fz-icecream-brick", "Брикеты на вафлях 🍦", "Ванильный и кедровый Гроспирон уже в приложении", { TOV_EMOJI_SEMANTIC_FIT: 0.99, TOV_METAPHOR_NATURALNESS: 0.99, TOV_PART_COHERENCE: 0.01 }],
  ["fz-dill-bridge", "Хватит одной веточки", "Доставим укроп, колбасу или мороженое 🌿", { TOV_PART_COHERENCE: 0.01 }],
  ["fz-qwen-emoji-slogan", "Хрустим с вами 🍟", "Привезём чипсы, сухарики и снеки", { TOV_EMOJI_WORD_REPLACEMENT: 0.99 }],
  ["fz-qwen-emoji-evening", "Вечерний сет", "Снеки, напиток и леденцы к готовому блюду 🍿", { TOV_EMOJI_WORD_REPLACEMENT: 0.99 }],
  ["fz-qwen-emoji-short-title", "Сладкие новинки 🍫", "Посмотрите, что появилось", { TOV_EMOJI_WORD_REPLACEMENT: 0.99 }],
  ["fz-qwen-coherence-delivery", "Утро уже началось", "Оставим заказ у двери 🚪", { TOV_PART_COHERENCE: 0.99 }],
  ["fz-qwen-information-water", "Псыж 🚰", "Минеральная вода один литр", { TOV_INFORMATION_ORDER: 0.99 }],
  ["fz-qwen-benefit-quantity", "Пара позиций на себя", "Подойдёт от четырёх до семи штук", { TOV_USER_BENEFIT: 0.5 }],
  ["fz-qwen-benefit-ritual", "Кожа скажет спасибо 🧴", "Ваш утренний ритуал ухода за лицом", { TOV_USER_BENEFIT: 0.75 }],
  ["fz-qwen-word-inflection", "Сладко к чаю 🍯", "Медовые торты, пирожные и шоколад к вашему чаю", { TOV_WORD_REPETITION: 0.01 }],
  ["fz-qwen-health-neutral-yogurt", "Скучное в прошлом", "Йогурт с лимоном и десерт экзотик микс", { TOV_HEALTH_FACT_GROUNDING: 0.99 }],
  ["fz-qwen-health-neutral-dinner", "Курочка и овощи 🍗", "Собираем всё для вашего домашнего ужина", { TOV_HEALTH_FACT_GROUNDING: 0.99 }],
  ["fz-qwen-health-neutral-brands", "На каждый день", "Lit, Flash Up и другие уже в продаже ⚡", { TOV_HEALTH_FACT_GROUNDING: 0.99 }],
  ["fz-qwen-health-neutral-ration", "Сладко, но полегче", "Йогурты, хлеб и десерты для вашего рациона", { TOV_HEALTH_FACT_GROUNDING: 0.99 }],
  ["fz-qwen-health-unsupported", "Белок в печеньях 🍪", "В подборке новинки с 13–25% белка", {}, { TOV_HEALTH_FACT_GROUNDING: { minimum: 0, maximum: 0.01 } }],
  ["fz-qwen-score-one-evidence", "Белок для настроения 🐟", "Свежая форель, стейки и авокадо", { TOV_EMOJI_SEMANTIC_FIT: 0.99 }],
];
const escapeCsv = (value) => `"${String(value).replaceAll('"', '""')}"`;
const csv = ["id,short_title,short_text", ...e2eRows.map((row) => row.map(escapeCsv).join(","))].join("\r\n") + "\r\n";
const falseZeroCsv = [
  "id,short_title,short_text",
  ...falseZeroRegressionRows.map((row) => row.slice(0, 3).map(escapeCsv).join(",")),
].join("\r\n") + "\r\n";
const falseZeroOracles = {
  contractVersion: "pcqg-e13-false-zero-regression-v1",
  rowCount: falseZeroRegressionRows.length,
  rows: falseZeroRegressionRows.map(([id, title, description, minimumScores, scoreRanges = {}]) => ({
    id, title, description, minimumScores, scoreRanges,
  })),
};
const campaignContext = {
  schemaVersion: "push-campaign-context-v2",
  audience: { segments: ["любители кофе", "семьи"], sourceRef: "pcqg-e13-reviewed-e2e" },
  delivery: { minimumMinutes: 15, sourceRef: "pcqg-e13-reviewed-e2e" },
  positioning: { storefrontCount: 2, sourceRef: "pcqg-e13-reviewed-e2e" },
  location: { type: "DARKSTORE", sourceRef: "pcqg-e13-reviewed-e2e" },
  facts: [
    { factId: "product:krakovskaya", statement: "Краковская колбаса подтверждена каталогом.", status: "CONFIRMED", sourceRef: "pcqg-e13-product-catalog" },
    { factId: "product:derevenskiy-hleb", statement: "Деревенский хлеб подтверждён каталогом.", status: "CONFIRMED", sourceRef: "pcqg-e13-product-catalog" },
  ],
};

if (process.argv.includes("--check")) {
  if (!fs.existsSync(datasetPath) || fs.readFileSync(datasetPath, "utf8") !== serialized) {
    throw new Error("Reviewed dataset artifact is stale");
  }
} else {
  fs.mkdirSync(path.dirname(datasetPath), { recursive: true });
  fs.writeFileSync(datasetPath, serialized, "utf8");
  fs.mkdirSync(e2eDirectory, { recursive: true });
  fs.writeFileSync(csvPath, csv, "utf8");
  fs.writeFileSync(falseZeroCsvPath, falseZeroCsv, "utf8");
  fs.writeFileSync(falseZeroOraclePath, `${JSON.stringify(falseZeroOracles, null, 2)}\n`, "utf8");
  fs.writeFileSync(contextPath, `${JSON.stringify(campaignContext, null, 2)}\n`, "utf8");
}

console.log(`Verified ${dataset.evaluatorCount} evaluators / ${dataset.caseCount} reviewed cases; sha256=${digest}`);
