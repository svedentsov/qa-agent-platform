import type { PushEvaluatorAttemptResultV1 as Result, PushEvaluatorAttemptResultValuesV1 as Values,
  PushEvaluatorAttemptResultEvidenceV1 as Evidence, PushEvaluatorExecutionAttemptSubjectV1 as Subject } from './pushQualityAuditApiContract.generated';

export type AttemptResultContext = { projectId: string; evaluatorCode: string; evaluatorVersionId: string; runId: string;
  attemptId: string; subject: Subject; stageResultId: string | null };
const invalid = (): never => { throw new Error('EXECUTION_ATTEMPT_RESULT_INVALID'); };
const object = (value: unknown): Record<string, unknown> => value && typeof value === 'object' && !Array.isArray(value)
  ? value as Record<string, unknown> : invalid();
const text = (value: unknown, max = 1000): string => typeof value === 'string' && value.trim().length > 0 && [...value].length <= max ? value : invalid();
const uuid = (value: unknown): string => /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i.test(text(value)) ? value as string : invalid();
const integer = (value: unknown, min: number, max: number): number => Number.isSafeInteger(value) && Number(value) >= min && Number(value) <= max ? Number(value) : invalid();
const choice = <T extends string>(value: unknown, values: readonly T[]): T => values.includes(value as T) ? value as T : invalid();
const optionalChoice = <T extends string>(value: unknown, values: readonly T[]): T | null => value === null ? null : choice(value, values);
const reasons = { COMPLIANT: 'RULE_COMPLIANT', MINOR_DEVIATION: 'MINOR_DEVIATION_OBSERVED', MAJOR_DEVIATION: 'MAJOR_DEVIATION_OBSERVED',
  VIOLATION: 'RULE_VIOLATION_OBSERVED', REVIEW: 'MANUAL_REVIEW_REQUIRED', ABSTAIN: null } as const;

/** Explicit allowlist. These are saved model values, not inferred applicability or final row verdict. */
export const parseAttemptResultValues = (raw: unknown): Values => {
  const value = object(raw);
  const schema = choice(value.outputSchemaVersion, ['configurable-evaluator-score-v2', 'configurable-evaluator-v1'] as const);
  const numeric = schema === 'configurable-evaluator-score-v2';
  if (!Array.isArray(value.evidence) || value.evidence.length > (numeric ? 4 : 1)) invalid();
  const evidence: Evidence[] = (value.evidence as unknown[]).map(rawEvidence => {
    const entry = object(rawEvidence);
    const field = choice(entry.field, ['title', 'description', 'insight_title', 'insight_description'] as const);
    const quote = text(entry.quote, numeric ? 1024 : 512);
    if (numeric) {
      if (entry.startCodePoint !== null || entry.endCodePoint !== null) invalid();
      return { field, quote, occurrence: integer(entry.occurrence, 1, 32), startCodePoint: null, endCodePoint: null };
    }
    if (entry.occurrence !== null) invalid();
    const startCodePoint = integer(entry.startCodePoint, 0, 32767);
    const endCodePoint = integer(entry.endCodePoint, 1, 32768);
    if (endCodePoint <= startCodePoint) invalid();
    return { field, quote, occurrence: null, startCodePoint, endCodePoint };
  });
  if (new Set(evidence.map(entry => JSON.stringify(entry))).size !== evidence.length) invalid();
  if (numeric) {
    if (typeof value.rawScore !== 'number' || !Number.isFinite(value.rawScore) || value.rawScore < 0 || value.rawScore > 1
      || value.outcome !== null || value.reasonCode !== null || value.rationaleCode !== null || value.abstainReason !== null) invalid();
    return { outputSchemaVersion: schema, rawScore: value.rawScore as number, reason: text(value.reason),
      outcome: null, reasonCode: null, rationaleCode: null, abstainReason: null, evidence };
  }
  if (value.rawScore !== null || value.reason !== null) invalid();
  const outcome = choice(value.outcome, ['COMPLIANT', 'MINOR_DEVIATION', 'MAJOR_DEVIATION', 'VIOLATION', 'REVIEW', 'ABSTAIN'] as const);
  if (value.reasonCode !== reasons[outcome]) invalid();
  const rationaleCode = optionalChoice(value.rationaleCode,
    ['DIRECT_RULE_EVIDENCE', 'CROSS_FIELD_RULE_EVIDENCE', 'REFERENCE_BOUND_RULE_EVIDENCE', 'CONTEXT_BOUND_RULE_EVIDENCE'] as const);
  const abstainReason = optionalChoice(value.abstainReason, ['INSUFFICIENT_CONTEXT', 'AMBIGUOUS_INPUT', 'OUT_OF_DOMAIN'] as const);
  const negative = ['MINOR_DEVIATION', 'MAJOR_DEVIATION', 'VIOLATION'].includes(outcome);
  if (outcome === 'ABSTAIN' ? !abstainReason || evidence.length > 0 || rationaleCode !== null
    : abstainReason !== null || (negative ? (evidence.length === 0) !== (rationaleCode === null) : evidence.length > 0 || rationaleCode !== null)) invalid();
  return { outputSchemaVersion: schema, rawScore: null, reason: null, outcome, reasonCode: reasons[outcome], rationaleCode, abstainReason, evidence };
};

export const parseEvaluatorAttemptResult = (raw: unknown, context: AttemptResultContext): Result => {
  const value = object(raw), rawSubject = object(value.subject);
  for (const key of ['rowEvaluationId', 'rowId', 'rowNumber', 'evaluatorCode', 'evaluatorVersionId', 'itemRef'] as const) {
    if (rawSubject[key] !== context.subject[key]) invalid();
  }
  const subject: Subject = { rowEvaluationId: uuid(rawSubject.rowEvaluationId), rowId: uuid(rawSubject.rowId),
    rowNumber: integer(rawSubject.rowNumber, 1, 2147483647), evaluatorCode: text(rawSubject.evaluatorCode, 160),
    evaluatorVersionId: uuid(rawSubject.evaluatorVersionId), itemRef: text(rawSubject.itemRef, 160),
    sourceState: choice(rawSubject.sourceState, ['AVAILABLE', 'EXPIRED', 'DELETED'] as const) };
  if (value.contractVersion !== 'push-evaluator-execution-history-v1') invalid();
  for (const key of ['projectId', 'evaluatorCode', 'evaluatorVersionId', 'runId', 'attemptId'] as const) {
    if (value[key] !== context[key]) invalid();
  }
  const stageResultId = value.stageResultId === null ? null : uuid(value.stageResultId);
  if (context.stageResultId && stageResultId !== context.stageResultId) invalid();
  const resultStatus = choice(value.resultStatus, ['AVAILABLE', 'UNAVAILABLE', 'PENDING', 'NOT_PRODUCED'] as const);
  const attemptStatus = text(value.attemptStatus, 80);
  const unavailableReason = optionalChoice(value.unavailableReason, ['RESULT_VALUES_NOT_PERSISTED', 'RESULT_PENDING', 'RESULT_NOT_PRODUCED'] as const);
  const values = value.values === null ? null : parseAttemptResultValues(value.values);
  const pending = ['QUEUED', 'RUNNING'].includes(attemptStatus);
  const valid = resultStatus === 'AVAILABLE' ? stageResultId !== null && values !== null && unavailableReason === null
    : resultStatus === 'UNAVAILABLE' ? stageResultId !== null && values === null && unavailableReason === 'RESULT_VALUES_NOT_PERSISTED'
      : resultStatus === 'PENDING' ? stageResultId === null && values === null && pending && unavailableReason === 'RESULT_PENDING'
        : stageResultId === null && values === null && !pending && unavailableReason === 'RESULT_NOT_PRODUCED';
  if (!valid) invalid();
  return { contractVersion: 'push-evaluator-execution-history-v1', projectId: context.projectId, evaluatorCode: context.evaluatorCode,
    evaluatorVersionId: context.evaluatorVersionId, runId: context.runId, attemptId: context.attemptId, subject,
    attemptStatus, stageResultId, resultStatus, unavailableReason, values };
};
