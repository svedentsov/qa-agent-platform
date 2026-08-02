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

  it('показывает безопасную lineage и ссылку на точное push-оповещение', () => {
    const pushDashboard: MetricsHubResponse = {
      ...dashboard,
      batchAggregates: {
        totalRows: 4,
        partialFailureCount: 0,
        rowVerdictRates: [
          {
            code: 'BLOCK',
            count: 1,
            denominator: 4,
            denominatorCode: 'FILTERED_ROWS',
            rate: 0.25,
          },
          {
            code: 'REVIEW',
            count: 0,
            denominator: 4,
            denominatorCode: 'FILTERED_ROWS',
            rate: 0,
          },
          {
            code: 'WARN',
            count: 0,
            denominator: 4,
            denominatorCode: 'FILTERED_ROWS',
            rate: 0,
          },
          {
            code: 'PASS',
            count: 3,
            denominator: 4,
            denominatorCode: 'FILTERED_ROWS',
            rate: 0.75,
          },
        ],
        issueRates: [
          {
            code: 'UNRESOLVED_PLACEHOLDER',
            count: 1,
            denominator: 1,
            denominatorCode: 'FILTERED_FINDINGS',
            rate: 1,
          },
        ],
      },
      lineage: {
        profileVersion: 2,
        ruleVersion: 'push-deterministic-rules-v1',
        promptVersion: 'push-semantic-initial-prompts-v1',
        rubricVersion: 'push-semantic-rubrics-v1',
        modelCapabilityProfileVersion: 'gpt-oss-20b-local-v1',
        modelFingerprint:
          '2531630ead84edeec59c117a8e9eb32a347dcc14873aef0f'
          + 'bdd8a15325e3ba1d',
        calibrationProfileVersion: 'gpt-oss-20b-ru-v15',
        calibrationStatus: 'UNCALIBRATED',
        recommendationPolicyVersion: 'push-remediation-v1',
        sourceSha256:
          '7a764dd5d7a6531b6de152b6b4c6b1122dd20b582109308'
          + 'f5b46ba5a253dc9e5',
        configFingerprint:
          'c4bfe1af755e41f13012c4c609f2bd430aad484ceecbe80'
          + '249eb46f87debe60d',
        decisionVersion: 1,
        rootRunId: 'run-42',
        parentRunId: null,
      },
      relatedAlert: {
        alertId: 'alert-42',
        severity: 'CRITICAL',
        status: 'ACTIVE',
        detailsUrl:
          '/agentops/evaluation-alerts?period=24h&projectId=project-42'
          + '&pushRunId=run-42&alertId=alert-42',
      },
    };

    render(<MetricsHubDashboard dashboard={pushDashboard} />);

    expect(screen.getByText('Согласованные агрегаты push-аудита')).toBeTruthy();
    expect(screen.getByRole('list', {
      name: 'Распределение вердиктов push-аудита',
    })).toBeTruthy();
    expect(screen.getByRole('list', {
      name: 'Доли проблем push-аудита',
    })).toBeTruthy();
    expect(screen.getByText('UNRESOLVED_PLACEHOLDER')).toBeTruthy();
    expect(screen.getByText('100.0%')).toBeTruthy();
    expect(screen.getByText('Линия происхождения push-аудита')).toBeTruthy();
    expect(screen.getByText('push-deterministic-rules-v1')).toBeTruthy();
    expect(screen.getByText('gpt-oss-20b-ru-v15')).toBeTruthy();
    expect(screen.getByText('UNCALIBRATED')).toBeTruthy();
    expect(screen.getByRole('link', {
      name: 'Открыть связанное оповещение',
    }).getAttribute('href')).toBe(
      '/agentops/evaluation-alerts?period=24h&projectId=project-42'
      + '&pushRunId=run-42&alertId=alert-42',
    );
    expect(screen.queryByText(/user_id|push text/i)).toBeNull();
  });
});
