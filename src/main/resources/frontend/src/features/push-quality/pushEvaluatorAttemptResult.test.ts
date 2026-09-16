import { describe, expect, it } from 'vitest';
import { parseAttemptResultValues, parseEvaluatorAttemptResult, type AttemptResultContext } from './pushEvaluatorAttemptResult';

const id = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`;
const subject = { rowEvaluationId: id(6), rowId: id(7), rowNumber: 2, evaluatorCode: 'CHECK_A', evaluatorVersionId: id(2),
  itemRef: 'row:2.member', sourceState: 'EXPIRED' as const };
const context: AttemptResultContext = { projectId: id(1), evaluatorCode: 'CHECK_A', evaluatorVersionId: id(2), runId: id(3),
  attemptId: id(4), stageResultId: id(5), subject };
const numeric = () => ({ outputSchemaVersion: 'configurable-evaluator-score-v2', rawScore: 0, reason: 'Saved reason',
  outcome: null, reasonCode: null, rationaleCode: null, abstainReason: null,
  evidence: [{ field: 'title', quote: 'Quoted result', occurrence: 2, startCodePoint: null, endCodePoint: null }] });
const response = () => ({ ...context, subject: { ...subject }, contractVersion: 'push-evaluator-execution-history-v1',
  resultStatus: 'AVAILABLE', attemptStatus: 'COMPLETED', unavailableReason: null, values: numeric() });

describe('immutable attempt result projection', () => {
  it('keeps zero and exact member identities, dropping every unknown nested field', () => {
    const raw = response();
    Object.assign(raw, { inputValues: 'must not display' });
    Object.assign(raw.subject, { contentHash: 'private' });
    Object.assign(raw.values, { providerPayload: 'private' });
    Object.assign(raw.values.evidence[0], { oracle: 'private' });
    const parsed = parseEvaluatorAttemptResult(raw, context);
    expect(parsed.values?.rawScore).toBe(0);
    expect(parsed.values?.evidence[0].occurrence).toBe(2);
    expect(JSON.stringify(parsed)).not.toMatch(/private|inputValues|contentHash|providerPayload|oracle/);
  });
  it('preserves categorical abstention without a synthetic score', () => {
    const value = { outputSchemaVersion: 'configurable-evaluator-v1', rawScore: null, reason: null,
      outcome: 'ABSTAIN', reasonCode: null, rationaleCode: null, abstainReason: 'AMBIGUOUS_INPUT', evidence: [] };
    expect(parseAttemptResultValues(value)).toEqual(value);
  });
  it('allows refreshed source state and a newly completed result, not a changed stage identity', () => {
    expect(parseEvaluatorAttemptResult({ ...response(), subject: { ...subject, sourceState: 'DELETED' } }, { ...context, stageResultId: null }).subject.sourceState)
      .toBe('DELETED');
    expect(() => parseEvaluatorAttemptResult({ ...response(), stageResultId: id(10) }, context)).toThrow();
  });
  it.each(['projectId', 'evaluatorCode', 'evaluatorVersionId', 'runId', 'attemptId'] as const)('rejects foreign top identity %s', key => {
    expect(() => parseEvaluatorAttemptResult({ ...response(), [key]: key === 'evaluatorCode' ? 'OTHER_CHECK' : id(88) }, context)).toThrow();
  });
  it.each(['rowEvaluationId', 'rowId', 'rowNumber', 'evaluatorCode', 'evaluatorVersionId', 'itemRef'] as const)('rejects foreign participant %s', key => {
    expect(() => parseEvaluatorAttemptResult({ ...response(), subject: { ...subject, [key]: key === 'rowNumber' ? 9 : 'foreign' } }, context)).toThrow();
  });
  it.each(['bad-score', 'missing-score', 'bad-evidence', 'duplicate-evidence', 'mixed-schema', 'wrong-outcome', 'false-available', 'pending-with-result'])('rejects inconsistent %s', scenario => {
    const raw: Record<string, any> = response();
    switch (scenario) {
      case 'bad-score': raw.values.rawScore = 10; break;
      case 'missing-score': raw.values.rawScore = null; break;
      case 'bad-evidence': raw.values.evidence[0].occurrence = 0; break;
      case 'duplicate-evidence': raw.values.evidence.push(raw.values.evidence[0]); break;
      case 'mixed-schema': raw.values.outcome = 'COMPLIANT'; break;
      case 'wrong-outcome': raw.values = { ...numeric(), outputSchemaVersion: 'configurable-evaluator-v1', outcome: 'UNKNOWN' }; break;
      case 'false-available': raw.values = null; break;
      case 'pending-with-result': raw.resultStatus = 'PENDING'; raw.unavailableReason = 'RESULT_PENDING'; break;
    }
    expect(() => parseEvaluatorAttemptResult(raw, context)).toThrow();
  });
  it.each([
    { resultStatus: 'UNAVAILABLE', attemptStatus: 'COMPLETED', stageResultId: id(5), unavailableReason: 'RESULT_VALUES_NOT_PERSISTED' },
    { resultStatus: 'PENDING', attemptStatus: 'RUNNING', stageResultId: null, unavailableReason: 'RESULT_PENDING' },
    { resultStatus: 'NOT_PRODUCED', attemptStatus: 'FAILED', stageResultId: null, unavailableReason: 'RESULT_NOT_PRODUCED' },
  ])('keeps absence state $resultStatus explicit', state => {
    const parsed = parseEvaluatorAttemptResult({ ...response(), ...state, values: null }, { ...context, stageResultId: state.stageResultId });
    expect(parsed.resultStatus).toBe(state.resultStatus); expect(parsed.values).toBeNull();
  });
});
