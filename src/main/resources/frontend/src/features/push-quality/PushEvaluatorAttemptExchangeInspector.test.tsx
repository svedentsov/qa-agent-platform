import React from 'react';
import { act, cleanup, fireEvent, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useUserStore } from '../../state/useUserStore';
import { PushEvaluatorAttemptExchangeInspector } from './PushEvaluatorAttemptExchangeInspector';
import * as api from './pushEvaluatorAttemptExchangeApi';
import { attemptExchange, exchangeContext, exchangeId } from './pushEvaluatorAttemptExchangeFixtures.testSupport';
import { createPushQualityTestClient, PushQualityTestProviders, renderPushQualityTest } from './pushQualityTestHarness';
vi.mock('./pushEvaluatorAttemptExchangeApi', async original => ({ ...await original<typeof api>(), readEvaluatorAttemptExchange: vi.fn() }));
const permissions = (trace = true, stamp = 'one') => useUserStore.getState().setAuthenticatedUser({
  id: 'exchange-reader', name: 'Reader', email: 'reader@example.invalid', initials: 'R', authorizationStamp: stamp,
  permissions: ['PUSH_QUALITY_PROFILE_READ', ...(trace ? ['PUSH_QUALITY_LLM_TRACE_READ'] : [])],
});
const props = () => ({ context: exchangeContext(), authScope: ['exchange-reader', 'one'], enabled: true });
const open = async () => { fireEvent.click(await screen.findByRole('button', { name: 'Показать запрос и ответ', exact: true })); };
beforeEach(() => { vi.clearAllMocks(); permissions(); window.localStorage.clear(); vi.mocked(api.readEvaluatorAttemptExchange).mockImplementation(async context => attemptExchange(context)); });
afterEach(() => { cleanup(); useUserStore.getState().markAnonymous(null); vi.useRealTimers(); });
describe('explicit exact exchange disclosure', () => {
  it.each(['PROFILE', 'EVALUATOR_TEST'] as const)('loads %s only after the button and discards its cache on close', async source => {
    const p = props(); p.context.source = source; const { queryClient } = renderPushQualityTest(<PushEvaluatorAttemptExchangeInspector {...p} />);
    expect(api.readEvaluatorAttemptExchange).not.toHaveBeenCalled(); await open();
    expect(await screen.findByText('REQUEST_A')).toBeTruthy(); expect(screen.getByText('RESPONSE_A')).toBeTruthy();
    expect(api.readEvaluatorAttemptExchange).toHaveBeenCalledWith(p.context, expect.any(AbortSignal));
    expect(screen.getByText(/участников: 2/)).toBeTruthy(); expect(screen.getByText('120 / 0')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Скрыть запрос и ответ' })); expect(screen.queryByText('REQUEST_A')).toBeNull();
    expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Показать запрос и ответ' }));
    await waitFor(() => expect(queryClient.getQueryCache().findAll({ queryKey: ['push-evaluator-attempt-exchange'] })).toHaveLength(0));
    await open(); expect(await screen.findByText('REQUEST_A')).toBeTruthy(); expect(api.readEvaluatorAttemptExchange).toHaveBeenCalledTimes(2);
  });
  it('requires both permissions and leaves the result outside this boundary untouched', async () => {
    permissions(false); renderPushQualityTest(<PushEvaluatorAttemptExchangeInspector {...props()} />);
    expect(screen.queryByRole('button')).toBeNull(); expect(screen.getByText(/Сохранённый результат остаётся/)).toBeTruthy(); expect(api.readEvaluatorAttemptExchange).not.toHaveBeenCalled();
  });
  it('removes text synchronously on permission revocation, and regrant starts closed', async () => {
    renderPushQualityTest(<PushEvaluatorAttemptExchangeInspector {...props()} />); await open(); await screen.findByText('REQUEST_A');
    act(() => permissions(false)); expect(screen.queryByText('REQUEST_A')).toBeNull();
    act(() => permissions()); expect(screen.getByRole('button', { name: 'Показать запрос и ответ' }).getAttribute('aria-expanded')).toBe('false');
    expect(api.readEvaluatorAttemptExchange).toHaveBeenCalledTimes(1);
  });
  it.each(['project', 'version', 'source', 'attempt', 'member', 'authorization'] as const)('closes and isolates a changed %s identity', async dimension => {
    const p = props(), client = createPushQualityTestClient(); const rendered = renderPushQualityTest(<PushEvaluatorAttemptExchangeInspector {...p} />, client);
    await open(); await screen.findByText('REQUEST_A'); const next = structuredClone(p);
    if (dimension === 'project') next.context.projectId = exchangeId(11);
    if (dimension === 'version') next.context.evaluatorVersionId = next.context.subject.evaluatorVersionId = exchangeId(12);
    if (dimension === 'source') next.context.source = 'EVALUATOR_TEST';
    if (dimension === 'attempt') next.context.attemptId = exchangeId(13);
    if (dimension === 'member') next.context.subject.itemRef = 'row:2.member';
    if (dimension === 'authorization') next.authScope = ['exchange-reader', 'two'];
    rendered.rerender(<PushQualityTestProviders client={client}><PushEvaluatorAttemptExchangeInspector {...next} /></PushQualityTestProviders>);
    expect(screen.queryByText('REQUEST_A')).toBeNull(); expect(api.readEvaluatorAttemptExchange).toHaveBeenCalledTimes(1); await open();
    await screen.findByText('REQUEST_A'); expect(api.readEvaluatorAttemptExchange).toHaveBeenLastCalledWith(next.context, expect.any(AbortSignal));
  });
  it('aborts a pending GET when collapsed and never renders its late completion', async () => {
    let resolve!: (value: ReturnType<typeof attemptExchange>) => void; let signal: AbortSignal | undefined;
    vi.mocked(api.readEvaluatorAttemptExchange).mockImplementation((_context, received) => { signal = received; return new Promise(done => { resolve = done; }); });
    renderPushQualityTest(<PushEvaluatorAttemptExchangeInspector {...props()} />); await open(); await waitFor(() => expect(signal).toBeDefined());
    expect(screen.getByRole('status').textContent).toContain('Загружаются'); fireEvent.click(screen.getByRole('button', { name: 'Скрыть запрос и ответ' }));
    expect(signal?.aborted).toBe(true); await act(async () => resolve(attemptExchange())); expect(screen.queryByText('REQUEST_A')).toBeNull();
  });
  it('hides previous text during refresh and after a safe read error, then allows GET retry', async () => {
    renderPushQualityTest(<PushEvaluatorAttemptExchangeInspector {...props()} />); await open(); await screen.findByText('REQUEST_A');
    vi.mocked(api.readEvaluatorAttemptExchange).mockRejectedValueOnce(new Error('SECRET intermediary error'));
    fireEvent.click(screen.getByRole('button', { name: 'Обновить запрос и ответ' }));
    expect(screen.queryByText('REQUEST_A')).toBeNull(); expect(await screen.findByText('Запрос и ответ недоступны')).toBeTruthy();
    expect(screen.queryByText(/SECRET/)).toBeNull(); fireEvent.click(screen.getByRole('button', { name: 'Повторить чтение запроса и ответа' }));
    expect(await screen.findByText('REQUEST_A')).toBeTruthy();
  });
  it('removes retained text and the query at expiry without another model/read request', async () => {
    const raw = attemptExchange(); raw.expiresAt = new Date(Date.now() + 500).toISOString(); vi.mocked(api.readEvaluatorAttemptExchange).mockResolvedValue(raw);
    const { queryClient } = renderPushQualityTest(<PushEvaluatorAttemptExchangeInspector {...props()} />); await open(); await screen.findByText('REQUEST_A');
    expect(await screen.findByText(/Текст убран с экрана/, {}, { timeout: 1500 })).toBeTruthy(); expect(screen.queryByText('REQUEST_A')).toBeNull();
    await waitFor(() => expect(queryClient.getQueryCache().findAll({ queryKey: ['push-evaluator-attempt-exchange'] })).toHaveLength(0));
    expect(api.readEvaluatorAttemptExchange).toHaveBeenCalledTimes(1);
  });
  it('never paints a saved response already past its deadline', async () => {
    const raw = attemptExchange(); raw.expiresAt = '2000-01-01T00:00:00Z'; vi.mocked(api.readEvaluatorAttemptExchange).mockResolvedValue(raw);
    renderPushQualityTest(<PushEvaluatorAttemptExchangeInspector {...props()} />); await open();
    await screen.findByText(/Текст убран с экрана/); expect(screen.queryByText('REQUEST_A')).toBeNull();
  });
  it('keeps unknown usage, missing response and legacy metadata distinct from zero/current defaults', async () => {
    const raw = attemptExchange(); raw.response = { state: 'UNAVAILABLE', text: null, unavailableReason: 'PROVIDER_RESPONSE_NOT_CAPTURED' };
    Object.assign(raw.usage!, { tokenUsageConfirmed: false, inputTokens: null, outputTokens: null }); raw.metadata!.inferenceManifest = null;
    vi.mocked(api.readEvaluatorAttemptExchange).mockResolvedValue(raw); renderPushQualityTest(<PushEvaluatorAttemptExchangeInspector {...props()} />); await open();
    await screen.findByText('REQUEST_A'); expect(screen.getByText(/Ответ не сохранён или недоступен/)).toBeTruthy();
    expect(screen.getByText('Нет данных / Нет данных')).toBeTruthy(); expect(screen.queryByText('120 / 0')).toBeNull();
    expect(screen.getAllByText('Не зафиксировано').length).toBeGreaterThanOrEqual(6);
    expect(screen.queryByText('Не зафиксирована')).toBeNull();
    fireEvent.click(screen.getByText('Сохранённые параметры и связь вызова')); expect(screen.getByText(/Текущие настройки не подставляются/)).toBeTruthy();
    expect(screen.getByText(/HTTP-настройки этого вызова не сохранены/)).toBeTruthy();
  });
  it('shows the saved HTTP adapter settings without replacing them with current configuration', async () => {
    const raw = attemptExchange();
    raw.metadata!.transportSnapshot = { snapshotVersion: 'push-semantic-transport-snapshot-v1',
      configurationVersion: 'historical-http-v1', responseTimeoutNanos: 90_000_000_000,
      connectTimeoutMillis: 1234, maxResponseBytes: 1_048_576, snapshotDigest: 'b'.repeat(64) };
    vi.mocked(api.readEvaluatorAttemptExchange).mockResolvedValue(raw);
    renderPushQualityTest(<PushEvaluatorAttemptExchangeInspector {...props()} />); await open();
    await screen.findByText('REQUEST_A'); fireEvent.click(screen.getByText('Сохранённые параметры и связь вызова'));
    expect(screen.getByText('90 с')).toBeTruthy();
    expect(JSON.parse(screen.getByRole('region', { name: 'Сохранённый снимок HTTP-транспорта', exact: true }).textContent!))
      .toEqual(raw.metadata!.transportSnapshot);
  });
  it.each(['PROFILE', 'EVALUATOR_TEST'] as const)('separates requested, locally sent, and runtime-observed facts for %s without claiming provider application', async source => {
    const p = props(); p.context.source = source;
    const raw = attemptExchange(p.context);
    Object.assign(raw.metadata!.inferenceManifest!, {
      manifestVersion: 'push-semantic-resolved-inference-v2', modelSource: 'PROJECT_DEFAULT',
      projectDefaultModelRevision: 'project:6;evaluator:0', projectDefaultModelRevisionStatus: 'push-evaluator-llm-settings-v1',
      runtimeObservation: { observationVersion: 'ollama-runtime-observation-v1', runtimeVersion: '0.18.3',
        modelName: raw.metadata!.modelName, reportedManifestDigest: 'sha256:' + 'c'.repeat(64), modelFamily: 'synthetic',
        parameterSize: '14B', quantization: 'Q4', nativeContextTokens: 65_536, capabilities: ['completion'], fingerprint: 'd'.repeat(64) },
    });
    vi.mocked(api.readEvaluatorAttemptExchange).mockResolvedValue(raw);
    renderPushQualityTest(<PushEvaluatorAttemptExchangeInspector {...p} />); await open();
    await screen.findByText('REQUEST_A');
    expect(screen.getByText('Запрошенная модель')).toBeTruthy();
    expect(screen.getByText('Отправленная модель')).toBeTruthy();
    expect(screen.getByText('Наблюдавшаяся модель runtime')).toBeTruthy();
    expect(screen.getByText('Digest модели и параметров из manifest')).toBeTruthy();
    expect(screen.getByText(raw.metadata!.inferenceManifest!.manifestDigest)).toBeTruthy();
    expect(screen.getByText('Digest модели, сообщённый runtime')).toBeTruthy();
    expect(screen.getByText(raw.metadata!.inferenceManifest!.runtimeObservation!.reportedManifestDigest)).toBeTruthy();
    expect(screen.getByText(/не подтверждает, что провайдер применил температуру/i)).toBeTruthy();
    expect(screen.getByText(/не подтверждает применение провайдером температуры/i)).toBeTruthy();
  });
});
