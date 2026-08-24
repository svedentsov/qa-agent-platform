#!/usr/bin/env node

const childProcess = require('node:child_process');
const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const zlib = require('node:zlib');

const DEFAULT_OWNER_CODES = [
  'TOV_RUSSIAN_AGREEMENT',
  'TOV_RUSSIAN_COLLOCATION',
  'TOV_RUSSIAN_GOVERNMENT',
  'TOV_RUSSIAN_ORTHOGRAPHY',
  'TOV_RUSSIAN_SYNTAX',
];

const args = process.argv.slice(2);
const option = (name, fallback) => {
  const index = args.indexOf(name);
  return index >= 0 && args[index + 1] ? args[index + 1] : fallback;
};

const inputScope = option('--input-scope', 'push');
if (!['push', 'insight'].includes(inputScope)) {
  throw new Error('--input-scope must be either push or insight');
}
const OWNER_CODES = option(
  '--owner-codes',
  DEFAULT_OWNER_CODES.join(','),
).split(',').map((value) => value.trim()).filter(Boolean);
if (OWNER_CODES.length === 0 || new Set(OWNER_CODES).size !== OWNER_CODES.length) {
  throw new Error('--owner-codes must contain distinct evaluator codes');
}
const inputFields = inputScope === 'insight'
  ? ['insight_title', 'insight_description']
  : ['title', 'description'];

const fixturePath = path.resolve(option(
  '--fixture',
  'artifacts/evidence/samokat-20260827/russian-language-owner-calibration-v2.json',
));
const outputDir = path.resolve(option(
  '--output',
  'artifacts/evidence/samokat-20260827/language-owner-calibration-v2',
));
const promptDirOption = option('--prompt-dir', null);
const promptDir = promptDirOption ? path.resolve(promptDirOption) : null;
const repetitions = Number.parseInt(option('--repetitions', '3'), 10);
if (!Number.isInteger(repetitions) || repetitions < 1 || repetitions > 10) {
  throw new Error('--repetitions must be an integer between 1 and 10');
}

const sha256 = (value) => crypto.createHash('sha256').update(value).digest('hex');
const promptDigest = (prompt) => {
  const length = Buffer.byteLength(prompt, 'utf8');
  const prefix = Buffer.alloc(4);
  prefix.writeInt32BE(length);
  return sha256(Buffer.concat([
    Buffer.from('PQEV1', 'utf8'),
    prefix,
    Buffer.from(prompt, 'utf8'),
  ]));
};
const fixtureRaw = fs.readFileSync(fixturePath);
const fixture = JSON.parse(fixtureRaw.toString('utf8'));
if (!Array.isArray(fixture.cases) || fixture.cases.length === 0) {
  throw new Error('fixture cases are required');
}

const sql = `
SELECT json_agg(json_build_object(
  'code', definition.evaluator_code,
  'versionId', version.id,
  'versionNumber', version.version_number,
  'prompt', version.compiled_prompt,
  'promptDigest', version.prompt_digest
) ORDER BY definition.evaluator_code)::text
FROM push_evaluator_template_definitions definition
JOIN push_evaluator_template_versions version
  ON version.id = definition.production_version_id
WHERE definition.lifecycle_state = 'ACTIVE'
  AND definition.evaluator_code IN (${OWNER_CODES.map((code) => `'${code}'`).join(',')});
`;

const psql = childProcess.spawnSync('docker', [
  'exec', 'rag-postgres', 'psql', '-U', 'user', '-d', 'ragdb',
  '-X', '-A', '-t', '-c', sql,
], {
  encoding: 'utf8',
  maxBuffer: 16 * 1024 * 1024,
});
if (psql.status !== 0) {
  throw new Error(`Unable to read production prompts: ${psql.stderr}`);
}
const productionOutput = psql.stdout.trim();
const productionPrompts = productionOutput
  ? (JSON.parse(productionOutput) ?? [])
  : [];
const prompts = OWNER_CODES.map((code) => {
  const production = productionPrompts.find((prompt) => prompt.code === code);
  const candidatePath = promptDir
    ? path.join(promptDir, `${code}.txt`)
    : null;
  if (candidatePath && fs.existsSync(candidatePath)) {
    const candidate = fs.readFileSync(candidatePath, 'utf8').trim();
    return {
      code,
      versionId: `candidate:${code}`,
      versionNumber: 'candidate',
      prompt: candidate,
      promptDigest: promptDigest(candidate),
      promptSource: path.relative(process.cwd(), candidatePath).replaceAll('\\', '/'),
    };
  }
  if (!production) {
    throw new Error(`No production or candidate prompt found for ${code}`);
  }
  return { ...production, promptSource: 'production' };
});
for (const prompt of prompts) {
  if (promptDigest(prompt.prompt) !== prompt.promptDigest) {
    throw new Error(`Prompt digest mismatch for ${prompt.code}`);
  }
}

const evidenceSchema = {
  type: 'object',
  additionalProperties: false,
  properties: {
    field: { type: 'string', enum: inputFields },
    quote: { type: 'string', minLength: 1, maxLength: 1024 },
    occurrence: { type: 'integer', minimum: 1, maximum: 32 },
  },
  required: ['field', 'quote', 'occurrence'],
};
const resultSchema = {
  type: 'object',
  additionalProperties: false,
  properties: {
    reason: {
      type: 'string',
      minLength: 16,
      maxLength: 1000,
      description: 'Полное содержательное предложение на русском языке; не код, не число и не английский текст.',
    },
    evidence: {
      type: 'array',
      items: evidenceSchema,
      minItems: 0,
      maxItems: 4,
      uniqueItems: true,
    },
    score: { type: 'number', minimum: 0, maximum: 1, multipleOf: 0.0001 },
  },
  required: ['reason', 'evidence', 'score'],
};
const providerSchema = {
  type: 'object',
  additionalProperties: false,
  properties: {
    results: {
      type: 'array',
      items: [resultSchema],
      additionalItems: false,
      minItems: 1,
      maxItems: 1,
    },
  },
  required: ['results'],
};

const callProvider = (prompt, testCase) => {
  const taskData = inputScope === 'insight'
    ? {
        insight_title: testCase.insightTitle,
        insight_description: testCase.insightDescription,
      }
    : {
        title: testCase.title,
        description: testCase.description,
      };
  const requestBody = {
    model: 'gpt-oss:20b',
    messages: [
      { role: 'system', content: prompt.prompt },
      {
        role: 'user',
        content: JSON.stringify(taskData),
      },
    ],
    stream: false,
    format: providerSchema,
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
    timeout: 120000,
    maxBuffer: 32 * 1024 * 1024,
  });
  const finishedAt = new Date().toISOString();
  return {
    startedAt,
    finishedAt,
    requestBody,
    status: call.status,
    signal: call.signal,
    error: call.error ? String(call.error.message || call.error) : null,
    stderr: call.stderr || '',
    rawProviderBody: call.stdout || '',
  };
};

const countOccurrences = (source, quote) => {
  let count = 0;
  let offset = 0;
  while (quote && (offset = source.indexOf(quote, offset)) >= 0) {
    count += 1;
    offset += quote.length;
  }
  return count;
};

const validate = (prompt, testCase, providerCall) => {
  const failures = [];
  if (providerCall.status !== 0) {
    failures.push(`TRANSPORT:${providerCall.error || providerCall.stderr || providerCall.signal || providerCall.status}`);
    return { failures, result: null, response: null };
  }
  let response;
  try {
    response = JSON.parse(providerCall.rawProviderBody);
  } catch (error) {
    failures.push(`PROVIDER_JSON:${error.message}`);
    return { failures, result: null, response: null };
  }
  let content;
  try {
    content = JSON.parse(response?.message?.content);
  } catch (error) {
    failures.push(`CONTENT_JSON:${error.message}`);
    return { failures, result: null, response };
  }
  if (!Array.isArray(content.results) || content.results.length !== 1) {
    failures.push('RESULT_COUNT');
    return { failures, result: null, response };
  }
  const result = content.results[0];
  if (JSON.stringify(Object.keys(result)) !== JSON.stringify(['reason', 'evidence', 'score'])) {
    failures.push(`FIELD_ORDER:${Object.keys(result).join(',')}`);
  }
  if (typeof result.reason !== 'string' || result.reason.length < 16) {
    failures.push('REASON_LENGTH');
  } else {
    const russianWords = result.reason.match(/[А-Яа-яЁё]{2,}/g) || [];
    if (russianWords.length < 3 || /[A-Za-z]{2,}/.test(result.reason)) {
      failures.push('REASON_NOT_RUSSIAN_SENTENCE');
    }
  }
  if (!Number.isFinite(result.score) || result.score < 0 || result.score > 1) {
    failures.push('SCORE_RANGE');
  }
  if (!Array.isArray(result.evidence)) {
    failures.push('EVIDENCE_NOT_ARRAY');
  } else {
    for (const evidence of result.evidence) {
      const sourceByField = inputScope === 'insight'
        ? {
            insight_title: testCase.insightTitle,
            insight_description: testCase.insightDescription,
          }
        : {
            title: testCase.title,
            description: testCase.description,
          };
      const source = sourceByField[evidence?.field] ?? null;
      if (!source || typeof evidence.quote !== 'string'
          || !Number.isInteger(evidence.occurrence)
          || countOccurrences(source, evidence.quote) < evidence.occurrence) {
        failures.push(`EVIDENCE_NOT_EXACT:${JSON.stringify(evidence)}`);
      }
    }
  }
  const ownsDefect = testCase.ownerCode === prompt.code;
  if (ownsDefect) {
    if (!(result.score > 0 && result.score <= 0.85)) {
      failures.push(`OWNER_SCORE:${result.score}`);
    }
    if (!Array.isArray(result.evidence) || result.evidence.length === 0) {
      failures.push('OWNER_EVIDENCE_EMPTY');
    }
  } else {
    if (result.score !== 1) {
      failures.push(`NON_OWNER_SCORE:${result.score}`);
    }
    if (!Array.isArray(result.evidence) || result.evidence.length !== 0) {
      failures.push('NON_OWNER_EVIDENCE');
    }
  }
  return { failures, result, response };
};

fs.mkdirSync(outputDir, { recursive: true });
const records = [];
for (let repetition = 1; repetition <= repetitions; repetition += 1) {
  for (const testCase of fixture.cases) {
    for (const prompt of prompts) {
      const providerCall = callProvider(prompt, testCase);
      const validation = validate(prompt, testCase, providerCall);
      const transportFailure = validation.failures.find((failure) =>
        failure.startsWith('TRANSPORT:'),
      );
      if (transportFailure) {
        throw new Error(
          `Calibration aborted at repetition=${repetition}, case=${testCase.id}, `
            + `evaluator=${prompt.code}: ${transportFailure}`,
        );
      }
      records.push({
        repetition,
        caseId: testCase.id,
        evaluatorCode: prompt.code,
        evaluatorVersionId: prompt.versionId,
        promptDigest: prompt.promptDigest,
        expectedOwner: testCase.ownerCode,
        failures: validation.failures,
        acceptedResult: validation.result,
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
        `${repetition}/${repetitions} ${testCase.id} ${prompt.code} `
          + `${validation.failures.length ? 'FAIL ' + validation.failures.join(';') : 'OK'}\n`,
      );
    }
  }
}

const failures = records.filter((record) => record.failures.length > 0);
const ownerScores = records
  .filter((record) => record.expectedOwner === record.evaluatorCode && record.acceptedResult)
  .map((record) => record.acceptedResult.score);
const summary = {
  evidenceVersion: 'russian-language-owner-calibration-evidence-v2',
  generatedAt: new Date().toISOString(),
  extractionAndExecution: 'node-json-docker-ollama-no-python',
  inputScope,
  fixture: {
    path: path.relative(process.cwd(), fixturePath).replaceAll('\\', '/'),
    sha256: sha256(fixtureRaw),
    version: fixture.fixtureVersion,
    cases: fixture.cases.length,
  },
  repetitions,
  prompts: prompts.map((prompt) => ({
    evaluatorCode: prompt.code,
    evaluatorVersionId: prompt.versionId,
    versionNumber: prompt.versionNumber,
    promptDigest: prompt.promptDigest,
    promptSource: prompt.promptSource,
    compiledPrompt: prompt.prompt,
  })),
  totals: {
    requests: records.length,
    accepted: records.length - failures.length,
    failed: failures.length,
    transportFailures: records.filter((record) => record.failures.some((value) => value.startsWith('TRANSPORT:'))).length,
    schemaOrContentFailures: records.filter((record) => record.failures.some((value) => /^(PROVIDER_JSON|CONTENT_JSON|RESULT_COUNT|FIELD_ORDER|REASON_|SCORE_|EVIDENCE_)/.test(value))).length,
    ownerIsolationFailures: records.filter((record) => record.failures.some((value) => /^(OWNER_|NON_OWNER_)/.test(value))).length,
  },
  intermediateOwnerScores: [...new Set(ownerScores)].sort((left, right) => left - right),
  failureIndex: failures.map((record) => ({
    repetition: record.repetition,
    caseId: record.caseId,
    evaluatorCode: record.evaluatorCode,
    failures: record.failures,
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
process.exitCode = failures.length === 0 ? 0 : 2;
