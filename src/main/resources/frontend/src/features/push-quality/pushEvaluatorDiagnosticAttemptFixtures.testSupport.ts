import type { DiagnosticAttempts, DiagnosticRun } from './pushEvaluatorDiagnosticApi';
import type { AttemptResultContext } from './pushEvaluatorAttemptResult';
import type { PushEvaluatorAttemptResultV1 } from './pushQualityAuditApiContract.generated';
import { diagnosticId as id, diagnosticRun } from './pushEvaluatorDiagnosticFixtures.testSupport';

// Synthetic, offline persisted facts; source ordinal 17 is intentionally not execution ordinal 1.
export function diagnosticAttempts(run?: DiagnosticRun): DiagnosticAttempts {
  const saved = run ?? diagnosticRun('COMPLETED');
  if (!run) saved.items[0].frozenOrdinal = 17;
  return { schemaVersion: 'push-evaluator-test-attempts-v1', run: saved, attempts: [0, 1].map(index => ({
    attemptId: id(80 + index), status: 'COMPLETED', taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
    startedAt: saved.createdAt, completedAt: saved.completedAt,
    members: [{ evaluatorVersionId: saved.evaluatorVersionId }], rowResultLineageStatus: 'RESULTS_RECORDED',
    unavailableReason: null, stageResultId: id(90 + index), subjects: saved.items.map(item => ({
      rowId: item.executionItemId, rowEvaluationId: item.rowEvaluationId, rowNumber: item.executionOrdinal,
      evaluatorCode: saved.evaluatorCode, evaluatorVersionId: saved.evaluatorVersionId,
      itemRef: `row:${item.executionOrdinal}.member`, sourceState: 'EXPIRED',
    })),
  })) };
}
export function diagnosticAttemptContext(data = diagnosticAttempts(), index = 0, member = 0): AttemptResultContext {
  const attempt = data.attempts[index];
  return { projectId: data.run.projectId, evaluatorCode: data.run.evaluatorCode, evaluatorVersionId: data.run.evaluatorVersionId,
    runId: data.run.id, attemptId: attempt.attemptId, stageResultId: attempt.stageResultId, subject: attempt.subjects[member] };
}
export function diagnosticAttemptValues(context = diagnosticAttemptContext()): PushEvaluatorAttemptResultV1 {
  return { ...context, contractVersion: 'push-evaluator-execution-history-v1', attemptStatus: 'COMPLETED',
    resultStatus: 'AVAILABLE', unavailableReason: null,
    values: { outputSchemaVersion: 'configurable-evaluator-score-v2', rawScore: 0,
      reason: 'Синтетический ответ первой попытки, отдельно от итога строки.',
      outcome: null, reasonCode: null, rationaleCode: null, abstainReason: null,
      evidence: [{ field: 'title', quote: 'Синтетическая цитата сохранённой попытки', occurrence: 1, startCodePoint: null, endCodePoint: null }] } };
}
