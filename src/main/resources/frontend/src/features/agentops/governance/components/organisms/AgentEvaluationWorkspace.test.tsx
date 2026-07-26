import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { AgentMetricsDashboardResponse } from '../../types';
import { AgentEvaluationWorkspace } from './AgentEvaluationWorkspace';

const dashboard: AgentMetricsDashboardResponse = {
  headerMeta: {
    generatedAt: '2026-04-24T10:00:00.000Z',
    baselineFound: true,
    dataFreshness: 'scorecard_runtime',
    dataQualityStatus: 'full_data',
    dataQualityWarnings: [],
    actionPlanUrl: '/agentops/metrics-hub',
    runtimeRunCount: 1,
    scorecardCount: 1,
    tokenMeasuredRunCount: 1,
    costMeasuredRunCount: 1,
    latestDataAt: '2026-04-24T10:00:00.000Z',
  },
  kpis: [
    {
      key: 'overall_score',
      title: 'Итоговый балл',
      value: 82.4,
      formattedValue: '82.4',
      delta: -3.1,
      deltaDirection: 'degraded',
      severity: 'warning',
      sourceMetricCode: 'overall_score',
    },
    {
      key: 'success_rate',
      title: 'Успешность',
      value: 92.1,
      formattedValue: '92.1%',
      unit: '%',
      delta: 4.7,
      deltaUnit: '%',
      deltaDirection: 'improved',
      severity: 'good',
      sourceMetricCode: 'success_rate',
    },
  ],
  levelSummaries: [
    {
      agentLevel: 'L3',
      score: 76,
      status: 'warning',
      scoreDelta: -2,
      successRate: 86,
      reliability: 90,
      safety: 97,
      p95LatencySec: 1.8,
      failures: 2,
      hardGateViolations: 0,
      agentCount: 3,
      runCount: 1,
      knownOutcomeRunCount: 1,
      scoredAgentCount: 1,
    },
  ],
  agents: [
    {
      scorecardId: 'score-1',
      projectId: 'project-1',
      agentName: 'support-agent',
      modelName: 'gpt-4o',
      agentLevel: 'L3',
      score: 91.2,
      verdict: 'PASS',
      scoreSource: 'scorecard',
      executionStatus: 'SUCCESS',
      runCount: 1,
      knownOutcomeRunCount: 1,
      successfulRunCount: 1,
      technicalSuccessRate: 100,
      totalTokens: 1200,
      tokenMeasuredRunCount: 1,
      costMeasuredRunCount: 1,
      scoreTrend: [
        { timestamp: '2026-04-22T10:00:00.000Z', value: 88.3 },
        { timestamp: '2026-04-24T10:00:00.000Z', value: 91.2 },
      ],
      costUsd: 12.5,
      p95LatencySec: 2.3,
      failures: 0,
      hardGateViolation: false,
      lastRunId: 'run-1',
      lastRunAt: '2026-04-24T10:00:00.000Z',
      lastCalculatedAt: '2026-04-24T10:00:00.000Z',
    },
  ],
  topRisks: [
    {
      title: 'Рост p95 задержки для уровня L3',
      description: 'Текущее значение: 2.3 сек, базовая линия: 1.8 сек, изменение: 0.5 сек.',
      severity: 'high',
      entityType: 'level',
      entityId: 'L3',
      agentLevel: 'L3',
      metricCode: 'p95_latency_sec',
      currentValue: 2.3,
      baselineValue: 1.8,
      delta: 0.5,
    },
  ],
  degradingMetrics: [
    {
      metricCode: 'p95_latency_sec',
      metricName: '95-й перцентиль задержки',
      scope: 'level',
      agentLevel: 'L3',
      currentValue: 2.3,
      baselineValue: 1.8,
      delta: 0.5,
      deltaDirection: 'up',
      severity: 'high',
      unit: 's',
    },
  ],
  recommendedActions: [
    {
      code: 'analyze_slow_paths',
      title: 'Разобрать медленные маршруты оркестрации',
      description: 'Проверьте самые медленные запуски.',
      priority: 'high',
      agentLevel: 'L3',
      metricCode: 'p95_latency_sec',
    },
  ],
  hardGateSummary: {
    totalViolations: 1,
    evaluatedScorecardCount: 1,
    evaluationStatus: 'evaluated',
    delta: 1,
    violatingAgents: ['support-agent'],
    violatingMetrics: ['policy'],
    highestSeverity: 'high',
    items: [
      {
        scorecardId: 'score-1',
        agentName: 'support-agent',
        agentLevel: 'L3',
        metricCode: 'policy',
        metricName: 'Соответствие политике',
        reason: 'ниже порога',
        severity: 'high',
      },
    ],
  },
  pageMeta: {
    offset: 0,
    limit: 50,
    returned: 1,
    total: 1,
    hasMore: false,
  },
};

describe('AgentEvaluationWorkspace', () => {
  afterEach(cleanup);

  it('renders dashboard kpis, levels, agent rows, row action and recommended actions', () => {
    render(<AgentEvaluationWorkspace dashboard={dashboard} />);

    expect(screen.getByText('82.4')).toBeTruthy();
    expect(screen.getByText('support-agent')).toBeTruthy();
    expect(screen.getByRole('columnheader', { name: 'Оценка качества' })).toBeTruthy();
    expect(screen.getByRole('columnheader', { name: 'Техническая работа' })).toBeTruthy();
    expect(screen.getByRole('columnheader', { name: 'Телеметрия' })).toBeTruthy();
    expect(screen.getByText('gpt-4o')).toBeTruthy();
    expect(screen.getAllByText('L3').length).toBeGreaterThan(0);
    expect(screen.getByText('Рост p95 задержки для уровня L3')).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Жесткие ограничения' })).toBeTruthy();
    expect(screen.queryByText('Agents')).toBeNull();
    expect(screen.queryByText('Failures')).toBeNull();
    expect(screen.queryByText('Hard Gate')).toBeNull();
    expect(screen.getByText('оценочные карточки и сигналы выполнения')).toBeTruthy();
    expect(screen.getByText('Разобрать медленные маршруты оркестрации')).toBeTruthy();
    expect(screen.getByRole('link', { name: 'Открыть план действий' }).getAttribute('href')).toBe('/agentops/metrics-hub');
    expect(screen.getByRole('link', { name: 'Инспектор' }).getAttribute('href')).toBe('/agentops/run-inspector?runId=run-1');
  });

  it('renders empty states without broken pagination range', () => {
    render(
      <AgentEvaluationWorkspace
        dashboard={{
          ...dashboard,
          agents: [],
          topRisks: [],
          degradingMetrics: [],
          recommendedActions: [],
          hardGateSummary: {
            totalViolations: 0,
            evaluatedScorecardCount: 0,
            evaluationStatus: 'not_evaluated',
            delta: null,
            violatingAgents: [],
            violatingMetrics: [],
            highestSeverity: 'none',
            items: [],
          },
          pageMeta: {
            offset: 0,
            limit: 50,
            returned: 0,
            total: 0,
            hasMore: false,
          },
        }}
      />
    );

    expect(screen.getByText('Нет агентов для выбранных фильтров.')).toBeTruthy();
    expect(screen.getByText('Нет критичных рисков.')).toBeTruthy();
    expect(screen.getByText('0-0 из 0')).toBeTruthy();
  });

  it('does not present a runtime-only agent as quality-scored or telemetry-measured', () => {
    render(
      <AgentEvaluationWorkspace
        dashboard={{
          ...dashboard,
          headerMeta: {
            ...dashboard.headerMeta,
            dataFreshness: 'runtime_only',
            dataQualityStatus: 'partial_data',
            dataQualityWarnings: ['missing_scorecards', 'missing_token_measurements', 'missing_cost_measurements'],
            runtimeRunCount: 1,
            scorecardCount: 0,
            tokenMeasuredRunCount: 0,
            costMeasuredRunCount: 0,
          },
          kpis: dashboard.kpis.map((kpi) => (
            kpi.key === 'overall_score'
              ? { ...kpi, value: null, formattedValue: null }
              : kpi
          )),
          levelSummaries: [{
            ...dashboard.levelSummaries[0],
            score: null,
            runCount: 1,
            knownOutcomeRunCount: 1,
            scoredAgentCount: 0,
            successRate: 100,
          }],
          agents: [{
            ...dashboard.agents[0],
            scorecardId: null,
            score: null,
            verdict: 'no_data',
            scoreSource: 'not_evaluated',
            scoreTrend: [],
            costUsd: null,
            totalTokens: null,
            tokenMeasuredRunCount: 0,
            costMeasuredRunCount: 0,
          }],
          hardGateSummary: {
            totalViolations: 0,
            evaluatedScorecardCount: 0,
            evaluationStatus: 'not_evaluated',
            delta: null,
            violatingAgents: [],
            violatingMetrics: [],
            highestSeverity: 'none',
            items: [],
          },
        }}
      />
    );

    expect(screen.getAllByText('Не оценено').length).toBeGreaterThan(0);
    expect(screen.getByText('Scorecard для запусков не создавался')).toBeTruthy();
    expect(screen.getByText('Токены: не записаны')).toBeTruthy();
    expect(screen.getByText('Стоимость: не записана')).toBeTruthy();
    expect(screen.getByText('Успешно')).toBeTruthy();
    expect(screen.getByText('Не оценивались')).toBeTruthy();
  });
});
