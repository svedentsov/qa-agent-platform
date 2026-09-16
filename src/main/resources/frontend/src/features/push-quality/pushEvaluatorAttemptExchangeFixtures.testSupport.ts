import type { AttemptExchangeContext } from './pushEvaluatorAttemptExchangeApi';
import type { PushEvaluatorAttemptExchangeV1 as Exchange } from './pushQualityAuditApiContract.generated';

export const exchangeId = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`;
export const exchangeContext = (source: Exchange['source'] = 'PROFILE'): AttemptExchangeContext => ({
  source, projectId: exchangeId(1), evaluatorCode: 'CHECK_A', evaluatorVersionId: exchangeId(2), runId: exchangeId(3),
  attemptId: exchangeId(4), taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE', subjectCount: 2,
  subject: { rowEvaluationId: exchangeId(6), rowId: exchangeId(7), rowNumber: 1, evaluatorCode: 'CHECK_A',
    evaluatorVersionId: exchangeId(2), itemRef: 'row:1.member', sourceState: 'AVAILABLE' },
});
/** Explicitly synthetic, not a provider E2E result. */
export const attemptExchange = (context = exchangeContext()): Exchange => ({
  contractVersion: 'push-evaluator-attempt-exchange-v1', source: context.source,
  selection: { projectId: context.projectId, evaluatorCode: context.evaluatorCode, evaluatorVersionId: context.evaluatorVersionId,
    runId: context.runId, attemptId: context.attemptId, memberId: context.subject.itemRef,
    rowEvaluationId: context.subject.rowEvaluationId, rowId: context.subject.rowId, rowNumber: context.subject.rowNumber },
  physicalExchangeId: context.attemptId, taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE', attemptStatus: 'COMPLETED',
  startedAt: '2026-09-06T12:00:00Z', completedAt: '2026-09-06T12:00:02Z', subjectCount: context.subjectCount,
  expiresAt: '2030-09-07T12:00:00Z', request: { state: 'SAVED', text: 'REQUEST_A', unavailableReason: null },
  response: { state: 'SAVED', text: 'RESPONSE_A', unavailableReason: null },
  metadata: { providerName: 'ollama-adapter', modelName: 'synthetic-model', promptVersion: 'synthetic-prompt-v1', transportSnapshot: null,
    inferenceManifest: { manifestVersion: 'push-semantic-resolved-inference-v1', runtimePolicyVersion: 'test-runtime-v1',
      taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE', provider: 'OLLAMA', modelName: 'synthetic-model', modelSource: 'PINNED_RUNTIME_POLICY',
      projectDefaultModelRevision: null, projectDefaultModelRevisionStatus: 'NOT_USED_BY_PINNED_RUNTIME', maxOutputTokens: 1024,
      options: { temperature: 0, seed: 42, numContextTokens: 8192, topP: 1, topK: 0, minP: 0, repeatPenalty: 1, reasoningLevel: 'LOW' },
      providerTimeoutPolicyMillis: 60000, structuredOutputMode: 'JSON_SCHEMA', toolsEnabled: false, streamEnabled: false, manifestDigest: 'a'.repeat(64) } },
  usage: { scope: 'PHYSICAL_EXCHANGE', tokenUsageConfirmed: true, inputTokens: 120, outputTokens: 0,
    inputProcessingNanos: 100_000_000, outputProcessingNanos: 200_000_000, providerTotalDurationNanos: 400_000_000, providerLoadDurationNanos: 0,
    cost: { status: 'UNAVAILABLE', currency: null, physicalCost: null, selectedEvaluatorCost: null,
      allocationMethod: null, allocationFraction: null, evaluatorCount: null } },
});
