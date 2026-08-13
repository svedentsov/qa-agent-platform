import {createHash} from 'node:crypto';
import {readFile, writeFile} from 'node:fs/promises';
import path from 'node:path';
import process from 'node:process';

const root = process.cwd();
const sourcePath = path.join(root,
  'docs/plans/push-content-quality-gate/48j-applicability-template-successors.json');
const sourceCasesPath = path.join(root,
  'docs/plans/push-content-quality-gate/48k-applicability-calibration-cases.json');
const outputPath = path.join(root,
  'docs/plans/push-content-quality-gate/48l-word-repetition-template-successor.json');
const outputCasesPath = path.join(root,
  'docs/plans/push-content-quality-gate/48m-word-repetition-calibration-cases.json');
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
  .reduce((rendered, [key, value]) =>
    rendered.replaceAll(`{{${key}}}`, value), template);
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
  const content = value.content;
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

const source = JSON.parse(await readFile(sourcePath, 'utf8'));
const sourceCases = JSON.parse(await readFile(sourceCasesPath, 'utf8'));
if (source.length !== 51 || sourceCases.rows.length !== 51) {
  throw new Error('Expected the complete 51-evaluator source inventory');
}

const successors = source.map(item => {
  const value = clone(item);
  if (value.evaluatorCode === 'TOV_WORD_REPETITION') {
    const rubric = value.content.numericRubric;
    rubric.judgeRole =
      'Вы — эксперт по метрике «Повтор слов». Оценивайте только эту характеристику.';
    rubric.metricDefinition =
      'Нежелательный повтор — дословно одинаковое содержательное слово или фраза одновременно в title и description. Сравнивай точный Unicode-текст с учётом регистра и словоформы: «Кола» и «колы» — не повтор. Совпадение служебного слова не учитывай.';
    rubric.procedure[0] = '[DIR] Нет повтора — score=1; повтор — score=0.';
    rubric.procedure[2] =
      'Сначала найди одинаковые дословные подстроки в title и description. Не меняй регистр и не лемматизируй: «Кола» и «колы» не совпадают. Нет повтора — score=1; полный повтор коммерческой фразы — score=0.';
    value.content.objective = rubric.metricDefinition;
    value.content.examples[0] = {
      ...value.content.examples[0],
      title: 'Кола в большом формате',
      description: '2 литра любимой колы — хватит на всех 🍹',
      expectedEvidence: [
        {field: 'title', exactExcerpt: 'Кола'},
        {field: 'description', exactExcerpt: 'любимой колы'},
      ],
      expectedScore: 1,
      expectedReason:
        '«Кола» и «колы» различаются регистром и словоформой; дословного повтора между полями нет.',
    };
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
if (changed.length !== 1 || changed[0] !== 'TOV_WORD_REPETITION') {
  throw new Error(`Unexpected exact-surface successor set: ${changed.join(',')}`);
}

const digestByCode = new Map(successors.map(item =>
  [item.evaluatorCode, item.promptDigest]));
const cases = clone(sourceCases);
cases.artifactVersion = 'pcqg-e11-word-repetition-exact-surface-calibration-v1';
for (const row of cases.rows) {
  row.promptDigest = digestByCode.get(row.evaluatorCode);
  if (row.evaluatorCode === 'TOV_WORD_REPETITION') {
    const good = row.cases.find(item => item.scenario === 'GOOD');
    good.title = 'Кола в большом формате';
    good.description = '2 литра любимой колы — хватит на всех 🍹';
    good.expectedScore = 1;
    good.expectedReason =
      '«Кола» и «колы» различаются регистром и словоформой; дословного повтора между полями нет.';
    good.expectedEvidence = [
      {field: 'title', exactExcerpt: 'Кола'},
      {field: 'description', exactExcerpt: 'любимой колы'},
    ];
    row.positive.title = good.title;
    row.positive.description = good.description;
    row.positive.expectedScore = good.expectedScore;
  }
}

const successorsJson = `${JSON.stringify(successors, null, 2)}\n`;
const casesJson = `${JSON.stringify(cases, null, 2)}\n`;
if (check) {
  if (await readFile(outputPath, 'utf8') !== successorsJson ||
      await readFile(outputCasesPath, 'utf8') !== casesJson) {
    throw new Error('Generated exact-surface artifacts are stale');
  }
} else {
  await writeFile(outputPath, successorsJson, 'utf8');
  await writeFile(outputCasesPath, casesJson, 'utf8');
}
console.log(`Verified ${successors.length} exact-surface successors; changed=${changed.join(',')}; maxPrompt=${
  Math.max(...successors.map(item => item.compiledPrompt.length))}`);
