import React, { useState } from 'react';
import { act, cleanup, fireEvent, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { useUserStore } from '../../state/useUserStore';
import { PushEvaluatorDiagnosticResultsPanel } from './PushEvaluatorDiagnosticResultsPanel';
import * as api from './pushEvaluatorDiagnosticApi';
import { diagnosticContext as context, diagnosticId as id, diagnosticResults, diagnosticResultEnvelope, diagnosticRun, deferred } from './pushEvaluatorDiagnosticFixtures.testSupport';
import { renderPushQualityTest, PushQualityTestProviders } from './pushQualityTestHarness';

vi.mock('./pushEvaluatorDiagnosticApi', async original => ({ ...await original<typeof api>(), readDiagnosticResults: vi.fn() }));
const run = diagnosticRun('COMPLETED');
const authorize = (permissions = ['PUSH_QUALITY_PROFILE_READ'], stamp = 'a') => useUserStore.getState().setAuthenticatedUser({
  id: 'saved-reader', name: 'Читатель', email: '', initials: 'Ч', permissions, authorizationStamp: stamp,
});
const props = { context, run, itemId: run.items[0].itemId, onItemChange: vi.fn() };
beforeEach(() => { vi.resetAllMocks(); authorize(); vi.mocked(api.readDiagnosticResults).mockResolvedValue(diagnosticResults()); });
afterEach(() => { cleanup(); useUserStore.getState().markAnonymous(null); });

it('shows saved numeric-v2 zero and evidence without inventing a missing categorical outcome', async () => {
  renderPushQualityTest(<PushEvaluatorDiagnosticResultsPanel {...props} />);
  expect(await screen.findByText('Основная мысль неясна без дополнительных пояснений.')).toBeTruthy();
  expect(screen.getByText('То самое предложение')).toBeTruthy();
  expect(screen.getByText('0')).toBeTruthy(); expect(screen.getByText('Завершена')).toBeTruthy();
  expect(screen.getByText(/Срок хранения источника истёк/)).toBeTruthy();
  expect(screen.queryByText('Ошибка выполнения')).toBeNull();
  expect(screen.queryByText('Итог проверки')).toBeNull(); expect(screen.queryByText(/Не сохранён|Не сохранена/)).toBeNull();
  expect(screen.getByText('Применимо')).toBeTruthy();
  expect(document.activeElement).toBe(screen.getByRole('heading', { name: 'Сохранённый результат' }));
  expect(api.readDiagnosticResults).toHaveBeenCalledWith(context, run.id, expect.any(AbortSignal));
  fireEvent.click(screen.getByRole('button', { name: 'Свернуть результат' }));
  expect(props.onItemChange).toHaveBeenCalledWith(null);
});

it('keeps a categorical v1 outcome separate from the execution state', async () => {
  const saved = diagnosticResults();
  Object.assign(saved.items[0].result!, { resultSchemaVersion: 'push-evaluator-result-envelope-v1', outcomeCode: 'VIOLATION',
    rawScore: null, scoreScaleVersion: null, reason: null, evidence: [] });
  vi.mocked(api.readDiagnosticResults).mockResolvedValue(saved);
  renderPushQualityTest(<PushEvaluatorDiagnosticResultsPanel {...props} />);
  expect(await screen.findByText('Нарушение')).toBeTruthy(); expect(screen.getByText('Итог проверки')).toBeTruthy();
  expect(screen.getByText('0')).toBeTruthy(); expect(screen.getByText('Завершена')).toBeTruthy();
});

it('shows a saved non-applicable numeric row as not called, not a lost score or a zero', async () => {
  const saved = diagnosticResults(); saved.items[0].result = diagnosticResultEnvelope(run, false);
  vi.mocked(api.readDiagnosticResults).mockResolvedValue(saved);
  renderPushQualityTest(<PushEvaluatorDiagnosticResultsPanel {...props} />);
  expect(await screen.findByText('Неприменимо')).toBeTruthy(); expect(screen.getByText('Не вызывалась')).toBeTruthy();
  expect(screen.getByText('Не рассчитывается для неприменимой строки')).toBeTruthy();
  expect(screen.queryByText('0')).toBeNull(); expect(screen.queryByText(/не сохран/i)).toBeNull();
  expect(screen.queryByText('Сохранённый результат отсутствует')).toBeNull();
  expect(screen.queryByText('Итог проверки')).toBeNull();
});

it('focuses an opened result but retains the selector focus across consecutive item changes', async () => {
  const saved = diagnosticResults();
  saved.run.items.push({ ...saved.run.items[0], itemId: id(102), executionItemId: id(8), rowEvaluationId: id(9), executionOrdinal: 2, frozenOrdinal: 26 });
  saved.run.progress.total = 2; saved.run.progress.completed = 2;
  saved.items.push({ ...saved.items[0], itemId: id(102), executionItemId: id(8) });
  vi.mocked(api.readDiagnosticResults).mockResolvedValue(saved);
  const Harness = () => { const [itemId, setItem] = useState(''); return <>
    <button onClick={() => setItem(run.items[0].itemId)}>Открыть</button>
    <PushEvaluatorDiagnosticResultsPanel {...props} run={saved.run} itemId={itemId} onItemChange={value => setItem(value ?? '')} />
  </>; };
  renderPushQualityTest(<Harness />); fireEvent.click(screen.getByRole('button', { name: 'Открыть' }));
  await screen.findByText('То самое предложение');
  expect(document.activeElement).toBe(screen.getByRole('heading', { name: 'Сохранённый результат' }));
  const select = screen.getByLabelText('Строка результата'); select.focus();
  for (const itemId of [id(102), run.items[0].itemId, id(102)]) {
    fireEvent.change(select, { target: { value: itemId } });
    expect(document.activeElement).toBe(select);
    expect((select as HTMLSelectElement).value).toBe(itemId);
  }
});

it('does not request a result until explicitly selected or without read permission', () => {
  renderPushQualityTest(<PushEvaluatorDiagnosticResultsPanel {...props} itemId="" />);
  expect(api.readDiagnosticResults).not.toHaveBeenCalled(); cleanup(); authorize([]);
  renderPushQualityTest(<PushEvaluatorDiagnosticResultsPanel {...props} />);
  expect(screen.getByText('Нет доступа к сохранённым результатам')).toBeTruthy();
  expect(api.readDiagnosticResults).not.toHaveBeenCalled();
});

it('explains a failed preparation from its server code without showing a fabricated score', async () => {
  const failed = diagnosticResults(diagnosticRun('FAILED'));
  failed.run.items[0].failureCode = 'TEST_SOURCE_RETENTION_EXPIRED'; failed.items[0].sourceState = 'UNKNOWN';
  vi.mocked(api.readDiagnosticResults).mockResolvedValue(failed);
  renderPushQualityTest(<PushEvaluatorDiagnosticResultsPanel {...props} run={failed.run} />);
  expect(await screen.findByText('Срок хранения исходных данных истёк до выполнения проверки.')).toBeTruthy();
  expect(screen.getByText('Ошибка выполнения')).toBeTruthy(); expect(screen.getByText('Результат не получен')).toBeTruthy();
  expect(screen.queryByText('Оценка')).toBeNull(); expect(screen.queryByText('0')).toBeNull();
});

it('does not turn a lost completed envelope into success or zero', async () => {
  const lost = diagnosticResults(); lost.items[0].availability = 'UNAVAILABLE'; lost.items[0].result = null;
  vi.mocked(api.readDiagnosticResults).mockResolvedValue(lost);
  renderPushQualityTest(<PushEvaluatorDiagnosticResultsPanel {...props} />);
  expect(await screen.findByText('Сохранённый результат отсутствует')).toBeTruthy();
  expect(screen.queryByText('0')).toBeNull(); expect(screen.queryByText('Оценка')).toBeNull();
});

it('keeps an invalid deep-linked item explicit and allows selecting the real row', async () => {
  const Harness = () => { const [itemId, setItem] = useState(id(999)); return <PushEvaluatorDiagnosticResultsPanel {...props} itemId={itemId} onItemChange={value => setItem(value ?? '')} />; };
  renderPushQualityTest(<Harness />);
  expect(await screen.findByText('Строка не найдена в этом запуске')).toBeTruthy();
  expect(screen.queryByText('То самое предложение')).toBeNull();
  fireEvent.change(screen.getByLabelText('Строка результата'), { target: { value: run.items[0].itemId } });
  expect(await screen.findByText('То самое предложение')).toBeTruthy();
  expect(api.readDiagnosticResults).toHaveBeenCalledTimes(1);
});

it('retries a read outage without invoking any command', async () => {
  vi.mocked(api.readDiagnosticResults).mockRejectedValueOnce(new api.DiagnosticApiError(503));
  renderPushQualityTest(<PushEvaluatorDiagnosticResultsPanel {...props} />);
  fireEvent.click(await screen.findByRole('button', { name: 'Повторить загрузку результата' }));
  expect(await screen.findByText('То самое предложение')).toBeTruthy();
  expect(api.readDiagnosticResults).toHaveBeenCalledTimes(2);
});

it('removes cached content synchronously on permission revocation', async () => {
  renderPushQualityTest(<PushEvaluatorDiagnosticResultsPanel {...props} />);
  await screen.findByText('То самое предложение');
  act(() => authorize([], 'revoked'));
  expect(screen.queryByText('То самое предложение')).toBeNull();
  expect(screen.getByText('Нет доступа к сохранённым результатам')).toBeTruthy();
});

it('does not show a late previous-project response under a new context', async () => {
  const pending = deferred<api.DiagnosticResults>();
  vi.mocked(api.readDiagnosticResults).mockReturnValueOnce(pending.promise).mockRejectedValue(new api.DiagnosticApiError(404));
  const view = renderPushQualityTest(<PushEvaluatorDiagnosticResultsPanel {...props} />);
  await waitFor(() => expect(api.readDiagnosticResults).toHaveBeenCalledTimes(1));
  view.rerender(<PushQualityTestProviders client={view.queryClient}><PushEvaluatorDiagnosticResultsPanel {...props} context={{ ...context, projectId: id(99) }} /></PushQualityTestProviders>);
  await act(async () => pending.resolve(diagnosticResults()));
  expect(await screen.findByText('Сохранённый результат недоступен')).toBeTruthy();
  expect(screen.queryByText('То самое предложение')).toBeNull();
});

it('rejects an older result snapshot after the manifest has advanced', async () => {
  renderPushQualityTest(<PushEvaluatorDiagnosticResultsPanel {...props} run={{ ...run, revision: 4 }} />);
  expect(await screen.findByText('Получен более ранний снимок запуска. Обновите результат.')).toBeTruthy();
  expect(screen.queryByText('То самое предложение')).toBeNull();
});
