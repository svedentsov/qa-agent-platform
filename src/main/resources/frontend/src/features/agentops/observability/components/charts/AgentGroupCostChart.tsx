import React from 'react';
import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { AgentGroupCostDto, AgentGroupCostTrendPointDto } from '../../types';
import { formatCurrency, formatDateLabel } from '../../utils/formatters';
import styles from '../../styles/ObservabilityDashboard.module.css';
import metricStyles from '../../../metrics/components/MetricsPlatform.module.css';
import { Button } from '../../../../../components';
import { cspClassName } from '../../../../../security/cspDynamicStyles';

interface AgentGroupCostChartProps {
  points: AgentGroupCostDto[];
  trendPoints: AgentGroupCostTrendPointDto[];
  isLoading?: boolean;
  errorMessage?: string | null;
  onRetry?: () => void;
}

const GROUP_COLORS: Record<string, string> = {
  L6: 'hsl(var(--chart-1))',
  L5: 'hsl(var(--chart-5))',
  L4: 'hsl(var(--chart-6))',
  L3: 'hsl(var(--chart-3))',
  L2: 'hsl(var(--muted-foreground))',
  UNKNOWN: 'hsl(var(--foreground-subtle))',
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
          <Button type="button" className={styles.secondaryButton} onClick={onRetry}>
            Повторить
          </Button>
        )}
      </div>
    );
  }

  if (trendPoints.length === 0) {
    return (
      <div className={styles.emptyState}>
        {points.length > 0 ? 'Тренд стоимости по группам пока не рассчитан.' : 'Нет данных по группам агентов.'}
      </div>
    );
  }

  const groupKeys = getGroupKeys(trendPoints);
  const chartData = trendPoints.map((point) => {
    const row: Record<string, number | string> = {
      date: formatDateLabel(point.timestamp),
    };
    groupKeys.forEach((group) => {
      row[group] = point.groupCosts?.[group] ?? 0;
    });
    return row;
  });
  const firstTotal = trendPoints[0]?.totalCostUsd ?? 0;
  const lastTotal = trendPoints[trendPoints.length - 1]?.totalCostUsd ?? 0;
  const groupTotals = Object.fromEntries(groupKeys.map((group) => [
    group,
    trendPoints.reduce((sum, point) => sum + (point.groupCosts?.[group] ?? 0), 0),
  ]));
  const leadingGroup = groupKeys.reduce((leader, group) => (
    (groupTotals[group] ?? 0) > (groupTotals[leader] ?? 0) ? group : leader
  ), groupKeys[0]);
  const summary = `Общая стоимость изменилась с ${formatCurrency(firstTotal)} до ${formatCurrency(lastTotal)}. Наибольший вклад за период у группы ${leadingGroup}: ${formatCurrency(groupTotals[leadingGroup] ?? 0)}.`;

  return (
    <>
      <div className={styles.chartCanvas} role="img" aria-label={summary}>
        <ResponsiveContainer width="100%" height="100%" minWidth={1} minHeight={180} initialDimension={{ width: 320, height: 180 }}>
          <BarChart data={chartData} margin={{ top: 4, right: 8, left: 0, bottom: 0 }}>
            <CartesianGrid stroke="hsl(var(--border))" vertical={false} />
            <XAxis dataKey="date" axisLine={false} tickLine={false} tick={{ fontSize: 12, fill: 'hsl(var(--muted-foreground))' }} />
            <YAxis
              axisLine={false}
              tickLine={false}
              tick={{ fontSize: 12, fill: 'hsl(var(--muted-foreground))' }}
              tickFormatter={formatCurrencyTick}
            />
            <Tooltip formatter={(value: number) => formatCurrency(value)} />
            {groupKeys.map((group) => (
              <Bar
                key={group}
                dataKey={group}
                stackId="group-cost"
                fill={GROUP_COLORS[group] ?? 'hsl(var(--muted-foreground))'}
                isAnimationActive={false}
              />
            ))}
          </BarChart>
        </ResponsiveContainer>
      </div>
      <div className={styles.groupsLegend}>
        {groupKeys.map((group) => (
          <span key={group} className={styles.groupsLegendItem}>
            <span
              className={cspClassName(
                { backgroundColor: GROUP_COLORS[group] ?? 'hsl(var(--muted-foreground))' },
                styles.groupsLegendDot,
              )}
            />
            {group}
          </span>
        ))}
      </div>
      <p className={metricStyles.chartSummary}>{summary}</p>
      <table className={metricStyles.visuallyHidden}>
        <caption>Табличные данные стоимости по группам агентов</caption>
        <thead><tr><th>Период</th>{groupKeys.map((group) => <th key={group}>{group}</th>)}</tr></thead>
        <tbody>
          {chartData.map((row) => (
            <tr key={String(row.date)}>
              <th>{row.date}</th>
              {groupKeys.map((group) => <td key={group}>{formatCurrency(Number(row[group] ?? 0))}</td>)}
            </tr>
          ))}
        </tbody>
      </table>
    </>
  );
};
