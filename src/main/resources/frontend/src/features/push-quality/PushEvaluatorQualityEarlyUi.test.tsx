import {
  cleanup,
  fireEvent,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID,
  PUSH_EVALUATOR_QUALITY_FIXTURE_COMPARISON_ID,
  PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE,
  PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID,
} from './pushEvaluatorQualityContractFixtures';
import { ContractFixtureClient } from './pushEvaluatorQualityFixtureClient';
import type { PushEvaluatorQualityRuntime } from './pushEvaluatorQualityRuntime';
import { PushEvaluatorDetailWorkspace } from './PushEvaluatorDetailWorkspace';
import { PushEvaluatorQualityComparisonWorkspace } from './PushEvaluatorQualityComparisonWorkspace';
import { PushEvaluatorQualityMatrixWorkspace } from './PushEvaluatorQualityMatrixWorkspace';
import { PushQualityAnnotationBatchesWorkspace } from './PushQualityAnnotationBatchesWorkspace';
import { PushQualityAnnotationWorkspace } from './PushQualityAnnotationWorkspace';
import { renderPushQualityTest } from './pushQualityTestHarness';

const mocks = vi.hoisted(() => ({
  getProjects: vi.fn(),
}));

vi.mock('../tms/api/testCaseApi', async (importOriginal) => {
  const original = await importOriginal<typeof import('../tms/api/testCaseApi')>();
  return { ...original, getProjects: mocks.getProjects };
});

const runtime: PushEvaluatorQualityRuntime = {
  earlyUiEnabled: true,
  fixtureMode: true,
  fixtureScenario: 'normal-pair',
  source: 'LOCAL_TEST',
};

beforeEach(() => {
  vi.clearAllMocks();
  mocks.getProjects.mockResolvedValue([{
    id: PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID,
    name: 'Fixture project',
    key: 'FIX',
    description: 'Synthetic',
    isArchived: false,
  }]);
  useTestCasesStore.getState().setSelectedProjectId(
    PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID,
  );
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  document.body.style.overflow = '';
  window.history.replaceState({}, '', '/');
});

describe('push evaluator quality early UI', () => {
  it('shows only queues owned by the selected Golden program', async () => {
    const goldenProgramId = '75730000-0000-4000-8000-000000000099';
    const client = new ContractFixtureClient('normal-pair');
    vi.spyOn(client, 'listAnnotationBatches').mockResolvedValue({
      items: [{
        batchId: PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID,
        evaluatorCode: PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE,
        source: 'GOLDEN',
        goldenProgramId,
        status: 'LABELING',
        targetCount: 120,
        completedCount: 14,
        disagreementCount: 2,
        pilotSnapshotId: null,
        createdAt: '2026-09-01T03:00:00Z',
      }, {
        batchId: '75730000-0000-4000-8000-000000000098',
        evaluatorCode: 'TOV_NOT_THIS_PROGRAM',
        source: 'PRODUCTION',
        goldenProgramId: null,
        status: 'LABELING',
        targetCount: 200,
        completedCount: 20,
        disagreementCount: 1,
        pilotSnapshotId: null,
        createdAt: '2026-09-01T02:00:00Z',
      }],
      nextCursor: null,
      hasMore: false,
    });
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/annotation-batches?projectId=${PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID}`
      + `&goldenProgramId=${goldenProgramId}`,
    );

    renderPushQualityTest(
      <PushQualityAnnotationBatchesWorkspace runtime={runtime} client={client} />,
    );

    expect(await screen.findByRole('heading', {
      name: 'Golden-разметка всех LLM-проверок',
    })).toBeTruthy();
    expect(screen.getByText(PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE)).toBeTruthy();
    expect(screen.queryByText('TOV_NOT_THIS_PROGRAM')).toBeNull();
    const link = screen.getByRole('link', { name: 'Открыть мою очередь' });
    expect(link.getAttribute('href')).toContain(`goldenProgramId=${goldenProgramId}`);
  });

  it('selects an operational Matrix cell without confusing it with comparisonId', async () => {
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/check-matrix?projectId=${PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID}`,
    );
    renderPushQualityTest(
      <PushEvaluatorQualityMatrixWorkspace
        runtime={runtime}
        client={new ContractFixtureClient('normal-pair')}
      />,
    );

    const matrix = await screen.findByRole('table');
    expect(screen.getByRole('button', { name: 'Обновить Matrix' })
      .getAttribute('data-button-height')).toBe('auto');
    expect(within(matrix).getByText('Длина заголовка')).toBeTruthy();
    const matrixCells = within(matrix).getAllByRole('button', {
      name: /Длина заголовка:/,
    });
    expect(matrixCells[0].getAttribute('tabindex')).toBe('0');
    expect(matrixCells[1].getAttribute('tabindex')).toBe('-1');
    matrixCells[0].focus();
    fireEvent.keyDown(matrixCells[0], { key: 'ArrowRight' });
    expect(document.activeElement).toBe(matrixCells[1]);
    fireEvent.click(matrixCells[0]);
    await waitFor(() => {
      const params = new URLSearchParams(window.location.search);
      expect(params.get('evaluator')).toBe(PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE);
      expect(params.get('operationalRunId')).toMatch(/^bbbbbbbb-/);
      expect(params.get('comparisonId')).toBeNull();
    });
    expect(await screen.findByRole('heading', { name: 'Длина заголовка' })).toBeTruthy();
    expect(screen.getByRole('link', { name: /Открыть проверку/ }).getAttribute('href'))
      .toContain('/evaluators/TOV_TITLE_LENGTH?');
    const close = screen.getByRole('button', { name: 'Закрыть preview' });
    fireEvent.keyDown(close, { key: 'Escape' });
    await waitFor(() => {
      expect(screen.queryByRole('heading', { name: 'Длина заголовка' })).toBeNull();
      expect(document.activeElement).toBe(matrixCells[0]);
    });
  });

  it('owns modal focus and background scroll in the mobile Matrix preview', async () => {
    const listeners = new Set<(event: MediaQueryListEvent) => void>();
    vi.stubGlobal('matchMedia', vi.fn().mockReturnValue({
      matches: true,
      media: '(max-width: 767px)',
      onchange: null,
      addEventListener: (_: string, listener: (event: MediaQueryListEvent) => void) => {
        listeners.add(listener);
      },
      removeEventListener: (_: string, listener: (event: MediaQueryListEvent) => void) => {
        listeners.delete(listener);
      },
      addListener: vi.fn(),
      removeListener: vi.fn(),
      dispatchEvent: vi.fn(),
    }));
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/check-matrix?projectId=${PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID}`,
    );
    renderPushQualityTest(
      <PushEvaluatorQualityMatrixWorkspace
        runtime={runtime}
        client={new ContractFixtureClient('normal-pair')}
      />,
    );

    const matrix = await screen.findByRole('table');
    const opener = within(matrix).getAllByRole('button', {
      name: /Длина заголовка:/,
    })[0]!;
    fireEvent.click(opener);
    const dialog = await screen.findByRole('dialog', { name: 'Длина заголовка' });
    expect(dialog.getAttribute('aria-modal')).toBe('true');
    expect(document.body.style.overflow).toBe('hidden');
    expect(document.activeElement).toBe(screen.getByRole('heading', {
      name: 'Длина заголовка',
    }));
    fireEvent.keyDown(dialog, { key: 'Escape' });
    await waitFor(() => {
      expect(screen.queryByRole('dialog', { name: 'Длина заголовка' })).toBeNull();
      expect(document.body.style.overflow).toBe('');
      expect(document.activeElement).toBe(opener);
    });
  });

  it('runs explicit preflight and creates only an in-memory comparison', async () => {
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/evaluators/${PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE}`
      + `?projectId=${PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID}`,
    );
    const fetchSpy = vi.spyOn(globalThis, 'fetch');
    renderPushQualityTest(
      <PushEvaluatorDetailWorkspace
        evaluatorCode={PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE}
        runtime={runtime}
        client={new ContractFixtureClient('normal-pair')}
      />,
    );

    expect(await screen.findByRole('heading', { name: 'Сопоставимая динамика' })).toBeTruthy();
    expect((await screen.findAllByRole('heading', { name: /Сегмент \d+/ })).length)
      .toBeGreaterThanOrEqual(2);
    fireEvent.click(screen.getByRole('button', { name: 'Выполнить preflight' }));
    expect(await screen.findByRole('heading', { name: 'Результат preflight' })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Создать comparison' }));
    await waitFor(() => expect(window.location.pathname).toContain(
      `/quality-comparisons/${PUSH_EVALUATOR_QUALITY_FIXTURE_COMPARISON_ID}`,
    ));
    expect(fetchSpy).not.toHaveBeenCalled();
    fetchSpy.mockRestore();
  });

  it('loads the next evaluator cursor without changing the Matrix snapshot', async () => {
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/check-matrix?projectId=${PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID}`
      + '&fixtureScenario=large-matrix',
    );
    renderPushQualityTest(
      <PushEvaluatorQualityMatrixWorkspace
        runtime={{ ...runtime, fixtureScenario: 'large-matrix' }}
        client={new ContractFixtureClient('large-matrix')}
      />,
    );

    expect(await screen.findByText('Форматная проверка 100')).toBeTruthy();
    expect(screen.queryByText('Форматная проверка 101')).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Показать ещё' }));
    expect(await screen.findByText('Форматная проверка 101')).toBeTruthy();
    expect(screen.getByText(/Показано 125 из 125/)).toBeTruthy();
  });

  it('shows evidence rows and keeps the human verdict separate from recommendation', async () => {
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/evaluators/${PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE}`
      + `/quality-comparisons/${PUSH_EVALUATOR_QUALITY_FIXTURE_COMPARISON_ID}`
      + `?projectId=${PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID}`,
    );
    renderPushQualityTest(
      <PushEvaluatorQualityComparisonWorkspace
        evaluatorCode={PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE}
        comparisonId={PUSH_EVALUATOR_QUALITY_FIXTURE_COMPARISON_ID}
        runtime={runtime}
        client={new ContractFixtureClient('normal-pair')}
      />,
    );

    expect(await screen.findByRole('heading', { name: 'Eligibility' })).toBeTruthy();
    expect(await screen.findByRole('heading', { name: 'Строки и причины' })).toBeTruthy();
    const decision = screen.getByRole('heading', {
      name: 'Решение проверяющего',
    }).closest('section');
    if (!decision) throw new Error('Decision panel missing');
    fireEvent.change(within(decision).getByLabelText('Вердикт'), {
      target: { value: 'APPROVE' },
    });
    fireEvent.change(within(decision).getByLabelText(/Обоснование/), {
      target: { value: 'Доказательства сопоставимы, hard gates пройдены.' },
    });
    fireEvent.click(within(decision).getByRole('button', { name: 'Зафиксировать вердикт' }));
    expect(await screen.findByText(/Event 99999999 записан/)).toBeTruthy();
    expect(screen.getByText('Решение записано, список обновляется')).toBeTruthy();
    await waitFor(() => {
      expect(screen.queryByText('Решение записано, список обновляется')).toBeNull();
    }, { timeout: 2_500 });
    expect(screen.getByText('fixture-reviewer')).toBeTruthy();
    expect(screen.getByText('Доказательства сопоставимы, hard gates пройдены.')).toBeTruthy();
    expect(screen.getByRole('option', { name: 'Отозвать одобрение' })).toBeTruthy();
  });

  it('offers an approval replay for a manual-run baseline', async () => {
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/evaluators/${PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE}`
      + `?projectId=${PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID}`,
    );
    renderPushQualityTest(
      <PushEvaluatorDetailWorkspace
        evaluatorCode={PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE}
        runtime={runtime}
        client={new ContractFixtureClient('normal-pair')}
      />,
    );

    const baseline = await screen.findByLabelText('Baseline');
    fireEvent.change(baseline, {
      target: { value: 'MANUAL_RUN:bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbb02' },
    });
    expect(await screen.findByText('Нужен approval replay')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Выполнить preflight' }));
    expect(await screen.findByText('MANUAL_RUN_REPLAY_ON_SHARED_REVISIONS')).toBeTruthy();
  });

  it('removes approval verdicts from hard-block comparisons', async () => {
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/evaluators/${PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE}`
      + `/quality-comparisons/${PUSH_EVALUATOR_QUALITY_FIXTURE_COMPARISON_ID}`
      + `?projectId=${PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID}&fixtureScenario=technical-blocked`,
    );
    renderPushQualityTest(
      <PushEvaluatorQualityComparisonWorkspace
        evaluatorCode={PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE}
        comparisonId={PUSH_EVALUATOR_QUALITY_FIXTURE_COMPARISON_ID}
        runtime={{ ...runtime, fixtureScenario: 'technical-blocked' }}
        client={new ContractFixtureClient('technical-blocked')}
      />,
    );

    const panel = (await screen.findByRole('heading', { name: 'Решение проверяющего' }))
      .closest('section');
    if (!panel) throw new Error('Decision panel missing');
    expect(within(panel).getByText('Одобрение недоступно')).toBeTruthy();
    expect(within(panel).queryByRole('option', { name: 'Одобрить' })).toBeNull();
    expect(within(panel).getByRole('option', { name: 'Отклонить' })).toBeTruthy();
  });

  it('reuses the create idempotency key after an ambiguous failure', async () => {
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/evaluators/${PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE}`
      + `?projectId=${PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID}`,
    );
    const client = new ContractFixtureClient('normal-pair');
    const originalCreate = client.createComparison.bind(client);
    const createSpy = vi.spyOn(client, 'createComparison')
      .mockRejectedValueOnce(new Error('Connection closed after commit.'))
      .mockImplementation(originalCreate);
    renderPushQualityTest(
      <PushEvaluatorDetailWorkspace
        evaluatorCode={PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE}
        runtime={runtime}
        client={client}
      />,
    );

    fireEvent.click(await screen.findByRole('button', { name: 'Выполнить preflight' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Создать comparison' }));
    expect(await screen.findByText('Connection closed after commit.')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Создать comparison' }));
    await waitFor(() => expect(createSpy).toHaveBeenCalledTimes(2));
    expect(createSpy.mock.calls[0][2].idempotencyKey)
      .toBe(createSpy.mock.calls[1][2].idempotencyKey);
  });

  it('hides incomparable timeline points behind server segments', async () => {
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/evaluators/${PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE}`
      + `?projectId=${PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID}&fixtureScenario=incomparable`,
    );
    renderPushQualityTest(
      <PushEvaluatorDetailWorkspace
        evaluatorCode={PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE}
        runtime={{ ...runtime, fixtureScenario: 'incomparable' }}
        client={new ContractFixtureClient('incomparable')}
      />,
    );

    expect(await screen.findByText(/Несопоставимые точки скрыты: 2/)).toBeTruthy();
    const timeline = screen.getByRole('heading', { name: 'Сопоставимая динамика' })
      .closest('section');
    if (!timeline) throw new Error('Timeline section missing');
    expect(within(timeline).queryByText('Несопоставимо')).toBeNull();
  });

  it('loads stable evidence cursors and opens concrete row lineage', async () => {
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/evaluators/${PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE}`
      + `/quality-comparisons/${PUSH_EVALUATOR_QUALITY_FIXTURE_COMPARISON_ID}`
      + `?projectId=${PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID}&fixtureScenario=large-evidence`,
    );
    renderPushQualityTest(
      <PushEvaluatorQualityComparisonWorkspace
        evaluatorCode={PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE}
        comparisonId={PUSH_EVALUATOR_QUALITY_FIXTURE_COMPARISON_ID}
        runtime={{ ...runtime, fixtureScenario: 'large-evidence' }}
        client={new ContractFixtureClient('large-evidence')}
      />,
    );

    expect(await screen.findByText(/Синтетическая строка 40:/)).toBeTruthy();
    expect(screen.queryByText(/Синтетическая строка 41:/)).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Показать ещё' }));
    expect(await screen.findByText(/Синтетическая строка 41:/)).toBeTruthy();
    const rowTrigger = screen.getByRole('button', {
      name: /Показать доказательство строки 90000000-0000-4000-8000-000000000041/,
    });
    fireEvent.click(rowTrigger);
    expect(await screen.findByRole('heading', {
      name: /Синтетическая строка 41:/,
    })).toBeTruthy();
    expect(screen.getByText('90000000-0000-4000-8000-000000000041')).toBeTruthy();
    const annotationLink = screen.getByRole('link', { name: 'Открыть строку в разметке' });
    expect(annotationLink.getAttribute('href')).toContain(
      `/annotation-batches/${PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID}`,
    );
    expect(annotationLink.getAttribute('href')).toContain('fixtureScenario=large-evidence');
  });

  it('keeps a reviewer blind and never renders peer primary votes', async () => {
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/annotation-batches/${PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID}`
      + `?projectId=${PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID}`,
    );
    renderPushQualityTest(
      <PushQualityAnnotationWorkspace
        batchId={PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID}
        runtime={runtime}
        client={new ContractFixtureClient('reviewer-a')}
      />,
    );

    expect(await screen.findByRole('heading', { name: 'Разметчик A · слепая очередь' })).toBeTruthy();
    expect(screen.getByText(/голос второго разметчика не показываются/)).toBeTruthy();
    expect(screen.queryByRole('heading', { name: 'Два первичных голоса' })).toBeNull();
    fireEvent.change(screen.getByLabelText(/Обоснование/), {
      target: { value: 'Нарушение отсутствует.' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Отправить независимый голос' }));
    expect(await screen.findByText('Независимый голос сохранён.')).toBeTruthy();
  });

  it('shows exactly two role-only primary votes to an adjudicator', async () => {
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/annotation-batches/${PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID}`
      + `?projectId=${PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID}`
      + '&annotationMode=ADJUDICATOR&fixtureScenario=adjudicator',
    );
    renderPushQualityTest(
      <PushQualityAnnotationWorkspace
        batchId={PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID}
        runtime={{ ...runtime, fixtureScenario: 'adjudicator' }}
        client={new ContractFixtureClient('adjudicator')}
      />,
    );

    expect(await screen.findByRole('heading', {
      name: 'Арбитр · расхождения',
    }))
      .toBeTruthy();
    expect(screen.getByText('Решение по расхождению')).toBeTruthy();
    const votes = screen.getByRole('heading', { name: 'Два первичных голоса' })
      .closest('section');
    if (!votes) throw new Error('Primary votes section missing');
    expect(within(votes).getAllByRole('listitem')).toHaveLength(2);
    expect(within(votes).getByText('Разметчик A')).toBeTruthy();
    expect(within(votes).getByText('Разметчик B')).toBeTruthy();
    expect(within(votes).getByText(/отсутствует наблюдаемое нарушение/)).toBeTruthy();
    expect(within(votes).getByText(/содержит наблюдаемый признак/)).toBeTruthy();
    expect(within(votes).queryByText(/fixture-reviewer/i)).toBeNull();
  });

  it('blocks adjudication when the exact-two primary-vote contract is incomplete', async () => {
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/annotation-batches/${PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID}`
      + `?projectId=${PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID}`
      + '&annotationMode=ADJUDICATOR&fixtureScenario=adjudicator',
    );
    const client = new ContractFixtureClient('adjudicator');
    const incomplete = await client.getMyAnnotationAssignment(
      PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID,
      PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID,
      'ADJUDICATOR',
    );
    incomplete.units[0].primaryVotes = incomplete.units[0].primaryVotes.slice(0, 1);
    vi.spyOn(client, 'getMyAnnotationAssignment').mockResolvedValue(incomplete);
    renderPushQualityTest(
      <PushQualityAnnotationWorkspace
        batchId={PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID}
        runtime={{ ...runtime, fixtureScenario: 'adjudicator' }}
        client={client}
      />,
    );

    expect(await screen.findByText('Контекст adjudication неполон')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Зафиксировать решение арбитра' })
      .hasAttribute('disabled')).toBe(true);
  });
});
