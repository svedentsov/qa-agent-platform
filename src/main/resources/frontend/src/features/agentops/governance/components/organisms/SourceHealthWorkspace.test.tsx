import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { SourceHealthResponse } from '../../types';
import { SourceHealthWorkspace } from './SourceHealthWorkspace';

const data: SourceHealthResponse = {
  kpis: [
    {
      code: 'source_coverage',
      title: 'Покрытие источников',
      value: 98.2,
      unit: '%',
      status: 'success',
      description: 'покрытие',
      history: [
        { timestamp: '2026-04-24T08:00:00.000Z', value: 96.8 },
        { timestamp: '2026-04-24T09:00:00.000Z', value: 98.2 },
      ],
    },
    {
      code: 'stale_signals',
      title: 'Устаревшие сигналы',
      value: 2,
      unit: 'count',
      status: 'warning',
      description: 'устаревшие сигналы',
    },
  ],
  confidenceImpact: {
    currentConfidence: 67,
    confidenceLevel: 'moderate',
    sourceHealthScore: 87,
    explanation: 'Качество части источников снижает уверенность итоговой оценки.',
    topNegativeSources: [
      {
        sourceId: 'source-2',
        sourceCode: 'review_feedback',
        sourceName: 'Reviewer Feedback',
        riskLevel: 'HIGH',
        confidenceDropPercent: 12.4,
        affectedMetricsCount: 3,
      },
    ],
  },
  metricsUnderThreat: [
    {
      metricId: 'metric-1',
      metricCode: 'review_acceptance_rate',
      metricName: 'Review Acceptance Rate',
      groupCode: 'quality',
      groupName: 'Quality',
      riskLevel: 'HIGH',
      sourceCount: 1,
      reason: 'high risk source',
      affectedSources: [
        {
          sourceId: 'source-2',
          sourceCode: 'review_feedback',
          sourceName: 'Reviewer Feedback',
          riskLevel: 'HIGH',
          confidenceDropPercent: 12.4,
          affectedMetricsCount: 3,
        },
      ],
    },
  ],
  selectedSourceImpact: {
    sourceId: 'source-2',
    sourceCode: 'review_feedback',
    sourceName: 'Reviewer Feedback',
    riskLevel: 'HIGH',
    impactLevel: 'high',
    currentConfidence: 84,
    degradedConfidence: 41,
    confidenceDelta: 43,
    affectedDomains: ['Quality'],
    affectedAgents: [
      {
        agentName: 'Агент качества оценок',
        impactLevel: 'high',
        reason: 'linked metrics',
        inferred: true,
      },
    ],
    metricImpacts: [
      {
        metricId: 'metric-1',
        metricCode: 'review_acceptance_rate',
        metricName: 'Review Acceptance Rate',
        groupName: 'Quality',
        currentReliability: 80,
        degradedReliability: 40,
        confidenceDrop: 40,
        impactLevel: 'high',
        domains: ['Quality'],
      },
    ],
    recommendedActions: [
      {
        code: 'recommendation-1',
        label: 'Восстановить качество источника',
        type: 'stored_recommendation',
        priority: 'high',
        description: 'Открытая рекомендация из agentops_recommendations',
      },
    ],
  },
  sources: [
    {
      sourceId: 'source-1',
      code: 'llm_telemetry',
      name: 'LLM Telemetry',
      sourceType: 'telemetry',
      owner: 'platform',
      schemaVersion: 'v3.14',
      healthScore: 96,
      riskLevel: 'LOW',
      signalsCount: 128000000,
      metricsUsedCount: 12,
      domains: ['Quality', 'qa', 'Safety', 'security', 'GenAI'],
      completenessPercent: 99.2,
      freshnessP95Seconds: 120,
      errorRatePercent: 0.18,
      lastSyncAt: '2026-04-24T10:00:00.000Z',
      problemTypes: [],
    },
    {
      sourceId: 'source-2',
      code: 'review_feedback',
      name: 'Reviewer Feedback',
      sourceType: 'human_feedback',
      owner: 'quality',
      schemaVersion: 'v1.7',
      healthScore: 72,
      riskLevel: 'HIGH',
      signalsCount: 8600000,
      metricsUsedCount: 6,
      completenessPercent: 91.3,
      freshnessP95Seconds: 780,
      errorRatePercent: 1.12,
      lastSyncAt: '2026-04-24T09:00:00.000Z',
      problemTypes: ['stale_signal'],
    },
  ],
  events: [
    {
      id: 'event-1',
      sourceId: 'source-2',
      eventType: 'freshness_degradation',
      severity: 'HIGH',
      title: 'Reviewer Feedback задерживается',
      description: 'P95 freshness вышел за целевой диапазон.',
      detectedAt: '2026-04-24T09:30:00.000Z',
    },
  ],
  problemBreakdown: [
    {
      type: 'stale_signal',
      severity: 'medium',
      count: 2,
    },
  ],
};

describe('SourceHealthWorkspace', () => {
  afterEach(cleanup);

  const renderWorkspace = (payload = data) => render(
    <SourceHealthWorkspace
      data={payload}
      formatDomain={(value) => ({
        genai: 'RAG',
        quality: 'QA',
        qa: 'QA',
        safety: 'Безопасность',
        security: 'Безопасность',
      }[value.trim().toLowerCase()] ?? value)}
    />
  );

  it('renders source table, health summary and quality events', () => {
    renderWorkspace();

    expect(screen.getByText('98.2%')).toBeTruthy();
    expect(screen.getByText('Телеметрия языковой модели')).toBeTruthy();
    expect(screen.getAllByText('Обратная связь ревьюеров').length).toBeGreaterThan(0);
    expect(screen.getByText('Итоговая уверенность')).toBeTruthy();
    expect(screen.getByText('67.0%')).toBeTruthy();
    expect(screen.getByText('Здоровье источников: 87.0')).toBeTruthy();
    expect(screen.getByText('QA, Безопасность, RAG')).toBeTruthy();
    expect(screen.getByText('Метрики под угрозой')).toBeTruthy();
    expect(screen.getAllByText('Доля принятых ревью').length).toBeGreaterThan(0);
    expect(screen.getByText('Агент качества оценок')).toBeTruthy();
    expect(screen.getByText('Восстановить качество источника')).toBeTruthy();
    expect(screen.getByText('Обратная связь ревьюеров задерживается')).toBeTruthy();
  });

  it('renders a stable empty state for partial backend responses', () => {
    render(<SourceHealthWorkspace data={{} as SourceHealthResponse} />);

    expect(screen.getByText('Показатели здоровья пока не рассчитаны.')).toBeTruthy();
    expect(screen.queryByText('Сигналов')).toBeNull();
    expect(screen.getByText('По текущим фильтрам источники не найдены.')).toBeTruthy();
    expect(screen.getByText('Выберите источник для анализа влияния.')).toBeTruthy();
    expect(screen.getByText('Открытых событий нет.')).toBeTruthy();
  });

  it('filters sources and events by problem KPI click', () => {
    renderWorkspace();

    expect(screen.getByText('Телеметрия языковой модели')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Фильтровать по проблеме: Устаревшие сигналы' }));

    expect(screen.queryByText('Телеметрия языковой модели')).toBeNull();
    expect(screen.getAllByText('Обратная связь ревьюеров').length).toBeGreaterThan(0);
    expect(screen.getByText('Обратная связь ревьюеров задерживается')).toBeTruthy();
  });

  it('renders error state', () => {
    render(<SourceHealthWorkspace errorMessage="не удалось загрузить источники" />);

    expect(screen.getByText(/не удалось загрузить источники/)).toBeTruthy();
  });
});
