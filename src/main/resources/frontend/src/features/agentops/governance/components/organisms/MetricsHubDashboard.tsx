import React, { useState } from 'react';
import {
  Button,
  ProgressBar,
  Tab,
  TabList,
  Text,
  type SelectTabData,
  type SelectTabEvent,
} from '@fluentui/react-components';
import {
  ArrowRight20Regular,
  CheckmarkCircle20Regular,
  DismissCircle20Regular,
} from '@fluentui/react-icons';
import { AppDataGrid, type AppDataGridColumn } from '../../../../../components/fluent/AppDataGrid';
import { AppPageState } from '../../../../../components/fluent/AppPageState';
import {
  DataFreshness,
  MetricCard,
  MetricDelta,
  MetricStatusBadge,
  normalizeMetricStatus,
} from '../../../metrics/components';
import { MetricsHubResponse, MetricScoreDto } from '../../types';
import { formatDateTime, formatPercent, formatScore } from '../../utils';
import { InsightList } from '../molecules/InsightList';
import { MetricContributionRow } from '../molecules/MetricContributionRow';
import { SectionPanel } from '../molecules/SectionPanel';
import styles from '../../styles/AgentOpsGovernance.module.css';
import metricStyles from '../../../metrics/components/MetricsFluent.module.css';

interface MetricsHubDashboardProps {
  dashboard?: MetricsHubResponse;
  isLoading?: boolean;
  errorMessage?: string | null;
  onRetry?: () => void;
  onOpenMetricRiskDashboard?: (metricCode: string) => void;
}

type SummaryTab = 'verdict' | 'rules' | 'contributions' | 'recommendations';

const compareModeLabel = (value?: string | null): string => {
  const raw = (value ?? '').trim();
  const labels: Record<string, string> = {
    period: 'Предыдущий период',
    model: 'Версия модели',
    none: 'Без сравнения',
    current_vs_baseline: 'Текущий период к базовой линии',
    current_vs_previous: 'Текущий период к предыдущему',
  };
  return raw ? labels[raw.toLowerCase()] ?? raw : 'Сравнение не задано';
};

export const MetricsHubDashboard: React.FC<MetricsHubDashboardProps> = ({
  dashboard,
  isLoading = false,
  errorMessage,
  onRetry,
  onOpenMetricRiskDashboard,
}) => {
  const [summaryTab, setSummaryTab] = useState<SummaryTab>('verdict');

  if (isLoading && !dashboard) {
    return <AppPageState kind="loading" title="Загружаем метрики и итоговые оценки…" />;
  }
  if (errorMessage) {
    return (
      <AppPageState
        kind="error"
        title="Не удалось загрузить центр метрик"
        description={errorMessage}
        actionLabel={onRetry ? 'Повторить' : undefined}
        onAction={onRetry}
      />
    );
  }
  if (!dashboard) {
    return (
      <AppPageState
        kind="empty"
        title="Нет данных за выбранный период"
        description="Измените период, модель или агента и примените фильтры. Нулевые значения будут показаны отдельно от отсутствующих данных."
      />
    );
  }

  const metrics = dashboard.metrics ?? [];
  const hardGateResults = dashboard.hardGateResults ?? [];
  const topContributors = dashboard.topContributors ?? [];
  const recommendations = dashboard.recommendations ?? [];
  const verdict = dashboard.scoreSummary?.verdict ?? 'no_data';
  const noScoreData = normalizeMetricStatus(verdict) === 'no_data';
  const totalScore = dashboard.scoreSummary?.totalScore;
  const persistedScorecard = Boolean(dashboard.scoreSummary?.persistedScorecard);
  const generatedAt = dashboard.headerMeta?.generatedAt;
  const dataFreshness = dashboard.headerMeta?.dataFreshness;
  const compareSummary = dashboard.compareSummary ?? null;
  const passedHardGates = hardGateResults.filter((gate) => gate.passed).length;
  const failedHardGates = hardGateResults.length - passedHardGates;
  const compareDelta = compareSummary?.scoreDelta;

  const columns: AppDataGridColumn<MetricScoreDto>[] = [
    {
      columnId: 'metric',
      label: 'Метрика',
      minWidth: 190,
      idealWidth: 250,
      compare: (left, right) => left.metricName.localeCompare(right.metricName, 'ru'),
      renderCell: (metric) => <Text weight="semibold">{metric.metricName}</Text>,
    },
    {
      columnId: 'metricCode',
      label: 'Код',
      minWidth: 120,
      idealWidth: 160,
      compare: (left, right) => left.metricCode.localeCompare(right.metricCode, 'ru'),
      renderCell: (metric) => <Text size={200} className={metricStyles.metricCode}>{metric.metricCode}</Text>,
    },
    {
      columnId: 'group',
      label: 'Группа',
      minWidth: 130,
      compare: (left, right) => left.groupName.localeCompare(right.groupName, 'ru'),
      renderCell: (metric) => <MetricStatusBadge status={metric.groupCode} label={metric.groupName} showRawStatusInTitle={false} />,
    },
    {
      columnId: 'raw',
      label: 'Значение',
      minWidth: 105,
      compare: (left, right) => (left.rawValue ?? Number.NEGATIVE_INFINITY) - (right.rawValue ?? Number.NEGATIVE_INFINITY),
      renderCell: (metric) => metric.rawValue == null ? <MetricStatusBadge status="no_data" /> : formatScore(metric.rawValue, 2),
    },
    {
      columnId: 'score',
      label: 'Норм. балл',
      minWidth: 150,
      compare: (left, right) => left.normalizedScore - right.normalizedScore,
      renderCell: (metric) => (
        <div className={metricStyles.scoreCell}>
          <ProgressBar
            value={Math.max(0, Math.min(1, metric.normalizedScore / 100))}
            color={metric.status.toLowerCase().includes('pass') ? 'success' : 'warning'}
            aria-label={`Нормализованный балл ${metric.metricName}: ${formatScore(metric.normalizedScore, 1)} из 100`}
          />
          <Text size={200}>{formatScore(metric.normalizedScore, 1)}</Text>
        </div>
      ),
    },
    {
      columnId: 'weight',
      label: 'Вес',
      minWidth: 80,
      compare: (left, right) => left.weightPercent - right.weightPercent,
      renderCell: (metric) => formatPercent(metric.weightPercent, 0),
    },
    {
      columnId: 'contribution',
      label: 'Вклад',
      minWidth: 90,
      compare: (left, right) => left.contribution - right.contribution,
      renderCell: (metric) => formatScore(metric.contribution, 2),
    },
    {
      columnId: 'delta',
      label: 'Изменение',
      minWidth: 130,
      compare: (left, right) => (left.scoreDelta ?? 0) - (right.scoreDelta ?? 0),
      renderCell: (metric) => (
        <MetricDelta
          value={metric.scoreDelta}
          formattedValue={metric.scoreDelta == null ? undefined : formatScore(metric.scoreDelta, 1)}
          betterWhen="up"
        />
      ),
    },
    {
      columnId: 'status',
      label: 'Статус',
      minWidth: 130,
      renderCell: (metric) => <MetricStatusBadge status={metric.status} />,
    },
    {
      columnId: 'action',
      label: 'Детали',
      minWidth: 84,
      renderCell: (metric) => onOpenMetricRiskDashboard ? (
        <Button
          appearance="subtle"
          icon={<ArrowRight20Regular />}
          aria-label={`Открыть панель риска для ${metric.metricName}`}
          onClick={() => onOpenMetricRiskDashboard(metric.metricCode)}
        />
      ) : null,
    },
  ];

  const handleSummaryTab = (_: SelectTabEvent, data: SelectTabData) => setSummaryTab(data.value as SummaryTab);

  return (
    <div className={styles.mainColumn}>
      <section className={styles.kpiGrid} aria-label="Ключевые показатели">
        <MetricCard
          title="Итоговый балл"
          value={noScoreData ? null : formatScore(totalScore, 1)}
          unit="из 100"
          state={noScoreData ? 'no-data' : totalScore === 0 ? 'zero' : 'value'}
          status={verdict}
          meta={persistedScorecard ? 'Скоркард сохранён' : 'Расчёт онлайн'}
          delta={compareSummary?.baselineFound ? compareDelta : undefined}
          deltaFormattedValue={compareDelta == null ? undefined : formatScore(compareDelta, 1)}
          betterWhen="up"
          definition="Итоговый взвешенный балл по метрикам выбранной модели оценки."
        />
        <MetricCard
          title="Жесткие правила"
          value={hardGateResults.length ? `${passedHardGates} из ${hardGateResults.length}` : null}
          state={hardGateResults.length ? (passedHardGates === 0 ? 'zero' : 'value') : 'not-calculated'}
          status={failedHardGates ? 'warning' : hardGateResults.length ? 'pass' : 'not_calculated'}
          meta={failedHardGates ? `${failedHardGates} требуют внимания` : hardGateResults.length ? 'Все пройдены' : undefined}
          definition="Обязательные пороги, нарушение которых влияет на итоговый вердикт."
        />
        <MetricCard
          title="Метрики в модели"
          value={metrics.length}
          state={noScoreData && metrics.length === 0 ? 'no-data' : metrics.length === 0 ? 'zero' : 'value'}
          meta={<DataFreshness label={dataFreshness} />}
          definition="Количество метрик, участвующих в текущем расчёте."
        />
        <MetricCard
          title="Последнее обновление"
          value={generatedAt ? formatDateTime(generatedAt) : null}
          state={generatedAt ? 'value' : 'no-data'}
          meta={<DataFreshness label={dataFreshness} />}
          definition="Время формирования текущего среза и оценка свежести его источников."
        />
      </section>

      {compareSummary ? (
        <SectionPanel title="Сравнение" subtitle={compareModeLabel(compareSummary.mode)}>
          <div className={styles.cardMeta}>
            <Text>Текущий балл: <strong>{formatScore(compareSummary.currentScore, 1)}</strong></Text>
            <Text>Базовая линия: <strong>{compareSummary.baselineFound ? formatScore(compareSummary.baselineScore, 1) : 'нет данных'}</strong></Text>
            <MetricDelta
              value={compareSummary.baselineFound ? compareDelta : null}
              formattedValue={compareDelta == null ? undefined : formatScore(compareDelta, 1)}
              context={compareModeLabel(compareSummary.mode)}
              betterWhen="up"
            />
          </div>
        </SectionPanel>
      ) : null}

      <SectionPanel
        title="Метрики оценки"
        subtitle="Значения, нормализация, вес, вклад и статус каждой метрики."
      >
        <AppDataGrid
          items={metrics}
          columns={columns}
          getRowId={(metric) => metric.metricCode}
          getRowLabel={(metric) => `${metric.metricName}, ${metric.status}`}
          ariaLabel="Метрики оценки"
          emptyTitle="Метрики не рассчитаны"
          emptyDescription="Для выбранных фильтров нет рассчитанных метрик. Это состояние не считается нулевым значением."
          pageSize={25}
          responsiveCards
        />
      </SectionPanel>

      <SectionPanel title="Разбор результата" subtitle="Вердикт, обязательные правила, ключевые вклады и рекомендации разделены по вкладкам.">
        <TabList selectedValue={summaryTab} onTabSelect={handleSummaryTab} className={metricStyles.summaryTabs} aria-label="Разбор результата">
          <Tab value="verdict">Вердикт</Tab>
          <Tab value="rules">Правила ({hardGateResults.length})</Tab>
          <Tab value="contributions">Вклады ({topContributors.length})</Tab>
          <Tab value="recommendations">Рекомендации ({recommendations.length})</Tab>
        </TabList>
        <div role="tabpanel" aria-label={summaryTab === 'verdict' ? 'Вердикт' : summaryTab === 'rules' ? 'Жесткие правила' : summaryTab === 'contributions' ? 'Топ вкладов' : 'Рекомендации'}>
          {summaryTab === 'verdict' ? (
            <div className={styles.scoreHero}>
              <div>
                <Text size={800} weight="semibold">{noScoreData ? 'Нет данных' : formatScore(totalScore, 1)}</Text>
                {!noScoreData ? <Text size={300}> из 100</Text> : null}
              </div>
              <MetricStatusBadge status={verdict} />
            </div>
          ) : null}
          {summaryTab === 'rules' ? (
            hardGateResults.length ? (
              <ul className={metricStyles.summaryList}>
                {hardGateResults.map((gate) => (
                  <li className={metricStyles.summaryItem} key={gate.metricCode}>
                    {gate.passed
                      ? <CheckmarkCircle20Regular aria-label="Пройдено" />
                      : <DismissCircle20Regular aria-label="Не пройдено" />}
                    <div className={metricStyles.summaryItemText}>
                      <Text weight="semibold">{gate.metricName}</Text>
                      <Text size={200}>{gate.reason ?? 'Порог проверен'}</Text>
                    </div>
                  </li>
                ))}
              </ul>
            ) : <AppPageState kind="empty" title="Правила не рассчитаны" description="Нет результатов обязательных порогов для текущего среза." />
          ) : null}
          {summaryTab === 'contributions' ? (
            topContributors.length
              ? topContributors.map((item) => <MetricContributionRow key={item.metricCode} name={item.metricName} contribution={item.contribution} />)
              : <AppPageState kind="empty" title="Вклады не рассчитаны" description="Нет данных о влиянии отдельных метрик." />
          ) : null}
          {summaryTab === 'recommendations' ? <InsightList recommendations={recommendations} /> : null}
        </div>
      </SectionPanel>
    </div>
  );
};
