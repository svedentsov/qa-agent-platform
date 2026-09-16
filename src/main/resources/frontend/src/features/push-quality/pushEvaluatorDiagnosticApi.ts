import { ApiError } from '../../api';
import {
  createPushQualityJsonRequest,
  isSuccessfulPushQualityStatus,
  pushQualityPlatformTransport,
} from './platform/pushQualityPlatformTransport';
import { mappingUuid } from './pushEvaluatorMappingApi';
import { parseEvaluatorAttemptLineage } from './pushEvaluatorAttemptLineage';
import { parseEvaluatorAttemptResult, type AttemptResultContext } from './pushEvaluatorAttemptResult';
import type {
  PushEvaluatorDiagnosticLaunchRequestV1, PushEvaluatorDiagnosticTestRunV1,
  PushEvaluatorDiagnosticItemStatusV1, PushProjectSemanticBudgetV1,
  PushProjectSemanticBudgetUpdateV1,
  PushEvaluatorDiagnosticResultsV1, PushEvaluatorExecutionResultEnvelopeV1, PushEvaluatorDiagnosticAttemptsV1,
} from './pushQualityAuditApiContract.generated';
import type { PushProjectDictionaryType } from './pushProfileApi';
import type { PushQualityTransport } from './platform/PushQualityHost';

export type DiagnosticContext = { projectId: string; evaluatorCode: string; evaluatorVersionId: string };
export type DiagnosticRun = PushEvaluatorDiagnosticTestRunV1;
export type DiagnosticResults = PushEvaluatorDiagnosticResultsV1;
export type DiagnosticAttempts = PushEvaluatorDiagnosticAttemptsV1;
export const diagnosticReferenceTypes: readonly PushProjectDictionaryType[] = [
  'COUNTRY_POLICY', 'HOLIDAY_POLICY', 'LEGAL_REFERENCE', 'EMOJI_COMPATIBILITY_POLICY', 'PRODUCT_CATALOG',
  'EDITORIAL_LEXICON', 'PAIN_WORD_LIST', 'BRAND_DICTIONARY', 'WORD_REPLACEMENTS', 'EXCEPTIONS', 'EMOJI_ALLOWLIST',
];
const states = ['PREPARING', 'RUNNING', 'COMPLETED', 'PARTIAL', 'FAILED', 'CANCEL_REQUESTED', 'CANCELLED'] as const;
const itemStates = ['QUEUED', 'RUNNING', 'COMPLETED', 'FAILED', 'CANCELLED'] as const;
const safeCodes = new Set([
  'TEST_LAUNCH_DISABLED', 'TEST_WORKER_DISABLED', 'TEST_SAVED_VERSION_INVALID', 'TEST_SAVED_MATERIAL_UNAVAILABLE',
  'TEST_DEPENDENCIES_CHANGED', 'TEST_SELECTED_INPUT_UNAVAILABLE', 'TEST_EVALUATOR_ARCHIVED',
  'TEST_NO_FAILED_ITEMS', 'TEST_PARENT_NOT_TERMINAL', 'TEST_IDEMPOTENCY_CONFLICT',
  'PROJECT_BUDGET_LIMITS_INVALID', 'PROJECT_BUDGET_UPDATE_INVALID', 'PROJECT_BUDGET_REVISION_CONFLICT',
]);
export class DiagnosticApiError extends ApiError {
  constructor(status: number, readonly code: string | null = null) { super(status, null, 'Не удалось выполнить запрос пробного запуска.'); }
}
export class DiagnosticResponseError extends Error {
  constructor() { super('Сервер вернул неполный или несовместимый снимок пробного запуска. Обновите данные.'); }
}
function check(value: unknown): asserts value { if (!value) throw new DiagnosticResponseError(); }
function record(value: unknown): Record<string, unknown> {
  check(value !== null && typeof value === 'object' && !Array.isArray(value)); return value as Record<string, unknown>;
}
function text(value: unknown): string { check(typeof value === 'string'); return value; }
function uuid(value: unknown): string { const id = text(value); check(mappingUuid(id)); return id; }
function integer(value: unknown, minimum = 0, maximum = Number.MAX_SAFE_INTEGER): number {
  check(typeof value === 'number' && Number.isSafeInteger(value) && value >= minimum && value <= maximum); return value;
}
function decimal(value: unknown): number { check(typeof value === 'number' && Number.isFinite(value) && value >= 0); return value; }
function date(value: unknown): string { const result = text(value); check(Number.isFinite(Date.parse(result))); return result; }
function oneOf<T extends string>(value: unknown, options: readonly T[]): T {
  check(typeof value === 'string' && options.includes(value as T)); return value as T;
}
function digest(value: unknown): string { const result = text(value); check(/^[0-9a-f]{64}$/.test(result)); return result; }
const projectPath = (projectId: string) => '/api/v1/projects/' + encodeURIComponent(uuid(projectId));
const runPath = (context: DiagnosticContext) => {
  check(/^[A-Z][A-Z0-9_]{0,119}$/.test(context.evaluatorCode));
  return projectPath(context.projectId) + '/push-evaluators/' + encodeURIComponent(context.evaluatorCode)
    + '/versions/' + encodeURIComponent(uuid(context.evaluatorVersionId)) + '/test-runs';
};
export type DiagnosticReferenceVersion = { id: string; type: PushProjectDictionaryType; displayName: string; version: number; entryCount: number };

export type DiagnosticVersion = { version: number; current: boolean; mechanism: 'LLM' | 'DETERMINISTIC'; requiredReferences: PushProjectDictionaryType[]; invalid: boolean };

export const createPushEvaluatorDiagnosticApi = (transport: PushQualityTransport) => {
  const jsonRequest = createPushQualityJsonRequest(transport);
  const request = async (path: string, method: 'GET' | 'POST' | 'PUT', signal?: AbortSignal, body?: unknown, key?: string): Promise<unknown> => {
    if (key !== undefined) check(key.length > 0 && key.length <= 255 && !/[\u0000-\u001f\u007f]/.test(key));
    const response = await jsonRequest<unknown>(path, {
      method, signal, cache: 'no-store', credentials: 'same-origin',
      headers: {
        Accept: 'application/json',
        ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}), ...(key ? { 'Idempotency-Key': key } : {})
      },
      ...(body !== undefined ? { body: JSON.stringify(body) } : {}),
    });
    if (!isSuccessfulPushQualityStatus(response.status)) {
      let code: string | null = null;
      try {
        const value = record(response.data).code;
        if (typeof value === 'string' && safeCodes.has(value)) code = value;
      } catch { /* An intermediary body is not diagnostic copy or a log payload. */ }
      throw new DiagnosticApiError(response.status, code);
    }
    return response.data;
  };

  const diagnosticTerminal = (status: DiagnosticRun['status']) => !['PREPARING', 'RUNNING', 'CANCEL_REQUESTED'].includes(status);

  /** Explicit projection keeps accidental payload/oracle additions out of caches and the DOM. */
  function parseDiagnosticRun(raw: unknown, context: DiagnosticContext, runId?: string): DiagnosticRun {
    const value = record(raw), progress = record(value.progress);
    check(value.schemaVersion === 'push-evaluator-test-run-v1' && value.projectId === context.projectId
      && value.evaluatorCode === context.evaluatorCode && value.evaluatorVersionId === context.evaluatorVersionId
      && (!runId || value.id === runId) && value.executionScope === 'EVALUATOR_VERSION'
      && value.executionKind === 'EVALUATOR_TEST' && value.evidenceRole === 'DIAGNOSTIC');
    check(Array.isArray(value.items));
    const items = value.items.map(rawItem => {
      const item = record(rawItem);
      const status = oneOf(item.status, itemStates);
      check(item.failureCode === null || (typeof item.failureCode === 'string' && /^[A-Z][A-Z0-9_]{0,119}$/.test(item.failureCode)));
      check((status === 'FAILED') === (item.failureCode !== null));
      return {
        executionItemId: uuid(item.executionItemId), itemId: uuid(item.itemId), rowEvaluationId: uuid(item.rowEvaluationId),
        executionOrdinal: integer(item.executionOrdinal, 1, 20), frozenOrdinal: integer(item.frozenOrdinal, 1),
        frozenItemRevision: integer(item.frozenItemRevision, 1), status, stateRevision: integer(item.stateRevision, 1),
        failureCode: item.failureCode as string | null, startedAt: item.startedAt === null ? null : date(item.startedAt),
        completedAt: item.completedAt === null ? null : date(item.completedAt),
      };
    }).sort((a, b) => a.executionOrdinal - b.executionOrdinal);
    const counters = {
      total: integer(progress.total, 1, 20), queued: integer(progress.queued), running: integer(progress.running),
      completed: integer(progress.completed), failed: integer(progress.failed), cancelled: integer(progress.cancelled)
    };
    check(items.length === counters.total && items.every((item, index) => item.executionOrdinal === index + 1)
      && new Set(items.map(item => item.itemId)).size === items.length
      && new Set(items.map(item => item.executionItemId)).size === items.length
      && new Set(items.map(item => item.rowEvaluationId)).size === items.length
      && new Set(items.map(item => item.frozenOrdinal)).size === items.length);
    for (const state of itemStates) check(items.filter(item => item.status === state).length === counters[state.toLowerCase() as Lowercase<PushEvaluatorDiagnosticItemStatusV1>]);
    const selectionMode = oneOf(value.selectionMode, ['SELECTED', 'FAILED_ONLY'] as const);
    const attempt = integer(value.attempt, 1), parentRunId = value.parentRunId === null ? null : uuid(value.parentRunId);
    check(selectionMode === 'SELECTED' ? attempt === 1 && parentRunId === null : attempt > 1 && parentRunId !== null);
    const status = oneOf(value.status, states), completedAt = value.completedAt === null ? null : date(value.completedAt);
    check(diagnosticTerminal(status) === (completedAt !== null));
    if (diagnosticTerminal(status)) check(counters.queued === 0 && counters.running === 0);
    if (status === 'COMPLETED') check(counters.completed === counters.total);
    if (status === 'FAILED') check(counters.failed > 0 && counters.completed === 0);
    if (status === 'PARTIAL') check(counters.failed > 0 && counters.completed > 0);
    return {
      schemaVersion: 'push-evaluator-test-run-v1', id: uuid(value.id), ...context,
      evaluatorVersion: integer(value.evaluatorVersion, 1), definitionDigest: digest(value.definitionDigest),
      dependencyFingerprint: digest(value.dependencyFingerprint), datasetId: uuid(value.datasetId),
      datasetRevisionId: uuid(value.datasetRevisionId), datasetPurpose: oneOf(value.datasetPurpose, ['REGRESSION', 'CALIBRATION'] as const),
      executionScope: 'EVALUATOR_VERSION', executionKind: 'EVALUATOR_TEST', evidenceRole: 'DIAGNOSTIC', selectionMode,
      parentRunId, attempt, status, revision: integer(value.revision, 1), progress: counters, items,
      createdAt: date(value.createdAt), updatedAt: date(value.updatedAt), completedAt
    };
  }

  /** A slow poll must not overwrite a newer command acknowledgement or completed items. */
  function latestDiagnosticRun(current: DiagnosticRun | undefined, next: DiagnosticRun): DiagnosticRun {
    if (!current) return next;
    const immutable = (run: DiagnosticRun) => JSON.stringify([
      run.id, run.projectId, run.evaluatorCode, run.evaluatorVersionId, run.evaluatorVersion, run.definitionDigest,
      run.dependencyFingerprint, run.datasetId, run.datasetRevisionId, run.datasetPurpose, run.selectionMode,
      run.parentRunId, run.attempt, run.createdAt,
      run.items.map(item => [item.itemId, item.executionItemId, item.rowEvaluationId, item.executionOrdinal, item.frozenOrdinal, item.frozenItemRevision]),
    ]);
    check(immutable(current) === immutable(next));
    return next.revision < current.revision || (diagnosticTerminal(current.status) && !diagnosticTerminal(next.status))
      || next.items.some((item, index) => item.stateRevision < current.items[index].stateRevision) ? current : next;
  }

  function diagnosticSelection(body: PushEvaluatorDiagnosticLaunchRequestV1): PushEvaluatorDiagnosticLaunchRequestV1 {
    check(body.itemIds.length >= 1 && body.itemIds.length <= 20 && new Set(body.itemIds).size === body.itemIds.length);
    const referenceVersions: NonNullable<PushEvaluatorDiagnosticLaunchRequestV1['referenceVersions']> = {};
    const referenceEntries: NonNullable<PushEvaluatorDiagnosticLaunchRequestV1['referenceEntries']> = {};
    for (const [type, id] of Object.entries(body.referenceVersions ?? {})) {
      check(diagnosticReferenceTypes.includes(type as PushProjectDictionaryType));
      referenceVersions[type as PushProjectDictionaryType] = uuid(id);
    }
    for (const [type, ids] of Object.entries(body.referenceEntries ?? {})) {
      check(type in referenceVersions && Array.isArray(ids) && ids.length <= 16 && new Set(ids).size === ids.length);
      referenceEntries[type as PushProjectDictionaryType] = ids.map(uuid);
    }
    return { datasetId: uuid(body.datasetId), datasetRevisionId: uuid(body.datasetRevisionId), itemIds: body.itemIds.map(uuid), referenceVersions, referenceEntries };
  }
  /** Closed normalized result projection. Unknown source/provider/oracle fields are discarded before caching. */
  function resultEnvelope(value: unknown, context: DiagnosticContext): PushEvaluatorExecutionResultEnvelopeV1 {
    const source = record(value);
    check(source.evaluatorCode === context.evaluatorCode && source.evaluatorVersionId === context.evaluatorVersionId);
    const result: Record<string, unknown> = {};
    const strings = ['evaluatorCode', 'evaluatorName', 'evaluatorDescription', 'evaluatorVersionId', 'definitionDigest',
      'familyCode', 'taskType', 'status', 'resultSchemaVersion', 'outcomeCode', 'safeSummaryCode', 'decisionAuthority',
      'reason', 'scoreScaleVersion', 'applicability', 'executionStatus', 'scoreGroupId'];
    for (const field of strings) if (source[field] !== undefined) {
      const current = source[field];
      check(current === null || typeof current === 'string' && Array.from(current).length <= (field === 'evaluatorDescription' ? 2000 : 1000));
      result[field] = current;
    }
    for (const field of ['evaluatorVersion', 'score', 'scoreContribution', 'penaltyContribution', 'rawScore',
      'configuredFormulaWeight', 'effectiveFormulaWeight', 'weightedFormulaContribution']) if (source[field] !== undefined) {
        check(source[field] === null || typeof source[field] === 'number' && Number.isFinite(source[field]));
        result[field] = source[field];
      }
    if (source.applicable !== undefined) {
      check(source.applicable === null || typeof source.applicable === 'boolean'); result.applicable = source.applicable;
    }
    if (source.evidence !== undefined) {
      check(source.evidence === null || Array.isArray(source.evidence) && source.evidence.length <= 4);
      result.evidence = source.evidence === null ? null : (source.evidence as unknown[]).map(value => {
        const entry = record(value); const safe: Record<string, unknown> = {};
        for (const field of ['field', 'quote']) if (entry[field] !== undefined) {
          const current = entry[field];
          check(current === null || typeof current === 'string' && Array.from(current).length <= (field === 'field' ? 32 : 1024));
          safe[field] = current;
        }
        if (entry.occurrence !== undefined) safe.occurrence = entry.occurrence === null ? null : integer(entry.occurrence);
        return safe;
      });
    }
    return result as PushEvaluatorExecutionResultEnvelopeV1;
  }

  function parseDiagnosticResults(value: unknown, context: DiagnosticContext, runId: string): DiagnosticResults {
    const data = record(value);
    check(data.schemaVersion === 'push-evaluator-test-results-v1');
    const run = parseDiagnosticRun(data.run, context, runId);
    check(Array.isArray(data.items) && data.items.length === run.items.length);
    const items = (data.items as unknown[]).map((value, index) => {
      const item = record(value); const manifest = run.items[index];
      check(item.executionItemId === manifest.executionItemId && item.itemId === manifest.itemId);
      const availability = oneOf(item.availability, ['SAVED', 'NOT_PRODUCED', 'UNAVAILABLE'] as const);
      check(availability === 'SAVED' ? item.result !== null : item.result === null);
      check(availability !== 'SAVED' || !['QUEUED', 'RUNNING'].includes(manifest.status));
      check(availability !== 'UNAVAILABLE' || manifest.status === 'COMPLETED');
      check(availability !== 'NOT_PRODUCED' || manifest.status !== 'COMPLETED');
      return {
        executionItemId: manifest.executionItemId, itemId: manifest.itemId,
        sourceState: oneOf(item.sourceState, ['AVAILABLE', 'EXPIRED', 'DELETED', 'UNKNOWN'] as const),
        availability, result: availability === 'SAVED' ? resultEnvelope(item.result, context) : null
      };
    });
    return { schemaVersion: 'push-evaluator-test-results-v1', run, items };
  }

  async function readDiagnosticResults(context: DiagnosticContext, runId: string, signal?: AbortSignal): Promise<DiagnosticResults> {
    return parseDiagnosticResults(await request(runPath(context) + '/' + encodeURIComponent(uuid(runId)) + '/results', 'GET', signal), context, runId);
  }

  /** Diagnostic lineage must match the frozen manifest, not just an evaluator version. */
  function parseDiagnosticAttempts(raw: unknown, context: DiagnosticContext, runId: string): DiagnosticAttempts {
    const data = record(raw);
    check(data.schemaVersion === 'push-evaluator-test-attempts-v1' && Array.isArray(data.attempts) && data.attempts.length <= 60);
    const run = parseDiagnosticRun(data.run, context, runId);
    let attempts: DiagnosticAttempts['attempts'];
    try { attempts = parseEvaluatorAttemptLineage(data.attempts, context.evaluatorCode, context.evaluatorVersionId); }
    catch { throw new DiagnosticResponseError(); }
    for (const attempt of attempts) {
      check(attempt.members.length === 1 && attempt.members[0].evaluatorVersionId === context.evaluatorVersionId);
      for (const subject of attempt.subjects) {
        const item = run.items.find(value => value.executionItemId === subject.rowId);
        check(item && item.rowEvaluationId === subject.rowEvaluationId && item.executionOrdinal === subject.rowNumber
          && subject.evaluatorCode === context.evaluatorCode && subject.evaluatorVersionId === context.evaluatorVersionId);
      }
    }
    return { schemaVersion: 'push-evaluator-test-attempts-v1', run, attempts };
  }

  async function readDiagnosticAttempts(context: DiagnosticContext, runId: string, signal?: AbortSignal): Promise<DiagnosticAttempts> {
    return parseDiagnosticAttempts(await request(runPath(context) + '/' + encodeURIComponent(uuid(runId)) + '/attempts', 'GET', signal), context, runId);
  }

  async function readDiagnosticAttemptResult(context: AttemptResultContext, signal?: AbortSignal) {
    check(context.subject.evaluatorCode === context.evaluatorCode && context.subject.evaluatorVersionId === context.evaluatorVersionId
      && /^[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}$/.test(context.subject.itemRef));
    const path = runPath(context) + '/' + encodeURIComponent(uuid(context.runId)) + '/attempts/' + encodeURIComponent(uuid(context.attemptId))
      + '/members/' + encodeURIComponent(context.subject.itemRef) + '/result';
    const raw = await request(path, 'GET', signal);
    try { return parseEvaluatorAttemptResult(raw, context); }
    catch { throw new DiagnosticResponseError(); }
  }

  async function launchDiagnostic(context: DiagnosticContext, body: PushEvaluatorDiagnosticLaunchRequestV1, key: string): Promise<DiagnosticRun> {
    const selection = diagnosticSelection(body);
    const run = parseDiagnosticRun(await request(runPath(context), 'POST', undefined, selection, key), context);
    check(run.selectionMode === 'SELECTED' && run.datasetId === selection.datasetId && run.datasetRevisionId === selection.datasetRevisionId
      && run.items.length === selection.itemIds.length && run.items.every(item => selection.itemIds.includes(item.itemId)));
    return run;
  }
  async function readDiagnostic(context: DiagnosticContext, runId: string, signal: AbortSignal): Promise<DiagnosticRun> {
    return parseDiagnosticRun(await request(runPath(context) + '/' + uuid(runId), 'GET', signal), context, runId);
  }
  async function cancelDiagnostic(context: DiagnosticContext, runId: string): Promise<DiagnosticRun> {
    return parseDiagnosticRun(await request(runPath(context) + '/' + uuid(runId) + '/cancel', 'POST', undefined, {}), context, runId);
  }
  async function retryDiagnostic(context: DiagnosticContext, parent: DiagnosticRun, key: string): Promise<DiagnosticRun> {
    check(diagnosticTerminal(parent.status) && parent.progress.failed > 0);
    const run = parseDiagnosticRun(await request(runPath(context) + '/' + uuid(parent.id) + '/retry', 'POST', undefined, {}, key), context);
    const failed = parent.items.filter(item => item.status === 'FAILED');
    check(run.selectionMode === 'FAILED_ONLY' && run.parentRunId === parent.id && run.attempt === parent.attempt + 1
      && run.datasetId === parent.datasetId && run.datasetRevisionId === parent.datasetRevisionId
      && run.dependencyFingerprint === parent.dependencyFingerprint && run.definitionDigest === parent.definitionDigest
      && run.items.length === failed.length && run.items.every(item => failed.some(source => source.itemId === item.itemId
        && source.frozenOrdinal === item.frozenOrdinal && source.frozenItemRevision === item.frozenItemRevision)));
    return run;
  }

  function parseDiagnosticBudget(raw: unknown, projectId: string): PushProjectSemanticBudgetV1 {
    const value = record(raw);
    check(value.schemaVersion === 'push-project-semantic-budget-v1' && value.projectId === projectId && Array.isArray(value.spend));
    const parseCounters = (rawCounters: unknown) => {
      const counters = record(rawCounters);
      const result = {
        reservedCalls: integer(counters.reservedCalls), pendingTelemetryCalls: integer(counters.pendingTelemetryCalls),
        actualInputTokens: integer(counters.actualInputTokens), actualOutputTokens: integer(counters.actualOutputTokens),
        heldTokens: integer(counters.heldTokens), chargedTokens: integer(counters.chargedTokens)
      };
      check(result.pendingTelemetryCalls <= result.reservedCalls);
      return result;
    };
    const policy = value.policy === null ? null : record(value.policy);
    const limits = policy ? record(policy.limits) : null;
    const budget: PushProjectSemanticBudgetV1 = {
      schemaVersion: 'push-project-semantic-budget-v1', projectId,
      periodStart: date(value.periodStart), periodEnd: date(value.periodEnd), observedAt: date(value.observedAt),
      policy: policy && limits ? {
        revision: integer(policy.revision, 1), createdAt: date(policy.createdAt), limits: {
          monthlyCallLimit: integer(limits.monthlyCallLimit), monthlyTokenLimit: integer(limits.monthlyTokenLimit),
          diagnosticCallLimit: integer(limits.diagnosticCallLimit), diagnosticTokenLimit: integer(limits.diagnosticTokenLimit),
        }
      } : null,
      total: parseCounters(value.total), diagnostic: parseCounters(value.diagnostic),
      spend: value.spend.map(rawSpend => {
        const spend = record(rawSpend);
        check(spend.currency === null || (typeof spend.currency === 'string' && /^[A-Z]{3}$/.test(spend.currency)));
        const result = {
          scope: oneOf(spend.scope, ['TOTAL', 'PRODUCTION', 'DATASET_TEST', 'DIAGNOSTIC'] as const),
          currency: spend.currency as string | null, physicalAttempts: integer(spend.physicalAttempts),
          unpricedAttempts: integer(spend.unpricedAttempts), knownCostSubtotal: decimal(spend.knownCostSubtotal),
          confirmedCost: spend.confirmedCost === null ? null : decimal(spend.confirmedCost)
        };
        check(result.unpricedAttempts <= result.physicalAttempts && (result.unpricedAttempts > 0 ? result.confirmedCost === null : true));
        return result;
      }),
    };
    check(Date.parse(budget.periodStart) <= Date.parse(budget.observedAt) && Date.parse(budget.observedAt) < Date.parse(budget.periodEnd));
    if (budget.policy) check(budget.policy.limits.diagnosticCallLimit <= budget.policy.limits.monthlyCallLimit
      && budget.policy.limits.diagnosticTokenLimit <= budget.policy.limits.monthlyTokenLimit);
    check(Object.keys(budget.total).every(key => budget.diagnostic[key as keyof typeof budget.total] <= budget.total[key as keyof typeof budget.total]));
    check(new Set(budget.spend.map(row => row.scope + ':' + row.currency)).size === budget.spend.length);
    return budget;
  }
  async function readDiagnosticBudget(projectId: string, signal: AbortSignal): Promise<PushProjectSemanticBudgetV1> {
    return parseDiagnosticBudget(await request(projectPath(projectId) + '/push-quality/semantic-budget', 'GET', signal), projectId);
  }
  async function updateDiagnosticBudget(
    projectId: string,
    update: PushProjectSemanticBudgetUpdateV1,
  ): Promise<PushProjectSemanticBudgetV1> {
    check(Number.isSafeInteger(update.expectedRevision) && update.expectedRevision >= 0);
    check([update.monthlyCallLimit, update.monthlyTokenLimit, update.diagnosticCallLimit,
    update.diagnosticTokenLimit].every(value => Number.isSafeInteger(value) && value >= 0));
    return parseDiagnosticBudget(
      await request(projectPath(projectId) + '/push-quality/semantic-budget', 'PUT', undefined, update),
      projectId,
    );
  }
  async function readDiagnosticVersion(context: DiagnosticContext, signal: AbortSignal): Promise<DiagnosticVersion> {
    runPath(context);
    const row = record(await request(projectPath(context.projectId) + '/push-evaluators/' + encodeURIComponent(context.evaluatorCode)
      + '/definition/versions/' + context.evaluatorVersionId, 'GET', signal));
    check(row.evaluatorCode === context.evaluatorCode && row.versionId === context.evaluatorVersionId
      && typeof row.current === 'boolean' && Array.isArray(row.lintIssues));
    const content = record(row.content), references = content.requiredReferenceTypes ?? [];
    check(Array.isArray(references));
    const requiredReferences = references.map(type => oneOf(type, diagnosticReferenceTypes));
    check(new Set(requiredReferences).size === requiredReferences.length);
    return {
      version: integer(row.version, 1), current: row.current, mechanism: oneOf(record(row.runtimeConfiguration).mechanism, ['LLM', 'DETERMINISTIC'] as const),
      requiredReferences, invalid: row.lintIssues.some(issue => record(issue).severity === 'ERROR')
    };
  }
  async function readDiagnosticReferences(projectId: string, type: PushProjectDictionaryType, signal: AbortSignal): Promise<DiagnosticReferenceVersion[]> {
    check(diagnosticReferenceTypes.includes(type));
    const rows = await request(projectPath(projectId) + '/push-project-dictionary-versions/' + type, 'GET', signal);
    check(Array.isArray(rows));
    return rows.map(raw => {
      const row = record(raw);
      check(row.projectId === projectId && row.type === type && Array.isArray(row.entries));
      return {
        id: uuid(row.id), type, displayName: text(row.displayName), version: integer(row.version, 1),
        entryCount: row.entries.length, status: oneOf(row.status, ['PUBLISHED', 'RETIRED'] as const)
      };
    }).filter(row => row.status === 'PUBLISHED').map(({ status: _status, ...row }) => row);
  }
  const diagnosticFailureText = (error: unknown): string => {
    if (error instanceof DiagnosticApiError && error.code === 'PROJECT_BUDGET_LIMITS_INVALID') {
      return 'Лимиты не сохранены: лимиты пробных запусков не могут превышать месячные лимиты.';
    }
    if (error instanceof DiagnosticApiError && error.code === 'PROJECT_BUDGET_REVISION_CONFLICT') {
      return 'Лимиты уже изменились другим администратором. Обновите снимок и повторите сохранение.';
    }
    if (error instanceof DiagnosticApiError && (error.code === 'TEST_LAUNCH_DISABLED' || error.code === 'TEST_WORKER_DISABLED')) {
      return 'Пробные запуски пока отключены администратором. Сохранённые результаты и отмена уже созданного запуска остаются доступны.';
    }
    if (error instanceof DiagnosticApiError && error.code === 'TEST_DEPENDENCIES_CHANGED') return 'Настройки исполнения изменились. Создайте новый запуск с актуальными зависимостями.';
    if (error instanceof DiagnosticResponseError) return error.message;
    if (error instanceof ApiError) {
      if (error.status === 401 || error.status === 403) return 'Нет доступа к операции. Проверьте сессию и права выбранного проекта.';
      if (error.status === 404) return 'Сохранённая версия, набор или запуск недоступны в этом проекте.';
      if (error.status === 409 || error.status === 412) return 'Состояние изменилось. Обновите данные перед следующим действием.';
      if (error.status === 422) return 'Проверьте сохранённую версию, обязательные справочники и доступность выбранной ревизии.';
    }
    return 'Не удалось подтвердить результат запроса. Обновите статус или повторите то же действие; новый запуск автоматически не создаётся.';
  };

  return Object.freeze({
    diagnosticTerminal,
    parseDiagnosticRun,
    latestDiagnosticRun,
    diagnosticSelection,
    parseDiagnosticResults,
    readDiagnosticResults,
    parseDiagnosticAttempts,
    readDiagnosticAttempts,
    readDiagnosticAttemptResult,
    launchDiagnostic,
    readDiagnostic,
    cancelDiagnostic,
    retryDiagnostic,
    parseDiagnosticBudget,
    readDiagnosticBudget,
    updateDiagnosticBudget,
    readDiagnosticVersion,
    readDiagnosticReferences,
    diagnosticFailureText,
  });
};

const defaultPushEvaluatorDiagnosticApi = createPushEvaluatorDiagnosticApi(pushQualityPlatformTransport);
export const {
  diagnosticTerminal,
  parseDiagnosticRun,
  latestDiagnosticRun,
  diagnosticSelection,
  parseDiagnosticResults,
  readDiagnosticResults,
  parseDiagnosticAttempts,
  readDiagnosticAttempts,
  readDiagnosticAttemptResult,
  launchDiagnostic,
  readDiagnostic,
  cancelDiagnostic,
  retryDiagnostic,
  parseDiagnosticBudget,
  readDiagnosticBudget,
  updateDiagnosticBudget,
  readDiagnosticVersion,
  readDiagnosticReferences,
  diagnosticFailureText,
} = defaultPushEvaluatorDiagnosticApi;
