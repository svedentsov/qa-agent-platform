import React, { useState } from 'react';
import { act, cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { useUserStore } from '../../state/useUserStore';
import { PushEvaluatorExecutionsPanel } from './PushEvaluatorExecutionsPanel';
import { renderPushQualityTest } from './pushQualityTestHarness';
import * as history from './pushEvaluatorHistoryApi';
import * as api from './pushEvaluatorDiagnosticApi';
import * as profiles from './pushEvaluatorApi';
import { diagnosticContext, diagnosticId, diagnosticRun, diagnosticResults, deferred } from './pushEvaluatorDiagnosticFixtures.testSupport';
import { diagnosticHistoryEntry, evaluatorHistoryPage } from './pushEvaluatorHistoryFixtures.testSupport';

vi.mock('./pushEvaluatorHistoryApi', async original => ({ ...await original<typeof history>(), listPushEvaluatorHistory: vi.fn() }));
vi.mock('./pushEvaluatorDiagnosticApi', async original => ({ ...await original<typeof api>(), readDiagnostic: vi.fn(), readDiagnosticResults: vi.fn() }));
vi.mock('./pushEvaluatorApi', async original => ({ ...await original<typeof profiles>(), getPushEvaluatorExecution: vi.fn(), getPushEvaluatorExecutionResults: vi.fn() }));
const setUser = (permissions = ['PUSH_QUALITY_PROFILE_READ', 'PUSH_QUALITY_LLM_TRACE_READ']) => useUserStore.getState().setAuthenticatedUser({
  id: 'history-reader', name: 'Reader', email: 'reader@example.invalid', initials: 'R', permissions, authorizationStamp: permissions.join(':') });
const initial = `evaluatorVersionId=${diagnosticId(88)}&catalogQuery=синтетический&tab=executions`;
function Panel({ search: initialSearch = initial }: { search?: string }) {
  const [search, setSearch] = useState(initialSearch);
  return <><output data-testid="url">{search}</output><PushEvaluatorExecutionsPanel {...diagnosticContext} search={search} active
    onParametersChange={updates => { const params = new URLSearchParams(search);
      Object.entries(updates).forEach(([key, value]) => value ? params.set(key, value) : params.delete(key)); setSearch(params.toString()); }} /></>;
}
beforeEach(() => {
  vi.resetAllMocks(); setUser();
  vi.mocked(history.listPushEvaluatorHistory).mockResolvedValue(evaluatorHistoryPage());
  vi.mocked(api.readDiagnostic).mockResolvedValue(diagnosticRun('FAILED'));
  vi.mocked(api.readDiagnosticResults).mockResolvedValue(diagnosticResults(diagnosticRun('FAILED')));
});
afterEach(() => { cleanup(); useUserStore.getState().markAnonymous(null); });
it('opens exact diagnostic inline, preserves editor/catalog and never fetches profile results or trace', async () => {
  renderPushQualityTest(<Panel />);
  expect(api.readDiagnostic).not.toHaveBeenCalled();
  fireEvent.click(await screen.findByRole('button', { name: 'Открыть пробный запуск ' + diagnosticId(5) }));
  expect(await screen.findByRole('heading', { name: 'Пробный запуск', exact: true })).toBeTruthy();
  expect(api.readDiagnostic).toHaveBeenCalledWith(diagnosticContext, diagnosticId(5), expect.any(AbortSignal));
  expect(profiles.getPushEvaluatorExecution).not.toHaveBeenCalled(); expect(profiles.getPushEvaluatorExecutionResults).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Строка 1 · Ошибка' }));
  expect(await screen.findByText('Результат не получен')).toBeTruthy();
  expect(screen.getByText('TEST_INPUT_UNAVAILABLE')).toBeTruthy();
  const params = new URLSearchParams(screen.getByTestId('url').textContent ?? '');
  expect(params.get('historyVersionId')).toBe(diagnosticId(2)); expect(params.get('evaluatorVersionId')).toBe(diagnosticId(88));
  expect(params.get('tab')).toBe('executions'); expect(params.get('catalogQuery')).toBe('синтетический'); expect(params.get('historyItemId')).toBe(diagnosticId(101));
  fireEvent.click(screen.getByRole('button', { name: 'Свернуть результат' }));
  expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Строка 1 · Ошибка' }));
  fireEvent.click(screen.getByRole('button', { name: 'Закрыть выбранный запуск' }));
  expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Открыть пробный запуск ' + diagnosticId(5) }));
});
it('restores a saved result from an exact deep link outside the current page', async () => {
  vi.mocked(history.listPushEvaluatorHistory).mockResolvedValue(evaluatorHistoryPage([]));
  vi.mocked(api.readDiagnostic).mockResolvedValue(diagnosticRun('COMPLETED'));
  vi.mocked(api.readDiagnosticResults).mockResolvedValue(diagnosticResults());
  renderPushQualityTest(<Panel search={initial + `&runId=${diagnosticId(5)}&historyRunType=EVALUATOR_TEST&historyVersionId=${diagnosticId(2)}&historyItemId=${diagnosticId(101)}`} />);
  const inspector = await screen.findByRole('region', { name: 'Сохранённые результаты пробного запуска' });
  expect(await within(inspector).findByText('Основная мысль неясна без дополнительных пояснений.')).toBeTruthy();
  expect(within(inspector).getByText('0', { exact: true })).toBeTruthy();
  expect(profiles.getPushEvaluatorExecution).not.toHaveBeenCalled();
});
it('requires an exact diagnostic version and does not fall back to profile history', async () => {
  renderPushQualityTest(<Panel search={initial + `&runId=${diagnosticId(5)}&historyRunType=EVALUATOR_TEST`} />);
  expect(await screen.findByText('Неполная ссылка на пробный запуск')).toBeTruthy();
  expect(api.readDiagnostic).not.toHaveBeenCalled(); expect(profiles.getPushEvaluatorExecution).not.toHaveBeenCalled();
});
it('clears profile filter for diagnostics and sends the type/status through URL', async () => {
  renderPushQualityTest(<Panel search={initial + '&executionProfileId=' + diagnosticId(51)} />);
  fireEvent.change(screen.getByLabelText('Тип запуска'), { target: { value: 'EVALUATOR_TEST' } });
  expect((screen.getByLabelText('ID профиля') as HTMLInputElement).disabled).toBe(true);
  fireEvent.change(screen.getByLabelText('Состояние запуска'), { target: { value: 'PREPARING' } });
  fireEvent.click(screen.getByRole('button', { name: 'Применить фильтры' }));
  await waitFor(() => expect(history.listPushEvaluatorHistory).toHaveBeenLastCalledWith(diagnosticContext.projectId, diagnosticContext.evaluatorCode,
    { limit: 25, type: 'EVALUATOR_TEST', status: 'PREPARING' }));
  expect(new URLSearchParams(screen.getByTestId('url').textContent ?? '').has('executionProfileId')).toBe(false);
});
it('removes read data immediately after permission revocation, including a late manifest', async () => {
  const pending = deferred<api.DiagnosticRun>(); vi.mocked(api.readDiagnostic).mockReturnValue(pending.promise);
  renderPushQualityTest(<Panel search={initial + `&runId=${diagnosticId(5)}&historyRunType=EVALUATOR_TEST&historyVersionId=${diagnosticId(2)}`} />);
  await waitFor(() => expect(api.readDiagnostic).toHaveBeenCalled());
  act(() => setUser(['PUSH_QUALITY_LLM_TRACE_READ']));
  await act(async () => pending.resolve(diagnosticRun('COMPLETED')));
  expect(screen.getByText('Нет доступа к истории вызовов')).toBeTruthy();
  expect(screen.queryByRole('heading', { name: 'Пробный запуск' })).toBeNull();
  expect(api.readDiagnosticResults).not.toHaveBeenCalled();
});
it('retries a failed manifest read without model calls', async () => {
  vi.mocked(api.readDiagnostic).mockRejectedValueOnce(new Error('offline')).mockResolvedValue(diagnosticRun('FAILED'));
  renderPushQualityTest(<Panel search={initial + `&runId=${diagnosticId(5)}&historyRunType=EVALUATOR_TEST&historyVersionId=${diagnosticId(2)}`} />);
  fireEvent.click(await screen.findByRole('button', { name: 'Повторить загрузку пробного запуска' }));
  expect(await screen.findByRole('heading', { name: 'Пробный запуск', exact: true })).toBeTruthy();
  expect(api.readDiagnostic).toHaveBeenCalledTimes(2); expect(profiles.getPushEvaluatorExecution).not.toHaveBeenCalled();
});
it('rejects a foreign manifest before rendering results', async () => {
  vi.mocked(api.readDiagnostic).mockResolvedValue({ ...diagnosticRun(), evaluatorVersionId: diagnosticId(99) });
  renderPushQualityTest(<Panel search={initial + `&runId=${diagnosticId(5)}&historyRunType=EVALUATOR_TEST&historyVersionId=${diagnosticId(2)}`} />);
  expect(await screen.findByText('Пробный запуск недоступен')).toBeTruthy(); expect(api.readDiagnosticResults).not.toHaveBeenCalled();
});
