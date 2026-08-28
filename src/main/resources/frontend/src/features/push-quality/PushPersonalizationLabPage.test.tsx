import {
  cleanup,
  fireEvent,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import * as testCaseApi from '../tms/api/testCaseApi';
import * as pushApi from './api';
import { PushPersonalizationLabPage } from './PushPersonalizationLabPage';
import { renderPushQualityTest } from './pushQualityTestHarness';
import { pushQualityKeys } from './pushQualityQueryKeys';
import type {
  PushPersonalizationDecision,
  PushPersonalizationExperiment,
} from './types';

vi.mock('./api', () => ({
  createPushPersonalizationDecision: vi.fn(),
  evaluatePushOfflinePolicy: vi.fn(),
  getPushBanditReadiness: vi.fn(),
  getPushIncrementalLift: vi.fn(),
  getPushPersonalizationAction: vi.fn(),
  getPushPersonalizationExperiment: vi.fn(),
  getPushPersonalizationShuffleTest: vi.fn(),
  listPushEvaluationProjects: vi.fn(),
  listPushPersonalizationActions: vi.fn(),
  listPushPersonalizationExperiments: vi.fn(),
  listPushUserContexts: vi.fn(),
  publishPushPersonalizationExperiment: vi.fn(),
  publishPushUserContext: vi.fn(),
  recordPushPersonalizationOutcome: vi.fn(),
  recordPushPersonalizationSendEvent: vi.fn(),
  registerPushPersonalizationAction: vi.fn(),
}));

vi.mock('../tms/api/testCaseApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../tms/api/testCaseApi')>()),
  getProjects: vi.fn(),
}));

const projectId = '10000000-0000-0000-0000-000000000001';
const projectB = '10000000-0000-0000-0000-000000000002';
const contextOne = '20000000-0000-0000-0000-000000000001';
const contextTwo = '20000000-0000-0000-0000-000000000002';
const actionId = '30000000-0000-0000-0000-000000000001';
const experimentId = '40000000-0000-0000-0000-000000000001';

const deferred = <T,>() => {
  let resolve!: (value: T | PromiseLike<T>) => void;
  const promise = new Promise<T>((next) => {
    resolve = next;
  });
  return { promise, resolve };
};

const experiment: PushPersonalizationExperiment = {
  id: experimentId,
  projectId,
  version: 1,
  payload: {
    schemaVersion: 'push-personalization-experiment-v1',
    experimentCode: 'PUSH_AB_HOLDOUT',
    name: 'Persisted experiment',
    primaryOutcome: 'CONVERSION',
    minimumRelevanceScore: 50,
    startsAt: '2026-01-01T00:00:00Z',
    endsAt: '2099-01-01T00:00:00Z',
    arms: [{
      armCode: 'TREATMENT',
      actionId,
      noSend: false,
      allocationBasisPoints: 9000,
    }, {
      armCode: 'HOLDOUT',
      actionId: null,
      noSend: true,
      allocationBasisPoints: 1000,
    }],
  },
  experimentCode: 'PUSH_AB_HOLDOUT',
  name: 'Persisted experiment',
  primaryOutcome: 'CONVERSION',
  startsAt: '2026-01-01T00:00:00Z',
  endsAt: '2099-01-01T00:00:00Z',
  payloadHash: 'a'.repeat(64),
  createdBy: 'test',
  createdAt: '2026-01-01T00:00:00Z',
};

const decision = (
  contextSnapshotId: string,
): PushPersonalizationDecision => ({
  id: crypto.randomUUID(),
  projectId,
  contextSnapshotId,
  experimentId,
  selectedActionId: actionId,
  selectedActionRef: 'action.persisted',
  selectedArmCode: 'TREATMENT',
  noSend: false,
  selectionPropensity: 0.9,
  policyKind: 'RANDOMIZED_EXPERIMENT',
  policyVersion: 'decision-v1',
  actions: [{
    armCode: 'TREATMENT',
    actionId,
    actionRef: 'action.persisted',
    noSend: false,
    eligible: true,
    relevance: {
      version: 'relevance-v1',
      status: 'ELIGIBLE',
      score: 90,
      reasonCodes: [],
      matchedTopicCount: 1,
      matchedAudienceCount: 1,
      matchedEligibilityCount: 1,
    },
    selectionPropensity: 0.9,
  }, {
    armCode: 'HOLDOUT',
    actionId: null,
    actionRef: 'NO_SEND',
    noSend: true,
    eligible: true,
    relevance: {
      version: 'relevance-v1',
      status: 'ELIGIBLE',
      score: 0,
      reasonCodes: ['NO_SEND_HOLDOUT'],
      matchedTopicCount: 0,
      matchedAudienceCount: 0,
      matchedEligibilityCount: 0,
    },
    selectionPropensity: 0.1,
  }],
  shuffleDiagnostic: {
    version: 'shuffle-v1',
    eligibleSendActionCount: 1,
    selectedRank: 1,
    selectedScorePercentile: 1,
  },
  idempotencyKeyHash: 'b'.repeat(64),
  decidedAt: '2026-07-30T08:00:00Z',
});

const renderPage = () => renderPushQualityTest(
  <PushPersonalizationLabPage />,
);

beforeEach(() => {
  window.sessionStorage.clear();
  window.history.replaceState(
    {},
    '',
    '/ai-agent-testing/push-quality/personalization',
  );
  useTestCasesStore.getState().setSelectedProjectId(projectId);
  vi.mocked(pushApi.listPushEvaluationProjects).mockResolvedValue([{
    id: projectId,
    name: 'Push project',
    status: 'ACTIVE',
    createdBy: 'test',
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
    totalTestCases: 0,
    activeTestCases: 0,
    draftTestCases: 0,
  }]);
  vi.mocked(testCaseApi.getProjects).mockImplementation(async () => (
    await pushApi.listPushEvaluationProjects()
  ) as Awaited<ReturnType<typeof testCaseApi.getProjects>>);
  vi.mocked(pushApi.listPushUserContexts).mockResolvedValue([
    {
      id: contextOne,
      version: 1,
      subjectKeyHash: '1'.repeat(64),
      payloadHash: '2'.repeat(64),
      marketingSuppressed: false,
      createdAt: '2026-07-30T07:00:00Z',
      expiresAt: '2099-01-01T00:00:00Z',
    },
    {
      id: contextTwo,
      version: 1,
      subjectKeyHash: '3'.repeat(64),
      payloadHash: '4'.repeat(64),
      marketingSuppressed: false,
      createdAt: '2026-07-30T07:00:00Z',
      expiresAt: '2099-01-01T00:00:00Z',
    },
  ]);
  vi.mocked(pushApi.listPushPersonalizationActions).mockResolvedValue([{
    id: actionId,
    version: 1,
    actionRef: 'action.persisted',
    rowEvaluationId: '50000000-0000-0000-0000-000000000001',
    contentHash: '5'.repeat(64),
    metadataHash: '6'.repeat(64),
    createdAt: '2026-07-30T07:00:00Z',
  }]);
  vi.mocked(pushApi.listPushPersonalizationExperiments)
    .mockResolvedValue([experiment]);
  vi.mocked(pushApi.getPushPersonalizationExperiment)
    .mockResolvedValue(experiment);
  vi.mocked(pushApi.getPushPersonalizationAction).mockResolvedValue({
    id: actionId,
    projectId,
    version: 1,
    actionRef: 'action.persisted',
    rowEvaluationId: '50000000-0000-0000-0000-000000000001',
    contentHash: '5'.repeat(64),
    metadataHash: '6'.repeat(64),
    metadata: {
      schemaVersion: 'push-personalization-action-v1',
      locale: 'ru-RU',
      topicCodes: ['GROCERY'],
      audienceCodes: [],
      requiredEligibilityCodes: [],
      numericContextWeights: {},
    },
    createdBy: 'test',
    createdAt: '2026-07-30T07:00:00Z',
  });
  vi.mocked(pushApi.getPushBanditReadiness).mockResolvedValue({
    status: 'NOT_READY',
    experimentId,
    decisionCount: 0,
    minimumActionDecisionCount: 0,
    outcomeCoverage: 0,
    minimumLoggedPropensity: 0,
    effectiveSampleSize: 0,
    blockerCodes: ['MINIMUM_10000_DECISIONS_REQUIRED'],
    evaluatedAt: '2026-07-30T08:00:00Z',
  });
  vi.mocked(pushApi.getPushPersonalizationShuffleTest)
    .mockResolvedValue({
      version: 'shuffle-v1',
      status: 'INSUFFICIENT_DATA',
      sampleSize: 0,
      permutations: 1000,
      observedMean: null,
      shuffledMean: null,
      meanDifference: null,
      pValue: 1,
      reasonCodes: [],
      generatedAt: '2026-07-30T08:00:00Z',
    });
  vi.mocked(pushApi.getPushIncrementalLift).mockResolvedValue({
    version: 'lift-v1',
    status: 'INSUFFICIENT_DATA',
    experimentId,
    outcomeType: 'CONVERSION',
    controlArmCode: 'HOLDOUT',
    arms: [],
    reasonCodes: [],
    generatedAt: '2026-07-30T08:00:00Z',
  });
  vi.mocked(pushApi.createPushPersonalizationDecision)
    .mockImplementation(async (_project, contextSnapshotId) => (
      decision(contextSnapshotId)
    ));
  vi.mocked(pushApi.evaluatePushOfflinePolicy).mockResolvedValue({
    version: 'ope-v1',
    status: 'INSUFFICIENT_DATA',
    experimentId,
    outcomeType: 'CONVERSION',
    targetPolicyVersion: 'ui-baseline-v1',
    sampleSize: 0,
    supportedSampleSize: 0,
    matchedSampleSize: 0,
    supportCoverage: 0,
    outcomeCoverage: 0,
    ipsEstimate: null,
    snipsEstimate: null,
    effectiveSampleSize: 0,
    maximumObservedWeight: 0,
    clippedWeightFraction: 0,
    reasonCodes: [],
    generatedAt: '2026-07-30T08:00:00Z',
  });
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe('PushPersonalizationLabPage', () => {
  it('shows the product root before the current section in breadcrumbs', async () => {
    renderPage();

    await screen.findByRole('tab', { name: 'Персонализация' });
    const breadcrumbs = screen.getByRole('navigation', {
      name: 'Хлебные крошки',
    });
    const breadcrumbLinks = within(breadcrumbs).getAllByRole('link');

    expect(breadcrumbLinks.map(link => link.textContent)).toEqual([
      'Аудит push-контента',
      'Персонализация',
    ]);
    expect(breadcrumbLinks[0].getAttribute('aria-current')).toBeNull();
    expect(breadcrumbLinks[1].getAttribute('aria-current')).toBe('page');
  });

  it('exposes workflow progress and blocks malformed sensitive identifiers', async () => {
    renderPage();

    const progress = await screen.findByRole('navigation', {
      name: 'Этапы персонализации',
    });
    await waitFor(() => expect(
      within(progress).getByRole('link', { name: /Решение/ })
        .getAttribute('aria-current'),
    ).toBe('step'));
    expect(within(progress).getAllByRole('link')).toHaveLength(5);

    fireEvent.change(screen.getByLabelText(
      'Хеш ключа получателя (64 шестнадцатеричных символа)',
    ), { target: { value: 'z'.repeat(64) } });
    expect(screen.getByText(
      'Разрешены только шестнадцатеричные символы 0–9 и a–f',
    )).toBeTruthy();
    expect((screen.getByRole('button', {
      name: 'Опубликовать снимок контекста',
    }) as HTMLButtonElement).disabled).toBe(true);

    fireEvent.change(screen.getByLabelText('UUID оценки строки'), {
      target: { value: 'not-a-uuid' },
    });
    expect(screen.getByText(
      'Введите UUID в формате 00000000-0000-0000-0000-000000000000',
    )).toBeTruthy();
    expect((screen.getByRole('button', {
      name: 'Зарегистрировать неизменяемое действие',
    }) as HTMLButtonElement).disabled).toBe(true);
  });

  it('explains catalog failures and retries the failed resource', async () => {
    vi.mocked(pushApi.listPushPersonalizationActions)
      .mockRejectedValueOnce(new Error('actions temporarily unavailable'));

    renderPage();

    expect(await screen.findByText(
      'Не удалось обновить рабочие данные',
    )).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {
      name: 'Повторить загрузку',
    }));
    await waitFor(() => expect(
      pushApi.listPushPersonalizationActions,
    ).toHaveBeenCalledTimes(2));
  });

  it('scopes idempotency to the binding and evaluates persisted arms', async () => {
    renderPage();

    const contextSelect = await screen.findByLabelText(
      'Снимок контекста',
    );
    await waitFor(() => expect(
      (contextSelect as HTMLSelectElement).value,
    ).toBe(contextOne));
    await screen.findByText('PUSH_AB_HOLDOUT · v1');

    fireEvent.click(screen.getByRole('button', {
      name: 'Получить решение',
    }));
    await waitFor(() => expect(
      pushApi.createPushPersonalizationDecision,
    ).toHaveBeenCalledTimes(1));
    const firstKey = vi.mocked(
      pushApi.createPushPersonalizationDecision,
    ).mock.calls[0][3];

    fireEvent.change(contextSelect, { target: { value: contextTwo } });
    fireEvent.click(screen.getByRole('button', {
      name: 'Получить решение',
    }));
    await waitFor(() => expect(
      pushApi.createPushPersonalizationDecision,
    ).toHaveBeenCalledTimes(2));
    const secondKey = vi.mocked(
      pushApi.createPushPersonalizationDecision,
    ).mock.calls[1][3];
    expect(secondKey).not.toBe(firstKey);

    fireEvent.change(screen.getByLabelText('Эксперимент (JSON)'), {
      target: {
        value: JSON.stringify({
          ...experiment.payload,
          arms: [{
            armCode: 'EDITOR_ONLY',
            actionId: 'ffffffff-ffff-ffff-ffff-ffffffffffff',
            noSend: false,
            allocationBasisPoints: 9000,
          }, experiment.payload.arms[1]],
        }),
      },
    });
    fireEvent.click(screen.getByRole('button', {
      name: 'Рассчитать IPS/SNIPS',
    }));

    await waitFor(() => expect(
      pushApi.evaluatePushOfflinePolicy,
    ).toHaveBeenCalledTimes(1));
    const request = vi.mocked(
      pushApi.evaluatePushOfflinePolicy,
    ).mock.calls[0][1];
    expect(request.targetPolicy).toEqual([
      { actionRef: 'action.persisted', probability: 0.9 },
      { actionRef: 'NO_SEND', probability: 0.1 },
    ]);
    expect(pushApi.getPushPersonalizationAction)
      .toHaveBeenCalledWith(projectId, actionId);
  });

  it('replays send and outcome with the exact lost-response payload', async () => {
    const sendEventId = '60000000-0000-0000-0000-000000000001';
    const outcomeId = '70000000-0000-0000-0000-000000000001';
    vi.mocked(pushApi.recordPushPersonalizationSendEvent)
      .mockRejectedValueOnce(new TypeError('Failed to fetch'))
      .mockImplementationOnce(async (project, decisionId, request) => ({
        id: sendEventId,
        projectId: project,
        decisionId,
        eventType: request.eventType,
        providerReferenceHash: request.providerReferenceHash,
        occurredAt: request.occurredAt,
        recordedAt: request.occurredAt,
      }));
    vi.mocked(pushApi.recordPushPersonalizationOutcome)
      .mockRejectedValueOnce(new TypeError('Failed to fetch'))
      .mockImplementationOnce(async (project, decisionId, request) => ({
        id: outcomeId,
        projectId: project,
        decisionId,
        sendEventId: request.sendEventId,
        outcomeType: request.outcomeType,
        value: request.value ?? 1,
        occurredAt: request.occurredAt,
        recordedAt: request.occurredAt,
      }));

    renderPage();
    await waitFor(() => expect(
      (screen.getByLabelText('Снимок контекста') as HTMLSelectElement).value,
    ).toBe(contextOne));
    fireEvent.click(screen.getByRole('button', {
      name: 'Получить решение',
    }));
    await screen.findByText('action.persisted');

    const sendButton = screen.getByRole('button', {
      name: /передачу провайдеру/i,
    });
    fireEvent.click(sendButton);
    await waitFor(() => expect(
      pushApi.recordPushPersonalizationSendEvent,
    ).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(
      (sendButton as HTMLButtonElement).disabled,
    ).toBe(false));
    fireEvent.click(sendButton);
    await waitFor(() => expect(
      pushApi.recordPushPersonalizationSendEvent,
    ).toHaveBeenCalledTimes(2));

    const [firstSend, replayedSend] = vi.mocked(
      pushApi.recordPushPersonalizationSendEvent,
    ).mock.calls;
    expect(replayedSend[2]).toEqual(firstSend[2]);
    expect(replayedSend[3]).toBe(firstSend[3]);
    expect(firstSend[3]).toMatch(
      /^push-op-v1:personalization-send:g1:[0-9a-f-]{36}$/,
    );

    const outcomeButton = screen.getByRole('button', {
      name: /основной результат/i,
    });
    await waitFor(() => expect(
      (outcomeButton as HTMLButtonElement).disabled,
    ).toBe(false));
    fireEvent.click(outcomeButton);
    await waitFor(() => expect(
      pushApi.recordPushPersonalizationOutcome,
    ).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(
      (outcomeButton as HTMLButtonElement).disabled,
    ).toBe(false));
    fireEvent.click(outcomeButton);
    await waitFor(() => expect(
      pushApi.recordPushPersonalizationOutcome,
    ).toHaveBeenCalledTimes(2));

    const [firstOutcome, replayedOutcome] = vi.mocked(
      pushApi.recordPushPersonalizationOutcome,
    ).mock.calls;
    expect(replayedOutcome[2]).toEqual(firstOutcome[2]);
    expect(replayedOutcome[3]).toBe(firstOutcome[3]);
    expect(firstOutcome[2].sendEventId).toBe(sendEventId);
    expect(firstOutcome[3]).toMatch(
      /^push-op-v1:personalization-outcome:g1:[0-9a-f-]{36}$/,
    );
    await waitFor(() => expect(
      (outcomeButton as HTMLButtonElement).disabled,
    ).toBe(true));
  });

  it('does not expose project A identities while empty project B loads', async () => {
    const contextsB = deferred<Awaited<ReturnType<
      typeof pushApi.listPushUserContexts
    >>>();
    const experimentsB = deferred<Awaited<ReturnType<
      typeof pushApi.listPushPersonalizationExperiments
    >>>();
    const lateDecision = deferred<PushPersonalizationDecision>();
    vi.mocked(pushApi.listPushEvaluationProjects).mockResolvedValue([
      {
        id: projectId,
        name: 'Project A',
        status: 'ACTIVE',
        createdBy: 'test',
        createdAt: '2026-01-01T00:00:00Z',
        updatedAt: '2026-01-01T00:00:00Z',
        totalTestCases: 0,
        activeTestCases: 0,
        draftTestCases: 0,
      },
      {
        id: projectB,
        name: 'Project B',
        status: 'ACTIVE',
        createdBy: 'test',
        createdAt: '2026-01-01T00:00:00Z',
        updatedAt: '2026-01-01T00:00:00Z',
        totalTestCases: 0,
        activeTestCases: 0,
        draftTestCases: 0,
      },
    ]);
    vi.mocked(pushApi.listPushUserContexts).mockImplementation(
      (project) => project === projectB
        ? contextsB.promise
        : Promise.resolve([{
          id: contextOne,
          version: 1,
          subjectKeyHash: '1'.repeat(64),
          payloadHash: '2'.repeat(64),
          marketingSuppressed: false,
          createdAt: '2026-07-30T07:00:00Z',
          expiresAt: '2099-01-01T00:00:00Z',
        }]),
    );
    vi.mocked(pushApi.listPushPersonalizationExperiments)
      .mockImplementation((project) => project === projectB
        ? experimentsB.promise
        : Promise.resolve([experiment]));
    vi.mocked(pushApi.listPushPersonalizationActions)
      .mockImplementation((project) => Promise.resolve(
        project === projectB ? [] : [{
          id: actionId,
          version: 1,
          actionRef: 'action.persisted',
          rowEvaluationId: '50000000-0000-0000-0000-000000000001',
          contentHash: '5'.repeat(64),
          metadataHash: '6'.repeat(64),
          createdAt: '2026-07-30T07:00:00Z',
        }],
      ));
    vi.mocked(pushApi.createPushPersonalizationDecision)
      .mockReturnValue(lateDecision.promise);

    renderPage();
    expect(screen.queryByLabelText('Проект')).toBeNull();
    const contextSelect = await screen.findByLabelText('Снимок контекста');
    const experimentSelect = await screen.findByLabelText('Эксперимент');
    await waitFor(() => expect(
      (contextSelect as HTMLSelectElement).value,
    ).toBe(contextOne));
    await waitFor(() => expect(
      (experimentSelect as HTMLSelectElement).value,
    ).toBe(experimentId));
    const experimentEditor = screen.getByLabelText('Эксперимент (JSON)');
    fireEvent.change(experimentEditor, {
      target: { value: JSON.stringify(experiment.payload) },
    });
    fireEvent.change(screen.getByLabelText(
      'Идентификатор действия (actionRef)',
    ), { target: { value: 'project-a-action' } });

    fireEvent.click(screen.getByRole('button', {
      name: 'Получить решение',
    }));
    await waitFor(() => expect(
      pushApi.createPushPersonalizationDecision,
    ).toHaveBeenCalledTimes(1));

    fireEvent.click(await screen.findByText('Project B'));
    expect((contextSelect as HTMLSelectElement).value).toBe('');
    expect((experimentSelect as HTMLSelectElement).value).toBe('');
    expect((experimentEditor as HTMLTextAreaElement).value)
      .not.toContain(actionId);
    expect((screen.getByLabelText(
      'Идентификатор действия (actionRef)',
    ) as HTMLInputElement).value).toBe('');
    expect(screen.queryByRole('option', {
      name: 'PUSH_AB_HOLDOUT · v1',
    })).toBeNull();

    contextsB.resolve([]);
    experimentsB.resolve([]);
    await waitFor(() => expect(
      pushApi.listPushUserContexts,
    ).toHaveBeenCalledWith(projectB));
    expect((contextSelect as HTMLSelectElement).value).toBe('');
    expect((experimentSelect as HTMLSelectElement).value).toBe('');

    lateDecision.resolve(decision(contextOne));
    await waitFor(() => expect(
      screen.queryByText(/Выбрано:/),
    ).toBeNull());
    expect(screen.queryByRole('button', {
      name: /передачу провайдеру/i,
    })).toBeNull();
    expect(pushApi.createPushPersonalizationDecision)
      .toHaveBeenCalledTimes(1);
    expect(pushApi.createPushPersonalizationDecision).toHaveBeenCalledWith(
      projectId,
      contextOne,
      experimentId,
      expect.any(String),
    );
  });

  it('clears a bound decision after publishing a new experiment', async () => {
    const newExperimentId = '40000000-0000-0000-0000-000000000099';
    vi.mocked(pushApi.publishPushPersonalizationExperiment)
      .mockResolvedValue({ ...experiment, id: newExperimentId });

    renderPage();
    await waitFor(() => expect(
      (screen.getByLabelText('Снимок контекста') as HTMLSelectElement).value,
    ).toBe(contextOne));
    fireEvent.click(screen.getByRole('button', {
      name: 'Получить решение',
    }));
    await screen.findByText(/Выбрано:/);

    fireEvent.click(screen.getByRole('button', {
      name: 'Опубликовать эксперимент',
    }));
    await waitFor(() => expect(
      pushApi.publishPushPersonalizationExperiment,
    ).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(
      screen.queryByText(/Выбрано:/),
    ).toBeNull());
    expect(screen.queryByRole('button', {
      name: /передачу провайдеру/i,
    })).toBeNull();
    expect(screen.queryByRole('button', {
      name: /основной результат/i,
    })).toBeNull();
  });

  it('renders rejected diagnostics as retryable errors, not business zeroes', async () => {
    vi.mocked(pushApi.getPushBanditReadiness).mockRejectedValueOnce(
      new Error('readiness unavailable'),
    );
    vi.mocked(pushApi.getPushPersonalizationShuffleTest).mockRejectedValueOnce(
      new Error('shuffle unavailable'),
    );
    vi.mocked(pushApi.getPushIncrementalLift).mockRejectedValueOnce(
      new Error('lift unavailable'),
    );

    renderPage();

    expect(await screen.findByRole('button', {
      name: 'Повторить загрузку: готовность контекстного бандита',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Повторить загрузку: перестановочный тест',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Повторить загрузку: инкрементальный эффект',
    })).toBeTruthy();
    expect(screen.queryByText('Блокирующих причин нет')).toBeNull();
    expect(screen.queryByText(/Размер выборки: 0/)).toBeNull();
    expect(screen.queryByText(/Контрольный вариант: не определён/))
      .toBeNull();
  });

  it('retries a failed diagnostic and replaces the error with real data', async () => {
    vi.mocked(pushApi.getPushBanditReadiness).mockRejectedValueOnce(
      new Error('temporary readiness failure'),
    );

    renderPage();

    fireEvent.click(await screen.findByRole('button', {
      name: 'Повторить загрузку: готовность контекстного бандита',
    }));
    expect(await screen.findByText(
      /Нужны минимум 10 000 решений/,
    )).toBeTruthy();
    await waitFor(() => expect(
      pushApi.getPushBanditReadiness,
    ).toHaveBeenCalledTimes(2));
    expect(screen.queryByText('temporary readiness failure')).toBeNull();
  });

  it('marks previously loaded diagnostics stale when a refresh fails', async () => {
    const view = renderPage();
    expect(await screen.findByText(/Размер выборки: 0/)).toBeTruthy();
    vi.mocked(pushApi.getPushPersonalizationShuffleTest).mockRejectedValueOnce(
      new Error('shuffle refresh failed'),
    );

    await view.queryClient.refetchQueries({
      exact: true,
      queryKey: pushQualityKeys.shuffleTest(projectId, experimentId),
    });

    expect(await screen.findByText(/Показаны ранее загруженные данные/))
      .toBeTruthy();
    expect(screen.getByText(/shuffle refresh failed/)).toBeTruthy();
    expect(screen.getByText(/Размер выборки: 0/)).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Повторить загрузку: перестановочный тест',
    })).toBeTruthy();
  });
});
