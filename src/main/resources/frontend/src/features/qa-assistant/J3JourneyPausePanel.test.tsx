import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { J3JourneyPausePanel } from './J3JourneyPausePanel';
import type {
  J3CandidateRun,
  J3JourneyPauseView,
  QaAssistantClient,
  QaAssistantScope,
} from './types';

const scope: QaAssistantScope = {
  tenantId: 'tenant-j3',
  projectId: '43300000-0000-4000-8000-000000000001',
  sessionId: '43300000-0000-4000-8000-000000000002',
  workspaceId: '43300000-0000-4000-8000-000000000003',
};

const pause = (overrides: Partial<J3JourneyPauseView> = {}): J3JourneyPauseView => ({
  pauseId: '43300000-0000-4000-8000-000000000010',
  workspaceId: scope.workspaceId,
  runId: '43300000-0000-4000-8000-000000000011',
  stepId: '43300000-0000-4000-8000-000000000012',
  taskId: '43300000-0000-4000-8000-000000000013',
  requestId: '43300000-0000-4000-8000-000000000014',
  approvalId: '43300000-0000-4000-8000-000000000014',
  phase: 'REPRODUCTION',
  snapshotHash: 'a'.repeat(64),
  targetHash: 'b'.repeat(64),
  requestedBy: 'tester-one',
  requestedAt: '2026-07-13T08:00:00Z',
  taskStatus: 'WAITING_APPROVAL',
  decisionState: 'PENDING',
  databaseNow: '2026-07-13T08:01:00Z',
  ...overrides,
});

const candidate: J3CandidateRun = {
  runRef: 'tms:43300000-0000-4000-8000-000000000020',
  title: 'Повторный прогон оплаты',
  sourceLabel: 'Раздел тестовых прогонов',
  status: 'FAILED',
  commitHash: '1'.repeat(40),
  configurationHash: 'c'.repeat(64),
  totalTests: 2,
  passedTests: 1,
  failedTests: 1,
  completedAt: '2026-07-13T08:10:00Z',
};

const api = (overrides: Partial<QaAssistantClient> = {}) => ({
  findJ3JourneyPause: vi.fn().mockResolvedValue(pause()),
  listJ3CandidateRuns: vi.fn().mockResolvedValue([candidate]),
  approveJ3JourneyPause: vi.fn().mockResolvedValue(pause({
    decisionState: 'APPROVED',
    taskStatus: 'QUEUED',
    decidedBy: 'tester-two',
    decidedAt: '2026-07-13T08:12:00Z',
  })),
  rejectJ3JourneyPause: vi.fn(),
  ...overrides,
} as unknown as QaAssistantClient);

describe('J3JourneyPausePanel', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('uses a server-filtered completed run without asking for a run identifier', async () => {
    const client = api();
    const onError = vi.fn();
    render(<J3JourneyPausePanel scope={scope} assistantRunId="43300000-0000-4000-8000-000000000099"
      client={client} onError={onError} />);

    expect(await screen.findByText('Повторный прогон оплаты')).toBeTruthy();
    expect(screen.queryByLabelText(/идентификатор|UUID/i)).toBeNull();
    fireEvent.click(screen.getByRole('radio'));
    fireEvent.change(screen.getByPlaceholderText('Что проверено и почему принято это решение?'), {
      target: { value: 'Падение воспроизведено в отдельном прогоне' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Использовать как воспроизведение' }));

    await waitFor(() => expect(client.approveJ3JourneyPause).toHaveBeenCalledWith(
      scope,
      pause().pauseId,
      pause().approvalId,
      candidate.runRef,
      'Падение воспроизведено в отдельном прогоне',
      expect.stringMatching(/^j3-human-decision-/),
    ));
    expect(await screen.findByText(/Решение: APPROVED/)).toBeTruthy();
  });

  it('shows the exact defect text and sends no selected run for draft approval', async () => {
    const draftPause = pause({
      phase: 'DEFECT_DRAFT',
      pauseId: '43300000-0000-4000-8000-000000000030',
      requestId: '43300000-0000-4000-8000-000000000031',
      approvalId: '43300000-0000-4000-8000-000000000031',
      draft: {
        draftHash: 'd'.repeat(64),
        trackerProject: scope.projectId,
        issueType: 'BUG',
        severity: 'HIGH',
        title: 'Падение оплаты подтверждено',
        description: 'Точный текст с проверяемыми ссылками на прогоны.',
      },
    });
    const client = api({
      findJ3JourneyPause: vi.fn().mockResolvedValue(draftPause),
      approveJ3JourneyPause: vi.fn().mockResolvedValue({
        ...draftPause, decisionState: 'APPROVED', taskStatus: 'QUEUED',
      }),
    });
    render(<J3JourneyPausePanel scope={scope} assistantRunId="43300000-0000-4000-8000-000000000098"
      client={client} onError={vi.fn()} />);

    expect(await screen.findByText('Падение оплаты подтверждено')).toBeTruthy();
    expect(screen.getByText('Точный текст с проверяемыми ссылками на прогоны.')).toBeTruthy();
    expect(client.listJ3CandidateRuns).not.toHaveBeenCalled();
    fireEvent.change(screen.getByPlaceholderText('Что проверено и почему принято это решение?'), {
      target: { value: 'Текст проверен другим тестировщиком' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Утвердить черновик' }));

    await waitFor(() => expect(client.approveJ3JourneyPause).toHaveBeenCalledWith(
      scope, draftPause.pauseId, draftPause.approvalId, '',
      'Текст проверен другим тестировщиком', expect.any(String),
    ));
  });
});
