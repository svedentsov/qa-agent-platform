import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { DiagnosticApiError, DiagnosticResponseError, parseDiagnosticAttempts, readDiagnosticAttempts, readDiagnosticAttemptResult } from './pushEvaluatorDiagnosticApi';
import { diagnosticContext as context, diagnosticId as id, diagnosticRun } from './pushEvaluatorDiagnosticFixtures.testSupport';
import type { AttemptResultContext } from './pushEvaluatorAttemptResult';
import type { PushEvaluatorDiagnosticAttemptsV1 } from './pushQualityAuditApiContract.generated';

const fixture = (): PushEvaluatorDiagnosticAttemptsV1 => {
  const run = diagnosticRun('COMPLETED'); run.items[0].frozenOrdinal = 17;
  const item = run.items[0];
  return { schemaVersion: 'push-evaluator-test-attempts-v1', run, attempts: [{ attemptId: id(80), status: 'COMPLETED',
    taskType: 'CONFIGURABLE_EVALUATOR', startedAt: run.createdAt, completedAt: run.completedAt,
    members: [{ evaluatorVersionId: context.evaluatorVersionId }], rowResultLineageStatus: 'RESULTS_RECORDED', unavailableReason: null,
    stageResultId: id(81), subjects: [{ rowId: item.executionItemId, rowEvaluationId: item.rowEvaluationId,
      rowNumber: item.executionOrdinal, evaluatorCode: context.evaluatorCode, evaluatorVersionId: context.evaluatorVersionId,
      itemRef: 'row:1.member', sourceState: 'EXPIRED' }] }] };
};
const resultContext = (): AttemptResultContext => {
  const value = fixture(), attempt = value.attempts[0];
  return { ...context, runId: value.run.id, attemptId: attempt.attemptId, stageResultId: attempt.stageResultId, subject: attempt.subjects[0] };
};
const savedResult = () => ({ ...resultContext(), contractVersion: 'push-evaluator-execution-history-v1',
  attemptStatus: 'COMPLETED', resultStatus: 'AVAILABLE', unavailableReason: null,
  values: { outputSchemaVersion: 'configurable-evaluator-score-v2', rawScore: 0, reason: 'Синтетический ответ точной попытки',
    outcome: null, reasonCode: null, rationaleCode: null, abstainReason: null, evidence: [] } });
const fetchMock = vi.fn();
beforeEach(() => { fetchMock.mockReset(); vi.stubGlobal('fetch', fetchMock); });
afterEach(() => vi.unstubAllGlobals());
const respond = (raw: unknown, status = 200) => fetchMock.mockResolvedValue(new Response(JSON.stringify(raw), { status }));

describe('diagnostic exact attempt read', () => {
  it('uses only exact no-store diagnostic metadata route and strips private additions', async () => {
    const raw = fixture(); const signal = new AbortController().signal;
    Object.assign(raw, { oracle: 'PRIVATE_SENTINEL' }); Object.assign(raw.run, { material: 'PRIVATE_SENTINEL' });
    Object.assign(raw.attempts[0], { requestText: 'PRIVATE_SENTINEL' });
    Object.assign(raw.attempts[0].subjects[0], { contentHash: 'PRIVATE_SENTINEL' });
    respond(raw); const result = await readDiagnosticAttempts(context, raw.run.id, signal);
    expect(JSON.stringify(result)).not.toContain('PRIVATE_SENTINEL');
    expect(result.run.items[0].frozenOrdinal).toBe(17); expect(result.attempts[0].subjects[0].rowNumber).toBe(1);
    expect(fetchMock).toHaveBeenCalledOnce();
    expect(fetchMock).toHaveBeenCalledWith(expect.stringContaining(`/versions/${context.evaluatorVersionId}/test-runs/${raw.run.id}/attempts`),
      expect.objectContaining({ method: 'GET', cache: 'no-store', signal }));
  });

  it('keeps pre-dispatch empty and legacy unavailable manifests honest', () => {
    const raw = fixture(); raw.attempts = [];
    expect(parseDiagnosticAttempts(raw, context, raw.run.id).attempts).toEqual([]);
    const legacy = fixture(); Object.assign(legacy.attempts[0], { rowResultLineageStatus: 'UNAVAILABLE', subjects: [],
      stageResultId: null, unavailableReason: 'ROW_RESULT_MEMBERS_NOT_PERSISTED' });
    expect(parseDiagnosticAttempts(legacy, context, raw.run.id).attempts[0].subjects).toEqual([]);
  });

  it.each(['schema', 'project', 'run', 'version', 'row', 'evaluation', 'ordinal', 'code', 'member-version', 'duplicate', 'overflow'])(
    'rejects invalid diagnostic attempt projection: %s', invalid => {
      const raw = fixture(), subject = raw.attempts[0].subjects[0], runId = raw.run.id;
      if (invalid === 'schema') Object.assign(raw, { schemaVersion: 'wrong' });
      if (invalid === 'project') raw.run.projectId = id(99);
      if (invalid === 'run') raw.run.id = id(99);
      if (invalid === 'version') raw.run.evaluatorVersionId = id(99);
      if (invalid === 'row') subject.rowId = id(99);
      if (invalid === 'evaluation') subject.rowEvaluationId = id(99);
      if (invalid === 'ordinal') subject.rowNumber = 17;
      if (invalid === 'code') subject.evaluatorCode = 'FOREIGN_CODE';
      if (invalid === 'member-version') raw.attempts[0].members.push({ evaluatorVersionId: id(99) });
      if (invalid === 'duplicate') raw.attempts.push(raw.attempts[0]);
      if (invalid === 'overflow') raw.attempts = Array.from({ length: 61 }, (_, index) => ({ ...raw.attempts[0], attemptId: id(1000 + index) }));
      expect(() => parseDiagnosticAttempts(raw, context, runId)).toThrow(DiagnosticResponseError);
    });

  it('reads the selected participant on a version-owned route, preserving zero and abort', async () => {
    const raw = savedResult(); Object.assign(raw.values, { inputValues: 'PRIVATE_SENTINEL' }); respond(raw);
    const signal = new AbortController().signal; const exact = resultContext();
    const result = await readDiagnosticAttemptResult(exact, signal);
    expect(result.values?.rawScore).toBe(0); expect(JSON.stringify(result)).not.toContain('PRIVATE_SENTINEL');
    expect(fetchMock).toHaveBeenCalledOnce();
    expect(fetchMock).toHaveBeenCalledWith(expect.stringContaining(`/versions/${context.evaluatorVersionId}/test-runs/${exact.runId}/attempts/${exact.attemptId}/members/row%3A1.member/result`),
      expect.objectContaining({ method: 'GET', cache: 'no-store', signal }));
    expect(fetchMock.mock.calls[0][1]).not.toHaveProperty('body');
  });

  it.each(['projectId', 'evaluatorCode', 'evaluatorVersionId', 'runId', 'attemptId', 'stageResultId'] as const)(
    'rejects a mismatched saved result %s', async key => {
      const raw = savedResult(); Object.assign(raw, { [key]: key === 'evaluatorCode' ? 'FOREIGN' : id(99) }); respond(raw);
      await expect(readDiagnosticAttemptResult(resultContext())).rejects.toBeInstanceOf(DiagnosticResponseError);
    });

  it('rejects another evaluator member before sending a diagnostic request', async () => {
    const exact = resultContext(); exact.subject.evaluatorVersionId = id(99);
    await expect(readDiagnosticAttemptResult(exact)).rejects.toBeInstanceOf(DiagnosticResponseError);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('preserves categorical abstention without any numerical substitution', async () => {
    const raw = savedResult(); Object.assign(raw, { values: { outputSchemaVersion: 'configurable-evaluator-v1', rawScore: null,
      reason: null, outcome: 'ABSTAIN', reasonCode: null, rationaleCode: null, abstainReason: 'AMBIGUOUS_INPUT', evidence: [] } }); respond(raw);
    const result = await readDiagnosticAttemptResult(resultContext());
    expect(result.values?.outcome).toBe('ABSTAIN'); expect(result.values?.rawScore).toBeNull();
  });

  it.each([403, 404, 503])('does not fall back to profile/results/trace after HTTP %s', async status => {
    respond({ detail: 'PRIVATE_SENTINEL' }, status);
    await expect(readDiagnosticAttemptResult(resultContext())).rejects.toMatchObject({ status, code: null });
    expect(fetchMock).toHaveBeenCalledOnce();
    await expect(readDiagnosticAttempts(context, fixture().run.id)).rejects.toBeInstanceOf(DiagnosticApiError);
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });
});
