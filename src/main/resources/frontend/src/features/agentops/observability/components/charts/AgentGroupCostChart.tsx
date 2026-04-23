import React from 'react';
import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { AgentGroupCostDto, AgentGroupCostTrendPointDto } from '../../types';
import { formatCurrency, formatDateLabel } from '../../utils/formatters';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface AgentGroupCostChartProps {
  points: AgentGroupCostDto[];
  trendPoints: AgentGroupCostTrendPointDto[];
  isLoading?: boolean;
  errorMessage?: string | null;
  onRetry?: () => void;
}

const GROUP_COLORS: Record<string, string> = {
  L6: '#1d4ed8',
  L5: '#4338ca',
  L4: '#0ea5e9',
  L3: '#f59e0b',
  L2: '#94a3b8',
  UNKNOWN: '#64748b',
};

const GROUP_ORDER = ['L6', 'L5', 'L4', 'L3', 'L2', 'UNKNOWN'];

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

const buildFallbackTrend = (points: AgentGroupCostDto[]): AgentGroupCostTrendPointDto[] => {
  if (points.length === 0) {
    return [];
  }
  const timestamp = new Date().toISOString();
  const groupCosts = GROUP_ORDER.reduce<Record<string, number>>((acc, key) => {
    acc[key] = 0;
    return acc;
  }, {});
  points.forEach((point) => {
    const key = point.group || 'UNKNOWN';
    groupCosts[key] = point.totalCostUsd ?? 0;
  });
  const totalCostUsd = points.reduce((sum, point) => sum + (point.totalCostUsd ?? 0), 0);
  return [{ timestamp, groupCosts, totalCostUsd }];
};

const getGroupKeys = (trendPoints: AgentGroupCostTrendPointDto[]): string[] => {
  const discovered = new Set<string>();
  trendPoints.forEach((point) => {
    Object.keys(point.groupCosts ?? {}).forEach((key) => discovered.add(key));
  });
  const discoveredList = [...discovered];
  const normalized = GROUP_ORDER.filter((key) => key !== 'UNKNOWN');
  const missing = normalized.filter((key) => !discovered.has(key));
  const extra = discoveredList.filter((key) => !GROUP_ORDER.includes(key));
  const ordered = [...normalized, ...missing, ...extra].filter((value, idx, arr) => arr.indexOf(value) === idx);
  if (ordered.length === 0) {
    return GROUP_ORDER.slice(0, 5);
  }
  return ordered.sort((left, right) => {
    const leftIdx = GROUP_ORDER.indexOf(left);
    const rightIdx = GROUP_ORDER.indexOf(right);
    if (leftIdx >= 0 && rightIdx >= 0) {
      return leftIdx - rightIdx;
    }
    if (leftIdx >= 0) {
      return -1;
    }
    if (rightIdx >= 0) {
      return 1;
    }
    return left.localeCompare(right);
  });
};

export const AgentGroupCostChart: React.FC<AgentGroupCostChartProps> = ({
  points,
  trendPoints,
  isLoading = false,
  errorMessage,
  onRetry,
}) => {
  if (isLoading) {
    return <div className={styles.loadingState}>Загрузка распределения по группам...</div>;
  }

  if (errorMessage) {
    return (
      <div className={styles.errorState}>
        <div>Не удалось загрузить группы агентов: {errorMessage}</div>
        {onRetry && (
          <button type="button" className={styles.secondaryButton} onClick={onRetry}>
            Повторить
          </button>
        )}
      </div>
    );
  }

  const sourceTrend = trendPoints.length > 0 ? trendPoints : buildFallbackTrend(points);
  if (sourceTrend.length === 0) {
    return <div className={styles.emptyState}>Нет данных по группам агентов.</div>;
  }

  const groupKeys = getGroupKeys(sourceTrend);
  const chartData = sourceTrend.map((point) => {
    const row: Record<string, number | string> = {
      date: formatDateLabel(point.timestamp),
    };
    groupKeys.forEach((group) => {
      row[group] = point.groupCosts?.[group] ?? 0;
    });
    return row;
  });

  return (
    <>
      <div className={styles.chartCanvas}>
        <ResponsiveContainer width="100%" height="100%">
          <BarChart data={chartData} margin={{ top: 4, right: 8, left: 0, bottom: 0 }}>
            <CartesianGrid stroke="#e2e8f0" vertical={false} />
            <XAxis dataKey="date" axisLine={false} tickLine={false} tick={{ fontSize: 12, fill: '#64748b' }} />
            <YAxis
              axisLine={false}
              tickLine={false}
              tick={{ fontSize: 12, fill: '#64748b' }}
              tickFormatter={formatCurrencyTick}
            />
            <Tooltip formatter={(value: number) => formatCurrency(value)} />
            {groupKeys.map((group) => (
              <Bar key={group} dataKey={group} stackId="group-cost" fill={GROUP_COLORS[group] ?? '#64748b'} />
            ))}
          </BarChart>
        </ResponsiveContainer>
      </div>
      <div className={styles.groupsLegend}>
        {groupKeys.map((group) => (
          <span key={group} className={styles.groupsLegendItem}>
            <span className={styles.groupsLegendDot} style={{ backgroundColor: GROUP_COLORS[group] ?? '#64748b' }} />
            {group}
          </span>
        ))}
      </div>
    </>
  );
};
