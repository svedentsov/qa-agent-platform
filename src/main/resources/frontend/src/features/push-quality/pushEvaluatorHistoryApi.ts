import { ApiError } from '../../api';
import {createPushQualityRawRequest, pushQualityPlatformTransport} from './platform/pushQualityPlatformTransport';
import { mappingUuid } from './pushEvaluatorMappingApi';
import type { PushEvaluatorDiagnosticHistorySummaryV1, PushEvaluatorExecutionSummaryV1,
  PushEvaluatorHistoryEntryV1, PushEvaluatorHistoryPageV1, PushEvaluatorUsageAttributionSummaryV1 } from './pushQualityAuditApiContract.generated';
import type { PushQualityTransport } from './platform/PushQualityHost';

export type EvaluatorHistoryEntry = Omit<PushEvaluatorHistoryEntryV1, 'entryType' | 'profileExecution' | 'diagnosticRun'> & (
  | { entryType: 'PROFILE'; profileExecution: PushEvaluatorExecutionSummaryV1; diagnosticRun: null }
  | { entryType: 'EVALUATOR_TEST'; profileExecution: null; diagnosticRun: PushEvaluatorDiagnosticHistorySummaryV1 });
export type EvaluatorHistoryPage = Omit<PushEvaluatorHistoryPageV1, 'items'> & { items: EvaluatorHistoryEntry[] };
export type EvaluatorHistoryFilters = {
  version?: number; evaluatorVersionId?: string; type?: 'ALL' | EvaluatorHistoryEntry['entryType'];
  status?: EvaluatorHistoryEntry['status']; profileId?: string; runId?: string;
  from?: string; to?: string; cursor?: string; limit?: number;
};
const profileStates = ['VALIDATING', 'EVALUATING', 'AGGREGATING', 'COMPLETED', 'FAILED', 'CANCELLED'] as const;
const testStates = ['PREPARING', 'RUNNING', 'CANCEL_REQUESTED', 'COMPLETED', 'PARTIAL', 'FAILED', 'CANCELLED'] as const;
function check(value: unknown): asserts value { if (!value) throw new Error('Сервер вернул несовместимую историю вызовов. Обновите данные.'); }
function record(value: unknown): Record<string, unknown> { check(value !== null && typeof value === 'object' && !Array.isArray(value)); return value as Record<string, unknown>; }
function text(value: unknown): string { check(typeof value === 'string'); return value; }
function uuid(value: unknown): string { const result = text(value); check(mappingUuid(result)); return result; }
function integer(value: unknown, min = 0, max = Number.MAX_SAFE_INTEGER): number { check(typeof value === 'number' && Number.isSafeInteger(value) && value >= min && value <= max); return value; }
function decimal(value: unknown): number { check(typeof value === 'number' && Number.isFinite(value) && value >= 0); return value; }
function date(value: unknown): string { const result = text(value); check(Number.isFinite(Date.parse(result))); return result; }
function oneOf<T extends string>(value: unknown, choices: readonly T[]): T { check(typeof value === 'string' && choices.includes(value as T)); return value as T; }
function nullable<T>(value: unknown, parse: (value: unknown) => T): T | null { return value == null ? null : parse(value); }
const attributionStates = ['EXACT', 'ALLOCATED', 'PARTIAL', 'NOT_CONFIGURED', 'UNAVAILABLE'] as const;
function attribution(raw: unknown): PushEvaluatorUsageAttributionSummaryV1 {
  const value = record(raw); check(Array.isArray(value.lineage));
  return { status: oneOf(value.status, attributionStates), attributedCost: nullable(value.attributedCost, decimal),
    lineage: value.lineage.map(rawLine => {
      const line = record(rawLine);
      return { status: oneOf(line.status, attributionStates), allocationMethod: nullable(line.allocationMethod, text),
        allocationFraction: nullable(line.allocationFraction, decimal), provider: text(line.provider), model: text(line.model),
        currency: text(line.currency), rateCardVersionId: nullable(line.rateCardVersionId, uuid), attemptCount: integer(line.attemptCount),
        inputTokens: integer(line.inputTokens), outputTokens: integer(line.outputTokens), latencyMillis: integer(line.latencyMillis),
        attributedCost: nullable(line.attributedCost, decimal) };
    }) };
}
function profile(raw: unknown): PushEvaluatorExecutionSummaryV1 {
  const value = record(raw); check(Array.isArray(value.mechanisms) && typeof value.sharedSemanticTrace === 'boolean');
  return { projectId: uuid(value.projectId), evaluatorCode: text(value.evaluatorCode), evaluatorVersionId: uuid(value.evaluatorVersionId),
    evaluatorVersion: integer(value.evaluatorVersion, 1), runId: uuid(value.runId), profileId: uuid(value.profileId),
    profileFamilyId: nullable(value.profileFamilyId, uuid), profileName: text(value.profileName), profileVersion: integer(value.profileVersion, 1),
    familyCode: text(value.familyCode), mechanisms: value.mechanisms.map(text), runStatus: oneOf(value.runStatus, profileStates),
    sourceState: oneOf(value.sourceState, ['AVAILABLE', 'EXPIRED', 'DELETED']),
    outcomeState: oneOf(value.outcomeState, ['NO_VIOLATIONS', 'VIOLATIONS_FOUND', 'SCORED', 'INCOMPLETE', 'FAILED', 'CANCELLED']),
    runVerdict: nullable(value.runVerdict, rawVerdict => oneOf(rawVerdict, ['PASS', 'WARN', 'REVIEW', 'BLOCK'])),
    totalRows: integer(value.totalRows), processedRows: integer(value.processedRows), findingCount: integer(value.findingCount),
    semanticAttemptCount: integer(value.semanticAttemptCount), inputTokens: integer(value.inputTokens), outputTokens: integer(value.outputTokens),
    latencyMillis: integer(value.latencyMillis), latestSemanticAttemptId: nullable(value.latestSemanticAttemptId, uuid),
    sharedSemanticTrace: value.sharedSemanticTrace, startedAt: date(value.startedAt), completedAt: nullable(value.completedAt, date),
    runHref: text(value.runHref), resultSchemaVersion: nullable(value.resultSchemaVersion, schema => oneOf(schema, ['push-evaluator-result-envelope-v1', 'push-evaluator-result-envelope-v2'])),
    averageScore: nullable(value.averageScore, decimal), scoreCoverage: nullable(value.scoreCoverage, decimal),
    usageAttribution: nullable(value.usageAttribution, attribution) };
}
function diagnostic(raw: unknown): PushEvaluatorDiagnosticHistorySummaryV1 {
  const value = record(raw);
  const result = { projectId: uuid(value.projectId), evaluatorCode: text(value.evaluatorCode), evaluatorVersionId: uuid(value.evaluatorVersionId),
    evaluatorVersion: integer(value.evaluatorVersion, 1), runId: uuid(value.runId), datasetId: uuid(value.datasetId), datasetRevisionId: uuid(value.datasetRevisionId),
    datasetPurpose: oneOf(value.datasetPurpose, ['REGRESSION', 'CALIBRATION']), status: oneOf(value.status, testStates),
    sourceState: oneOf(value.sourceState, ['AVAILABLE', 'EXPIRED', 'DELETED', 'UNKNOWN']), parentRunId: nullable(value.parentRunId, uuid),
    attempt: integer(value.attempt, 1), totalRows: integer(value.totalRows, 1, 20), queuedRows: integer(value.queuedRows, 0, 20),
    runningRows: integer(value.runningRows, 0, 20), completedRows: integer(value.completedRows, 0, 20),
    failedRows: integer(value.failedRows, 0, 20), cancelledRows: integer(value.cancelledRows, 0, 20),
    createdAt: date(value.createdAt), startedAt: nullable(value.startedAt, date), completedAt: nullable(value.completedAt, date) };
  check(result.queuedRows + result.runningRows + result.completedRows + result.failedRows + result.cancelledRows === result.totalRows
    && (result.parentRunId === null) === (result.attempt === 1)
    && ['PREPARING', 'RUNNING', 'CANCEL_REQUESTED'].includes(result.status) === (result.completedAt === null));
  return result;
}

/** Whitelist projections prevent accidental provider/source/oracle fields entering the query cache. */
export function parseEvaluatorHistory(raw: unknown, projectId: string, evaluatorCode: string): EvaluatorHistoryPage {
  const page = record(raw);
  check(page.schemaVersion === 'push-evaluator-history-v1' && page.projectId === projectId && page.evaluatorCode === evaluatorCode && Array.isArray(page.items));
  const items = page.items.map((rawEntry): EvaluatorHistoryEntry => {
    const value = record(rawEntry);
    const common = { occurredAt: date(value.occurredAt), runId: uuid(value.runId), evaluatorVersionId: uuid(value.evaluatorVersionId),
      evaluatorVersion: integer(value.evaluatorVersion, 1) };
    const type = oneOf(value.entryType, ['PROFILE', 'EVALUATOR_TEST']);
    const run = type === 'PROFILE' ? profile(value.profileExecution) : diagnostic(value.diagnosticRun);
    check(run.projectId === projectId && run.evaluatorCode === evaluatorCode && run.runId === common.runId
      && run.evaluatorVersionId === common.evaluatorVersionId && run.evaluatorVersion === common.evaluatorVersion);
    if (type === 'PROFILE') {
      const source = run as PushEvaluatorExecutionSummaryV1;
      check(value.diagnosticRun === null && value.status === source.runStatus && common.occurredAt === source.startedAt);
      return { ...common, entryType: type, status: source.runStatus, profileExecution: source, diagnosticRun: null };
    }
    const source = run as PushEvaluatorDiagnosticHistorySummaryV1;
    check(value.profileExecution === null && value.status === source.status && common.occurredAt === source.createdAt);
    return { ...common, entryType: type, status: source.status, profileExecution: null, diagnosticRun: source };
  });
  const limit = integer(page.limit, 1, 100);
  const nextCursor = nullable(page.nextCursor, text);
  check(items.length <= limit && new Set(items.map(item => item.runId)).size === items.length
    && (nextCursor === null || nextCursor.length > 0 && nextCursor.length <= 512));
  return { schemaVersion: 'push-evaluator-history-v1', projectId, evaluatorCode, items, nextCursor, limit };
}

export const createPushEvaluatorHistoryApi = (transport: PushQualityTransport) => {
  const rawRequest = createPushQualityRawRequest(transport);

  async function listPushEvaluatorHistory(projectId: string, evaluatorCode: string, filters: EvaluatorHistoryFilters = {}, signal?: AbortSignal): Promise<EvaluatorHistoryPage> {
    uuid(projectId); check(/^[A-Z][A-Z0-9_]{0,119}$/.test(evaluatorCode));
    const query = new URLSearchParams();
    for (const [key, value] of Object.entries(filters)) if (value !== undefined && value !== '') query.set(key, String(value));
    const path = `/api/v1/projects/${encodeURIComponent(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}/history${query.size ? '?' + query : ''}`;
    const response = await rawRequest(path, { signal, cache: 'no-store', credentials: 'same-origin', headers: { Accept: 'application/json' } });
    if (!response.ok) throw new ApiError(response.status, null, 'Не удалось загрузить историю вызовов. Повторите запрос.');
    return parseEvaluatorHistory(await response.json(), projectId, evaluatorCode);
  }

  return Object.freeze({
    listPushEvaluatorHistory,
  });
};

const defaultPushEvaluatorHistoryApi = createPushEvaluatorHistoryApi(pushQualityPlatformTransport);
export const {
  listPushEvaluatorHistory,
} = defaultPushEvaluatorHistoryApi;
