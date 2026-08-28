import {

  useQueries,
  useQuery,
} from '@tanstack/react-query';
import {
  Activity,
  AlertTriangle,
  ExternalLink,
  Info,
  RefreshCw,
} from 'lucide-react';
import React, {
  useCallback,
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
} from 'react';
import {
  FilterField,
  FilterSelect,
} from '../../components/table-toolbar';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  getPushEvaluatorResultsSummary,
  getPushMetricTrends,
  getPushScoreExplanation,
  listPushEvaluationHistory,
  listPushEvaluationProjects,
} from './api';
import type { PushScoreExplanationV1 } from './pushQualityAuditApiContract.generated';
import {
  analyzePushStability,
  buildPushStabilityObservations,
  pushStabilityEntities,
  pushStabilityMetricLabel,
  type PushStabilityAnalysis,
  type PushStabilityLimits,
  type PushStabilityMetricKind,
  type PushStabilityObservation,
  type PushStabilitySignal,
} from './pushQualityStabilityModel';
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
  PushPageState,
  PushSpinner,
  PushStatusBadge,
  type PushStatusTone,
} from './PushQualityPlatformUi';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import type {
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummary,
} from './types';
import styles from './PushQualityStability.module.css';

const WINDOWS = [30, 90] as const;
type WindowDays = (typeof WINDOWS)[number];
type RunScope = 'batch' | 'all';

const HISTORY_SIZE = 100;
const MAX_RUNS = 24;
const TREND_METRIC = 'batch_quality_score';
const DEMO_PROFILE_TARGET = 99.2;

const METRIC_OPTIONS: Array<{
  id: PushStabilityMetricKind;
  label: string;
  available: boolean;
}> = [
  { id: 'batch-score', label: 'Итоговый score аудита', available: true },
  { id: 'review-block-share', label: 'Доля REVIEW / BLOCK — ожидает timeline', available: false },
  { id: 'formula-group', label: 'Группа формулы — ожидает timeline', available: false },
  { id: 'ui-group', label: 'UI-макрогруппа — нужен bulk timeline', available: false },
  { id: 'evaluator', label: 'Отдельная проверка — нужен bulk timeline', available: false },
];

const SIGNAL_COPY = {
  OUTSIDE_LIMIT: {
    short: 'За контрольной границей',
    rule: 'Точка находится выше UCL или ниже LCL I-chart.',
  },
  SHIFT: {
    short: 'Устойчивый сдвиг',
    rule: 'Восемь и более точек подряд лежат по одну сторону center line.',
  },
  TREND: {
    short: 'Монотонный тренд',
    rule: 'Шесть и более последовательных точек растут или снижаются.',
  },
  MR_SPIKE: {
    short: 'Скачок moving range',
    rule: 'Размах между соседними точками превысил UCL MR-chart.',
  },
} as const;

const SIGNAL_SEVERITY = {
  OUTSIDE_LIMIT: { label: 'Высокая', tone: 'danger' },
  SHIFT: { label: 'Средняя', tone: 'warning' },
  TREND: { label: 'Средняя', tone: 'warning' },
  MR_SPIKE: { label: 'Высокая', tone: 'danger' },
} as const satisfies Record<
  PushStabilitySignal['kind'],
  { label: string; tone: PushStatusTone }
>;

const SIGNAL_INVESTIGATION = {
  OUTSIDE_LIMIT: 'Сопоставьте конфигурацию, состав строк и coverage с ближайшими точками внутри этого segment.',
  SHIFT: 'Проверьте fingerprint в начале серии и распределение evaluator outcomes по обе стороны center line.',
  TREND: 'Проверьте накопление небольших изменений score и стабильность знаменателя на всём интервале тренда.',
  MR_SPIKE: 'Сравните два соседних run: fingerprint, полноту выполнения и строки с максимальным изменением.',
} as const satisfies Record<PushStabilitySignal['kind'], string>;

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

const windowDaysFromSearch = (search: string): WindowDays => (
  Number(new URLSearchParams(search).get('windowDays')) === 30 ? 30 : 90
);

const metricFromSearch = (search: string): PushStabilityMetricKind => {
  const value = new URLSearchParams(search).get('metric');
  return METRIC_OPTIONS.some(option => option.id === value && option.available)
    ? value as PushStabilityMetricKind
    : 'batch-score';
};

const runScopeFromSearch = (search: string): RunScope => (
  new URLSearchParams(search).get('runScope') === 'all' ? 'all' : 'batch'
);

const formatNumber = (
  value: number | null | undefined,
  digits = 2,
): string => finite(value)
  ? new Intl.NumberFormat('ru-RU', {
    minimumFractionDigits: digits,
    maximumFractionDigits: digits,
  }).format(value)
  : '—';

const formatPercent = (value: number | null | undefined): string => (
  finite(value) ? `${formatNumber(value, 1)}%` : '—'
);

const formatDelta = (value: number | null | undefined): string => {
  if (!finite(value)) return '—';
  if (Math.abs(value) < 0.005) return '0,00';
  return `${value > 0 ? '+' : '−'}${formatNumber(Math.abs(value))}`;
};

const formatDate = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: 'numeric',
  month: 'short',
  year: 'numeric',
}).format(new Date(value));

const formatShortDate = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: 'numeric',
  month: 'short',
}).format(new Date(value));

const verdictTone = (verdict: string | null): PushStatusTone => {
  if (verdict === 'PASS') return 'success';
  if (verdict === 'BLOCK') return 'danger';
  if (verdict === 'REVIEW' || verdict === 'WARN') return 'warning';
  return 'neutral';
};

const runOccurredAt = (run: PushEvaluationHistoryItem): string => (
  run.completedAt ?? run.updatedAt ?? run.createdAt
);

const shortSegment = (segment: string): string => (
  segment.length > 22 ? `${segment.slice(0, 9)}…${segment.slice(-5)}` : segment
);

const lineSegments = (
  values: Array<number | null>,
  x: (index: number) => number,
  y: (value: number) => number,
): string[] => {
  const segments: string[] = [];
  let current: string[] = [];
  values.forEach((value, index) => {
    if (!finite(value)) {
      if (current.length > 1) segments.push(current.join(' '));
      current = [];
      return;
    }
    current.push(`${x(index)},${y(value)}`);
  });
  if (current.length > 1) segments.push(current.join(' '));
  return segments;
};

const chartDomain = (
  values: Array<number | null>,
  limits: PushStabilityLimits | null,
  profileTarget: number | null,
): [number, number] => {
  const candidates = values.filter(finite);
  if (limits) candidates.push(limits.individualLcl, limits.individualUcl);
  if (finite(profileTarget)) candidates.push(profileTarget);
  if (candidates.length === 0) return [0, 100];
  const minimum = Math.min(...candidates);
  const maximum = Math.max(...candidates);
  const span = maximum - minimum || Math.max(1, Math.abs(maximum) * 0.02);
  return [minimum - span * 0.16, maximum + span * 0.16];
};

type ChartProps = {
  observations: PushStabilityObservation[];
  analysis: PushStabilityAnalysis;
  metricLabel: string;
  profileTarget?: number | null;
  selectedRunId: string | null;
  onSelectRun: (runId: string) => void;
};

const IndividualsChart = ({
  observations,
  analysis,
  metricLabel,
  profileTarget = null,
  selectedRunId,
  onSelectRun,
}: ChartProps) => {
  const clipId = useId().replace(/:/g, '');
  const width = 820;
  const height = 150;
  const plot = { left: 52, right: 112, top: 24, bottom: 23 };
  const values = observations.map(observation => observation.value);
  const [minimum, maximum] = chartDomain(values, analysis.limits, profileTarget);
  const x = (index: number) => plot.left
    + (index * (width - plot.left - plot.right)) / Math.max(1, observations.length - 1);
  const y = (value: number) => plot.top
    + ((maximum - value) / Math.max(0.0001, maximum - minimum))
      * (height - plot.top - plot.bottom);
  const ticks = Array.from({ length: 5 }, (_, index) => (
    minimum + ((maximum - minimum) * index) / 4
  ));
  const signalsByObservation = new Map<number, {
    firstNumber: number;
    signals: PushStabilitySignal[];
  }>();
  analysis.signals.forEach((signal, index) => {
    const group = signalsByObservation.get(signal.observationIndex);
    if (group) group.signals.push(signal);
    else signalsByObservation.set(signal.observationIndex, {
      firstNumber: index + 1,
      signals: [signal],
    });
  });
  const limits = analysis.limits;

  return (
    <div className={styles.chartScroller} tabIndex={0} aria-label="Прокручиваемая I-chart">
      <svg
        className={styles.individualChart}
        viewBox={`0 0 ${width} ${height}`}
        role="group"
        aria-label={`${metricLabel}: индивидуальные значения по ${observations.length} запускам`}
      >
        <defs>
          <clipPath id={clipId}>
            <rect
              x={plot.left}
              y={plot.top - 18}
              width={width - plot.left - plot.right}
              height={height - plot.top - plot.bottom + 30}
            />
          </clipPath>
        </defs>
        <text className={styles.axisTitle} x="6" y="16">score</text>
        {ticks.map(tick => (
          <g key={tick}>
            <line
              className={styles.gridLine}
              x1={plot.left}
              x2={width - plot.right}
              y1={y(tick)}
              y2={y(tick)}
            />
            <text className={styles.axisLabel} x={plot.left - 8} y={y(tick) + 3} textAnchor="end">
              {formatNumber(tick, Math.abs(maximum - minimum) < 10 ? 2 : 1)}
            </text>
          </g>
        ))}
        {limits && ([
          ['ucl', limits.individualUcl, 'UCL'],
          ['cl', limits.centerLine, 'CL'],
          ['lcl', limits.individualLcl, 'LCL'],
        ] as const).map(([kind, value, label]) => (
          <g key={kind}>
            <line
              className={styles.controlLine}
              data-limit={kind}
              x1={plot.left}
              x2={width - plot.right}
              y1={y(value)}
              y2={y(value)}
            />
            <text
              className={styles.controlLabel}
              data-limit={kind}
              x={width - plot.right + 8}
              y={y(value) + 3}
            >
              {label} {formatNumber(value)}
            </text>
          </g>
        ))}
        {finite(profileTarget) && (
          <g>
            <line
              className={styles.profileTargetLine}
              x1={plot.left}
              x2={width - plot.right}
              y1={y(profileTarget)}
              y2={y(profileTarget)}
            />
            <text
              className={styles.profileTargetLabel}
              data-profile-target-label
              x={width - plot.right - 8}
              y={y(profileTarget) - 4}
              textAnchor="end"
            >
              Порог профиля {formatNumber(profileTarget)}
            </text>
          </g>
        )}
        <g clipPath={`url(#${clipId})`}>
          {lineSegments(values, x, y).map((points, index) => (
            <polyline key={index} className={styles.scoreLine} points={points} />
          ))}
          {Array.from(signalsByObservation, ([observationIndex, group]) => (
            <line
              key={`guide-${observationIndex}`}
              className={styles.signalGuide}
              data-kind={group.signals[0]!.kind}
              x1={x(observationIndex)}
              x2={x(observationIndex)}
              y1={plot.top - 10}
              y2={height - plot.bottom}
            />
          ))}
          {observations.map((observation, index) => finite(observation.value) && (
            <g
              key={observation.runId}
              className={styles.chartPoint}
              data-selected={observation.runId === selectedRunId || undefined}
              role="button"
              tabIndex={0}
              aria-pressed={observation.runId === selectedRunId}
              aria-label={`${formatShortDate(observation.occurredAt)}: ${formatNumber(observation.value)}`}
              onClick={() => onSelectRun(observation.runId)}
              onKeyDown={(event) => {
                if (event.key === 'Enter' || event.key === ' ') {
                  event.preventDefault();
                  onSelectRun(observation.runId);
                }
              }}
            >
              <circle className={styles.pointHitTarget} cx={x(index)} cy={y(observation.value)} r="22" />
              <circle cx={x(index)} cy={y(observation.value)} r="4" />
              <title>{`${formatDate(observation.occurredAt)} · ${formatNumber(observation.value)}`}</title>
            </g>
          ))}
          {Array.from(signalsByObservation, ([observationIndex, group]) => (
            <g
              key={`marker-${observationIndex}`}
              className={styles.signalMarker}
              data-kind={group.signals[0]!.kind}
            >
              <circle cx={x(observationIndex)} cy={plot.top - 12} r={group.signals.length > 1 ? 11 : 9} />
              <text x={x(observationIndex)} y={plot.top - 8.5} textAnchor="middle">
                {group.signals.length > 1
                  ? `${group.firstNumber}+${group.signals.length - 1}`
                  : group.firstNumber}
              </text>
              <title>{group.signals.map(signal => signal.explanation).join(' · ')}</title>
            </g>
          ))}
        </g>
        {observations.map((observation, index) => {
          const step = Math.max(1, Math.ceil(observations.length / 7));
          if (index % step !== 0 && index !== observations.length - 1) return null;
          return (
            <text
              key={observation.runId}
              className={styles.axisLabel}
              x={x(index)}
              y={height - 13}
              textAnchor="middle"
            >
              {formatShortDate(observation.occurredAt)}
            </text>
          );
        })}
      </svg>
    </div>
  );
};

const MovingRangeChart = ({
  observations,
  analysis,
  metricLabel,
  selectedRunId,
  onSelectRun,
}: ChartProps) => {
  const width = 820;
  const height = 86;
  const plot = { left: 52, right: 90, top: 16, bottom: 18 };
  const values = analysis.movingRanges;
  const limits = analysis.limits;
  const maximumValue = Math.max(
    1,
    ...values.filter(finite),
    limits?.movingRangeUcl ?? 0,
  ) * 1.14;
  const x = (index: number) => plot.left
    + (index * (width - plot.left - plot.right)) / Math.max(1, observations.length - 1);
  const y = (value: number) => plot.top
    + ((maximumValue - value) / maximumValue) * (height - plot.top - plot.bottom);
  const mrSignalNumbers = new Map(
    analysis.signals.map((signal, index) => [signal.id, index + 1]),
  );

  return (
    <div className={styles.chartScroller} tabIndex={0} aria-label="Прокручиваемая MR-chart">
      <svg
        className={styles.movingRangeChart}
        viewBox={`0 0 ${width} ${height}`}
        role="group"
        aria-label={`${metricLabel}: moving range по соседним запускам`}
      >
        <text className={styles.axisTitle} x="6" y="14">MR</text>
        {[0, maximumValue / 2, maximumValue].map(tick => (
          <g key={tick}>
            <line
              className={styles.gridLine}
              x1={plot.left}
              x2={width - plot.right}
              y1={y(tick)}
              y2={y(tick)}
            />
            <text className={styles.axisLabel} x={plot.left - 8} y={y(tick) + 3} textAnchor="end">
              {formatNumber(tick)}
            </text>
          </g>
        ))}
        {limits && ([
          ['ucl', limits.movingRangeUcl, 'UCL'],
          ['cl', limits.movingRangeCenter, 'MR̄'],
          ['lcl', limits.movingRangeLcl, 'LCL'],
        ] as const).map(([kind, value, label]) => (
          <g key={kind}>
            <line
              className={styles.controlLine}
              data-limit={kind}
              x1={plot.left}
              x2={width - plot.right}
              y1={y(value)}
              y2={y(value)}
            />
            <text
              className={styles.controlLabel}
              data-limit={kind}
              x={width - plot.right + 8}
              y={y(value) + 3}
            >
              {label} {formatNumber(value)}
            </text>
          </g>
        ))}
        {lineSegments(values, x, y).map((points, index) => (
          <polyline key={index} className={styles.rangeLine} points={points} />
        ))}
        {values.map((value, index) => finite(value) && (
          <g
            key={observations[index]?.runId ?? index}
            className={styles.rangePoint}
            data-selected={observations[index]?.runId === selectedRunId || undefined}
            role="button"
            tabIndex={0}
            aria-pressed={observations[index]?.runId === selectedRunId}
            aria-label={`${formatShortDate(observations[index]!.occurredAt)}: MR ${formatNumber(value)}`}
            onClick={() => onSelectRun(observations[index]!.runId)}
            onKeyDown={(event) => {
              if (event.key === 'Enter' || event.key === ' ') {
                event.preventDefault();
                onSelectRun(observations[index]!.runId);
              }
            }}
          >
            <circle className={styles.pointHitTarget} cx={x(index)} cy={y(value)} r="22" />
            <circle cx={x(index)} cy={y(value)} r="3.5" />
          </g>
        ))}
        {analysis.signals.filter(signal => signal.kind === 'MR_SPIKE').map(signal => (
          <g key={signal.id} className={styles.signalMarker} data-kind="MR_SPIKE">
            <circle cx={x(signal.observationIndex)} cy={y(analysis.movingRanges[signal.observationIndex] ?? 0) - 15} r="8" />
            <text
              x={x(signal.observationIndex)}
              y={y(analysis.movingRanges[signal.observationIndex] ?? 0) - 11.5}
              textAnchor="middle"
            >
              {mrSignalNumbers.get(signal.id)}
            </text>
          </g>
        ))}
      </svg>
    </div>
  );
};

type SupportStripProps = {
  id: string;
  title: string;
  description: string;
  observations: PushStabilityObservation[];
  value: (observation: PushStabilityObservation) => number | null;
  denominator: (observation: PushStabilityObservation) => string;
};

const SupportStrip = ({
  id,
  title,
  description,
  observations,
  value,
  denominator,
}: SupportStripProps) => {
  const width = 820;
  const height = 34;
  const plot = { left: 52, right: 90, top: 10, bottom: 12 };
  const values = observations.map(value);
  const x = (index: number) => plot.left
    + (index * (width - plot.left - plot.right)) / Math.max(1, observations.length - 1);
  const y = (point: number) => plot.top + ((100 - point) / 100)
    * (height - plot.top - plot.bottom);
  const latest = observations.at(-1);

  return (
    <section className={styles.supportStrip} aria-labelledby={id}>
      <header>
        <div>
          <span className={styles.stripIndex} aria-hidden="true">{id.endsWith('coverage') ? 'A' : 'B'}</span>
          <strong id={id}>{title}</strong>
          <small>{description}</small>
        </div>
        <p>
          Последний run
          <strong>{latest ? formatPercent(value(latest)) : '—'}</strong>
          <span>{latest ? denominator(latest) : '—'}</span>
        </p>
      </header>
      <div className={styles.stripScroller} tabIndex={0} aria-label={`Прокрутить ${title}`}>
        <svg viewBox={`0 0 ${width} ${height}`} role="img" aria-label={`${title} по запускам`}>
          <line className={styles.stripBaseline} x1={plot.left} x2={width - plot.right} y1={y(100)} y2={y(100)} />
          {lineSegments(values, x, y).map((points, index) => (
            <polyline key={index} className={styles.stripLine} points={points} />
          ))}
          {observations.map((observation, index) => {
            const point = value(observation);
            if (!finite(point)) return null;
            return (
              <g key={observation.runId}>
                <circle className={styles.stripPoint} cx={x(index)} cy={y(point)} r="3.2" />
                <text className={styles.stripValue} x={x(index)} y={plot.top - 3} textAnchor="middle">
                  {`${Math.round(point)}%`}
                </text>
                <text className={styles.stripDenominator} x={x(index)} y={height - 7} textAnchor="middle">
                  {denominator(observation)}
                </text>
              </g>
            );
          })}
        </svg>
      </div>
    </section>
  );
};

const signalRun = (
  signal: PushStabilitySignal,
  observations: PushStabilityObservation[],
) => observations[signal.observationIndex];

type SignalInspectorProps = {
  id: string;
  signal: PushStabilitySignal;
  signalNumber: number;
  relatedSignalCount: number;
  observation: PushStabilityObservation;
  limits: PushStabilityLimits | null;
  configChanged: boolean;
  auditHref: string;
  affectedRowsHref: string;
};

const SignalInspector = ({
  id,
  signal,
  signalNumber,
  relatedSignalCount,
  observation,
  limits,
  configChanged,
  auditHref,
  affectedRowsHref,
}: SignalInspectorProps) => {
  const movingRangeSignal = signal.kind === 'MR_SPIKE';
  const driverEvidence = movingRangeSignal
    ? `${formatNumber(signal.value)} MR; Δ к MR̄ ${formatDelta(signal.deltaToCenter)}${limits ? `; UCL MR ${formatNumber(limits.movingRangeUcl)}` : ''}`
    : `${formatNumber(signal.value)}; Δ к CL ${formatDelta(signal.deltaToCenter)}${limits ? `; UCL ${formatNumber(limits.individualUcl)}, LCL ${formatNumber(limits.individualLcl)}` : ''}`;

  return (
    <section className={styles.signalInspector} id={id} data-kind={signal.kind}>
    <header>
      <span className={styles.signalNumber}>{signalNumber}</span>
      <div>
        <small>Выбранный сигнал · {formatDate(observation.occurredAt)}</small>
        <strong>{signal.label}</strong>
      </div>
      <PushStatusBadge
        tone={SIGNAL_SEVERITY[signal.kind].tone}
        className={styles.signalSeverityBadge}
      >
        {SIGNAL_SEVERITY[signal.kind].label}
      </PushStatusBadge>
    </header>
    <p>{SIGNAL_INVESTIGATION[signal.kind]}</p>
    <dl>
      <div>
        <dt>Драйвер</dt>
        <dd>{driverEvidence}</dd>
      </div>
      <div>
        <dt>Популяция</dt>
        <dd>{formatPercent(observation.coveragePercent)} · {observation.scoredCount}/{observation.expectedCount} evaluator outcomes</dd>
      </div>
      <div>
        <dt>Контекст</dt>
        <dd>
          {configChanged ? 'На run отмечена смена config fingerprint' : 'Смена config fingerprint на run не отмечена'}
          {relatedSignalCount > 1 ? ` · правил на точке: ${relatedSignalCount}` : ''}
        </dd>
      </div>
    </dl>
    <nav aria-label="Переходы расследования выбранного сигнала">
      <a href={affectedRowsHref}>Affected rows</a>
      <a href={`${auditHref}#evidence`}>Structured evidence</a>
      <a href={auditHref}>Открыть audit <ExternalLink aria-hidden="true" /></a>
    </nav>
    <small className={styles.evidenceNote}>
      Отдельный evidence endpoint не опубликован: server evidence открывается в audit, причина не предполагается.
    </small>
    </section>
  );
};

export const PushQualityStabilityWorkspace: React.FC = () => {
  const { pathname, search, replace } = useRouter();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const [projectId, setProjectId] = useState(requestedProjectId || storedProjectId || '');
  const [windowDays, setWindowDays] = useState<WindowDays>(() => windowDaysFromSearch(search));
  const [metricKind, setMetricKind] = useState<PushStabilityMetricKind>(() => metricFromSearch(search));
  const [entityId, setEntityId] = useState<string | null>(() => (
    new URLSearchParams(search).get('entity')
  ));
  const [segment, setSegment] = useState<string | null>(() => (
    new URLSearchParams(search).get('segment')
  ));
  const [runScope, setRunScope] = useState<RunScope>(() => runScopeFromSearch(search));
  const [windowTo, setWindowTo] = useState(() => new Date().toISOString());
  const [selectedSignalId, setSelectedSignalId] = useState<string | null>(null);
  const [selectedRunId, setSelectedRunId] = useState<string | null>(null);
  const [mobileFiltersExpanded, setMobileFiltersExpanded] = useState(false);
  const signalRailRef = useRef<HTMLElement | null>(null);
  const userSelectedSignalRef = useRef(false);

  const dateWindow = useMemo(() => {
    const to = new Date(windowTo);
    const from = new Date(to);
    from.setUTCDate(from.getUTCDate() - windowDays);
    return { from: from.toISOString(), to: to.toISOString() };
  }, [windowDays, windowTo]);

  const replaceFilters = useCallback((next: {
    projectId?: string;
    windowDays?: WindowDays;
    metricKind?: PushStabilityMetricKind;
    entityId?: string | null;
    segment?: string | null;
    runScope?: RunScope;
  }) => {
    const params = new URLSearchParams(search);
    const nextProject = next.projectId ?? projectId;
    const nextWindow = next.windowDays ?? windowDays;
    const nextMetric = next.metricKind ?? metricKind;
    const nextEntity = next.entityId === undefined ? entityId : next.entityId;
    const nextSegment = next.segment === undefined ? segment : next.segment;
    const nextScope = next.runScope ?? runScope;
    if (nextProject) params.set('projectId', nextProject);
    else params.delete('projectId');
    params.set('windowDays', String(nextWindow));
    if (nextMetric === 'batch-score') params.delete('metric');
    else params.set('metric', nextMetric);
    if (nextEntity) params.set('entity', nextEntity);
    else params.delete('entity');
    if (nextSegment) params.set('segment', nextSegment);
    else params.delete('segment');
    if (nextScope === 'all') params.set('runScope', 'all');
    else params.delete('runScope');
    const query = params.toString();
    replace(`${pathname}${query ? `?${query}` : ''}${globalThis.location.hash}`);
  }, [entityId, metricKind, pathname, projectId, replace, runScope, search, segment, windowDays]);

  const projects = useQuery({
    queryKey: pushQualityKeys.projects(),
    queryFn: listPushEvaluationProjects,
    ...pushIdentityQuery,
  });

  useEffect(() => {
    if (!projects.data?.length) return;
    const nextProjectId = resolvePushQualityProjectId(
      requestedProjectId,
      projectId,
      storedProjectId,
      projects.data,
    );
    if (nextProjectId !== projectId) setProjectId(nextProjectId);
    if (nextProjectId !== storedProjectId) setStoredProjectId(nextProjectId);
    if (nextProjectId !== requestedProjectId) {
      replaceFilters({ projectId: nextProjectId });
    }
  }, [projectId, projects.data, replaceFilters, requestedProjectId, setStoredProjectId, storedProjectId]);

  const history = useQuery({
    queryKey: pushQualityKeys.history(projectId, 0, HISTORY_SIZE),
    queryFn: () => listPushEvaluationHistory(projectId, 0, HISTORY_SIZE),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const trend = useQuery({
    queryKey: pushQualityKeys.trends(projectId, TREND_METRIC, dateWindow.from, dateWindow.to),
    queryFn: () => getPushMetricTrends(projectId, TREND_METRIC, dateWindow.from, dateWindow.to),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });

  const windowRuns = useMemo(() => (history.data?.items ?? [])
    .filter(run => {
      const occurredAt = Date.parse(runOccurredAt(run));
      return occurredAt >= Date.parse(dateWindow.from) && occurredAt <= Date.parse(dateWindow.to);
    })
    .sort((left, right) => Date.parse(runOccurredAt(left)) - Date.parse(runOccurredAt(right))), [
    dateWindow.from,
    dateWindow.to,
    history.data?.items,
  ]);
  const runs = useMemo(() => windowRuns
    .filter(run => run.status === 'COMPLETED')
    .filter(run => runScope === 'all' || run.runType !== 'ROW_CORRECTION')
    .slice(-MAX_RUNS), [runScope, windowRuns]);

  const summaryQueries = useQueries({
    queries: runs.map(run => ({
      queryKey: pushQualityKeys.evaluatorResultsSummary(run.runId),
      queryFn: () => getPushEvaluatorResultsSummary(run.runId),
      ...pushIdentityQuery,
    })),
  });
  const needsExplanation = metricKind === 'review-block-share'
    || metricKind === 'formula-group';
  const explanationQueries = useQueries({
    queries: runs.map(run => ({
      queryKey: pushQualityKeys.scoreExplanation(run.runId),
      queryFn: () => getPushScoreExplanation(run.runId),
      enabled: needsExplanation,
      ...pushIdentityQuery,
    })),
  });
  const summariesByRun = useMemo(() => new Map<string, PushEvaluatorResultSummary>(
    summaryQueries.flatMap((query, index) => query.data
      ? [[runs[index]!.runId, query.data] as const]
      : []),
  ), [runs, summaryQueries]);
  const explanationsByRun = useMemo(() => new Map<string, PushScoreExplanationV1>(
    explanationQueries.flatMap((query, index) => {
      const value = query.data;
      return value && 'numericScore' in value
        ? [[runs[index]!.runId, value as PushScoreExplanationV1] as const]
        : [];
    }),
  ), [explanationQueries, runs]);
  const segmentByRun = useMemo(() => new Map(
    (trend.data?.points ?? []).map(point => [point.runId, point.segment]),
  ), [trend.data?.points]);
  const configChangeRunIds = useMemo(() => {
    const previousFingerprintBySegment = new Map<string, string>();
    const changedRuns = new Set<string>();
    [...(trend.data?.points ?? [])]
      .sort((left, right) => Date.parse(left.occurredAt) - Date.parse(right.occurredAt))
      .forEach((point) => {
        const previousFingerprint = previousFingerprintBySegment.get(point.segment);
        if (previousFingerprint && previousFingerprint !== point.configFingerprint) {
          changedRuns.add(point.runId);
        }
        previousFingerprintBySegment.set(point.segment, point.configFingerprint);
      });
    return changedRuns;
  }, [trend.data?.points]);

  const entities = useMemo(() => pushStabilityEntities(
    metricKind,
    summariesByRun.values(),
    explanationsByRun.values(),
  ), [explanationsByRun, metricKind, summariesByRun]);
  const resolvedEntityId = metricKind === 'batch-score'
    || metricKind === 'review-block-share'
    ? null
    : entities.some(entity => entity.id === entityId)
      ? entityId
      : entities[0]?.id ?? null;
  const selection = useMemo(() => ({
    kind: metricKind,
    entityId: resolvedEntityId,
  }), [metricKind, resolvedEntityId]);
  const observations = useMemo(() => buildPushStabilityObservations(
    runs,
    summariesByRun,
    explanationsByRun,
    segmentByRun,
    selection,
  ), [explanationsByRun, runs, segmentByRun, selection, summariesByRun]);
  const segmentOptions = useMemo(() => Array.from(new Set(
    observations.map(observation => observation.segment)
      .filter(value => value !== 'unknown'),
  )), [observations]);
  const latestKnownSegment = [...observations].reverse().find(
    observation => observation.segment !== 'unknown',
  )?.segment ?? null;
  const resolvedSegment = segment && segmentOptions.includes(segment)
    ? segment
    : latestKnownSegment;
  const segmentTrendPoints = useMemo(() => (trend.data?.points ?? [])
    .filter(point => point.segment === resolvedSegment)
    .sort((left, right) => Date.parse(left.occurredAt) - Date.parse(right.occurredAt)), [
    resolvedSegment,
    trend.data?.points,
  ]);
  const segmentFingerprints = useMemo(() => Array.from(new Set(
    segmentTrendPoints.map(point => point.configFingerprint).filter(Boolean),
  )), [segmentTrendPoints]);
  const latestSegmentFingerprint = segmentTrendPoints.at(-1)?.configFingerprint ?? null;
  const segmentStatus = !resolvedSegment
    ? { label: 'Неизвестен', tone: 'warning' as const }
    : resolvedSegment === latestKnownSegment
      ? { label: 'Активный', tone: 'success' as const }
      : { label: 'Исторический', tone: 'neutral' as const };
  const segmentObservations = useMemo(() => resolvedSegment
    ? observations.filter(observation => observation.segment === resolvedSegment)
    : [], [observations, resolvedSegment]);
  const analysis = useMemo(() => analyzePushStability(segmentObservations), [segmentObservations]);
  const metricLabel = pushStabilityMetricLabel(selection, entities);

  useEffect(() => {
    const latestSignal = analysis.signals.at(-1);
    if (selectedSignalId && analysis.signals.some(signal => signal.id === selectedSignalId)) return;
    setSelectedSignalId(latestSignal?.id ?? null);
    setSelectedRunId(latestSignal
      ? signalRun(latestSignal, segmentObservations)?.runId ?? null
      : segmentObservations.at(-1)?.runId ?? null);
  }, [analysis.signals, segmentObservations, selectedSignalId]);

  const selectedSignal = analysis.signals.find(signal => signal.id === selectedSignalId) ?? null;
  const selectedSignalNumber = selectedSignal
    ? analysis.signals.findIndex(signal => signal.id === selectedSignal.id) + 1
    : 0;
  const relatedSignalCount = selectedSignal
    ? analysis.signals.filter(signal => (
      signal.observationIndex === selectedSignal.observationIndex
    )).length
    : 0;
  const selectedObservation = segmentObservations.find(
    observation => observation.runId === selectedRunId,
  ) ?? segmentObservations.at(-1) ?? null;

  useEffect(() => {
    if (!selectedSignalId || !userSelectedSignalRef.current) return;
    userSelectedSignalRef.current = false;
    const isNarrow = globalThis.matchMedia?.('(max-width: 640px)').matches ?? false;
    const target = isNarrow
      ? document.getElementById('stability-mobile-signal-inspector')
      : signalRailRef.current?.querySelector<HTMLElement>(`#stability-signal-${selectedSignalId}`);
    target?.scrollIntoView({ block: 'nearest' });
  }, [selectedSignalId]);

  const latestObservation = segmentObservations.at(-1) ?? null;
  const latestRun = runs.find(run => run.runId === latestObservation?.runId);
  const finiteValues = segmentObservations.map(observation => observation.value).filter(finite);
  const summariesPending = summaryQueries.some(query => query.isPending);
  const summariesFailed = summaryQueries.filter(query => query.isError).length;
  const explanationsPending = needsExplanation
    && explanationQueries.some(query => query.isPending);
  const explanationsFailed = needsExplanation
    ? explanationQueries.filter(query => query.isError).length
    : 0;
  const missingSegments = observations.filter(observation => observation.segment === 'unknown').length;
  const failedRuns = windowRuns.filter(run => run.status === 'FAILED').length;
  const refreshing = projects.isFetching
    || history.isFetching
    || trend.isFetching
    || summaryQueries.some(query => query.isFetching)
    || explanationQueries.some(query => query.isFetching);

  const changeProject = (nextProjectId: string) => {
    setProjectId(nextProjectId);
    if (nextProjectId) setStoredProjectId(nextProjectId);
    setSegment(null);
    setSelectedSignalId(null);
    setWindowTo(new Date().toISOString());
    replaceFilters({ projectId: nextProjectId, segment: null });
  };
  const changeMetric = (nextMetric: PushStabilityMetricKind) => {
    setMetricKind(nextMetric);
    setEntityId(null);
    setSelectedSignalId(null);
    replaceFilters({ metricKind: nextMetric, entityId: null });
  };
  const changeEntity = (nextEntity: string) => {
    setEntityId(nextEntity);
    setSelectedSignalId(null);
    replaceFilters({ entityId: nextEntity });
  };
  const changeSegment = (nextSegment: string) => {
    setSegment(nextSegment);
    setSelectedSignalId(null);
    replaceFilters({ segment: nextSegment });
  };
  const changeWindow = (nextWindow: WindowDays) => {
    setWindowDays(nextWindow);
    setWindowTo(new Date().toISOString());
    setSegment(null);
    setSelectedSignalId(null);
    replaceFilters({ windowDays: nextWindow, segment: null });
  };
  const changeRunScope = (nextScope: RunScope) => {
    setRunScope(nextScope);
    setSelectedSignalId(null);
    replaceFilters({ runScope: nextScope });
  };
  const selectSignal = (signal: PushStabilitySignal) => {
    userSelectedSignalRef.current = true;
    setSelectedSignalId(signal.id);
    setSelectedRunId(signalRun(signal, segmentObservations)?.runId ?? null);
  };
  const selectRun = (runId: string) => {
    userSelectedSignalRef.current = true;
    setSelectedRunId(runId);
    const matchingSignal = analysis.signals.find(signal => (
      signalRun(signal, segmentObservations)?.runId === runId
    ));
    setSelectedSignalId(matchingSignal?.id ?? null);
  };
  const refresh = () => {
    setWindowTo(new Date().toISOString());
    void history.refetch();
    void trend.refetch();
    void Promise.all(summaryQueries.map(query => query.refetch()));
    if (needsExplanation) {
      void Promise.all(explanationQueries.map(query => query.refetch()));
    }
  };

  const auditHref = (runId: string) => (
    `/ai-agent-testing/push-quality/${encodeURIComponent(runId)}`
      + `?projectId=${encodeURIComponent(projectId)}`
  );
  const affectedRowsHref = (runId: string) => (
    `/ai-agent-testing/push-quality/coverage?projectId=${encodeURIComponent(projectId)}`
      + `&runId=${encodeURIComponent(runId)}#coverage-affected-rows`
  );

  return (
    <PushQualitySectionShell
      activeSection="stability"
      defaultProjectListVisible={false}
      title="Стабильность процесса"
      projectId={projectId}
      onProjectChange={changeProject}
    >
      <div className={styles.page} data-push-quality-stability>
        <div className={styles.inner}>
          <header className={styles.pageHeading}>
            <div>
              <div className={styles.headingTitleRow}>
                <h1>Статистическая карта стабильности процесса</h1>
                <PushStatusBadge tone="warning">Демонстрационная аналитика</PushStatusBadge>
              </div>
              <p>
                Отделяем обычные колебания между аудитами от устойчивого сдвига или аномалии, требующей расследования.
              </p>
            </div>
            <PushButton
              appearance="secondary"
              icon={<RefreshCw aria-hidden="true" />}
              disabled={refreshing || !projectId}
              onClick={refresh}
            >
              Обновить
            </PushButton>
          </header>

          {selectedSignal && selectedObservation && (
            <div className={styles.mobileSignalSummary}>
              <SignalInspector
                id="stability-mobile-signal-inspector"
                signal={selectedSignal}
                signalNumber={selectedSignalNumber}
                relatedSignalCount={relatedSignalCount}
                observation={selectedObservation}
                limits={analysis.limits}
                configChanged={configChangeRunIds.has(selectedObservation.runId)}
                auditHref={auditHref(selectedObservation.runId)}
                affectedRowsHref={affectedRowsHref(selectedObservation.runId)}
              />
            </div>
          )}

          {projectId && (
            <section
              className={styles.toolbar}
              aria-label="Параметры статистической карты"
              data-mobile-expanded={mobileFiltersExpanded}
            >
              <PushSemanticButton
                type="button"
                className={styles.mobileFilterToggle}
                data-button-height="auto"
                aria-expanded={mobileFiltersExpanded}
                onClick={() => setMobileFiltersExpanded(current => !current)}
              >
                <span>Параметры</span>
                <small>{windowDays} дней · {resolvedSegment ? shortSegment(resolvedSegment) : 'segment не выбран'}</small>
              </PushSemanticButton>
              <div className={styles.filters}>
                <FilterField label="Показатель">
                  <FilterSelect
                    aria-label="Показатель"
                    value={metricKind}
                    onChange={event => changeMetric(event.target.value as PushStabilityMetricKind)}
                  >
                    {METRIC_OPTIONS.map(option => (
                      <option
                        key={option.id}
                        value={option.id}
                        disabled={!option.available}
                      >
                        {option.label}
                      </option>
                    ))}
                  </FilterSelect>
                </FilterField>
                {resolvedEntityId !== null && (
                  <FilterField label={metricKind === 'evaluator' ? 'Проверка' : 'Сущность'}>
                    <FilterSelect
                      aria-label={metricKind === 'evaluator' ? 'Проверка' : 'Сущность анализа'}
                      value={resolvedEntityId}
                      onChange={event => changeEntity(event.target.value)}
                    >
                      {entities.map(entity => (
                        <option key={entity.id} value={entity.id}>{entity.label}</option>
                      ))}
                    </FilterSelect>
                  </FilterField>
                )}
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
                    <option value="batch">Пакетные completed</option>
                    <option value="all">Все completed</option>
                  </FilterSelect>
                </FilterField>
                <FilterField label="Сегмент сопоставимости">
                  <FilterSelect
                    aria-label="Сегмент сопоставимости"
                    value={resolvedSegment ?? ''}
                    onChange={event => changeSegment(event.target.value)}
                    disabled={segmentOptions.length === 0}
                  >
                    {segmentOptions.map(value => (
                      <option key={value} value={value}>{shortSegment(value)}</option>
                    ))}
                  </FilterSelect>
                </FilterField>
              </div>
              <div className={styles.segmentContext} aria-label="Контекст профиля и конфигурации сегмента">
                <span><b>Профиль / модель:</b> не переданы trend API</span>
                <span>
                  <b>Config:</b>{' '}
                  {latestSegmentFingerprint
                    ? `${shortSegment(latestSegmentFingerprint)}${segmentFingerprints.length > 1 ? ` · ${segmentFingerprints.length} versions` : ''}`
                    : 'fingerprint не передан'}
                </span>
              </div>
              <div className={styles.methodNote}>
                <Info aria-hidden="true" />
                <span>
                  Только batch_quality_score имеет server segment. SPC-сигнал — не verdict и не доказанная причина.
                </span>
              </div>
            </section>
          )}

          {projectId && (
            <div className={styles.demoBanner} role="status">
              <Info aria-hidden="true" />
              <span>
                Контрольные границы, SPC-сигналы и порог профиля 99,20 — прозрачный демонстрационный расчёт в браузере. Точки запусков, server segment, coverage и полнота выполнения приходят из API и не подменяются.
              </span>
            </div>
          )}

          {!projectId && projects.isFetching && (
            <div className={styles.pageState} aria-busy="true">
              <PushSpinner label="Загружаем проекты…" />
            </div>
          )}
          {!projectId && projects.isError && (
            <PushPageState
              kind="error"
              title="Не удалось загрузить проекты"
              description={pushErrorText(projects.error, 'Список проектов недоступен')}
              actionLabel="Повторить"
              onAction={() => void projects.refetch()}
            />
          )}
          {!projectId && projects.isSuccess && projects.data.length === 0 && (
            <PushPageState kind="empty" title="Нет проектов для анализа" />
          )}
          {projectId && (history.isPending || trend.isPending) && (
            <div className={styles.pageState} aria-busy="true">
              <PushSpinner label="Собираем историю и сегменты сопоставимости…" />
            </div>
          )}
          {projectId && (history.isError || trend.isError) && (
            <PushPageState
              kind="error"
              title="Статистический анализ недоступен"
              description={history.isError
                ? pushErrorText(history.error, 'Не удалось загрузить историю аудитов')
                : pushErrorText(trend.error, 'Сервер не вернул сегменты сопоставимости')}
              actionLabel="Повторить"
              onAction={() => {
                void history.refetch();
                void trend.refetch();
              }}
            />
          )}
          {projectId && history.isSuccess && trend.isSuccess && runs.length === 0 && (
            <PushPageState
              kind="empty"
              title="Нет завершённых запусков"
              description="Измените период или включите все completed-запуски."
            />
          )}
          {projectId && history.isSuccess && trend.isSuccess && runs.length > 0
            && (summariesPending || explanationsPending)
            && summariesByRun.size === 0 && (
            <div className={styles.pageState} aria-busy="true">
              <PushSpinner label="Собираем знаменатели и значения показателя…" />
            </div>
          )}
          {projectId && history.isSuccess && trend.isSuccess && runs.length > 0
            && !summariesPending && !explanationsPending
            && (segmentOptions.length === 0 || segmentObservations.length === 0) && (
            <PushPageState
              kind="empty"
              title="Нет подтверждённого сегмента"
              description="Сервер не вернул известный compatibility-segment для выбранных запусков; контрольные границы не вычисляются."
            />
          )}
          {projectId && segmentObservations.length > 0 && finiteValues.length === 0
            && !summariesPending && !explanationsPending && (
            <PushPageState
              kind="empty"
              title="Показатель недоступен"
              description="Для выбранной сущности нет числовых значений; пустые точки не интерполируются."
            />
          )}

          {projectId && segmentObservations.length > 0 && finiteValues.length > 0 && (
            <>
              {(summariesFailed > 0 || explanationsFailed > 0 || missingSegments > 0) && (
                <PushFeedbackBanner intent="warning" className={styles.partialBanner}>
                  <PushFeedbackBody>
                    История частична: {summariesFailed > 0 && `${summariesFailed} сводок проверок недоступно. `}
                    {explanationsFailed > 0 && `${explanationsFailed} объяснений score недоступно. `}
                    {missingSegments > 0 && `${missingSegments} запусков без server segment исключено.`}
                  </PushFeedbackBody>
                </PushFeedbackBanner>
              )}

              <section className={styles.processLedger} aria-labelledby="stability-ledger-title">
                <div className={styles.segmentLead}>
                  <span id="stability-ledger-title">Сегмент</span>
                  <strong>{resolvedSegment ? shortSegment(resolvedSegment) : '—'}</strong>
                  <PushStatusBadge tone={segmentStatus.tone}>{segmentStatus.label}</PushStatusBadge>
                </div>
                <dl>
                  <div>
                    <dt>Completed</dt>
                    <dd>{segmentObservations.length}</dd>
                  </div>
                  <div>
                    <dt>Failed в окне</dt>
                    <dd data-tone={failedRuns > 0 ? 'danger' : undefined}>{failedRuns}</dd>
                  </div>
                  <div>
                    <dt>Диапазон</dt>
                    <dd>{formatNumber(Math.min(...finiteValues))}—{formatNumber(Math.max(...finiteValues))}</dd>
                  </div>
                  <div>
                    <dt>Последний run</dt>
                    <dd>{latestObservation?.totalRows ?? '—'} строк / {latestObservation?.totalChecks ?? '—'} проверок</dd>
                  </div>
                  <div>
                    <dt>Coverage</dt>
                    <dd className={styles.coverageLedgerValue}>
                      <span>{formatPercent(latestObservation?.coveragePercent)}</span>
                      <small>
                        {latestObservation
                          ? `${latestObservation.scoredCount}/${latestObservation.expectedCount} evaluator outcomes`
                          : '—'}
                      </small>
                    </dd>
                  </div>
                  <div>
                    <dt>Verdict</dt>
                    <dd>{latestRun?.verdict
                      ? <PushStatusBadge tone={verdictTone(latestRun.verdict)}>{latestRun.verdict}</PushStatusBadge>
                      : '—'}</dd>
                  </div>
                </dl>
              </section>

              <div className={styles.analysisLayout}>
                <main className={styles.analysisCanvas}>
                  <section className={styles.controlSurface} aria-labelledby="stability-control-title">
                    <header className={styles.surfaceHeader}>
                      <div>
                        <h2 id="stability-control-title">I–MR контрольные карты</h2>
                        <p>{metricLabel}</p>
                      </div>
                      <div className={styles.runLegend} aria-label="Типы запусков">
                        <span data-kind="FULL"><i />Пакетный</span>
                        <span data-kind="INITIAL"><i />Initial</span>
                        <span data-kind="CORRECTION"><i />Correction</span>
                        <span data-kind="FAILED"><i />Failed</span>
                        <span data-kind="CONFIG"><i />Смена конфигурации</span>
                      </div>
                    </header>
                    {!analysis.limits && (
                      <PushFeedbackBanner intent="info" className={styles.limitNotice}>
                        <PushFeedbackBody>
                          Недостаточно непрерывных наблюдений для control limits: нужно минимум {analysis.minimumObservations}, сейчас {finiteValues.length}.
                        </PushFeedbackBody>
                      </PushFeedbackBanner>
                    )}
                    <div className={styles.chartSection}>
                      <h3>I chart — индивидуальные значения</h3>
                      <IndividualsChart
                        observations={segmentObservations}
                        analysis={analysis}
                        metricLabel={metricLabel}
                        profileTarget={metricKind === 'batch-score'
                          ? DEMO_PROFILE_TARGET
                          : null}
                        selectedRunId={selectedObservation?.runId ?? null}
                        onSelectRun={selectRun}
                      />
                    </div>
                    <div className={styles.eventStrip} aria-label="Типы запусков по времени">
                      <strong>Тип запуска</strong>
                      <div>
                        {windowRuns.map(run => {
                          const kind = run.status === 'FAILED'
                            ? 'FAILED'
                            : run.runType === 'ROW_CORRECTION'
                              ? 'CORRECTION'
                              : run.runType === 'INITIAL'
                                ? 'INITIAL'
                                : 'FULL';
                          return (
                            <PushSemanticButton
                              key={run.runId}
                              type="button"
                              data-button-height="auto"
                              data-kind={kind}
                              data-config-change={configChangeRunIds.has(run.runId) || undefined}
                              data-selected={run.runId === selectedObservation?.runId || undefined}
                              aria-pressed={run.runId === selectedObservation?.runId}
                              title={`${formatDate(runOccurredAt(run))} · ${run.runType} · ${run.status}${configChangeRunIds.has(run.runId) ? ' · изменение конфигурации' : ''}`}
                              aria-label={`${formatDate(runOccurredAt(run))}: ${run.runType}, ${run.status}${configChangeRunIds.has(run.runId) ? ', изменение конфигурации' : ''}`}
                              onClick={() => {
                                if (segmentObservations.some(item => item.runId === run.runId)) {
                                  selectRun(run.runId);
                                }
                              }}
                            >
                              <i />
                            </PushSemanticButton>
                          );
                        })}
                      </div>
                    </div>
                    <div className={styles.chartSection}>
                      <h3>MR chart — moving range</h3>
                      <MovingRangeChart
                        observations={segmentObservations}
                        analysis={analysis}
                        metricLabel={metricLabel}
                        selectedRunId={selectedObservation?.runId ?? null}
                        onSelectRun={selectRun}
                      />
                    </div>
                  </section>

                  <SupportStrip
                    id="stability-coverage"
                    title="Покрытие evaluator outcomes"
                    description="scored / expected, отдельно от score"
                    observations={segmentObservations}
                    value={observation => observation.coveragePercent}
                    denominator={observation => `${observation.scoredCount}/${observation.expectedCount}`}
                  />
                  <SupportStrip
                    id="stability-execution"
                    title="Полнота выполнения"
                    description="не влияет на SPC-границы"
                    observations={segmentObservations}
                    value={observation => observation.executionPercent}
                    denominator={observation => `${observation.completedChecks}/${observation.totalChecks}`}
                  />
                  <footer className={styles.analysisFootnote}>
                    <Info aria-hidden="true" />
                    <span>
                      Лимиты I–MR вычислены для выбранного server segment по completed runs. Отсутствующие значения разрывают последовательность; другие сегменты не объединяются.
                    </span>
                  </footer>
                </main>

                <aside
                  ref={signalRailRef}
                  className={styles.signalRail}
                  aria-labelledby="stability-signals-title"
                >
                  <header>
                    <div>
                      <Activity aria-hidden="true" />
                      <h2 id="stability-signals-title">Сигналы для расследования</h2>
                      <span>{analysis.signals.length}</span>
                    </div>
                    <small>Клиентские SPC-эвристики</small>
                  </header>
                  {selectedSignal && selectedObservation && (
                    <SignalInspector
                      id="stability-signal-inspector"
                      signal={selectedSignal}
                      signalNumber={selectedSignalNumber}
                      relatedSignalCount={relatedSignalCount}
                      observation={selectedObservation}
                      limits={analysis.limits}
                      configChanged={configChangeRunIds.has(selectedObservation.runId)}
                      auditHref={auditHref(selectedObservation.runId)}
                      affectedRowsHref={affectedRowsHref(selectedObservation.runId)}
                    />
                  )}
                  {analysis.signals.length === 0 ? (
                    <div className={styles.noSignals}>
                      <Activity aria-hidden="true" />
                      <strong>Сигналов не найдено</strong>
                      <span>В выбранном сегменте не сработали четыре диагностических правила.</span>
                    </div>
                  ) : (
                    <ol className={styles.signalList}>
                      {analysis.signals.map((signal, index) => {
                        const observation = signalRun(signal, segmentObservations);
                        if (!observation) return null;
                        return (
                          <li key={signal.id}>
                            <article
                              id={`stability-signal-${signal.id}`}
                              className={styles.signalCard}
                              data-stability-signal-card
                              data-kind={signal.kind}
                              data-selected={signal.id === selectedSignal?.id || undefined}
                            >
                              <PushSemanticButton
                                type="button"
                                data-button-height="auto"
                                aria-pressed={signal.id === selectedSignal?.id}
                                aria-controls="stability-signal-inspector"
                                onClick={() => selectSignal(signal)}
                              >
                                <span className={styles.signalNumber}>{index + 1}</span>
                                <span>
                                  <time dateTime={observation.occurredAt}>{formatDate(observation.occurredAt)}</time>
                                  <strong data-stability-signal-title>{signal.label}</strong>
                                </span>
                                <span className={styles.signalFacts}>
                                  <small>{signal.kind === 'MR_SPIKE' ? 'Δ к MR̄' : 'Δ к CL'}</small>
                                  <b>{formatDelta(signal.deltaToCenter)}</b>
                                  <small>coverage</small>
                                  <b>{observation.scoredCount}/{observation.expectedCount}</b>
                                  <small>verdict</small>
                                  <PushStatusBadge tone={verdictTone(observation.verdict)}>
                                    {observation.verdict ?? '—'}
                                  </PushStatusBadge>
                                  <small>severity</small>
                                  <PushStatusBadge
                                    tone={SIGNAL_SEVERITY[signal.kind].tone}
                                    className={styles.signalSeverityBadge}
                                  >
                                    {SIGNAL_SEVERITY[signal.kind].label}
                                  </PushStatusBadge>
                                </span>
                              </PushSemanticButton>
                              <nav
                                data-stability-signal-actions
                                aria-label={`Действия для сигнала ${index + 1}`}
                              >
                                <a
                                  href="#stability-signal-inspector"
                                  onClick={() => selectSignal(signal)}
                                >
                                  Drivers
                                </a>
                                <a href={affectedRowsHref(observation.runId)}>
                                  Affected rows
                                </a>
                                <a href={`${auditHref(observation.runId)}#evidence`}>
                                  Evidence
                                </a>
                                <a href={auditHref(observation.runId)}>
                                  Открыть аудит <ExternalLink aria-hidden="true" />
                                </a>
                              </nav>
                            </article>
                          </li>
                        );
                      })}
                    </ol>
                  )}
                  <section className={styles.rulePanel} aria-labelledby="stability-rules-title">
                    <h3 id="stability-rules-title">Как читать сигналы</h3>
                    <ul>
                      {Object.entries(SIGNAL_COPY).map(([kind, copy]) => (
                        <li key={kind} data-kind={kind}>
                          <i aria-hidden="true" />
                          <span><strong>{copy.short}</strong>{copy.rule}</span>
                        </li>
                      ))}
                    </ul>
                    <p>
                      <AlertTriangle aria-hidden="true" />
                      Сигнал задаёт направление расследования, но не доказывает root cause.
                    </p>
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
