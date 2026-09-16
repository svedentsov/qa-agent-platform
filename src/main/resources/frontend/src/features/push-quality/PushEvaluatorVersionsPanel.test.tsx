import { act, cleanup, fireEvent, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../../api';
import { evaluatorVersionDiffFields, PushEvaluatorVersionsPanel } from './PushEvaluatorVersionsPanel';
import type {
  PushGlobalEvaluatorDetailV1, PushGlobalEvaluatorEnvelope,
  PushGlobalEvaluatorVersionV1,
} from './pushGlobalEvaluatorApi';
import { createPushQualityTestClient, PushQualityTestProviders, renderPushQualityTest } from './pushQualityTestHarness';

const mocks = vi.hoisted(() => ({
  globalVersion: vi.fn(), projectVersion: vi.fn(), createVersion: vi.fn(),
  key: vi.fn(), confirm: vi.fn(), update: vi.fn(), activate: vi.fn(), moveLabel: vi.fn(),
  metadataHistory: vi.fn(),
}));
vi.mock('../../components/confirmation', () => ({ confirmAction: mocks.confirm }));
vi.mock('./pushEvaluatorMetadataHistoryApi', () => ({ getEvaluatorMetadataHistory: mocks.metadataHistory }));
vi.mock('./pushGlobalEvaluatorApi', async importOriginal => ({
  ...await importOriginal<typeof import('./pushGlobalEvaluatorApi')>(),
  getGlobalPushEvaluatorVersion: mocks.globalVersion,
  getProjectPushEvaluatorDefinitionVersion: mocks.projectVersion,
  createGlobalPushEvaluatorVersion: mocks.createVersion,
  createGlobalPushEvaluatorIdempotencyKey: mocks.key,
  updateGlobalPushEvaluator: mocks.update,
  activateGlobalPushEvaluator: mocks.activate,
  moveGlobalPushEvaluatorLabel: mocks.moveLabel,
}));

const CODE = 'CUSTOM_CHECK';
const PROJECT = 'project-1';
const V1 = 'version-one';
const V2 = 'version-two';
const V3 = 'version-three';

const version = (id = V1, overrides: Partial<PushGlobalEvaluatorVersionV1> = {}): PushGlobalEvaluatorVersionV1 => ({
  contractVersion: 'push-global-evaluator-contract-v1', evaluatorCode: CODE,
  familyCode: 'GENERAL', label: 'Текущее название', description: 'Текущее описание',
  lifecycleState: 'ACTIVE', definitionRevision: 3, versionId: id,
  version: id === V1 ? 1 : id === V2 ? 2 : 3, baseVersionId: id === V1 ? null : V1,
  content: {
    contentVersion: 'push-evaluator-template-content-v4', objective: `Цель ${id}`,
    applicability: [], violationCriteria: [], compliantCriteria: [], exclusions: [],
    exceptions: [], requiredContext: [], missingContextOutcome: 'NO_CONTEXT_REQUIRED', examples: [],
  },
  compiledPrompt: `Промпт ${id}`, contentDigest: `content-${id}`, promptDigest: `prompt-${id}`,
  modelConfiguration: { temperature: id === V1 ? 0 : 0.2, maxOutputTokens: 512 },
  runtimeConfiguration: {
    configurationVersion: 'push-configurable-evaluator-runtime-v1', mechanism: 'LLM',
    inputs: [{ name: 'title', source: 'TITLE', required: true }],
    output: { schemaVersion: 'configurable-evaluator-v1', allowedOutcomes: ['COMPLIANT', 'VIOLATION'], evidenceRequired: id === V1 },
    failureAction: 'MARK_FAILED',
  },
  lintIssues: [], current: id === V2, production: id === V2,
  createdBy: 'author', createdAt: '2026-09-06T10:00:00Z', ...overrides,
});
const envelope = (value: PushGlobalEvaluatorVersionV1) => ({ resource: value, etag: '"source-etag"' });
const detail = (): PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorDetailV1> => ({
  etag: '"current-etag"', resource: {
    contractVersion: 'push-global-evaluator-contract-v1',
    definition: {
      evaluatorCode: CODE, familyCode: 'GENERAL', label: 'Текущее название',
      description: 'Текущее описание', executionMechanism: 'LLM', lifecycleState: 'ACTIVE',
      definitionRevision: 3, currentVersionId: V2, productionVersionId: V2,
      createdAt: '2026-09-05T10:00:00Z', updatedAt: '2026-09-06T10:00:00Z',
    },
    versions: [version(V2), version(V1)],
  },
});
type Props = React.ComponentProps<typeof PushEvaluatorVersionsPanel>;
const renderPanel = (overrides: Partial<Props> = {}, client = createPushQualityTestClient()) => {
  let props: Props = {
    projectId: PROJECT, evaluatorCode: CODE, detail: detail(), canManage: true,
    canCompare: true, comparisonAvailable: true,
    active: true, baseVersionId: V2, compareVersionId: V1,
    onCompare: vi.fn(), onCompareOnData: vi.fn(), onOpenVersion: vi.fn(), onRestored: vi.fn(), ...overrides,
  };
  const result = renderPushQualityTest(<PushEvaluatorVersionsPanel {...props} />, client);
  return { ...result, props, rerenderPanel(next: Partial<Props>) {
    props = { ...props, ...next };
    result.rerender(<PushQualityTestProviders client={client}>
      <PushEvaluatorVersionsPanel {...props} />
    </PushQualityTestProviders>);
  } };
};
const restoreButton = () => screen.getByRole('button', { name: 'Создать новую версию из выбранной' }) as HTMLButtonElement;
const readyToRestore = () => waitFor(() => expect(restoreButton().disabled).toBe(false));
const deferred = <T,>() => {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>(done => { resolve = done; });
  return { promise, resolve };
};

beforeEach(() => {
  vi.resetAllMocks();
  mocks.metadataHistory.mockResolvedValue({ contractVersion: 'push-evaluator-metadata-history-v1',
    projectId: PROJECT, evaluatorCode: CODE, recordingStartedAt: '2026-09-08T04:00:00Z', items: [], nextBeforeRevision: null });
  mocks.confirm.mockResolvedValue(true);
  let key = 0;
  mocks.key.mockImplementation(() => `restore-key-${++key}`);
  mocks.globalVersion.mockImplementation((_code: string, id: string) => Promise.resolve(envelope(version(id))));
  mocks.projectVersion.mockImplementation((_project: string, _code: string, id: string) => Promise.resolve(envelope(version(id))));
  mocks.createVersion.mockResolvedValue(envelope(version(V3)));
});
afterEach(cleanup);

describe('PushEvaluatorVersionsPanel', () => {
  it('opens an exploratory comparison for the exact two selected saved versions', async () => {
    const view = renderPanel();
    const compare = await screen.findByRole('button', { name: 'Сравнить на данных' });
    await waitFor(() => expect((compare as HTMLButtonElement).disabled).toBe(false));
    fireEvent.click(compare);
    expect(view.props.onCompareOnData).toHaveBeenCalledWith(V2, V1);
  });

  it('reads both immutable versions through the project API for a project reader', async () => {
    renderPanel({ canManage: false, canCompare: false });
    expect(await screen.findByText('Содержание — изменено')).toBeTruthy();
    expect(mocks.projectVersion).toHaveBeenCalledWith(PROJECT, CODE, V1);
    expect(mocks.projectVersion).toHaveBeenCalledWith(PROJECT, CODE, V2);
    expect(mocks.globalVersion).not.toHaveBeenCalled();
    expect(screen.queryByRole('button', { name: 'Сравнить на данных' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Создать новую версию из выбранной' })).toBeNull();
  });

  it('allows an approver to compare without granting prompt-edit access', async () => {
    const view = renderPanel({ canManage: false, canCompare: true });
    const compare = await screen.findByRole('button', { name: 'Сравнить на данных' });
    await waitFor(() => expect((compare as HTMLButtonElement).disabled).toBe(false));
    fireEvent.click(compare);
    expect(view.props.onCompareOnData).toHaveBeenCalledWith(V2, V1);
    expect(screen.queryByRole('button', { name: 'Создать новую версию из выбранной' })).toBeNull();
  });

  it('keeps the comparison action honest while the quality rollout is disabled', async () => {
    renderPanel({ comparisonAvailable: false });
    const compare = await screen.findByRole('button', { name: 'Сравнить на данных' });
    expect((compare as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getByText(/после включения раздела качества/)).toBeTruthy();
  });

  it('does not fetch inactive panels and compares one cached request for the same version', async () => {
    const view = renderPanel({ active: false, baseVersionId: V1 });
    expect(mocks.globalVersion).not.toHaveBeenCalled();
    view.rerenderPanel({ active: true });
    expect(await screen.findByText('Содержание — без изменений')).toBeTruthy();
    expect(screen.getByText('Скомпилированная инструкция модели — без изменений')).toBeTruthy();
    expect(screen.getByText('Модель — без изменений')).toBeTruthy();
    expect(screen.getByText('Входы и схема результата — без изменений')).toBeTruthy();
    expect(mocks.globalVersion).toHaveBeenCalledTimes(1);
  });

  it('compares immutable fields, excluding current definition metadata and object key ordering', () => {
    const original = version(V1);
    const metadataChanged = {
      ...original, label: 'Новое имя', description: 'Новое описание', familyCode: 'STYLE',
      definitionRevision: 100, createdBy: 'other', current: true, production: true,
      content: Object.fromEntries(Object.entries(original.content).reverse()) as typeof original.content,
      modelConfiguration: { maxOutputTokens: 512, temperature: 0 },
    };
    expect(evaluatorVersionDiffFields(metadataChanged)).toEqual(evaluatorVersionDiffFields(original));
    const changed = evaluatorVersionDiffFields(version(V2));
    for (const [field, value] of Object.entries(evaluatorVersionDiffFields(original))) {
      expect(changed[field as keyof typeof changed]).not.toBe(value);
    }
  });

  it('restores source content/model/runtime as a new candidate based on CURRENT, without other mutations', async () => {
    const view = renderPanel({ baseVersionId: V1 });
    await readyToRestore();
    fireEvent.click(restoreButton());
    await waitFor(() => expect(mocks.createVersion).toHaveBeenCalledTimes(1));
    const source = version(V1);
    expect(mocks.createVersion).toHaveBeenCalledWith(CODE, '"current-etag"', 'restore-key-1', {
      baseVersionId: V2, content: source.content,
      modelConfiguration: source.modelConfiguration, runtimeConfiguration: source.runtimeConfiguration,
    });
    expect(await screen.findByText('Создана новая v3. Рабочая версия и подключения профилей не изменены.')).toBeTruthy();
    expect(view.props.onRestored).toHaveBeenCalledWith(V3);
    expect(mocks.update).not.toHaveBeenCalled();
    expect(mocks.activate).not.toHaveBeenCalled();
    expect(mocks.moveLabel).not.toHaveBeenCalled();
    expect(view.props.detail.resource.definition.productionVersionId).toBe(V2);
  });

  it('cancels restoration and does not restore a different version after confirmation changes selection', async () => {
    const confirmed = deferred<boolean>();
    mocks.confirm.mockReturnValueOnce(confirmed.promise);
    const view = renderPanel();
    await readyToRestore();
    fireEvent.click(restoreButton());
    view.rerenderPanel({ compareVersionId: V2 });
    await act(async () => confirmed.resolve(true));
    expect(mocks.createVersion).not.toHaveBeenCalled();
    expect(restoreButton().disabled).toBe(true);
    view.rerenderPanel({ compareVersionId: V1 });
    await readyToRestore();
    mocks.confirm.mockResolvedValueOnce(false);
    fireEvent.click(restoreButton());
    await waitFor(() => expect(mocks.confirm).toHaveBeenCalledTimes(2));
    expect(mocks.createVersion).not.toHaveBeenCalled();
    expect(mocks.key).not.toHaveBeenCalled();
  });

  it.each([
    new TypeError('Failed to fetch'), new ApiError(500, {}, 'Server unavailable'),
    new ApiError(408, {}, 'Request timed out'),
  ])('retries an uncertain restore with the identical key, body and original ETag after refresh: %s', async error => {
    mocks.createVersion.mockRejectedValueOnce(error);
    const view = renderPanel();
    await readyToRestore();
    fireEvent.click(restoreButton());
    const retry = await screen.findByRole('button', { name: 'Повторить тот же запрос' });
    expect(screen.getByText('Результат создания пока неизвестен')).toBeTruthy();
    expect(restoreButton().disabled).toBe(true);
    const refreshed = detail();
    refreshed.etag = '"new-current-etag"';
    refreshed.resource.definition.currentVersionId = V3;
    refreshed.resource.versions.unshift(version(V3));
    view.rerenderPanel({ detail: refreshed });
    fireEvent.click(retry);
    await waitFor(() => expect(mocks.createVersion).toHaveBeenCalledTimes(2));
    expect(mocks.createVersion.mock.calls[1]).toEqual(mocks.createVersion.mock.calls[0]);
    expect(mocks.key).toHaveBeenCalledTimes(1);
    expect(view.props.onRestored).toHaveBeenCalledWith(V3);
  });

  it('treats a rejected precondition as a definite failure and permits a refreshed new operation', async () => {
    mocks.createVersion.mockRejectedValueOnce(new ApiError(412, {}, 'Версия изменилась'));
    const view = renderPanel();
    await readyToRestore();
    fireEvent.click(restoreButton());
    expect(await screen.findByText('Версия не создана')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Повторить тот же запрос' })).toBeNull();
    view.rerenderPanel({ detail: { ...detail(), etag: '"refreshed-etag"' } });
    await readyToRestore();
    fireEvent.click(restoreButton());
    await waitFor(() => expect(mocks.createVersion).toHaveBeenCalledTimes(2));
    expect(mocks.createVersion.mock.calls[1][1]).toBe('"refreshed-etag"');
    expect(mocks.createVersion.mock.calls[1][2]).toBe('restore-key-2');
  });

  it('never requests unknown IDs, including retry when the other valid version fails', async () => {
    mocks.globalVersion.mockRejectedValueOnce(new Error('Unavailable'));
    renderPanel({ baseVersionId: 'other-evaluator-version' });
    expect(await screen.findByText('Не удалось загрузить сравнение')).toBeTruthy();
    expect(screen.getByText('Версия не найдена')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Повторить' }));
    await readyToRestore();
    expect(mocks.globalVersion.mock.calls.map(call => call[1])).toEqual([V1, V1]);
  });

  it('does not refetch an empty baseline and describes the first version', async () => {
    mocks.globalVersion.mockRejectedValueOnce(new Error('Unavailable'));
    renderPanel({ baseVersionId: '' });
    expect(await screen.findByText('Не удалось загрузить сравнение')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Повторить' }));
    await readyToRestore();
    expect(screen.getByText('У этой версии нет предыдущей версии. Выберите базу для сравнения.')).toBeTruthy();
    expect(mocks.globalVersion.mock.calls.map(call => call[1])).toEqual([V1, V1]);
  });

  it('describes an empty draft and never requests unknown selected versions', () => {
    const empty = detail();
    empty.resource.versions = [];
    empty.resource.definition.currentVersionId = null;
    const view = renderPanel({ detail: empty, baseVersionId: '', compareVersionId: '' });
    expect(screen.getByText('Версий пока нет')).toBeTruthy();
    expect(screen.queryByText('Версия не найдена')).toBeNull();
    expect(mocks.globalVersion).not.toHaveBeenCalled();
    view.rerenderPanel({ detail: detail(), compareVersionId: 'unknown' });
    expect(screen.getByText('Версия не найдена')).toBeTruthy();
    expect(mocks.globalVersion).not.toHaveBeenCalled();
    expect(restoreButton().disabled).toBe(true);
  });

  it('ignores a late previous-version response after the comparison selection changes', async () => {
    const previous = deferred<PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorVersionV1>>();
    mocks.globalVersion.mockImplementation((_code: string, id: string) => id === V1
      ? previous.promise : Promise.resolve(envelope(version(id))));
    const view = renderPanel();
    expect(restoreButton().disabled).toBe(true);
    view.rerenderPanel({ compareVersionId: V2 });
    expect(await screen.findByText('Содержание — без изменений')).toBeTruthy();
    await act(async () => previous.resolve(envelope(version(V1))));
    expect(screen.getByText('Содержание — без изменений')).toBeTruthy();
    expect(screen.queryByText('Содержание — изменено')).toBeNull();
    expect(restoreButton().disabled).toBe(true);
  });

  it('does not render or restore previous placeholder data while the requested version loads', async () => {
    const loading = deferred<PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorVersionV1>>();
    mocks.globalVersion.mockReturnValue(loading.promise);
    const client = createPushQualityTestClient({ defaultOptions: {
      queries: { placeholderData: envelope(version(V1)) },
    } });
    renderPanel({ compareVersionId: V2, baseVersionId: V2 }, client);
    expect(restoreButton().disabled).toBe(true);
    expect(screen.queryByText('Содержание — без изменений')).toBeNull();
    await act(async () => loading.resolve(envelope(version(V2))));
    expect(await screen.findByText('Содержание — без изменений')).toBeTruthy();
  });

  it('rejects mismatching version identities returned by a reader', async () => {
    mocks.globalVersion.mockResolvedValue(envelope(version('unexpected-version')));
    renderPanel();
    expect(await screen.findByText('Не удалось загрузить сравнение')).toBeTruthy();
    expect(restoreButton().disabled).toBe(true);
    expect(screen.queryByText('Содержание — изменено')).toBeNull();
  });

  it('does not redirect a different evaluator when an earlier restore completes', async () => {
    const creating = deferred<PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorVersionV1>>();
    mocks.createVersion.mockReturnValueOnce(creating.promise);
    const view = renderPanel();
    await readyToRestore();
    fireEvent.click(restoreButton());
    await waitFor(() => expect(mocks.createVersion).toHaveBeenCalledTimes(1));
    view.rerenderPanel({ evaluatorCode: 'ANOTHER', active: false });
    await act(async () => creating.resolve(envelope(version(V3))));
    expect(view.props.onRestored).not.toHaveBeenCalled();
    expect(screen.queryByText('Версия создана')).toBeNull();
  });
});
