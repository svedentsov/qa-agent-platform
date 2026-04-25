import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { MetricsHubResponse } from '../../types';
import { MetricsHubDashboard } from './MetricsHubDashboard';

const dashboard: MetricsHubResponse = {
  headerMeta: {
    generatedAt: '2026-04-24T10:00:00.000Z',
    modelVersionId: 'version-1',
    dataFreshness: '2 мин назад',
  },
  scoreSummary: {
    totalScore: 82.4,
    verdict: 'WARN',
    persistedScorecard: true,
  },
  metrics: [
    {
      metricCode: 'accuracy',
      metricName: 'Accuracy',
      groupCode: 'quality',
      groupName: 'Quality',
      rawValue: 86.3,
      normalizedScore: 86.3,
      weightPercent: 20,
      contribution: 17.26,
      status: 'PASS',
      hardGate: false,
    },
    {
      metricCode: 'drift',
      metricName: 'Drift Score',
      groupCode: 'reliability',
      groupName: 'Reliability',
      rawValue: 41.7,
      normalizedScore: 41.7,
      weightPercent: 10,
      contribution: 4.17,
      status: 'WARN',
      hardGate: true,
    },
  ],
  hardGateResults: [
    {
      metricCode: 'drift',
      metricName: 'Drift Score',
      rawValue: 41.7,
      failThreshold: 60,
      passed: false,
      reason: 'Уровень дрейфа выше порога',
    },
  ],
  topContributors: [
    {
      metricCode: 'accuracy',
      metricName: 'Accuracy',
      contribution: 17.26,
    },
  ],
  recommendations: [
    {
      id: 'r1',
      priority: 'HIGH',
      title: 'Снизить дрейф',
      description: 'Обновить baseline на свежих продуктивных данных.',
      status: 'open',
      createdAt: '2026-04-24T10:00:00.000Z',
      updatedAt: '2026-04-24T10:00:00.000Z',
    },
  ],
};

describe('MetricsHubDashboard', () => {
  afterEach(() => {
    cleanup();
  });

  it('renders score summary, metric rows and recommendations', () => {
    render(<MetricsHubDashboard dashboard={dashboard} />);

    expect(screen.getAllByText('82.4 /100')[0]).toBeTruthy();
    expect(screen.getAllByText('Accuracy')[0]).toBeTruthy();
    expect(screen.getAllByText('Drift Score')[0]).toBeTruthy();
    expect(screen.getByText('Снизить дрейф')).toBeTruthy();
  });

  it('renders error state', () => {
    render(<MetricsHubDashboard errorMessage="backend unavailable" />);

    expect(screen.getByText(/backend unavailable/)).toBeTruthy();
  });

  it('renders partial dashboard response without crashing', () => {
    const partialDashboard = {
      headerMeta: {
        generatedAt: '2026-04-24T10:00:00.000Z',
        dataFreshness: 'partial',
      },
      scoreSummary: {
        totalScore: 0,
        verdict: 'no_data',
        persistedScorecard: false,
      },
    } as unknown as MetricsHubResponse;

    render(<MetricsHubDashboard dashboard={partialDashboard} />);

    expect(screen.getByText('0.0 /100')).toBeTruthy();
    expect(screen.getByText('Нет метрик для выбранных фильтров.')).toBeTruthy();
    expect(screen.getByText('Нет данных о вкладах.')).toBeTruthy();
  });
});
