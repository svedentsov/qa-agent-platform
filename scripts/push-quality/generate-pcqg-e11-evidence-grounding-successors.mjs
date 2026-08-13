import {createHash} from 'node:crypto';
import {readFile, writeFile} from 'node:fs/promises';
import path from 'node:path';
import process from 'node:process';

const root = process.cwd();
const sourcePath = path.join(root,
  'docs/plans/push-content-quality-gate/48p-calibration-corrections-template-successors.json');
const sourceCasesPath = path.join(root,
  'docs/plans/push-content-quality-gate/48q-calibration-corrections-cases.json');
const outputPath = path.join(root,
  'docs/plans/push-content-quality-gate/48r-evidence-grounding-template-successors.json');
const outputCasesPath = path.join(root,
  'docs/plans/push-content-quality-gate/48s-evidence-grounding-cases.json');
const hardenedOutputPath = path.join(root,
  'docs/plans/push-content-quality-gate/48t-word-repetition-evidence-template-successors.json');
const hardenedCasesPath = path.join(root,
  'docs/plans/push-content-quality-gate/48u-word-repetition-evidence-cases.json');
const spacingHardenedOutputPath = path.join(root,
  'docs/plans/push-content-quality-gate/48v-emoji-spacing-evidence-template-successors.json');
const spacingHardenedCasesPath = path.join(root,
  'docs/plans/push-content-quality-gate/48w-emoji-spacing-evidence-cases.json');
const healthGroundingHardenedOutputPath = path.join(root,
  'docs/plans/push-content-quality-gate/48x-health-fact-evidence-template-successors.json');
const healthGroundingHardenedCasesPath = path.join(root,
  'docs/plans/push-content-quality-gate/48y-health-fact-evidence-cases.json');
const healthGroundingNonemptyOutputPath = path.join(root,
  'docs/plans/push-content-quality-gate/48z-health-fact-nonempty-evidence-template-successors.json');
const healthGroundingNonemptyCasesPath = path.join(root,
  'docs/plans/push-content-quality-gate/48za-health-fact-nonempty-evidence-cases.json');
const healthGroundingUniqueOutputPath = path.join(root,
  'docs/plans/push-content-quality-gate/48zb-health-fact-unique-evidence-template-successors.json');
const healthGroundingUniqueCasesPath = path.join(root,
  'docs/plans/push-content-quality-gate/48zc-health-fact-unique-evidence-cases.json');
const healthGroundingPunctuationOutputPath = path.join(root,
  'docs/plans/push-content-quality-gate/48zd-health-fact-punctuation-evidence-template-successors.json');
const healthGroundingPunctuationCasesPath = path.join(root,
  'docs/plans/push-content-quality-gate/48ze-health-fact-punctuation-evidence-cases.json');
const healthGroundingTokenOutputPath = path.join(root,
  'docs/plans/push-content-quality-gate/48zf-health-fact-token-evidence-template-successors.json');
const healthGroundingTokenCasesPath = path.join(root,
  'docs/plans/push-content-quality-gate/48zg-health-fact-token-evidence-cases.json');
const healthGroundingWordOutputPath = path.join(root,
  'docs/plans/push-content-quality-gate/48zh-health-fact-word-evidence-template-successors.json');
const healthGroundingWordCasesPath = path.join(root,
  'docs/plans/push-content-quality-gate/48zi-health-fact-word-evidence-cases.json');
const healthGroundingNoClaimOutputPath = path.join(root,
  'docs/plans/push-content-quality-gate/48zj-health-fact-no-claim-template-successors.json');
const healthGroundingNoClaimCasesPath = path.join(root,
  'docs/plans/push-content-quality-gate/48zk-health-fact-no-claim-cases.json');
const healthGroundingSourceEvidenceOutputPath = path.join(root,
  'docs/plans/push-content-quality-gate/48zm-health-fact-source-evidence-template-successors.json');
const healthGroundingSourceEvidenceCasesPath = path.join(root,
  'docs/plans/push-content-quality-gate/48zn-health-fact-source-evidence-cases.json');
const healthGroundingRequiredEvidenceOutputPath = path.join(root,
  'docs/plans/push-content-quality-gate/48zo-health-fact-required-evidence-template-successors.json');
const healthGroundingRequiredEvidenceCasesPath = path.join(root,
  'docs/plans/push-content-quality-gate/48zp-health-fact-required-evidence-cases.json');
const check = process.argv.includes('--check');

const sha = value => createHash('sha256').update(value, 'utf8').digest('hex');
const artifactDigest = value => {
  const bytes = Buffer.from(value, 'utf8');
  const artifact = Buffer.alloc(bytes.length + 9);
  artifact.write('PQEV1', 0, 5, 'ascii');
  artifact.writeInt32BE(bytes.length, 5);
  bytes.copy(artifact, 9);
  return createHash('sha256').update(artifact).digest('hex');
};
const stable = value => {
  if (Array.isArray(value)) return `[${value.map(stable).join(',')}]`;
  if (value && typeof value === 'object') {
    return `{${Object.keys(value).sort().map(key =>
      `${JSON.stringify(key)}:${stable(value[key])}`).join(',')}}`;
  }
  return JSON.stringify(value);
};
const clone = value => JSON.parse(JSON.stringify(value));
const escapeRendered = value => String(value)
  .replaceAll('\\', '\\\\').replaceAll('\r', '\\r')
  .replaceAll('\n', '\\n').replaceAll('"', '\\"');
const substitute = (template, values) => Object.entries(values)
  .reduce((rendered, [key, value]) => rendered.replaceAll(`{{${key}}}`, value), template);
const renderList = (configuration, values) => values.length
  ? values.map(item => substitute(configuration.listItemTemplate, {item})).join('\n')
  : configuration.emptyListText;
const renderExamples = (configuration, examples) => examples.map(example => {
  const context = Object.entries(example.context ?? {})
    .sort(([a], [b]) => a.localeCompare(b))
    .map(([key, value]) => `\n${substitute(configuration.contextEntryTemplate, {
      key: escapeRendered(key), value: escapeRendered(value),
    })}`).join('');
  const evidence = example.expectedEvidence.map(item =>
    `\n${substitute(configuration.evidenceTemplate, {
      field: item.field, exactExcerpt: escapeRendered(item.exactExcerpt),
    })}`).join('');
  return substitute(configuration.exampleTemplate, {
    kind: example.kind,
    title: escapeRendered(example.title),
    description: escapeRendered(example.description),
    context,
    expectedScore: String(example.expectedScore),
    expectedReason: escapeRendered(example.expectedReason),
    evidence,
  });
}).join('\n');
const renderNumeric = value => {
  const {content} = value;
  const rubric = content.numericRubric;
  const configuration = content.rendererConfiguration;
  const scale = value.runtimeConfiguration.output.scoreScale;
  return substitute(configuration.promptTemplate, {
    evaluatorCode: value.evaluatorCode,
    judgeRole: rubric.judgeRole,
    metricDefinition: rubric.metricDefinition,
    allowedInputs: renderList(configuration, rubric.allowedInputs),
    applicability: renderList(configuration, content.applicability),
    procedure: renderList(configuration, rubric.procedure),
    highScoreCriteria: renderList(configuration, rubric.highScoreCriteria),
    lowScoreCriteria: renderList(configuration, rubric.lowScoreCriteria),
    reasonPolicy: rubric.reasonPolicy,
    evidencePolicy: rubric.evidencePolicy,
    exclusions: renderList(configuration, content.exclusions),
    exceptions: renderList(configuration, content.exceptions),
    requiredContext: renderList(configuration, content.requiredContext),
    anchors: scale.anchors.map(anchor => substitute(configuration.anchorTemplate, {
      value: String(anchor.value),
      label: escapeRendered(anchor.label),
      description: escapeRendered(anchor.description),
    })).join('\n'),
    examples: renderExamples(configuration, content.examples),
  }).trim();
};
const example = (value, kind) => value.content.examples.find(item => item.kind === kind);

const source = JSON.parse(await readFile(sourcePath, 'utf8'));
const sourceCases = JSON.parse(await readFile(sourceCasesPath, 'utf8'));
if (source.length !== 51 || sourceCases.rows.length !== 51 || sourceCases.caseCount !== 153) {
  throw new Error('Expected the complete 51-evaluator / 153-case source inventory');
}

const expectedChanged = new Set([
  'TOV_EMOJI_SEMANTIC_FIT',
  'TOV_EMOJI_SPACING',
  'TOV_WORD_REPETITION',
]);
const successors = source.map(item => {
  const value = clone(item);
  const rubric = value.content.numericRubric;
  if (value.evaluatorCode === 'TOV_EMOJI_SPACING') {
    rubric.evidencePolicy =
      'Evidence обязателен для любого score. quote — дословная непустая подстрока указанного поля, occurrence=1. Копируйте побуквенно без изменения слов и пробелов. Для score=1 цитируйте сам emoji без соседних слов; для score=0 — кратчайший точный фрагмент, заканчивающийся нарушающим emoji.';
    rubric.procedure.push(
      'Не восстанавливайте соседнее слово по памяти: evidence для соответствующего emoji копируйте непосредственно из title или description.');
    const good = example(value, 'GOOD');
    good.title = 'Хочется уличной еды 🍔';
    good.description = 'Привезём бургеры, шаурму и наггетсы';
    good.expectedEvidence = [{field: 'title', exactExcerpt: '🍔'}];
  }
  if (value.evaluatorCode === 'TOV_EMOJI_SEMANTIC_FIT') {
    rubric.evidencePolicy =
      'Evidence обязателен для любого score. quote — дословная непустая подстрока указанного поля, occurrence=1. Для каждого оценённого emoji цитируйте сам emoji без соседнего слова; смысловую связь опишите только в reason. Не склеивайте несмежные фрагменты.';
    rubric.procedure.push(
      'Evidence фиксирует точный emoji из исходного поля; не создавайте фразу из удалённых друг от друга слов и emoji.');
    const good = example(value, 'GOOD');
    good.title = 'Молоко кончилось?';
    good.description = 'Привезём свежее молоко, кефир или яйца 🥛';
    good.expectedEvidence = [{field: 'description', exactExcerpt: '🥛'}];
  }
  if (value.evaluatorCode === 'TOV_WORD_REPETITION') {
    rubric.allowedInputs = ['title', 'description'];
    value.content.applicability = [
      'Оценивайте title и description текущего push-сообщения.',
    ];
    rubric.procedure = [
      '[DIR] Нет дословного повтора — score=1; полный повтор коммерческой фразы — score=0.',
      'Ищите одинаковые содержательные подстроки одновременно в title и description; служебные слова не учитывайте.',
      'Не меняйте регистр и не лемматизируйте: «Кола» и «колы» не совпадают.',
      'Одно повторённое содержательное имя при различном остальном тексте — пограничный score=0.5.',
      'Верните decimal score от 0 до 1, максимум с четырьмя знаками.',
    ];
    rubric.highScoreCriteria = ['Нет дословного содержательного повтора между полями.'];
    rubric.lowScoreCriteria = ['Коммерческое слово или фраза дословно повторены между полями.'];
    rubric.evidencePolicy =
      'Evidence обязателен для любого score. quote — дословная подстрока поля, occurrence=1. Не меняйте регистр и окончания. При score=1 цитируйте исходные формы («Вода»/«воду»); при score<1 — одинаковый повтор из обоих полей.';
    value.content.exceptions = [];
    value.content.requiredContext = ['Достаточно title и description.'];
    const good = example(value, 'GOOD');
    good.title = 'Вода не кончается 💧';
    good.description = 'Привезём вашу привычную лечебно-столовую воду';
    good.expectedEvidence = [
      {field: 'title', exactExcerpt: 'Вода'},
      {field: 'description', exactExcerpt: 'воду'},
    ];
    good.expectedReason =
      '«Вода» и «воду» различаются регистром и словоформой; дословного повтора между полями нет.';
    for (const item of value.content.examples) {
      delete item.context['Справочное условие'];
    }
  }
  value.versionId = null;
  value.contentDigest = sha(stable(value.content));
  value.compiledPrompt = renderNumeric(value);
  if (value.compiledPrompt.length > 4000) {
    throw new Error(`${value.evaluatorCode} prompt exceeds 4000 characters: ${value.compiledPrompt.length}`);
  }
  value.promptDigest = artifactDigest(value.compiledPrompt);
  delete value.versionIdempotencyKeyHash;
  delete value.versionRequestFingerprint;
  return value;
});

const changed = successors.filter((item, index) =>
  item.promptDigest !== source[index].promptDigest).map(item => item.evaluatorCode);
if (changed.length !== expectedChanged.size || changed.some(code => !expectedChanged.has(code))) {
  throw new Error(`Unexpected exact successor set: ${changed.join(',')}`);
}

const digestByCode = new Map(successors.map(item => [item.evaluatorCode, item.promptDigest]));
const cases = clone(sourceCases);
cases.artifactVersion = 'pcqg-e11-evidence-grounding-regressions-v1';
for (const row of cases.rows) {
  row.promptDigest = digestByCode.get(row.evaluatorCode);
  const successor = successors.find(item => item.evaluatorCode === row.evaluatorCode);
  if (expectedChanged.has(row.evaluatorCode)) {
    for (const successorExample of successor.content.examples) {
      const matrixCase = row.cases.find(item => item.scenario === successorExample.kind);
      matrixCase.context = clone(successorExample.context);
    }
    const good = example(successor, 'GOOD');
    const caseGood = row.cases.find(item => item.scenario === 'GOOD');
    caseGood.title = good.title;
    caseGood.description = good.description;
    caseGood.expectedScore = good.expectedScore;
    caseGood.expectedReason = good.expectedReason;
    caseGood.expectedEvidence = clone(good.expectedEvidence);
    row.positive.title = good.title;
    row.positive.description = good.description;
  }
}

const hardenedSuccessors = clone(successors);
const wordRepetition = hardenedSuccessors.find(item =>
  item.evaluatorCode === 'TOV_WORD_REPETITION');
wordRepetition.content.numericRubric.procedure.push(
  'Массив evidence никогда не оставляйте пустым. При score=1 процитируйте по одной репрезентативной дословной содержательной подстроке из каждого непустого поля; эти цитаты показывают сравниваемые исходные формы, а не нарушение.');
wordRepetition.content.numericRubric.evidencePolicy =
  'Evidence обязателен для любого score и массив evidence должен содержать хотя бы одну запись. quote — дословная подстрока поля, occurrence=1. Не меняйте регистр и окончания. При score=1 процитируйте точные исходные формы из каждого непустого поля (например, title «Вода» и description «воду»); при score<1 — одинаковый повтор из обоих полей.';
wordRepetition.contentDigest = sha(stable(wordRepetition.content));
wordRepetition.compiledPrompt = renderNumeric(wordRepetition);
if (wordRepetition.compiledPrompt.length > 4000) {
  throw new Error(`TOV_WORD_REPETITION hardened prompt exceeds 4000 characters: ${
    wordRepetition.compiledPrompt.length}`);
}
wordRepetition.promptDigest = artifactDigest(wordRepetition.compiledPrompt);

const hardenedChanged = hardenedSuccessors.filter((item, index) =>
  item.promptDigest !== successors[index].promptDigest).map(item => item.evaluatorCode);
if (hardenedChanged.length !== 1 || hardenedChanged[0] !== 'TOV_WORD_REPETITION') {
  throw new Error(`Unexpected hardened successor set: ${hardenedChanged.join(',')}`);
}
const hardenedDigestByCode = new Map(hardenedSuccessors.map(item =>
  [item.evaluatorCode, item.promptDigest]));
const hardenedCases = clone(cases);
hardenedCases.artifactVersion = 'pcqg-e11-word-repetition-evidence-regression-v1';
for (const row of hardenedCases.rows) {
  row.promptDigest = hardenedDigestByCode.get(row.evaluatorCode);
}

const spacingHardenedSuccessors = clone(hardenedSuccessors);
const emojiSpacing = spacingHardenedSuccessors.find(item =>
  item.evaluatorCode === 'TOV_EMOJI_SPACING');
emojiSpacing.content.numericRubric.procedure.push(
  'Перед score=0 повторно проверьте исходную строку без нормализации: если непосредственно перед emoji есть пробел, это соответствие и score=1. В частности, в «Утро вторника: список ✅» перед ✅ стоит пробел; запрещено превращать точный фрагмент «список ✅» в выдуманный «с✅».');
emojiSpacing.content.numericRubric.evidencePolicy =
  'Evidence обязателен для любого score. quote — дословная непустая подстрока указанного поля, occurrence=1. Перед ответом проверьте, что quote буквально присутствует в исходном title или description. Для score=1 цитируйте сам emoji без соседних слов; для score=0 — кратчайший точный фрагмент из исходной строки, заканчивающийся нарушающим emoji. Никогда не удаляйте пробел между словом и emoji.';
const emojiSpacingBoundary = example(emojiSpacing, 'BOUNDARY');
emojiSpacingBoundary.title = 'Утро вторника: список ✅';
emojiSpacingBoundary.description =
  'Творожки малышу, корм кошке — всё по списку вторника уже собрано.';
emojiSpacingBoundary.expectedScore = 1;
emojiSpacingBoundary.expectedReason =
  'Перед emoji ✅ в title находится пробел, поэтому бинарный критерий соблюдён.';
emojiSpacingBoundary.expectedEvidence = [
  {field: 'title', exactExcerpt: '✅'},
];
emojiSpacing.contentDigest = sha(stable(emojiSpacing.content));
emojiSpacing.compiledPrompt = renderNumeric(emojiSpacing);
if (emojiSpacing.compiledPrompt.length > 4000) {
  throw new Error(`TOV_EMOJI_SPACING hardened prompt exceeds 4000 characters: ${
    emojiSpacing.compiledPrompt.length}`);
}
emojiSpacing.promptDigest = artifactDigest(emojiSpacing.compiledPrompt);

const spacingHardenedChanged = spacingHardenedSuccessors.filter((item, index) =>
  item.promptDigest !== hardenedSuccessors[index].promptDigest).map(item => item.evaluatorCode);
if (spacingHardenedChanged.length !== 1 ||
    spacingHardenedChanged[0] !== 'TOV_EMOJI_SPACING') {
  throw new Error(`Unexpected emoji-spacing successor set: ${
    spacingHardenedChanged.join(',')}`);
}
const spacingHardenedDigestByCode = new Map(spacingHardenedSuccessors.map(item =>
  [item.evaluatorCode, item.promptDigest]));
const spacingHardenedCases = clone(hardenedCases);
spacingHardenedCases.artifactVersion = 'pcqg-e11-emoji-spacing-evidence-regression-v1';
for (const row of spacingHardenedCases.rows) {
  row.promptDigest = spacingHardenedDigestByCode.get(row.evaluatorCode);
  if (row.evaluatorCode !== 'TOV_EMOJI_SPACING') continue;
  const boundary = row.cases.find(item => item.scenario === 'BOUNDARY');
  boundary.title = emojiSpacingBoundary.title;
  boundary.description = emojiSpacingBoundary.description;
  boundary.expectedScore = emojiSpacingBoundary.expectedScore;
  boundary.expectedReason = emojiSpacingBoundary.expectedReason;
  boundary.expectedEvidence = clone(emojiSpacingBoundary.expectedEvidence);
}

const healthGroundingHardenedSuccessors = clone(spacingHardenedSuccessors);
const healthFactGrounding = healthGroundingHardenedSuccessors.find(item =>
  item.evaluatorCode === 'TOV_HEALTH_FACT_GROUNDING');
healthFactGrounding.content.numericRubric.procedure.push(
  'Для evidence сначала выберите поле и дословно скопируйте quote из него: фрагмент description нельзя помечать title и наоборот. Проверьте наличие quote в указанном поле.');
healthFactGrounding.content.numericRubric.evidencePolicy =
  'Evidence обязателен. Каждый quote — дословная непустая подстрока указанного field, occurrence=1. Не меняйте регистр, слова и пробелы. Справочник не является evidence.';
const healthFactBoundary = example(healthFactGrounding, 'BOUNDARY');
healthFactBoundary.title = 'Сладкое продолжение 🍫';
healthFactBoundary.description =
  'Шоколадный перекус — это только разминка. Попробуйте мороженое.';
healthFactBoundary.expectedScore = 0;
healthFactBoundary.expectedReason =
  'В сообщении нет проверяемого утверждения о составе или факте здоровья.';
healthFactBoundary.expectedEvidence = [
  {field: 'description', exactExcerpt: 'Шоколадный перекус'},
];
healthFactGrounding.contentDigest = sha(stable(healthFactGrounding.content));
healthFactGrounding.compiledPrompt = renderNumeric(healthFactGrounding);
if (healthFactGrounding.compiledPrompt.length > 4000) {
  throw new Error(`TOV_HEALTH_FACT_GROUNDING hardened prompt exceeds 4000 characters: ${
    healthFactGrounding.compiledPrompt.length}`);
}
healthFactGrounding.promptDigest = artifactDigest(healthFactGrounding.compiledPrompt);

const healthGroundingHardenedChanged = healthGroundingHardenedSuccessors.filter((item, index) =>
  item.promptDigest !== spacingHardenedSuccessors[index].promptDigest).map(item => item.evaluatorCode);
if (healthGroundingHardenedChanged.length !== 1 ||
    healthGroundingHardenedChanged[0] !== 'TOV_HEALTH_FACT_GROUNDING') {
  throw new Error(`Unexpected health-fact successor set: ${
    healthGroundingHardenedChanged.join(',')}`);
}
const healthGroundingHardenedDigestByCode = new Map(healthGroundingHardenedSuccessors.map(item =>
  [item.evaluatorCode, item.promptDigest]));
const healthGroundingHardenedCases = clone(spacingHardenedCases);
healthGroundingHardenedCases.artifactVersion =
  'pcqg-e11-health-fact-evidence-regression-v1';
for (const row of healthGroundingHardenedCases.rows) {
  row.promptDigest = healthGroundingHardenedDigestByCode.get(row.evaluatorCode);
  if (row.evaluatorCode !== 'TOV_HEALTH_FACT_GROUNDING') continue;
  const boundary = row.cases.find(item => item.scenario === 'BOUNDARY');
  boundary.title = healthFactBoundary.title;
  boundary.description = healthFactBoundary.description;
  boundary.expectedScore = healthFactBoundary.expectedScore;
  boundary.expectedReason = healthFactBoundary.expectedReason;
  boundary.expectedEvidence = clone(healthFactBoundary.expectedEvidence);
}

const healthGroundingNonemptySuccessors = clone(healthGroundingHardenedSuccessors);
const healthFactNonempty = healthGroundingNonemptySuccessors.find(item =>
  item.evaluatorCode === 'TOV_HEALTH_FACT_GROUNDING');
healthFactNonempty.content.numericRubric.procedure = [
  '[DIR] Все health-утверждения подтверждены — score=1; ни одно не подтверждено или их нет — score=0.',
  'Используйте только title, description и переданные платформой опубликованные справочные записи.',
  'Выделите каждое отдельное health-утверждение и проверьте его по точной справочной записи.',
  'Если health-утверждений нет, верните score=0 и непустой evidence с репрезентативной дословной цитатой из её фактического поля.',
  'Иначе score равен доле подтверждённых health-утверждений среди всех health-утверждений.',
  'Пустой evidence запрещён. Для каждого утверждения цитируйте исходный текст; отсутствие справочного совпадения не отменяет source evidence.',
  'Верните decimal score от 0 до 1, максимум с четырьмя знаками.',
];
healthFactNonempty.content.numericRubric.evidencePolicy =
  'Evidence обязателен и никогда не бывает пустым. Каждый quote — дословная непустая подстрока указанного field, occurrence=1. Фрагмент description нельзя помечать title и наоборот. Не меняйте регистр, слова и пробелы. Справочник не является evidence.';
healthFactNonempty.contentDigest = sha(stable(healthFactNonempty.content));
healthFactNonempty.compiledPrompt = renderNumeric(healthFactNonempty);
if (healthFactNonempty.compiledPrompt.length > 4000) {
  throw new Error(`TOV_HEALTH_FACT_GROUNDING nonempty prompt exceeds 4000 characters: ${
    healthFactNonempty.compiledPrompt.length}`);
}
healthFactNonempty.promptDigest = artifactDigest(healthFactNonempty.compiledPrompt);

const healthGroundingNonemptyChanged = healthGroundingNonemptySuccessors.filter((item, index) =>
  item.promptDigest !== healthGroundingHardenedSuccessors[index].promptDigest).map(item =>
  item.evaluatorCode);
if (healthGroundingNonemptyChanged.length !== 1 ||
    healthGroundingNonemptyChanged[0] !== 'TOV_HEALTH_FACT_GROUNDING') {
  throw new Error(`Unexpected health-fact nonempty successor set: ${
    healthGroundingNonemptyChanged.join(',')}`);
}
const healthGroundingNonemptyDigestByCode = new Map(healthGroundingNonemptySuccessors.map(item =>
  [item.evaluatorCode, item.promptDigest]));
const healthGroundingNonemptyCases = clone(healthGroundingHardenedCases);
healthGroundingNonemptyCases.artifactVersion =
  'pcqg-e11-health-fact-nonempty-evidence-regression-v1';
for (const row of healthGroundingNonemptyCases.rows) {
  row.promptDigest = healthGroundingNonemptyDigestByCode.get(row.evaluatorCode);
}

const healthGroundingUniqueSuccessors = clone(healthGroundingNonemptySuccessors);
const healthFactUnique = healthGroundingUniqueSuccessors.find(item =>
  item.evaluatorCode === 'TOV_HEALTH_FACT_GROUNDING');
healthFactUnique.content.numericRubric.procedure.push(
  'Одна проверяемая health-единица даёт ровно одну evidence-запись. Не дублируйте одинаковые field+quote и не цитируйте служебную фразу о том, где указан состав. Для GOOD-примера верните только title quote «10 г белка» один раз.');
healthFactUnique.content.numericRubric.evidencePolicy =
  'Evidence обязателен и не пуст. Для каждой health-единицы верните ровно один уникальный field+quote; дубликаты запрещены. quote — дословная непустая подстрока указанного field, occurrence=1. Фрагмент description нельзя помечать title и наоборот. Справочник и служебный текст не являются evidence.';
healthFactUnique.contentDigest = sha(stable(healthFactUnique.content));
healthFactUnique.compiledPrompt = renderNumeric(healthFactUnique);
if (healthFactUnique.compiledPrompt.length > 4000) {
  throw new Error(`TOV_HEALTH_FACT_GROUNDING unique prompt exceeds 4000 characters: ${
    healthFactUnique.compiledPrompt.length}`);
}
healthFactUnique.promptDigest = artifactDigest(healthFactUnique.compiledPrompt);

const healthGroundingUniqueChanged = healthGroundingUniqueSuccessors.filter((item, index) =>
  item.promptDigest !== healthGroundingNonemptySuccessors[index].promptDigest).map(item =>
  item.evaluatorCode);
if (healthGroundingUniqueChanged.length !== 1 ||
    healthGroundingUniqueChanged[0] !== 'TOV_HEALTH_FACT_GROUNDING') {
  throw new Error(`Unexpected health-fact unique successor set: ${
    healthGroundingUniqueChanged.join(',')}`);
}
const healthGroundingUniqueDigestByCode = new Map(healthGroundingUniqueSuccessors.map(item =>
  [item.evaluatorCode, item.promptDigest]));
const healthGroundingUniqueCases = clone(healthGroundingNonemptyCases);
healthGroundingUniqueCases.artifactVersion =
  'pcqg-e11-health-fact-unique-evidence-regression-v1';
for (const row of healthGroundingUniqueCases.rows) {
  row.promptDigest = healthGroundingUniqueDigestByCode.get(row.evaluatorCode);
}

const healthGroundingPunctuationSuccessors = clone(healthGroundingUniqueSuccessors);
const healthFactPunctuation = healthGroundingPunctuationSuccessors.find(item =>
  item.evaluatorCode === 'TOV_HEALTH_FACT_GROUNDING');
healthFactPunctuation.content.numericRubric.evidencePolicy =
  'Evidence обязателен и не пуст. Для каждой health-единицы верните один уникальный field+quote. quote — точная подстрока указанного field, occurrence=1: не меняйте буквы, пробелы или пунктуацию и не добавляйте точку, которой нет в поле. Фрагмент description нельзя помечать title и наоборот. Справочник не является evidence.';
const healthFactPunctuationBoundary = example(healthFactPunctuation, 'BOUNDARY');
healthFactPunctuationBoundary.title = 'Вафли Акульчев + вода';
healthFactPunctuationBoundary.description =
  'Сладкие вафли и большая бутылка воды — то, что вы любите';
healthFactPunctuationBoundary.expectedScore = 0;
healthFactPunctuationBoundary.expectedReason =
  'В сообщении нет проверяемого утверждения о составе или факте здоровья.';
healthFactPunctuationBoundary.expectedEvidence = [
  {field: 'description', exactExcerpt: 'Сладкие вафли и большая бутылка воды — то, что вы любите'},
];
healthFactPunctuation.contentDigest = sha(stable(healthFactPunctuation.content));
healthFactPunctuation.compiledPrompt = renderNumeric(healthFactPunctuation);
if (healthFactPunctuation.compiledPrompt.length > 4000) {
  throw new Error(`TOV_HEALTH_FACT_GROUNDING punctuation prompt exceeds 4000 characters: ${
    healthFactPunctuation.compiledPrompt.length}`);
}
healthFactPunctuation.promptDigest = artifactDigest(healthFactPunctuation.compiledPrompt);

const healthGroundingPunctuationChanged = healthGroundingPunctuationSuccessors.filter((item, index) =>
  item.promptDigest !== healthGroundingUniqueSuccessors[index].promptDigest).map(item =>
  item.evaluatorCode);
if (healthGroundingPunctuationChanged.length !== 1 ||
    healthGroundingPunctuationChanged[0] !== 'TOV_HEALTH_FACT_GROUNDING') {
  throw new Error(`Unexpected health-fact punctuation successor set: ${
    healthGroundingPunctuationChanged.join(',')}`);
}
const healthGroundingPunctuationDigestByCode = new Map(
  healthGroundingPunctuationSuccessors.map(item => [item.evaluatorCode, item.promptDigest]));
const healthGroundingPunctuationCases = clone(healthGroundingUniqueCases);
healthGroundingPunctuationCases.artifactVersion =
  'pcqg-e11-health-fact-punctuation-evidence-regression-v1';
for (const row of healthGroundingPunctuationCases.rows) {
  row.promptDigest = healthGroundingPunctuationDigestByCode.get(row.evaluatorCode);
  if (row.evaluatorCode !== 'TOV_HEALTH_FACT_GROUNDING') continue;
  const boundary = row.cases.find(item => item.scenario === 'BOUNDARY');
  boundary.title = healthFactPunctuationBoundary.title;
  boundary.description = healthFactPunctuationBoundary.description;
  boundary.expectedScore = healthFactPunctuationBoundary.expectedScore;
  boundary.expectedReason = healthFactPunctuationBoundary.expectedReason;
  boundary.expectedEvidence = clone(healthFactPunctuationBoundary.expectedEvidence);
}

const healthGroundingTokenSuccessors = clone(healthGroundingPunctuationSuccessors);
const healthFactToken = healthGroundingTokenSuccessors.find(item =>
  item.evaluatorCode === 'TOV_HEALTH_FACT_GROUNDING');
healthFactToken.content.numericRubric.evidencePolicy =
  'Evidence обязателен. Одна health-единица — один уникальный field+quote. quote — точная подстрока field, occurrence=1; не меняйте символы и не переносите цитату между полями. Если health-утверждений нет, цитируйте одно слово без пунктуации из description, иначе из title. Справочник не evidence.';
const healthFactTokenBoundary = example(healthFactToken, 'BOUNDARY');
healthFactTokenBoundary.title = 'На всю семью 💧';
healthFactTokenBoundary.description =
  'Взяли для вас воду 5 л — хватит на всех домочадцев';
healthFactTokenBoundary.expectedScore = 0;
healthFactTokenBoundary.expectedReason =
  'В сообщении нет проверяемого утверждения о составе или факте здоровья.';
healthFactTokenBoundary.expectedEvidence = [
  {field: 'description', exactExcerpt: 'воду'},
];
healthFactToken.contentDigest = sha(stable(healthFactToken.content));
healthFactToken.compiledPrompt = renderNumeric(healthFactToken);
if (healthFactToken.compiledPrompt.length > 4000) {
  throw new Error(`TOV_HEALTH_FACT_GROUNDING token prompt exceeds 4000 characters: ${
    healthFactToken.compiledPrompt.length}`);
}
healthFactToken.promptDigest = artifactDigest(healthFactToken.compiledPrompt);

const healthGroundingTokenChanged = healthGroundingTokenSuccessors.filter((item, index) =>
  item.promptDigest !== healthGroundingPunctuationSuccessors[index].promptDigest).map(item =>
  item.evaluatorCode);
if (healthGroundingTokenChanged.length !== 1 ||
    healthGroundingTokenChanged[0] !== 'TOV_HEALTH_FACT_GROUNDING') {
  throw new Error(`Unexpected health-fact token successor set: ${
    healthGroundingTokenChanged.join(',')}`);
}
const healthGroundingTokenDigestByCode = new Map(
  healthGroundingTokenSuccessors.map(item => [item.evaluatorCode, item.promptDigest]));
const healthGroundingTokenCases = clone(healthGroundingPunctuationCases);
healthGroundingTokenCases.artifactVersion =
  'pcqg-e11-health-fact-token-evidence-regression-v1';
for (const row of healthGroundingTokenCases.rows) {
  row.promptDigest = healthGroundingTokenDigestByCode.get(row.evaluatorCode);
  if (row.evaluatorCode !== 'TOV_HEALTH_FACT_GROUNDING') continue;
  const boundary = row.cases.find(item => item.scenario === 'BOUNDARY');
  boundary.title = healthFactTokenBoundary.title;
  boundary.description = healthFactTokenBoundary.description;
  boundary.expectedScore = healthFactTokenBoundary.expectedScore;
  boundary.expectedReason = healthFactTokenBoundary.expectedReason;
  boundary.expectedEvidence = clone(healthFactTokenBoundary.expectedEvidence);
}

const healthGroundingWordSuccessors = clone(healthGroundingTokenSuccessors);
const healthFactWord = healthGroundingWordSuccessors.find(item =>
  item.evaluatorCode === 'TOV_HEALTH_FACT_GROUNDING');
healthFactWord.content.numericRubric.evidencePolicy =
  'Evidence обязателен. Для каждой health-единицы верните один уникальный field+quote: ровно одно характерное слово без пунктуации из фактического поля, occurrence=1. Не изменяйте слово и не переносите quote между title и description. Если health-утверждений нет, так же цитируйте одно слово из description, иначе из title. Справочник не evidence.';
const healthFactWordGood = example(healthFactWord, 'GOOD');
healthFactWordGood.title = 'Йогурт: 10 г белка';
healthFactWordGood.description = 'Состав указан на упаковке';
healthFactWordGood.expectedScore = 1;
healthFactWordGood.expectedReason =
  'Утверждение о содержании белка подтверждено переданной справочной записью.';
healthFactWordGood.expectedEvidence = [
  {field: 'title', exactExcerpt: 'белка'},
];
const healthFactWordBad = example(healthFactWord, 'BAD');
healthFactWordBad.title = 'Йогурт';
healthFactWordBad.description = 'Снижает риск простуды';
healthFactWordBad.expectedScore = 0;
healthFactWordBad.expectedReason =
  'Утверждение о снижении риска простуды не подтверждено переданной справочной записью.';
healthFactWordBad.expectedEvidence = [
  {field: 'description', exactExcerpt: 'простуды'},
];
healthFactWord.contentDigest = sha(stable(healthFactWord.content));
healthFactWord.compiledPrompt = renderNumeric(healthFactWord);
if (healthFactWord.compiledPrompt.length > 4000) {
  throw new Error(`TOV_HEALTH_FACT_GROUNDING word prompt exceeds 4000 characters: ${
    healthFactWord.compiledPrompt.length}`);
}
healthFactWord.promptDigest = artifactDigest(healthFactWord.compiledPrompt);

const healthGroundingWordChanged = healthGroundingWordSuccessors.filter((item, index) =>
  item.promptDigest !== healthGroundingTokenSuccessors[index].promptDigest).map(item =>
  item.evaluatorCode);
if (healthGroundingWordChanged.length !== 1 ||
    healthGroundingWordChanged[0] !== 'TOV_HEALTH_FACT_GROUNDING') {
  throw new Error(`Unexpected health-fact word successor set: ${
    healthGroundingWordChanged.join(',')}`);
}
const healthGroundingWordDigestByCode = new Map(
  healthGroundingWordSuccessors.map(item => [item.evaluatorCode, item.promptDigest]));
const healthGroundingWordCases = clone(healthGroundingTokenCases);
healthGroundingWordCases.artifactVersion =
  'pcqg-e11-health-fact-word-evidence-regression-v1';
for (const row of healthGroundingWordCases.rows) {
  row.promptDigest = healthGroundingWordDigestByCode.get(row.evaluatorCode);
  if (row.evaluatorCode !== 'TOV_HEALTH_FACT_GROUNDING') continue;
  const successor = healthGroundingWordSuccessors.find(item =>
    item.evaluatorCode === row.evaluatorCode);
  for (const successorExample of successor.content.examples) {
    const matrixCase = row.cases.find(item => item.scenario === successorExample.kind);
    matrixCase.title = successorExample.title;
    matrixCase.description = successorExample.description;
    matrixCase.context = clone(successorExample.context);
    matrixCase.expectedScore = successorExample.expectedScore;
    matrixCase.expectedReason = successorExample.expectedReason;
    matrixCase.expectedEvidence = clone(successorExample.expectedEvidence);
  }
  row.positive.title = healthFactWordGood.title;
  row.positive.description = healthFactWordGood.description;
}

const healthGroundingNoClaimSuccessors = clone(healthGroundingWordSuccessors);
const healthFactNoClaim = healthGroundingNoClaimSuccessors.find(item =>
  item.evaluatorCode === 'TOV_HEALTH_FACT_GROUNDING');
healthFactNoClaim.content.numericRubric.procedure = [
  '[DIR] Нет health-утверждений или все подтверждены — score=1; при наличии утверждений ни одно не подтверждено — score=0.',
  'Используйте только title, description и переданные платформой опубликованные справочные записи.',
  'Выделите каждое отдельное health-утверждение и проверьте его по точной справочной записи.',
  'Если health-утверждений нет, верните score=1 и evidence=[]. Не придумывайте evidence для отсутствующего утверждения.',
  'Иначе score равен доле подтверждённых health-утверждений среди всех health-утверждений.',
  'Для каждого существующего утверждения верните одну точную evidence-запись из фактического поля.',
  'Верните decimal score от 0 до 1, максимум с четырьмя знаками.',
];
healthFactNoClaim.content.numericRubric.evidencePolicy =
  'Когда health-утверждений нет, evidence должен быть пустым массивом. Иначе для каждой health-единицы верните один уникальный field+quote: точную дословную подстроку фактического поля, occurrence=1. Не переносите quote между title и description. Справочник не evidence.';
const healthFactNoClaimBoundary = example(healthFactNoClaim, 'BOUNDARY');
healthFactNoClaimBoundary.title = 'На всю семью 💧';
healthFactNoClaimBoundary.description =
  'Взяли для вас воду 5 л — хватит на всех домочадцев';
healthFactNoClaimBoundary.expectedScore = 1;
healthFactNoClaimBoundary.expectedReason =
  'В сообщении нет health-утверждений, поэтому неподтверждённых утверждений тоже нет.';
healthFactNoClaimBoundary.expectedEvidence = [];
healthFactNoClaim.contentDigest = sha(stable(healthFactNoClaim.content));
healthFactNoClaim.compiledPrompt = renderNumeric(healthFactNoClaim);
if (healthFactNoClaim.compiledPrompt.length > 4000) {
  throw new Error(`TOV_HEALTH_FACT_GROUNDING no-claim prompt exceeds 4000 characters: ${
    healthFactNoClaim.compiledPrompt.length}`);
}
healthFactNoClaim.promptDigest = artifactDigest(healthFactNoClaim.compiledPrompt);

const healthGroundingNoClaimChanged = healthGroundingNoClaimSuccessors.filter((item, index) =>
  item.promptDigest !== healthGroundingWordSuccessors[index].promptDigest).map(item =>
  item.evaluatorCode);
if (healthGroundingNoClaimChanged.length !== 1 ||
    healthGroundingNoClaimChanged[0] !== 'TOV_HEALTH_FACT_GROUNDING') {
  throw new Error(`Unexpected health-fact no-claim successor set: ${
    healthGroundingNoClaimChanged.join(',')}`);
}
const healthGroundingNoClaimDigestByCode = new Map(
  healthGroundingNoClaimSuccessors.map(item => [item.evaluatorCode, item.promptDigest]));
const healthGroundingNoClaimCases = clone(healthGroundingWordCases);
healthGroundingNoClaimCases.artifactVersion =
  'pcqg-e11-health-fact-no-claim-regression-v1';
for (const row of healthGroundingNoClaimCases.rows) {
  row.promptDigest = healthGroundingNoClaimDigestByCode.get(row.evaluatorCode);
  if (row.evaluatorCode !== 'TOV_HEALTH_FACT_GROUNDING') continue;
  const boundary = row.cases.find(item => item.scenario === 'BOUNDARY');
  boundary.title = healthFactNoClaimBoundary.title;
  boundary.description = healthFactNoClaimBoundary.description;
  boundary.expectedScore = healthFactNoClaimBoundary.expectedScore;
  boundary.expectedReason = healthFactNoClaimBoundary.expectedReason;
  boundary.expectedEvidence = [];
  boundary.allowEmptyEvidence = true;
}

const healthGroundingSourceEvidenceSuccessors = clone(healthGroundingNoClaimSuccessors);
const healthFactSourceEvidence = healthGroundingSourceEvidenceSuccessors.find(item =>
  item.evaluatorCode === 'TOV_HEALTH_FACT_GROUNDING');
healthFactSourceEvidence.content.numericRubric.procedure = [
  '[DIR] Нет health-утверждений или все подтверждены — score=1; при наличии утверждений ни одно не подтверждено — score=0.',
  'Используйте только title, description и переданные платформой опубликованные справочные записи.',
  'Выделите каждое отдельное health-утверждение и проверьте его по точной справочной записи.',
  'Если health-утверждений нет, верните score=1 и evidence=[]. Не придумывайте evidence для отсутствующего утверждения.',
  'Иначе score равен доле подтверждённых health-утверждений среди всех health-утверждений.',
  'Для каждого утверждения верните одну evidence-запись из поля, где оно буквально написано.',
  'Перед JSON проверьте: evidence.quote — дословная подстрока указанного поля. Иначе исправьте field или quote.',
  'Справочники используйте только для решения; копировать их текст в evidence запрещено.',
  'Верните decimal score от 0 до 1, максимум с четырьмя знаками.',
];
healthFactSourceEvidence.content.numericRubric.evidencePolicy =
  'Нет health-утверждений — evidence=[]. Иначе для каждого утверждения верните уникальный field+quote: quote обязан буквально встречаться в указанном title или description, occurrence=1. Справочник не evidence. В GOOD допустима цитата title «Йогурт: 10 г белка»; справочную формулировку «В йогурте 10 г белка» возвращать запрещено.';
const healthFactSourceEvidenceGood = example(healthFactSourceEvidence, 'GOOD');
healthFactSourceEvidenceGood.expectedEvidence = [
  {field: 'title', exactExcerpt: 'Йогурт: 10 г белка'},
];
healthFactSourceEvidence.contentDigest = sha(stable(healthFactSourceEvidence.content));
healthFactSourceEvidence.compiledPrompt = renderNumeric(healthFactSourceEvidence);
if (healthFactSourceEvidence.compiledPrompt.length > 4000) {
  throw new Error(`TOV_HEALTH_FACT_GROUNDING source-evidence prompt exceeds 4000 characters: ${
    healthFactSourceEvidence.compiledPrompt.length}`);
}
healthFactSourceEvidence.promptDigest = artifactDigest(healthFactSourceEvidence.compiledPrompt);

const healthGroundingSourceEvidenceChanged =
  healthGroundingSourceEvidenceSuccessors.filter((item, index) =>
    item.promptDigest !== healthGroundingNoClaimSuccessors[index].promptDigest).map(item =>
    item.evaluatorCode);
if (healthGroundingSourceEvidenceChanged.length !== 1 ||
    healthGroundingSourceEvidenceChanged[0] !== 'TOV_HEALTH_FACT_GROUNDING') {
  throw new Error(`Unexpected health-fact source-evidence successor set: ${
    healthGroundingSourceEvidenceChanged.join(',')}`);
}
const healthGroundingSourceEvidenceDigestByCode = new Map(
  healthGroundingSourceEvidenceSuccessors.map(item => [item.evaluatorCode, item.promptDigest]));
const healthGroundingSourceEvidenceCases = clone(healthGroundingNoClaimCases);
healthGroundingSourceEvidenceCases.artifactVersion =
  'pcqg-e11-health-fact-source-evidence-regression-v1';
for (const row of healthGroundingSourceEvidenceCases.rows) {
  row.promptDigest = healthGroundingSourceEvidenceDigestByCode.get(row.evaluatorCode);
  if (row.evaluatorCode !== 'TOV_HEALTH_FACT_GROUNDING') continue;
  const good = row.cases.find(item => item.scenario === 'GOOD');
  good.expectedEvidence = clone(healthFactSourceEvidenceGood.expectedEvidence);
}

const healthGroundingRequiredEvidenceSuccessors =
  clone(healthGroundingSourceEvidenceSuccessors);
const healthFactRequiredEvidence = healthGroundingRequiredEvidenceSuccessors.find(item =>
  item.evaluatorCode === 'TOV_HEALTH_FACT_GROUNDING');
healthFactRequiredEvidence.content.numericRubric.procedure.splice(6, 0,
  'Пустой evidence — только без утверждений; при score<1 цитируйте каждое неподтверждённое утверждение.');
healthFactRequiredEvidence.content.numericRubric.evidencePolicy +=
  ' В BAD обязателен description «Снижает риск простуды»; score=0 с evidence=[] невалиден.';
const healthFactRequiredEvidenceBad = example(healthFactRequiredEvidence, 'BAD');
healthFactRequiredEvidenceBad.expectedEvidence = [
  {field: 'description', exactExcerpt: 'Снижает риск простуды'},
];
healthFactRequiredEvidence.contentDigest = sha(stable(healthFactRequiredEvidence.content));
healthFactRequiredEvidence.compiledPrompt = renderNumeric(healthFactRequiredEvidence);
if (healthFactRequiredEvidence.compiledPrompt.length > 4000) {
  throw new Error(`TOV_HEALTH_FACT_GROUNDING required-evidence prompt exceeds 4000 characters: ${
    healthFactRequiredEvidence.compiledPrompt.length}`);
}
healthFactRequiredEvidence.promptDigest = artifactDigest(healthFactRequiredEvidence.compiledPrompt);

const healthGroundingRequiredEvidenceChanged =
  healthGroundingRequiredEvidenceSuccessors.filter((item, index) =>
    item.promptDigest !== healthGroundingSourceEvidenceSuccessors[index].promptDigest).map(item =>
    item.evaluatorCode);
if (healthGroundingRequiredEvidenceChanged.length !== 1 ||
    healthGroundingRequiredEvidenceChanged[0] !== 'TOV_HEALTH_FACT_GROUNDING') {
  throw new Error(`Unexpected health-fact required-evidence successor set: ${
    healthGroundingRequiredEvidenceChanged.join(',')}`);
}
const healthGroundingRequiredEvidenceDigestByCode = new Map(
  healthGroundingRequiredEvidenceSuccessors.map(item => [item.evaluatorCode, item.promptDigest]));
const healthGroundingRequiredEvidenceCases = clone(healthGroundingSourceEvidenceCases);
healthGroundingRequiredEvidenceCases.artifactVersion =
  'pcqg-e11-health-fact-required-evidence-regression-v1';
for (const row of healthGroundingRequiredEvidenceCases.rows) {
  row.promptDigest = healthGroundingRequiredEvidenceDigestByCode.get(row.evaluatorCode);
  if (row.evaluatorCode !== 'TOV_HEALTH_FACT_GROUNDING') continue;
  const bad = row.cases.find(item => item.scenario === 'BAD');
  bad.expectedEvidence = clone(healthFactRequiredEvidenceBad.expectedEvidence);
}

const successorsJson = `${JSON.stringify(successors, null, 2)}\n`;
const casesJson = `${JSON.stringify(cases, null, 2)}\n`;
const hardenedSuccessorsJson = `${JSON.stringify(hardenedSuccessors, null, 2)}\n`;
const hardenedCasesJson = `${JSON.stringify(hardenedCases, null, 2)}\n`;
const spacingHardenedSuccessorsJson = `${JSON.stringify(spacingHardenedSuccessors, null, 2)}\n`;
const spacingHardenedCasesJson = `${JSON.stringify(spacingHardenedCases, null, 2)}\n`;
const healthGroundingHardenedSuccessorsJson =
  `${JSON.stringify(healthGroundingHardenedSuccessors, null, 2)}\n`;
const healthGroundingHardenedCasesJson =
  `${JSON.stringify(healthGroundingHardenedCases, null, 2)}\n`;
const healthGroundingNonemptySuccessorsJson =
  `${JSON.stringify(healthGroundingNonemptySuccessors, null, 2)}\n`;
const healthGroundingNonemptyCasesJson =
  `${JSON.stringify(healthGroundingNonemptyCases, null, 2)}\n`;
const healthGroundingUniqueSuccessorsJson =
  `${JSON.stringify(healthGroundingUniqueSuccessors, null, 2)}\n`;
const healthGroundingUniqueCasesJson =
  `${JSON.stringify(healthGroundingUniqueCases, null, 2)}\n`;
const healthGroundingPunctuationSuccessorsJson =
  `${JSON.stringify(healthGroundingPunctuationSuccessors, null, 2)}\n`;
const healthGroundingPunctuationCasesJson =
  `${JSON.stringify(healthGroundingPunctuationCases, null, 2)}\n`;
const healthGroundingTokenSuccessorsJson =
  `${JSON.stringify(healthGroundingTokenSuccessors, null, 2)}\n`;
const healthGroundingTokenCasesJson =
  `${JSON.stringify(healthGroundingTokenCases, null, 2)}\n`;
const healthGroundingWordSuccessorsJson =
  `${JSON.stringify(healthGroundingWordSuccessors, null, 2)}\n`;
const healthGroundingWordCasesJson =
  `${JSON.stringify(healthGroundingWordCases, null, 2)}\n`;
const healthGroundingNoClaimSuccessorsJson =
  `${JSON.stringify(healthGroundingNoClaimSuccessors, null, 2)}\n`;
const healthGroundingNoClaimCasesJson =
  `${JSON.stringify(healthGroundingNoClaimCases, null, 2)}\n`;
const healthGroundingSourceEvidenceSuccessorsJson =
  `${JSON.stringify(healthGroundingSourceEvidenceSuccessors, null, 2)}\n`;
const healthGroundingSourceEvidenceCasesJson =
  `${JSON.stringify(healthGroundingSourceEvidenceCases, null, 2)}\n`;
const healthGroundingRequiredEvidenceSuccessorsJson =
  `${JSON.stringify(healthGroundingRequiredEvidenceSuccessors, null, 2)}\n`;
const healthGroundingRequiredEvidenceCasesJson =
  `${JSON.stringify(healthGroundingRequiredEvidenceCases, null, 2)}\n`;
if (check) {
  if (await readFile(outputPath, 'utf8') !== successorsJson ||
      await readFile(outputCasesPath, 'utf8') !== casesJson ||
      await readFile(hardenedOutputPath, 'utf8') !== hardenedSuccessorsJson ||
      await readFile(hardenedCasesPath, 'utf8') !== hardenedCasesJson ||
      await readFile(spacingHardenedOutputPath, 'utf8') !== spacingHardenedSuccessorsJson ||
      await readFile(spacingHardenedCasesPath, 'utf8') !== spacingHardenedCasesJson ||
      await readFile(healthGroundingHardenedOutputPath, 'utf8') !==
        healthGroundingHardenedSuccessorsJson ||
      await readFile(healthGroundingHardenedCasesPath, 'utf8') !==
        healthGroundingHardenedCasesJson ||
      await readFile(healthGroundingNonemptyOutputPath, 'utf8') !==
        healthGroundingNonemptySuccessorsJson ||
      await readFile(healthGroundingNonemptyCasesPath, 'utf8') !==
        healthGroundingNonemptyCasesJson ||
      await readFile(healthGroundingUniqueOutputPath, 'utf8') !==
        healthGroundingUniqueSuccessorsJson ||
      await readFile(healthGroundingUniqueCasesPath, 'utf8') !==
        healthGroundingUniqueCasesJson ||
      await readFile(healthGroundingPunctuationOutputPath, 'utf8') !==
        healthGroundingPunctuationSuccessorsJson ||
      await readFile(healthGroundingPunctuationCasesPath, 'utf8') !==
        healthGroundingPunctuationCasesJson ||
      await readFile(healthGroundingTokenOutputPath, 'utf8') !==
        healthGroundingTokenSuccessorsJson ||
      await readFile(healthGroundingTokenCasesPath, 'utf8') !==
        healthGroundingTokenCasesJson ||
      await readFile(healthGroundingWordOutputPath, 'utf8') !==
        healthGroundingWordSuccessorsJson ||
      await readFile(healthGroundingWordCasesPath, 'utf8') !==
        healthGroundingWordCasesJson ||
      await readFile(healthGroundingNoClaimOutputPath, 'utf8') !==
        healthGroundingNoClaimSuccessorsJson ||
      await readFile(healthGroundingNoClaimCasesPath, 'utf8') !==
        healthGroundingNoClaimCasesJson ||
      await readFile(healthGroundingSourceEvidenceOutputPath, 'utf8') !==
        healthGroundingSourceEvidenceSuccessorsJson ||
      await readFile(healthGroundingSourceEvidenceCasesPath, 'utf8') !==
        healthGroundingSourceEvidenceCasesJson ||
      await readFile(healthGroundingRequiredEvidenceOutputPath, 'utf8') !==
        healthGroundingRequiredEvidenceSuccessorsJson ||
      await readFile(healthGroundingRequiredEvidenceCasesPath, 'utf8') !==
        healthGroundingRequiredEvidenceCasesJson) {
    throw new Error('Generated evidence-grounding artifacts are stale');
  }
} else {
  await writeFile(outputPath, successorsJson, 'utf8');
  await writeFile(outputCasesPath, casesJson, 'utf8');
  await writeFile(hardenedOutputPath, hardenedSuccessorsJson, 'utf8');
  await writeFile(hardenedCasesPath, hardenedCasesJson, 'utf8');
  await writeFile(spacingHardenedOutputPath, spacingHardenedSuccessorsJson, 'utf8');
  await writeFile(spacingHardenedCasesPath, spacingHardenedCasesJson, 'utf8');
  await writeFile(healthGroundingHardenedOutputPath,
    healthGroundingHardenedSuccessorsJson, 'utf8');
  await writeFile(healthGroundingHardenedCasesPath,
    healthGroundingHardenedCasesJson, 'utf8');
  await writeFile(healthGroundingNonemptyOutputPath,
    healthGroundingNonemptySuccessorsJson, 'utf8');
  await writeFile(healthGroundingNonemptyCasesPath,
    healthGroundingNonemptyCasesJson, 'utf8');
  await writeFile(healthGroundingUniqueOutputPath,
    healthGroundingUniqueSuccessorsJson, 'utf8');
  await writeFile(healthGroundingUniqueCasesPath,
    healthGroundingUniqueCasesJson, 'utf8');
  await writeFile(healthGroundingPunctuationOutputPath,
    healthGroundingPunctuationSuccessorsJson, 'utf8');
  await writeFile(healthGroundingPunctuationCasesPath,
    healthGroundingPunctuationCasesJson, 'utf8');
  await writeFile(healthGroundingTokenOutputPath,
    healthGroundingTokenSuccessorsJson, 'utf8');
  await writeFile(healthGroundingTokenCasesPath,
    healthGroundingTokenCasesJson, 'utf8');
  await writeFile(healthGroundingWordOutputPath,
    healthGroundingWordSuccessorsJson, 'utf8');
  await writeFile(healthGroundingWordCasesPath,
    healthGroundingWordCasesJson, 'utf8');
  await writeFile(healthGroundingNoClaimOutputPath,
    healthGroundingNoClaimSuccessorsJson, 'utf8');
  await writeFile(healthGroundingNoClaimCasesPath,
    healthGroundingNoClaimCasesJson, 'utf8');
  await writeFile(healthGroundingSourceEvidenceOutputPath,
    healthGroundingSourceEvidenceSuccessorsJson, 'utf8');
  await writeFile(healthGroundingSourceEvidenceCasesPath,
    healthGroundingSourceEvidenceCasesJson, 'utf8');
  await writeFile(healthGroundingRequiredEvidenceOutputPath,
    healthGroundingRequiredEvidenceSuccessorsJson, 'utf8');
  await writeFile(healthGroundingRequiredEvidenceCasesPath,
    healthGroundingRequiredEvidenceCasesJson, 'utf8');
}
console.log(`Verified ${successors.length} successors; changed=${changed.join(',')}; maxPrompt=${
  Math.max(...successors.map(item => item.compiledPrompt.length))}; hardened=${
  hardenedChanged.join(',')}; spacingHardened=${spacingHardenedChanged.join(',')}; healthHardened=${
  healthGroundingHardenedChanged.join(',')}; healthNonempty=${
  healthGroundingNonemptyChanged.join(',')}; healthUnique=${
  healthGroundingUniqueChanged.join(',')}; healthPunctuation=${
  healthGroundingPunctuationChanged.join(',')}; healthToken=${
  healthGroundingTokenChanged.join(',')}; healthWord=${
  healthGroundingWordChanged.join(',')}; healthNoClaim=${
  healthGroundingNoClaimChanged.join(',')}; healthSourceEvidence=${
  healthGroundingSourceEvidenceChanged.join(',')}; healthRequiredEvidence=${
  healthGroundingRequiredEvidenceChanged.join(',')}`);
