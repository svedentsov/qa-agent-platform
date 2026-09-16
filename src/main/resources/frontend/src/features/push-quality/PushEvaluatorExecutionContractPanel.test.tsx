import React from 'react';
import { act, cleanup, fireEvent, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { keepPreviousData } from '@tanstack/react-query';
import { useUserStore } from '../../state/useUserStore';
import { PushEvaluatorExecutionContractPanel } from './PushEvaluatorExecutionContractPanel';
import * as api from './pushEvaluatorApi';
import type { PushEvaluatorExecutionContractV1, PushEvaluatorUsageV1 } from './pushEvaluatorApi';
import { createPushQualityTestClient, PushQualityTestProviders, renderPushQualityTest } from './pushQualityTestHarness';

vi.mock('./pushEvaluatorApi', async original => ({ ...await original<typeof api>(),
  getPushEvaluatorUsages: vi.fn(), getPushEvaluatorExecutionContract: vi.fn() }));
const projectId = '11111111-1111-4111-8111-111111111111';
const profileId = '22222222-2222-4222-8222-222222222222';
const evaluatorVersionId = '33333333-3333-4333-8333-333333333333';
const evaluatorCode = 'CHECK_A';
const runtime = { configurationVersion: 'runtime-v1', mechanism: 'LLM' as const,
  inputs: [{ name: 'title', source: 'TITLE' as const, required: true }],
  output: { schemaVersion: 'configurable-evaluator-v1' as const, evidenceRequired: true, allowedOutcomes: ['COMPLIANT' as const] },
  failureAction: 'MARK_FAILED' as const };
const fixture = (changes: Partial<PushEvaluatorExecutionContractV1> = {}): PushEvaluatorExecutionContractV1 => ({
  contractVersion: 'push-evaluator-execution-contract-v1', kind: 'CURRENT_DEPENDENCY_PREVIEW', status: 'RESOLVED',
  projectId, evaluatorCode, evaluatorVersionId, evaluatorVersion: 2,
  context: { source: 'EVALUATOR_PUBLICATION', profileId, profileFamilyId: profileId, profileVersion: 17,
    profileFingerprint: 'a'.repeat(64), publicationId: '44444444-4444-4444-8444-444444444444',
    snapshotId: null, publicationVersion: 'pub-v1', executionPlanDigest: 'b'.repeat(64), frozenBindingDigest: 'c'.repeat(64), unavailableReason: null },
  saved: { contentDigest: 'd'.repeat(64), promptDigest: 'e'.repeat(64), runtimeConfiguration: runtime,
    configuredModelBinding: { mode: 'PROJECT_DEFAULT', bindingVersion: 'binding-v1' }, modelConfiguration: { temperature: 0.15, maxOutputTokens: 4096 } },
  effectiveRuntimeConfiguration: runtime,
  resolvedInference: { manifestVersion: 'manifest-v1', runtimePolicyVersion: 'policy-v1', taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
    provider: 'OLLAMA', modelName: 'gpt-oss:20b', modelSource: 'PINNED_RUNTIME_POLICY', projectDefaultModelRevision: null,
    projectDefaultModelRevisionStatus: 'NOT_USED_BY_PINNED_RUNTIME', maxOutputTokens: 4096,
    options: { temperature: 0.15, seed: 7, numContextTokens: 131072, topP: 1, topK: 40, minP: 0, repeatPenalty: 1, reasoningLevel: 'LOW' },
    providerTimeoutPolicyMillis: 90000, structuredOutputMode: 'JSON_SCHEMA', toolsEnabled: false, streamEnabled: false, manifestDigest: 'f'.repeat(64) },
  currentTransport: { configurationVersion: 'transport-v1', responseTimeoutMillis: 180000, connectTimeoutMillis: 10000, maxResponseBytes: 262144 },
  modelObservation: { state: 'AVAILABLE', capabilityProfileVersion: 'cap-v1', runtimeFingerprint: '1'.repeat(64), reasonCodes: [] },
  references: [], runtimeContracts: { inputResolutionVersion: 'inputs-v1' },
  dependenciesFingerprintVersion: 'push-evaluator-configuration-dependencies-v1', dependenciesFingerprint: '2'.repeat(64),
  blockers: [], observedAt: '2026-09-06T12:00:00Z', providerCallMade: false, readinessEvidenceCreated: false, ...changes,
});
const usages: PushEvaluatorUsageV1 = { projectId, evaluatorCode, policyVersion: 'policy-v1',
  summary: { available: true, publishedProfileCount: 1, activeDraftCount: 0, defaultProfileCount: 0, historicalPublishedProfileCount: 0,
    resolutionMode: 'EXPLICIT', reasonCode: 'AVAILABLE' },
  rows: [{ kind: 'PUBLISHED', profileFamilyId: profileId, profileId, draftId: null, version: 17, profileName: 'Точная публикация',
    defaultProfile: false, resolutionMode: 'EXPLICIT', href: '/', declaredEvaluatorVersionId: evaluatorVersionId,
    evaluatorVersionId, evaluatorVersion: 2, bindingMode: 'PINNED', resolutionSource: 'EVALUATOR_PUBLICATION', resolutionReasonCode: 'AVAILABLE',
    draftRevision: null, profileFingerprint: null, definitionDigest: null, promptDigest: null }],
};
const props = { projectId, evaluatorCode, evaluatorVersionId, profileId, profileVersion: '17', active: true, onContextChange: vi.fn(), onClose: vi.fn() };
const permissions = (...values: string[]) => useUserStore.getState().setAuthenticatedUser({
  id: 'contract-reader', name: 'Reader', email: '', initials: 'R', permissions: values, authorizationStamp: values.join(':') });
beforeEach(() => {
  vi.clearAllMocks(); permissions('PUSH_QUALITY_PROFILE_READ');
  vi.mocked(api.getPushEvaluatorUsages).mockResolvedValue(usages);
  vi.mocked(api.getPushEvaluatorExecutionContract).mockResolvedValue(fixture());
});
afterEach(() => { cleanup(); useUserStore.getState().markAnonymous(null); });

describe('exact current execution configuration', () => {
  it('does not fetch a closed panel or a trace-only reader', async () => {
    const client = createPushQualityTestClient();
    const view = renderPushQualityTest(<PushEvaluatorExecutionContractPanel {...props} active={false} />, client);
    await act(async () => {});
    expect(api.getPushEvaluatorUsages).not.toHaveBeenCalled();
    expect(api.getPushEvaluatorExecutionContract).not.toHaveBeenCalled();
    act(() => permissions('PUSH_QUALITY_LLM_TRACE_READ'));
    view.rerender(<PushQualityTestProviders client={client}><PushEvaluatorExecutionContractPanel {...props} /></PushQualityTestProviders>);
    expect(screen.getByText('Нет доступа к контракту')).toBeTruthy();
    expect(api.getPushEvaluatorExecutionContract).not.toHaveBeenCalled();
  });

  it('does not auto-select even one exact publication', async () => {
    renderPushQualityTest(<PushEvaluatorExecutionContractPanel {...props} profileId="" profileVersion="" />);
    await screen.findByRole('option', { name: 'Точная публикация · профиль v17' });
    expect(api.getPushEvaluatorExecutionContract).not.toHaveBeenCalled();
    fireEvent.change(screen.getByLabelText('Опубликованный профиль и версия'), { target: { value: `${profileId}:17` } });
    expect(props.onContextChange).toHaveBeenCalledWith(profileId, '17');
  });

  it('shows saved versus actual options, distinguishing profile and evaluator versions', async () => {
    renderPushQualityTest(<PushEvaluatorExecutionContractPanel {...props} />);
    await screen.findByText('Зависимости разрешены');
    expect(screen.getByText('Профиль v17 · проверка v2')).toBeTruthy();
    expect(screen.getByText('OLLAMA · gpt-oss:20b')).toBeTruthy();
    expect(screen.getByText('90 с · политика')).toBeTruthy();
    expect(screen.getByText('180 с · фактическое')).toBeTruthy();
    expect(screen.getByText(/не история вызова и не подтверждение качества/)).toBeTruthy();
    expect(api.getPushEvaluatorExecutionContract).toHaveBeenCalledWith(projectId, evaluatorCode, evaluatorVersionId, profileId, 17);
  });

  it('resolves a direct link even when the publication list is unavailable', async () => {
    vi.mocked(api.getPushEvaluatorUsages).mockRejectedValue(new Error('unavailable'));
    renderPushQualityTest(<PushEvaluatorExecutionContractPanel {...props} />);
    await screen.findByText('Зависимости разрешены');
    expect(screen.getByText(/Точная ссылка проверяется сервером/)).toBeTruthy();
  });

  it('rejects another context and never renders its cached facts', async () => {
    vi.mocked(api.getPushEvaluatorExecutionContract).mockResolvedValue(fixture({ projectId: 'foreign' }));
    renderPushQualityTest(<PushEvaluatorExecutionContractPanel {...props} />);
    await screen.findByText('Контракт исполнения недоступен');
    expect(screen.queryByText('OLLAMA · gpt-oss:20b')).toBeNull();
  });

  it('keeps unknown distinct from zero and snapshot-only distinct from executable publication', async () => {
    vi.mocked(api.getPushEvaluatorExecutionContract).mockResolvedValue(fixture({ status: 'PARTIAL', resolvedInference: null, currentTransport: null,
      dependenciesFingerprint: null, blockers: ['PROFILE_SNAPSHOT_EXECUTION_LINEAGE_UNAVAILABLE'],
      context: { ...fixture().context, source: 'PROFILE_SNAPSHOT', publicationId: null },
      references: [{ type: 'BRAND_DICTIONARY', versionId: evaluatorVersionId, selectedEntryIds: [], state: 'UNAVAILABLE',
        contentDigest: null, sourceEntryCount: null, selectedEntryCount: null, reasonCode: 'REFERENCE_VERSION_UNAVAILABLE' }] }));
    renderPushQualityTest(<PushEvaluatorExecutionContractPanel {...props} />);
    await screen.findByText('Конфигурация неполная');
    expect(screen.getByText(/Сохранён снимок профиля/)).toBeTruthy();
    expect(screen.getByText(/Содержимое недоступно; количество не установлено/)).toBeTruthy();
    expect(screen.queryByText('Выбрано записей: 0 из 0')).toBeNull();
  });

  it('overrides application keepPreviousData on exact-context transitions', async () => {
    const client = createPushQualityTestClient();
    client.setDefaultOptions({ queries: { retry: false, placeholderData: keepPreviousData } });
    const view = renderPushQualityTest(<PushEvaluatorExecutionContractPanel {...props} />, client);
    await screen.findByText('OLLAMA · gpt-oss:20b');
    vi.mocked(api.getPushEvaluatorExecutionContract).mockImplementation(() => new Promise(() => {}));
    view.rerender(<PushQualityTestProviders client={client}><PushEvaluatorExecutionContractPanel {...props}
      profileId="22222222-2222-4222-8222-222222222223" /></PushQualityTestProviders>);
    await screen.findByText('Сверяем зависимости публикации');
    expect(screen.queryByText('OLLAMA · gpt-oss:20b')).toBeNull();
  });

  it('revoking PROFILE_READ immediately hides existing data', async () => {
    renderPushQualityTest(<PushEvaluatorExecutionContractPanel {...props} />);
    await screen.findByText('OLLAMA · gpt-oss:20b');
    act(() => permissions('PUSH_QUALITY_LLM_TRACE_READ'));
    expect(screen.getByText('Нет доступа к контракту')).toBeTruthy();
    expect(screen.queryByText('OLLAMA · gpt-oss:20b')).toBeNull();
  });

  it('does not send malformed exact profile coordinates', async () => {
    renderPushQualityTest(<PushEvaluatorExecutionContractPanel {...props} profileVersion="17.5" />);
    await screen.findByText('Некорректная ссылка на публикацию');
    await waitFor(() => expect(api.getPushEvaluatorUsages).toHaveBeenCalled());
    expect(api.getPushEvaluatorExecutionContract).not.toHaveBeenCalled();
  });
});
