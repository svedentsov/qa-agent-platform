import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
} from './PushQualityPlatformUi';
import {
  CartesianGrid,
  Line,
  LineChart,
  ReferenceLine,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import React, { useMemo } from 'react';
import { formatCompactTableNumber } from '../../utils/formatters';
import type { MetricRiskDashboardResponse } from '../agentops/governance/types';
import type { PushOperationalDashboardResponse } from './types';
import {
  pushErrorText,
  pushMachineValueLabel,
} from './pushQualityLabels';
import { russianCount } from './pushOperationalPresentation';
import styles from './PushQualityPage.module.css';

const QUALITY_GATE_AGENT = 'push-content-quality-gate';
const SEMANTIC_EVALUATOR_AGENT = 'push-message-semantic-evaluator';

const riskStatusLabel = (status: string): string => {
  const normalized = status.trim().toLowerCase();
  if (normalized === 'warning') return 'Требует внимания';
  if (normalized === 'critical') return 'Критический риск';
  if (normalized === 'healthy' || normalized === 'ok') return 'В норме';
  if (normalized === 'target') return 'В целевом диапазоне';
  return pushMachineValueLabel(status.toUpperCase());
};

type RiskPoint = {
  timestamp: string;
  label: string;
  value: number | null;
  movingAverage: number | null;
  formattedValue?: string | null;
  formattedMovingAverage?: string | null;
  sampleCount?: number | null;
};

type LlmPoint = {
  timestamp: string;
  label: string;
  calls: number | null;
  tokens: number | null;
};

type Props = {
  dashboard: PushOperationalDashboardResponse;
  riskData?: MetricRiskDashboardResponse;
  riskLoading: boolean;
  riskError?: unknown;
  onRetryRisk: () => void;
};

const finiteNumber = (value: unknown): number | null => (
  typeof value === 'number' && Number.isFinite(value) ? value : null
);

const formatNumber = (
  value: number | null | undefined,
  maximumFractionDigits = 2,
): string => value == null || !Number.isFinite(value)
  ? 'Нет данных'
  : value.toLocaleString('ru-RU', { maximumFractionDigits });

const formatInteger = (value: number | null | undefined): string => (
  value == null || !Number.isFinite(value)
    ? 'Нет данных'
    : Math.round(value).toLocaleString('ru-RU')
);

const formatCompactNumber = (value: number): string => (
  new Intl.NumberFormat('ru-RU', {
    notation: 'compact',
    maximumFractionDigits: 1,
  }).format(value)
);

const formatDateLabel = (timestamp: string): string => {
  const date = new Date(timestamp);
  if (Number.isNaN(date.getTime())) return '—';
  return date.toLocaleDateString('ru-RU', {
    day: '2-digit',
    month: 'short',
  });
};

const riskPoints = (
  data: MetricRiskDashboardResponse | undefined,
): RiskPoint[] => (data?.trend ?? [])
  .map((point): RiskPoint | null => {
    const timestamp = point.timestamp ?? '';
    if (!timestamp || Number.isNaN(Date.parse(timestamp))) return null;
    const value = finiteNumber(point.value);
    const movingAverage = finiteNumber(point.movingAverageValue);
    if (value == null && movingAverage == null) return null;
    return {
      timestamp,
      label: formatDateLabel(timestamp),
      value,
      movingAverage,
      formattedValue: point.formattedValue,
      formattedMovingAverage: point.formattedMovingAverageValue,
      sampleCount: point.sampleCount,
    };
  })
  .filter((point): point is RiskPoint => point !== null)
  .sort((left, right) => Date.parse(left.timestamp) - Date.parse(right.timestamp));

const llmPoints = (dashboard: PushOperationalDashboardResponse): LlmPoint[] => {
  const rows = dashboard.groups.find(group => group.groupKey === 'LLM')
    ?.observations
    .filter(observation => (
      observation.kind === 'TIME_SERIES'
      && observation.status === 'AVAILABLE'
      && (observation.metricKey === 'llm_calls_per_day'
        || observation.metricKey === 'llm_tokens_per_day')
      && observation.bucketStart
      && !Number.isNaN(Date.parse(observation.bucketStart))
      && finiteNumber(observation.value) != null
    )) ?? [];
  const byTimestamp = new Map<string, LlmPoint>();

  rows.forEach((observation) => {
    const timestamp = observation.bucketStart ?? '';
    const current = byTimestamp.get(timestamp) ?? {
      timestamp,
      label: formatDateLabel(timestamp),
      calls: null,
      tokens: null,
    };
    const value = finiteNumber(observation.value);
    if (observation.metricKey === 'llm_calls_per_day') current.calls = value;
    if (observation.metricKey === 'llm_tokens_per_day') current.tokens = value;
    byTimestamp.set(timestamp, current);
  });

  return [...byTimestamp.values()]
    .sort((left, right) => Date.parse(left.timestamp) - Date.parse(right.timestamp));
};

const ChartLegend: React.FC<{
  items: Array<{
    label: string;
    tone: 'brand' | 'green' | 'target' | 'warning' | 'danger';
  }>;
}> = ({ items }) => (
  <div className={styles.agentInsightLegend} aria-label="Легенда графика">
    {items.map(item => (
      <span key={item.label}>
        <i aria-hidden="true" data-tone={item.tone} />
        {item.label}
      </span>
    ))}
  </div>
);

const RiskChart: React.FC<{
  data?: MetricRiskDashboardResponse;
  isLoading: boolean;
  error?: unknown;
  onRetry: () => void;
}> = ({ data, isLoading, error, onRetry }) => {
  const points = useMemo(() => riskPoints(data), [data]);
  const currentValue = finiteNumber(data?.summary?.currentValue);
  const status = data?.summary?.status ?? data?.status ?? 'NOT_AVAILABLE';
  const target = finiteNumber(data?.thresholds?.target);
  const warning = finiteNumber(data?.thresholds?.warning);
  const critical = finiteNumber(data?.thresholds?.critical);
  const upperBound = Math.max(
    100,
    ...points.flatMap(point => [point.value ?? 0, point.movingAverage ?? 0]),
    target ?? 0,
    warning ?? 0,
    critical ?? 0,
  );
  const chartUpperBound = Math.ceil(upperBound / 10) * 10;
  const currentLabel = data?.summary?.formattedValue
    ?? formatNumber(currentValue, 3);
  const deltaLabel = data?.summary?.formattedDelta
    ?? data?.summary?.formattedDeltaPercent
    ?? null;
  const summary = points.length > 0
    ? `Канонический балл ${currentLabel}. На графике ${russianCount(points.length, ['точка', 'точки', 'точек'])} за выбранный период.`
    : `Канонический балл ${currentLabel}. Временного ряда за выбранный период нет.`;

  return (
    <article className={styles.agentInsightCard} aria-labelledby="push-agentops-risk-title">
      <header className={styles.agentInsightCardHeader}>
        <div>
          <span className={styles.agentInsightEyebrow}>QUALITY GATE</span>
          <h3 id="push-agentops-risk-title">Канонический балл</h3>
          <code>{QUALITY_GATE_AGENT}</code>
        </div>
        {!isLoading && !error && (
          <div className={styles.agentInsightCurrent}>
            <strong>{currentLabel}</strong>
            <span data-status={status}>{riskStatusLabel(status)}</span>
            {deltaLabel && <small>к прошлому периоду: {deltaLabel}</small>}
          </div>
        )}
      </header>

      {isLoading && (
        <div className={styles.agentInsightState} aria-busy="true">
          <PushSpinner size="tiny" label="Загружаем канонический балл…" />
        </div>
      )}
      {error && !isLoading && (
        <PushFeedbackBanner intent="warning" className={styles.agentInsightState}>
          <PushFeedbackBody>
            {pushErrorText(error, 'Не удалось загрузить канонический балл')}
            <PushButton appearance="transparent" onClick={onRetry}>
              Повторить
            </PushButton>
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {!isLoading && !error && points.length === 0 && (
        <div className={styles.agentInsightState}>
          Нет проектных измерений канонического балла за выбранный период.
        </div>
      )}
      {!isLoading && !error && points.length > 0 && (
        <>
          <ChartLegend items={[
            { label: 'Фактический балл', tone: 'brand' },
            { label: 'Скользящее среднее', tone: 'green' },
            ...(target == null ? [] : [{ label: 'Целевой уровень', tone: 'target' as const }]),
            ...(warning == null ? [] : [{ label: 'Порог внимания', tone: 'warning' as const }]),
            ...(critical == null ? [] : [{ label: 'Критический порог', tone: 'danger' as const }]),
          ]} />
          <div className={styles.agentInsightChart} role="img" aria-label={summary}>
            <ResponsiveContainer
              width="100%"
              height="100%"
              minWidth={1}
              minHeight={200}
              initialDimension={{ width: 480, height: 220 }}
            >
              <LineChart data={points} margin={{ top: 8, right: 8, left: 0, bottom: 2 }}>
                <CartesianGrid stroke="hsl(var(--border-subtle))" vertical={false} />
                <XAxis
                  dataKey="label"
                  axisLine={false}
                  tickLine={false}
                  tick={{ fontSize: 11, fill: 'hsl(var(--muted-foreground))' }}
                  tickMargin={8}
                  interval="preserveStartEnd"
                  minTickGap={42}
                />
                <YAxis
                  axisLine={false}
                  tickLine={false}
                  tick={{ fontSize: 11, fill: 'hsl(var(--muted-foreground))' }}
                  tickFormatter={(value: number) => formatCompactNumber(value)}
                  tickMargin={8}
                  width={40}
                  domain={[0, chartUpperBound]}
                />
                <Tooltip
                  labelFormatter={label => `Дата: ${String(label)}`}
                  formatter={(value: number, name: string) => [
                    formatNumber(value, 3),
                    name === 'movingAverage'
                      ? 'Скользящее среднее'
                      : 'Фактический балл',
                  ]}
                />
                {target != null && (
                  <ReferenceLine
                    y={target}
                    stroke="hsl(var(--success))"
                    strokeDasharray="3 5"
                  />
                )}
                {warning != null && (
                  <ReferenceLine
                    y={warning}
                    stroke="hsl(var(--warning))"
                    strokeDasharray="3 5"
                  />
                )}
                {critical != null && (
                  <ReferenceLine
                    y={critical}
                    stroke="hsl(var(--destructive))"
                    strokeDasharray="3 5"
                  />
                )}
                <Line
                  type="linear"
                  dataKey="value"
                  stroke="hsl(var(--primary))"
                  strokeWidth={2}
                  dot={points.length <= 14 ? { r: 2.5, strokeWidth: 0 } : false}
                  activeDot={{ r: 4 }}
                  connectNulls
                  isAnimationActive={false}
                />
                <Line
                  type="linear"
                  dataKey="movingAverage"
                  stroke="hsl(var(--success))"
                  strokeWidth={2}
                  strokeDasharray="5 4"
                  dot={false}
                  activeDot={{ r: 4 }}
                  connectNulls
                  isAnimationActive={false}
                />
              </LineChart>
            </ResponsiveContainer>
          </div>
          <p className={styles.agentInsightSummary}>{summary}</p>
          <table className={styles.visuallyHidden}>
            <caption>Данные графика канонического балла</caption>
            <thead>
              <tr><th>Дата</th><th>Балл</th><th>Среднее</th><th>Измерения</th></tr>
            </thead>
            <tbody>
              {points.map(point => (
                <tr key={point.timestamp}>
                  <th>{point.label}</th>
                  <td>{point.formattedValue ?? formatNumber(point.value, 3)}</td>
                  <td>{point.formattedMovingAverage ?? formatNumber(point.movingAverage, 3)}</td>
                  <td>{formatInteger(point.sampleCount)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
    </article>
  );
};

const LlmLoadChart: React.FC<{
  dashboard: PushOperationalDashboardResponse;
}> = ({ dashboard }) => {
  const points = useMemo(() => llmPoints(dashboard), [dashboard]);
  const totalCalls = points.reduce((sum, point) => sum + (point.calls ?? 0), 0);
  const totalTokens = points.reduce((sum, point) => sum + (point.tokens ?? 0), 0);
  const summary = points.length > 0
    ? `За период: ${formatInteger(totalCalls)} обращений и ${formatCompactTableNumber(totalTokens)} токенов. На графике ${russianCount(points.length, ['дневной срез', 'дневных среза', 'дневных срезов'])}.`
    : 'За выбранный период нет проектной дневной телеметрии обращений и токенов.';
  const visibleSummary = points.length > 0
    ? `За период: ${formatInteger(totalCalls)} обращений и ${formatCompactTableNumber(totalTokens)} токенов. На графике ${russianCount(points.length, ['дневной срез', 'дневных среза', 'дневных срезов'])}.`
    : summary;

  return (
    <article className={styles.agentInsightCard} aria-labelledby="push-agentops-llm-title">
      <header className={styles.agentInsightCardHeader}>
        <div>
          <span className={styles.agentInsightEyebrow}>SEMANTIC EVALUATOR</span>
          <h3 id="push-agentops-llm-title">Нагрузка семантической проверки</h3>
          <code>{SEMANTIC_EVALUATOR_AGENT}</code>
        </div>
        {points.length > 0 && (
          <dl className={styles.agentInsightTotals}>
            <div><dt>Обращения</dt><dd>{formatInteger(totalCalls)}</dd></div>
            <div>
              <dt>Токены</dt>
              <dd title={`Токены: ${formatCompactTableNumber(totalTokens)}`}>
                {formatCompactTableNumber(totalTokens)}
              </dd>
            </div>
          </dl>
        )}
      </header>

      {points.length === 0 ? (
        <div className={styles.agentInsightState}>
          Нет проектной дневной телеметрии LLM за выбранный период.
        </div>
      ) : (
        <>
          <ChartLegend items={[
            { label: 'Обращения', tone: 'brand' },
            { label: 'Токены', tone: 'green' },
          ]} />
          <div className={styles.agentInsightChart} role="img" aria-label={summary}>
            <ResponsiveContainer
              width="100%"
              height="100%"
              minWidth={1}
              minHeight={200}
              initialDimension={{ width: 480, height: 220 }}
            >
              <LineChart data={points} margin={{ top: 8, right: 0, left: 0, bottom: 2 }}>
                <CartesianGrid stroke="hsl(var(--border-subtle))" vertical={false} />
                <XAxis
                  dataKey="label"
                  axisLine={false}
                  tickLine={false}
                  tick={{ fontSize: 11, fill: 'hsl(var(--muted-foreground))' }}
                  tickMargin={8}
                  interval="preserveStartEnd"
                  minTickGap={42}
                />
                <YAxis
                  yAxisId="calls"
                  axisLine={false}
                  tickLine={false}
                  tick={{ fontSize: 11, fill: 'hsl(var(--muted-foreground))' }}
                  tickFormatter={(value: number) => formatCompactNumber(value)}
                  tickMargin={8}
                  width={38}
                  allowDecimals={false}
                />
                <YAxis
                  yAxisId="tokens"
                  orientation="right"
                  axisLine={false}
                  tickLine={false}
                  tick={{ fontSize: 11, fill: 'hsl(var(--muted-foreground))' }}
                  tickFormatter={(value: number) => formatCompactTableNumber(value)}
                  tickMargin={8}
                  width={46}
                  allowDecimals={false}
                />
                <Tooltip
                  labelFormatter={label => `Дата: ${String(label)}`}
                  formatter={(value: number, name: string) => [
                    name === 'tokens'
                      ? formatCompactTableNumber(value)
                      : formatInteger(value),
                    name === 'tokens' ? 'Токены' : 'Обращения',
                  ]}
                />
                <Line
                  yAxisId="calls"
                  type="linear"
                  dataKey="calls"
                  stroke="hsl(var(--primary))"
                  strokeWidth={2}
                  dot={points.length <= 14 ? { r: 2.5, strokeWidth: 0 } : false}
                  activeDot={{ r: 4 }}
                  connectNulls
                  isAnimationActive={false}
                />
                <Line
                  yAxisId="tokens"
                  type="linear"
                  dataKey="tokens"
                  stroke="hsl(var(--success))"
                  strokeWidth={2}
                  strokeDasharray="5 4"
                  dot={points.length <= 14 ? { r: 2.5, strokeWidth: 0 } : false}
                  activeDot={{ r: 4 }}
                  connectNulls
                  isAnimationActive={false}
                />
              </LineChart>
            </ResponsiveContainer>
          </div>
          <p className={styles.agentInsightSummary} title={summary}>{visibleSummary}</p>
          <table className={styles.visuallyHidden}>
            <caption>Данные графика нагрузки семантической проверки</caption>
            <thead><tr><th>Дата</th><th>Обращения</th><th>Токены</th></tr></thead>
            <tbody>
              {points.map(point => (
                <tr key={point.timestamp}>
                  <th>{point.label}</th>
                  <td>{formatInteger(point.calls)}</td>
                  <td>{point.tokens == null
                    ? 'Нет данных'
                    : formatCompactTableNumber(point.tokens)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
    </article>
  );
};

export const PushAgentOpsInsightCharts: React.FC<Props> = ({
  dashboard,
  riskData,
  riskLoading,
  riskError,
  onRetryRisk,
}) => (
  <section className={styles.agentInsights} aria-labelledby="push-agentops-insights-title">
    <div className={styles.agentInsightsHeading}>
      <div>
        <span className={styles.agentInsightEyebrow}>AGENTOPS · ТЕКУЩИЙ ПРОЕКТ</span>
        <h2 id="push-agentops-insights-title">Сигналы агентов push-аудита</h2>
        <p>
          Качество решения и нагрузка семантической проверки в одном проектном срезе.
        </p>
      </div>
      <span className={styles.agentInsightsPeriod}>
        {formatDateLabel(dashboard.from)} — {formatDateLabel(dashboard.to)}
      </span>
    </div>

    <div className={styles.agentInsightsGrid}>
      <RiskChart
        data={riskData}
        isLoading={riskLoading}
        error={riskError}
        onRetry={onRetryRisk}
      />
      <LlmLoadChart dashboard={dashboard} />
    </div>

    <details className={styles.agentInsightsDetails}>
      <summary>Как собраны эти графики</summary>
      <div>
        <p>
          Канонический балл приходит из панели риска AgentOps с фильтрами по выбранному проекту и агенту <code>{QUALITY_GATE_AGENT}</code>.
        </p>
        <p>
          Обращения и токены берутся из проектной операционной телеметрии агента <code>{SEMANTIC_EVALUATOR_AGENT}</code>. Общие данные observability не подмешиваются.
        </p>
        <p>Отсутствующие измерения показываются как отсутствие данных, а не как ноль.</p>
      </div>
    </details>
  </section>
);
