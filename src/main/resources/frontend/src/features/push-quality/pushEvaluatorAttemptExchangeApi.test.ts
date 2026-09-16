import { afterEach, describe, expect, it, vi } from 'vitest';
import { parseEvaluatorAttemptExchange, readEvaluatorAttemptExchange } from './pushEvaluatorAttemptExchangeApi';
import { attemptExchange, exchangeContext, exchangeId } from './pushEvaluatorAttemptExchangeFixtures.testSupport';

afterEach(() => vi.unstubAllGlobals());
describe('exact attempt exchange closed projection', () => {
  const transport = () => ({ snapshotVersion: 'push-semantic-transport-snapshot-v1' as const,
    configurationVersion: 'transport-v1', responseTimeoutNanos: 1_000_000_001,
    connectTimeoutMillis: 10000, maxResponseBytes: 262144, snapshotDigest: 'b'.repeat(64) });
  it.each(['PROFILE', 'EVALUATOR_TEST'] as const)('retains saved transport precision for %s without unknown fields', source => {
    const context = exchangeContext(source), raw = attemptExchange(context);
    raw.metadata!.transportSnapshot = transport();
    Object.assign(raw.metadata!.transportSnapshot, { endpoint: 'PRIVATE_ENDPOINT', credentials: 'SECRET' });
    const parsed = parseEvaluatorAttemptExchange(raw, context);
    expect(parsed.metadata!.transportSnapshot).toEqual(transport());
    expect(JSON.stringify(parsed)).not.toMatch(/PRIVATE_ENDPOINT|SECRET/);
  });
  it.each(['absent', 'null'])('keeps %s legacy transport unknown', kind => {
    const raw = attemptExchange();
    if (kind === 'absent') delete raw.metadata!.transportSnapshot;
    expect(parseEvaluatorAttemptExchange(raw, exchangeContext()).metadata!.transportSnapshot).toBeNull();
  });
  it('accepts an exact observed project model snapshot without replacing it with current defaults', () => {
    const raw = attemptExchange(), saved = raw.metadata!.inferenceManifest! as unknown as Record<string, unknown>;
    raw.metadata!.modelName = 'custom:14b';
    Object.assign(saved, {
      manifestVersion: 'push-semantic-resolved-inference-v2', modelName: 'custom:14b', modelSource: 'PROJECT_DEFAULT',
      projectDefaultModelRevision: 'project:6;evaluator:0', projectDefaultModelRevisionStatus: 'push-evaluator-llm-settings-v1',
      runtimeObservation: { observationVersion: 'ollama-runtime-observation-v1', runtimeVersion: '0.18.3',
        modelName: 'custom:14b', reportedManifestDigest: `sha256:${'c'.repeat(64)}`, modelFamily: 'custom',
        parameterSize: '14B', quantization: 'Q4_K_M', nativeContextTokens: 65536,
        capabilities: ['completion'], fingerprint: 'd'.repeat(64) },
    });
    Object.assign(saved.options as Record<string, unknown>, { temperature: 0.28 });

    const parsed = parseEvaluatorAttemptExchange(raw, exchangeContext());

    expect(parsed.metadata?.inferenceManifest).toMatchObject({ modelName: 'custom:14b', modelSource: 'PROJECT_DEFAULT',
      projectDefaultModelRevision: 'project:6;evaluator:0', options: { temperature: 0.28 },
      runtimeObservation: { runtimeVersion: '0.18.3', nativeContextTokens: 65536 } });
  });
  it.each([
    ['snapshotVersion', 'future'], ['configurationVersion', 'unsafe\nendpoint'], ['snapshotDigest', 'wrong'],
    ['responseTimeoutNanos', 0], ['responseTimeoutNanos', 1.5], ['responseTimeoutNanos', 1800000000001],
    ['connectTimeoutMillis', -1], ['connectTimeoutMillis', 2147483648], ['maxResponseBytes', 0], ['maxResponseBytes', Infinity],
  ])('rejects malformed saved transport %s=%s', (key, value) => {
    const raw = attemptExchange(); raw.metadata!.transportSnapshot = transport();
    Object.assign(raw.metadata!.transportSnapshot, { [key as string]: value });
    expect(() => parseEvaluatorAttemptExchange(raw, exchangeContext())).toThrow('EVALUATOR_ATTEMPT_EXCHANGE_INVALID');
  });
  it.each(['PROFILE', 'EVALUATOR_TEST'] as const)('keeps exact text and zero for %s, drops all unknown nested fields', source => {
    const context = exchangeContext(source), raw = attemptExchange(context);
    raw.request.text = ' \r\n[system]\nExact source\t';
    for (const target of [raw, raw.selection, raw.request, raw.response, raw.usage!, raw.metadata!, raw.metadata!.inferenceManifest!, raw.metadata!.inferenceManifest!.options]) {
      Object.assign(target, { privateArtifact: 'PRIVATE_SECRET' });
    }
    const parsed = parseEvaluatorAttemptExchange(raw, context);
    expect(parsed.request.text).toBe(raw.request.text); expect(parsed.usage?.outputTokens).toBe(0);
    expect(parsed.metadata?.providerName).toBe('ollama-adapter'); // Adapter alias need not equal manifest.provider.
    expect(JSON.stringify(parsed)).not.toContain('PRIVATE_SECRET');
  });
  it.each(['projectId', 'evaluatorCode', 'evaluatorVersionId', 'runId', 'attemptId', 'memberId', 'rowEvaluationId', 'rowId', 'rowNumber'] as const)(
    'rejects a foreign selection %s', key => {
      const raw = attemptExchange(); Object.assign(raw.selection, { [key]: key === 'rowNumber' ? 2 : exchangeId(99) });
      expect(() => parseEvaluatorAttemptExchange(raw, exchangeContext())).toThrow('EVALUATOR_ATTEMPT_EXCHANGE_INVALID');
    });
  it.each(['source', 'physicalExchangeId', 'taskType', 'subjectCount', 'contractVersion'] as const)('rejects foreign top coordinate %s', key => {
    const raw = { ...attemptExchange(), [key]: key === 'subjectCount' ? 8 : 'foreign' };
    expect(() => parseEvaluatorAttemptExchange(raw, exchangeContext())).toThrow();
  });
  it('rejects a context for another version or evaluator even when selection itself matches', () => {
    const context = exchangeContext(); context.subject.evaluatorCode = 'OTHER_CHECK';
    expect(() => parseEvaluatorAttemptExchange(attemptExchange(context), context)).toThrow();
  });
  it.each(['unknown-tokens', 'legacy-manifest', 'missing-response'] as const)('preserves legitimate %s without current defaults', kind => {
    const raw = attemptExchange();
    if (kind === 'unknown-tokens') Object.assign(raw.usage!, { tokenUsageConfirmed: false, inputTokens: null, outputTokens: null });
    if (kind === 'legacy-manifest') raw.metadata!.inferenceManifest = null;
    if (kind === 'missing-response') raw.response = { state: 'UNAVAILABLE', text: null, unavailableReason: 'PROVIDER_RESPONSE_NOT_CAPTURED' };
    expect(parseEvaluatorAttemptExchange(raw, exchangeContext())).toEqual(raw);
  });
  it.each([
    ['PENDING', 'TRACE_NOT_YET_PERSISTED'], ['UNAVAILABLE', 'TRACE_NOT_PERSISTED'], ['UNAVAILABLE', 'TRACE_SOURCE_UNAVAILABLE'],
    ['EXPIRED', 'TRACE_RETENTION_EXPIRED'], ['DELETED', 'TRACE_SOURCE_DELETED'],
  ] as const)('allows %s/%s only without content or metadata', (state, unavailableReason) => {
    const raw = attemptExchange(); raw.request = raw.response = { state, unavailableReason, text: null };
    raw.metadata = null; raw.usage = null; if (state === 'PENDING') raw.attemptStatus = 'RUNNING';
    expect(parseEvaluatorAttemptExchange(raw, exchangeContext())).toEqual(raw);
    raw.request = { ...raw.request, text: 'PRIVATE' }; expect(() => parseEvaluatorAttemptExchange(raw, exchangeContext())).toThrow();
  });
  it.each(['mixed-token-pair', 'unknown-token-zero', 'negative-token', 'fractional-token', 'mixed-timing-pair', 'mixed-lifecycle-pair',
    'short-total', 'untrusted-reason', 'empty-saved', 'oversize', 'missing-metadata', 'saved-with-reason', 'response-without-request',
    'wrong-model', 'wrong-task', 'wrong-manifest', 'wrong-digest', 'default-revision', 'enabled-tools', 'bad-temperature', 'bad-top-p',
    'bad-repeat-penalty', 'bad-expiry'] as const)('fails closed for %s', kind => {
    const raw = attemptExchange();
    switch (kind) {
      case 'mixed-token-pair': raw.usage!.outputTokens = null; break;
      case 'unknown-token-zero': raw.usage!.tokenUsageConfirmed = false; break;
      case 'negative-token': raw.usage!.inputTokens = -1; break;
      case 'fractional-token': raw.usage!.inputTokens = 0.1; break;
      case 'mixed-timing-pair': raw.usage!.inputProcessingNanos = null; break;
      case 'mixed-lifecycle-pair': raw.usage!.providerLoadDurationNanos = null; break;
      case 'short-total': raw.usage!.providerTotalDurationNanos = 1; break;
      case 'untrusted-reason': raw.response = { state: 'UNAVAILABLE', text: null, unavailableReason: 'PRIVATE error body' }; break;
      case 'empty-saved': raw.request.text = ''; break;
      case 'oversize': raw.response.text = 'x'.repeat(1_048_577); break;
      case 'missing-metadata': raw.metadata = null; break;
      case 'saved-with-reason': raw.request.unavailableReason = 'BAD'; break;
      case 'response-without-request': raw.request = { state: 'PENDING', text: null, unavailableReason: 'TRACE_NOT_YET_PERSISTED' }; break;
      case 'wrong-model': raw.metadata!.inferenceManifest!.modelName = 'current-model'; break;
      case 'wrong-task': raw.metadata!.inferenceManifest!.taskType = 'CLAIM_EXTRACT'; break;
      case 'wrong-manifest': raw.metadata!.inferenceManifest!.manifestVersion = 'unknown-v2'; break;
      case 'wrong-digest': raw.metadata!.inferenceManifest!.manifestDigest = 'not-a-digest'; break;
      case 'default-revision': raw.metadata!.inferenceManifest!.projectDefaultModelRevision = exchangeId(99); break;
      case 'enabled-tools': Object.assign(raw.metadata!.inferenceManifest!, { toolsEnabled: true }); break;
      case 'bad-temperature': raw.metadata!.inferenceManifest!.options.temperature = Infinity; break;
      case 'bad-top-p': raw.metadata!.inferenceManifest!.options.topP = 2; break;
      case 'bad-repeat-penalty': raw.metadata!.inferenceManifest!.options.repeatPenalty = 0; break;
      case 'bad-expiry': raw.expiresAt = 'not-a-date'; break;
    }
    expect(() => parseEvaluatorAttemptExchange(raw, exchangeContext())).toThrow('EVALUATOR_ATTEMPT_EXCHANGE_INVALID');
  });
});
describe('exact read transport', () => {
  it.each(['PROFILE', 'EVALUATOR_TEST'] as const)('uses only the %s GET endpoint and consumes abort', async source => {
    const context = exchangeContext(source), signal = new AbortController().signal;
    const fetcher = vi.fn().mockResolvedValue(new Response(JSON.stringify(attemptExchange(context)), { status: 200 }));
    vi.stubGlobal('fetch', fetcher); await readEvaluatorAttemptExchange(context, signal);
    const [url, options] = fetcher.mock.calls[0];
    expect(url).toBe(`/api/v1/projects/${context.projectId}/push-evaluators/CHECK_A/${source === 'PROFILE' ? 'executions' : 'versions/' + context.evaluatorVersionId + '/test-runs'}/${context.runId}/attempts/${context.attemptId}/members/row%3A1.member/exchange`);
    expect(options).toMatchObject({ signal, method: 'GET', credentials: 'same-origin', cache: 'no-store' }); expect(options.body).toBeUndefined();
  });
  it('does not read or expose an HTTP error body', async () => {
    const json = vi.fn().mockResolvedValue({ private: 'SECRET' }); vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 403, json }));
    await expect(readEvaluatorAttemptExchange(exchangeContext())).rejects.toMatchObject({ status: 403 }); expect(json).not.toHaveBeenCalled();
  });
  it('scrubs malformed JSON parse errors', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: true, json: () => { throw new Error('SECRET provider text'); } }));
    await expect(readEvaluatorAttemptExchange(exchangeContext())).rejects.toThrow('EVALUATOR_ATTEMPT_EXCHANGE_INVALID');
  });
  it('rejects unsafe route input before any request', async () => {
    const fetcher = vi.fn(); vi.stubGlobal('fetch', fetcher);
    await expect(readEvaluatorAttemptExchange({ ...exchangeContext(), evaluatorCode: '../OTHER' })).rejects.toThrow(); expect(fetcher).not.toHaveBeenCalled();
  });
});
