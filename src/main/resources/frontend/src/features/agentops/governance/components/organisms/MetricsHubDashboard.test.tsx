import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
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
      metricName: 'Точность',
      groupCode: 'quality',
      groupName: 'Качество',
      rawValue: 86.3,
      normalizedScore: 86.3,
      weightPercent: 20,
      contribution: 17.26,
      status: 'PASS',
      hardGate: false,
    },
    {
      metricCode: 'drift',
      metricName: 'Оценка дрейфа',
      groupCode: 'reliability',
      groupName: 'Надежность',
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
      metricName: 'Оценка дрейфа',
      rawValue: 41.7,
      failThreshold: 60,
      passed: false,
      reason: 'Уровень дрейфа выше порога',
    },
  ],
  topContributors: [
    {
      metricCode: 'accuracy',
      metricName: 'Точность',
      contribution: 17.26,
    },
  ],
  recommendations: [
    {
      id: 'r1',
      priority: 'HIGH',
      title: 'Снизить дрейф',
      description: 'Обновить базовую линию на свежих продуктивных данных.',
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

  it('отображает итоговую оценку, строки метрик и рекомендации', () => {
    const onOpenMetricRiskDashboard = vi.fn();
    render(<MetricsHubDashboard dashboard={dashboard} onOpenMetricRiskDashboard={onOpenMetricRiskDashboard} />);

    const kpis = screen.getByRole('region', { name: 'Ключевые показатели' });
    expect(within(kpis).getByText('82.4')).toBeTruthy();
    expect(within(kpis).getByText('из 100')).toBeTruthy();
    expect(screen.getAllByText('Точность')[0]).toBeTruthy();
    expect(screen.getAllByText('Оценка дрейфа')[0]).toBeTruthy();

    fireEvent.click(screen.getByRole('tab', { name: 'Рекомендации (1)' }));
    expect(screen.getByText('Снизить дрейф')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Открыть панель риска для Точность' }));
    expect(onOpenMetricRiskDashboard).toHaveBeenCalledWith('accuracy');
  });

  it('отображает состояние ошибки', () => {
    render(<MetricsHubDashboard errorMessage="сервер недоступен" />);

    expect(screen.getByText(/сервер недоступен/)).toBeTruthy();
  });

  it('отображает частичный ответ панели без падения', () => {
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

    expect(screen.getAllByText('Нет данных').length).toBeGreaterThan(0);
    expect(screen.getByText('Метрики не рассчитаны')).toBeTruthy();

    fireEvent.click(screen.getByRole('tab', { name: 'Вклады (0)' }));
    expect(screen.getByText('Вклады не рассчитаны')).toBeTruthy();
  });

  it('не подменяет рассчитанный ноль отсутствием данных', () => {
    const zeroDashboard: MetricsHubResponse = {
      ...dashboard,
      scoreSummary: { totalScore: 0, verdict: 'PASS', persistedScorecard: true },
      metrics: [{ ...dashboard.metrics[0], rawValue: 0, normalizedScore: 0, contribution: 0 }],
    };

    render(<MetricsHubDashboard dashboard={zeroDashboard} />);

    const kpis = screen.getByRole('region', { name: 'Ключевые показатели' });
    expect(within(kpis).getByText('0.0')).toBeTruthy();
    expect(within(kpis).queryByText('Нет данных')).toBeNull();
  });
});
