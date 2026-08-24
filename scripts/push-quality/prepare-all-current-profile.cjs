'use strict';

const childProcess = require('node:child_process');
const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');

const option = (name, fallback) => {
  const index = process.argv.indexOf(name);
  return index >= 0 ? process.argv[index + 1] : fallback;
};

const draftId = option('--draft-id', 'ae4df5a4-f39d-466d-a11f-30bce584f909');
const outputDir = path.resolve(option(
  '--output',
  'artifacts/evidence/samokat-20260827/profile-v17',
));

const query = `
SELECT jsonb_build_object(
  'draftId', draft.id,
  'revision', draft.revision,
  'form', draft.form_json,
  'activeEvaluators', (
    SELECT jsonb_agg(
      jsonb_build_object(
        'evaluatorCode', definition.evaluator_code,
        'evaluatorVersionId', definition.production_version_id
      ) ORDER BY definition.evaluator_code
    )
    FROM push_evaluator_template_definitions definition
    WHERE definition.lifecycle_state = 'ACTIVE'
  )
)
FROM push_evaluation_profile_drafts draft
WHERE draft.id = '${draftId}'::uuid
  AND draft.status = 'DRAFT';
`;

const result = childProcess.spawnSync('docker', [
  'exec', '-i', 'rag-postgres', 'psql', '-At', '-v', 'ON_ERROR_STOP=1',
  '-U', 'user', '-d', 'ragdb', '-c', query,
], {
  encoding: 'utf8',
  timeout: 30000,
  maxBuffer: 32 * 1024 * 1024,
});
if (result.status !== 0) {
  throw new Error(result.stderr || `psql exited with ${result.status}`);
}
const snapshot = JSON.parse(result.stdout.trim());
const originalForm = snapshot.form;
const activeEvaluators = snapshot.activeEvaluators;
if (!Array.isArray(activeEvaluators) || activeEvaluators.length !== 94) {
  throw new Error(`Expected 94 active evaluators, received ${activeEvaluators?.length}`);
}

const oldBindings = new Map(originalForm.evaluatorBindings.map((binding) => [
  binding.evaluatorCode,
  binding,
]));
const oldWeights = new Map(originalForm.scoreFormula.evaluatorWeights.map((weight) => [
  weight.evaluatorCode,
  weight,
]));
const activeCodes = new Set(activeEvaluators.map((binding) => binding.evaluatorCode));

const expectedAdded = new Set([
  'TOV_EMOJI_PLACEMENT',
  'TOV_RUSSIAN_ORTHOGRAPHY',
  'TOV_RUSSIAN_AGREEMENT',
  'TOV_RUSSIAN_GOVERNMENT',
  'TOV_RUSSIAN_SYNTAX',
  'TOV_RUSSIAN_COLLOCATION',
  'INSIGHT_RUSSIAN_ORTHOGRAPHY',
  'INSIGHT_RUSSIAN_AGREEMENT',
  'INSIGHT_RUSSIAN_GOVERNMENT',
  'INSIGHT_RUSSIAN_SYNTAX',
  'INSIGHT_RUSSIAN_COLLOCATION',
  'TOV_INSIGHT_UTILIZATION',
  'TOV_PRODUCT_SCENARIO_FIT',
]);
const expectedRemoved = new Set([
  'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS',
  'TOV_QUESTION_MARK',
  'TOV_RUSSIAN_LANGUAGE_CORRECTNESS',
]);
const added = activeEvaluators
  .map((binding) => binding.evaluatorCode)
  .filter((code) => !oldBindings.has(code));
const removed = [...oldBindings.keys()].filter((code) => !activeCodes.has(code));
if (JSON.stringify([...added].sort()) !== JSON.stringify([...expectedAdded].sort())) {
  throw new Error(`Unexpected active additions: ${added.join(', ')}`);
}
if (JSON.stringify([...removed].sort()) !== JSON.stringify([...expectedRemoved].sort())) {
  throw new Error(`Unexpected retired bindings: ${removed.join(', ')}`);
}

const languageOwners = new Set([
  'TOV_RUSSIAN_ORTHOGRAPHY',
  'TOV_RUSSIAN_AGREEMENT',
  'TOV_RUSSIAN_GOVERNMENT',
  'TOV_RUSSIAN_SYNTAX',
  'TOV_RUSSIAN_COLLOCATION',
  'INSIGHT_RUSSIAN_ORTHOGRAPHY',
  'INSIGHT_RUSSIAN_AGREEMENT',
  'INSIGHT_RUSSIAN_GOVERNMENT',
  'INSIGHT_RUSSIAN_SYNTAX',
  'INSIGHT_RUSSIAN_COLLOCATION',
]);
const advisoryOutsideFormula = new Set([
  'TOV_INSIGHT_UTILIZATION',
  'TOV_PRODUCT_SCENARIO_FIT',
]);
const productCatalogVersions = new Set(
  [...oldBindings.values()]
    .map((binding) => binding.referenceBindings?.PRODUCT_CATALOG)
    .filter(Boolean),
);
if (productCatalogVersions.size !== 1) {
  throw new Error(
    `Expected one exact PRODUCT_CATALOG version, received ${[...productCatalogVersions].join(', ')}`,
  );
}
const productCatalogVersion = [...productCatalogVersions][0];

const evaluatorBindings = activeEvaluators.map((active) => {
  const previous = oldBindings.get(active.evaluatorCode);
  const referenceBindings = previous?.referenceBindings
    || (active.evaluatorCode === 'TOV_PRODUCT_SCENARIO_FIT'
      ? { PRODUCT_CATALOG: productCatalogVersion }
      : {});
  return {
    evaluatorCode: active.evaluatorCode,
    evaluatorVersionId: active.evaluatorVersionId,
    referenceBindings,
    referenceEntryBindings: previous?.referenceEntryBindings || {},
  };
});

const evaluatorWeights = activeEvaluators
  .filter((active) => !advisoryOutsideFormula.has(active.evaluatorCode))
  .map((active) => {
  const code = active.evaluatorCode;
  if (languageOwners.has(code)) {
    return {
      evaluatorCode: code,
      evaluatorVersionId: active.evaluatorVersionId,
      groupId: 'RUSSIAN_LANGUAGE',
      weight: 10,
    };
  }
  const previousWeight = oldWeights.get(code)?.weight;
  const weight = code === 'TOV_EMOJI_PLACEMENT'
    ? 2
    : code === 'TOV_MESSAGE_SPECIFICITY'
      ? 2
      : code === 'INSIGHT_TITLE_DESCRIPTION_ALIGNMENT'
        ? 2
      : previousWeight;
  if (!Number.isInteger(weight)) {
    throw new Error(`No weight policy for ${code}`);
  }
  return {
    evaluatorCode: code,
    evaluatorVersionId: active.evaluatorVersionId,
    groupId: 'QUALITY',
    weight,
  };
});

const groupTotals = evaluatorWeights.reduce((totals, weight) => {
  totals[weight.groupId] = (totals[weight.groupId] || 0) + weight.weight;
  return totals;
}, {});
if (groupTotals.QUALITY !== 100 || groupTotals.RUSSIAN_LANGUAGE !== 100) {
  throw new Error(`Invalid evaluator weight totals: ${JSON.stringify(groupTotals)}`);
}
if (evaluatorBindings.length !== 94 || evaluatorWeights.length !== 92) {
  throw new Error(
    'Profile must bind all 94 active evaluators and keep the two advisory owners outside the score formula',
  );
}

const scoreFormula = {
  ...originalForm.scoreFormula,
  groups: [
    { groupId: 'QUALITY', label: 'Общее качество', weight: 99, order: 0 },
    { groupId: 'RUSSIAN_LANGUAGE', label: 'Русский язык', weight: 1, order: 1 },
  ],
  evaluatorWeights,
};
const form = {
  ...originalForm,
  description: 'Актуальный профиль всех push- и insight-проверок с раздельной оценкой русского языка и двумя advisory-проверками вне формулы.',
  evaluatorBindings,
  scoreFormula,
};
const request = { form };
const requestJson = `${JSON.stringify(request, null, 2)}\n`;

const changedVersions = evaluatorBindings
  .filter((binding) => oldBindings.get(binding.evaluatorCode)?.evaluatorVersionId
    !== binding.evaluatorVersionId)
  .map((binding) => ({
    evaluatorCode: binding.evaluatorCode,
    before: oldBindings.get(binding.evaluatorCode)?.evaluatorVersionId || null,
    after: binding.evaluatorVersionId,
  }));
const manifest = {
  evidenceVersion: 'push-all-current-profile-manifest-v3',
  generatedAt: new Date().toISOString(),
  extraction: 'node-json-docker-postgres-no-python',
  draftId: snapshot.draftId,
  baseRevision: snapshot.revision,
  activeEvaluatorCount: activeEvaluators.length,
  bindingCount: evaluatorBindings.length,
  formulaWeightCount: evaluatorWeights.length,
  added: [...added].sort(),
  removed: [...removed].sort(),
  changedVersions,
  groupWeights: { QUALITY: 99, RUSSIAN_LANGUAGE: 1 },
  evaluatorWeightTotals: groupTotals,
  languageOwners: [...languageOwners].sort(),
  advisoryOutsideFormula: [...advisoryOutsideFormula].sort(),
  productCatalogVersion,
  redistributedQualityWeight: {
    from: 'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS',
    to: 'INSIGHT_TITLE_DESCRIPTION_ALIGNMENT',
    delta: 1,
  },
  requestSha256: crypto.createHash('sha256').update(requestJson).digest('hex'),
};

fs.mkdirSync(outputDir, { recursive: true });
fs.writeFileSync(path.join(outputDir, 'update-request.json'), requestJson, 'utf8');
fs.writeFileSync(
  path.join(outputDir, 'manifest.json'),
  `${JSON.stringify(manifest, null, 2)}\n`,
  'utf8',
);
process.stdout.write(`${JSON.stringify(manifest, null, 2)}\n`);
