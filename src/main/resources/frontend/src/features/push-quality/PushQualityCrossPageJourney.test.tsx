import {
  cleanup,
  fireEvent,
  screen,
  waitFor,
} from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import { useUserStore } from '../../state/useUserStore';
import * as pushApi from './api';
import { PushPersonalizationLabPage } from './PushPersonalizationLabPage';
import {
  createPushQualityTestClient,
  PushQualityTestProviders,
  renderPushQualityTest,
} from './pushQualityTestHarness';
import { PushReferenceSnapshotsPage } from './PushReferenceSnapshotsPage';

vi.mock('./api', async (importOriginal) => {
  const actual = await importOriginal<typeof import('./api')>();
  return {
    ...actual,
    getPushBanditReadiness: vi.fn(),
    getPushIncrementalLift: vi.fn(),
    getPushPersonalizationExperiment: vi.fn(),
    getPushPersonalizationShuffleTest: vi.fn(),
    listPushEvaluationProjects: vi.fn(),
    listPushPersonalizationActions: vi.fn(),
    listPushPersonalizationExperiments: vi.fn(),
    listPushReferenceSnapshots: vi.fn(),
    listPushUserContexts: vi.fn(),
  };
});

const projectId = '10000000-0000-0000-0000-000000000001';
const experimentId = '40000000-0000-0000-0000-000000000001';

beforeEach(() => {
  window.history.replaceState(
    {},
    '',
    `/ai-agent-testing/push-quality/references?projectId=${projectId}`,
  );
  useTestCasesStore.getState().setSelectedProjectId(projectId);
  useUserStore.setState({
    user: {
      id: 'admin',
      name: 'Admin',
      email: 'admin@example.test',
      initials: 'AD',
      roles: ['ADMIN'],
      permissions: ['PUSH_QUALITY_PROMPT_EDIT'],
    },
    status: 'authenticated',
    authIssue: null,
    isAuthenticated: true,
  });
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
  vi.mocked(pushApi.listPushReferenceSnapshots).mockRejectedValue(
    new Error('reference service unavailable'),
  );
  vi.mocked(pushApi.listPushUserContexts).mockResolvedValue([]);
  vi.mocked(pushApi.listPushPersonalizationActions).mockResolvedValue([]);
  vi.mocked(pushApi.listPushPersonalizationExperiments).mockResolvedValue([{
    id: experimentId,
    version: 1,
    experimentCode: 'EXP',
    name: 'Experiment',
    primaryOutcome: 'CONVERSION',
    startsAt: '2026-01-01T00:00:00Z',
    endsAt: '2099-01-01T00:00:00Z',
    payloadHash: 'a'.repeat(64),
    createdAt: '2026-01-01T00:00:00Z',
  }]);
  vi.mocked(pushApi.getPushPersonalizationExperiment).mockRejectedValue(
    new Error('experiment details unavailable'),
  );
  vi.mocked(pushApi.getPushBanditReadiness).mockRejectedValue(
    new Error('readiness unavailable'),
  );
  vi.mocked(pushApi.getPushPersonalizationShuffleTest).mockRejectedValue(
    new Error('shuffle unavailable'),
  );
  vi.mocked(pushApi.getPushIncrementalLift).mockRejectedValue(
    new Error('lift unavailable'),
  );
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe('Push Quality cross-page async journey', () => {
  it('keeps one top-level evaluator section and preserves the project', async () => {
    renderPushQualityTest(<PushReferenceSnapshotsPage />);

    expect(screen.queryByRole('tab', { name: 'Шаблоны проверок' })).toBeNull();
    fireEvent.click(await screen.findByRole('tab', { name: 'Проверки' }));

    await waitFor(() => expect(window.location.pathname).toBe(
      '/ai-agent-testing/push-quality/evaluators',
    ));
    expect(new URLSearchParams(window.location.search).get('projectId'))
      .toBe(projectId);
  });

  it('preserves project routing and never turns rejected resources into empty results', async () => {
    const client = createPushQualityTestClient();
    const view = renderPushQualityTest(
      <PushReferenceSnapshotsPage />,
      client,
    );

    expect(screen.queryByRole('combobox', { name: 'Проект' })).toBeNull();
    expect(await screen.findByRole('button', {
      name: 'Повторить загрузку: снимки источников',
    })).toBeTruthy();
    expect(screen.queryByText('Для проекта пока нет снимков источников.'))
      .toBeNull();

    fireEvent.click(screen.getByRole('tab', { name: 'Персонализация' }));
    await waitFor(() => expect(window.location.pathname).toBe(
      '/ai-agent-testing/push-quality/personalization',
    ));
    expect(new URLSearchParams(window.location.search).get('projectId'))
      .toBe(projectId);

    view.rerender(
      <PushQualityTestProviders client={client}>
        <PushPersonalizationLabPage />
      </PushQualityTestProviders>,
    );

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
  });
});
