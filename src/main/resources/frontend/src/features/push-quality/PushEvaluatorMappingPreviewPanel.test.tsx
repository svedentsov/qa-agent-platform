import React from 'react';
import { act, cleanup, fireEvent, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { keepPreviousData } from '@tanstack/react-query';
import { useUserStore } from '../../state/useUserStore';
import { PushEvaluatorMappingPreviewPanel } from './PushEvaluatorMappingPreviewPanel';
import { getPushEvaluatorUsages } from './pushEvaluatorApi';
import * as api from './pushEvaluatorMappingApi';
import type { PushEvaluatorMappingPreviewV1, PushEvaluatorUsageV1 } from './pushQualityAuditApiContract.generated';
import { createPushQualityTestClient, PushQualityTestProviders, renderPushQualityTest } from './pushQualityTestHarness';

vi.mock('./pushEvaluatorApi', async original => ({ ...await original<typeof import('./pushEvaluatorApi')>(), getPushEvaluatorUsages: vi.fn() }));
vi.mock('./pushEvaluatorMappingApi', async original => ({ ...await original<typeof api>(),
  listMappingDatasets: vi.fn(), listMappingRevisions: vi.fn(), listMappingSourceItems: vi.fn(), previewEvaluatorMapping: vi.fn() }));
const id = (n: number) => `11111111-1111-4111-8111-${String(n).padStart(12, '0')}`;
const props = { projectId: id(1), evaluatorCode: 'CHECK_A', evaluatorVersionId: id(2), profileId: id(3), profileVersion: '17',
  datasetId: id(4), revisionId: id(5), active: true, dirty: false, onContextChange: vi.fn(), onClose: vi.fn() };
const row = (ordinal: number) => ({ itemId: id(100 + ordinal), ordinal, itemRevision: 2 });
const dataset = { id: props.datasetId, projectId: props.projectId, name: 'Регрессионный набор', purpose: 'REGRESSION' as const, status: 'ACTIVE' as const };
const revision = { id: props.revisionId, projectId: props.projectId, datasetId: props.datasetId, purpose: 'REGRESSION' as const,
  revisionNumber: 3, datasetRevision: 8, itemCount: 26, contentSha256: 'd'.repeat(64), createdAt: '', createdBy: 'author' };
const usage: PushEvaluatorUsageV1 = {
  projectId: props.projectId, evaluatorCode: props.evaluatorCode, policyVersion: 'policy-v1',
  summary: { available: true, publishedProfileCount: 1, activeDraftCount: 0, defaultProfileCount: 0, historicalPublishedProfileCount: 0, resolutionMode: 'EXPLICIT', reasonCode: 'AVAILABLE' },
  rows: [{ kind: 'PUBLISHED', profileId: props.profileId, profileFamilyId: id(6), draftId: null, version: 17, profileName: 'Точная публикация',
    defaultProfile: false, resolutionMode: 'EXPLICIT', href: '/', declaredEvaluatorVersionId: props.evaluatorVersionId,
    evaluatorVersionId: props.evaluatorVersionId, evaluatorVersion: 2, bindingMode: 'PINNED', resolutionSource: 'EVALUATOR_PUBLICATION',
    resolutionReasonCode: 'AVAILABLE', draftRevision: null, profileFingerprint: null, definitionDigest: null, promptDigest: null }],
};
const preview = (): PushEvaluatorMappingPreviewV1 => ({
  schemaVersion: 'push-evaluator-input-mapping-preview-v1', projectId: props.projectId, evaluatorCode: props.evaluatorCode,
  evaluatorVersionId: props.evaluatorVersionId, evaluatorVersion: 2,
  context: { profileId: props.profileId, profileFamilyId: id(6), profileVersion: 17, profileFingerprint: 'a'.repeat(64),
    publicationId: id(7), executionPlanDigest: 'b'.repeat(64), evaluatorDefinitionDigest: 'c'.repeat(64) },
  dataset: { datasetId: props.datasetId, revisionId: props.revisionId, revisionNumber: 3, purpose: 'REGRESSION' },
  inputResolutionVersion: 'resolver-v1', sourceMaterializationVersion: 'source-v1', maxValueCodePoints: 2048,
  rows: [{ ...row(1), sourceState: 'READY', sourceReasonCode: null, inputInvocationState: 'CALLABLE', applicability: 'APPLICABLE',
    inputs: [{ name: 'title', source: 'TITLE', required: true, sourceState: 'VALUE', sourceStateReason: 'VALUE',
      resolutionState: 'RESOLVED', reason: 'RESOLVED', valueVisibility: 'AVAILABLE', valuePreview: 'PRIVATE_MAPPING_SENTINEL', reference: null }], conditions: [] }],
  observedAt: '2026-09-06T12:00:00Z', providerCallMade: false, readinessEvidenceCreated: false,
});
const authorize = (permissions = ['PUSH_QUALITY_PROFILE_READ'], stamp = 'read') => useUserStore.getState().setAuthenticatedUser({
  id: 'reader', name: 'Reader', email: '', initials: 'R', permissions, authorizationStamp: stamp });
beforeEach(() => {
  vi.clearAllMocks(); authorize();
  vi.mocked(getPushEvaluatorUsages).mockResolvedValue(usage);
  vi.mocked(api.listMappingDatasets).mockResolvedValue([dataset]);
  vi.mocked(api.listMappingRevisions).mockResolvedValue([revision]);
  vi.mocked(api.listMappingSourceItems).mockImplementation(async (_, __, ___, cursor) => ({
    projectId: props.projectId, dataset: preview().dataset, afterOrdinal: cursor, limit: 25,
    nextAfterOrdinal: cursor === 0 ? 25 : null,
    items: cursor === 0 ? Array.from({ length: 25 }, (_, i) => row(i + 1)) : [row(26)],
  }));
  vi.mocked(api.previewEvaluatorMapping).mockResolvedValue(preview());
});
afterEach(cleanup);
const choose = async (n = 1) => fireEvent.click(await screen.findByRole('checkbox', { name: `Строка ${n}`, exact: true }));
const run = () => fireEvent.click(screen.getByRole('button', { name: 'Показать подстановку' }));

it('is fully lazy when inactive or denied', () => {
  renderPushQualityTest(<PushEvaluatorMappingPreviewPanel {...props} active={false} />);
  expect(api.listMappingDatasets).not.toHaveBeenCalled(); expect(getPushEvaluatorUsages).not.toHaveBeenCalled();
  cleanup(); authorize([]);
  renderPushQualityTest(<PushEvaluatorMappingPreviewPanel {...props} />);
  expect(screen.getByText('Нет доступа к подстановке')).toBeTruthy(); expect(api.listMappingDatasets).not.toHaveBeenCalled();
});

it('requires explicit publication and rows, never defaults to current binding or first item', async () => {
  renderPushQualityTest(<PushEvaluatorMappingPreviewPanel {...props} profileId="" profileVersion="" />);
  await screen.findByRole('option', { name: 'v17 · Точная публикация' });
  expect(api.listMappingSourceItems).not.toHaveBeenCalled(); expect(api.previewEvaluatorMapping).not.toHaveBeenCalled();
  fireEvent.change(screen.getByLabelText('Опубликованный профиль и версия'), { target: { value: `${props.profileId}:17` } });
  expect(props.onContextChange).toHaveBeenCalledWith({ contractProfileId: props.profileId, contractProfileVersion: '17' });
});

it('keeps private values out of cache and URL and requires an explicit preview', async () => {
  const { queryClient } = renderPushQualityTest(<PushEvaluatorMappingPreviewPanel {...props} dirty />);
  await screen.findByRole('checkbox', { name: 'Строка 1', exact: true });
  expect(screen.getByRole('button', { name: 'Показать подстановку' })).toHaveProperty('disabled', true);
  expect(screen.getByText(/В редакторе есть несохранённые изменения/)).toBeTruthy();
  await choose(); expect(api.previewEvaluatorMapping).not.toHaveBeenCalled(); run();
  await screen.findByText('PRIVATE_MAPPING_SENTINEL');
  expect(screen.getByText('Входные данные готовы')).toBeTruthy();
  expect(api.previewEvaluatorMapping).toHaveBeenCalledWith(props.projectId, props.evaluatorCode, props.evaluatorVersionId,
    { profileId: props.profileId, profileVersion: 17, datasetId: props.datasetId, datasetRevisionId: props.revisionId, itemIds: [row(1).itemId] }, expect.any(AbortSignal));
  expect(JSON.stringify(queryClient.getQueryCache().getAll().map(query => query.state.data))).not.toContain('PRIVATE_MAPPING_SENTINEL');
  expect(window.location.href).not.toContain('PRIVATE_MAPPING_SENTINEL');
  fireEvent.click(screen.getByRole('button', { name: 'Скрыть результат' }));
  expect(screen.queryByText('PRIVATE_MAPPING_SENTINEL')).toBeNull();
});

it('preserves selection across cursor pages and enforces the ten-row limit', async () => {
  renderPushQualityTest(<PushEvaluatorMappingPreviewPanel {...props} />);
  for (let i = 1; i <= 9; i++) await choose(i);
  fireEvent.click(screen.getByRole('button', { name: 'Следующие строки' }));
  await choose(26);
  expect(screen.getByText('Выбрано 10 из 10')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Предыдущие строки' }));
  expect(await screen.findByRole('checkbox', { name: 'Строка 10', exact: true })).toHaveProperty('disabled', true);
  expect(screen.getByRole('checkbox', { name: 'Строка 1', exact: true })).toHaveProperty('checked', true);
  fireEvent.click(screen.getByRole('button', { name: 'Убрать строку 26' }));
  expect(screen.getByRole('checkbox', { name: 'Строка 10', exact: true })).toHaveProperty('disabled', false);
});

it.each(['selection', 'cancel', 'close', 'permission', 'stamp', 'version', 'profile', 'revision'])('aborts private request and discards late values on %s change', async change => {
  let resolve!: (value: PushEvaluatorMappingPreviewV1) => void;
  vi.mocked(api.previewEvaluatorMapping).mockImplementation(() => new Promise(done => { resolve = done; }));
  const queryClient = createPushQualityTestClient({ defaultOptions: { queries: { placeholderData: keepPreviousData } } });
  const view = renderPushQualityTest(<PushEvaluatorMappingPreviewPanel {...props} />, queryClient);
  await choose(); run();
  const signal = vi.mocked(api.previewEvaluatorMapping).mock.calls[0][4];
  if (change === 'selection') await choose(2);
  else if (change === 'cancel') fireEvent.click(screen.getByRole('button', { name: 'Отменить предпросмотр' }));
  else if (change === 'permission') act(() => authorize([], 'revoked'));
  else if (change === 'stamp') act(() => authorize(undefined, 'new-session'));
  else view.rerender(<PushQualityTestProviders client={queryClient}><PushEvaluatorMappingPreviewPanel {...props}
    {...(change === 'close' ? { active: false } : change === 'version' ? { evaluatorVersionId: id(99) }
      : change === 'profile' ? { profileVersion: '18' } : { revisionId: id(99) })} /></PushQualityTestProviders>);
  expect(signal.aborted).toBe(true);
  await act(async () => resolve(preview()));
  expect(screen.queryByText('PRIVATE_MAPPING_SENTINEL')).toBeNull();
});

it('clears a displayed value synchronously when permissions change', async () => {
  renderPushQualityTest(<PushEvaluatorMappingPreviewPanel {...props} />); await choose(); run(); await screen.findByText('PRIVATE_MAPPING_SENTINEL');
  act(() => authorize([], 'revoked'));
  expect(screen.queryByText('PRIVATE_MAPPING_SENTINEL')).toBeNull();
});

it('renders truncation, absent values and unavailable reference counts distinctly', async () => {
  const data = preview();
  data.rows[0].inputs[0].valueVisibility = 'TRUNCATED';
  data.rows[0].inputs.push({ ...data.rows[0].inputs[0], name: 'insight', source: 'INSIGHT_TITLE', sourceState: 'MISSING',
    resolutionState: 'OMITTED_OPTIONAL', required: false, valueVisibility: 'OMITTED', valuePreview: null });
  data.rows[0].inputs.push({ ...data.rows[0].inputs[0], name: 'reference', source: 'PROJECT_REFERENCE', sourceState: 'UNAVAILABLE',
    resolutionState: 'UNAVAILABLE_SOURCE', valueVisibility: 'REFERENCE_METADATA_ONLY', valuePreview: null,
    reference: { type: 'STOP_WORDS', versionId: id(30), selectedEntryIds: [], state: 'UNAVAILABLE', contentDigest: null, sourceEntryCount: null, selectedEntryCount: null } });
  vi.mocked(api.previewEvaluatorMapping).mockResolvedValue(data);
  renderPushQualityTest(<PushEvaluatorMappingPreviewPanel {...props} />); await choose(); run();
  await screen.findByText('PRIVATE_MAPPING_SENTINEL');
  expect(screen.getByText(/Показаны первые 2048 символов/)).toBeTruthy();
  expect(screen.getByText('Поле отсутствует')).toBeTruthy(); expect(screen.getByText('Не передаётся')).toBeTruthy();
  expect(screen.getByText('Выбранных записей: не установлено')).toBeTruthy();
});

it('shows safe errors and permits explicit retry without retaining the previous result', async () => {
  renderPushQualityTest(<PushEvaluatorMappingPreviewPanel {...props} />); await choose(); run(); await screen.findByText('PRIVATE_MAPPING_SENTINEL');
  vi.mocked(api.previewEvaluatorMapping).mockRejectedValueOnce(new Error('PRIVATE_ERROR_SENTINEL'));
  run(); await screen.findByRole('alert');
  expect(screen.queryByText('PRIVATE_MAPPING_SENTINEL')).toBeNull(); expect(screen.queryByText('PRIVATE_ERROR_SENTINEL')).toBeNull();
  run(); await screen.findByText('PRIVATE_MAPPING_SENTINEL');
});

it('does not substitute unpublished, unbound or different evaluator versions', async () => {
  vi.mocked(getPushEvaluatorUsages).mockResolvedValue({ ...usage, rows: [{ ...usage.rows[0], evaluatorVersionId: id(99) }] });
  renderPushQualityTest(<PushEvaluatorMappingPreviewPanel {...props} />);
  await screen.findByText('Нет публикаций с этой версией проверки');
  expect(api.listMappingSourceItems).not.toHaveBeenCalled();
});
