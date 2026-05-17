import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { useRouter } from '../../../../hooks/useRouter';
import { useFailureDiagnostics, useRetryFailureDiagnosticsRun } from '../hooks/useAgentOpsGovernanceQueries';
import type { FailureDiagnosticsResponse } from '../types';
import { FailureDiagnosticsPage } from './FailureDiagnosticsPage';

vi.mock('react-hot-toast', () => ({
  default: {
    success: vi.fn(),
    error: vi.fn(),
  },
}));

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useFailureDiagnostics: vi.fn(),
  useRetryFailureDiagnosticsRun: vi.fn(),
}));

const navigate = vi.fn();
const mutateAsync = vi.fn();

const diagnostics: FailureDiagnosticsResponse = {
  header: {
    runId: 'run-1',
    displayRunId: 'TR-2025-05-15-00123',
    projectId: 'project-1',
    scorecardId: 'scorecard-1',
    modelVersionId: 'model-1',
    status: 'failed',
    verdict: 'failed',
    agentName: 'SupportAI',
    agentLevel: 'L3',
    scenario: 'Refund Policy - Complex Scenario',
    modelName: 'gpt-4.1',
    environment: 'Staging',
    startedAt: '2025-05-15T07:42:31Z',
    durationMs: 134000,
    triggeredBy: 'API',
    commitSha: '8f3c1d2',
    commitUrl: null,
  },
  navigation: {
    inspectorPath: '/agentops/run-inspector?runId=run-1',
    reviewDetailsPath: '/agentops/runs/run-1/review',
    evaluationPanelPath: '/agentops/evaluation-panel?runId=run-1',
    lineagePath: '/agentops/run-lineage?runId=run-1',
    supportQualityPath: '/agentops/support-quality',
  },
  testCase: {
    scenarioId: 'scenario-1',
    testCaseId: 'TC-10427',
    title: 'Refund Policy - Complex Scenario',
    description: 'User asks about refund policy for a partially used subscription.',
    packageCode: 'support_refunds',
    packageName: 'Support Refunds',
    userInput: 'I used the premium plan for 7 days. Am I eligible for a refund?',
    inputPayload: null,
    expectedOutcome: null,
    riskTags: ['refund'],
  },
  resultSummary: {
    stepsExecuted: 12,
    stepsTotal: 15,
    assertionsPassed: 2,
    assertionsFailed: 1,
    assertionsTotal: 3,
    scorePercent: 62.5,
    severity: 'high',
    severityLabel: 'High',
    verdict: 'failed',
  },
  failureReason: {
    title: 'Incorrect refund eligibility',
    summary: 'The agent omitted partial usage eligibility within the 14-day window.',
    category: 'policy_mismatch',
    source: 'assertion',
    metricCode: 'policy_accuracy',
    signalCode: 'response',
    assertionCode: 'refund_partial_usage',
  },
  status: {
    status: 'failed',
    firstFailure: 'Step 8',
    failedAssertions: ['refund_partial_usage'],
    badgeTone: 'danger',
  },
  failedStep: {
    stepCode: 'step-8',
    stepTitle: 'Step 8: Check refund eligibility for partial usage',
    status: 'failed',
    userInput: 'I used the premium plan for 7 days. Am I eligible for a refund?',
    expected: {
      title: 'Ожидаемый результат',
      text: 'Yes. You are eligible for a prorated refund within 14 days of purchase.',
      tone: 'expected',
      payload: null,
    },
    actual: {
      title: 'Фактический результат',
      text: 'Refunds are only available if you cancel within 7 days of purchase.',
      tone: 'actual',
      payload: null,
    },
    assertion: {
      code: 'refund_partial_usage',
      title: 'Response should include eligibility for partial usage within 14 days.',
      status: 'failed',
      severity: 'high',
      expected: '14 days',
      actual: '7 days',
      metricCode: 'policy_accuracy',
      signalCode: 'response',
    },
    diff: {
      chunks: [
        {
          type: 'removed',
          text: 'Refunds are only available if you cancel within 7 days of purchase.',
          oldStart: 1,
          oldLines: 1,
          newStart: 0,
          newLines: 0,
        },
        {
          type: 'added',
          text: 'Yes. You are eligible for a prorated refund within 14 days of purchase.',
          oldStart: 0,
          oldLines: 0,
          newStart: 1,
          newLines: 1,
        },
      ],
      expectedText: 'Yes. You are eligible for a prorated refund within 14 days of purchase.',
      actualText: 'Refunds are only available if you cancel within 7 days of purchase.',
      mode: 'word',
    },
    traceRefs: [],
  },
  rootCause: {
    likelyRootCause: 'Агент опирался на устаревшую информацию о политике из базы знаний.',
    confidence: 'medium',
    contributingFactors: [
      {
        code: 'outdated_policy',
        label: 'Устаревший документ политики',
        evidence: 'Получен policy_v1.8 вместо policy_v2.3.',
        severity: 'high',
        traceEventId: 'trace-1',
      },
    ],
    recommendations: [
      {
        code: 'recency_boost',
        title: 'Добавить boost актуальности',
        description: 'Предпочитать последние документы политики для refund-интентов.',
        priority: 'high',
        metricCode: 'retrieval_quality',
        signalCode: 'retrieved_documents',
        expectedImpact: 8,
      },
    ],
    retrievedDocuments: [],
  },
  logsTrace: {
    lines: [
      {
        timestamp: '2025-05-15T07:42:50Z',
        offsetMs: 19000,
        level: 'error',
        message: 'Step 8 failed refund eligibility assertion.',
        status: 'failed',
        eventType: 'validation',
        traceEventId: 'trace-1',
      },
    ],
    total: 1,
    truncated: false,
  },
  stackTrace: {
    errorType: 'AssertionError',
    message: 'Expected response to include eligibility for partial usage within 14 days.',
    frames: ['at validateResponse (validators/responseValidator.ts:45:13)'],
    traceEventId: 'trace-1',
    available: true,
  },
  relatedFailures: [
    {
      runId: 'run-0',
      displayRunId: 'TR-2025-05-14-00098',
      testCaseId: 'TC-10427',
      testCaseTitle: 'Refund Policy - Complex Scenario',
      failedStep: 'Step 8',
      failureReason: 'Incorrect refund eligibility',
      date: '2025-05-14T11:15:00Z',
      environment: 'Staging',
      status: 'failed',
      diagnosticsPath: '/agentops/runs/run-0/failure-diagnostics',
    },
  ],
  retryOptions: {
    retryFrom: [
      {
        value: 'failed_scenario',
        label: 'Проваленный сценарий',
        description: 'Повторить только проваленный сценарий.',
        disabled: false,
      },
      {
        value: 'entire_run',
        label: 'Весь прогон',
        description: 'Повторить полный прогон.',
        disabled: false,
      },
    ],
    retryMode: [
      {
        value: 'same_configuration',
        label: 'Та же конфигурация',
        description: 'Использовать ту же конфигурацию прогона.',
        disabled: false,
      },
    ],
    defaults: {
      retryFrom: 'failed_scenario',
      retryMode: 'same_configuration',
    },
    canRetry: true,
    disabledReason: null,
  },
  pageMeta: {
    generatedAt: '2025-05-15T07:43:00Z',
    includeTracePayload: false,
    relatedFailureCount: 1,
    logLineCount: 1,
    stackTraceAvailable: true,
    warnings: [],
  },
};

const setup = (options: {
  pathname?: string;
  search?: string;
  data?: FailureDiagnosticsResponse;
  isLoading?: boolean;
  error?: Error | null;
  isPending?: boolean;
} = {}) => {
  vi.mocked(useRouter).mockReturnValue({
    pathname: options.pathname ?? '/agentops/failure-diagnostics',
    search: options.search ?? '?runId=run-1',
    sessionId: null,
    navigate,
  });
  vi.mocked(useFailureDiagnostics).mockReturnValue({
    data: options.data,
    isLoading: options.isLoading ?? false,
    error: options.error ?? null,
  } as ReturnType<typeof useFailureDiagnostics>);
  vi.mocked(useRetryFailureDiagnosticsRun).mockReturnValue({
    mutateAsync,
    isPending: options.isPending ?? false,
  } as ReturnType<typeof useRetryFailureDiagnosticsRun>);
};

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe('FailureDiagnosticsPage', () => {
  it('рендерит рабочую область диагностики падения', () => {
    setup({ data: diagnostics });

    render(<FailureDiagnosticsPage />);

    expect(screen.getByText('TR-2025-05-15-00123')).toBeTruthy();
    expect(screen.getByText('Сводка результата')).toBeTruthy();
    expect(screen.getByText('Анализ первопричины')).toBeTruthy();
    expect(screen.getByText('Логи и трасса')).toBeTruthy();
    expect(screen.getByText('Связанные падения')).toBeTruthy();
    expect(screen.getByText('Параметры повтора')).toBeTruthy();
    expect(screen.getByText('Агент опирался на устаревшую информацию о политике из базы знаний.')).toBeTruthy();
  });

  it('запускает повтор с настройками по умолчанию и переходит к новой диагностике', async () => {
    setup({ data: diagnostics });
    mutateAsync.mockResolvedValue({
      runId: 'run-2',
      status: 'queued',
      scorecardId: 'scorecard-2',
      diagnosticsPath: '/agentops/runs/run-2/failure-diagnostics',
    });

    render(<FailureDiagnosticsPage />);

    await userEvent.click(screen.getAllByRole('button', { name: /^Повторить$/i })[0]);

    expect(mutateAsync).toHaveBeenCalledWith({
      runId: 'run-1',
      payload: {
        retryFrom: 'failed_scenario',
        mode: 'same_configuration',
        createdBy: 'failure-diagnostics-ui',
      },
    });
    await waitFor(() => {
      expect(navigate).toHaveBeenCalledWith('/agentops/runs/run-2/failure-diagnostics');
    });
  });

  it('рендерит пустое состояние без runId', () => {
    setup({ search: '', data: undefined });

    render(<FailureDiagnosticsPage />);

    expect(screen.getByText('Откройте упавший прогон')).toBeTruthy();
    expect(screen.getByText('Передайте runId в URL, чтобы посмотреть диагностику падения.')).toBeTruthy();
  });

  it('рендерит состояния загрузки и ошибки API', () => {
    setup({ data: undefined, isLoading: true });
    const { rerender } = render(<FailureDiagnosticsPage />);

    expect(screen.getByText('Загрузка диагностики падения...')).toBeTruthy();

    setup({ data: undefined, isLoading: false, error: new Error('Diagnostics API failed') });
    rerender(<FailureDiagnosticsPage />);

    expect(screen.getByText('Diagnostics API failed')).toBeTruthy();
  });

  it('рендерит отсутствие связанных падений, стек-трейса и отключенный повтор', () => {
    setup({
      data: {
        ...diagnostics,
        relatedFailures: [],
        stackTrace: {
          errorType: null,
          message: null,
          frames: [],
          traceEventId: null,
          available: false,
        },
        retryOptions: {
          ...diagnostics.retryOptions,
          canRetry: false,
          disabledReason: 'Повтор требует support-quality прогон с конфигурацией агента и модели.',
        },
      },
    });

    render(<FailureDiagnosticsPage />);

    expect(screen.getByText('Связанные падения не найдены.')).toBeTruthy();
    expect(screen.getByText('Стек-трейс не зафиксирован.')).toBeTruthy();
    expect(screen.getByText('Повтор требует support-quality прогон с конфигурацией агента и модели.')).toBeTruthy();
    screen.getAllByRole('button', { name: /^Повторить$/i }).forEach((button) => {
      expect((button as HTMLButtonElement).disabled).toBe(true);
    });
  });
});
