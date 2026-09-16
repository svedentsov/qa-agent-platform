import React, { useState } from 'react';
import { act, cleanup, fireEvent, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { useUserStore } from '../../state/useUserStore';
import { PushEvaluatorTestPanel } from './PushEvaluatorTestPanel';
import * as api from './pushEvaluatorDiagnosticApi';
import * as mapping from './pushEvaluatorMappingApi';
import { PushQualityTestProviders, renderPushQualityTest } from './pushQualityTestHarness';
import { deferred, diagnosticBudget, diagnosticContext as context, diagnosticId as id, diagnosticRow as row, diagnosticRun, diagnosticSource as source } from './pushEvaluatorDiagnosticFixtures.testSupport';

vi.mock('./pushEvaluatorDiagnosticApi', async original => ({ ...await original<typeof api>(),
  readDiagnostic: vi.fn(), readDiagnosticBudget: vi.fn(), readDiagnosticVersion: vi.fn(), readDiagnosticReferences: vi.fn(),
  updateDiagnosticBudget: vi.fn(), launchDiagnostic: vi.fn(), cancelDiagnostic: vi.fn(), retryDiagnostic: vi.fn() }));
vi.mock('./pushEvaluatorMappingApi', async original => ({ ...await original<typeof mapping>(),
  listMappingDatasets: vi.fn(), listMappingRevisions: vi.fn(), listMappingSourceItems: vi.fn() }));
const props = { ...context, datasetId: source.datasetId, revisionId: source.datasetRevisionId, runId: '', active: true, dirty: false,
  onContextChange: vi.fn(), onClose: vi.fn(), saveVersion: vi.fn<() => Promise<string | null>>() };
const dataset = { id: source.datasetId, projectId: context.projectId, name: 'Регрессионный набор', purpose: 'REGRESSION' as const, status: 'ACTIVE' as const };
const revision = { id: source.datasetRevisionId, projectId: context.projectId, datasetId: source.datasetId, purpose: 'REGRESSION' as const,
  revisionNumber: 3, datasetRevision: 8, itemCount: 26, contentSha256: 'd'.repeat(64), createdAt: '', createdBy: 'fixture' };
const permissions = ['PUSH_QUALITY_PROFILE_READ', 'PUSH_QUALITY_PROFILE_EDIT', 'PUSH_QUALITY_PROMPT_EDIT'];
const authorize = (rights = permissions, stamp = 'initial', roles = ['ROLE_ADMIN']) => useUserStore.getState().setAuthenticatedUser({
  id: 'diagnostic-user', name: 'Тест', email: '', initials: 'Т', roles, permissions: rights, authorizationStamp: stamp });
const Harness = ({ initial = {} }: { initial?: Partial<typeof props> }) => {
  const [state, setState] = useState({ ...props, ...initial });
  return <PushEvaluatorTestPanel {...state} onClose={() => setState(current => ({ ...current, active: false }))}
    onContextChange={updates => {
      props.onContextChange(updates);
      setState(current => ({ ...current, evaluatorVersionId: updates.evaluatorVersionId ?? current.evaluatorVersionId,
        runId: 'testRunId' in updates ? updates.testRunId ?? '' : current.runId,
        datasetId: 'testDatasetId' in updates ? updates.testDatasetId ?? '' : current.datasetId,
        revisionId: 'testRevisionId' in updates ? updates.testRevisionId ?? '' : current.revisionId }));
    }} />;
};
beforeEach(() => {
  vi.resetAllMocks(); authorize();
  vi.mocked(api.readDiagnosticBudget).mockResolvedValue(diagnosticBudget());
  vi.mocked(api.updateDiagnosticBudget).mockResolvedValue(diagnosticBudget());
  vi.mocked(api.readDiagnosticVersion).mockResolvedValue({ version: 2, current: true, mechanism: 'LLM', requiredReferences: [], invalid: false });
  vi.mocked(api.readDiagnosticReferences).mockResolvedValue([{ id: id(30), type: 'COUNTRY_POLICY', displayName: 'Страны', version: 3, entryCount: 2 }]);
  vi.mocked(mapping.listMappingDatasets).mockResolvedValue([dataset]);
  vi.mocked(mapping.listMappingRevisions).mockResolvedValue([revision]);
  vi.mocked(mapping.listMappingSourceItems).mockImplementation(async (_, __, ___, cursor) => ({
    projectId: context.projectId, dataset: { datasetId: source.datasetId, revisionId: source.datasetRevisionId, revisionNumber: 3, purpose: 'REGRESSION' },
    afterOrdinal: cursor, limit: 25, nextAfterOrdinal: cursor === 0 ? 25 : null,
    items: cursor === 0 ? Array.from({ length: 25 }, (_, i) => row(i + 1)) : [row(26)],
  }));
  vi.mocked(api.launchDiagnostic).mockResolvedValue(diagnosticRun());
  vi.mocked(api.readDiagnostic).mockResolvedValue(diagnosticRun());
  vi.mocked(api.cancelDiagnostic).mockResolvedValue(diagnosticRun('CANCELLED'));
  props.saveVersion.mockResolvedValue(id(99));
});
afterEach(cleanup);
const choose = async (n = 1) => fireEvent.click(await screen.findByRole('checkbox', { name: 'Строка ' + n, exact: true }));
const launch = (dirty = false) => fireEvent.click(screen.getByRole('button', { name: dirty ? 'Сохранить и проверить' : 'Запустить выбранные строки' }));

it('explains unsaved metadata, links to its save control and does not implicitly save or dispatch', async () => {
  const onEditMetadata = vi.fn();
  const view = renderPushQualityTest(<PushEvaluatorTestPanel {...props} dirty metadataDirty onEditMetadata={onEditMetadata} />);
  await choose();
  const button = screen.getByRole('button', { name: 'Сохранить и проверить' });
  expect(button).toHaveProperty('disabled', true);
  expect(document.getElementById(button.getAttribute('aria-describedby')!)?.textContent).toContain('Сначала сохраните название и описание');
  launch(true);
  fireEvent.click(screen.getByRole('button', { name: 'Перейти к сохранению сведений' }));
  expect(onEditMetadata).toHaveBeenCalledTimes(1);
  expect(props.saveVersion).not.toHaveBeenCalled();
  expect(api.launchDiagnostic).not.toHaveBeenCalled();
  view.rerender(<PushQualityTestProviders client={view.queryClient}><PushEvaluatorTestPanel {...props} dirty metadataDirty={false} /></PushQualityTestProviders>);
  expect(button).toHaveProperty('disabled', false);
  expect(button.getAttribute('aria-describedby')).toBeNull();
  expect(props.saveVersion).not.toHaveBeenCalled();
});

it('opens diagnostic history with exact run/version/item coordinates without saving or launching the draft', async () => {
  vi.mocked(api.readDiagnostic).mockResolvedValue(diagnosticRun('COMPLETED'));
  renderPushQualityTest(<PushEvaluatorTestPanel {...props} runId={id(5)} itemId={id(101)} dirty />);
  fireEvent.click(await screen.findByRole('button', { name: 'Открыть историю попыток' }));
  expect(props.onContextChange).toHaveBeenCalledWith({ tab: 'executions', runId: id(5), historyRunType: 'EVALUATOR_TEST',
    historyVersionId: context.evaluatorVersionId, historyItemId: id(101), attemptId: null, memberId: null });
  expect(props.saveVersion).not.toHaveBeenCalled(); expect(api.launchDiagnostic).not.toHaveBeenCalled();
});

it('is lazy while inactive or denied and never starts a job merely by opening', async () => {
  renderPushQualityTest(<PushEvaluatorTestPanel {...props} active={false} />);
  expect(api.readDiagnosticBudget).not.toHaveBeenCalled(); expect(mapping.listMappingDatasets).not.toHaveBeenCalled();
  cleanup(); authorize([]);
  renderPushQualityTest(<PushEvaluatorTestPanel {...props} />);
  expect(screen.getByText('Нет доступа к пробным запускам')).toBeTruthy(); expect(api.readDiagnosticBudget).not.toHaveBeenCalled();
  cleanup(); authorize(); renderPushQualityTest(<PushEvaluatorTestPanel {...props} />);
  await screen.findByRole('checkbox', { name: 'Строка 1', exact: true });
  expect(api.launchDiagnostic).not.toHaveBeenCalled(); expect(props.saveVersion).not.toHaveBeenCalled();
});

it('keeps explicit selections across pages and enforces twenty rows', async () => {
  renderPushQualityTest(<PushEvaluatorTestPanel {...props} />);
  for (let n = 1; n <= 19; n++) await choose(n);
  fireEvent.click(screen.getByRole('button', { name: 'Следующие строки' })); await choose(26);
  expect(screen.getByText('Выбрано 20 из 20')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Предыдущие строки' }));
  expect(await screen.findByRole('checkbox', { name: 'Строка 20', exact: true })).toHaveProperty('disabled', true);
  expect(screen.getByRole('checkbox', { name: 'Строка 1', exact: true })).toHaveProperty('checked', true);
  fireEvent.click(screen.getByRole('button', { name: 'Убрать строку 26' }));
  expect(screen.getByRole('checkbox', { name: 'Строка 20', exact: true })).toHaveProperty('disabled', false);
});

it('requires exact required-reference pins and clears a retired selection', async () => {
  vi.mocked(api.readDiagnosticVersion).mockResolvedValue({ version: 2, current: true, mechanism: 'LLM', requiredReferences: ['COUNTRY_POLICY'], invalid: false });
  const view = renderPushQualityTest(<PushEvaluatorTestPanel {...props} />); await choose();
  const button = screen.getByRole('button', { name: 'Запустить выбранные строки' });
  expect(button).toHaveProperty('disabled', true);
  fireEvent.change(await screen.findByLabelText('Правила стран'), { target: { value: id(30) } });
  expect(button).toHaveProperty('disabled', false);
  vi.mocked(api.readDiagnosticReferences).mockResolvedValue([]);
  await act(async () => { await view.queryClient.invalidateQueries({ queryKey: ['diagnostic-reference'] }); });
  await waitFor(() => expect(screen.getByLabelText('Правила стран')).toHaveProperty('value', ''));
  await waitFor(() => expect(button).toHaveProperty('disabled', true)); expect(api.launchDiagnostic).not.toHaveBeenCalled();
});

it('single-flights launch and locks ambiguous intent until the same request is acknowledged', async () => {
  const pending = deferred<api.DiagnosticRun>(); vi.mocked(api.launchDiagnostic).mockReturnValueOnce(pending.promise);
  renderPushQualityTest(<Harness />); await choose(); launch(); launch();
  expect(api.launchDiagnostic).toHaveBeenCalledTimes(1);
  expect(screen.queryByRole('button', { name: 'Изменить параметры' })).toBeNull();
  await act(async () => pending.reject(new TypeError('network')));
  expect(screen.getByText(/Ответ запуска не подтверждён/)).toBeTruthy();
  expect(screen.getByRole('button', { name: 'Запустить выбранные строки' })).toHaveProperty('disabled', true);
  expect(screen.queryByRole('button', { name: 'Изменить параметры' })).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: 'Повторить запрос запуска' }));
  await screen.findByRole('heading', { name: 'Запуск версии v2' });
  const calls = vi.mocked(api.launchDiagnostic).mock.calls;
  expect(calls).toHaveLength(2); expect(calls[1]).toEqual(calls[0]);
  expect(calls[0][0]).toEqual(context); expect(calls[0][1]).toMatchObject(source);
  expect(props.onContextChange).toHaveBeenCalledWith(expect.objectContaining({ testRunId: diagnosticRun().id }));
});

it('allows new parameters after an explicit first rejection, without an automatic retry', async () => {
  vi.mocked(api.launchDiagnostic).mockRejectedValueOnce(new api.DiagnosticApiError(422));
  renderPushQualityTest(<PushEvaluatorTestPanel {...props} />); await choose(); launch();
  fireEvent.click(await screen.findByRole('button', { name: 'Изменить параметры' }));
  expect(screen.getByRole('button', { name: 'Запустить выбранные строки' })).toHaveProperty('disabled', false);
  expect(api.launchDiagnostic).toHaveBeenCalledTimes(1);
});

it('closing during dispatch preserves the durable acknowledgement without reopening or cancelling', async () => {
  const pending = deferred<api.DiagnosticRun>(); vi.mocked(api.launchDiagnostic).mockReturnValueOnce(pending.promise);
  renderPushQualityTest(<Harness />); await choose(); launch();
  fireEvent.click(screen.getByRole('button', { name: 'Свернуть пробный запуск' }));
  await act(async () => pending.resolve(diagnosticRun()));
  expect(props.onContextChange).toHaveBeenCalledWith(expect.objectContaining({ testRunId: diagnosticRun().id }));
  expect(props.onContextChange.mock.calls[0][0]).not.toHaveProperty('panel');
  expect(screen.queryByRole('region', { name: 'Пробный запуск проверки' })).toBeNull();
  expect(api.cancelDiagnostic).not.toHaveBeenCalled(); expect(api.readDiagnostic).not.toHaveBeenCalled();
});

it.each(['permission', 'stamp', 'version', 'project'])('suppresses late acknowledgements after %s changes', async change => {
  const pending = deferred<api.DiagnosticRun>(); vi.mocked(api.launchDiagnostic).mockReturnValueOnce(pending.promise);
  const view = renderPushQualityTest(<PushEvaluatorTestPanel {...props} />); await choose(); launch();
  if (change === 'permission') act(() => authorize([]));
  else if (change === 'stamp') act(() => authorize(permissions, 'renewed'));
  else view.rerender(<PushQualityTestProviders client={view.queryClient}><PushEvaluatorTestPanel {...props}
    {...(change === 'version' ? { evaluatorVersionId: id(99) } : { projectId: id(99) })} /></PushQualityTestProviders>);
  await act(async () => pending.resolve(diagnosticRun()));
  expect(props.onContextChange).not.toHaveBeenCalled(); expect(api.cancelDiagnostic).not.toHaveBeenCalled();
});

it.each(['success', 'network'])('recovers the same command after leaving its version during a late %s', async outcome => {
  const pending = deferred<api.DiagnosticRun>();
  vi.mocked(api.launchDiagnostic).mockReturnValueOnce(pending.promise);
  const view = renderPushQualityTest(<PushEvaluatorTestPanel {...props} />); await choose(); launch();
  const show = (version: string) => view.rerender(<PushQualityTestProviders client={view.queryClient}>
    <PushEvaluatorTestPanel {...props} evaluatorVersionId={version} />
  </PushQualityTestProviders>);
  show(id(99));
  await act(async () => { if (outcome === 'success') pending.resolve(diagnosticRun()); else pending.reject(new TypeError('network')); });
  expect(props.onContextChange).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Вернуться к версии запроса' }));
  expect(props.onContextChange).toHaveBeenLastCalledWith({ evaluatorVersionId: context.evaluatorVersionId, testRunId: null });
  show(context.evaluatorVersionId);
  fireEvent.click(await screen.findByRole('button', { name: 'Восстановить запуск' }));
  await waitFor(() => expect(props.onContextChange).toHaveBeenLastCalledWith(expect.objectContaining({ testRunId: diagnosticRun().id })));
  const calls = vi.mocked(api.launchDiagnostic).mock.calls;
  expect(calls).toHaveLength(outcome === 'success' ? 1 : 2);
  if (outcome === 'network') expect(calls[1]).toEqual(calls[0]);
});

it('save failure dispatches no job and provides editable recovery', async () => {
  props.saveVersion.mockResolvedValue(null);
  renderPushQualityTest(<PushEvaluatorTestPanel {...props} dirty />); await choose(); launch(true);
  await screen.findByText(/Версия не сохранена/);
  expect(api.launchDiagnostic).not.toHaveBeenCalled();
  expect(screen.getByRole('button', { name: 'Изменить параметры' })).toHaveProperty('disabled', false);
});

it('save-and-test targets the returned version, not the editor base or a later click', async () => {
  const pending = deferred<string | null>(); props.saveVersion.mockReturnValueOnce(pending.promise);
  vi.mocked(api.launchDiagnostic).mockResolvedValue({ ...diagnosticRun(), evaluatorVersionId: id(99), evaluatorVersion: 3 });
  vi.mocked(api.readDiagnostic).mockResolvedValue({ ...diagnosticRun(), evaluatorVersionId: id(99), evaluatorVersion: 3 });
  renderPushQualityTest(<Harness initial={{ dirty: true }} />); await choose(); launch(true); launch(true);
  expect(props.saveVersion).toHaveBeenCalledTimes(1); expect(api.launchDiagnostic).not.toHaveBeenCalled();
  await act(async () => pending.resolve(id(99)));
  await screen.findByRole('heading', { name: 'Запуск версии v3' });
  expect(api.launchDiagnostic).toHaveBeenCalledTimes(1);
  expect(vi.mocked(api.launchDiagnostic).mock.calls[0][0].evaluatorVersionId).toBe(id(99));
});

it.each(['reader', 'editor', 'admin'])('restores URL manifest with independent read/cancel/launch rights: %s', async role => {
  authorize(role === 'reader' ? [permissions[0]] : role === 'editor' ? permissions.slice(0, 2) : permissions, 'roles', role === 'admin' ? ['ADMIN'] : ['USER']);
  renderPushQualityTest(<PushEvaluatorTestPanel {...props} runId={diagnosticRun().id} />);
  await screen.findByRole('heading', { name: 'Запуск версии v2' });
  expect(Boolean(screen.queryByRole('button', { name: 'Отменить запуск' }))).toBe(role !== 'reader');
  expect(mapping.listMappingDatasets).not.toHaveBeenCalled(); expect(api.launchDiagnostic).not.toHaveBeenCalled();
});

it('cancellation keeps manifest visible, while a late old poll cannot undo it', async () => {
  const pending = deferred<api.DiagnosticRun>();
  renderPushQualityTest(<Harness initial={{ runId: diagnosticRun().id }} />);
  await screen.findByRole('heading', { name: 'Запуск версии v2' });
  vi.mocked(api.readDiagnostic).mockReturnValueOnce(pending.promise);
  fireEvent.click(screen.getByRole('button', { name: 'Обновить статус' }));
  fireEvent.click(screen.getByRole('button', { name: 'Отменить запуск' }));
  await screen.findByText('Отменён');
  await act(async () => pending.resolve(diagnosticRun('RUNNING')));
  expect(screen.getByText('Отменён')).toBeTruthy();
  expect(screen.getByText('Строка 1')).toBeTruthy();
  expect(api.cancelDiagnostic).toHaveBeenCalledWith(context, diagnosticRun().id);
});

it.each(['terminal', 'error'])('stops automatic polling after %s and offers manual recovery', async state => {
  if (state === 'terminal') vi.mocked(api.readDiagnostic).mockResolvedValue(diagnosticRun('COMPLETED'));
  else vi.mocked(api.readDiagnostic).mockRejectedValue(new api.DiagnosticApiError(403));
  renderPushQualityTest(<PushEvaluatorTestPanel {...props} runId={diagnosticRun().id} />);
  await screen.findByText(state === 'terminal' ? 'Завершён' : 'Статус запуска недоступен');
  await act(async () => { await new Promise(resolve => setTimeout(resolve, 1700)); });
  expect(api.readDiagnostic).toHaveBeenCalledTimes(1);
  expect(screen.getByRole('button', { name: 'Обновить статус' })).toBeTruthy();
});

it('unknown spend is explicit and budget outage does not hide cancellation', async () => {
  const view = renderPushQualityTest(<PushEvaluatorTestPanel {...props} runId={diagnosticRun().id} />);
  fireEvent.click(await screen.findByText('Лимиты, телеметрия и стоимость'));
  await screen.findByText(/Всего · Валюта неизвестна.*итог не подтверждён/);
  expect(screen.getByText(/Лимит токенов проекта/)).toBeTruthy();
  vi.mocked(api.readDiagnosticBudget).mockRejectedValue(new api.DiagnosticApiError(500));
  await act(async () => { await view.queryClient.invalidateQueries({ queryKey: ['diagnostic-budget'] }); });
  expect(await screen.findByText(/Бюджет сейчас не подтверждён/)).toBeTruthy();
  expect(screen.getByRole('button', { name: 'Отменить запуск' })).toHaveProperty('disabled', false);
});

it('updates all project budget limits with the current revision and rereads the snapshot', async () => {
  const next = diagnosticBudget();
  next.policy = {
    ...next.policy!,
    revision: 2,
    limits: {
      monthlyCallLimit: 120,
      monthlyTokenLimit: 12000,
      diagnosticCallLimit: 24,
      diagnosticTokenLimit: 2400,
    },
  };
  vi.mocked(api.updateDiagnosticBudget).mockResolvedValue(next);
  renderPushQualityTest(<PushEvaluatorTestPanel {...props} runId={diagnosticRun().id} />);
  await screen.findByRole('button', { name: 'Сохранить лимиты' });
  fireEvent.change(screen.getByRole('spinbutton', { name: 'Месячный лимит вызовов' }), { target: { value: '120' } });
  fireEvent.click(screen.getByRole('button', { name: 'Сохранить лимиты' }));
  await screen.findByText('Лимиты обновлены. Снимок бюджета перечитан.');
  expect(api.updateDiagnosticBudget).toHaveBeenCalledWith(context.projectId, {
    expectedRevision: 1,
    monthlyCallLimit: 120,
    monthlyTokenLimit: 10000,
    diagnosticCallLimit: 20,
    diagnosticTokenLimit: 2000,
  });
  await waitFor(() => expect(api.readDiagnosticBudget).toHaveBeenCalledTimes(2));
});

it.each([
  [400, 'Лимиты не сохранены'],
  [403, 'Нет доступа к операции'],
  [409, 'Лимиты уже изменились другим администратором'],
] as const)('explains budget update HTTP %s and keeps the form available', async (status, message) => {
  const code = status === 400 ? 'PROJECT_BUDGET_LIMITS_INVALID' : status === 409 ? 'PROJECT_BUDGET_REVISION_CONFLICT' : null;
  vi.mocked(api.updateDiagnosticBudget).mockRejectedValue(new api.DiagnosticApiError(status, code));
  renderPushQualityTest(<PushEvaluatorTestPanel {...props} runId={diagnosticRun().id} />);
  await screen.findByRole('button', { name: 'Сохранить лимиты' });
  fireEvent.click(screen.getByRole('button', { name: 'Сохранить лимиты' }));
  expect((await screen.findByRole('alert')).textContent).toContain(message);
  expect(screen.getByRole('button', { name: 'Сохранить лимиты' })).toHaveProperty('disabled', false);
  if (status === 409) await waitFor(() => expect(api.readDiagnosticBudget).toHaveBeenCalledTimes(2));
});
