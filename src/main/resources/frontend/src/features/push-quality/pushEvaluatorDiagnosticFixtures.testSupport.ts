import type { DiagnosticRun, DiagnosticResults } from './pushEvaluatorDiagnosticApi';
import type { PushProjectSemanticBudgetV1 } from './pushQualityAuditApiContract.generated';

export const diagnosticId = (n: number) => '11111111-1111-4111-8111-' + String(n).padStart(12, '0');
export const diagnosticContext = { projectId: diagnosticId(1), evaluatorCode: 'CHECK_A', evaluatorVersionId: diagnosticId(2) };
export const diagnosticSource = { datasetId: diagnosticId(3), datasetRevisionId: diagnosticId(4), itemIds: [diagnosticId(101)] };
export const diagnosticRow = (ordinal: number) => ({ itemId: diagnosticId(100 + ordinal), ordinal, itemRevision: 2 });
export function diagnosticRun(status: DiagnosticRun['status'] = 'PREPARING'): DiagnosticRun {
  const itemStatus = status === 'PREPARING' ? 'QUEUED' : status === 'RUNNING' || status === 'CANCEL_REQUESTED' ? 'RUNNING'
    : status === 'CANCELLED' ? 'CANCELLED' : status === 'FAILED' ? 'FAILED' : 'COMPLETED';
  const terminal = !['PREPARING', 'RUNNING', 'CANCEL_REQUESTED'].includes(status);
  return {
    schemaVersion: 'push-evaluator-test-run-v1', id: diagnosticId(5), ...diagnosticContext, evaluatorVersion: 2,
    definitionDigest: 'a'.repeat(64), dependencyFingerprint: 'b'.repeat(64), ...diagnosticSource,
    datasetPurpose: 'REGRESSION', executionScope: 'EVALUATOR_VERSION', executionKind: 'EVALUATOR_TEST', evidenceRole: 'DIAGNOSTIC',
    selectionMode: 'SELECTED', parentRunId: null, attempt: 1, status, revision: terminal ? 3 : status === 'PREPARING' ? 1 : 2,
    progress: { total: 1, queued: itemStatus === 'QUEUED' ? 1 : 0, running: itemStatus === 'RUNNING' ? 1 : 0,
      completed: itemStatus === 'COMPLETED' ? 1 : 0, failed: itemStatus === 'FAILED' ? 1 : 0, cancelled: itemStatus === 'CANCELLED' ? 1 : 0 },
    items: [{ executionItemId: diagnosticId(6), itemId: diagnosticId(101), rowEvaluationId: diagnosticId(7),
      executionOrdinal: 1, frozenOrdinal: 1, frozenItemRevision: 2, status: itemStatus, stateRevision: terminal ? 3 : 1,
      failureCode: itemStatus === 'FAILED' ? 'TEST_INPUT_UNAVAILABLE' : null,
      startedAt: itemStatus === 'QUEUED' ? null : '2026-09-07T08:00:00Z',
      completedAt: terminal ? '2026-09-07T08:00:02Z' : null }],
    createdAt: '2026-09-07T08:00:00Z', updatedAt: terminal ? '2026-09-07T08:00:02Z' : '2026-09-07T08:00:00Z',
    completedAt: terminal ? '2026-09-07T08:00:02Z' : null,
  };
}
export function diagnosticResults(run = diagnosticRun('COMPLETED')): DiagnosticResults {
  return { schemaVersion: 'push-evaluator-test-results-v1', run, items: run.items.map(item => ({
    executionItemId: item.executionItemId, itemId: item.itemId, sourceState: 'EXPIRED',
    availability: item.status === 'COMPLETED' ? 'SAVED' : 'NOT_PRODUCED',
    result: item.status === 'COMPLETED' ? diagnosticResultEnvelope(run) : null,
  })) };
}
export function diagnosticResultEnvelope(run: DiagnosticRun, applicable = true): NonNullable<DiagnosticResults['items'][number]['result']> {
  return { evaluatorCode: run.evaluatorCode, evaluatorVersionId: run.evaluatorVersionId, evaluatorVersion: run.evaluatorVersion,
    definitionDigest: run.definitionDigest, familyCode: 'CONTENT', taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
    resultSchemaVersion: 'push-evaluator-result-envelope-v2', outcomeCode: null,
    status: applicable ? 'COMPLETED' : 'SKIPPED', applicable, applicability: applicable ? 'APPLICABLE' : 'NOT_APPLICABLE',
    executionStatus: applicable ? 'COMPLETED' : 'NOT_CALLED', decisionAuthority: applicable ? 'ADVISORY' : 'NOT_APPLICABLE',
    safeSummaryCode: applicable ? 'EVALUATOR_SCORE_COMPLETED' : 'EVALUATOR_NOT_APPLICABLE',
    score: applicable ? 0 : null, rawScore: applicable ? 0 : null, scoreScaleVersion: applicable ? 'synthetic-score-scale-v1' : null,
    reason: applicable ? 'Основная мысль неясна без дополнительных пояснений.' : null,
    evidence: applicable ? [{ field: 'title', quote: 'То самое предложение' }] : [] };
}
export const diagnosticBudget = (): PushProjectSemanticBudgetV1 => ({
  schemaVersion: 'push-project-semantic-budget-v1', projectId: diagnosticContext.projectId,
  periodStart: '2026-09-01T00:00:00Z', periodEnd: '2026-10-01T00:00:00Z', observedAt: '2026-09-07T08:00:00Z',
  policy: { revision: 1, createdAt: '2026-09-01T00:00:00Z',
    limits: { monthlyCallLimit: 100, monthlyTokenLimit: 10000, diagnosticCallLimit: 20, diagnosticTokenLimit: 2000 } },
  total: { reservedCalls: 3, pendingTelemetryCalls: 1, actualInputTokens: 100, actualOutputTokens: 20, heldTokens: 80, chargedTokens: 200 },
  diagnostic: { reservedCalls: 1, pendingTelemetryCalls: 1, actualInputTokens: 0, actualOutputTokens: 0, heldTokens: 80, chargedTokens: 80 },
  spend: [
    { scope: 'TOTAL', currency: 'USD', physicalAttempts: 2, unpricedAttempts: 0, knownCostSubtotal: 0.02, confirmedCost: 0.02 },
    { scope: 'TOTAL', currency: null, physicalAttempts: 1, unpricedAttempts: 1, knownCostSubtotal: 0, confirmedCost: null },
    { scope: 'DIAGNOSTIC', currency: null, physicalAttempts: 1, unpricedAttempts: 1, knownCostSubtotal: 0, confirmedCost: null },
  ],
});
export const deferred = <T,>() => {
  let resolve!: (value: T) => void, reject!: (error: unknown) => void;
  const promise = new Promise<T>((yes, no) => { resolve = yes; reject = no; });
  return { promise, resolve, reject };
};
