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
import { formatCurrency } from '../../utils/formatters';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface CostTrendChartProps {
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
  if (granularity === 'hour') {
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
    compareValue: point.compareValue ?? null,
  }));

const formatCurrencyTick = (value: number) => {
  if (!Number.isFinite(value)) {
    return '$0';
  }
  if (Math.abs(value) < 1) {
    return `$${value.toFixed(2)}`;
  }
  if (Math.abs(value) < 10) {
    return `$${value.toFixed(1)}`;
  }
  if (Math.abs(value) >= 1000) {
    return `$${(value / 1000).toFixed(1)}K`;
  }
  return `$${Math.round(value)}`;
};

export const CostTrendChart: React.FC<CostTrendChartProps> = ({
  points,
  granularity = 'day',
  isLoading = false,
  errorMessage,
  onRetry,
}) => {
  if (isLoading) {
    return <div className={styles.loadingState}>Загрузка графика стоимости...</div>;
  }

  if (errorMessage) {
    return (
      <div className={styles.errorState}>
        <div>Не удалось загрузить график стоимости: {errorMessage}</div>
        {onRetry && (
          <button type="button" className={styles.secondaryButton} onClick={onRetry}>
            Повторить
          </button>
        )}
      </div>
    );
  }

  const data = mapTrend(points, granularity);
  if (data.length === 0) {
    return <div className={styles.emptyState}>Нет данных по стоимости за выбранный период.</div>;
  }

  return (
    <>
      <div className={styles.chartLegend}>
        <span className={styles.legendItem}>
          <span className={styles.legendSwatchCost} />
          <span className={styles.legendLabel}>Общая стоимость</span>
        </span>
        <span className={styles.legendItem}>
          <span className={styles.legendSwatchCostCompare} />
          <span className={styles.legendLabel}>Стоимость (пред. 7 дней)</span>
        </span>
      </div>
      <div className={styles.chartCanvas}>
        <ResponsiveContainer width="100%" height="100%" minWidth={1} minHeight={180} initialDimension={{ width: 320, height: 180 }}>
          <LineChart
            key={`${granularity}:${data[0]?.date ?? ''}:${data[data.length - 1]?.date ?? ''}:${data.length}`}
            data={data}
            margin={{ top: 4, right: 10, left: 0, bottom: 2 }}
          >
            <CartesianGrid stroke="#e2e8f0" vertical={false} />
            <XAxis dataKey="date" axisLine={false} tickLine={false} tick={{ fontSize: 11, fill: '#64748b' }} tickMargin={8} />
            <YAxis
              axisLine={false}
              tickLine={false}
              tick={{ fontSize: 11, fill: '#64748b' }}
              tickFormatter={formatCurrencyTick}
              tickMargin={8}
              width={48}
            />
            <Tooltip formatter={(value: number) => formatCurrency(value)} />
            <Line
              type="linear"
              dataKey="value"
              stroke="#2563eb"
              strokeWidth={2}
              dot={{ r: 3, fill: '#2563eb', strokeWidth: 0 }}
              activeDot={{ r: 4 }}
              isAnimationActive={false}
            />
            <Line
              type="linear"
              dataKey="compareValue"
              stroke="#3b82f6"
              strokeWidth={2}
              strokeDasharray="4 4"
              dot={{ r: 2.5, fill: '#ffffff', stroke: '#3b82f6', strokeWidth: 1.5 }}
              activeDot={{ r: 4 }}
              connectNulls
              isAnimationActive={false}
            />
          </LineChart>
        </ResponsiveContainer>
      </div>
    </>
  );
};
