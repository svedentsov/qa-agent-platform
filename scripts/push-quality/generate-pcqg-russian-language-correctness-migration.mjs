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
  "src/main/resources/db/migration/V639__Add_russian_language_correctness_evaluator.sql",
);
const evaluatorCode = "TOV_RUSSIAN_LANGUAGE_CORRECTNESS";
const sourceTargetFingerprint =
  "f9e130efc574a1a3b8a7d0b19accfcdfcc742787106637efb543e7fecc30a559";

const sha256 = (value) => createHash("sha256").update(value).digest("hex");
const stable = (value) => {
  if (Array.isArray(value)) return `[${value.map(stable).join(",")}]`;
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
const row = manifest.rows.find((candidate) =>
  candidate.evaluatorCode === evaluatorCode);
if (!row) throw new Error(`${evaluatorCode} is missing from the target manifest`);
if (Object.keys(row.referenceEntryBindings ?? {}).length !== 0
    || (row.content.requiredReferenceTypes ?? []).length !== 0) {
  throw new Error(`${evaluatorCode} must not require project references`);
}
const compiledPrompt = renderNumeric(row);
if (compiledPrompt.length > 4_000
    || Buffer.byteLength(compiledPrompt, "utf8") > 16_384) {
  throw new Error(`${evaluatorCode} prompt exceeds the runtime contract`);
}

const versionId = uuid("pcqg-v639-russian-language-correctness-v1");
const payload = {
  evaluatorCode,
  familyCode: row.familyCode,
  label: row.label,
  description: row.description,
  versionId,
  content: row.content,
  compiledPrompt,
  contentDigest: sha256(stable(row.content)),
  promptDigest: artifactDigest(compiledPrompt),
  modelConfiguration: row.modelConfiguration,
  runtimeConfiguration: row.runtimeConfiguration,
  lintIssues: [],
  definitionIdempotencyKeyHash: sha256(
    `pcqg-v639:definition:idempotency:${evaluatorCode}`,
  ),
  definitionRequestFingerprint: sha256(
    `pcqg-v639:definition:request:${evaluatorCode}:${sourceTargetFingerprint}`,
  ),
  versionIdempotencyKeyHash: sha256(
    `pcqg-v639:version:idempotency:${versionId}`,
  ),
  versionRequestFingerprint: sha256(
    `pcqg-v639:version:request:${evaluatorCode}:${versionId}:${sourceTargetFingerprint}`,
  ),
};
const serializedPayload = JSON.stringify(payload, null, 2);

const migration = `-- Add a dedicated Russian-language correctness evaluator.
-- Existing template versions and historical audit snapshots remain immutable.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_russian_language_v639(payload JSONB NOT NULL) ON COMMIT DROP;
INSERT INTO push_russian_language_v639(payload) VALUES (
$pcqg_russian_language_v639$
${serializedPayload}
$pcqg_russian_language_v639$::jsonb
);

DO $guard_pcqg_russian_language_v639$
BEGIN
  IF EXISTS (
    SELECT 1
    FROM push_russian_language_v639 seed
    JOIN push_evaluator_template_definitions definition
      ON definition.evaluator_code=seed.payload->>'evaluatorCode'
  ) OR EXISTS (
    SELECT 1
    FROM push_russian_language_v639 seed
    JOIN push_evaluator_template_versions version
      ON version.id=(seed.payload->>'versionId')::uuid
  ) THEN
    RAISE EXCEPTION 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS already exists before V639'
      USING ERRCODE='23514';
  END IF;
END
$guard_pcqg_russian_language_v639$;

INSERT INTO push_evaluator_template_definitions (
    evaluator_code, family_code, label, description, lifecycle_state,
    definition_revision, current_version_id, production_version_id,
    idempotency_key_hash, request_fingerprint,
    created_by, created_at, updated_by, updated_at
)
SELECT seed.payload->>'evaluatorCode',
       seed.payload->>'familyCode',
       seed.payload->>'label',
       seed.payload->>'description',
       'ACTIVE', 1, NULL, NULL,
       seed.payload->>'definitionIdempotencyKeyHash',
       seed.payload->>'definitionRequestFingerprint',
       'pcqg-v639-russian-language-correctness', statement_timestamp(),
       'pcqg-v639-russian-language-correctness', statement_timestamp()
FROM push_russian_language_v639 seed;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT (seed.payload->>'versionId')::uuid,
       seed.payload->>'evaluatorCode',
       1, NULL,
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
       'pcqg-v639-russian-language-correctness', statement_timestamp()
FROM push_russian_language_v639 seed;

UPDATE push_evaluator_template_definitions definition
SET current_version_id=(seed.payload->>'versionId')::uuid,
    production_version_id=(seed.payload->>'versionId')::uuid,
    definition_revision=2,
    updated_by='pcqg-v639-russian-language-correctness',
    updated_at=statement_timestamp()
FROM push_russian_language_v639 seed
WHERE definition.evaluator_code=seed.payload->>'evaluatorCode'
  AND definition.current_version_id IS NULL
  AND definition.production_version_id IS NULL;

DO $verify_pcqg_russian_language_v639$
BEGIN
  IF NOT EXISTS (
    SELECT 1
    FROM push_russian_language_v639 seed
    JOIN push_evaluator_template_definitions definition
      ON definition.evaluator_code=seed.payload->>'evaluatorCode'
    JOIN push_evaluator_template_versions version
      ON version.id=(seed.payload->>'versionId')::uuid
     AND version.evaluator_code=definition.evaluator_code
    WHERE definition.lifecycle_state='ACTIVE'
      AND definition.family_code='STYLE'
      AND definition.label=seed.payload->>'label'
      AND definition.description=seed.payload->>'description'
      AND definition.current_version_id=version.id
      AND definition.production_version_id=version.id
      AND version.version_number=1
      AND version.base_version_id IS NULL
      AND version.content_digest=seed.payload->>'contentDigest'
      AND version.prompt_digest=seed.payload->>'promptDigest'
      AND version.content_json->'requiredReferenceTypes'='[]'::jsonb
      AND version.content_json->>'missingContextOutcome'='NO_CONTEXT_REQUIRED'
      AND version.content_json->'sourceTrace'->'sourceClauseIds' @> '["PUSH-008"]'::jsonb
      AND version.content_json->'examples'->2->>'expectedScore'='0.5'
      AND jsonb_array_length(version.content_json->'examples'->2->'expectedEvidence')=2
      AND version.runtime_configuration_json->>'mechanism'='LLM'
      AND NOT EXISTS (
        SELECT 1
        FROM jsonb_array_elements(version.runtime_configuration_json->'inputs') input
        WHERE input->>'source'='PROJECT_REFERENCE'
      )
      AND char_length(version.compiled_prompt)<=4000
      AND octet_length(version.compiled_prompt)<=16384
      AND version.compiled_prompt LIKE '%Итог=(O+G+L+S)/4%'
      AND version.compiled_prompt LIKE '%Восточная быстрая еда%'
      AND version.compiled_prompt LIKE '%Привезём новое в азиатской готовой кухне%'
      AND version.compiled_prompt LIKE '%итог=(1+0+0+1)/4=0,5%'
  ) THEN
    RAISE EXCEPTION 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS seed failed integrity checks'
      USING ERRCODE='23514';
  END IF;
END
$verify_pcqg_russian_language_v639$;
`;

if (process.argv.includes("--check")) {
  const current = await readFile(migrationPath, "utf8").catch(() => "");
  if (current !== migration) {
    throw new Error("V639 Russian-language correctness migration is stale");
  }
} else {
  await writeFile(migrationPath, migration, "utf8");
}

console.log(
  `Verified ${evaluatorCode} seed ${versionId}; promptChars=${compiledPrompt.length}; promptBytes=${Buffer.byteLength(compiledPrompt, "utf8")}; contentDigest=${payload.contentDigest}`,
);
