import {createHash} from "node:crypto";
import {readFile, writeFile} from "node:fs/promises";
import path from "node:path";
import process from "node:process";

const root = process.cwd();
const manifestPath = path.join(
  root,
  "docs/plans/push-content-quality-gate/51i-editorial-evaluator-target-manifest.json",
);
const migrationPath = path.join(
  root,
  "src/main/resources/db/migration/V637__Calibrate_user_benefit_evaluator.sql",
);
const metaphorMigrationPath = path.join(
  root,
  "src/main/resources/db/migration/V638__Remove_metaphor_editorial_lexicon_input.sql",
);
const evaluatorCode = "TOV_USER_BENEFIT";
const metaphorEvaluatorCode = "TOV_METAPHOR_NATURALNESS";
// V637 is already an immutable Flyway artifact. Keep the manifest fingerprint
// from which it was generated even when later evaluator corrections advance
// the shared target manifest.
const userBenefitSourceTargetFingerprint =
  "15d0eae6201c33ecf09d3db3eab9b2045f7d2414c138edd92053de70b95a0667";
// V638 is immutable as well. Later catalog additions must not rewrite its
// request fingerprint or the migration checksum already applied by Flyway.
const metaphorSourceTargetFingerprint =
  "0d2e495b841fc9c928aed5c379d0798f5d5d7918e64c4d1d1a38bc845e3fd018";

const sha256 = (value) => createHash("sha256").update(value).digest("hex");
const stable = (value) => {
  if (Array.isArray(value)) {
    return `[${value.map(stable).join(",")}]`;
  }
  if (value && typeof value === "object") {
    return `{${Object.keys(value).sort().map((key) =>
      `${JSON.stringify(key)}:${stable(value[key])}`).join(",")}}`;
  }
  return JSON.stringify(value);
};
const artifactDigest = (prompt) => {
  const promptBytes = Buffer.from(prompt, "utf8");
  const artifact = Buffer.alloc(promptBytes.length + 9);
  artifact.write("PQEV1", 0, 5, "ascii");
  artifact.writeInt32BE(promptBytes.length, 5);
  promptBytes.copy(artifact, 9);
  return sha256(artifact);
};
const uuid = (seed) => {
  const value = createHash("md5").update(seed, "utf8").digest("hex");
  return `${value.slice(0, 8)}-${value.slice(8, 12)}-${value.slice(12, 16)}-${value.slice(16, 20)}-${value.slice(20)}`;
};
const escapeRendered = (value) => String(value)
  .replaceAll("\\", "\\\\")
  .replaceAll("\r", "\\r")
  .replaceAll("\n", "\\n")
  .replaceAll('"', '\\"');
const substitute = (template, values) => Object.entries(values)
  .reduce((rendered, [key, value]) =>
    rendered.replaceAll(`{{${key}}}`, value), template);
const renderList = (configuration, values) => values.length
  ? values.map((item) => substitute(configuration.listItemTemplate, {item})).join("\n")
  : configuration.emptyListText;
const renderExamples = (configuration, examples) => examples.map((example) => {
  const context = Object.entries(example.context ?? {})
    .sort(([left], [right]) => left.localeCompare(right))
    .map(([key, value]) => `\n${substitute(configuration.contextEntryTemplate, {
      key: escapeRendered(key),
      value: escapeRendered(value),
    })}`).join("");
  const evidence = example.expectedEvidence.map((item) =>
    `\n${substitute(configuration.evidenceTemplate, {
      field: item.field,
      exactExcerpt: escapeRendered(item.exactExcerpt),
    })}`).join("");
  return substitute(configuration.exampleTemplate, {
    kind: example.kind,
    title: escapeRendered(example.title),
    description: escapeRendered(example.description),
    context,
    expectedScore: String(example.expectedScore),
    expectedReason: escapeRendered(example.expectedReason),
    evidence,
  });
}).join("\n");
const renderNumeric = (row) => {
  const {content, runtimeConfiguration} = row;
  const rubric = content.numericRubric;
  const configuration = content.rendererConfiguration;
  const scale = runtimeConfiguration.output.scoreScale;
  return substitute(configuration.promptTemplate, {
    evaluatorCode: row.evaluatorCode,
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
    anchors: scale.anchors.map((anchor) => substitute(configuration.anchorTemplate, {
      value: String(anchor.value),
      label: escapeRendered(anchor.label),
      description: escapeRendered(anchor.description),
    })).join("\n"),
    examples: renderExamples(configuration, content.examples),
  }).trim();
};

const manifest = JSON.parse(await readFile(manifestPath, "utf8"));
const row = manifest.rows.find((candidate) => candidate.evaluatorCode === evaluatorCode);
if (!row) {
  throw new Error(`${evaluatorCode} is missing from the target manifest`);
}
const compiledPrompt = renderNumeric(row);
if (Buffer.byteLength(compiledPrompt, "utf8") > 16_384) {
  throw new Error(`${evaluatorCode} prompt exceeds the database contract`);
}
const versionId = uuid("pcqg-v637-calibrated-user-benefit-v1");
const payload = {
  evaluatorCode,
  versionId,
  content: row.content,
  compiledPrompt,
  contentDigest: sha256(stable(row.content)),
  promptDigest: artifactDigest(compiledPrompt),
  modelConfiguration: row.modelConfiguration,
  runtimeConfiguration: row.runtimeConfiguration,
  lintIssues: [],
  versionIdempotencyKeyHash: sha256(`pcqg-v637:idempotency:${versionId}`),
  versionRequestFingerprint: sha256(
    `pcqg-v637:request:${evaluatorCode}:${versionId}:${userBenefitSourceTargetFingerprint}`,
  ),
};
const serializedPayload = JSON.stringify(payload, null, 2);

const migration = `-- Forward-only calibration of TOV_USER_BENEFIT after inspecting real LLM exchanges.
-- Existing template versions and historical audit snapshots remain immutable.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_user_benefit_v637(payload JSONB NOT NULL) ON COMMIT DROP;
INSERT INTO push_user_benefit_v637(payload) VALUES (
$pcqg_user_benefit_v637$
${serializedPayload}
$pcqg_user_benefit_v637$::jsonb
);

DO $guard_pcqg_user_benefit_v637$
BEGIN
  IF NOT EXISTS (
    SELECT 1
    FROM push_user_benefit_v637 seed
    JOIN push_evaluator_template_definitions definition
      ON definition.evaluator_code=seed.payload->>'evaluatorCode'
    JOIN push_evaluator_template_versions selected
      ON selected.id=definition.current_version_id
     AND selected.evaluator_code=definition.evaluator_code
    WHERE definition.lifecycle_state='ACTIVE'
      AND definition.current_version_id IS NOT DISTINCT FROM definition.production_version_id
  ) THEN
    RAISE EXCEPTION 'TOV_USER_BENEFIT must have one active current=production base version'
      USING ERRCODE='23514';
  END IF;
END
$guard_pcqg_user_benefit_v637$;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT (seed.payload->>'versionId')::uuid,
       seed.payload->>'evaluatorCode',
       next_version.version_number,
       base.id,
       seed.payload->'content'->>'contentVersion',
       seed.payload->'content',
       seed.payload->>'compiledPrompt',
       seed.payload->>'contentDigest',
       seed.payload->>'promptDigest',
       seed.payload->'modelConfiguration',
       seed.payload->'runtimeConfiguration',
       seed.payload->'lintIssues',
       seed.payload->>'versionIdempotencyKeyHash',
       seed.payload->>'versionRequestFingerprint',
       'pcqg-v637-user-benefit-calibration',
       statement_timestamp()
FROM push_user_benefit_v637 seed
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code=seed.payload->>'evaluatorCode'
 AND definition.current_version_id IS NOT DISTINCT FROM definition.production_version_id
JOIN push_evaluator_template_versions base
  ON base.id=definition.current_version_id
 AND base.evaluator_code=definition.evaluator_code
CROSS JOIN LATERAL (
  SELECT COALESCE(MAX(version.version_number),0)+1 AS version_number
  FROM push_evaluator_template_versions version
  WHERE version.evaluator_code=definition.evaluator_code
) next_version
WHERE definition.current_version_id IS DISTINCT FROM (seed.payload->>'versionId')::uuid
  AND NOT EXISTS (
    SELECT 1
    FROM push_evaluator_template_versions existing
    WHERE existing.id=(seed.payload->>'versionId')::uuid
  );

UPDATE push_evaluator_template_definitions definition
SET current_version_id=(seed.payload->>'versionId')::uuid,
    production_version_id=(seed.payload->>'versionId')::uuid,
    definition_revision=definition.definition_revision+1,
    updated_by='pcqg-v637-user-benefit-calibration',
    updated_at=statement_timestamp()
FROM push_user_benefit_v637 seed
JOIN push_evaluator_template_versions successor
  ON successor.id=(seed.payload->>'versionId')::uuid
 AND successor.evaluator_code=seed.payload->>'evaluatorCode'
WHERE definition.evaluator_code=seed.payload->>'evaluatorCode'
  AND definition.current_version_id IS NOT DISTINCT FROM definition.production_version_id
  AND definition.current_version_id IS DISTINCT FROM successor.id
  AND definition.current_version_id IS NOT DISTINCT FROM successor.base_version_id;

DO $verify_pcqg_user_benefit_v637$
BEGIN
  IF EXISTS (
    SELECT 1
    FROM push_user_benefit_v637 seed
    LEFT JOIN push_evaluator_template_versions successor
      ON successor.id=(seed.payload->>'versionId')::uuid
     AND successor.evaluator_code=seed.payload->>'evaluatorCode'
    LEFT JOIN push_evaluator_template_versions base
      ON base.id=successor.base_version_id
     AND base.evaluator_code=successor.evaluator_code
    LEFT JOIN push_evaluator_template_definitions definition
      ON definition.evaluator_code=seed.payload->>'evaluatorCode'
    WHERE successor.id IS NULL
       OR base.id IS NULL
       OR definition.current_version_id IS DISTINCT FROM successor.id
       OR definition.production_version_id IS DISTINCT FROM successor.id
       OR successor.content_digest<>seed.payload->>'contentDigest'
       OR successor.prompt_digest<>seed.payload->>'promptDigest'
       OR successor.content_json->'examples'->2->>'expectedScore'<>'0.75'
       OR successor.compiled_prompt NOT LIKE '%Точные базовые коэффициенты, не минимальные пороги%'
       OR successor.compiled_prompt NOT LIKE '%максимум и итоговая оценка равны 0,67%'
       OR successor.compiled_prompt NOT LIKE '%напиток к готовой еде%итог 0,75%'
       OR successor.compiled_prompt LIKE '%Минимумы:%'
       OR successor.compiled_prompt LIKE '%Есть ассортимент%score%1%'
  ) THEN
    RAISE EXCEPTION 'TOV_USER_BENEFIT calibrated successor failed integrity checks'
      USING ERRCODE='23514';
  END IF;
END
$verify_pcqg_user_benefit_v637$;
`;

if (process.argv.includes("--check")) {
  const current = await readFile(migrationPath, "utf8").catch(() => "");
  if (current !== migration) {
    throw new Error("V637 user-benefit calibration migration is stale");
  }
} else {
  await writeFile(migrationPath, migration, "utf8");
}

console.log(
  `Verified ${evaluatorCode} successor ${versionId}; promptBytes=${Buffer.byteLength(compiledPrompt, "utf8")}; contentDigest=${payload.contentDigest}; promptDigest=${payload.promptDigest}`,
);

const metaphorRow = manifest.rows.find(
  (candidate) => candidate.evaluatorCode === metaphorEvaluatorCode,
);
if (!metaphorRow) {
  throw new Error(`${metaphorEvaluatorCode} is missing from the target manifest`);
}
if ((metaphorRow.content.requiredReferenceTypes ?? []).length !== 0
    || Object.keys(metaphorRow.referenceEntryBindings ?? {}).length !== 0) {
  throw new Error(`${metaphorEvaluatorCode} still declares project references`);
}
const metaphorCompiledPrompt = renderNumeric(metaphorRow);
if (Buffer.byteLength(metaphorCompiledPrompt, "utf8") > 16_384) {
  throw new Error(`${metaphorEvaluatorCode} prompt exceeds the database contract`);
}
const metaphorVersionId = uuid(
  "pcqg-v638-metaphor-reference-isolation-v1",
);
const metaphorPayload = {
  evaluatorCode: metaphorEvaluatorCode,
  versionId: metaphorVersionId,
  content: metaphorRow.content,
  compiledPrompt: metaphorCompiledPrompt,
  contentDigest: sha256(stable(metaphorRow.content)),
  promptDigest: artifactDigest(metaphorCompiledPrompt),
  modelConfiguration: metaphorRow.modelConfiguration,
  runtimeConfiguration: metaphorRow.runtimeConfiguration,
  lintIssues: [],
  versionIdempotencyKeyHash: sha256(
    `pcqg-v638:idempotency:${metaphorVersionId}`,
  ),
  versionRequestFingerprint: sha256(
    `pcqg-v638:request:${metaphorEvaluatorCode}:${metaphorVersionId}:${metaphorSourceTargetFingerprint}`,
  ),
};
const serializedMetaphorPayload = JSON.stringify(metaphorPayload, null, 2);

const metaphorMigration = `-- Remove the unrelated editorial lexicon from TOV_METAPHOR_NATURALNESS.
-- Existing template versions and historical audit snapshots remain immutable.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_metaphor_naturalness_v638(payload JSONB NOT NULL) ON COMMIT DROP;
INSERT INTO push_metaphor_naturalness_v638(payload) VALUES (
$pcqg_metaphor_naturalness_v638$
${serializedMetaphorPayload}
$pcqg_metaphor_naturalness_v638$::jsonb
);

DO $guard_pcqg_metaphor_naturalness_v638$
BEGIN
  IF NOT EXISTS (
    SELECT 1
    FROM push_metaphor_naturalness_v638 seed
    JOIN push_evaluator_template_definitions definition
      ON definition.evaluator_code=seed.payload->>'evaluatorCode'
    JOIN push_evaluator_template_versions selected
      ON selected.id=definition.current_version_id
     AND selected.evaluator_code=definition.evaluator_code
    WHERE definition.lifecycle_state='ACTIVE'
      AND definition.current_version_id IS NOT DISTINCT FROM definition.production_version_id
  ) THEN
    RAISE EXCEPTION 'TOV_METAPHOR_NATURALNESS must have one active current=production base version'
      USING ERRCODE='23514';
  END IF;
END
$guard_pcqg_metaphor_naturalness_v638$;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT (seed.payload->>'versionId')::uuid,
       seed.payload->>'evaluatorCode',
       next_version.version_number,
       base.id,
       seed.payload->'content'->>'contentVersion',
       seed.payload->'content',
       seed.payload->>'compiledPrompt',
       seed.payload->>'contentDigest',
       seed.payload->>'promptDigest',
       seed.payload->'modelConfiguration',
       seed.payload->'runtimeConfiguration',
       seed.payload->'lintIssues',
       seed.payload->>'versionIdempotencyKeyHash',
       seed.payload->>'versionRequestFingerprint',
       'pcqg-v638-metaphor-reference-isolation',
       statement_timestamp()
FROM push_metaphor_naturalness_v638 seed
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code=seed.payload->>'evaluatorCode'
 AND definition.current_version_id IS NOT DISTINCT FROM definition.production_version_id
JOIN push_evaluator_template_versions base
  ON base.id=definition.current_version_id
 AND base.evaluator_code=definition.evaluator_code
CROSS JOIN LATERAL (
  SELECT COALESCE(MAX(version.version_number),0)+1 AS version_number
  FROM push_evaluator_template_versions version
  WHERE version.evaluator_code=definition.evaluator_code
) next_version
WHERE definition.current_version_id IS DISTINCT FROM (seed.payload->>'versionId')::uuid
  AND NOT EXISTS (
    SELECT 1
    FROM push_evaluator_template_versions existing
    WHERE existing.id=(seed.payload->>'versionId')::uuid
  );

UPDATE push_evaluator_template_definitions definition
SET current_version_id=(seed.payload->>'versionId')::uuid,
    production_version_id=(seed.payload->>'versionId')::uuid,
    definition_revision=definition.definition_revision+1,
    updated_by='pcqg-v638-metaphor-reference-isolation',
    updated_at=statement_timestamp()
FROM push_metaphor_naturalness_v638 seed
JOIN push_evaluator_template_versions successor
  ON successor.id=(seed.payload->>'versionId')::uuid
 AND successor.evaluator_code=seed.payload->>'evaluatorCode'
WHERE definition.evaluator_code=seed.payload->>'evaluatorCode'
  AND definition.current_version_id IS NOT DISTINCT FROM definition.production_version_id
  AND definition.current_version_id IS DISTINCT FROM successor.id
  AND definition.current_version_id IS NOT DISTINCT FROM successor.base_version_id;

DO $verify_pcqg_metaphor_naturalness_v638$
BEGIN
  IF EXISTS (
    SELECT 1
    FROM push_metaphor_naturalness_v638 seed
    LEFT JOIN push_evaluator_template_versions successor
      ON successor.id=(seed.payload->>'versionId')::uuid
     AND successor.evaluator_code=seed.payload->>'evaluatorCode'
    LEFT JOIN push_evaluator_template_versions base
      ON base.id=successor.base_version_id
     AND base.evaluator_code=successor.evaluator_code
    LEFT JOIN push_evaluator_template_definitions definition
      ON definition.evaluator_code=seed.payload->>'evaluatorCode'
    WHERE successor.id IS NULL
       OR base.id IS NULL
       OR definition.current_version_id IS DISTINCT FROM successor.id
       OR definition.production_version_id IS DISTINCT FROM successor.id
       OR successor.content_digest<>seed.payload->>'contentDigest'
       OR successor.prompt_digest<>seed.payload->>'promptDigest'
       OR successor.content_json->'requiredReferenceTypes'<>'[]'::jsonb
       OR successor.content_json->>'missingContextOutcome'<>'NO_CONTEXT_REQUIRED'
       OR EXISTS (
            SELECT 1
            FROM jsonb_array_elements(successor.runtime_configuration_json->'inputs') input
            WHERE input->>'source'='PROJECT_REFERENCE'
       )
  ) THEN
    RAISE EXCEPTION 'TOV_METAPHOR_NATURALNESS reference-isolated successor failed integrity checks'
      USING ERRCODE='23514';
  END IF;
END
$verify_pcqg_metaphor_naturalness_v638$;
`;

if (process.argv.includes("--check")) {
  const current = await readFile(metaphorMigrationPath, "utf8").catch(() => "");
  if (current !== metaphorMigration) {
    throw new Error("V638 metaphor reference-isolation migration is stale");
  }
} else {
  await writeFile(metaphorMigrationPath, metaphorMigration, "utf8");
}

console.log(
  `Verified ${metaphorEvaluatorCode} successor ${metaphorVersionId}; references=0; promptBytes=${Buffer.byteLength(metaphorCompiledPrompt, "utf8")}; contentDigest=${metaphorPayload.contentDigest}`,
);
