import { act, cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import React, { useState } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useUserStore } from '../../state/useUserStore';
import {
  PushEvaluatorExecutionsPanel, safeEvaluatorRunHref,
  type PushEvaluatorExecutionsPanelProps,
} from './PushEvaluatorExecutionsPanel';
import * as api from './pushEvaluatorApi';
import * as historyApi from './pushEvaluatorHistoryApi';
import * as exchangeApi from './pushEvaluatorAttemptExchangeApi';
import { attemptExchange } from './pushEvaluatorAttemptExchangeFixtures.testSupport';
import type { EvaluatorHistoryPage } from './pushEvaluatorHistoryApi';
import type { PushEvaluatorExecutionDetailV1, PushEvaluatorExecutionResultsV1, PushEvaluatorExecutionSummaryV1 } from './pushEvaluatorApi';
import { createPushQualityTestClient, PushQualityTestProviders, renderPushQualityTest } from './pushQualityTestHarness';

vi.mock('./pushEvaluatorApi', async importOriginal => ({
  ...await importOriginal<typeof api>(),
  getPushEvaluatorExecution: vi.fn(),
  getPushEvaluatorExecutionResults: vi.fn(),
  getPushEvaluatorAttemptResult: vi.fn(),
}));

vi.mock('./pushEvaluatorHistoryApi', async importOriginal => ({ ...await importOriginal<typeof historyApi>(), listPushEvaluatorHistory: vi.fn() }));

vi.mock('./pushEvaluatorAttemptExchangeApi', async original => ({ ...await original<typeof exchangeApi>(), readEvaluatorAttemptExchange: vi.fn() }));

const PROJECT = 'project-a';
const CODE = 'TOV_TITLE_LENGTH';
const RUN = 'run-a';
const ATTEMPT = 'attempt-a';
const summary = (changes: Partial<PushEvaluatorExecutionSummaryV1> = {}): PushEvaluatorExecutionSummaryV1 => ({
  projectId: PROJECT, evaluatorCode: CODE, evaluatorVersionId: 'version-a',
  evaluatorVersion: 2, runId: RUN, profileId: 'profile-a', profileName: 'Профиль A',
  profileVersion: 3, familyCode: 'LENGTH', mechanisms: ['LLM'], runStatus: 'COMPLETED',
  sourceState: 'AVAILABLE', outcomeState: 'VIOLATIONS_FOUND', runVerdict: 'REVIEW',
  totalRows: 10, processedRows: 10, findingCount: 2, semanticAttemptCount: 1,
  inputTokens: 40, outputTokens: 20, latencyMillis: 800, sharedSemanticTrace: false,
  startedAt: '2026-09-06T10:00:00Z', completedAt: '2026-09-06T10:00:01Z',
  runHref: `/ai-agent-testing/push-quality/${RUN}?projectId=${PROJECT}`,
  usageAttribution: null, ...changes,
});
const page = (items = [summary()], nextCursor: string | null = null): EvaluatorHistoryPage => ({
  schemaVersion: 'push-evaluator-history-v1', projectId: PROJECT,
  evaluatorCode: CODE, items: items.map(item => ({ entryType: 'PROFILE', occurredAt: item.startedAt, runId: item.runId,
    evaluatorVersionId: item.evaluatorVersionId, evaluatorVersion: item.evaluatorVersion, status: item.runStatus,
    profileExecution: item, diagnosticRun: null })), nextCursor, limit: 25,
});
const detail = (changes: Partial<PushEvaluatorExecutionDetailV1> = {}): PushEvaluatorExecutionDetailV1 => ({
  contractVersion: 'push-evaluator-execution-history-v1', execution: summary(), rows: [],
  llmExchanges: [{ attemptId: ATTEMPT, status: 'COMPLETED', taskType: 'SEMANTIC',
    model: 'model-a', promptVersion: 'prompt-a', llmRequestText: 'REQUEST_A',
    llmResponseText: 'RESPONSE_A', unavailableReason: null, inputTokens: 40,
    outputTokens: 20, latencyMillis: 800, startedAt: '2026-09-06T10:00:00Z',
    completedAt: '2026-09-06T10:00:01Z' }],
  immutableSourceProjection: true, rawPushIncluded: false,
  providerPayloadIncluded: false, chainOfThoughtIncluded: false, ...changes,
});
const results = (changes: Partial<PushEvaluatorExecutionResultsV1> = {}): PushEvaluatorExecutionResultsV1 => ({
  contractVersion: 'push-evaluator-execution-history-v1',
  execution: {
    projectId: PROJECT, evaluatorCode: CODE, evaluatorVersionId: 'version-a',
    evaluatorVersion: 2, runId: RUN, profileId: 'profile-a', profileName: 'Профиль A',
    profileVersion: 3, familyCode: 'LENGTH', mechanisms: ['LLM'], runStatus: 'COMPLETED',
    sourceState: 'AVAILABLE', outcomeState: 'VIOLATIONS_FOUND', runVerdict: 'REVIEW',
    totalRows: 10, processedRows: 10, findingCount: 2,
    startedAt: '2026-09-06T10:00:00Z', completedAt: '2026-09-06T10:00:01Z',
    runHref: `/ai-agent-testing/push-quality/${RUN}?projectId=${PROJECT}`,
    resultSchemaVersion: 'push-evaluator-result-envelope-v2', averageScore: null, scoreCoverage: null,
  },
  rows: [{ rowId: 'row-a', rowNumber: 2, sourceState: 'AVAILABLE',
    result: { status: 'COMPLETED', outcomeCode: 'VIOLATION', score: 20, applicable: true,
      reason: 'Заголовок превышает допустимую длину.', evidence: [{ field: 'title', quote: 'Разрешённое доказательство' }] },
    findings: [{ findingId: 'finding-a', severity: 'HIGH', verificationStatus: 'VERIFIED' }] }],
  attemptLineage: [], ...changes,
});
const setPermissions = (...permissions: string[]) => useUserStore.getState().setAuthenticatedUser({
  id: 'history-reader', name: 'Reader', email: 'reader@example.invalid', initials: 'R',
  permissions, authorizationStamp: permissions.join(':'),
});

const sharedLineageResults = (): PushEvaluatorExecutionResultsV1 => results({ attemptLineage: [{
  attemptId: ATTEMPT, status: 'COMPLETED', taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
  startedAt: '2026-09-06T10:00:00Z', completedAt: '2026-09-06T10:00:01Z',
  members: [{ evaluatorVersionId: 'version-a' }, { evaluatorVersionId: 'version-b' }],
  subjects: [
    { rowEvaluationId: 'evaluation-a', rowId: 'row-a', rowNumber: 2, evaluatorCode: CODE, evaluatorVersionId: 'version-a', itemRef: 'member-a', sourceState: 'AVAILABLE' },
    { rowEvaluationId: 'evaluation-b', rowId: 'row-b', rowNumber: 8, evaluatorCode: 'OTHER_CHECK', evaluatorVersionId: 'version-b', itemRef: 'member-b', sourceState: 'EXPIRED' },
  ], rowResultLineageStatus: 'RESULTS_RECORDED', unavailableReason: null, stageResultId: 'stage-result-a',
}] });

const StatefulPanel: React.FC<Partial<PushEvaluatorExecutionsPanelProps>> = (props) => {
  const [search, setSearch] = useState(props.search ?? '');
  return <><output data-testid="current-search">{search}</output><PushEvaluatorExecutionsPanel
    projectId={PROJECT} evaluatorCode={CODE} active {...props} search={search}
    onParametersChange={updates => {
      const params = new URLSearchParams(search);
      Object.entries(updates).forEach(([key, value]) => value == null ? params.delete(key) : params.set(key, value));
      setSearch(params.toString()); props.onParametersChange?.(updates);
    }}
  /></>;
};

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(exchangeApi.readEvaluatorAttemptExchange).mockImplementation(async context => attemptExchange(context));
  setPermissions('PUSH_QUALITY_PROFILE_READ');
  vi.mocked(historyApi.listPushEvaluatorHistory).mockResolvedValue(page());
  vi.mocked(api.getPushEvaluatorExecution).mockResolvedValue(detail());
  vi.mocked(api.getPushEvaluatorExecutionResults).mockResolvedValue(results());
  vi.mocked(api.getPushEvaluatorAttemptResult).mockImplementation(async context => ({
    ...context, contractVersion: 'push-evaluator-execution-history-v1', attemptStatus: context.stageResultId ? 'COMPLETED' : 'RUNNING',
    resultStatus: context.stageResultId ? 'UNAVAILABLE' : 'PENDING',
    unavailableReason: context.stageResultId ? 'RESULT_VALUES_NOT_PERSISTED' : 'RESULT_PENDING', values: null,
  }));
});
afterEach(() => { cleanup(); useUserStore.getState().markAnonymous(null); });

describe('PushEvaluatorExecutionsPanel', () => {
  it('refreshes the selected member when pending metadata gains an immutable result ID', async () => {
    const saved = sharedLineageResults();
    const pending: PushEvaluatorExecutionResultsV1 = { ...saved, attemptLineage: saved.attemptLineage.map(attempt => ({
      ...attempt, status: 'RUNNING', completedAt: null, stageResultId: null, rowResultLineageStatus: 'SUBJECTS_RECORDED', unavailableReason: 'RESULT_PENDING',
    })) };
    vi.mocked(api.getPushEvaluatorExecutionResults).mockResolvedValueOnce(pending).mockResolvedValue(saved);
    const client = createPushQualityTestClient();
    renderPushQualityTest(<StatefulPanel search={`runId=${RUN}&attemptId=${ATTEMPT}&memberId=member-a`} />, client);
    expect(await screen.findByText('Попытка ещё не сохранила результат.')).toBeTruthy();
    await act(async () => { await client.invalidateQueries({ queryKey: ['push-evaluator-execution', PROJECT, CODE, RUN] }); });
    expect(await screen.findByText(/снимка значений нет/)).toBeTruthy();
    expect(api.getPushEvaluatorAttemptResult).toHaveBeenCalledTimes(2);
  });
  it('loads saved member values only after selection, keeps zero separate from row score, and hides them on revoke', async () => {
    vi.mocked(api.getPushEvaluatorExecutionResults).mockResolvedValue(sharedLineageResults());
    vi.mocked(api.getPushEvaluatorAttemptResult).mockImplementation(async context => ({ ...context,
      contractVersion: 'push-evaluator-execution-history-v1', attemptStatus: 'COMPLETED', resultStatus: 'AVAILABLE', unavailableReason: null,
      values: { outputSchemaVersion: 'configurable-evaluator-score-v2', rawScore: 0, reason: 'Сохранённая причина этой попытки',
        outcome: null, reasonCode: null, rationaleCode: null, abstainReason: null, evidence: [] } }));
    renderPushQualityTest(<StatefulPanel search={`runId=${RUN}`} />);
    await screen.findByText('Заголовок превышает допустимую длину.');
    expect(api.getPushEvaluatorAttemptResult).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: 'Открыть попытку 1 для строки 2' }));
    expect(await screen.findByText('Сохранённая причина этой попытки')).toBeTruthy();
    const inspector = within(screen.getByRole('region', { name: 'Сохранённый результат участника' }));
    expect(inspector.getByText('0', { exact: true })).toBeTruthy();
    expect(api.getPushEvaluatorAttemptResult).toHaveBeenCalledTimes(1);
    expect(api.getPushEvaluatorAttemptResult).toHaveBeenCalledWith(expect.objectContaining({ attemptId: ATTEMPT,
      subject: expect.objectContaining({ itemRef: 'member-a', rowId: 'row-a' }) }));
    expect(api.getPushEvaluatorExecution).not.toHaveBeenCalled();
    act(() => setPermissions());
    expect(screen.queryByText('Сохранённая причина этой попытки')).toBeNull();
  });

  it('retries a failed member read without provider dispatch or old member fallback', async () => {
    vi.mocked(api.getPushEvaluatorExecutionResults).mockResolvedValue(sharedLineageResults());
    const unavailable = { ...sharedLineageResults().attemptLineage[0] };
    vi.mocked(api.getPushEvaluatorAttemptResult).mockRejectedValueOnce(new Error('unavailable')).mockImplementation(async context => ({
      ...context, contractVersion: 'push-evaluator-execution-history-v1', attemptStatus: unavailable.status, resultStatus: 'UNAVAILABLE',
      unavailableReason: 'RESULT_VALUES_NOT_PERSISTED', values: null,
    }));
    renderPushQualityTest(<StatefulPanel search={`runId=${RUN}&attemptId=${ATTEMPT}&memberId=member-a`} />);
    fireEvent.click(await screen.findByRole('button', { name: 'Повторить чтение результата' }));
    expect(await screen.findByText(/снимка значений нет/)).toBeTruthy();
    expect(api.getPushEvaluatorAttemptResult).toHaveBeenCalledTimes(2);
    expect(api.getPushEvaluatorExecution).not.toHaveBeenCalled();
  });
  it('does not query inactive tabs or users without profile-read', async () => {
    const client = createPushQualityTestClient();
    const props = { projectId: PROJECT, evaluatorCode: CODE, search: `runId=${RUN}`, onParametersChange: vi.fn() };
    const rendered = renderPushQualityTest(<PushEvaluatorExecutionsPanel {...props} active={false} />, client);
    await act(async () => {});
    expect(historyApi.listPushEvaluatorHistory).not.toHaveBeenCalled();
    expect(api.getPushEvaluatorExecution).not.toHaveBeenCalled();
    expect(api.getPushEvaluatorExecutionResults).not.toHaveBeenCalled();
    act(() => setPermissions('PUSH_QUALITY_LLM_TRACE_READ'));
    rendered.rerender(<PushQualityTestProviders client={client}><PushEvaluatorExecutionsPanel {...props} active /></PushQualityTestProviders>);
    expect(await screen.findByText('Нет доступа к истории вызовов')).toBeTruthy();
    expect(historyApi.listPushEvaluatorHistory).not.toHaveBeenCalled();
    expect(api.getPushEvaluatorExecution).not.toHaveBeenCalled();
    expect(api.getPushEvaluatorExecutionResults).not.toHaveBeenCalled();
  });

  it('keeps business outcome separate from completed status and never loads trace for a reader', async () => {
    renderPushQualityTest(<StatefulPanel search={`runId=${RUN}&attemptId=${ATTEMPT}`} />);
    expect(await screen.findByRole('heading', { name: 'Результат проверки' })).toBeTruthy();
    const selected = within(screen.getByRole('region', { name: 'Выбранный запуск' }));
    expect(selected.getByText('Найдены нарушения')).toBeTruthy();
    expect(selected.getByText('Завершён')).toBeTruthy();
    expect(selected.queryByText('Ошибка выполнения')).toBeNull();
    expect(selected.getByText('Нет данных · Нет записи')).toBeTruthy();
    expect(selected.getByRole('link', { name: 'Открыть аудит запуска' }).getAttribute('href')).toBe(summary().runHref);
    expect(api.getPushEvaluatorExecution).not.toHaveBeenCalled();
    expect(screen.queryByText('REQUEST_A')).toBeNull();
    expect(await screen.findByText('Заголовок превышает допустимую длину.')).toBeTruthy();
    expect(screen.getByText('Разрешённое доказательство')).toBeTruthy();
    expect(api.getPushEvaluatorExecutionResults).toHaveBeenCalledWith(PROJECT, CODE, RUN);
  });

  it('renders the persisted warning verdict from the mixed history contract', async () => {
    vi.mocked(historyApi.listPushEvaluatorHistory).mockResolvedValue(page([summary({ runVerdict: 'WARN' })]));
    vi.mocked(api.getPushEvaluatorExecution).mockResolvedValue(detail({ execution: summary({ runVerdict: 'WARN' }) }));
    vi.mocked(api.getPushEvaluatorExecutionResults).mockResolvedValue(results({ execution: {
      ...results().execution, runVerdict: 'WARN',
    } }));
    renderPushQualityTest(<StatefulPanel search={`runId=${RUN}`} />);
    const selected = within(await screen.findByRole('region', { name: 'Выбранный запуск' }));
    expect(await selected.findByText('Предупреждение')).toBeTruthy();
  });

  it('restores exact run and member, but reads only the explicitly opened physical exchange', async () => {
    setPermissions('PUSH_QUALITY_PROFILE_READ', 'PUSH_QUALITY_LLM_TRACE_READ');
    const value = sharedLineageResults();
    value.attemptLineage.push({ ...value.attemptLineage[0], attemptId: 'attempt-b' });
    vi.mocked(api.getPushEvaluatorExecutionResults).mockResolvedValue(value);
    vi.mocked(exchangeApi.readEvaluatorAttemptExchange).mockImplementation(async context => ({
      ...attemptExchange(context), request: { state: 'SAVED', text: context.attemptId === 'attempt-b' ? 'REQUEST_B' : 'REQUEST_A', unavailableReason: null },
    }));
    renderPushQualityTest(<StatefulPanel search={`runId=${RUN}&attemptId=attempt-b&memberId=member-a`} />);
    const button = await screen.findByRole('button', { name: 'Показать запрос и ответ' });
    expect(exchangeApi.readEvaluatorAttemptExchange).not.toHaveBeenCalled(); fireEvent.click(button);
    expect(await screen.findByText('REQUEST_B')).toBeTruthy(); expect(screen.queryByText('REQUEST_A')).toBeNull();
    fireEvent.click(screen.getByText('Попытка 1 · Завершено · общий вызов').closest('summary')!);
    const first = screen.getByText('Попытка 1 · Завершено · общий вызов').closest('details')!;
    fireEvent.click(within(first).getByRole('button', { name: 'Строка 2 · TOV_TITLE_LENGTH' }));
    expect(screen.queryByText('REQUEST_B')).toBeNull();
    fireEvent.click(await screen.findByRole('button', { name: 'Показать запрос и ответ' }));
    expect(await screen.findByText('REQUEST_A')).toBeTruthy();
    expect(screen.getByTestId('current-search').textContent).toContain(`attemptId=${ATTEMPT}`);
    expect(api.getPushEvaluatorExecution).not.toHaveBeenCalled();
    expect(exchangeApi.readEvaluatorAttemptExchange).toHaveBeenCalledTimes(2);
  });

  it('rejects a foreign attempt instead of silently showing a different payload', async () => {
    setPermissions('PUSH_QUALITY_PROFILE_READ', 'PUSH_QUALITY_LLM_TRACE_READ');
    renderPushQualityTest(<StatefulPanel search={`runId=${RUN}&attemptId=foreign`} />);
    expect(await screen.findByText('Попытка не найдена')).toBeTruthy();
    expect(screen.queryByText('REQUEST_A')).toBeNull();
  });

  it('loads cursor pages without duplicate executions and resets cursor/selection when filters change', async () => {
    const second = summary({ runId: 'run-b' });
    vi.mocked(historyApi.listPushEvaluatorHistory).mockImplementation(async (_project, _code, filters) => {
      if (filters?.status === 'FAILED') return page([summary({ runId: 'run-failed', runStatus: 'FAILED' })]);
      return filters?.cursor ? page([summary(), second]) : page([summary()], 'cursor-2');
    });
    renderPushQualityTest(<StatefulPanel search={`runId=${RUN}&attemptId=${ATTEMPT}`} />);
    fireEvent.click(await screen.findByRole('button', { name: 'Показать ещё запуски' }));
    expect(await screen.findByRole('button', { name: 'Открыть запуск run-b' })).toBeTruthy();
    expect(screen.getAllByRole('button', { name: `Открыть запуск ${RUN}` })).toHaveLength(1);
    expect(historyApi.listPushEvaluatorHistory).toHaveBeenCalledWith(PROJECT, CODE, { limit: 25, cursor: 'cursor-2' });
    fireEvent.change(screen.getByLabelText('Состояние запуска'), { target: { value: 'FAILED' } });
    fireEvent.click(screen.getByRole('button', { name: 'Применить фильтры' }));
    expect(await screen.findByRole('button', { name: 'Открыть запуск run-failed' })).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Открыть запуск run-b' })).toBeNull();
    expect(screen.getByTestId('current-search').textContent).toBe('executionStatus=FAILED');
    expect(historyApi.listPushEvaluatorHistory).toHaveBeenLastCalledWith(PROJECT, CODE, { limit: 25, status: 'FAILED' });
  });

  it('passes URL-backed version/profile/run/time filters to the API and validates inverted periods', async () => {
    const params = new URLSearchParams({ executionVersion: '3', executionStatus: 'COMPLETED', executionProfileId: 'profile-b', executionRunId: 'run-b', executionFrom: '2026-09-01T00:00:00Z', executionTo: '2026-09-06T00:00:00Z' });
    renderPushQualityTest(<StatefulPanel search={params.toString()} />);
    await waitFor(() => expect(historyApi.listPushEvaluatorHistory).toHaveBeenCalledWith(PROJECT, CODE, {
      limit: 25, version: 3, status: 'COMPLETED', profileId: 'profile-b', runId: 'run-b',
      from: '2026-09-01T00:00:00.000Z', to: '2026-09-06T00:00:00.000Z',
    }));
    fireEvent.change(screen.getByLabelText('С даты'), { target: { value: '2026-09-20T12:00' } });
    fireEvent.click(screen.getByRole('button', { name: 'Применить фильтры' }));
    expect(await screen.findByText('Начало периода должно быть раньше окончания.')).toBeTruthy();
    expect(historyApi.listPushEvaluatorHistory).toHaveBeenCalledTimes(1);
  });

  it('does not send malformed version/status filters and gives a reset action', async () => {
    renderPushQualityTest(<StatefulPanel search="executionVersion=-1" />);
    expect(await screen.findByText('Укажите положительный номер версии.')).toBeTruthy();
    expect(historyApi.listPushEvaluatorHistory).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: 'Сбросить' }));
    expect(await screen.findByRole('button', { name: `Открыть запуск ${RUN}` })).toBeTruthy();
  });

  it('fetches deep-link results outside the current list without requiring trace-read', async () => {
    vi.mocked(api.getPushEvaluatorExecutionResults).mockResolvedValue(results({ execution: {
      ...results().execution, runId: 'older-run', profileName: 'Старый профиль',
    } }));
    renderPushQualityTest(<StatefulPanel search="runId=older-run" />);
    expect(await screen.findByText('Старый профиль v3')).toBeTruthy();
    expect(api.getPushEvaluatorExecutionResults).toHaveBeenCalledWith(PROJECT, CODE, 'older-run');
    expect(api.getPushEvaluatorExecution).not.toHaveBeenCalled();
  });

  it('removes exact trace immediately when trace permission is revoked', async () => {
    setPermissions('PUSH_QUALITY_PROFILE_READ', 'PUSH_QUALITY_LLM_TRACE_READ');
    vi.mocked(api.getPushEvaluatorExecutionResults).mockResolvedValue(sharedLineageResults());
    renderPushQualityTest(<StatefulPanel search={`runId=${RUN}&attemptId=${ATTEMPT}&memberId=member-a`} />);
    fireEvent.click(await screen.findByRole('button', { name: 'Показать запрос и ответ' }));
    expect(await screen.findByText('REQUEST_A')).toBeTruthy(); act(() => setPermissions('PUSH_QUALITY_PROFILE_READ'));
    expect(screen.queryByText('REQUEST_A')).toBeNull(); expect(await screen.findByRole('heading', { name: 'Результат проверки' })).toBeTruthy();
    expect(api.getPushEvaluatorExecution).not.toHaveBeenCalled();
  });

  it('does not render a mismatched project response or retain previous project payload', async () => {
    setPermissions('PUSH_QUALITY_PROFILE_READ', 'PUSH_QUALITY_LLM_TRACE_READ');
    vi.mocked(api.getPushEvaluatorExecutionResults).mockResolvedValue(sharedLineageResults());
    const client = createPushQualityTestClient();
    const props = { projectId: PROJECT, evaluatorCode: CODE, active: true, search: `runId=${RUN}&attemptId=${ATTEMPT}&memberId=member-a`, onParametersChange: vi.fn() };
    const rendered = renderPushQualityTest(<PushEvaluatorExecutionsPanel {...props} />, client);
    fireEvent.click(await screen.findByRole('button', { name: 'Показать запрос и ответ' }));
    expect(await screen.findByText('REQUEST_A')).toBeTruthy();
    rendered.rerender(<PushQualityTestProviders client={client}><PushEvaluatorExecutionsPanel {...props} projectId="project-b" /></PushQualityTestProviders>);
    expect(screen.queryByText('REQUEST_A')).toBeNull(); expect(await screen.findByText('История не загрузилась')).toBeTruthy();
    expect(await screen.findByText('Результаты запуска не загрузились')).toBeTruthy(); expect(exchangeApi.readEvaluatorAttemptExchange).toHaveBeenCalledTimes(1);
  });

  it('shows deterministic/shared/source states from server fields without inventing row links', async () => {
    vi.mocked(historyApi.listPushEvaluatorHistory).mockResolvedValue(page([summary({
      semanticAttemptCount: 0, mechanisms: ['DETERMINISTIC'], sharedSemanticTrace: true, sourceState: 'EXPIRED',
    })]));
    vi.mocked(api.getPushEvaluatorExecutionResults).mockResolvedValue(results({ execution: {
      ...results().execution, mechanisms: ['DETERMINISTIC'], sourceState: 'EXPIRED',
    } }));
    renderPushQualityTest(<StatefulPanel search={`runId=${RUN}`} />);
    expect(await screen.findByText('Языковая модель не использовалась.')).toBeTruthy();
    expect(screen.getByText('Срок хранения источника истёк')).toBeTruthy();
    expect(screen.getByText(/Общий вызов модели участвовал/)).toBeTruthy();
    expect(screen.queryByRole('link', { name: /строк/i })).toBeNull();
  });

  it('retains filters on a failed list query and retries the same slice', async () => {
    vi.mocked(historyApi.listPushEvaluatorHistory).mockRejectedValueOnce(new Error('offline')).mockResolvedValue(page([]));
    renderPushQualityTest(<StatefulPanel search="executionStatus=FAILED" />);
    fireEvent.click(await screen.findByRole('button', { name: 'Повторить загрузку истории' }));
    expect(await screen.findByText('По этим фильтрам вызовов нет')).toBeTruthy();
    expect(historyApi.listPushEvaluatorHistory).toHaveBeenLastCalledWith(PROJECT, CODE, { limit: 25, status: 'FAILED' });
  });

  it('shows durable evaluator membership without inventing attempt-to-row links', async () => {
    vi.mocked(api.getPushEvaluatorExecutionResults).mockResolvedValue(results({ attemptLineage: [{
      attemptId: ATTEMPT, status: 'COMPLETED', taskType: 'SEMANTIC',
      startedAt: '2026-09-06T10:00:00Z', completedAt: '2026-09-06T10:00:01Z',
      members: [{ evaluatorVersionId: 'version-a' }, { evaluatorVersionId: 'version-b' }],
      rowResultLineageStatus: 'UNAVAILABLE', unavailableReason: 'ROW_RESULT_MEMBERS_NOT_PERSISTED',
      subjects: [], stageResultId: null,
    }] }));
    renderPushQualityTest(<StatefulPanel search={`runId=${RUN}`} />);
    expect(await screen.findByText('Строки и результаты попыток')).toBeTruthy();
    expect(screen.getByText('version-b')).toBeTruthy();
    expect(screen.getByText(/Связь с отдельными строками не сохранена/)).toBeTruthy();
    expect(screen.queryByRole('link', { name: /строк/i })).toBeNull();
    expect(api.getPushEvaluatorExecution).not.toHaveBeenCalled();
  });

  it('opens the exact shared member from a row and returns focus without reading restricted trace', async () => {
    const value = sharedLineageResults();
    vi.mocked(api.getPushEvaluatorExecutionResults).mockResolvedValue(value);
    renderPushQualityTest(<StatefulPanel search={`runId=${RUN}&executionStatus=COMPLETED`} />);
    fireEvent.click(await screen.findByText(/Строка 2 ·/, { selector: 'summary' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Открыть попытку 1 для строки 2' }));
    expect(await screen.findByRole('heading', { name: 'Выбрана строка 2 · TOV_TITLE_LENGTH' })).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Строки и результаты попыток' })).toBe(document.activeElement);
    const params = new URLSearchParams(screen.getByTestId('current-search').textContent!);
    expect(params.get('attemptId')).toBe(ATTEMPT); expect(params.get('memberId')).toBe('member-a');
    expect(params.get('executionStatus')).toBe('COMPLETED');
    expect(screen.getByText('stage-result-a')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'К итогу строки 2' }));
    expect(document.activeElement?.tagName).toBe('SUMMARY');
    fireEvent.click(screen.getByRole('button', { name: 'Строка 8 · OTHER_CHECK' }));
    expect(await screen.findByRole('heading', { name: 'Выбрана строка 8 · OTHER_CHECK' })).toBeTruthy();
    expect(screen.queryByRole('button', { name: /К итогу строки/ })).toBeNull();
    expect(api.getPushEvaluatorExecution).not.toHaveBeenCalled();
  });

  it('rejects a foreign member deep link without showing a fallback model payload', async () => {
    setPermissions('PUSH_QUALITY_PROFILE_READ', 'PUSH_QUALITY_LLM_TRACE_READ');
    vi.mocked(api.getPushEvaluatorExecutionResults).mockResolvedValue(sharedLineageResults());
    renderPushQualityTest(<StatefulPanel search={`runId=${RUN}&attemptId=${ATTEMPT}&memberId=foreign`} />);
    expect(await screen.findByText('Участник вызова не найден')).toBeTruthy();
    expect(screen.queryByText('REQUEST_A')).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Строка 2 · TOV_TITLE_LENGTH' }));
    expect(screen.queryByText('REQUEST_A')).toBeNull();
    fireEvent.click(await screen.findByRole('button', { name: 'Показать запрос и ответ' }));
    expect(await screen.findByText('REQUEST_A')).toBeTruthy();
    expect(screen.queryByText('Участник вызова не найден')).toBeNull();
  });

  it('retains a failed exact attempt without confusing missing exchange with a foreign attempt', async () => {
    setPermissions('PUSH_QUALITY_PROFILE_READ', 'PUSH_QUALITY_LLM_TRACE_READ');
    const value = sharedLineageResults();
    value.attemptLineage[0] = { ...value.attemptLineage[0], status: 'INVALID_OUTPUT', stageResultId: null,
      rowResultLineageStatus: 'SUBJECTS_RECORDED', unavailableReason: 'RESULT_NOT_PRODUCED' };
    vi.mocked(api.getPushEvaluatorExecutionResults).mockResolvedValue(value);
    vi.mocked(exchangeApi.readEvaluatorAttemptExchange).mockImplementation(async context => ({ ...attemptExchange(context),
      request: { state: 'UNAVAILABLE', text: null, unavailableReason: 'TRACE_NOT_PERSISTED' },
      response: { state: 'UNAVAILABLE', text: null, unavailableReason: 'TRACE_NOT_PERSISTED' }, metadata: null, usage: null }));
    renderPushQualityTest(<StatefulPanel search={`runId=${RUN}&attemptId=${ATTEMPT}&memberId=member-a`} />);
    fireEvent.click(await screen.findByRole('button', { name: 'Показать запрос и ответ' }));
    expect(await screen.findByText(/Запрос не сохранён или недоступен/)).toBeTruthy();
    expect(screen.queryByText('Попытка не найдена')).toBeNull();
    expect(screen.getAllByText('Попытка завершена без сохранённого результата.').length).toBeGreaterThan(0);
  });

  it('shows a result error without hiding the list and retries only the safe result request', async () => {
    vi.mocked(api.getPushEvaluatorExecutionResults).mockRejectedValueOnce(new Error('503')).mockResolvedValue(results());
    renderPushQualityTest(<StatefulPanel search={`runId=${RUN}`} />);
    fireEvent.click(await screen.findByRole('button', { name: 'Повторить загрузку результатов' }));
    expect(await screen.findByText('Заголовок превышает допустимую длину.')).toBeTruthy();
    expect(screen.getByRole('button', { name: `Открыть запуск ${RUN}` })).toBeTruthy();
    expect(historyApi.listPushEvaluatorHistory).toHaveBeenCalledTimes(1);
    expect(api.getPushEvaluatorExecution).not.toHaveBeenCalled();
  });

  it('refreshes the selected result together with history without requesting a forbidden trace', async () => {
    renderPushQualityTest(<StatefulPanel search={`runId=${RUN}`} />);
    expect(await screen.findByText('Заголовок превышает допустимую длину.')).toBeTruthy();
    vi.mocked(api.getPushEvaluatorExecutionResults).mockResolvedValue(results({ rows: [
      { ...results().rows[0], result: { ...results().rows[0].result, reason: 'Обновлённый результат.' } },
    ] }));
    fireEvent.click(screen.getByRole('button', { name: 'Обновить историю' }));
    expect(await screen.findByText('Обновлённый результат.')).toBeTruthy();
    expect(historyApi.listPushEvaluatorHistory).toHaveBeenCalledTimes(2);
    expect(api.getPushEvaluatorExecutionResults).toHaveBeenCalledTimes(2);
    expect(api.getPushEvaluatorExecution).not.toHaveBeenCalled();
  });
});

describe('safeEvaluatorRunHref', () => {
  it('accepts only a canonical link to the requested run and project', () => {
    const path = `/ai-agent-testing/push-quality/${RUN}?projectId=${PROJECT}`;
    expect(safeEvaluatorRunHref(path, PROJECT, RUN)).toBe(path);
    for (const unsafe of ['javascript:alert(1)', '//evil.invalid/x', '/\\evil.invalid/x',
      '/other', `/ai-agent-testing/push-quality/foreign?projectId=${PROJECT}`,
      `/ai-agent-testing/push-quality/${RUN}?projectId=foreign`]) {
      expect(safeEvaluatorRunHref(unsafe, PROJECT, RUN)).toBeUndefined();
    }
  });
});
