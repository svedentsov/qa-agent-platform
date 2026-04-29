import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { useRouter } from '../../../../hooks/useRouter';
import { useRunLineage } from '../hooks/useAgentOpsGovernanceQueries';
import { RunLineageResponse } from '../types';
import { RunLineagePage } from './RunLineagePage';

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useRunLineage: vi.fn(),
}));

const lineageResponse: RunLineageResponse = {
  runHeader: {
    runId: 'run-1',
    scorecardId: 'scorecard-1',
    status: 'completed',
    startedAt: '2026-04-28T10:00:00Z',
    durationMs: 127000,
    agentName: 'Research Analyst',
    scenario: 'Competitive Analysis',
    totalScore: 87,
    totalScoreRatio: 0.87,
    verdict: 'PASS',
  },
  pipelineStages: [
    { code: 'run_event', label: 'Run Event', count: 1 },
    { code: 'raw_signal', label: 'Raw Signal', count: 1 },
    { code: 'derived_signal', label: 'Derived Signal', count: 1 },
    { code: 'metric_score', label: 'Metric Score', count: 1 },
    { code: 'group_score', label: 'Group Score', count: 1 },
    { code: 'final_score', label: 'Final Score', score: 0.87 },
    { code: 'verdict', label: 'Verdict', verdict: 'PASS' },
  ],
  legend: [
    { code: 'raw_signal', label: 'Raw signals', color: '#2563eb' },
    { code: 'metric', label: 'Metrics', color: '#f97316' },
  ],
  eventRows: [
    {
      index: 1,
      eventId: 'event-1',
      eventTime: '2026-04-28T10:00:01Z',
      eventType: 'tool_call',
      eventStatus: 'pass',
      rawSignalCode: 'trace_links',
      rawValue: { value: 7 },
      transformationRule: 'links / 10',
      derivedSignalCode: 'trace_coverage',
      derivedValue: 0.7,
      metricCode: 'traceability',
      metricName: 'Trace Coverage',
      groupCode: 'quality',
      groupName: 'Quality',
      metricImpact: 0.07,
      weightImpact: 0.049,
      verdictImpact: 0.01,
      evidenceObjectLabel: 'obj_123',
    },
  ],
  summary: {
    runEvents: 1,
    rawSignals: 1,
    derivedSignals: 1,
    metrics: 1,
    groups: 1,
    artifacts: 1,
    finalScore: 0.87,
    finalScoreRatio: 0.87,
    verdict: 'PASS',
  },
  scoreExplanation: {
    totalScore: 0.87,
    totalScoreRatio: 0.87,
    scoreScale: 'ratio',
    verdict: 'PASS',
    thresholds: {
      pass: 0.8,
      warn: 0.6,
      fail: 0.4,
    },
    topPositiveDrivers: [
      {
        metricCode: 'traceability',
        metricName: 'Trace Coverage',
        groupCode: 'quality',
        groupName: 'Quality',
        contribution: 0.049,
        status: 'pass',
      },
    ],
    topNegativeDrivers: [],
    groupBreakdown: [
      {
        groupCode: 'quality',
        groupName: 'Quality',
        contribution: 0.049,
        normalizedScore: 0.7,
        status: 'pass',
      },
    ],
    hardGatesPassed: 0,
    hardGatesTotal: 0,
    explanation: 'Traceability contribution kept the verdict above the pass threshold.',
  },
  selectedSignal: {
    selectedCode: 'trace_coverage',
    selectedType: 'derived_signal',
    label: 'Trace Coverage',
    value: 0.7,
    contribution: 0.049,
    status: 'pass',
    chain: [
      { type: 'raw_signal', code: 'trace_links', label: 'Trace Links', value: 7, status: 'pass' },
      { type: 'derived_signal', code: 'trace_coverage', label: 'Trace Coverage', value: 0.7, status: 'pass' },
      { type: 'metric', code: 'traceability', label: 'Traceability', value: 0.7, status: 'pass' },
    ],
    artifacts: [],
  },
  relatedArtifacts: [
    {
      id: 'artifact-1',
      runId: 'run-1',
      artifactType: 'trace',
      name: 'Trace evidence',
      uri: 'agentops://evidence/obj_123',
    },
  ],
};

const mockPage = (navigate = vi.fn()) => {
  vi.mocked(useRouter).mockReturnValue({
    pathname: '/agentops/run-lineage',
    search: '?runId=run-1&selectedSignalCode=trace_coverage',
    sessionId: null,
    navigate,
  });
  vi.mocked(useRunLineage).mockReturnValue({
    data: lineageResponse,
    isLoading: false,
    isFetching: false,
    error: null,
    refetch: vi.fn(),
  } as unknown as ReturnType<typeof useRunLineage>);
  return navigate;
};

describe('RunLineagePage', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('renders lineage data without export or import actions', () => {
    mockPage();

    render(<RunLineagePage />);

    expect(screen.getByText('Research Analyst')).toBeTruthy();
    expect(screen.getByText('Competitive Analysis')).toBeTruthy();
    expect(screen.getAllByText('trace_coverage').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Покрытие трассировки').length).toBeGreaterThan(0);
    expect(screen.getByText('Доказательство трассировки')).toBeTruthy();
    expect(screen.queryByText(/Export|Import|\u042d\u043a\u0441\u043f\u043e\u0440\u0442|\u0418\u043c\u043f\u043e\u0440\u0442/i)).toBeNull();
  });

  it('updates selected signal and metric when a lineage row is clicked', async () => {
    const user = userEvent.setup();
    const navigate = mockPage();

    render(<RunLineagePage />);

    await user.click(screen.getAllByRole('row')[1]);

    expect(navigate).toHaveBeenCalledWith(expect.stringContaining('/agentops/run-lineage?'));
    expect(navigate).toHaveBeenCalledWith(expect.stringContaining('runId=run-1'));
    expect(navigate).toHaveBeenCalledWith(expect.stringContaining('selectedSignalCode=trace_coverage'));
    expect(navigate).toHaveBeenCalledWith(expect.stringContaining('selectedMetricCode=traceability'));
  });
});
