import fs from 'node:fs';
import path from 'node:path';
import { parseV2EvaluatorResultsWithDiagnostics } from '../../../src/main/resources/frontend/src/features/push-quality/pushQualityRowV2Presentation';

const inputPath = process.argv[2];
if (!inputPath) throw new Error('Usage: diagnose_row_parser.ts <row-detail.json>');

const detail = JSON.parse(fs.readFileSync(path.resolve(inputPath), 'utf8')) as {
  displayMetrics?: { evaluatorResults?: unknown[] };
};
const raw = detail.displayMetrics?.evaluatorResults ?? [];
const parsed = parseV2EvaluatorResultsWithDiagnostics(detail.displayMetrics);
const accepted: string[] = [];
const rejected: string[] = [];
const failureCounts = new Map<string, number>();
const addFailure = (name: string) => failureCounts.set(name, (failureCounts.get(name) ?? 0) + 1);
const boundedFraction = (value: unknown) => value == null || (
  typeof value === 'number' && Number.isFinite(value) && value >= 0 && value <= 1
);
const boundedPercentage = (value: unknown) => value == null || (
  typeof value === 'number' && Number.isFinite(value) && value >= 0 && value <= 100
);
for (const value of raw) {
  const single = parseV2EvaluatorResultsWithDiagnostics({ evaluatorResults: [value] });
  const record = typeof value === 'object' && value !== null && !Array.isArray(value)
    ? value as Record<string, unknown>
    : null;
  const code = record
    && 'evaluatorCode' in value && typeof value.evaluatorCode === 'string'
    ? value.evaluatorCode
    : '<unknown>';
  (single.results.length === 1 ? accepted : rejected).push(code);
  if (single.results.length === 1 || !record) continue;
  if (!(typeof record.evaluatorCode === 'string' && /^[A-Z][A-Z0-9_]{0,119}$/.test(record.evaluatorCode))) addFailure('evaluatorCode');
  if (!(typeof record.evaluatorVersionId === 'string' && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(record.evaluatorVersionId))) addFailure('evaluatorVersionId');
  if (!(typeof record.evaluatorVersion === 'number' && Number.isInteger(record.evaluatorVersion) && record.evaluatorVersion >= 1)) addFailure('evaluatorVersion');
  if (!(typeof record.definitionDigest === 'string' && /^[0-9a-f]{64}$/.test(record.definitionDigest))) addFailure('definitionDigest');
  if (!(typeof record.familyCode === 'string' && /^[A-Z][A-Z0-9_]{0,79}$/.test(record.familyCode))) addFailure('familyCode');
  if (!(typeof record.taskType === 'string' && /^[A-Z][A-Z0-9_]{0,79}$/.test(record.taskType))) addFailure('taskType');
  if (!(typeof record.status === 'string' && ['COMPLETED', 'ABSTAINED', 'SKIPPED', 'FAILED', 'UNAVAILABLE'].includes(record.status))) addFailure('status');
  if (typeof record.applicable !== 'boolean') addFailure('applicable');
  if (!(record.resultSchemaVersion === 'push-evaluator-result-envelope-v1' || record.resultSchemaVersion === 'push-evaluator-result-envelope-v2')) addFailure('resultSchemaVersion');
  if (!(typeof record.safeSummaryCode === 'string' && /^[A-Z][A-Z0-9_]{0,79}$/.test(record.safeSummaryCode))) addFailure('safeSummaryCode');
  if (!(typeof record.decisionAuthority === 'string' && /^[A-Z][A-Z0-9_]{0,79}$/.test(record.decisionAuthority))) addFailure('decisionAuthority');
  if ((record.status === 'SKIPPED') !== !record.applicable) addFailure('statusApplicableInvariant');
  if (!(record.outcomeCode == null || ['VIOLATION', 'MAJOR_DEVIATION', 'MINOR_DEVIATION', 'REVIEW', 'ABSTAIN', 'COMPLIANT'].includes(String(record.outcomeCode)))) addFailure('outcomeCode');
  if (!boundedPercentage(record.score)) addFailure('score');
  if (!boundedPercentage(record.scoreContribution)) addFailure('scoreContribution');
  if (!boundedPercentage(record.penaltyContribution)) addFailure('penaltyContribution');
  if (!boundedFraction(record.rawScore)) addFailure('rawScore');
  if (!(record.reason == null || typeof record.reason === 'string'
    && record.reason.trim() && [...record.reason].length <= 1_000)) addFailure('reason');
  if (!(record.scoreScaleVersion == null || typeof record.scoreScaleVersion === 'string'
    && /^[a-z][a-z0-9-]{0,159}$/.test(record.scoreScaleVersion))) addFailure('scoreScaleVersion');
  if (!(record.applicability == null || record.applicability === 'APPLICABLE'
    || record.applicability === 'NOT_APPLICABLE')) addFailure('applicability');
  if (!(record.executionStatus == null || ['COMPLETED', 'NOT_CALLED', 'TIMED_OUT',
    'MODEL_ERROR', 'INVALID_RESPONSE', 'CANCELLED'].includes(String(record.executionStatus)))) {
    addFailure('executionStatus');
  }
  if (!(record.scoreGroupId == null || typeof record.scoreGroupId === 'string'
    && /^[A-Z][A-Z0-9_]{0,79}$/.test(record.scoreGroupId))) addFailure('scoreGroupId');
  if (!boundedFraction(record.configuredFormulaWeight)) addFailure('configuredFormulaWeight');
  if (!boundedFraction(record.effectiveFormulaWeight)) addFailure('effectiveFormulaWeight');
  if (!boundedFraction(record.weightedFormulaContribution)) addFailure('weightedFormulaContribution');
  if (!(record.evidence == null || Array.isArray(record.evidence)
    && record.evidence.length <= 4
    && record.evidence.every((item) => {
      if (typeof item !== 'object' || item === null || Array.isArray(item)) return false;
      const evidence = item as Record<string, unknown>;
      return (evidence.field === 'TITLE' || evidence.field === 'DESCRIPTION')
        && typeof evidence.quote === 'string' && Boolean(evidence.quote)
        && [...evidence.quote].length <= 1_024
        && typeof evidence.occurrence === 'number'
        && Number.isInteger(evidence.occurrence)
        && evidence.occurrence >= 1 && evidence.occurrence <= 32;
    }))) addFailure('evidence');
  if (record.resultSchemaVersion === 'push-evaluator-result-envelope-v2') {
    if (record.outcomeCode !== null) addFailure('numericOutcomeInvariant');
    if (record.status === 'COMPLETED' && (record.rawScore === null
      || record.reason === null || record.scoreScaleVersion === null
      || record.executionStatus !== 'COMPLETED')) addFailure('numericCompletedInvariant');
    if (record.status !== 'COMPLETED' && (record.rawScore !== null
      || record.reason !== null || Array.isArray(record.evidence) && record.evidence.length > 0
      || record.scoreScaleVersion !== null)) addFailure('numericNonCompletedInvariant');
  }
}

console.log(JSON.stringify({
  rawCount: raw.length,
  parsedCount: parsed.results.length,
  rejectedCount: parsed.rejectedCount,
  accepted,
  rejected,
  failureCounts: Object.fromEntries([...failureCounts.entries()].sort()),
}, null, 2));
