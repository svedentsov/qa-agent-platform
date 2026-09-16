import React, { useState } from 'react';
import { act, cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { useUserStore } from '../../state/useUserStore';
import { PushEvaluatorExecutionsPanel } from './PushEvaluatorExecutionsPanel';
import { PushEvaluatorAttemptResultInspector } from './PushEvaluatorAttemptResultInspector';
import { PushQualityTestProviders, renderPushQualityTest } from './pushQualityTestHarness';
import * as history from './pushEvaluatorHistoryApi';
import * as api from './pushEvaluatorDiagnosticApi';
import * as profiles from './pushEvaluatorApi';
import { diagnosticContext as context, diagnosticId as id, diagnosticResults, deferred } from './pushEvaluatorDiagnosticFixtures.testSupport';
import { diagnosticHistoryEntry, evaluatorHistoryPage } from './pushEvaluatorHistoryFixtures.testSupport';
import { diagnosticAttempts, diagnosticAttemptContext, diagnosticAttemptValues } from './pushEvaluatorDiagnosticAttemptFixtures.testSupport';

vi.mock('./pushEvaluatorHistoryApi', async original => ({ ...await original<typeof history>(), listPushEvaluatorHistory: vi.fn() }));
vi.mock('./pushEvaluatorDiagnosticApi', async original => ({ ...await original<typeof api>(), readDiagnostic: vi.fn(),
  readDiagnosticResults: vi.fn(), readDiagnosticAttempts: vi.fn(), readDiagnosticAttemptResult: vi.fn(), launchDiagnostic: vi.fn() }));
vi.mock('./pushEvaluatorApi', async original => ({ ...await original<typeof profiles>(), getPushEvaluatorExecution: vi.fn(),
  getPushEvaluatorExecutionResults: vi.fn(), getPushEvaluatorAttemptResult: vi.fn() }));
const authorize = (permissions = ['PUSH_QUALITY_PROFILE_READ']) => useUserStore.getState().setAuthenticatedUser({
  id: 'attempt-reader', name: 'Reader', email: '', initials: 'R', permissions, authorizationStamp: permissions.join(':') });
const base = `evaluatorVersionId=${id(88)}&catalogQuery=синтетический&tab=executions&runId=${id(5)}&historyRunType=EVALUATOR_TEST&historyVersionId=${id(2)}`;
const selected = `&attemptId=${id(80)}&memberId=row%3A1.member`;
function Panel({ initial = base }: { initial?: string }) {
  const [search, setSearch] = useState(initial);
  return <><output data-testid="url">{search}</output><PushEvaluatorExecutionsPanel {...context} search={search} active
    onParametersChange={updates => { const params = new URLSearchParams(search);
      Object.entries(updates).forEach(([key, value]) => value ? params.set(key, value) : params.delete(key)); setSearch(params.toString()); }} /></>;
}
const params = () => new URLSearchParams(screen.getByTestId('url').textContent ?? '');
const savedValues = () => screen.getByRole('region', { name: 'Сохранённый результат участника' });
beforeEach(() => {
  vi.resetAllMocks(); authorize();
  const data = diagnosticAttempts(), rows = diagnosticResults(data.run);
  Object.assign(rows.items[0].result!, { score: 0.8, rawScore: 0.8, reason: 'Синтетический окончательный итог строки.' });
  vi.mocked(history.listPushEvaluatorHistory).mockResolvedValue(evaluatorHistoryPage([diagnosticHistoryEntry(data.run)]));
  vi.mocked(api.readDiagnostic).mockResolvedValue(data.run);
  vi.mocked(api.readDiagnosticResults).mockResolvedValue(rows);
  vi.mocked(api.readDiagnosticAttempts).mockResolvedValue(data);
  vi.mocked(api.readDiagnosticAttemptResult).mockImplementation(async exact => diagnosticAttemptValues(exact));
});
afterEach(() => {
  expect(profiles.getPushEvaluatorExecution).not.toHaveBeenCalled();
  expect(profiles.getPushEvaluatorExecutionResults).not.toHaveBeenCalled();
  expect(api.launchDiagnostic).not.toHaveBeenCalled();
  cleanup(); useUserStore.getState().markAnonymous(null);
});

it('lazily reads metadata, selects exact frozen-row values and returns focus without replacing editor context', async () => {
  renderPushQualityTest(<Panel />);
  fireEvent.click(await screen.findByRole('button', { name: 'Строка 17 · Завершена' }));
  const row = await screen.findByRole('region', { name: 'Сохранённые результаты пробного запуска' });
  expect(await within(row).findByText('0,8', { exact: true })).toBeTruthy();
  expect(api.readDiagnosticAttempts).not.toHaveBeenCalled(); expect(api.readDiagnosticAttemptResult).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Показать попытки модели' }));
  const open = await screen.findByRole('button', { name: 'Открыть попытку 1 для строки 17' });
  expect(api.readDiagnosticAttempts).toHaveBeenCalledWith(context, id(5), expect.any(AbortSignal));
  expect(api.readDiagnosticAttemptResult).not.toHaveBeenCalled(); fireEvent.click(open);
  expect(await within(savedValues()).findByText('0', { exact: true })).toBeTruthy();
  expect(api.readDiagnosticAttemptResult).toHaveBeenCalledWith(diagnosticAttemptContext(), expect.any(AbortSignal));
  expect(screen.getByRole('heading', { name: 'Выбрана строка 17 · CHECK_A' })).toBeTruthy();
  expect(document.activeElement).toBe(screen.getByRole('heading', { name: 'Строки и результаты попыток' }));
  expect(params().get('historyItemId')).toBe(id(101)); expect(params().get('memberId')).toBe('row:1.member');
  expect(params().get('evaluatorVersionId')).toBe(id(88)); expect(params().get('historyVersionId')).toBe(id(2));
  expect(params().get('catalogQuery')).toBe('синтетический');
  fireEvent.click(screen.getByRole('button', { name: 'К итогу строки 17' }));
  expect(document.activeElement).toBe(within(row).getByRole('heading', { name: 'Сохранённый результат', exact: true }));
  expect(params().has('attemptId')).toBe(false); expect(params().has('memberId')).toBe(false);
  expect(screen.queryByRole('region', { name: 'Сохранённый результат участника' })).toBeNull();
  expect(within(row).getByText('0,8', { exact: true })).toBeTruthy();
});

it('restores an exact attempt deep link independently of list pagination and expired source', async () => {
  vi.mocked(history.listPushEvaluatorHistory).mockResolvedValue(evaluatorHistoryPage([]));
  renderPushQualityTest(<Panel initial={base + selected} />);
  expect(await screen.findByText(diagnosticAttemptValues().values!.reason!)).toBeTruthy();
  expect(screen.getByText('Источник: срок хранения истёк.')).toBeTruthy();
  expect(api.readDiagnosticResults).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'К итогу строки 17' }));
  expect(await screen.findByText('Синтетический окончательный итог строки.')).toBeTruthy();
  expect(params().get('historyItemId')).toBe(id(101));
});

it.each([
  ['&attemptId=' + id(80), 'Участник попытки не выбран'],
  ['&attemptId=' + id(99), 'Участник попытки не выбран'],
  ['&memberId=row%3A1.member', 'Участник вызова не найден'],
  ['&attemptId=' + id(99) + '&memberId=row%3A1.member', 'Участник вызова не найден'],
  ['&attemptId=' + id(80) + '&memberId=foreign', 'Участник вызова не найден'],
  [selected + '&historyItemId=' + id(999), 'Попытка не соответствует выбранной строке'],
])('rejects incomplete/foreign selection without result fallback: %s', async (selection, message) => {
  renderPushQualityTest(<Panel initial={base + selection} />);
  expect(await screen.findByText(message)).toBeTruthy();
  expect(api.readDiagnosticAttemptResult).not.toHaveBeenCalled();
  expect(screen.queryByRole('region', { name: 'Сохранённый результат участника' })).toBeNull();
});

it('does not render the selected attempt against another existing dataset row', async () => {
  const data = diagnosticAttempts(); data.run.items.push({ ...data.run.items[0], itemId: id(102), executionItemId: id(8),
    rowEvaluationId: id(9), executionOrdinal: 2, frozenOrdinal: 26 });
  vi.mocked(api.readDiagnostic).mockResolvedValue(data.run); vi.mocked(api.readDiagnosticAttempts).mockResolvedValue(data);
  renderPushQualityTest(<Panel initial={base + selected + '&historyItemId=' + id(102)} />);
  expect(await screen.findByText('Попытка не соответствует выбранной строке')).toBeTruthy();
  expect(api.readDiagnosticAttemptResult).not.toHaveBeenCalled();
});

it('shows honest empty history and a missing member even when there are no saved attempts', async () => {
  vi.mocked(api.readDiagnosticAttempts).mockResolvedValue({ ...diagnosticAttempts(), attempts: [] });
  renderPushQualityTest(<Panel />);
  fireEvent.click(await screen.findByRole('button', { name: 'Показать попытки модели' }));
  expect(await screen.findByText(/Сохранённых попыток пока нет/)).toBeTruthy();
  expect(api.readDiagnosticAttemptResult).not.toHaveBeenCalled();
  cleanup(); renderPushQualityTest(<Panel initial={base + selected} />);
  expect(await screen.findByText('Участник вызова не найден')).toBeTruthy();
});

it('retries metadata read failures and hides previously opened values after a failed refresh', async () => {
  vi.mocked(api.readDiagnosticAttempts).mockRejectedValueOnce(new Error('503'));
  renderPushQualityTest(<Panel initial={base + selected} />);
  fireEvent.click(await screen.findByRole('button', { name: 'Повторить чтение попыток' }));
  expect(await screen.findByText(diagnosticAttemptValues().values!.reason!)).toBeTruthy();
  vi.mocked(api.readDiagnosticAttempts).mockRejectedValueOnce(new Error('503'));
  fireEvent.click(screen.getByRole('button', { name: 'Обновить список попыток' }));
  expect(await screen.findByText('Попытки пробного запуска недоступны')).toBeTruthy();
  expect(screen.queryByRole('region', { name: 'Сохранённый результат участника' })).toBeNull();
});

it.each(['revision', 'project', 'version', 'code', 'run'])('hides stale metadata before reading values: %s', async stale => {
  const data = diagnosticAttempts();
  if (stale === 'revision') data.run.revision--;
  if (stale === 'project') data.run.projectId = id(99);
  if (stale === 'version') data.run.evaluatorVersionId = id(99);
  if (stale === 'code') data.run.evaluatorCode = 'FOREIGN';
  if (stale === 'run') data.run.id = id(99);
  vi.mocked(api.readDiagnosticAttempts).mockResolvedValue(data);
  renderPushQualityTest(<Panel initial={base + selected} />);
  expect(await screen.findByText('Попытки пробного запуска недоступны')).toBeTruthy();
  expect(api.readDiagnosticAttemptResult).not.toHaveBeenCalled();
});

it('does not leak a late old attempt answer after selection changes', async () => {
  const late = deferred<ReturnType<typeof diagnosticAttemptValues>>();
  vi.mocked(api.readDiagnosticAttemptResult).mockReturnValueOnce(late.promise).mockImplementation(async exact => {
    const value = diagnosticAttemptValues(exact); value.values!.reason = 'Синтетический ответ второй попытки.'; return value;
  });
  renderPushQualityTest(<Panel initial={base + selected + '&historyItemId=' + id(101)} />);
  await waitFor(() => expect(api.readDiagnosticAttemptResult).toHaveBeenCalledTimes(1));
  fireEvent.click(screen.getByRole('button', { name: 'Открыть попытку 2 для строки 17' }));
  expect(await screen.findByText('Синтетический ответ второй попытки.')).toBeTruthy();
  await act(async () => late.resolve(diagnosticAttemptValues()));
  expect(screen.queryByText(diagnosticAttemptValues().values!.reason!)).toBeNull();
  expect(params().get('attemptId')).toBe(id(81));
});

it('hides saved values on a read error and retries only the same exact participant', async () => {
  renderPushQualityTest(<Panel initial={base + selected} />);
  expect(await screen.findByText(diagnosticAttemptValues().values!.reason!)).toBeTruthy();
  vi.mocked(api.readDiagnosticAttemptResult).mockRejectedValueOnce(new Error('503'));
  fireEvent.click(screen.getByRole('button', { name: 'Обновить результат попытки' }));
  expect(await screen.findByText('Не удалось прочитать результат попытки')).toBeTruthy();
  expect(screen.queryByText(diagnosticAttemptValues().values!.reason!)).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: 'Повторить чтение результата' }));
  expect(await screen.findByText(diagnosticAttemptValues().values!.reason!)).toBeTruthy();
  expect(api.readDiagnosticAttemptResult).toHaveBeenCalledTimes(3); expect(api.readDiagnosticAttempts).toHaveBeenCalledTimes(1);
});

it.each(['metadata', 'values'])('hides pending %s after permission revocation', async pendingStage => {
  const metadata = deferred<api.DiagnosticAttempts>(), values = deferred<ReturnType<typeof diagnosticAttemptValues>>();
  if (pendingStage === 'metadata') vi.mocked(api.readDiagnosticAttempts).mockReturnValue(metadata.promise);
  else vi.mocked(api.readDiagnosticAttemptResult).mockReturnValue(values.promise);
  renderPushQualityTest(<Panel initial={base + selected} />);
  await waitFor(() => expect(pendingStage === 'metadata' ? api.readDiagnosticAttempts : api.readDiagnosticAttemptResult).toHaveBeenCalled());
  act(() => authorize([]));
  await act(async () => { metadata.resolve(diagnosticAttempts()); values.resolve(diagnosticAttemptValues()); });
  expect(screen.getByText('Нет доступа к истории вызовов')).toBeTruthy();
  expect(screen.queryByRole('region', { name: 'Попытки пробного запуска' })).toBeNull();
  expect(screen.queryByText(diagnosticAttemptValues().values!.reason!)).toBeNull();
});

it('collapses a deep-linked attempt, clears both coordinates and returns focus', async () => {
  renderPushQualityTest(<Panel initial={base + selected} />);
  expect(await screen.findByText(diagnosticAttemptValues().values!.reason!)).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Свернуть попытки модели' }));
  expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Показать попытки модели' }));
  expect(params().has('attemptId')).toBe(false); expect(params().has('memberId')).toBe(false);
  expect(screen.queryByRole('region', { name: 'Сохранённый результат участника' })).toBeNull();
});

it('isolates profile and diagnostic caches even when exact coordinates coincide', async () => {
  const exact = diagnosticAttemptContext(), pending = deferred<ReturnType<typeof diagnosticAttemptValues>>();
  const profile = diagnosticAttemptValues(); profile.values!.reason = 'Синтетический профильный ответ.';
  vi.mocked(profiles.getPushEvaluatorAttemptResult).mockResolvedValue(profile);
  vi.mocked(api.readDiagnosticAttemptResult).mockReturnValue(pending.promise);
  const inspector = (source: 'PROFILE' | 'EVALUATOR_TEST') => <PushEvaluatorAttemptResultInspector context={exact} authScope={['reader']} enabled source={source} />;
  const view = renderPushQualityTest(inspector('PROFILE'));
  expect(await screen.findByText('Синтетический профильный ответ.')).toBeTruthy();
  view.rerender(<PushQualityTestProviders client={view.queryClient}>{inspector('EVALUATOR_TEST')}</PushQualityTestProviders>);
  await waitFor(() => expect(api.readDiagnosticAttemptResult).toHaveBeenCalled());
  expect(screen.queryByText('Синтетический профильный ответ.')).toBeNull();
  await act(async () => pending.resolve(diagnosticAttemptValues()));
  expect(await within(savedValues()).findByText(diagnosticAttemptValues().values!.reason!)).toBeTruthy();
});
