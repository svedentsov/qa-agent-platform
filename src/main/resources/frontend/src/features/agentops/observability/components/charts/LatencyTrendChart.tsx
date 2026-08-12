import React from 'react';
import {
  CartesianGrid,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { ObservabilityGranularity, TrendPointDto } from '../../types';
import styles from '../../styles/ObservabilityDashboard.module.css';
import metricStyles from '../../../metrics/components/MetricsFluent.module.css';
import { Button } from '@fluentui/react-components';

interface LatencyTrendChartProps {
  points: TrendPointDto[];
  granularity?: ObservabilityGranularity;
  isLoading?: boolean;
  errorMessage?: string | null;
  onRetry?: () => void;
}

const formatTrendLabel = (timestamp: string, granularity: ObservabilityGranularity): string => {
  const date = new Date(timestamp);
  if (Number.isNaN(date.getTime())) {
    return '-';
  }
  if (granularity === '5m' || granularity === '15m' || granularity === 'hour') {
    return date.toLocaleString('ru-RU', { day: '2-digit', month: 'short', hour: '2-digit', minute: '2-digit' });
  }
  if (granularity === 'week') {
    return `Нед. ${date.toLocaleDateString('ru-RU', { day: '2-digit', month: 'short' })}`;
  }
  return date.toLocaleDateString('ru-RU', { day: '2-digit', month: 'short' });
};

const mapTrend = (items: TrendPointDto[], granularity: ObservabilityGranularity) =>
  items.map((point) => ({
    date: formatTrendLabel(point.timestamp, granularity),
    value: point.value ?? 0,
    secondaryValue: point.secondaryValue ?? null,
  }));

const buildLatencyTicks = (data: Array<{ value: number; secondaryValue: number | null }>): number[] => {
  const maxValue = data.reduce((acc, point) => Math.max(acc, point.value, point.secondaryValue ?? 0), 0);
  const upperBound = Math.max(10, Math.ceil(maxValue / 2) * 2);
  const ticks: number[] = [];
  for (let tick = 0; tick <= upperBound; tick += 2) {
    ticks.push(tick);
  }
  return ticks;
};

const formatSecondsTick = (value: number) => `${Math.round(value)}s`;

export const LatencyTrendChart: React.FC<LatencyTrendChartProps> = ({
  points,
  granularity = 'day',
  isLoading = false,
  errorMessage,
  onRetry,
}) => {
  if (isLoading) {
    return <div className={styles.loadingState}>Загрузка графика задержек...</div>;
  }

  if (errorMessage) {
    return (
      <div className={styles.errorState}>
        <div>Не удалось загрузить график задержек: {errorMessage}</div>
        {onRetry && (
          <Button type="button" className={styles.secondaryButton} onClick={onRetry}>
            Повторить
          </Button>
        )}
      </div>
    );
  }

  const data = mapTrend(points, granularity);
  if (data.length === 0) {
    return <div className={styles.emptyState}>Нет данных по задержкам за выбранный период.</div>;
  }

  const yTicks = buildLatencyTicks(data);
  const yMax = yTicks[yTicks.length - 1];
  const firstValue = data[0]?.value ?? 0;
  const lastValue = data[data.length - 1]?.value ?? 0;
  const direction = lastValue > firstValue ? 'выросла' : lastValue < firstValue ? 'снизилась' : 'не изменилась';
  const maxValue = Math.max(...data.map((point) => Math.max(point.value, point.secondaryValue ?? 0)));
  const summary = `Средняя задержка ${direction}: с ${firstValue.toFixed(2)} до ${lastValue.toFixed(2)} секунды. Максимальное значение с учётом P95 — ${maxValue.toFixed(2)} секунды.`;

  return (
    <>
      <div className={styles.chartLegend}>
        <span className={styles.legendItem}>
          <span className={styles.legendSwatchLatencyAvg} />
          <span className={styles.legendLabel}>Средняя задержка</span>
        </span>
        <span className={styles.legendItem}>
          <span className={styles.legendSwatchLatencyP95} />
          <span className={styles.legendLabel}>P95 задержка</span>
        </span>
      </div>
      <div className={styles.chartCanvas} role="img" aria-label={summary}>
        <ResponsiveContainer width="100%" height="100%" minWidth={1} minHeight={180} initialDimension={{ width: 320, height: 180 }}>
          <LineChart
            key={`${granularity}:${data[0]?.date ?? ''}:${data[data.length - 1]?.date ?? ''}:${data.length}`}
            data={data}
            margin={{ top: 4, right: 10, left: 0, bottom: 2 }}
          >
            <CartesianGrid stroke="var(--colorNeutralStroke2)" vertical={false} />
            <XAxis dataKey="date" axisLine={false} tickLine={false} tick={{ fontSize: 11, fill: 'var(--colorNeutralForeground3)' }} tickMargin={8} />
            <YAxis
              axisLine={false}
              tickLine={false}
              tick={{ fontSize: 11, fill: 'var(--colorNeutralForeground3)' }}
              tickFormatter={formatSecondsTick}
              tickMargin={8}
              width={40}
              ticks={yTicks}
              domain={[0, yMax]}
            />
            <Tooltip formatter={(value: number) => `${value.toFixed(2)}s`} />
            <Line
              type="linear"
              dataKey="value"
              stroke="var(--colorPaletteGreenBorderActive)"
              strokeWidth={2}
              dot={{ r: 3, fill: 'var(--colorPaletteGreenBackground3)', strokeWidth: 0 }}
              activeDot={{ r: 4 }}
              isAnimationActive={false}
            />
            <Line
              type="linear"
              dataKey="secondaryValue"
              stroke="var(--colorPaletteGreenForeground1)"
              strokeWidth={2}
              strokeDasharray="4 4"
              dot={{ r: 2.5, fill: 'var(--colorNeutralBackground1)', stroke: 'var(--colorPaletteGreenForeground1)', strokeWidth: 1.5 }}
              activeDot={{ r: 4 }}
              connectNulls
              isAnimationActive={false}
            />
          </LineChart>
        </ResponsiveContainer>
      </div>
      <p className={metricStyles.chartSummary}>{summary}</p>
      <table className={metricStyles.visuallyHidden}>
        <caption>Табличные данные графика задержки</caption>
        <thead><tr><th>Период</th><th>Средняя задержка</th><th>P95</th></tr></thead>
        <tbody>
          {data.map((point) => (
            <tr key={point.date}>
              <th>{point.date}</th>
              <td>{point.value.toFixed(2)} с</td>
              <td>{point.secondaryValue == null ? 'Нет данных' : `${point.secondaryValue.toFixed(2)} с`}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </>
  );
};
