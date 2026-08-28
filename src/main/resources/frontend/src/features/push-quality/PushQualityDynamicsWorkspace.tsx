import {

  useQueries,
  useQuery,
} from '@tanstack/react-query';
import {
  CircleAlert,
  ChevronDown,
  ChevronRight,
  ExternalLink,
  Info,
  Pin,
  RefreshCw,
  TrendingDown,
  TrendingUp,
} from 'lucide-react';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useState,
} from 'react';
import {
  FilterField,
  FilterSelect,
} from '../../components/table-toolbar';
import { TableStatusBadge } from '../../components/table';
import { ToggleGroup } from '../../components/toggle-group';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  getPushEvaluatorResultsSummary,
  getPushEvaluationStatus,
  getPushMetricTrends,
  getPushScoreExplanation,
  listPushEvaluationHistory,
  listPushEvaluationProjects,
} from './api';
import {
  buildFormulaGroupLanes,
  buildUiGroupLanes,
  pushDynamicsCheckDelta,
  pushDynamicsDelta,
  pushDynamicsMetricValue,
  pushDynamicsRunDelta,
  type PushDynamicsCheck,
  type PushDynamicsLane,
  type PushDynamicsMetric,
  type PushDynamicsMode,
  type PushDynamicsPoint,
  type PushDynamicsStatusCounts,
} from './pushQualityDynamicsModel';
import type { PushScoreExplanationV1 } from './pushQualityAuditApiContract.generated';
import { pushErrorText } from './pushQualityLabels';
import {
  pushIdentityQuery,
  pushQualityKeys,
  resolvePushQualityProjectId,
} from './pushQualityQueryKeys';
import {
  PushSemanticButton,
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
  PushStatusBadge,
} from './PushQualityPlatformUi';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import type {
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummary,
} from './types';
import styles from './PushQualityDynamics.module.css';

const WINDOWS = [7, 30, 90] as const;
type WindowDays = (typeof WINDOWS)[number];
type RunScope = 'batch' | 'all';

const MAX_RUNS = 16;
const HISTORY_SIZE = 100;
const TREND_METRIC = 'batch_quality_score';

const GROUP_MODE_OPTIONS = [
  { id: 'ui-groups', label: 'UI-макрогруппы' },
  { id: 'formula-groups', label: 'Группы формулы' },
];

const METRIC_OPTIONS = [
  { id: 'score', label: 'Оценка' },
  { id: 'delta', label: 'Δ' },
  { id: 'coverage', label: 'Покрытие' },
];

const windowDaysFromSearch = (search: string): WindowDays => {
  const value = Number(new URLSearchParams(search).get('windowDays'));
  return WINDOWS.includes(value as WindowDays) ? value as WindowDays : 90;
};

const groupModeFromSearch = (search: string): PushDynamicsMode => (
  new URLSearchParams(search).get('groupMode') === 'formula'
    ? 'formula-groups'
    : 'ui-groups'
);

const metricFromSearch = (search: string): PushDynamicsMetric => {
  const value = new URLSearchParams(search).get('metric');
  return value === 'score' || value === 'coverage' ? value : 'delta';
};

const runScopeFromSearch = (search: string): RunScope => (
  new URLSearchParams(search).get('runScope') === 'all' ? 'all' : 'batch'
);

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

const summaryCoverage = (
  summary: PushEvaluatorResultSummary | undefined,
): number | null => {
  if (!summary) return null;
  const expected = summary.items.reduce((total, item) => total + item.expectedRows, 0);
  const scored = summary.items.reduce((total, item) => total + item.scoredRows, 0);
  return expected > 0 ? (scored / expected) * 100 : null;
};

const summaryStatusCounts = (
  summary: PushEvaluatorResultSummary | undefined,
): PushDynamicsStatusCounts => summary?.items.reduce<PushDynamicsStatusCounts>(
  (counts, item) => {
    counts[item.status] += 1;
    return counts;
  },
  { COMPLETED: 0, PARTIAL: 0, NOT_CALCULATED: 0 },
) ?? { COMPLETED: 0, PARTIAL: 0, NOT_CALCULATED: 0 };

const formatScore = (value: number | null | undefined): string => (
  finite(value)
    ? new Intl.NumberFormat('ru-RU', {
      minimumFractionDigits: 2,
      maximumFractionDigits: 2,
    }).format(value)
    : '—'
);

const formatPercent = (value: number | null | undefined): string => (
  finite(value) ? `${formatScore(value)}%` : '—'
);

const formatDelta = (value: number | null | undefined): string => {
  if (!finite(value)) return 'нет baseline';
  if (Math.abs(value) < 0.005) return '0,00';
  return `${value > 0 ? '+' : '−'}${formatScore(Math.abs(value))}`;
};

const formatDate = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: 'short',
}).format(new Date(value));

const formatDateTime = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: 'short',
  hour: '2-digit',
  minute: '2-digit',
}).format(new Date(value));

const verdictTone = (verdict: string | null | undefined) => {
  if (verdict === 'PASS') return 'success' as const;
  if (verdict === 'BLOCK') return 'danger' as const;
  if (verdict === 'WARN' || verdict === 'REVIEW') return 'warning' as const;
  return 'neutral' as const;
};

const verdictLabel = (verdict: string | null | undefined): string => ({
  PASS: 'PASS',
  WARN: 'WARN',
  REVIEW: 'REVIEW',
  BLOCK: 'BLOCK',
}[verdict ?? ''] ?? 'N/A');

const evaluatorStatusLabel = (
  status: PushDynamicsCheck['status'],
): string => ({
  COMPLETED: 'PASS',
  PARTIAL: 'PARTIAL',
  NOT_CALCULATED: 'N/A',
}[status]);

const evaluatorStatusTone = (
  status: PushDynamicsCheck['status'],
) => status === 'COMPLETED'
  ? 'success' as const
  : status === 'PARTIAL'
    ? 'warning' as const
    : 'neutral' as const;

const runOccurredAt = (run: PushEvaluationHistoryItem): string => (
  run.completedAt ?? run.updatedAt ?? run.createdAt
);

const metricLabel = (metric: PushDynamicsMetric): string => ({
  score: 'оценки',
  delta: 'изменения к сопоставимому аудиту',
  coverage: 'покрытия',
}[metric]);

const segmentCountLabel = (count: number): string => {
  const modulo100 = count % 100;
  const modulo10 = count % 10;
  if (modulo100 >= 11 && modulo100 <= 14) return 'сегментов';
  if (modulo10 === 1) return 'сегмент';
  if (modulo10 >= 2 && modulo10 <= 4) return 'сегмента';
  return 'сегментов';
};

const legendItems = (metric: PushDynamicsMetric) => metric === 'delta'
  ? [
    { tone: 'excellent', label: 'Рост', detail: 'Δ ≥ +0,5' },
    { tone: 'stable', label: 'Стабильно', detail: 'от −0,05 до +0,5' },
    { tone: 'watch', label: 'Снижение', detail: 'от −1 до −0,05' },
    { tone: 'risk', label: 'Регрессия', detail: 'Δ ≤ −1' },
    { tone: 'missing', label: 'Нет baseline', detail: 'сегменты несопоставимы' },
  ]
  : [
    { tone: 'excellent', label: 'Сильный результат', detail: '99–100' },
    { tone: 'good', label: 'В норме', detail: '97–99' },
    { tone: 'watch', label: 'Наблюдать', detail: '90–97' },
    { tone: 'risk', label: 'Риск', detail: 'ниже 90' },
    { tone: 'missing', label: 'Нет данных', detail: 'значение не интерполируется' },
  ];

const metricText = (
  lane: PushDynamicsLane,
  index: number,
  metric: PushDynamicsMetric,
): string => {
  const value = pushDynamicsMetricValue(lane, index, metric);
  if (metric === 'delta') return formatDelta(value);
  if (metric === 'coverage') return formatPercent(value);
  return formatScore(value);
};

const heatTone = (
  lane: PushDynamicsLane,
  index: number,
  metric: PushDynamicsMetric,
): string => {
  const value = pushDynamicsMetricValue(lane, index, metric);
  if (!finite(value)) return 'missing';
  if (metric === 'delta') {
    if (value <= -1) return 'risk';
    if (value < -0.05) return 'watch';
    if (value >= 0.5) return 'excellent';
    return 'stable';
  }
  if (value >= 99) return 'excellent';
  if (value >= 97) return 'good';
  if (value >= 90) return 'watch';
  return 'risk';
};

type ChartDomain = { minimum: number; maximum: number };

const sharedChartDomain = (
  lanes: PushDynamicsLane[],
  metric: PushDynamicsMetric,
): ChartDomain => {
  const values = lanes.flatMap(lane => lane.points.flatMap((_, index) => {
    const value = pushDynamicsMetricValue(lane, index, metric);
    return finite(value) ? [value] : [];
  }));
  if (values.length === 0) return { minimum: 0, maximum: 1 };
  if (metric === 'delta') {
    const limit = Math.max(1, ...values.map(value => Math.abs(value)));
    return { minimum: -limit, maximum: limit };
  }
  const observedMinimum = Math.min(...values);
  const observedMaximum = Math.max(...values);
  const padding = Math.max(1.5, (observedMaximum - observedMinimum) * 0.24);
  const maximum = Math.min(100, observedMaximum + padding);
  let minimum = Math.max(0, observedMinimum - padding);
  if (maximum - minimum < 3) minimum = Math.max(0, maximum - 3);
  return { minimum, maximum };
};

const chartCoordinates = (
  lane: PushDynamicsLane,
  metric: PushDynamicsMetric,
  domain: ChartDomain,
): Array<{ point: PushDynamicsPoint; x: number; y: number; index: number }> => {
  const offset = MAX_RUNS - lane.points.length;
  const values = lane.points.map((_, index) => pushDynamicsMetricValue(lane, index, metric));
  const range = domain.maximum - domain.minimum || 1;
  return lane.points.flatMap((point, index) => {
    const value = values[index];
    if (!finite(value)) return [];
    const clamped = Math.max(domain.minimum, Math.min(domain.maximum, value));
    return [{
      point,
      index,
      x: ((offset + index) / (MAX_RUNS - 1)) * 480,
      y: 54 - ((clamped - domain.minimum) / range) * 44,
    }];
  });
};

const MiniLine = ({
  lane,
  metric,
  domain,
  inspectedRunId,
  selectedRunId,
  onInspect,
  onSelect,
}: {
  lane: PushDynamicsLane;
  metric: PushDynamicsMetric;
  domain: ChartDomain;
  inspectedRunId: string | null;
  selectedRunId: string | null;
  onInspect: (runId: string | null) => void;
  onSelect: (runId: string) => void;
}) => {
  const coordinates = chartCoordinates(lane, metric, domain);
  const segments = coordinates.reduce<typeof coordinates[]>((result, coordinate) => {
    const current = result.at(-1);
    const previous = current?.at(-1);
    if (!current
      || previous?.point.segment !== coordinate.point.segment
      || previous.index + 1 !== coordinate.index) result.push([coordinate]);
    else current.push(coordinate);
    return result;
  }, []);
  const offset = MAX_RUNS - lane.points.length;
  const slots = [
    ...Array.from({ length: offset }, () => null),
    ...lane.points,
  ];
  const inspectedSlot = slots.findIndex(point => point?.runId === inspectedRunId);

  return (
    <div className={styles.lineChart} onMouseLeave={() => onInspect(null)}>
      <svg viewBox="0 0 480 64" preserveAspectRatio="none" aria-hidden="true">
        <line className={styles.chartGuide} x1="0" y1="54" x2="480" y2="54" />
        {metric === 'delta' && (
          <line className={styles.zeroGuide} x1="0" y1="32" x2="480" y2="32" />
        )}
        {lane.points.map((point, index) => {
          if (index === 0 || point.segment === lane.points[index - 1]?.segment) return null;
          const x = ((offset + index - 0.5) / (MAX_RUNS - 1)) * 480;
          return <line key={`${point.runId}-boundary`} className={styles.segmentGuide} x1={x} y1="5" x2={x} y2="59" />;
        })}
        {segments.map((segment, index) => (
          <polyline
            key={`${lane.id}-${index}`}
            className={styles.chartLine}
            points={segment.map(point => `${point.x},${point.y}`).join(' ')}
          />
        ))}
        {coordinates.map(coordinate => (
          <circle
            key={coordinate.point.runId}
            className={styles.chartPoint}
            data-active={coordinate.point.runId === inspectedRunId || undefined}
            cx={coordinate.x}
            cy={coordinate.y}
            r={coordinate.point.runId === inspectedRunId ? 4 : 2.5}
          />
        ))}
        {inspectedSlot >= 0 && (
          <line
            className={styles.inspectGuide}
            x1={(inspectedSlot / (MAX_RUNS - 1)) * 480}
            y1="4"
            x2={(inspectedSlot / (MAX_RUNS - 1)) * 480}
            y2="60"
          />
        )}
      </svg>
      <div className={styles.chartHitTargets}>
        {slots.map((point, index) => point ? (
          <PushSemanticButton
            key={point.runId}
            type="button"
            data-button-height="auto"
            aria-label={`${lane.label}, ${formatDateTime(point.occurredAt)}: ${metricText(lane, index - offset, metric)}`}
            aria-pressed={point.runId === selectedRunId}
            onMouseEnter={() => onInspect(point.runId)}
            onFocus={() => onInspect(point.runId)}
            onBlur={() => onInspect(null)}
            onClick={() => onSelect(point.runId)}
          />
        ) : <span key={`empty-${index}`} aria-hidden="true" />)}
      </div>
    </div>
  );
};

const HeatStrip = ({
  lane,
  metric,
  inspectedRunId,
  selectedRunId,
  onInspect,
  onSelect,
}: {
  lane: PushDynamicsLane;
  metric: PushDynamicsMetric;
  inspectedRunId: string | null;
  selectedRunId: string | null;
  onInspect: (runId: string | null) => void;
  onSelect: (runId: string) => void;
}) => {
  const offset = MAX_RUNS - lane.points.length;
  const slots = [
    ...Array.from({ length: offset }, () => null),
    ...lane.points,
  ];
  return (
    <div className={styles.heatStrip} onMouseLeave={() => onInspect(null)}>
      {slots.map((point, slotIndex) => {
        if (!point) return <span key={`empty-${slotIndex}`} data-tone="empty" aria-hidden="true" />;
        const index = slotIndex - offset;
        const boundary = index > 0 && point.segment !== lane.points[index - 1]?.segment;
        return (
          <PushSemanticButton
            key={point.runId}
            type="button"
            data-button-height="auto"
            data-tone={heatTone(lane, index, metric)}
            data-active={point.runId === inspectedRunId || undefined}
            data-segment-start={boundary || undefined}
            aria-label={`${lane.label}, ${formatDateTime(point.occurredAt)}: ${metricText(lane, index, metric)}`}
            aria-pressed={point.runId === selectedRunId}
            onMouseEnter={() => onInspect(point.runId)}
            onFocus={() => onInspect(point.runId)}
            onBlur={() => onInspect(null)}
            onClick={() => onSelect(point.runId)}
          />
        );
      })}
    </div>
  );
};

const laneTrendTone = (
  point: PushDynamicsPoint | undefined,
  delta: number | null,
): 'good' | 'watch' | 'risk' | 'neutral' => {
  if (finite(delta) && delta < -0.1) return 'risk';
  if (finite(point?.coverage) && point.coverage < 90) return 'watch';
  if (finite(delta) && delta > 0.05) return 'good';
  return 'neutral';
};

const checkHeatTone = (check: PushDynamicsCheck | undefined): string => {
  if (!check || !finite(check.score)) return 'missing';
  if (check.status === 'NOT_CALCULATED') return 'missing';
  if (check.status === 'PARTIAL') return 'watch';
  if (check.score >= 99) return 'excellent';
  if (check.score >= 97) return 'good';
  if (check.score >= 90) return 'watch';
  return 'risk';
};

const formatCoverageCounts = (check: PushDynamicsCheck): string => [
  check.expectedRows,
  check.observedRows,
  check.scoredRows,
  check.notApplicableRows,
  check.failedRows,
  check.missingRows,
].join(' / ');

const CheckDensity = ({
  lane,
  checks,
}: {
  lane: PushDynamicsLane;
  checks: PushDynamicsCheck[];
}) => (
  <div className={styles.densityPreview} aria-label={`Плотность результатов: ${lane.label}`}>
    <div className={styles.densityHeading}>
      <strong>Плотность — выбранные проверки</strong>
      <span>{lane.points.length} аудитов</span>
    </div>
    <div className={styles.densityGrid}>
      {checks.slice(0, 7).map(check => (
        <React.Fragment key={check.code}>
          <span className={styles.densityLabel} title={check.name}>{check.code}</span>
          <span className={styles.densityCells}>
            {Array.from({ length: MAX_RUNS }, (_, slotIndex) => {
              const index = slotIndex - (MAX_RUNS - lane.points.length);
              const source = index >= 0
                ? lane.points[index]?.checks.find(item => item.code === check.code)
                : undefined;
              return (
                <i
                  key={`${check.code}-${slotIndex}`}
                  data-tone={index < 0 ? 'empty' : checkHeatTone(source)}
                  title={source
                    ? `${formatScore(source.score)} · ${evaluatorStatusLabel(source.status)}`
                    : 'Нет данных'}
                />
              );
            })}
          </span>
        </React.Fragment>
      ))}
    </div>
    <p>Чем темнее красный, тем ниже score; янтарный отмечает partial.</p>
  </div>
);

const Lane = ({
  lane,
  metric,
  domain,
  inspectedRunId,
  selectedRunId,
  expanded,
  checkScope,
  versionsByCode,
  projectId,
  onToggle,
  onCheckScopeChange,
  onInspect,
  onSelect,
}: {
  lane: PushDynamicsLane;
  metric: PushDynamicsMetric;
  domain: ChartDomain;
  inspectedRunId: string | null;
  selectedRunId: string | null;
  expanded: boolean;
  checkScope: 'top' | 'all';
  versionsByCode: ReadonlyMap<string, number>;
  projectId: string;
  onToggle: () => void;
  onCheckScopeChange: (scope: 'top' | 'all') => void;
  onInspect: (runId: string | null) => void;
  onSelect: (runId: string) => void;
}) => {
  const matchedIndex = lane.points.findIndex(point => point.runId === inspectedRunId);
  const inspectedIndex = matchedIndex >= 0
    ? matchedIndex
    : Math.max(0, lane.points.length - 1);
  const point = lane.points[inspectedIndex];
  const delta = pushDynamicsDelta(lane.points, inspectedIndex);
  const tone = laneTrendTone(point, delta);
  const panelId = `push-dynamics-lane-${lane.id}`;
  const visibleChecks = checkScope === 'all'
    ? point?.checks.slice(0, 12) ?? []
    : point?.checks.slice(0, 5) ?? [];
  return (
    <section
      className={styles.lane}
      data-expanded={expanded || undefined}
      data-trend-tone={tone}
    >
      <PushSemanticButton
        type="button"
        data-button-height="auto"
        className={styles.laneHeading}
        aria-expanded={expanded}
        aria-controls={panelId}
        onClick={onToggle}
      >
        <span className={styles.laneTitleRow}>
          {expanded ? <ChevronDown aria-hidden="true" /> : <ChevronRight aria-hidden="true" />}
          <span>{lane.label}</span>
        </span>
        <span className={styles.laneMetrics}>
          <strong>{formatScore(point?.score)}</strong>
          <span data-tone={finite(delta) && delta < -0.05 ? 'down' : finite(delta) && delta > 0.05 ? 'up' : 'neutral'}>
            {formatDelta(delta)}
          </span>
          <span>{point ? `${point.scoredRows} / ${point.expectedRows}` : '—'} строк</span>
          <span>{formatPercent(point?.coverage)} coverage</span>
        </span>
      </PushSemanticButton>
      <MiniLine
        lane={lane}
        metric={metric}
        domain={domain}
        inspectedRunId={inspectedRunId}
        selectedRunId={selectedRunId}
        onInspect={onInspect}
        onSelect={onSelect}
      />
      <HeatStrip
        lane={lane}
        metric={metric}
        inspectedRunId={inspectedRunId}
        selectedRunId={selectedRunId}
        onInspect={onInspect}
        onSelect={onSelect}
      />
      <div className={styles.statusCounts} aria-label={`Статусы проверок: ${lane.label}`}>
        <span data-tone="success">C <strong>{point?.statusCounts.COMPLETED ?? 0}</strong></span>
        <span data-tone="warning">P <strong>{point?.statusCounts.PARTIAL ?? 0}</strong></span>
        <span data-tone="neutral">N <strong>{point?.statusCounts.NOT_CALCULATED ?? 0}</strong></span>
      </div>
      {expanded && (
        <div id={panelId} className={styles.checksPanel}>
          <div className={styles.checksToolbar}>
            <div role="group" aria-label="Состав проверок">
              <PushSemanticButton
                type="button"
                aria-pressed={checkScope === 'top'}
                onClick={() => onCheckScopeChange('top')}
              >
                Top checks
              </PushSemanticButton>
              <PushSemanticButton
                type="button"
                aria-pressed={checkScope === 'all'}
                onClick={() => onCheckScopeChange('all')}
              >
                Все проверки
              </PushSemanticButton>
            </div>
            <span>Покрытие: expected / observed / scored / N/A / failed / missing</span>
          </div>
          {visibleChecks.length ? (
            <div className={styles.expandedContent}>
              <div className={styles.checksGrid} role="table" aria-label={`Проверки группы ${lane.label}`}>
                <div className={styles.checkHeader} role="row">
                  <span>Проверка</span>
                  <span>Оценка</span>
                  <span>Δ</span>
                  <span>Покрытие и исходы</span>
                  <span>Строк</span>
                  <span>Статус</span>
                  <span>Версия</span>
                </div>
                {visibleChecks.map(check => {
                  const checkDelta = pushDynamicsCheckDelta(lane, inspectedIndex, check.code);
                  const affectedRows = check.failedRows + check.missingRows;
                  return (
                    <a
                      key={check.code}
                      className={styles.checkRow}
                      href={`/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(check.code)}?projectId=${encodeURIComponent(projectId)}`}
                      title={check.description ?? undefined}
                    >
                      <span className={styles.checkName}>
                        <strong>{check.name}</strong>
                        <small>{check.code}</small>
                      </span>
                      <span data-label="Оценка">{formatScore(check.score)}</span>
                      <span data-label="Δ" data-tone={finite(checkDelta) && checkDelta < -0.05 ? 'down' : finite(checkDelta) && checkDelta > 0.05 ? 'up' : undefined}>
                        {formatDelta(checkDelta)}
                      </span>
                      <span className={styles.coverageCell} data-label="Покрытие и исходы">
                        <strong>{formatCoverageCounts(check)}</strong>
                        <i><span style={{ width: `${Math.max(0, Math.min(100, check.coverage ?? 0))}%` }} /></i>
                      </span>
                      <span data-label="Затронуто строк">{affectedRows}</span>
                      <span data-label="Статус">
                        <TableStatusBadge
                          tone={evaluatorStatusTone(check.status)}
                          data-status={check.status}
                          title={evaluatorStatusLabel(check.status)}
                        >
                          {evaluatorStatusLabel(check.status)}
                        </TableStatusBadge>
                      </span>
                      <span data-label="Версия">v{versionsByCode.get(check.code) ?? '—'}</span>
                    </a>
                  );
                })}
              </div>
              <CheckDensity lane={lane} checks={visibleChecks} />
            </div>
          ) : (
            <p className={styles.emptyChecks}>Для этой группы детализация проверок недоступна.</p>
          )}
          {checkScope === 'all' && (point?.checks.length ?? 0) > visibleChecks.length && (
            <p className={styles.checkLimitNote}>
              Показаны первые {visibleChecks.length} из {point?.checks.length} проверок с наибольшим риском.
            </p>
          )}
        </div>
      )}
    </section>
  );
};

const latestPoint = (lane: PushDynamicsLane, runId: string | null) => (
  lane.points.find(point => point.runId === runId)
);

export const PushQualityDynamicsWorkspace: React.FC = () => {
  const { pathname, search, replace } = useRouter();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const requestedWindowDays = useMemo(() => windowDaysFromSearch(search), [search]);
  const requestedGroupMode = useMemo(() => groupModeFromSearch(search), [search]);
  const requestedMetric = useMemo(() => metricFromSearch(search), [search]);
  const requestedRunScope = useMemo(() => runScopeFromSearch(search), [search]);
  const [projectId, setProjectId] = useState(requestedProjectId || storedProjectId || '');
  const [windowDays, setWindowDays] = useState<WindowDays>(requestedWindowDays);
  const [groupMode, setGroupMode] = useState<PushDynamicsMode>(requestedGroupMode);
  const [metric, setMetric] = useState<PushDynamicsMetric>(requestedMetric);
  const [runScope, setRunScope] = useState<RunScope>(requestedRunScope);
  const [windowTo, setWindowTo] = useState(() => new Date().toISOString());
  const [selectedRunId, setSelectedRunId] = useState<string | null>(null);
  const [hoveredRunId, setHoveredRunId] = useState<string | null>(null);
  const [expandedLaneId, setExpandedLaneId] = useState<string | null>('LANGUAGE_STYLE');
  const [checkScope, setCheckScope] = useState<'top' | 'all'>('top');

  const dateWindow = useMemo(() => {
    const to = new Date(windowTo);
    const from = new Date(to);
    from.setUTCDate(from.getUTCDate() - windowDays);
    return { from: from.toISOString(), to: to.toISOString() };
  }, [windowDays, windowTo]);

  const replaceFilters = useCallback((
    nextProjectId: string,
    nextWindowDays: WindowDays,
    nextGroupMode: PushDynamicsMode,
    nextMetric: PushDynamicsMetric,
    nextRunScope: RunScope,
  ) => {
    const params = new URLSearchParams(search);
    if (nextProjectId) params.set('projectId', nextProjectId);
    else params.delete('projectId');
    params.set('windowDays', String(nextWindowDays));
    if (nextGroupMode === 'formula-groups') params.set('groupMode', 'formula');
    else params.delete('groupMode');
    if (nextMetric === 'delta') params.delete('metric');
    else params.set('metric', nextMetric);
    if (nextRunScope === 'all') params.set('runScope', 'all');
    else params.delete('runScope');
    const query = params.toString();
    replace(`${pathname}${query ? `?${query}` : ''}${globalThis.location.hash}`);
  }, [pathname, replace, search]);

  const projects = useQuery({
    queryKey: pushQualityKeys.projects(),
    queryFn: listPushEvaluationProjects,
    ...pushIdentityQuery,
  });

  useEffect(() => {
    if (!projects.data?.length) return;
    const next = resolvePushQualityProjectId(
      requestedProjectId,
      projectId,
      storedProjectId,
      projects.data,
    );
    if (next !== projectId) setProjectId(next);
    if (next !== storedProjectId) setStoredProjectId(next);
    if (next !== requestedProjectId) {
      replaceFilters(next, windowDays, groupMode, metric, runScope);
    }
  }, [
    groupMode,
    metric,
    projectId,
    projects.data,
    replaceFilters,
    requestedProjectId,
    runScope,
    setStoredProjectId,
    storedProjectId,
    windowDays,
  ]);

  useEffect(() => setWindowDays(requestedWindowDays), [requestedWindowDays]);
  useEffect(() => setGroupMode(requestedGroupMode), [requestedGroupMode]);
  useEffect(() => setMetric(requestedMetric), [requestedMetric]);
  useEffect(() => setRunScope(requestedRunScope), [requestedRunScope]);

  const history = useQuery({
    queryKey: pushQualityKeys.history(projectId, 0, HISTORY_SIZE),
    queryFn: () => listPushEvaluationHistory(projectId, 0, HISTORY_SIZE),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const trend = useQuery({
    queryKey: pushQualityKeys.trends(
      projectId,
      TREND_METRIC,
      dateWindow.from,
      dateWindow.to,
    ),
    queryFn: () => getPushMetricTrends(
      projectId,
      TREND_METRIC,
      dateWindow.from,
      dateWindow.to,
    ),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });

  const runs = useMemo(() => (history.data?.items ?? [])
    .filter(run => run.status === 'COMPLETED')
    .filter(run => runScope === 'all' || run.runType !== 'ROW_CORRECTION')
    .filter((run) => {
      const occurredAt = Date.parse(run.completedAt ?? run.updatedAt ?? run.createdAt);
      return occurredAt >= Date.parse(dateWindow.from) && occurredAt <= Date.parse(dateWindow.to);
    })
    .sort((left, right) => Date.parse(left.completedAt ?? left.updatedAt ?? left.createdAt)
      - Date.parse(right.completedAt ?? right.updatedAt ?? right.createdAt))
    .slice(-MAX_RUNS), [dateWindow.from, dateWindow.to, history.data?.items, runScope]);

  // A bounded fan-out keeps each run on the canonical cache key while avoiding
  // a bespoke aggregate endpoint and unbounded network work.
  const summaryQueries = useQueries({
    queries: runs.map(run => ({
      queryKey: pushQualityKeys.evaluatorResultsSummary(run.runId),
      queryFn: () => getPushEvaluatorResultsSummary(run.runId),
      ...pushIdentityQuery,
    })),
  });
  const formulaQueries = useQueries({
    queries: runs.map(run => ({
      queryKey: pushQualityKeys.scoreExplanation(run.runId),
      queryFn: () => getPushScoreExplanation(run.runId),
      enabled: groupMode === 'formula-groups',
      ...pushIdentityQuery,
    })),
  });

  const summariesByRun = useMemo(() => new Map<string, PushEvaluatorResultSummary>(
    summaryQueries.flatMap((query, index) => query.data
      ? [[runs[index]!.runId, query.data] as const]
      : []),
  ), [runs, summaryQueries]);
  const explanationsByRun = useMemo(() => new Map<string, PushScoreExplanationV1>(
    formulaQueries.flatMap((query, index) => {
      const value = query.data;
      return value && 'numericScore' in value
        ? [[runs[index]!.runId, value as PushScoreExplanationV1] as const]
        : [];
    }),
  ), [formulaQueries, runs]);
  const segmentByRun = useMemo(() => new Map(
    (trend.data?.points ?? []).map(point => [point.runId, point.segment]),
  ), [trend.data?.points]);
  const lanes = useMemo(() => groupMode === 'formula-groups'
    ? buildFormulaGroupLanes(runs, explanationsByRun, summariesByRun, segmentByRun)
    : buildUiGroupLanes(runs, summariesByRun, segmentByRun), [
    explanationsByRun,
    groupMode,
    runs,
    segmentByRun,
    summariesByRun,
  ]);
  const domain = useMemo(() => sharedChartDomain(lanes, metric), [lanes, metric]);

  const latestRunId = runs.at(-1)?.runId ?? null;
  useEffect(() => {
    if (!latestRunId) {
      setSelectedRunId(null);
      return;
    }
    if (!runs.some(run => run.runId === selectedRunId)) setSelectedRunId(latestRunId);
  }, [latestRunId, runs, selectedRunId]);
  useEffect(() => {
    if (expandedLaneId && !lanes.some(lane => lane.id === expandedLaneId)) {
      setExpandedLaneId(null);
    }
  }, [expandedLaneId, lanes]);

  const inspectedRunId = hoveredRunId ?? selectedRunId ?? latestRunId;
  const previewing = hoveredRunId !== null && hoveredRunId !== selectedRunId;
  const inspectedRun = runs.find(run => run.runId === inspectedRunId) ?? runs.at(-1);
  const selectedRun = runs.find(run => run.runId === selectedRunId) ?? runs.at(-1);
  const selectedRunQuery = useQuery({
    queryKey: pushQualityKeys.run(selectedRun?.runId ?? ''),
    queryFn: () => getPushEvaluationStatus(selectedRun!.runId),
    enabled: Boolean(selectedRun),
    ...pushIdentityQuery,
  });
  const selectedExplanationQuery = useQuery({
    queryKey: pushQualityKeys.scoreExplanation(selectedRun?.runId ?? ''),
    queryFn: () => getPushScoreExplanation(selectedRun!.runId),
    enabled: Boolean(selectedRun),
    ...pushIdentityQuery,
  });
  const selectedExplanation = selectedExplanationQuery.data
    && 'numericScore' in selectedExplanationQuery.data
    ? selectedExplanationQuery.data as PushScoreExplanationV1
    : null;
  const versionsByCode = useMemo(() => new Map(
    (selectedRunQuery.data?.evaluatorPlan?.bindings ?? []).map(binding => [
      binding.evaluatorCode,
      binding.evaluatorVersion,
    ] as const),
  ), [selectedRunQuery.data?.evaluatorPlan?.bindings]);
  const inspectedIndex = inspectedRun
    ? runs.findIndex(run => run.runId === inspectedRun.runId)
    : -1;
  const inspectedSegment = inspectedRun
    ? segmentByRun.get(inspectedRun.runId) ?? 'unknown'
    : 'unknown';
  const overallDelta = pushDynamicsRunDelta(runs, inspectedIndex, segmentByRun);
  const previousRun = inspectedIndex > 0
    && inspectedSegment !== 'unknown'
    && segmentByRun.get(runs[inspectedIndex - 1]!.runId) === inspectedSegment
    ? runs[inspectedIndex - 1]
    : undefined;
  const inspectedSummary = inspectedRun
    ? summariesByRun.get(inspectedRun.runId)
    : undefined;
  const selectedSummary = selectedRun
    ? summariesByRun.get(selectedRun.runId)
    : undefined;
  const selectedCoverage = summaryCoverage(selectedSummary);
  const inspectedEvaluatorStatuses = summaryStatusCounts(inspectedSummary);
  const selectedEvaluatorStatuses = summaryStatusCounts(selectedSummary);
  const verdictCounts = selectedExplanation?.verdicts.reduce((counts, item) => {
    counts[item.verdict] += item.rowCount;
    return counts;
  }, { PASS: 0, WARN: 0, REVIEW: 0, BLOCK: 0 }) ?? {
    PASS: 0,
    WARN: 0,
    REVIEW: 0,
    BLOCK: 0,
  };
  const selectedLanePoints = lanes.flatMap((lane) => {
    const point = latestPoint(lane, selectedRun?.runId ?? null);
    return point ? [{ lane, point }] : [];
  });
  const changes = selectedLanePoints.map(({ lane }) => {
    const index = lane.points.findIndex(point => point.runId === selectedRun?.runId);
    return { lane, delta: pushDynamicsDelta(lane.points, index) };
  }).filter((item): item is { lane: PushDynamicsLane; delta: number } => finite(item.delta))
    .sort((left, right) => left.delta - right.delta);
  const groupRanking = lanes.map((lane) => {
    const index = lane.points.findIndex(point => point.runId === inspectedRun?.runId);
    return {
      lane,
      point: index >= 0 ? lane.points[index] : undefined,
      delta: index >= 0 ? pushDynamicsDelta(lane.points, index) : null,
    };
  }).sort((left, right) => {
    if (finite(left.delta) && finite(right.delta)) return left.delta - right.delta;
    if (finite(left.delta)) return -1;
    if (finite(right.delta)) return 1;
    return left.lane.label.localeCompare(right.lane.label, 'ru');
  });
  const selectedRunIndex = selectedRun
    ? runs.findIndex(run => run.runId === selectedRun.runId)
    : -1;
  const selectedSegment = selectedRun
    ? segmentByRun.get(selectedRun.runId) ?? 'unknown'
    : 'unknown';
  const selectedBaselineRun = selectedRunIndex > 0
    && selectedSegment !== 'unknown'
    && segmentByRun.get(runs[selectedRunIndex - 1]!.runId) === selectedSegment
    ? runs[selectedRunIndex - 1]
    : undefined;
  const inspectedGroupPoints = lanes.flatMap((lane) => {
    const point = lane.points.find(candidate => candidate.runId === inspectedRun?.runId);
    return point ? [{ lane, point }] : [];
  });
  const lowCoverageGroups = inspectedGroupPoints.filter(({ point }) => (
    finite(point.coverage) && point.coverage < 95
  ));
  const reviewSignals = [
    lowCoverageGroups.length > 0
      ? `низкое coverage: ${lowCoverageGroups.map(item => item.lane.label).join(', ')}`
      : null,
    inspectedEvaluatorStatuses.PARTIAL > 0
      ? `${inspectedEvaluatorStatuses.PARTIAL} проверок выполнены частично`
      : null,
    inspectedSegment === 'unknown'
      ? 'сервер не вернул segment — дельта и baseline недоступны'
      : !previousRun
        ? 'для этого аудита нет сопоставимого baseline'
        : null,
  ].filter((value): value is string => Boolean(value));
  const knownSegments = runs.flatMap((run) => {
    const segment = segmentByRun.get(run.runId);
    return segment && segment !== 'unknown' ? [segment] : [];
  });
  const segmentCount = new Set(knownSegments).size;
  const missingSegmentCount = runs.length - knownSegments.length;
  const segmentSummary = segmentCount > 0
    ? `${segmentCount} ${segmentCountLabel(segmentCount)}`
    : 'границы сегментов недоступны';
  const segmentDisclosure = missingSegmentCount > 0
    ? `${segmentSummary} · ${missingSegmentCount} без segment`
    : segmentSummary;
  const selectedRunHasKnownSegment = selectedSegment !== 'unknown';
  const selectedBaselineDisclosure = selectedRunHasKnownSegment
    ? selectedBaselineRun
      ? formatDate(runOccurredAt(selectedBaselineRun))
      : 'нет в сегменте'
    : 'segment недоступен';
  const summariesLoading = summaryQueries.some(query => query.isPending);
  const summariesFailed = summaryQueries.filter(query => query.isError).length;
  const formulasLoading = groupMode === 'formula-groups'
    && formulaQueries.some(query => query.isPending);
  const formulasFailed = groupMode === 'formula-groups'
    ? formulaQueries.filter(query => query.isError).length
    : 0;
  const refreshing = history.isFetching
    || trend.isFetching
    || summaryQueries.some(query => query.isFetching)
    || formulaQueries.some(query => query.isFetching)
    || selectedRunQuery.isFetching
    || selectedExplanationQuery.isFetching;

  const changeProject = (next: string) => {
    setProjectId(next);
    if (next) setStoredProjectId(next);
    setWindowTo(new Date().toISOString());
    setSelectedRunId(null);
    setExpandedLaneId('LANGUAGE_STYLE');
    replaceFilters(next, windowDays, groupMode, metric, runScope);
  };
  const changeWindow = (next: WindowDays) => {
    setWindowDays(next);
    setWindowTo(new Date().toISOString());
    replaceFilters(projectId, next, groupMode, metric, runScope);
  };
  const changeGroupMode = (next: string) => {
    const value = next as PushDynamicsMode;
    setGroupMode(value);
    replaceFilters(projectId, windowDays, value, metric, runScope);
  };
  const changeMetric = (next: string) => {
    const value = next as PushDynamicsMetric;
    setMetric(value);
    replaceFilters(projectId, windowDays, groupMode, value, runScope);
  };
  const changeRunScope = (next: RunScope) => {
    setRunScope(next);
    setSelectedRunId(null);
    replaceFilters(projectId, windowDays, groupMode, metric, next);
  };
  const refresh = () => {
    setWindowTo(new Date().toISOString());
    void history.refetch();
    void Promise.all(summaryQueries.map(query => query.refetch()));
    if (groupMode === 'formula-groups') {
      void Promise.all(formulaQueries.map(query => query.refetch()));
    }
    if (selectedRunId) {
      void selectedRunQuery.refetch();
      void selectedExplanationQuery.refetch();
    }
  };
  const detailHref = selectedRun
    ? `/ai-agent-testing/push-quality/${encodeURIComponent(selectedRun.runId)}`
      + `?projectId=${encodeURIComponent(projectId)}`
    : null;
  const selectedOutcomeCounts = selectedSummary?.items.reduce((counts, item) => ({
    expected: counts.expected + item.expectedRows,
    observed: counts.observed + item.observedRows,
    scored: counts.scored + item.scoredRows,
    notApplicable: counts.notApplicable + item.notApplicableRows,
    failed: counts.failed + item.failedRows,
    missing: counts.missing + item.missingRows,
  }), {
    expected: 0,
    observed: 0,
    scored: 0,
    notApplicable: 0,
    failed: 0,
    missing: 0,
  }) ?? {
    expected: 0,
    observed: 0,
    scored: 0,
    notApplicable: 0,
    failed: 0,
    missing: 0,
  };
  const evaluatorVersionCount = new Set(versionsByCode.values()).size;

  return (
    <PushQualitySectionShell
      activeSection="dynamics"
      title="Динамика групп качества"
      projectId={projectId}
      onProjectChange={changeProject}
    >
      <div className={styles.page} data-push-quality-dynamics>
        <div className={styles.inner}>
          {projectId && (
            <section className={styles.toolbar} aria-label="Параметры динамики качества">
              <div className={styles.toolbarFilters}>
                <FilterField label="Период">
                  <FilterSelect
                    aria-label="Период"
                    value={windowDays}
                    onChange={event => changeWindow(Number(event.target.value) as WindowDays)}
                  >
                    {WINDOWS.map(days => (
                      <option key={days} value={days}>Последние {days} дней</option>
                    ))}
                  </FilterSelect>
                </FilterField>
                <FilterField label="Запуски">
                  <FilterSelect
                    aria-label="Тип запусков"
                    value={runScope}
                    onChange={event => changeRunScope(event.target.value as RunScope)}
                  >
                    <option value="batch">Только пакетные</option>
                    <option value="all">Включая коррекции</option>
                  </FilterSelect>
                </FilterField>
              </div>
              <div className={styles.toolbarSwitches}>
                <ToggleGroup
                  options={GROUP_MODE_OPTIONS}
                  activeOption={groupMode}
                  onChange={changeGroupMode}
                  size="sm"
                  persistState={false}
                  ariaLabel="Классификация групп"
                />
                <ToggleGroup
                  options={METRIC_OPTIONS}
                  activeOption={metric}
                  onChange={changeMetric}
                  size="sm"
                  persistState={false}
                  ariaLabel="Показатель тепловой карты"
                />
                <PushButton
                  appearance="secondary"
                  className={styles.refreshButton}
                  icon={<RefreshCw />}
                  aria-label={refreshing ? 'Обновление данных' : 'Обновить данные'}
                  title={refreshing ? 'Обновление данных' : 'Обновить данные'}
                  aria-busy={refreshing}
                  disabled={refreshing}
                  onClick={refresh}
                />
              </div>
            </section>
          )}
          {projectId && (
            <div className={styles.comparisonNote}>
              <Info aria-hidden="true" />
              <span>
                Дельты читаются только внутри сегментов сопоставимости; первая точка каждого сегмента остаётся без baseline.
              </span>
            </div>
          )}

          {!projectId && projects.isFetching && (
            <div className={styles.pageState} aria-busy="true">
              <PushSpinner label="Загружаем проекты…" />
            </div>
          )}
          {!projectId && projects.isError && (
            <PushFeedbackBanner intent="error" className={styles.pageState}>
              <PushFeedbackBody>
                {pushErrorText(projects.error, 'Не удалось загрузить список проектов')}
                <PushButton appearance="transparent" onClick={() => void projects.refetch()}>
                  Повторить
                </PushButton>
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {!projectId && projects.isSuccess && projects.data.length === 0 && (
            <PushFeedbackBanner intent="info" className={styles.pageState}>
              <PushFeedbackBody>Проектов для push-аудита пока нет.</PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {projectId && history.isPending && (
            <div className={styles.pageState} aria-busy="true">
              <PushSpinner label="Собираем историю аудитов…" />
            </div>
          )}
          {projectId && history.isError && (
            <PushFeedbackBanner intent="error" className={styles.pageState}>
              <PushFeedbackBody>
                {pushErrorText(history.error, 'Не удалось загрузить историю аудитов')}
                <PushButton appearance="transparent" onClick={() => void history.refetch()}>
                  Повторить
                </PushButton>
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {projectId && history.isSuccess && runs.length === 0 && (
            <PushFeedbackBanner intent="info" className={styles.pageState}>
              <PushFeedbackBody>
                За выбранный период нет завершённых {runScope === 'batch' ? 'пакетных ' : ''}аудитов.
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {projectId && runs.length > 0 && summariesLoading && summariesByRun.size === 0 && (
            <div className={styles.pageState} aria-busy="true">
              <PushSpinner label="Собираем оценки шести групп…" />
            </div>
          )}
          {projectId && runs.length > 0 && formulasLoading && explanationsByRun.size === 0 && (
            <div className={styles.pageState} aria-busy="true">
              <PushSpinner label="Подключаем группы формулы…" />
            </div>
          )}
          {projectId
            && runs.length > 0
            && groupMode === 'formula-groups'
            && !formulasLoading
            && lanes.length === 0 && (
            <PushFeedbackBanner
              intent={formulasFailed === formulaQueries.length ? 'error' : 'info'}
              className={styles.pageState}
            >
              <PushFeedbackBody>
                {formulasFailed === formulaQueries.length
                  ? 'Не удалось загрузить группы формулы для выбранных аудитов.'
                  : 'В выбранных аудитах нет групп формулы для построения динамики.'}
                {formulasFailed > 0 && (
                  <PushButton
                    appearance="transparent"
                    onClick={() => void Promise.all(formulaQueries.map(query => query.refetch()))}
                  >
                    Повторить
                  </PushButton>
                )}
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}

          {projectId && runs.length > 0 && lanes.length > 0 && (
            <>
              {(summariesFailed > 0 || formulasFailed > 0 || trend.isError) && (
                <PushFeedbackBanner intent="warning" className={styles.partialBanner}>
                  <PushFeedbackBody>
                    Часть истории недоступна: пустые ячейки оставлены без интерполяции.
                    {trend.isError && ' Границы сопоставимости определить не удалось.'}
                  </PushFeedbackBody>
                </PushFeedbackBanner>
              )}
              <section className={styles.runLedger} aria-labelledby="push-dynamics-run-title">
                <div className={styles.runLead}>
                  <span id="push-dynamics-run-title">
                    {previewing ? 'Предпросмотр run' : 'Закреплённый run'} · {inspectedIndex + 1} из {runs.length}
                  </span>
                  <strong>{formatScore(inspectedRun?.totalScore)}</strong>
                  <small>оценка системы</small>
                </div>
                <dl className={styles.ledgerMetrics}>
                  <div>
                    <dt>System verdict</dt>
                    <dd><PushStatusBadge tone={verdictTone(inspectedRun?.verdict)}>{verdictLabel(inspectedRun?.verdict)}</PushStatusBadge></dd>
                  </div>
                  <div>
                    <dt>Δ к baseline</dt>
                    <dd data-tone={finite(overallDelta) && overallDelta < -0.05 ? 'down' : finite(overallDelta) && overallDelta > 0.05 ? 'up' : undefined}>
                      {formatDelta(overallDelta)}
                    </dd>
                  </div>
                  <div><dt>Строк</dt><dd>{inspectedRun?.totalRows.toLocaleString('ru-RU') ?? '—'}</dd></div>
                  <div><dt>Проверок</dt><dd>{inspectedRun?.totalChecks ?? '—'}</dd></div>
                </dl>
                <div className={styles.runStatusDistribution}>
                  <span>Статусы evaluator</span>
                  <div aria-label="Распределение статусов проверок">
                    <strong data-tone="success">{inspectedEvaluatorStatuses.COMPLETED} <small>PASS</small></strong>
                    <strong data-tone="warning">{inspectedEvaluatorStatuses.PARTIAL} <small>PARTIAL</small></strong>
                    <strong data-tone="neutral">{inspectedEvaluatorStatuses.NOT_CALCULATED} <small>N/A</small></strong>
                  </div>
                </div>
                <div className={styles.reviewSignals}>
                  <strong>Признаки review</strong>
                  {reviewSignals.length ? (
                    <ul>{reviewSignals.slice(0, 3).map(signal => <li key={signal}>{signal}</li>)}</ul>
                  ) : <p>Критичных сигналов по этому run нет.</p>}
                </div>
              </section>

              <div className={styles.workspace}>
                <aside className={styles.regressionRail} aria-label="Рейтинг регрессий">
                  <div className={styles.railHeading}>
                    <h2>Рейтинг регрессий</h2>
                    <Info aria-hidden="true" />
                  </div>
                  <ol>
                    {groupRanking.map(({ lane, delta }, index) => (
                      <li key={lane.id}>
                        <PushSemanticButton
                          type="button"
                          data-button-height="auto"
                          onClick={() => setExpandedLaneId(lane.id)}
                          aria-label={`Открыть группу ${lane.label}`}
                        >
                          <span>{index + 1}</span>
                          <strong>{lane.label}</strong>
                          <small data-tone={finite(delta) && delta < -0.05 ? 'down' : finite(delta) && delta > 0.05 ? 'up' : undefined}>
                            {formatDelta(delta)}
                          </small>
                        </PushSemanticButton>
                      </li>
                    ))}
                  </ol>
                  <p>Дельты рассчитаны только внутри сопоставимых сегментов.</p>
                </aside>

                <main className={styles.matrixPanel}>
                  <header className={styles.matrixHeader}>
                    <div>
                      <h2>{groupMode === 'ui-groups' ? 'Шесть групп качества' : 'Группы формулы'}</h2>
                      <p>
                        {runs.length} аудитов · {segmentDisclosure} · тепловая карта {metricLabel(metric)}
                      </p>
                    </div>
                    <span>Наведение синхронизирует · общая шкала · клик закрепляет run</span>
                  </header>
                  <div className={styles.matrixScroller}>
                    <div className={styles.matrixCanvas}>
                      <div className={styles.matrixColumns} aria-hidden="true">
                        <span>Группа · score · coverage</span>
                        <span>Тренд по сопоставимым сегментам</span>
                        <span>Heat run-уровень</span>
                        <span>Статусы</span>
                      </div>
                      <div className={styles.dateAxis} aria-hidden="true">
                        <span>{runs[0] ? formatDate(runOccurredAt(runs[0])) : ''}</span>
                        <span>{inspectedRun ? formatDate(runOccurredAt(inspectedRun)) : ''}</span>
                        <span>{runs.at(-1) ? formatDate(runOccurredAt(runs.at(-1)!)) : ''}</span>
                      </div>
                      <div className={styles.lanes}>
                        {lanes.map(lane => (
                          <Lane
                            key={lane.id}
                            lane={lane}
                            metric={metric}
                            domain={domain}
                            inspectedRunId={inspectedRun?.runId ?? null}
                            selectedRunId={selectedRunId}
                            expanded={expandedLaneId === lane.id}
                            checkScope={checkScope}
                            versionsByCode={versionsByCode}
                            projectId={projectId}
                            onToggle={() => setExpandedLaneId(current => current === lane.id ? null : lane.id)}
                            onCheckScopeChange={setCheckScope}
                            onInspect={setHoveredRunId}
                            onSelect={setSelectedRunId}
                          />
                        ))}
                      </div>
                      <div className={styles.matrixFooter}>
                        <span>Пунктир — граница несопоставимого сегмента</span>
                        <span className={styles.footerLegend}>
                          {legendItems(metric).map(item => <i key={item.tone} data-tone={item.tone}>{item.label}</i>)}
                        </span>
                      </div>
                    </div>
                  </div>
                </main>

                <aside className={styles.contextRail} aria-label="Сводка и закреплённый аудит">
                  <section className={styles.railSection}>
                    <div className={styles.railHeading}>
                      <h2>Сводка run</h2>
                      <Info aria-hidden="true" />
                    </div>
                    <dl className={styles.runSummaryFacts}>
                      <div><dt>Оценка</dt><dd>{formatScore(selectedRun?.totalScore)}</dd></div>
                      <div><dt>Вердикт системы</dt><dd data-tone={verdictTone(selectedRun?.verdict)}>{verdictLabel(selectedRun?.verdict)}</dd></div>
                      <div><dt>Сопоставимые сегменты</dt><dd>{segmentCount > 0 ? segmentCount : '—'}</dd></div>
                      <div><dt>Coverage evaluator</dt><dd>{formatPercent(selectedCoverage)}</dd></div>
                    </dl>
                  </section>
                  <section className={styles.railSection}>
                    <div className={styles.railHeading}>
                      <h2><Pin aria-hidden="true" /> Закреплённый run</h2>
                      <span>{selectedRunIndex >= 0 ? selectedRunIndex + 1 : '—'}</span>
                    </div>
                    <p className={styles.runFile}>{selectedRun?.sourceFilename ?? 'Файл без названия'}</p>
                    <dl className={styles.runFacts}>
                      <div><dt>Дата</dt><dd>{selectedRun ? formatDateTime(runOccurredAt(selectedRun)) : '—'}</dd></div>
                      <div><dt>Строки</dt><dd>{selectedRun?.totalRows.toLocaleString('ru-RU') ?? '—'}</dd></div>
                      <div><dt>Baseline</dt><dd>{selectedBaselineDisclosure}</dd></div>
                      <div><dt>Сегмент</dt><dd>{selectedSegment === 'unknown' ? 'не определён' : selectedSegment}</dd></div>
                    </dl>
                    <div className={styles.outcomeComposition}>
                      <strong>Общий состав статусов evaluator</strong>
                      <p><span data-tone="success" /> COMPLETED <b>{selectedEvaluatorStatuses.COMPLETED}</b></p>
                      <p><span data-tone="warning" /> PARTIAL <b>{selectedEvaluatorStatuses.PARTIAL}</b></p>
                      <p><span data-tone="neutral" /> NOT_CALCULATED <b>{selectedEvaluatorStatuses.NOT_CALCULATED}</b></p>
                    </div>
                    <div className={styles.coverageSummary}>
                      <strong>Покрытие evaluator</strong>
                      <p>{selectedOutcomeCounts.scored} scored / {selectedOutcomeCounts.expected} expected</p>
                      <small>
                        N/A {selectedOutcomeCounts.notApplicable} · failed {selectedOutcomeCounts.failed} · missing {selectedOutcomeCounts.missing}
                      </small>
                    </div>
                    <div className={styles.versionSummary}>
                      <strong>Версии</strong>
                      {selectedRunQuery.isPending ? (
                        <span>Загружаем версии…</span>
                      ) : selectedRunQuery.isError ? (
                        <span>Версии недоступны</span>
                      ) : (
                        <>
                          <span>Профиль v{selectedRunQuery.data?.evaluatorPlan?.profileVersion ?? '—'}</span>
                          <span>{evaluatorVersionCount > 1 ? `${evaluatorVersionCount} версии evaluator` : evaluatorVersionCount === 1 ? 'единая версия evaluator' : 'версии недоступны'}</span>
                        </>
                      )}
                    </div>
                    {detailHref && (
                      <PushButton
                        as="a"
                        href={detailHref}
                        appearance="secondary"
                        icon={<ExternalLink />}
                        className={styles.auditLink}
                      >
                        Открыть аудит
                      </PushButton>
                    )}
                  </section>
                  <section className={styles.railSection}>
                    <h2>Ключевые изменения</h2>
                    {changes.length ? (
                      <ul className={styles.changeList}>
                        {changes.slice(0, 4).map(({ lane, delta }) => (
                          <li key={lane.id} data-tone={delta < -0.05 ? 'down' : 'up'}>
                            {delta < -0.05
                              ? <TrendingDown aria-hidden="true" />
                              : <TrendingUp aria-hidden="true" />}
                            <span>{lane.label}</span>
                            <strong>{formatDelta(delta)}</strong>
                          </li>
                        ))}
                      </ul>
                    ) : (
                      <p className={styles.railEmpty}>
                        Нет сопоставимого предыдущего аудита в этом сегменте.
                      </p>
                    )}
                  </section>
                  <section className={styles.railSection}>
                    <h2>Строки по verdict</h2>
                    {selectedExplanationQuery.isPending ? (
                      <p className={styles.railEmpty}>Загружаем распределение строк…</p>
                    ) : selectedExplanationQuery.isError ? (
                      <p className={styles.railEmpty}>Распределение строк недоступно.</p>
                    ) : (
                      <div className={styles.verdictRows}>
                        <span data-tone="success">PASS <strong>{verdictCounts.PASS}</strong></span>
                        <span data-tone="warning">WARN / REVIEW <strong>{verdictCounts.WARN + verdictCounts.REVIEW}</strong></span>
                        <span data-tone="danger">BLOCK <strong>{verdictCounts.BLOCK}</strong></span>
                      </div>
                    )}
                  </section>
                  <section className={styles.railSection}>
                    <div className={styles.railHeading}>
                      <h2>Структурированные данные</h2>
                      <Info aria-hidden="true" />
                    </div>
                    <div className={styles.evidencePlaceholder}>
                      <CircleAlert aria-hidden="true" />
                      <span>Откройте проверку в развёрнутой группе, чтобы перейти к её evidence.</span>
                    </div>
                  </section>
                </aside>
              </div>
            </>
          )}
        </div>
      </div>
    </PushQualitySectionShell>
  );
};
