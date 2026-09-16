import { ApiError } from '../../api';
import {createPushQualityRawRequest, pushQualityPlatformTransport} from './platform/pushQualityPlatformTransport';
import type { AttemptResultContext } from './pushEvaluatorAttemptResult';
import type {
  PushEvaluatorAttemptExchangeV1 as Exchange, PushEvaluatorAttemptExchangePartV1 as Part,
  PushEvaluatorAttemptExchangeUsageV1 as Usage, PushEvaluatorResolvedInferenceV1 as Manifest,
  PushEvaluatorTransportSnapshotV1 as TransportSnapshot,
  PushEvaluatorAttemptExchangeCostV1 as Cost,
} from './pushQualityAuditApiContract.generated';
import type { PushQualityTransport } from './platform/PushQualityHost';

export type AttemptExchangeContext = Omit<AttemptResultContext, 'stageResultId'> & {
  source: Exchange['source']; taskType: string; subjectCount: number;
};
const invalid = (): never => { throw new Error('EVALUATOR_ATTEMPT_EXCHANGE_INVALID'); };
export const createPushEvaluatorAttemptExchangeApi = (transport: PushQualityTransport) => {
  const rawRequest = createPushQualityRawRequest(transport);
  function check(value: unknown): asserts value { if (!value) invalid(); }
  const object = (value: unknown): Record<string, unknown> => value && typeof value === 'object' && !Array.isArray(value)
    ? value as Record<string, unknown> : invalid();
  const text = (value: unknown, max = 160): string => typeof value === 'string' && value.trim().length > 0 && value.length <= max ? value : invalid();
  const uuid = (value: unknown): string => /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i.test(text(value)) ? value as string : invalid();
  const integer = (value: unknown, min = 0, max = Number.MAX_SAFE_INTEGER): number => Number.isSafeInteger(value)
    && Number(value) >= min && Number(value) <= max ? Number(value) : invalid();
  const decimal = (value: unknown, min = 0, max = Number.MAX_VALUE): number => typeof value === 'number'
    && Number.isFinite(value) && value >= min && value <= max ? value : invalid();
  const choice = <T extends string>(value: unknown, values: readonly T[]): T => values.includes(value as T) ? value as T : invalid();
  const date = (value: unknown): string => { const result = text(value, 64); check(Number.isFinite(Date.parse(result))); return result; };
  const tasks = ['CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE', 'TONE_SAFETY_CLASSIFY', 'CONFIGURABLE_EVALUATOR_EXECUTE', 'FINDING_VERIFY'] as const;

  function part(raw: unknown): Part {
    const value = object(raw);
    const state = choice(value.state, ['SAVED', 'PENDING', 'UNAVAILABLE', 'EXPIRED', 'DELETED'] as const);
    if (state === 'SAVED') {
      // Raw whitespace is significant. Never trim or reconstruct the stored exchange.
      check(typeof value.text === 'string' && value.text.length > 0 && value.text.length <= 1_048_576 && value.unavailableReason === null);
      return { state, text: value.text, unavailableReason: null };
    }
    check(value.text === null);
    const unavailableReason = text(value.unavailableReason, 80);
    check(/^[A-Z][A-Z0-9_]*$/.test(unavailableReason));
    return { state, text: null, unavailableReason };
  }

  function cost(raw: unknown): Cost {
    if (raw === undefined || raw === null) return {
      status: 'UNAVAILABLE', currency: null, physicalCost: null,
      selectedEvaluatorCost: null, allocationMethod: null, allocationFraction: null, evaluatorCount: null
    };
    const value = object(raw);
    const status = choice(value.status, ['EXACT', 'NOT_CONFIGURED', 'UNAVAILABLE'] as const);
    const currency = value.currency === null ? null : text(value.currency, 3);
    check(currency === null || /^[A-Z]{3}$/.test(currency));
    const physicalCost = value.physicalCost === null ? null : decimal(value.physicalCost);
    const selectedEvaluatorCost = value.selectedEvaluatorCost === null ? null : decimal(value.selectedEvaluatorCost);
    const allocationMethod = value.allocationMethod === null ? null : text(value.allocationMethod);
    const allocationFraction = value.allocationFraction === null ? null : decimal(value.allocationFraction, Number.MIN_VALUE, 1);
    const evaluatorCount = value.evaluatorCount === null ? null : integer(value.evaluatorCount, 1, 8);
    check(status === 'EXACT' ? physicalCost !== null && selectedEvaluatorCost !== null && currency !== null
      && allocationMethod !== null && allocationFraction !== null && evaluatorCount !== null
      : physicalCost === null && selectedEvaluatorCost === null);
    return { status, currency, physicalCost, selectedEvaluatorCost, allocationMethod, allocationFraction, evaluatorCount };
  }

  function usage(raw: unknown): Usage {
    const value = object(raw);
    check(value.scope === 'PHYSICAL_EXCHANGE' && typeof value.tokenUsageConfirmed === 'boolean');
    const token = (key: 'inputTokens' | 'outputTokens') => value.tokenUsageConfirmed
      ? integer(value[key], 0, 2147483647) : (check(value[key] === null), null);
    const duration = (key: string, min = 1) => value[key] === null ? null : integer(value[key], min);
    const inputProcessingNanos = duration('inputProcessingNanos'), outputProcessingNanos = duration('outputProcessingNanos');
    const providerTotalDurationNanos = duration('providerTotalDurationNanos'), providerLoadDurationNanos = duration('providerLoadDurationNanos', 0);
    check((inputProcessingNanos === null) === (outputProcessingNanos === null));
    check((providerTotalDurationNanos === null) === (providerLoadDurationNanos === null));
    if (providerTotalDurationNanos !== null) check(inputProcessingNanos !== null && outputProcessingNanos !== null
      && providerTotalDurationNanos >= providerLoadDurationNanos! + inputProcessingNanos + outputProcessingNanos);
    return {
      scope: 'PHYSICAL_EXCHANGE', tokenUsageConfirmed: value.tokenUsageConfirmed,
      inputTokens: token('inputTokens'), outputTokens: token('outputTokens'), inputProcessingNanos, outputProcessingNanos,
      providerTotalDurationNanos, providerLoadDurationNanos, cost: cost(value.cost)
    };
  }

  function manifest(raw: unknown, taskType: Exchange['taskType'], modelName: string): Manifest {
    const value = object(raw), options = object(value.options);
    const manifestVersion = choice(value.manifestVersion, [
      'push-semantic-resolved-inference-v1', 'push-semantic-resolved-inference-v2',
    ] as const);
    const modelSource = choice(value.modelSource, [
      'PINNED_RUNTIME_POLICY', 'PROJECT_DEFAULT', 'EVALUATOR_OVERRIDE',
    ] as const);
    check(value.taskType === taskType && value.provider === 'OLLAMA' && value.modelName === modelName
      && value.structuredOutputMode === 'JSON_SCHEMA' && value.toolsEnabled === false && value.streamEnabled === false);
    const revision = value.projectDefaultModelRevision === null ? null : text(value.projectDefaultModelRevision, 80);
    const revisionStatus = text(value.projectDefaultModelRevisionStatus, 80);
    let runtimeObservation: Manifest['runtimeObservation'];
    if (modelSource === 'PINNED_RUNTIME_POLICY') {
      check(manifestVersion === 'push-semantic-resolved-inference-v1' && revision === null
        && revisionStatus === 'NOT_USED_BY_PINNED_RUNTIME' && value.runtimeObservation == null);
    } else {
      check(manifestVersion === 'push-semantic-resolved-inference-v2' && revision !== null
        && /^project:\d+;evaluator:\d+$/.test(revision)
        && revisionStatus === 'push-evaluator-llm-settings-v1');
      const observed = object(value.runtimeObservation);
      const fingerprint = text(observed.fingerprint, 64); check(/^[0-9a-f]{64}$/.test(fingerprint));
      check(observed.observationVersion === 'ollama-runtime-observation-v1' && observed.modelName === modelName
        && Array.isArray(observed.capabilities) && observed.capabilities.length > 0 && observed.capabilities.length <= 32);
      const capabilities = observed.capabilities.map(item => text(item, 80));
      check(new Set(capabilities).size === capabilities.length && capabilities.includes('completion'));
      runtimeObservation = {
        observationVersion: 'ollama-runtime-observation-v1',
        runtimeVersion: text(observed.runtimeVersion), modelName,
        reportedManifestDigest: text(observed.reportedManifestDigest, 255), modelFamily: text(observed.modelFamily),
        parameterSize: text(observed.parameterSize), quantization: text(observed.quantization),
        nativeContextTokens: integer(observed.nativeContextTokens, 1, 2147483647), capabilities, fingerprint
      };
    }
    const manifestDigest = text(value.manifestDigest, 64); check(/^[0-9a-f]{64}$/.test(manifestDigest));
    return {
      manifestVersion, runtimePolicyVersion: text(value.runtimePolicyVersion), taskType,
      provider: 'OLLAMA', modelName, modelSource, projectDefaultModelRevision: revision,
      projectDefaultModelRevisionStatus: revisionStatus, maxOutputTokens: integer(value.maxOutputTokens, 1, 2147483647),
      options: {
        temperature: decimal(options.temperature), seed: integer(options.seed, -2147483648, 2147483647),
        numContextTokens: integer(options.numContextTokens, 1, 2147483647), topP: decimal(options.topP, 0, 1),
        topK: integer(options.topK, 0, 2147483647), minP: decimal(options.minP, 0, 1), repeatPenalty: decimal(options.repeatPenalty, Number.MIN_VALUE),
        reasoningLevel: choice(options.reasoningLevel, ['LOW', 'MEDIUM', 'HIGH'] as const)
      },
      providerTimeoutPolicyMillis: integer(value.providerTimeoutPolicyMillis, 1, 2147483647), structuredOutputMode: 'JSON_SCHEMA',
      toolsEnabled: false, streamEnabled: false, ...(runtimeObservation ? { runtimeObservation } : {}), manifestDigest
    };
  }

  function transportSnapshot(raw: unknown): TransportSnapshot | null {
    // The additive field is absent on pre-V790 servers. Unknown is not zero/default.
    if (raw === undefined || raw === null) return null;
    const value = object(raw);
    check(value.snapshotVersion === 'push-semantic-transport-snapshot-v1');
    const configurationVersion = text(value.configurationVersion);
    check(/^[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}$/.test(configurationVersion));
    const snapshotDigest = text(value.snapshotDigest, 64);
    check(/^[0-9a-f]{64}$/.test(snapshotDigest));
    return {
      snapshotVersion: value.snapshotVersion, configurationVersion,
      responseTimeoutNanos: integer(value.responseTimeoutNanos, 1, 1800000000000),
      connectTimeoutMillis: integer(value.connectTimeoutMillis, 1, 2147483647),
      maxResponseBytes: integer(value.maxResponseBytes, 1, 2147483647), snapshotDigest
    };
  }

  /** Closed projection of one server-bound physical exchange; never a bulk trace or a current prompt. */
  function parseEvaluatorAttemptExchange(raw: unknown, context: AttemptExchangeContext): Exchange {
    const value = object(raw), selection = object(value.selection);
    const expected = {
      projectId: context.projectId, evaluatorCode: context.evaluatorCode, evaluatorVersionId: context.evaluatorVersionId,
      runId: context.runId, attemptId: context.attemptId, memberId: context.subject.itemRef,
      rowEvaluationId: context.subject.rowEvaluationId, rowId: context.subject.rowId, rowNumber: context.subject.rowNumber
    };
    check(context.subject.evaluatorCode === context.evaluatorCode && context.subject.evaluatorVersionId === context.evaluatorVersionId);
    for (const key of Object.keys(expected) as (keyof typeof expected)[]) check(selection[key] === expected[key]);
    check(value.contractVersion === 'push-evaluator-attempt-exchange-v1' && value.source === context.source
      && value.physicalExchangeId === context.attemptId && value.taskType === context.taskType && value.subjectCount === context.subjectCount);
    const taskType = choice(value.taskType, tasks), attemptStatus = text(value.attemptStatus, 80);
    check(/^[A-Z][A-Z0-9_]*$/.test(attemptStatus));
    const request = part(value.request), response = part(value.response);
    let metadata: Exchange['metadata'] = null, savedUsage: Usage | null = null;
    if (request.state === 'SAVED') {
      check(response.state === 'SAVED' || response.state === 'UNAVAILABLE');
      const facts = object(value.metadata), modelName = text(facts.modelName);
      metadata = {
        providerName: facts.providerName === null ? null : text(facts.providerName, 120), modelName,
        promptVersion: text(facts.promptVersion), inferenceManifest: facts.inferenceManifest === null ? null : manifest(facts.inferenceManifest, taskType, modelName),
        transportSnapshot: transportSnapshot(facts.transportSnapshot)
      };
      savedUsage = usage(value.usage);
    } else {
      check(request.state === response.state && request.unavailableReason === response.unavailableReason
        && value.metadata === null && value.usage === null);
      if (request.state === 'PENDING') check(['QUEUED', 'RUNNING'].includes(attemptStatus) && request.unavailableReason === 'TRACE_NOT_YET_PERSISTED');
      if (request.state === 'EXPIRED') check(request.unavailableReason === 'TRACE_RETENTION_EXPIRED');
      if (request.state === 'DELETED') check(request.unavailableReason === 'TRACE_SOURCE_DELETED');
      if (request.state === 'UNAVAILABLE') check(['TRACE_NOT_PERSISTED', 'TRACE_SOURCE_UNAVAILABLE'].includes(request.unavailableReason!));
    }
    return {
      contractVersion: 'push-evaluator-attempt-exchange-v1', source: choice(value.source, ['PROFILE', 'EVALUATOR_TEST'] as const),
      selection: {
        projectId: uuid(selection.projectId), evaluatorCode: text(selection.evaluatorCode), evaluatorVersionId: uuid(selection.evaluatorVersionId),
        runId: uuid(selection.runId), attemptId: uuid(selection.attemptId), memberId: text(selection.memberId),
        rowEvaluationId: uuid(selection.rowEvaluationId), rowId: uuid(selection.rowId), rowNumber: integer(selection.rowNumber, 1, 2147483647)
      },
      physicalExchangeId: uuid(value.physicalExchangeId), taskType, attemptStatus, startedAt: date(value.startedAt),
      completedAt: value.completedAt === null ? null : date(value.completedAt), subjectCount: integer(value.subjectCount, 1, 8),
      expiresAt: date(value.expiresAt), request, response, metadata, usage: savedUsage
    };
  }

  async function readEvaluatorAttemptExchange(context: AttemptExchangeContext, signal?: AbortSignal): Promise<Exchange> {
    check(/^[A-Z][A-Z0-9_]{2,159}$/.test(context.evaluatorCode) && /^[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}$/.test(context.subject.itemRef));
    const base = '/api/v1/projects/' + uuid(context.projectId) + '/push-evaluators/' + encodeURIComponent(context.evaluatorCode);
    const scope = choice(context.source, ['PROFILE', 'EVALUATOR_TEST'] as const) === 'PROFILE' ? '/executions'
      : '/versions/' + uuid(context.evaluatorVersionId) + '/test-runs';
    const path = base + scope + '/' + uuid(context.runId) + '/attempts/' + uuid(context.attemptId)
      + '/members/' + encodeURIComponent(context.subject.itemRef) + '/exchange';
    const response = await rawRequest(path, {
      method: 'GET', signal, cache: 'no-store', credentials: 'same-origin',
      headers: { Accept: 'application/json' },
    });
    // Never parse, cache, or expose an intermediary/provider error body.
    if (!response.ok) throw new ApiError(response.status, null, 'Не удалось прочитать сохранённый запрос и ответ.');
    let raw: unknown;
    try { raw = await response.json(); } catch { return invalid(); }
    return parseEvaluatorAttemptExchange(raw, context);
  }

  return Object.freeze({
    parseEvaluatorAttemptExchange,
    readEvaluatorAttemptExchange,
  });
};

const defaultPushEvaluatorAttemptExchangeApi = createPushEvaluatorAttemptExchangeApi(pushQualityPlatformTransport);
export const {
  parseEvaluatorAttemptExchange,
  readEvaluatorAttemptExchange,
} = defaultPushEvaluatorAttemptExchangeApi;
