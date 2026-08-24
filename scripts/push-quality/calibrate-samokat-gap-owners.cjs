#!/usr/bin/env node

'use strict';

const childProcess = require('node:child_process');
const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const zlib = require('node:zlib');

const args = process.argv.slice(2);
const option = (name, fallback) => {
  const index = args.indexOf(name);
  return index >= 0 && args[index + 1] ? args[index + 1] : fallback;
};

const fixturePath = path.resolve(option(
  '--fixture',
  'artifacts/evidence/samokat-20260827/gap-owner-calibration-v1.json',
));
const outputDir = path.resolve(option(
  '--output',
  'artifacts/evidence/samokat-20260827/gap-owner-production-v700-r1',
));
const promptDirOption = option('--prompt-dir', null);
const promptDir = promptDirOption ? path.resolve(promptDirOption) : null;
const repetitions = Number.parseInt(option('--repetitions', '3'), 10);
if (!Number.isInteger(repetitions) || repetitions < 1 || repetitions > 10) {
  throw new Error('--repetitions must be an integer between 1 and 10');
}

const fixtureRaw = fs.readFileSync(fixturePath);
const fixture = JSON.parse(fixtureRaw.toString('utf8'));
if (!Array.isArray(fixture.cases) || fixture.cases.length === 0) {
  throw new Error('fixture cases are required');
}

const EVALUATOR_CODES = [
  'TOV_INSIGHT_UTILIZATION',
  'TOV_PRODUCT_SCENARIO_FIT',
];
const sha256 = (value) => crypto.createHash('sha256').update(value).digest('hex');
const promptDigest = (prompt) => {
  const body = Buffer.from(prompt, 'utf8');
  const length = Buffer.alloc(4);
  length.writeInt32BE(body.length);
  return sha256(Buffer.concat([Buffer.from('PQEV1'), length, body]));
};

const promptSql = `
SELECT json_agg(json_build_object(
  'code', definition.evaluator_code,
  'family', definition.family_code,
  'versionId', version.id,
  'versionNumber', version.version_number,
  'prompt', version.compiled_prompt,
  'promptDigest', version.prompt_digest
) ORDER BY definition.evaluator_code)::text
FROM push_evaluator_template_definitions definition
JOIN push_evaluator_template_versions version
  ON version.id = definition.production_version_id
WHERE definition.lifecycle_state = 'ACTIVE'
  AND definition.evaluator_code IN (${EVALUATOR_CODES.map((code) => `'${code}'`).join(',')});
`;
const psql = childProcess.spawnSync('docker', [
  'exec', 'rag-postgres', 'psql', '-U', 'user', '-d', 'ragdb',
  '-X', '-A', '-t', '-c', promptSql,
], {
  encoding: 'utf8',
  timeout: 30000,
  maxBuffer: 16 * 1024 * 1024,
});
if (psql.status !== 0) {
  throw new Error(`Unable to read production prompts: ${psql.stderr}`);
}
const productionPrompts = JSON.parse(psql.stdout.trim() || '[]');
const prompts = productionPrompts.map((production) => {
  const candidatePath = promptDir
    ? path.join(promptDir, `${production.code}.txt`)
    : null;
  if (!candidatePath || !fs.existsSync(candidatePath)) {
    return { ...production, promptSource: 'production' };
  }
  const candidate = fs.readFileSync(candidatePath, 'utf8').trim();
  return {
    ...production,
    versionId: `candidate:${production.code}`,
    versionNumber: 'candidate',
    prompt: candidate,
    promptDigest: promptDigest(candidate),
    promptSource: path.relative(process.cwd(), candidatePath).replaceAll('\\', '/'),
  };
});
if (prompts.length !== EVALUATOR_CODES.length) {
  throw new Error(`Expected ${EVALUATOR_CODES.length} production prompts, received ${prompts.length}`);
}
for (const prompt of prompts) {
  if (promptDigest(prompt.prompt) !== prompt.promptDigest) {
    throw new Error(`Prompt digest mismatch for ${prompt.code}`);
  }
}

const evidenceSchema = (code) => ({
  type: 'object',
  additionalProperties: false,
  properties: {
    field: {
      type: 'string',
      enum: code === 'TOV_INSIGHT_UTILIZATION'
        ? ['title', 'description', 'insight_title', 'insight_description']
        : ['title', 'description'],
    },
    quote: { type: 'string', minLength: 1, maxLength: 1024 },
    occurrence: { type: 'integer', minimum: 1, maximum: 32 },
  },
  required: ['field', 'quote', 'occurrence'],
});
const providerSchema = (code) => ({
  type: 'object',
  additionalProperties: false,
  properties: {
    results: {
      type: 'array',
      items: [{
        type: 'object',
        additionalProperties: false,
        properties: {
          reason: {
            type: 'string',
            minLength: 16,
            maxLength: 1000,
          },
          evidence: {
            type: 'array',
            items: evidenceSchema(code),
            minItems: 0,
            maxItems: 4,
            uniqueItems: true,
          },
          score: {
            type: 'number',
            minimum: 0,
            maximum: 1,
            multipleOf: 0.0001,
          },
        },
        required: ['reason', 'evidence', 'score'],
      }],
      additionalItems: false,
      minItems: 1,
      maxItems: 1,
    },
  },
  required: ['results'],
});

const promptFor = (code) => {
  const prompt = prompts.find((value) => value.code === code);
  if (!prompt) {
    throw new Error(`No production prompt for ${code}`);
  }
  return prompt;
};

const userData = (testCase) => {
  const data = {
    title: testCase.title,
    description: testCase.description,
  };
  if (testCase.evaluatorCode === 'TOV_INSIGHT_UTILIZATION') {
    data.insight_title = testCase.insightTitle;
    data.insight_description = testCase.insightDescription;
  } else {
    data.reference_product_catalog = [{
      contentState: 'AVAILABLE',
      entries: testCase.referenceEntries,
      source: 'PROJECT',
      truncated: false,
      type: 'PRODUCT_CATALOG',
      versionRef: fixture.referenceVersionRef,
    }];
  }
  return data;
};

const callProvider = (prompt, testCase) => {
  const requestBody = {
    model: fixture.model,
    messages: [
      { role: 'system', content: prompt.prompt },
      { role: 'user', content: JSON.stringify(userData(testCase)) },
    ],
    stream: false,
    format: providerSchema(testCase.evaluatorCode),
    options: {
      temperature: 0,
      seed: 424242,
      num_ctx: 24576,
      top_p: 1,
      top_k: 1,
      min_p: 0,
      repeat_penalty: 1,
      num_predict: 8192,
    },
    think: 'low',
  };
  const startedAt = new Date().toISOString();
  const call = childProcess.spawnSync('docker', [
    'exec', '-i', 'rag-app', 'curl', '-sS', '--fail-with-body',
    '-H', 'Content-Type: application/json', '--data-binary', '@-',
    'http://rag-ollama:11434/api/chat',
  ], {
    input: JSON.stringify(requestBody),
    encoding: 'utf8',
    timeout: 180000,
    maxBuffer: 32 * 1024 * 1024,
  });
  return {
    startedAt,
    finishedAt: new Date().toISOString(),
    requestBody,
    status: call.status,
    signal: call.signal,
    error: call.error ? String(call.error.message || call.error) : null,
    stderr: call.stderr || '',
    rawProviderBody: call.stdout || '',
  };
};

const occurrences = (source, quote) => {
  let count = 0;
  let cursor = 0;
  while (quote && (cursor = source.indexOf(quote, cursor)) >= 0) {
    count += 1;
    cursor += quote.length;
  }
  return count;
};
const isAnchor = (score) => [0, 0.25, 0.5, 0.75, 1]
  .some((anchor) => Math.abs(anchor - score) < 0.000001);

const validate = (testCase, providerCall) => {
  const failures = [];
  if (providerCall.status !== 0) {
    failures.push(`TRANSPORT:${providerCall.error || providerCall.stderr || providerCall.signal || providerCall.status}`);
    return { failures, response: null, result: null };
  }
  let response;
  try {
    response = JSON.parse(providerCall.rawProviderBody);
  } catch (error) {
    failures.push(`PROVIDER_JSON:${error.message}`);
    return { failures, response: null, result: null };
  }
  let content;
  try {
    content = JSON.parse(response?.message?.content);
  } catch (error) {
    failures.push(`CONTENT_JSON:${error.message}`);
    return { failures, response, result: null };
  }
  if (!Array.isArray(content.results) || content.results.length !== 1) {
    failures.push('RESULT_COUNT');
    return { failures, response, result: null };
  }
  const result = content.results[0];
  if (JSON.stringify(Object.keys(result)) !== JSON.stringify(['reason', 'evidence', 'score'])) {
    failures.push(`FIELD_ORDER:${Object.keys(result).join(',')}`);
  }
  const russianWords = typeof result.reason === 'string'
    ? (result.reason.match(/[А-Яа-яЁё]{2,}/g) || [])
    : [];
  if (russianWords.length < 4 || /[A-Za-z]{3,}/.test(result.reason || '')) {
    failures.push('REASON_NOT_RUSSIAN_SENTENCE');
  }
  if (!Number.isFinite(result.score)
      || result.score < testCase.expected.minScore
      || result.score > testCase.expected.maxScore) {
    failures.push(`SCORE_EXPECTED_RANGE:${result.score}`);
  }
  if (testCase.expected.requireNonAnchor && isAnchor(result.score)) {
    failures.push(`SCORE_ANCHOR_ONLY:${result.score}`);
  }
  const sources = {
    title: testCase.title,
    description: testCase.description,
    insight_title: testCase.insightTitle,
    insight_description: testCase.insightDescription,
  };
  if (!Array.isArray(result.evidence)) {
    failures.push('EVIDENCE_NOT_ARRAY');
  } else {
    const uniqueEvidence = new Set(result.evidence.map((value) => JSON.stringify(value)));
    if (uniqueEvidence.size !== result.evidence.length) {
      failures.push('EVIDENCE_DUPLICATED');
    }
    for (const evidence of result.evidence) {
      const source = sources[evidence?.field];
      if (!source
          || typeof evidence.quote !== 'string'
          || !Number.isInteger(evidence.occurrence)
          || occurrences(source, evidence.quote) < evidence.occurrence) {
        failures.push(`EVIDENCE_NOT_EXACT:${JSON.stringify(evidence)}`);
      }
    }
    if (result.score === 1 && result.evidence.length !== 0) {
      failures.push('PERFECT_SCORE_EVIDENCE_NOT_EMPTY');
    }
    if (result.score < 1 && result.evidence.length === 0) {
      failures.push('IMPERFECT_SCORE_EVIDENCE_EMPTY');
    }
    if (testCase.expected.requireInsightAndPushEvidence) {
      const fields = new Set(result.evidence.map((value) => value.field));
      const insightPresent = fields.has('insight_title') || fields.has('insight_description');
      const pushPresent = fields.has('title') || fields.has('description');
      if (!insightPresent || !pushPresent) {
        failures.push(`INSIGHT_PUSH_EVIDENCE_REQUIRED:${[...fields].join(',')}`);
      }
    }
  }
  return { failures, response, result };
};

fs.mkdirSync(outputDir, { recursive: true });
const records = [];
for (let repetition = 1; repetition <= repetitions; repetition += 1) {
  for (const testCase of fixture.cases) {
    const prompt = promptFor(testCase.evaluatorCode);
    const providerCall = callProvider(prompt, testCase);
    const validation = validate(testCase, providerCall);
    records.push({
      repetition,
      caseId: testCase.id,
      evaluatorCode: testCase.evaluatorCode,
      evaluatorVersionId: prompt.versionId,
      evaluatorVersionNumber: prompt.versionNumber,
      promptDigest: prompt.promptDigest,
      expected: testCase.expected,
      acceptedResult: validation.result,
      failures: validation.failures,
      providerMetrics: validation.response ? {
        totalDuration: validation.response.total_duration,
        loadDuration: validation.response.load_duration,
        promptEvalCount: validation.response.prompt_eval_count,
        promptEvalDuration: validation.response.prompt_eval_duration,
        evalCount: validation.response.eval_count,
        evalDuration: validation.response.eval_duration,
      } : null,
      providerCall,
    });
    process.stdout.write(
      `${repetition}/${repetitions} ${testCase.id} ${testCase.evaluatorCode} `
        + `${validation.failures.length ? `FAIL ${validation.failures.join(';')}` : 'OK'}\n`,
    );
  }
}

const scoreSpreadFailures = [];
for (const testCase of fixture.cases) {
  const scores = records
    .filter((record) => record.caseId === testCase.id && record.acceptedResult)
    .map((record) => record.acceptedResult.score);
  if (scores.length === repetitions
      && Math.max(...scores) - Math.min(...scores) > 0.05) {
    scoreSpreadFailures.push({
      caseId: testCase.id,
      scores,
      spread: Math.max(...scores) - Math.min(...scores),
    });
  }
}
const failures = records.filter((record) => record.failures.length > 0);
const acceptedScores = records
  .filter((record) => record.acceptedResult)
  .map((record) => record.acceptedResult.score);
const intermediateScores = [...new Set(acceptedScores.filter((score) => !isAnchor(score)))]
  .sort((left, right) => left - right);
const intermediateScoresByEvaluator = Object.fromEntries(EVALUATOR_CODES.map((code) => [
  code,
  [...new Set(records
    .filter((record) => record.evaluatorCode === code && record.acceptedResult)
    .map((record) => record.acceptedResult.score)
    .filter((score) => !isAnchor(score)))]
    .sort((left, right) => left - right),
]));
const evaluatorsWithoutIntermediateScores = EVALUATOR_CODES.filter(
  (code) => intermediateScoresByEvaluator[code].length === 0,
);
const summary = {
  evidenceVersion: 'samokat-gap-owner-production-calibration-v1',
  generatedAt: new Date().toISOString(),
  execution: 'node-json-docker-ollama-no-python',
  fixture: {
    path: path.relative(process.cwd(), fixturePath).replaceAll('\\', '/'),
    sha256: sha256(fixtureRaw),
    version: fixture.fixtureVersion,
    cases: fixture.cases.length,
  },
  model: fixture.model,
  repetitions,
  prompts: prompts.map((prompt) => ({
    evaluatorCode: prompt.code,
    evaluatorFamily: prompt.family,
    evaluatorVersionId: prompt.versionId,
    evaluatorVersionNumber: prompt.versionNumber,
    promptDigest: prompt.promptDigest,
    promptSource: prompt.promptSource,
    compiledPrompt: prompt.prompt,
  })),
  totals: {
    requests: records.length,
    accepted: records.length - failures.length,
    failed: failures.length,
    transportFailures: records.filter((record) => record.failures
      .some((failure) => failure.startsWith('TRANSPORT:'))).length,
    unstableCases: scoreSpreadFailures.length,
    evaluatorsWithoutIntermediateScores: evaluatorsWithoutIntermediateScores.length,
  },
  intermediateScores,
  intermediateScoresByEvaluator,
  evaluatorsWithoutIntermediateScores,
  scoreSpreadFailures,
  failureIndex: failures.map((record) => ({
    repetition: record.repetition,
    caseId: record.caseId,
    evaluatorCode: record.evaluatorCode,
    failures: record.failures,
    result: record.acceptedResult,
  })),
};
fs.writeFileSync(
  path.join(outputDir, 'summary.json'),
  `${JSON.stringify(summary, null, 2)}\n`,
  'utf8',
);
const jsonl = records.map((record) => JSON.stringify(record)).join('\n') + '\n';
fs.writeFileSync(
  path.join(outputDir, 'responses.jsonl.gz'),
  zlib.gzipSync(Buffer.from(jsonl, 'utf8'), { level: 9 }),
);
process.stdout.write(`${JSON.stringify(summary.totals)}\n`);
process.stdout.write(`intermediateScores=${intermediateScores.join(',')}\n`);
process.exitCode = failures.length === 0
  && scoreSpreadFailures.length === 0
  && evaluatorsWithoutIntermediateScores.length === 0
  ? 0
  : 2;
