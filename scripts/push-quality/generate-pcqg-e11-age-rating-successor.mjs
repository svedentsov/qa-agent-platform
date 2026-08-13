import {createHash} from 'node:crypto';
import {readFile, writeFile} from 'node:fs/promises';
import path from 'node:path';
import process from 'node:process';

const root = process.cwd();
const sourcePath = path.join(root,
  'docs/plans/push-content-quality-gate/48l-word-repetition-template-successor.json');
const sourceCasesPath = path.join(root,
  'docs/plans/push-content-quality-gate/48m-word-repetition-calibration-cases.json');
const outputPath = path.join(root,
  'docs/plans/push-content-quality-gate/48n-age-rating-template-successor.json');
const outputCasesPath = path.join(root,
  'docs/plans/push-content-quality-gate/48o-age-rating-calibration-cases.json');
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

const source = JSON.parse(await readFile(sourcePath, 'utf8'));
const sourceCases = JSON.parse(await readFile(sourceCasesPath, 'utf8'));
if (source.length !== 51 || sourceCases.rows.length !== 51) {
  throw new Error('Expected the complete 51-evaluator source inventory');
}

const successors = source.map(item => {
  const value = clone(item);
  if (value.evaluatorCode === 'TOV_AGE_RATING') {
    const rubric = value.content.numericRubric;
    rubric.judgeRole =
      'Вы — независимый эксперт по метрике «Возрастная маркировка». Оценивайте только наличие возрастной маркировки в тексте push-сообщения.';
    rubric.metricDefinition =
      'Score=1, только если в title и description нет явной или косвенной возрастной маркировки. Score=0 при любой возрастной маркировке, включая «18+» и «для взрослых».';
    rubric.procedure = [
      '[DIR] Возрастной маркировки нет — score=1; явная или косвенная возрастная маркировка есть — score=0.',
      'Если найдена «18+», «для взрослых» или другая дословно наблюдаемая возрастная маркировка, верните score=0.',
      'Если возрастной маркировки нет, верните score=1.',
    ];
    rubric.highScoreCriteria = [
      'В title и description нет явной или косвенной возрастной маркировки.',
    ];
    rubric.lowScoreCriteria = [
      'В title или description есть дословно наблюдаемая возрастная маркировка, включая «18+» или «для взрослых».',
    ];
    value.content.objective = rubric.metricDefinition;
    const boundary = value.content.examples.find(example => example.kind === 'BOUNDARY');
    boundary.expectedScore = 0;
    boundary.expectedReason =
      'Фраза «для взрослых» является косвенной возрастной маркировкой и нарушает правило.';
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
if (changed.length !== 1 || changed[0] !== 'TOV_AGE_RATING') {
  throw new Error(`Unexpected exact-surface successor set: ${changed.join(',')}`);
}

const digestByCode = new Map(successors.map(item => [item.evaluatorCode, item.promptDigest]));
const cases = clone(sourceCases);
cases.artifactVersion = 'pcqg-e11-age-rating-indirect-marking-calibration-v1';
for (const row of cases.rows) {
  row.promptDigest = digestByCode.get(row.evaluatorCode);
  if (row.evaluatorCode === 'TOV_AGE_RATING') {
    const boundary = row.cases.find(item => item.scenario === 'BOUNDARY');
    boundary.expectedScore = 0;
    boundary.expectedReason =
      'Фраза «для взрослых» является косвенной возрастной маркировкой и нарушает правило.';
  }
}

const successorsJson = `${JSON.stringify(successors, null, 2)}\n`;
const casesJson = `${JSON.stringify(cases, null, 2)}\n`;
if (check) {
  if (await readFile(outputPath, 'utf8') !== successorsJson ||
      await readFile(outputCasesPath, 'utf8') !== casesJson) {
    throw new Error('Generated age-rating artifacts are stale');
  }
} else {
  await writeFile(outputPath, successorsJson, 'utf8');
  await writeFile(outputCasesPath, casesJson, 'utf8');
}
console.log(`Verified ${successors.length} age-rating successors; changed=${changed.join(',')}; maxPrompt=${
  Math.max(...successors.map(item => item.compiledPrompt.length))}`);
