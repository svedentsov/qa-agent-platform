import {createHash} from 'node:crypto';
import {readFile, writeFile} from 'node:fs/promises';
import path from 'node:path';
import process from 'node:process';

const root = process.cwd();
const sourcePath = path.join(root,
  'docs/plans/push-content-quality-gate/48n-age-rating-template-successor.json');
const sourceCasesPath = path.join(root,
  'docs/plans/push-content-quality-gate/48o-age-rating-calibration-cases.json');
const outputPath = path.join(root,
  'docs/plans/push-content-quality-gate/48p-calibration-corrections-template-successors.json');
const outputCasesPath = path.join(root,
  'docs/plans/push-content-quality-gate/48q-calibration-corrections-cases.json');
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
if (source.length !== 51 || sourceCases.rows.length !== 51) {
  throw new Error('Expected the complete 51-evaluator source inventory');
}

const expectedChanged = new Set([
  'TOV_CONCISE_STYLE',
  'TOV_EDITORIAL_LEXICON',
  'TOV_EMOJI_OMISSION_CONTEXT',
  'TOV_EXCLAMATION',
  'TOV_PROMO_FOMO',
  'TOV_SUBTITLE_LENGTH_STANDARD',
  'TOV_USER_BENEFIT',
]);

const successors = source.map(item => {
  const value = clone(item);
  const rubric = value.content.numericRubric;
  if (value.evaluatorCode === 'TOV_CONCISE_STYLE') {
    const boundary = example(value, 'BOUNDARY');
    boundary.expectedScore = 0.75;
    boundary.expectedReason =
      'Текст в основном лаконичен; вводная фраза «Хотим сообщить» является ограниченным отклонением.';
  }
  if (value.evaluatorCode === 'TOV_EDITORIAL_LEXICON') {
    rubric.procedure = [
      '[DIR] Все релевантные употребления рекомендованы — score=1; все требуют замены — score=0.',
      'Рассматривайте каждое дословное употребление term или рекомендованного value из точного WORD_REPLACEMENTS как отдельную релевантную единицу.',
      'Употребление рекомендованного value соответствует правилу, употребление заменяемого term нарушает его.',
      'Верните долю соответствующих единиц: score = matchingCount / totalRelevantCount; одна верная и одна неверная единица дают score=0.5.',
    ];
    rubric.metricDefinition =
      'Доля употреблений, соответствующих точному опубликованному редакционному словарю и WORD_REPLACEMENTS.';
    value.content.objective = rubric.metricDefinition;
  }
  if (value.evaluatorCode === 'TOV_EMOJI_OMISSION_CONTEXT') {
    rubric.procedure = [
      '[DIR] Точное совпадение emoji с опубликованной EMOJI_COMPATIBILITY_POLICY является авторитетным для оценки.',
      'Нет emoji — score=1; явно запрещённый emoji — score=0; запись, прямо названная «пограничным отклонением», — score=0.5.',
      'Не считайте мягкий смысл emoji исключением, если точная запись справочника называет его отклонением.',
    ];
  }
  if (value.evaluatorCode === 'TOV_EXCLAMATION') {
    rubric.procedure = [
      '[DIR] Все восклицания имеют точные исключения — score=1; ни одно не имеет исключения — score=0.',
      'Каждое восклицание является отдельной релевантной единицей.',
      'Единица соответствует правилу только при точном совпадении с опубликованным исключением; без такого совпадения она нарушает правило.',
      'Верните долю соответствующих единиц: score = matchingCount / totalExclamationCount.',
    ];
    const boundary = example(value, 'BOUNDARY');
    boundary.title = 'Кое-что новое!';
    boundary.expectedEvidence = [
      {field: 'title', exactExcerpt: '!'},
      {field: 'description', exactExcerpt: '!'},
    ];
  }
  if (value.evaluatorCode === 'TOV_PROMO_FOMO') {
    rubric.procedure.push(
      'Копируйте evidence дословно: не добавляйте и не удаляйте частицы; для BAD точная цитата — «иначе останетесь без скидки».');
    const bad = example(value, 'BAD');
    bad.expectedEvidence = [
      {field: 'title', exactExcerpt: 'Только сегодня!'},
      {field: 'description', exactExcerpt: 'иначе останетесь без скидки'},
    ];
  }
  if (value.evaluatorCode === 'TOV_SUBTITLE_LENGTH_STANDARD') {
    const bad = example(value, 'BAD');
    bad.description =
      'Закажите продукты к ужину с быстрой доставкой прямо сегодня вечером и получите заказ вовремя';
    bad.expectedEvidence = [{field: 'description', exactExcerpt: bad.description}];
  }
  if (value.evaluatorCode === 'TOV_USER_BENEFIT') {
    const boundary = example(value, 'BOUNDARY');
    boundary.expectedScore = 0.75;
    boundary.expectedReason =
      'Сильная явная выгода в title преобладает, хотя description сосредоточен на действиях команды.';
  }
  value.versionId = null;
  value.contentDigest = sha(stable(value.content));
  value.compiledPrompt = renderNumeric(value);
  if (value.compiledPrompt.length > 4000) {
    throw new Error(`${value.evaluatorCode} prompt exceeds 4000 characters`);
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
cases.artifactVersion = 'pcqg-e11-exact-current-calibration-corrections-v1';
for (const row of cases.rows) {
  row.promptDigest = digestByCode.get(row.evaluatorCode);
  const boundary = row.cases.find(item => item.scenario === 'BOUNDARY');
  if (row.evaluatorCode === 'TOV_CONCISE_STYLE') {
    boundary.expectedScore = 0.75;
    boundary.expectedReason =
      'Текст в основном лаконичен; вводная фраза «Хотим сообщить» является ограниченным отклонением.';
  }
  if (row.evaluatorCode === 'TOV_EXCLAMATION') {
    boundary.title = 'Кое-что новое!';
    boundary.expectedEvidence = [
      {field: 'title', exactExcerpt: '!'},
      {field: 'description', exactExcerpt: '!'},
    ];
  }
  if (row.evaluatorCode === 'TOV_PROMO_FOMO') {
    const bad = row.cases.find(item => item.scenario === 'BAD');
    bad.expectedEvidence = [
      {field: 'title', exactExcerpt: 'Только сегодня!'},
      {field: 'description', exactExcerpt: 'иначе останетесь без скидки'},
    ];
  }
  if (row.evaluatorCode === 'TOV_SUBTITLE_LENGTH_STANDARD') {
    const bad = row.cases.find(item => item.scenario === 'BAD');
    bad.description =
      'Закажите продукты к ужину с быстрой доставкой прямо сегодня вечером и получите заказ вовремя';
    bad.expectedEvidence = [{field: 'description', exactExcerpt: bad.description}];
    row.negative.description = bad.description;
  }
  if (row.evaluatorCode === 'TOV_USER_BENEFIT') {
    boundary.expectedScore = 0.75;
    boundary.expectedReason =
      'Сильная явная выгода в title преобладает, хотя description сосредоточен на действиях команды.';
  }
}

const successorsJson = `${JSON.stringify(successors, null, 2)}\n`;
const casesJson = `${JSON.stringify(cases, null, 2)}\n`;
if (check) {
  if (await readFile(outputPath, 'utf8') !== successorsJson ||
      await readFile(outputCasesPath, 'utf8') !== casesJson) {
    throw new Error('Generated calibration-correction artifacts are stale');
  }
} else {
  await writeFile(outputPath, successorsJson, 'utf8');
  await writeFile(outputCasesPath, casesJson, 'utf8');
}
console.log(`Verified ${successors.length} successors; changed=${changed.join(',')}; maxPrompt=${
  Math.max(...successors.map(item => item.compiledPrompt.length))}`);
