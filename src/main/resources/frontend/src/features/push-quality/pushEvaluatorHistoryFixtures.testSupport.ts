import type { DiagnosticRun } from './pushEvaluatorDiagnosticApi';
import { diagnosticId, diagnosticRun } from './pushEvaluatorDiagnosticFixtures.testSupport';
import type { EvaluatorHistoryEntry, EvaluatorHistoryPage } from './pushEvaluatorHistoryApi';

export function diagnosticHistoryEntry(run = diagnosticRun('FAILED')): EvaluatorHistoryEntry {
  return { entryType: 'EVALUATOR_TEST', occurredAt: run.createdAt, runId: run.id, evaluatorVersionId: run.evaluatorVersionId,
    evaluatorVersion: run.evaluatorVersion, status: run.status, profileExecution: null,
    diagnosticRun: { projectId: run.projectId, evaluatorCode: run.evaluatorCode, evaluatorVersionId: run.evaluatorVersionId,
      evaluatorVersion: run.evaluatorVersion, runId: run.id, datasetId: run.datasetId, datasetRevisionId: run.datasetRevisionId,
      datasetPurpose: run.datasetPurpose, status: run.status, sourceState: 'UNKNOWN', parentRunId: run.parentRunId, attempt: run.attempt,
      totalRows: run.progress.total, queuedRows: run.progress.queued, runningRows: run.progress.running, completedRows: run.progress.completed,
      failedRows: run.progress.failed, cancelledRows: run.progress.cancelled, createdAt: run.createdAt,
      startedAt: run.items.find(item => item.startedAt)?.startedAt ?? null, completedAt: run.completedAt } };
}
export function profileHistoryEntry(context: Pick<DiagnosticRun, 'projectId' | 'evaluatorCode' | 'evaluatorVersionId'> = diagnosticRun()): EvaluatorHistoryEntry {
  const runId = diagnosticId(50), occurredAt = '2026-09-06T10:00:00Z';
  return { entryType: 'PROFILE', runId, occurredAt, evaluatorVersionId: context.evaluatorVersionId, evaluatorVersion: 2, status: 'COMPLETED', diagnosticRun: null,
    profileExecution: { ...context, runId, evaluatorVersion: 2, profileId: diagnosticId(51), profileVersion: 1, profileName: 'Профиль для регрессии',
      familyCode: 'CONTENT', mechanisms: ['DETERMINISTIC'], runStatus: 'COMPLETED', sourceState: 'AVAILABLE', outcomeState: 'NO_VIOLATIONS',
      runVerdict: 'PASS', totalRows: 10, processedRows: 10, findingCount: 0, semanticAttemptCount: 0, inputTokens: 0, outputTokens: 0,
      latencyMillis: 0, sharedSemanticTrace: false, startedAt: occurredAt, completedAt: '2026-09-06T10:00:01Z',
      runHref: `/ai-agent-testing/push-quality/${runId}?projectId=${context.projectId}`, usageAttribution: null } };
}
export function evaluatorHistoryPage(items = [diagnosticHistoryEntry(), profileHistoryEntry()], nextCursor: string | null = null): EvaluatorHistoryPage {
  const context = items[0]?.profileExecution ?? items[0]?.diagnosticRun ?? diagnosticRun();
  return { schemaVersion: 'push-evaluator-history-v1', projectId: context.projectId, evaluatorCode: context.evaluatorCode, items, nextCursor, limit: 25 };
}
