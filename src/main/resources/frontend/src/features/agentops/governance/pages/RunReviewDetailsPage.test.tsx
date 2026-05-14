import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { useRouter } from '../../../../hooks/useRouter';
import { useRecordReviewerInput, useRunReviewDetails } from '../hooks/useAgentOpsGovernanceQueries';
import { RunReviewDetailsResponse } from '../types';
import { RunReviewDetailsPage } from './RunReviewDetailsPage';

vi.mock('react-hot-toast', () => ({
  default: {
    success: vi.fn(),
  },
}));

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useRunReviewDetails: vi.fn(),
  useRecordReviewerInput: vi.fn(),
}));

const response: RunReviewDetailsResponse = {
  header: {
    runId: 'run-1',
    displayRunId: 'run-1',
    scorecardId: 'scorecard-1',
    modelVersionId: 'version-1',
    projectId: 'project-1',
    agentName: 'Support Resolution Agent',
    agentLevel: 'L3',
    scenario: 'Refund request',
    modelName: 'gpt-4o',
    environment: 'production',
    startedAt: '2026-05-14T10:00:00Z',
    durationMs: 102000,
    costUsd: 0.0187,
    inputTokens: 1842,
    outputTokens: 589,
    totalTokens: 2431,
    status: 'completed',
    verdict: 'PASS',
    score: 0.925,
    confidence: 0.93,
  },
  tabs: [],
  metrics: [
    {
      metricResultId: 'metric-1',
      metricCode: 'answer_accuracy',
      metricName: 'Answer accuracy',
      groupCode: 'quality',
      groupName: 'Quality',
      rawValue: 0.92,
      normalizedScore: 0.92,
      normalizedScorePercent: 92,
      weightPercent: 20,
      contribution: 18.4,
      contributionLabel: '18.4',
      thresholdLabel: '>= 0.80',
      thresholdPassed: true,
      status: 'pass',
      hardGate: true,
      hardGatePassed: true,
      evidenceCount: 1,
      evidenceIds: ['evidence-1'],
      traceEventIds: ['trace-1'],
      signalCodes: ['response'],
      reason: 'Passed',
      provenanceSummary: 'scorecard',
    },
  ],
  scorePanel: {
    score: 0.925,
    maxScore: 1,
    scorePercent: 92.5,
    passThreshold: 0.8,
    verdict: 'PASS',
    confidence: 0.93,
    hardGatesPassed: 1,
    hardGatesTotal: 1,
    hardGateViolations: 0,
    hardGateViolationDetails: [],
    reviewerDecision: 'PASS',
    reviewerId: 'qa-user',
    reviewedAt: '2026-05-14T10:05:00Z',
    reviewerComment: 'Looks good',
    reviewerScore: 0.93,
  },
  trace: [
    {
      id: 'trace-1',
      eventType: 'tool_call',
      name: 'search_orders',
      status: 'success',
      offsetMs: 3000,
      durationMs: 800,
      payloadPreview: '{"metricCode":"answer_accuracy"}',
    },
  ],
  toolCalls: [
    {
      id: 'tool-1',
      name: 'search_orders',
      status: 'success',
      durationMs: 800,
      inputSummary: 'order lookup',
      outputSummary: '3 results',
    },
  ],
  output: {
    inputPreview: 'Need refund',
    finalAnswer: 'Refund is available.',
    rawInput: { message: 'Need refund' },
    rawOutput: { response: 'Refund is available.' },
    dialogMessages: [],
    modelUsage: { totalTokens: 2431 },
  },
  evidence: [
    {
      id: 'evidence-1',
      artifactType: 'tool_result',
      name: 'search result',
      contentHash: 'sha256:abc',
      createdAt: '2026-05-14T10:00:05Z',
      metadata: {},
      metricCodes: ['answer_accuracy'],
      signalCodes: ['response'],
      metadataPreview: '{}',
    },
  ],
  reviewerNotes: {
    decision: 'PASS',
    score: 0.93,
    comment: 'Looks good',
    flags: [],
    reviewerId: 'qa-user',
    reviewedAt: '2026-05-14T10:05:00Z',
    qualityStatus: 'high',
    usedMetricCodes: ['answer_accuracy'],
    provenance: {},
  },
  linkedContext: {
    runId: 'run-1',
    scorecardId: 'scorecard-1',
    modelVersionId: 'version-1',
    projectId: 'project-1',
    inspectorPath: '/agentops/run-inspector?runId=run-1',
    lineagePath: '/agentops/run-lineage?runId=run-1',
    evaluationPanelPath: '/agentops/evaluation-panel?runId=run-1',
  },
  pageMeta: {
    generatedAt: '2026-05-14T10:06:00Z',
    includeTracePayload: false,
    metricCount: 1,
    traceEventCount: 1,
    toolCallCount: 1,
    evidenceCount: 1,
    reviewerInputAvailable: true,
  },
};

const mockPage = (search = '') => {
  const navigate = vi.fn();
  const mutateAsync = vi.fn().mockResolvedValue({});
  vi.mocked(useRouter).mockReturnValue({
    pathname: '/agentops/runs/run-1/review',
    search,
    sessionId: null,
    navigate,
  });
  vi.mocked(useRunReviewDetails).mockReturnValue({
    data: response,
    isLoading: false,
    isFetching: false,
    isError: false,
    error: null,
    refetch: vi.fn(),
  } as unknown as ReturnType<typeof useRunReviewDetails>);
  vi.mocked(useRecordReviewerInput).mockReturnValue({
    mutateAsync,
    isPending: false,
  } as unknown as ReturnType<typeof useRecordReviewerInput>);
  return { navigate, mutateAsync };
};

describe('RunReviewDetailsPage', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('renders metrics-first review details without export or import controls', () => {
    mockPage();

    render(<RunReviewDetailsPage />);

    expect(screen.getAllByText('Support Resolution Agent').length).toBeGreaterThan(0);
    expect(screen.getByText('Refund request')).toBeTruthy();
    expect(screen.getByText('Answer accuracy')).toBeTruthy();
    expect(screen.getByText('Нарушения жестких условий не найдены.')).toBeTruthy();
    expect(screen.queryByText(/Export|Import|Download|Upload|Экспорт|Импорт|Скачать|Загрузить/i)).toBeNull();
  });

  it('opens trace and output tabs', async () => {
    const user = userEvent.setup();
    mockPage();

    render(<RunReviewDetailsPage />);

    await user.click(screen.getByRole('button', { name: /Трасса/i }));
    expect(screen.getByText('search_orders')).toBeTruthy();

    await user.click(screen.getByRole('button', { name: /Ответ/i }));
    expect(screen.getByText('Refund is available.')).toBeTruthy();
  });

  it('submits reviewer decision through existing reviewer input mutation', async () => {
    const user = userEvent.setup();
    const { mutateAsync } = mockPage();

    render(<RunReviewDetailsPage />);

    await user.click(screen.getByRole('button', { name: /Ревьюер/i }));
    await user.selectOptions(screen.getByLabelText(/Решение/i), 'needs_changes');
    await user.clear(screen.getByLabelText(/Комментарий/i));
    await user.type(screen.getByLabelText(/Комментарий/i), 'Needs citation check');
    await user.click(screen.getByRole('button', { name: /Сохранить решение/i }));

    expect(mutateAsync).toHaveBeenCalledWith({
      runId: 'run-1',
      payload: expect.objectContaining({
        decision: 'needs_changes',
        comment: 'Needs citation check',
        projectId: 'project-1',
        usedMetricCodes: ['answer_accuracy'],
      }),
    });
  });
});
