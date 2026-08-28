import {
  useQueries, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  ArrowDownRight,
  ArrowLeftRight,
  ArrowRight,
  ArrowUpRight,
  Check,
  ChevronDown,
  CircleAlert,
  ExternalLink,
  Info,
  RefreshCw,
  Rows3,
  Search,
  ShieldCheck,
  TableProperties,
  TriangleAlert,
  X,
} from 'lucide-react';
import React, {
  useCallback,
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
  type CSSProperties,
  type KeyboardEvent,
} from 'react';
import {
  FilterField,
  FilterSelect,
} from '../../components/table-toolbar';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  comparePushEvaluationRuns,
  getPushEvaluatorResultsSummary,
  getPushMetricTrends,
  getPushScoreExplanation,
  listPushEvaluationHistory,
  listPushEvaluationProjects,
} from './api';
import {
  buildPushTransitionEvidence,
  buildPushTransitionMatchedRows,
  buildPushTransitionSnapshot,
  PUSH_TRANSITION_MODE_OPTIONS,
  pushTransitionCell,
  pushTransitionColumnTotal,
  pushTransitionDirection,
  pushTransitionImpact,
  pushTransitionPairCandidates,
  pushTransitionRowTotal,
  resolvePushTransitionPair,
  type PushTransitionCategory,
  type PushTransitionDirection,
  type PushTransitionMatchedRow,
  type PushTransitionMode,
  type PushTransitionResolvedPair,
  type PushTransitionSnapshot,
} from './pushQualityTransitionsModel';
import {
  pushEvaluatorGroupCodeForFamily,
  pushEvaluatorGroupLabelForFamily,
} from './pushQualityEvaluatorGroups';
import {
  buildUiGroupLanes,
  type PushDynamicsLane,
} from './pushQualityDynamicsModel';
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
  PushCompareResponse,
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummary,
  PushMetricComparison,
  PushTrendPoint,
} from './types';
import styles from './PushQualityTransitions.module.css';

const HISTORY_SIZE = 100;
const MAX_RUNS = 16;
const WINDOW_DAYS = 90;
const TREND_METRIC = 'batch_quality_score';
const TREND_CHART_WIDTH = 640;
const TREND_CHART_HEIGHT = 90;

const TRANSITION_TREND_METRICS = [
  {
    key: 'near_duplicate_rate',
    label: 'Near-duplicate rate',
    description: 'Риск однообразия',
    kind: 'rate',
  },
  {
    key: 'exact_duplicate_rate',
    label: 'Exact-duplicate rate',
    description: 'Точные повторы',
    kind: 'rate',
  },
  {
    key: 'effective_variant_count',
    label: 'Effective variants',
    description: 'Эффективные варианты',
    kind: 'count',
  },
  {
    key: 'top_cluster_share',
    label: 'Top-cluster share',
    description: 'Доля крупнейшего кластера',
    kind: 'rate',
  },
] as const;

type TransitionTrendMetric = (typeof TRANSITION_TREND_METRICS)[number];

type RunComboboxProps = {
  id: string;
  label: string;
  value: string | null;
  runs: PushEvaluationHistoryItem[];
  disabled?: boolean;
  excludedRunId?: string | null;
  onChange: (runId: string) => void;
};

type CompatibilityFact = {
  label: string;
  ok: boolean;
};

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

const formatInteger = (value: number): string => (
  new Intl.NumberFormat('ru-RU').format(value)
);

const formatScore = (value: number | null | undefined): string => finite(value)
  ? new Intl.NumberFormat('ru-RU', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(value)
  : '—';

const formatPercent = (value: number | null | undefined, digits = 1): string => finite(value)
  ? `${new Intl.NumberFormat('ru-RU', {
    minimumFractionDigits: digits,
    maximumFractionDigits: digits,
  }).format(value)}%`
  : '—';

const formatSigned = (value: number, suffix = ''): string => {
  if (Math.abs(value) < 0.005) return `0${suffix}`;
  return `${value > 0 ? '+' : '−'}${new Intl.NumberFormat('ru-RU', {
    maximumFractionDigits: 1,
  }).format(Math.abs(value))}${suffix}`;
};

const metricNumber = (value: unknown): number | null => (
  typeof value === 'number' && Number.isFinite(value) ? value : null
);

const trendMetricValue = (
  point: PushTrendPoint | undefined,
  metric: TransitionTrendMetric,
): number | null => {
  if (!point || (point.metric.status !== 'AVAILABLE' && point.metric.status !== 'PARTIAL')) {
    return null;
  }
  const value = metricNumber(point.metric.value);
  if (value === null) return null;
  return metric.kind === 'rate' ? value * 100 : value;
};

const formatTrendMetric = (
  value: number | null,
  metric: TransitionTrendMetric,
): string => {
  if (value === null) return '—';
  return metric.kind === 'rate'
    ? formatPercent(value, 2)
    : new Intl.NumberFormat('ru-RU', {
      minimumFractionDigits: 1,
      maximumFractionDigits: 2,
    }).format(value);
};

const groupScorePercent = (value: number | null | undefined): number | null => {
  if (!finite(value)) return null;
  return value >= 0 && value <= 1 ? value * 100 : value;
};

const formatDateTime = (value: string | null | undefined): string => {
  if (!value) return '—';
  const parsed = new Date(value);
  if (Number.isNaN(parsed.getTime())) return '—';
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: 'short',
    hour: '2-digit',
    minute: '2-digit',
  }).format(parsed);
};

const runOccurredAt = (run: PushEvaluationHistoryItem): string => (
  run.completedAt ?? run.updatedAt ?? run.createdAt
);

const runShortLabel = (run: PushEvaluationHistoryItem): string => (
  run.sourceFilename ?? `Аудит ${run.runId.slice(0, 8)}`
);

const runLabel = (run: PushEvaluationHistoryItem): string => (
  `${runShortLabel(run)} · ${formatDateTime(runOccurredAt(run))} · `
  + `${formatScore(run.totalScore)} · ${run.verdict ?? 'без verdict'}`
);

const verdictTone = (verdict: string | null | undefined): PushStatusTone => {
  if (verdict === 'PASS') return 'success';
  if (verdict === 'BLOCK' || verdict === 'FAILED') return 'danger';
  if (verdict === 'WARN' || verdict === 'REVIEW') return 'warning';
  return 'neutral';
};

const directionLabel = (direction: PushTransitionDirection): string => {
  if (direction === 'improved') return 'Улучшение';
  if (direction === 'regressed') return 'Ухудшение';
  return 'Без изменения';
};

const directionIcon = (direction: PushTransitionDirection) => {
  if (direction === 'improved') return <ArrowUpRight aria-hidden="true" />;
  if (direction === 'regressed') return <ArrowDownRight aria-hidden="true" />;
  return <ArrowRight aria-hidden="true" />;
};

const relevantMetricForMode = (
  compare: PushCompareResponse | undefined,
  mode: PushTransitionMode,
): PushMetricComparison | undefined => {
  if (!compare) return undefined;
  if (mode === 'evaluator-outcome') {
    return compare.metrics.find(metric => (
      metric.metricKey.toLowerCase().includes('coverage')
      || metric.metricKey.toLowerCase().includes('completeness')
    ));
  }
  return compare.metrics.find(metric => metric.metricKey === TREND_METRIC)
    ?? compare.metrics.find(metric => metric.metricKey.toLowerCase().includes('score'));
};

const initialCellFor = (snapshot: PushTransitionSnapshot): {
  baselineState: string;
  candidateState: string;
} => {
  const preferred = snapshot.cells.find(cell => (
    cell.count > 0
    && pushTransitionDirection(
      cell.baselineState,
      cell.candidateState,
      snapshot.categories,
    ) === 'improved'
  )) ?? snapshot.cells.find(cell => (
    cell.count > 0
    && pushTransitionDirection(
      cell.baselineState,
      cell.candidateState,
      snapshot.categories,
    ) === 'regressed'
  )) ?? [...snapshot.cells].sort((left, right) => right.count - left.count)[0];
  return {
    baselineState: preferred?.baselineState ?? snapshot.categories[0]!.id,
    candidateState: preferred?.candidateState ?? snapshot.categories[0]!.id,
  };
};

const RunCombobox = ({
  id,
  label,
  value,
  runs,
  disabled = false,
  excludedRunId,
  onChange,
}: RunComboboxProps) => {
  const listboxId = useId().replace(/:/g, '');
  const selectedRun = runs.find(run => run.runId === value) ?? null;
  const selectedLabel = selectedRun ? runLabel(selectedRun) : '';
  const [query, setQuery] = useState(selectedLabel);
  const [open, setOpen] = useState(false);
  const openRef = useRef(false);
  const [activeIndex, setActiveIndex] = useState(0);

  const setListOpen = (nextOpen: boolean) => {
    openRef.current = nextOpen;
    setOpen(nextOpen);
  };

  useEffect(() => {
    if (!open) setQuery(selectedLabel);
  }, [open, selectedLabel]);

  const availableRuns = useMemo(() => runs.filter(run => (
    run.runId !== excludedRunId
  )), [excludedRunId, runs]);
  const normalizedQuery = query.trim().toLocaleLowerCase('ru-RU');
  const filteredRuns = useMemo(() => {
    if (!normalizedQuery
      || normalizedQuery === selectedLabel.toLocaleLowerCase('ru-RU')) {
      return availableRuns;
    }
    return availableRuns.filter(run => (
      runLabel(run).toLocaleLowerCase('ru-RU').includes(normalizedQuery)
      || run.runId.toLocaleLowerCase('ru-RU').includes(normalizedQuery)
    ));
  }, [availableRuns, normalizedQuery, selectedLabel]);

  useEffect(() => setActiveIndex(0), [normalizedQuery]);

  const commit = (run: PushEvaluationHistoryItem) => {
    onChange(run.runId);
    setQuery(runLabel(run));
    setListOpen(false);
  };

  const handleKeyDown = (event: KeyboardEvent<HTMLInputElement>) => {
    if (event.key === 'ArrowDown') {
      event.preventDefault();
      if (!openRef.current) {
        setListOpen(true);
        setActiveIndex(0);
      } else {
        setActiveIndex(index => filteredRuns.length === 0
          ? 0
          : Math.min(filteredRuns.length - 1, index + 1));
      }
    } else if (event.key === 'ArrowUp') {
      event.preventDefault();
      if (!openRef.current) {
        setListOpen(true);
        setActiveIndex(Math.max(0, filteredRuns.length - 1));
      } else {
        setActiveIndex(index => Math.max(0, index - 1));
      }
    } else if (event.key === 'Enter' && open && filteredRuns[activeIndex]) {
      event.preventDefault();
      commit(filteredRuns[activeIndex]);
    } else if (event.key === 'Escape') {
      event.preventDefault();
      setListOpen(false);
      setQuery(selectedLabel);
    }
  };

  return (
    <div
      className={styles.runCombobox}
      onBlur={(event) => {
        if (!event.currentTarget.contains(event.relatedTarget as Node | null)) {
          setListOpen(false);
          setQuery(selectedLabel);
        }
      }}
    >
      <label htmlFor={id}>{label}</label>
      <div className={styles.comboboxFrame} data-open={open || undefined}>
        <Search aria-hidden="true" />
        <input
          id={id}
          type="text"
          role="combobox"
          aria-autocomplete="list"
          aria-controls={listboxId}
          aria-expanded={open}
          aria-activedescendant={open && filteredRuns[activeIndex]
            ? `${listboxId}-${activeIndex}` : undefined}
          value={query}
          placeholder="Поиск по файлу, дате, score или UUID"
          disabled={disabled}
          onFocus={(event) => {
            setListOpen(true);
            event.currentTarget.select();
          }}
          onClick={() => setListOpen(true)}
          onChange={(event) => {
            setQuery(event.currentTarget.value);
            setListOpen(true);
          }}
          onKeyDown={handleKeyDown}
        />
        <PushSemanticButton
          type="button"
          className={styles.comboboxToggle}
          disabled={disabled}
          aria-label={open ? 'Закрыть список запусков' : 'Открыть список запусков'}
          onClick={() => {
            const nextOpen = !openRef.current;
            setListOpen(nextOpen);
            if (nextOpen) setQuery('');
          }}
        >
          <ChevronDown aria-hidden="true" />
        </PushSemanticButton>
      </div>
      <small>{selectedRun ? selectedRun.runId : 'Выберите завершённый full batch audit'}</small>
      {open && !disabled && (
        <div id={listboxId} className={styles.runListbox} role="listbox">
          {filteredRuns.length === 0 ? (
            <div className={styles.noRunOption}>Совпадений не найдено</div>
          ) : filteredRuns.map((run, index) => (
            <PushSemanticButton
              key={run.runId}
              id={`${listboxId}-${index}`}
              type="button"
              role="option"
              aria-selected={run.runId === value}
              data-active={activeIndex === index || undefined}
              onMouseDown={event => event.preventDefault()}
              onMouseEnter={() => setActiveIndex(index)}
              onClick={() => commit(run)}
            >
              <span className={styles.runOptionMain}>
                <strong>{runShortLabel(run)}</strong>
                <span>{formatDateTime(runOccurredAt(run))}</span>
              </span>
              <span className={styles.runOptionFacts}>
                <b>{formatScore(run.totalScore)}</b>
                <em data-verdict={run.verdict ?? 'UNKNOWN'}>{run.verdict ?? '—'}</em>
                {run.runId === value && <Check aria-hidden="true" />}
              </span>
            </PushSemanticButton>
          ))}
        </div>
      )}
    </div>
  );
};

const RunSummaryCard = ({
  label,
  run,
  trend,
}: {
  label: string;
  run: PushEvaluationHistoryItem | undefined;
  trend: PushTrendPoint | undefined;
}) => (
  <article className={styles.runSummaryCard}>
    <header>
      <span>{label}</span>
      <PushStatusBadge tone={verdictTone(run?.verdict)}>
        {run?.verdict ?? '—'}
      </PushStatusBadge>
    </header>
    <strong>{run ? runShortLabel(run) : 'Запуск не выбран'}</strong>
    <dl>
      <div><dt>Score</dt><dd>{formatScore(run?.totalScore)}</dd></div>
      <div><dt>Строк</dt><dd>{run?.totalRows ?? '—'}</dd></div>
      <div><dt>Проверок</dt><dd>{run?.totalChecks ?? '—'}</dd></div>
      <div><dt>Segment</dt><dd>{trend?.segment ?? '—'}</dd></div>
    </dl>
    <small>{run ? formatDateTime(runOccurredAt(run)) : '—'}</small>
  </article>
);

const CompatibilityRail = ({
  loading,
  compatible,
  compare,
  facts,
  relevantMetric,
}: {
  loading: boolean;
  compatible: boolean;
  compare: PushCompareResponse | undefined;
  facts: CompatibilityFact[];
  relevantMetric: PushMetricComparison | undefined;
}) => (
  <section
    className={styles.compatibilityRail}
    data-status={loading ? 'loading' : compatible ? 'compatible' : 'different'}
    aria-live="polite"
  >
    <div className={styles.compatibilityLead}>
      {loading ? <PushSpinner size="small" />
        : compatible ? <ShieldCheck aria-hidden="true" />
          : <TriangleAlert aria-hidden="true" />}
      <div>
        <strong>{loading ? 'ПРОВЕРЯЕМ ПАРУ'
          : compatible ? 'COMPATIBLE' : 'DIFFERENT / INCOMPATIBLE'}</strong>
        <span>{loading ? 'Сначала выполняется server compare'
          : compatible
            ? 'Матрица разрешена для выбранного среза'
            : 'Матрица и signed delta скрыты'}</span>
      </div>
    </div>
    <div className={styles.compatibilityFacts}>
      {facts.map(fact => (
        <span key={fact.label} data-ok={fact.ok}>
          {fact.ok ? <Check aria-hidden="true" /> : <X aria-hidden="true" />}
          {fact.label}
        </span>
      ))}
      {!loading && facts.length === 0 && (
        <span data-ok={compatible}>
          <Info aria-hidden="true" />
          {compare?.populationCompatibilityStatus ?? 'Статус не получен'}
        </span>
      )}
    </div>
    <div className={styles.metricContract}>
      <span>Per-metric</span>
      <strong>{relevantMetric?.comparabilityStatus ?? 'не опубликован'}</strong>
      <small>{relevantMetric?.metricKey ?? 'pair-level contract'}</small>
    </div>
  </section>
);

const TransitionMatrix = ({
  snapshot,
  selected,
  onSelect,
}: {
  snapshot: PushTransitionSnapshot;
  selected: { baselineState: string; candidateState: string };
  onSelect: (baselineState: string, candidateState: string) => void;
}) => {
  const maxCount = Math.max(1, ...snapshot.cells.map(cell => cell.count));
  return (
    <section className={styles.matrixPanel} aria-labelledby="transition-matrix-title">
      <header className={styles.panelHeader}>
        <div>
          <h2 id="transition-matrix-title">{snapshot.title}</h2>
          <p>Строка — baseline, колонка — candidate. Проценты: от baseline / от matched.</p>
        </div>
        <div className={styles.directionLegend} aria-label="Легенда переходов">
          <span data-direction="improved"><ArrowUpRight aria-hidden="true" /> Улучшение</span>
          <span data-direction="stable"><ArrowRight aria-hidden="true" /> Стабильно</span>
          <span data-direction="regressed"><ArrowDownRight aria-hidden="true" /> Ухудшение</span>
        </div>
      </header>
      {snapshot.mode === 'score-bin' && (
        <div className={styles.binNote}>
          <Info aria-hidden="true" />
          Равные аналитические bins шкалы 0–1. Это не profile verdict policy и не пороги presentation hexagon.
        </div>
      )}
      {snapshot.mode === 'evaluator-outcome' && (
        <div className={styles.binNote}>
          <Info aria-hidden="true" />
          Здесь только row-result outcomes; evaluator-summary statuses в матрицу не входят.
        </div>
      )}
      <div className={styles.matrixScroller} tabIndex={0} aria-label="Прокручиваемая матрица переходов">
        <table
          className={styles.matrixTable}
          data-size={snapshot.categories.length > 4 ? 'wide' : 'standard'}
        >
          <caption>Матрица переходов из baseline в candidate</caption>
          <thead>
            <tr>
              <th className={styles.axisCorner} scope="col">
                <span>Baseline</span>
                <b>Candidate →</b>
              </th>
              {snapshot.categories.map(category => (
                <th key={category.id} scope="col" title={category.label}>
                  {category.shortLabel}
                </th>
              ))}
              <th className={styles.totalHeader} scope="col">Итого baseline</th>
            </tr>
          </thead>
          <tbody>
            {snapshot.categories.map(baselineCategory => (
              <tr key={baselineCategory.id}>
                <th scope="row" title={baselineCategory.label}>
                  {baselineCategory.shortLabel}
                </th>
                {snapshot.categories.map(candidateCategory => {
                  const cell = pushTransitionCell(
                    snapshot,
                    baselineCategory.id,
                    candidateCategory.id,
                  );
                  const count = cell?.count ?? 0;
                  const direction = pushTransitionDirection(
                    baselineCategory.id,
                    candidateCategory.id,
                    snapshot.categories,
                  );
                  const isSelected = selected.baselineState === baselineCategory.id
                    && selected.candidateState === candidateCategory.id;
                  const intensity = count === 0 ? 0 : 0.13 + (count / maxCount) * 0.42;
                  const cellStyle = {
                    '--cell-intensity': intensity.toFixed(3),
                  } as CSSProperties;
                  return (
                    <td key={candidateCategory.id}>
                      <PushSemanticButton
                        type="button"
                        className={styles.matrixCell}
                        style={cellStyle}
                        data-direction={direction}
                        aria-pressed={isSelected}
                        disabled={count === 0}
                        aria-label={`${baselineCategory.label} → ${candidateCategory.label}: `
                          + `${formatInteger(count)} ${snapshot.unitLabel}; `
                          + `${formatPercent((count / snapshot.baselinePopulation) * 100)} от baseline; `
                          + `${formatPercent((count / snapshot.matchedPopulation) * 100)} от matched; `
                          + directionLabel(direction)}
                        onClick={() => onSelect(baselineCategory.id, candidateCategory.id)}
                      >
                        <span className={styles.cellDirection}>
                          {directionIcon(direction)} {directionLabel(direction)}
                        </span>
                        <strong>{formatInteger(count)}</strong>
                        <span className={styles.cellPercentages}>
                          <span>{formatPercent((count / snapshot.baselinePopulation) * 100)}</span>
                          <span>{formatPercent((count / snapshot.matchedPopulation) * 100)}</span>
                        </span>
                      </PushSemanticButton>
                    </td>
                  );
                })}
                <td className={styles.rowTotal}>
                  <strong>{formatInteger(pushTransitionRowTotal(
                    snapshot,
                    baselineCategory.id,
                  ))}</strong>
                  <span>{formatPercent((pushTransitionRowTotal(
                    snapshot,
                    baselineCategory.id,
                  ) / snapshot.baselinePopulation) * 100)}</span>
                </td>
              </tr>
            ))}
          </tbody>
          <tfoot>
            <tr>
              <th scope="row">Итого candidate</th>
              {snapshot.categories.map(category => (
                <td key={category.id}>
                  <strong>{formatInteger(pushTransitionColumnTotal(snapshot, category.id))}</strong>
                  <span>{formatPercent((pushTransitionColumnTotal(
                    snapshot,
                    category.id,
                  ) / snapshot.candidatePopulation) * 100)}</span>
                </td>
              ))}
              <td className={styles.grandTotal}>
                <strong>{formatInteger(snapshot.matchedPopulation)}</strong>
                <span>matched</span>
              </td>
            </tr>
          </tfoot>
        </table>
      </div>
      <div className={styles.matchingStates} aria-label="Состояния сопоставления строк">
        <article data-state="baseline-only">
          <span>Только в baseline</span>
          <strong>{formatInteger(snapshot.onlyBaseline)}</strong>
          <small>Нет candidate revision</small>
        </article>
        <article data-state="candidate-only">
          <span>Только в candidate</span>
          <strong>{formatInteger(snapshot.onlyCandidate)}</strong>
          <small>Новая stable row lineage</small>
        </article>
        <article data-state="unmatched">
          <span>Не сопоставлено</span>
          <strong>{formatInteger(snapshot.unmatched)}</strong>
          <small>Server matcher не подтвердил пару</small>
        </article>
      </div>
    </section>
  );
};

const ImpactRail = ({ snapshot }: { snapshot: PushTransitionSnapshot }) => {
  const impact = pushTransitionImpact(snapshot);
  const maximum = Math.max(1, impact.improved, impact.stable, impact.regressed);
  return (
    <aside className={styles.impactRail} aria-labelledby="transition-impact-title">
      <header>
        <div>
          <h2 id="transition-impact-title">Изменение пары</h2>
          <p>Демонстрационный row-lineage read model</p>
        </div>
        <PushStatusBadge tone={impact.net > 0 ? 'success'
          : impact.net < 0 ? 'danger' : 'neutral'}>
          net {formatSigned(impact.net)}
        </PushStatusBadge>
      </header>
      <div className={styles.impactBars}>
        {([
          ['improved', 'Улучшилось', impact.improved],
          ['stable', 'Без изменения', impact.stable],
          ['regressed', 'Ухудшилось', impact.regressed],
        ] as const).map(([direction, label, value]) => (
          <div key={direction} data-direction={direction}>
            <span><b>{label}</b><strong>{formatInteger(value)}</strong></span>
            <i style={{ '--bar-share': `${(value / maximum) * 100}%` } as CSSProperties} />
          </div>
        ))}
      </div>
      <dl className={styles.impactLedger}>
        <div>
          <dt>
            Resolved REVIEW / BLOCK
            <small>Проблемное состояние стало менее строгим</small>
          </dt>
          <dd data-tone="positive">{formatInteger(impact.resolvedProblems)}</dd>
        </div>
        <div>
          <dt>
            Newly regressed
            <small>Candidate перешёл в более строгий state</small>
          </dt>
          <dd data-tone={impact.regressed > 0 ? 'negative' : 'neutral'}>
            {formatInteger(impact.regressed)}
          </dd>
        </div>
        <div>
          <dt>
            Unchanged problem rows
            <small>Проблема сохранилась в обеих ревизиях</small>
          </dt>
          <dd>{formatInteger(impact.unchangedProblems)}</dd>
        </div>
        <div>
          <dt>
            Coverage change
            <small>{formatPercent(snapshot.coverageBaseline)} → {formatPercent(snapshot.coverageCandidate)}</small>
          </dt>
          <dd data-tone="positive">{formatSigned(impact.coverageDelta, ' п.п.')}</dd>
        </div>
        <div>
          <dt>
            Hard gates
            <small>{impact.hardGateDelta === 0 ? 'Состав не изменился'
              : impact.hardGateDelta < 0 ? 'Один gate снят' : 'Появился новый gate'}</small>
          </dt>
          <dd data-tone={impact.hardGateDelta < 0 ? 'positive'
            : impact.hardGateDelta > 0 ? 'negative' : 'neutral'}>
            {snapshot.baselineHardGates} → {snapshot.candidateHardGates}
          </dd>
        </div>
      </dl>
      <div className={styles.lineageRule}>
        <ShieldCheck aria-hidden="true" />
        <p><strong>Только server-owned lineage.</strong> Номер строки, позиция и похожесть текста не используются для matching.</p>
      </div>
    </aside>
  );
};

const IncompatibleView = ({
  baselineRun,
  candidateRun,
  baselineTrend,
  candidateTrend,
  facts,
}: {
  baselineRun: PushEvaluationHistoryItem | undefined;
  candidateRun: PushEvaluationHistoryItem | undefined;
  baselineTrend: PushTrendPoint | undefined;
  candidateTrend: PushTrendPoint | undefined;
  facts: CompatibilityFact[];
}) => (
  <section className={styles.incompatiblePanel} aria-labelledby="incompatible-title">
    <header>
      <TriangleAlert aria-hidden="true" />
      <div>
        <h2 id="incompatible-title">Переходы для этой пары не рассчитываются</h2>
        <p>Показываем только независимые snapshots. Signed delta и transition matrix намеренно отсутствуют.</p>
      </div>
    </header>
    <div className={styles.sideBySideRuns}>
      <RunSummaryCard label="Baseline snapshot" run={baselineRun} trend={baselineTrend} />
      <RunSummaryCard label="Candidate snapshot" run={candidateRun} trend={candidateTrend} />
    </div>
    <div className={styles.incompatibleReasons}>
      <h3>Почему сравнение остановлено</h3>
      {facts.filter(fact => !fact.ok).map(fact => (
        <span key={fact.label}><X aria-hidden="true" /> {fact.label}</span>
      ))}
      {facts.every(fact => fact.ok) && (
        <span><Info aria-hidden="true" /> Сервер не опубликовал совместимый metric contract.</span>
      )}
    </div>
  </section>
);

const MatchedRowsPanel = ({
  snapshot,
  selectedCell,
  rows,
  selectedRowId,
  onSelectRow,
}: {
  snapshot: PushTransitionSnapshot;
  selectedCell: { baselineState: string; candidateState: string };
  rows: PushTransitionMatchedRow[];
  selectedRowId: string | null;
  onSelectRow: (rowId: string) => void;
}) => {
  const count = pushTransitionCell(
    snapshot,
    selectedCell.baselineState,
    selectedCell.candidateState,
  )?.count ?? 0;
  const direction = pushTransitionDirection(
    selectedCell.baselineState,
    selectedCell.candidateState,
    snapshot.categories,
  );
  return (
    <section className={styles.rowsPanel} aria-labelledby="matched-rows-title">
      <header className={styles.panelHeader}>
        <div>
          <h2 id="matched-rows-title">
            {selectedCell.baselineState} → {selectedCell.candidateState}
          </h2>
          <p>{formatInteger(count)} {snapshot.unitLabel} · показано {rows.length} · {directionLabel(direction)}</p>
        </div>
        <PushStatusBadge tone={direction === 'improved' ? 'success'
          : direction === 'regressed' ? 'danger' : 'neutral'}>
          {directionIcon(direction)} {directionLabel(direction)}
        </PushStatusBadge>
      </header>
      {rows.length === 0 ? (
        <div className={styles.rowsEmpty}>
          <Rows3 aria-hidden="true" />
          <span>В выбранной ячейке нет matched rows.</span>
        </div>
      ) : (
        <div className={styles.rowsTableScroller}>
          <table className={styles.rowsTable}>
            <thead>
              <tr>
                <th scope="col">Stable row ID / push</th>
                <th scope="col">Baseline</th>
                <th scope="col">Candidate</th>
                <th scope="col">Причина перехода</th>
                <th scope="col">Evaluator breakdown</th>
              </tr>
            </thead>
            <tbody>
              {rows.map(row => (
                <tr
                  key={row.stableRowId}
                  data-selected={row.stableRowId === selectedRowId || undefined}
                >
                  <td>
                    <PushSemanticButton type="button" onClick={() => onSelectRow(row.stableRowId)}>
                      <code>{row.stableRowId}</code>
                      <span>{row.pushText}</span>
                    </PushSemanticButton>
                  </td>
                  <td>
                    <strong>{formatScore(row.baselineScore)}</strong>
                    <PushStatusBadge tone={verdictTone(row.baselineSystemVerdict)}>
                      {row.baselineState}
                    </PushStatusBadge>
                  </td>
                  <td>
                    <strong>{formatScore(row.candidateScore)}</strong>
                    <PushStatusBadge tone={verdictTone(row.candidateSystemVerdict)}>
                      {row.candidateState}
                    </PushStatusBadge>
                  </td>
                  <td>{row.reason}</td>
                  <td>
                    {row.evaluatorBreakdown.slice(0, 2).map(item => (
                      <span key={item.evaluator}>
                        <b>{item.evaluator}</b>
                        {item.baseline} → {item.candidate}
                      </span>
                    ))}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
};

const EvidencePanel = ({
  row,
  loading,
  evidence,
  onOpenAudit,
}: {
  row: PushTransitionMatchedRow | null;
  loading: boolean;
  evidence: ReturnType<typeof buildPushTransitionEvidence> | undefined;
  onOpenAudit: () => void;
}) => (
  <aside className={styles.evidencePanel} aria-labelledby="transition-evidence-title">
    <header>
      <div>
        <h2 id="transition-evidence-title">Structured evidence</h2>
        <p>{row ? row.stableRowId : 'Выберите строку в таблице'}</p>
      </div>
      <PushButton
        appearance="transparent"
        icon={<ExternalLink aria-hidden="true" />}
        disabled={!row}
        onClick={onOpenAudit}
      >
        Открыть audit
      </PushButton>
    </header>
    {!row ? (
      <div className={styles.evidenceEmpty}>
        <TableProperties aria-hidden="true" />
        <strong>Evidence ещё не загружен</strong>
        <span>Запрос начнётся только после выбора stable row.</span>
      </div>
    ) : loading ? (
      <div className={styles.evidenceLoading}>
        <PushSpinner size="small" />
        <span>Загружаем structured evidence…</span>
      </div>
    ) : evidence ? (
      <>
        <div className={styles.immutableNotice}>
          <Info aria-hidden="true" />
          <p>System score immutable. Effective verdict отражает review отдельно и не переписывает исходный расчёт.</p>
        </div>
        <p className={styles.evidenceSummary}>{evidence.summary}</p>
        <div className={styles.evidenceCards}>
          {evidence.cards.map(card => (
            <article key={card.label}>
              <h3>{card.label}</h3>
              <dl>
                <div><dt>Baseline</dt><dd>{card.baseline}</dd></div>
                <div><dt>Candidate</dt><dd>{card.candidate}</dd></div>
              </dl>
            </article>
          ))}
        </div>
      </>
    ) : (
      <div className={styles.evidenceEmpty}>
        <CircleAlert aria-hidden="true" />
        <strong>Evidence недоступен</strong>
      </div>
    )}
  </aside>
);

const metricDeltaValue = (metric: PushMetricComparison | undefined): number | null => {
  if (typeof metric?.delta === 'number' && Number.isFinite(metric.delta)) return metric.delta;
  if (typeof metric?.delta === 'string') {
    const parsed = Number(metric.delta);
    return Number.isFinite(parsed) ? parsed : null;
  }
  return null;
};

const TransitionPairLedger = ({
  baselineRun,
  candidateRun,
  metric,
  compatible,
  pairing,
  snapshot,
}: {
  baselineRun: PushEvaluationHistoryItem | undefined;
  candidateRun: PushEvaluationHistoryItem | undefined;
  metric: PushMetricComparison | undefined;
  compatible: boolean;
  pairing: boolean;
  snapshot: PushTransitionSnapshot;
}) => {
  const delta = compatible ? metricDeltaValue(metric) : null;
  const impact = pushTransitionImpact(snapshot);
  return (
    <section className={styles.pairLedger} aria-label="Сводка выбранной пары">
      <div className={styles.ledgerRun} data-run-role="baseline">
        <span>Baseline</span>
        <strong>{baselineRun ? formatScore(baselineRun.totalScore) : '—'}</strong>
        <div>
          <PushStatusBadge tone={verdictTone(baselineRun?.verdict)}>
            {baselineRun?.verdict ?? 'не выбран'}
          </PushStatusBadge>
          <small>{baselineRun ? `${baselineRun.totalRows.toLocaleString('ru-RU')} строк` : 'подбираем run'}</small>
        </div>
      </div>
      <div
        className={styles.ledgerDelta}
        role="group"
        aria-label="Изменение candidate относительно baseline"
      >
        <span>Δ candidate − baseline</span>
        <strong data-tone={delta === null ? 'neutral' : delta > 0 ? 'up' : delta < 0 ? 'down' : 'stable'}>
          {delta === null ? '—' : formatSigned(delta, ' п.п.')}
        </strong>
        <small>{metric?.metricKey ?? 'ожидаем compare API'}</small>
      </div>
      <div className={styles.ledgerRun} data-run-role="candidate">
        <span>Candidate</span>
        <strong>{candidateRun ? formatScore(candidateRun.totalScore) : '—'}</strong>
        <div>
          <PushStatusBadge tone={verdictTone(candidateRun?.verdict)}>
            {candidateRun?.verdict ?? 'не выбран'}
          </PushStatusBadge>
          <small>{candidateRun ? `${candidateRun.totalRows.toLocaleString('ru-RU')} строк` : 'подбираем run'}</small>
        </div>
      </div>
      <dl className={styles.ledgerDecision}>
        <div>
          <dt>Pair verdict</dt>
          <dd data-tone={pairing ? 'pending' : compatible ? 'success' : 'warning'}>
            {pairing ? 'ПОДБОР' : compatible ? 'COMPATIBLE' : 'НЕ ДОПУЩЕНА'}
          </dd>
        </div>
        <div>
          <dt>Matched</dt>
          <dd>{compatible ? snapshot.matchedPopulation.toLocaleString('ru-RU') : '—'}</dd>
        </div>
        <div>
          <dt>Net transition</dt>
          <dd data-tone={compatible && impact.net > 0 ? 'success' : compatible && impact.net < 0 ? 'danger' : undefined}>
            {compatible ? formatSigned(impact.net) : '—'}
          </dd>
        </div>
      </dl>
    </section>
  );
};

type TransitionTrendSeries = {
  metric: TransitionTrendMetric;
  points: readonly PushTrendPoint[];
  pending: boolean;
  error: boolean;
};

const TransitionTrendChart = ({
  series,
  runs,
  baselineRunId,
  candidateRunId,
  segmentByRun,
}: {
  series: TransitionTrendSeries;
  runs: readonly PushEvaluationHistoryItem[];
  baselineRunId: string | null;
  candidateRunId: string | null;
  segmentByRun: ReadonlyMap<string, string>;
}) => {
  const pointByRun = new Map(series.points.map(point => [point.runId, point]));
  const plotted = runs.map((run, index) => ({
    run,
    index,
    value: trendMetricValue(pointByRun.get(run.runId), series.metric),
  }));
  const availableValues = plotted.flatMap(point => point.value === null ? [] : [point.value]);
  const rawMinimum = availableValues.length > 0 ? Math.min(...availableValues) : 0;
  const rawMaximum = availableValues.length > 0 ? Math.max(...availableValues) : 1;
  const rawRange = Math.max(0.01, rawMaximum - rawMinimum);
  const padding = Math.max(
    series.metric.kind === 'rate' ? 0.35 : 0.5,
    rawRange * 0.18,
  );
  const minimum = series.metric.kind === 'rate'
    ? Math.max(0, rawMinimum - padding)
    : Math.max(0, rawMinimum - padding);
  const maximum = series.metric.kind === 'rate'
    ? Math.min(100, Math.max(minimum + 0.01, rawMaximum + padding))
    : Math.max(minimum + 0.01, rawMaximum + padding);
  const plotLeft = 42;
  const plotRight = TREND_CHART_WIDTH - 12;
  const plotTop = 8;
  const plotBottom = TREND_CHART_HEIGHT - 8;
  const xAt = (index: number): number => runs.length <= 1
    ? (plotLeft + plotRight) / 2
    : plotLeft + (index / (runs.length - 1)) * (plotRight - plotLeft);
  const yAt = (value: number): number => plotBottom
    - ((value - minimum) / (maximum - minimum)) * (plotBottom - plotTop);

  const pathSegments: string[] = [];
  let currentPath = '';
  plotted.forEach((point) => {
    if (point.value === null) {
      if (currentPath) pathSegments.push(currentPath);
      currentPath = '';
      return;
    }
    currentPath += `${currentPath ? ' L' : 'M'} ${xAt(point.index).toFixed(2)} ${yAt(point.value).toFixed(2)}`;
  });
  if (currentPath) pathSegments.push(currentPath);

  const candidateValue = plotted.find(point => point.run.runId === candidateRunId)?.value
    ?? [...plotted].reverse().find(point => point.value !== null)?.value
    ?? null;
  const candidateIndex = plotted.findIndex(point => point.run.runId === candidateRunId);
  const baselineIndex = plotted.findIndex(point => point.run.runId === baselineRunId);
  const ariaSummary = plotted.map(point => (
    `R${String(point.index + 1).padStart(2, '0')} ${formatTrendMetric(point.value, series.metric)}`
  )).join('; ');

  return (
    <article className={styles.trendCard} data-status={series.error ? 'error' : series.pending ? 'pending' : 'ready'}>
      <header>
        <div>
          <h3>{series.metric.label}</h3>
          <p>{series.metric.description}</p>
        </div>
        <strong>{formatTrendMetric(candidateValue, series.metric)}</strong>
      </header>
      <div className={styles.trendChartScroller} tabIndex={0} aria-label={`${series.metric.label}: прокручиваемый график`}>
        <div className={styles.trendChartCanvas}>
          <svg
            viewBox={`0 0 ${TREND_CHART_WIDTH} ${TREND_CHART_HEIGHT}`}
            role="img"
            aria-label={`${series.metric.label}. ${ariaSummary}`}
          >
            <title>{series.metric.label}</title>
            <desc>Baseline отмечен B, candidate отмечен C. {ariaSummary}</desc>
            {[maximum, (minimum + maximum) / 2, minimum].map((tick, index) => {
              const y = plotTop + index * ((plotBottom - plotTop) / 2);
              return (
                <g key={tick}>
                  <line className={styles.trendGridLine} x1={plotLeft} x2={plotRight} y1={y} y2={y} />
                  <text className={styles.trendAxisLabel} x={2} y={y + 3}>
                    {series.metric.kind === 'rate'
                      ? `${new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 1 }).format(tick)}%`
                      : new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 1 }).format(tick)}
                  </text>
                </g>
              );
            })}
            {plotted.slice(1).map((point) => {
              const previousSegment = segmentByRun.get(plotted[point.index - 1]!.run.runId);
              const currentSegment = segmentByRun.get(point.run.runId);
              if (!currentSegment || currentSegment === previousSegment) return null;
              return (
                <line
                  key={`segment-${point.run.runId}`}
                  className={styles.trendSegmentLine}
                  x1={xAt(point.index)}
                  x2={xAt(point.index)}
                  y1={plotTop}
                  y2={plotBottom}
                />
              );
            })}
            {baselineIndex >= 0 && (
              <line
                className={styles.trendSelectionLine}
                data-role="baseline"
                x1={xAt(baselineIndex)}
                x2={xAt(baselineIndex)}
                y1={plotTop}
                y2={plotBottom}
              />
            )}
            {candidateIndex >= 0 && (
              <line
                className={styles.trendSelectionLine}
                data-role="candidate"
                x1={xAt(candidateIndex)}
                x2={xAt(candidateIndex)}
                y1={plotTop}
                y2={plotBottom}
              />
            )}
            {pathSegments.map((path, index) => (
              <path key={path} className={styles.trendPath} d={path} data-path-index={index} />
            ))}
            {plotted.map(point => point.value === null ? null : (
              <circle
                key={point.run.runId}
                className={styles.trendPoint}
                data-role={point.run.runId === baselineRunId ? 'baseline'
                  : point.run.runId === candidateRunId ? 'candidate' : undefined}
                cx={xAt(point.index)}
                cy={yAt(point.value)}
                r={point.run.runId === baselineRunId || point.run.runId === candidateRunId ? 4.2 : 2.8}
              >
                <title>
                  R{String(point.index + 1).padStart(2, '0')} · {formatDateTime(runOccurredAt(point.run))} · {formatTrendMetric(point.value, series.metric)}
                </title>
              </circle>
            ))}
          </svg>
          {series.pending && availableValues.length === 0 && (
            <div className={styles.trendChartState}><PushSpinner size="small" /> Загружаем metric trend…</div>
          )}
          {series.error && availableValues.length === 0 && (
            <div className={styles.trendChartState} data-tone="error">Метрика недоступна</div>
          )}
          {!series.pending && !series.error && availableValues.length === 0 && (
            <div className={styles.trendChartState}>Нет доступных значений</div>
          )}
          <div
            className={styles.trendRunAxis}
            style={{ '--trend-run-count': Math.max(1, runs.length) } as CSSProperties}
            aria-hidden="true"
          >
            {runs.map((run, index) => {
              const role = run.runId === baselineRunId ? 'baseline'
                : run.runId === candidateRunId ? 'candidate' : undefined;
              return (
                <span key={run.runId} data-role={role}>
                  <b>R{String(index + 1).padStart(2, '0')}</b>
                  {role && <i>{role === 'baseline' ? 'B' : 'C'}</i>}
                </span>
              );
            })}
          </div>
        </div>
      </div>
    </article>
  );
};

const TransitionTrendBoard = ({
  series,
  runs,
  baselineRunId,
  candidateRunId,
  segmentByRun,
}: {
  series: readonly TransitionTrendSeries[];
  runs: readonly PushEvaluationHistoryItem[];
  baselineRunId: string | null;
  candidateRunId: string | null;
  segmentByRun: ReadonlyMap<string, string>;
}) => {
  const availableCount = series.filter(item => item.points.length > 0 && !item.error).length;
  return (
    <section className={styles.trendBoard} aria-labelledby="transition-trends-title">
      <header className={styles.analyticsSectionHeader}>
        <div>
          <h2 id="transition-trends-title">Тренды по прогонам</h2>
          <p>{runs.length} full batch audits · выбранная пара синхронизирована на всех графиках</p>
        </div>
        <div className={styles.analyticsHeaderMeta}>
          <span><b>B</b> baseline</span>
          <span data-role="candidate"><b>C</b> candidate</span>
          <small>{availableCount}/{series.length} metric trends</small>
        </div>
      </header>
      <div className={styles.trendGrid}>
        {series.map(item => (
          <TransitionTrendChart
            key={item.metric.key}
            series={item}
            runs={runs}
            baselineRunId={baselineRunId}
            candidateRunId={candidateRunId}
            segmentByRun={segmentByRun}
          />
        ))}
      </div>
    </section>
  );
};

const heatmapTone = (value: number | null): string => {
  const normalized = groupScorePercent(value);
  if (normalized === null) return 'missing';
  if (normalized >= 95) return 'excellent';
  if (normalized >= 88) return 'healthy';
  if (normalized >= 78) return 'watch';
  return 'risk';
};

const averageGroupScore = (lane: PushDynamicsLane): number | null => {
  const values = lane.points.flatMap(point => finite(point.score) ? [point.score] : []);
  return values.length > 0
    ? values.reduce((total, value) => total + value, 0) / values.length
    : null;
};

const TransitionGroupHeatmap = ({
  runs,
  lanes,
  baselineRunId,
  candidateRunId,
  segmentByRun,
  pending,
  availableSummaries,
}: {
  runs: readonly PushEvaluationHistoryItem[];
  lanes: readonly PushDynamicsLane[];
  baselineRunId: string | null;
  candidateRunId: string | null;
  segmentByRun: ReadonlyMap<string, string>;
  pending: boolean;
  availableSummaries: number;
}) => {
  const baselineIndex = runs.findIndex(run => run.runId === baselineRunId);
  const candidateIndex = runs.findIndex(run => run.runId === candidateRunId);
  return (
    <section className={styles.groupHeatmapPanel} aria-labelledby="transition-group-heatmap-title">
      <header className={styles.analyticsSectionHeader}>
        <div>
          <h2 id="transition-group-heatmap-title">UI-макрогруппа × run</h2>
          <p>Средняя evaluator score · отдельные snapshots, без подмены отсутствующих значений нулём</p>
        </div>
        <div className={styles.heatmapLegend} aria-label="Легенда heatmap">
          <span data-tone="risk">Ниже</span>
          <span data-tone="watch">Наблюдать</span>
          <span data-tone="excellent">Выше</span>
          <small>{pending ? 'загрузка…' : `${availableSummaries}/${runs.length} summaries`}</small>
        </div>
      </header>
      <div className={styles.groupHeatmapScroller} tabIndex={0} aria-label="Прокручиваемая heatmap UI-макрогрупп по прогонам">
        <table
          className={styles.groupHeatmapTable}
          style={{ '--heatmap-run-count': Math.max(1, runs.length) } as CSSProperties}
        >
          <caption>Средняя оценка evaluators для каждой UI-макрогруппы и запуска</caption>
          <thead>
            <tr>
              <th scope="col">UI-макрогруппа</th>
              {runs.map((run, index) => {
                const role = run.runId === baselineRunId ? 'baseline'
                  : run.runId === candidateRunId ? 'candidate' : undefined;
                const previousSegment = index > 0 ? segmentByRun.get(runs[index - 1]!.runId) : null;
                const segment = segmentByRun.get(run.runId);
                return (
                  <th
                    key={run.runId}
                    scope="col"
                    data-role={role}
                    data-segment-start={index > 0 && segment !== previousSegment ? 'true' : undefined}
                    title={`${runLabel(run)} · segment ${segment ?? 'unknown'}`}
                  >
                    R{String(index + 1).padStart(2, '0')}
                    {role && <b>{role === 'baseline' ? 'B' : 'C'}</b>}
                  </th>
                );
              })}
              <th scope="col">avg</th>
              <th scope="col">Δ C−B</th>
            </tr>
          </thead>
          <tbody>
            {lanes.map((lane) => {
              const baselineScore = baselineIndex >= 0 ? lane.points[baselineIndex]?.score ?? null : null;
              const candidateScore = candidateIndex >= 0 ? lane.points[candidateIndex]?.score ?? null : null;
              const pairDelta = finite(baselineScore) && finite(candidateScore)
                ? (candidateScore - baselineScore) * 100
                : null;
              return (
                <tr key={lane.id}>
                  <th scope="row">{lane.label}</th>
                  {lane.points.map((point, index) => {
                    const run = runs[index];
                    const role = run?.runId === baselineRunId ? 'baseline'
                      : run?.runId === candidateRunId ? 'candidate' : undefined;
                    const previousSegment = index > 0 ? segmentByRun.get(runs[index - 1]!.runId) : null;
                    const segment = run ? segmentByRun.get(run.runId) : null;
                    return (
                      <td
                        key={point.runId}
                        data-tone={heatmapTone(point.score)}
                        data-role={role}
                        data-segment-start={index > 0 && segment !== previousSegment ? 'true' : undefined}
                        aria-label={`${lane.label}, R${String(index + 1).padStart(2, '0')}: ${formatScore(point.score)}`}
                      >
                        {formatScore(point.score)}
                      </td>
                    );
                  })}
                  <td className={styles.heatmapAverage}>{formatScore(averageGroupScore(lane))}</td>
                  <td
                    className={styles.heatmapDelta}
                    data-tone={pairDelta === null ? 'missing' : pairDelta > 0.01 ? 'up' : pairDelta < -0.01 ? 'down' : 'stable'}
                  >
                    {pairDelta === null ? '—' : formatSigned(pairDelta, ' п.п.')}
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
    </section>
  );
};

const RunContextTimeline = ({
  runs,
  baselineRunId,
  candidateRunId,
  segmentByRun,
}: {
  runs: readonly PushEvaluationHistoryItem[];
  baselineRunId: string | null;
  candidateRunId: string | null;
  segmentByRun: ReadonlyMap<string, string>;
}) => {
  const [expanded, setExpanded] = useState(false);

  return (
    <section
      className={styles.runTimeline}
      data-expanded={expanded || undefined}
      aria-labelledby="transition-run-context-title"
    >
      <header>
        <div>
          <h2 id="transition-run-context-title">Контекст прогонов</h2>
          <p>Score и server-owned segment · последние {runs.length} full batch audits</p>
        </div>
        <PushSemanticButton
          type="button"
          className={styles.runTimelineToggle}
          aria-expanded={expanded}
          aria-controls="transition-run-context-list"
          onClick={() => setExpanded(current => !current)}
        >
          {expanded ? 'Свернуть' : 'Показать'}
          <ChevronDown aria-hidden="true" />
        </PushSemanticButton>
      </header>
      <div
        id="transition-run-context-list"
        className={styles.runTimelineDetails}
        hidden={!expanded}
      >
        <div className={styles.runTimelineMeta}>
          <span>Усиленная граница отмечает смену server-owned segment.</span>
          <div className={styles.runTimelineLegend} aria-label="Легенда выбранной пары">
            <span data-role="baseline">B</span> baseline
            <span data-role="candidate">C</span> candidate
          </div>
        </div>
        <div className={styles.runTimelineScroller} tabIndex={0} aria-label="Лента завершённых прогонов">
          <ol style={{ '--run-count': Math.max(1, runs.length) } as CSSProperties}>
            {runs.map((run, index) => {
              const score = typeof run.totalScore === 'number' ? run.totalScore : 90;
              const scorePosition = `${Math.max(0, Math.min(1, (score - 90) / 10)) * 100}%`;
              const role = run.runId === baselineRunId ? 'baseline'
                : run.runId === candidateRunId ? 'candidate' : undefined;
              const previousSegment = index > 0 ? segmentByRun.get(runs[index - 1]!.runId) : null;
              const segment = segmentByRun.get(run.runId);
              return (
                <li
                  key={run.runId}
                  data-role={role}
                  data-segment-start={index > 0 && segment !== previousSegment ? 'true' : undefined}
                  style={{ '--score-position': scorePosition } as CSSProperties}
                >
                  <span className={styles.runIndex}>R{String(index + 1).padStart(2, '0')}</span>
                  <div className={styles.runScoreTrack} aria-hidden="true"><i /></div>
                  <strong>{formatScore(run.totalScore)}</strong>
                  <small>{run.totalRows.toLocaleString('ru-RU')} строк</small>
                  {role && <b aria-label={role === 'baseline' ? 'Выбранный baseline' : 'Выбранный candidate'}>{role === 'baseline' ? 'B' : 'C'}</b>}
                </li>
              );
            })}
          </ol>
        </div>
      </div>
    </section>
  );
};

export const PushQualityTransitionsWorkspace: React.FC = () => {
  const { pathname, search, replace, navigate } = useRouter();
  const queryClient = useQueryClient();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const initialPairWasExplicit = useRef((() => {
    const initialParams = new URLSearchParams(search);
    return Boolean(initialParams.get('baseline') && initialParams.get('candidate'));
  })()).current;
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const [projectId, setProjectId] = useState(requestedProjectId || storedProjectId || '');
  const [candidateRunId, setCandidateRunId] = useState<string | null>(
    () => new URLSearchParams(search).get('candidate'),
  );
  const [baselineRunId, setBaselineRunId] = useState<string | null>(
    () => new URLSearchParams(search).get('baseline'),
  );
  const [automaticPairing, setAutomaticPairing] = useState(!initialPairWasExplicit);
  const [mode, setMode] = useState<PushTransitionMode>(() => {
    const requested = new URLSearchParams(search).get('mode');
    return PUSH_TRANSITION_MODE_OPTIONS.some(option => option.id === requested)
      ? requested as PushTransitionMode : 'system-verdict';
  });
  const [uiGroup, setUiGroup] = useState('all');
  const [formulaGroup, setFormulaGroup] = useState('all');
  const [evaluator, setEvaluator] = useState('all');
  const [selectedCell, setSelectedCell] = useState({
    baselineState: 'REVIEW',
    candidateState: 'PASS',
  });
  const [selectedRowId, setSelectedRowId] = useState<string | null>(null);
  const [windowTo] = useState(() => new Date().toISOString());

  const replaceFilters = useCallback((changes: Record<string, string | null>) => {
    const params = new URLSearchParams(search);
    Object.entries(changes).forEach(([key, value]) => {
      if (value) params.set(key, value);
      else params.delete(key);
    });
    const query = params.toString();
    replace(`${pathname}${query ? `?${query}` : ''}${globalThis.location.hash}`);
  }, [pathname, replace, search]);

  const modeTabsRef = useRef<HTMLDivElement | null>(null);
  const activateMode = useCallback((nextMode: PushTransitionMode) => {
    setMode(nextMode);
    replaceFilters({ mode: nextMode });
  }, [replaceFilters]);

  const handleModeKeyDown = useCallback((
    event: KeyboardEvent<HTMLButtonElement>,
    currentIndex: number,
  ) => {
    const lastIndex = PUSH_TRANSITION_MODE_OPTIONS.length - 1;
    let nextIndex: number | null = null;
    if (event.key === 'ArrowRight' || event.key === 'ArrowDown') {
      nextIndex = currentIndex === lastIndex ? 0 : currentIndex + 1;
    } else if (event.key === 'ArrowLeft' || event.key === 'ArrowUp') {
      nextIndex = currentIndex === 0 ? lastIndex : currentIndex - 1;
    } else if (event.key === 'Home') {
      nextIndex = 0;
    } else if (event.key === 'End') {
      nextIndex = lastIndex;
    }
    if (nextIndex === null) return;
    event.preventDefault();
    const nextMode = PUSH_TRANSITION_MODE_OPTIONS[nextIndex]!.id;
    activateMode(nextMode);
    modeTabsRef.current
      ?.querySelectorAll<HTMLButtonElement>('[role="tab"]')
      .item(nextIndex)
      .focus();
  }, [activateMode]);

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
    if (next !== requestedProjectId) replaceFilters({ projectId: next });
  }, [
    projectId,
    projects.data,
    replaceFilters,
    requestedProjectId,
    setStoredProjectId,
    storedProjectId,
  ]);

  const dateWindow = useMemo(() => {
    const to = new Date(windowTo);
    const from = new Date(to);
    from.setUTCDate(from.getUTCDate() - WINDOW_DAYS);
    return { from: from.toISOString(), to: to.toISOString() };
  }, [windowTo]);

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
  const transitionTrendQueries = useQueries({
    queries: TRANSITION_TREND_METRICS.map(metric => ({
      queryKey: pushQualityKeys.trends(
        projectId,
        metric.key,
        dateWindow.from,
        dateWindow.to,
      ),
      queryFn: () => getPushMetricTrends(
        projectId,
        metric.key,
        dateWindow.from,
        dateWindow.to,
      ),
      enabled: Boolean(projectId),
      ...pushIdentityQuery,
    })),
  });

  const runs = useMemo(() => (history.data?.items ?? [])
    .filter(run => run.status === 'COMPLETED' && run.runType !== 'ROW_CORRECTION')
    .sort((left, right) => Date.parse(runOccurredAt(left)) - Date.parse(runOccurredAt(right)))
    .slice(-MAX_RUNS), [history.data?.items]);
  const segmentByRun = useMemo(() => new Map(
    (trend.data?.points ?? []).map(point => [point.runId, point.segment]),
  ), [trend.data?.points]);
  const trendPointByRun = useMemo(() => new Map(
    (trend.data?.points ?? []).map(point => [point.runId, point]),
  ), [trend.data?.points]);
  const transitionTrendSeries = TRANSITION_TREND_METRICS.map((metric, index): TransitionTrendSeries => ({
    metric,
    points: transitionTrendQueries[index]?.data?.points ?? [],
    pending: transitionTrendQueries[index]?.isPending ?? false,
    error: transitionTrendQueries[index]?.isError ?? false,
  }));
  const runSummaryQueries = useQueries({
    queries: runs.map(run => ({
      queryKey: pushQualityKeys.evaluatorResultsSummary(run.runId),
      queryFn: () => getPushEvaluatorResultsSummary(run.runId),
      ...pushIdentityQuery,
    })),
  });
  const summariesByRun = useMemo(() => new Map<string, PushEvaluatorResultSummary>(
    runSummaryQueries.flatMap((query, index) => query.data && query.isSuccess
      ? [[runs[index]!.runId, query.data] as const]
      : []),
  ), [runSummaryQueries, runs]);
  const groupHeatmapLanes = useMemo(() => buildUiGroupLanes(
    runs,
    summariesByRun,
    segmentByRun,
  ), [runs, segmentByRun, summariesByRun]);

  useEffect(() => {
    if (history.isPending || automaticPairing || (!baselineRunId && !candidateRunId)) return;
    const baselineValid = runs.some(run => run.runId === baselineRunId);
    const candidateValid = runs.some(run => run.runId === candidateRunId);
    if (baselineValid && candidateValid && baselineRunId !== candidateRunId) return;
    setBaselineRunId(null);
    setCandidateRunId(null);
    setAutomaticPairing(true);
    replaceFilters({ baseline: null, candidate: null });
  }, [
    automaticPairing,
    baselineRunId,
    candidateRunId,
    history.isPending,
    replaceFilters,
    runs,
  ]);

  const comparePair = useCallback((baseline: string, candidate: string) => (
    queryClient.fetchQuery({
      queryKey: pushQualityKeys.compare(projectId, baseline, candidate),
      queryFn: () => comparePushEvaluationRuns(projectId, baseline, candidate),
      gcTime: Infinity,
    })
  ), [projectId, queryClient]);

  const automaticPairCandidates = useMemo(() => pushTransitionPairCandidates(
    runs,
    segmentByRun,
  ), [runs, segmentByRun]);
  const automaticPair = useQuery({
    queryKey: [
      'push-quality',
      'transition-pair-recommendation',
      projectId,
      automaticPairCandidates,
    ],
    queryFn: () => resolvePushTransitionPair(automaticPairCandidates, comparePair),
    enabled: automaticPairing
      && Boolean(projectId)
      && !history.isPending
      && !trend.isPending
      && automaticPairCandidates.length > 0,
    ...pushIdentityQuery,
  });

  useEffect(() => {
    if (!automaticPairing || !automaticPair.data) return;
    const nextPair = automaticPair.data;
    setBaselineRunId(nextPair.baselineRunId);
    setCandidateRunId(nextPair.candidateRunId);
    setAutomaticPairing(false);
    replaceFilters({
      baseline: nextPair.baselineRunId,
      candidate: nextPair.candidateRunId,
    });
  }, [automaticPair.data, automaticPairing, replaceFilters]);

  const candidatePairCandidates = useMemo(() => pushTransitionPairCandidates(
    runs,
    segmentByRun,
    candidateRunId,
  ), [candidateRunId, runs, segmentByRun]);
  const confirmedPreviousPair = useQuery({
    queryKey: [
      'push-quality',
      'transition-candidate-recommendation',
      projectId,
      candidateRunId,
      candidatePairCandidates,
    ],
    queryFn: () => resolvePushTransitionPair(candidatePairCandidates, comparePair),
    enabled: !automaticPairing
      && Boolean(projectId && candidateRunId)
      && candidatePairCandidates.length > 0,
    ...pushIdentityQuery,
  });

  const baselineRun = runs.find(run => run.runId === baselineRunId);
  const candidateRun = runs.find(run => run.runId === candidateRunId);
  const baselineTrend = baselineRunId ? trendPointByRun.get(baselineRunId) : undefined;
  const candidateTrend = candidateRunId ? trendPointByRun.get(candidateRunId) : undefined;
  const pairReady = Boolean(projectId && baselineRun && candidateRun
    && baselineRun.runId !== candidateRun.runId);

  const compare = useQuery({
    queryKey: pushQualityKeys.compare(projectId, baselineRunId ?? '', candidateRunId ?? ''),
    queryFn: () => comparePushEvaluationRuns(projectId, baselineRunId!, candidateRunId!),
    enabled: pairReady,
    ...pushIdentityQuery,
  });
  const candidateSummary = useQuery({
    queryKey: pushQualityKeys.evaluatorResultsSummary(candidateRunId ?? ''),
    queryFn: () => getPushEvaluatorResultsSummary(candidateRunId!),
    enabled: Boolean(candidateRunId),
    ...pushIdentityQuery,
  });
  const candidateExplanation = useQuery({
    queryKey: pushQualityKeys.scoreExplanation(candidateRunId ?? ''),
    queryFn: () => getPushScoreExplanation(candidateRunId!),
    enabled: Boolean(candidateRunId),
    ...pushIdentityQuery,
  });

  const relevantMetric = relevantMetricForMode(compare.data, mode);
  const pairCompatible = compare.data?.populationCompatibilityStatus === 'COMPATIBLE'
    && relevantMetric?.comparabilityStatus === 'COMPARABLE';

  const compatibilityFacts = useMemo(() => {
    const facts: CompatibilityFact[] = [];
    if (compare.data) {
      facts.push({
        label: `population contract: ${compare.data.populationCompatibilityStatus}`,
        ok: compare.data.populationCompatibilityStatus === 'COMPATIBLE',
      });
      compare.data.populationReasons.forEach(reason => facts.push({
        label: reason.replaceAll('_', ' ').toLocaleLowerCase('ru-RU'),
        ok: false,
      }));
    }
    if (relevantMetric) {
      facts.push({
        label: `${relevantMetric.metricKey}: ${relevantMetric.comparabilityStatus}`,
        ok: relevantMetric.comparabilityStatus === 'COMPARABLE',
      });
    }
    return facts;
  }, [compare.data, relevantMetric]);

  const uiGroupOptions = useMemo(() => {
    const groups = new Map<string, string>();
    candidateSummary.data?.items.forEach(item => {
      const code = pushEvaluatorGroupCodeForFamily(item.familyCode);
      groups.set(code, pushEvaluatorGroupLabelForFamily(item.familyCode));
    });
    return Array.from(groups, ([value, label]) => ({ value, label }))
      .sort((left, right) => left.label.localeCompare(right.label, 'ru'));
  }, [candidateSummary.data?.items]);
  const formulaGroupOptions = useMemo(() => {
    const groups = new Map<string, string>();
    candidateExplanation.data?.numericScore?.groups.forEach(group => {
      groups.set(group.groupId, group.label);
    });
    candidateSummary.data?.items.forEach(item => {
      if (item.scoreGroupId && !groups.has(item.scoreGroupId)) {
        groups.set(item.scoreGroupId, item.scoreGroupId);
      }
    });
    return Array.from(groups, ([value, label]) => ({ value, label }))
      .sort((left, right) => left.label.localeCompare(right.label, 'ru'));
  }, [candidateExplanation.data?.numericScore?.groups, candidateSummary.data?.items]);
  const evaluatorOptions = useMemo(() => {
    const evaluators = new Map<string, string>();
    candidateSummary.data?.items.forEach(item => {
      evaluators.set(item.evaluatorCode, item.evaluatorName);
    });
    return Array.from(evaluators, ([value, label]) => ({ value, label }))
      .sort((left, right) => left.label.localeCompare(right.label, 'ru'));
  }, [candidateSummary.data?.items]);

  const snapshot = useMemo(() => buildPushTransitionSnapshot(mode, {
    uiGroup,
    formulaGroup,
    evaluator,
  }), [evaluator, formulaGroup, mode, uiGroup]);

  useEffect(() => {
    setSelectedCell(initialCellFor(snapshot));
    setSelectedRowId(null);
  }, [snapshot]);

  const selectedMatrixCell = pushTransitionCell(
    snapshot,
    selectedCell.baselineState,
    selectedCell.candidateState,
  );
  const matchedRows = useMemo(() => buildPushTransitionMatchedRows(
    snapshot,
    selectedMatrixCell,
  ), [selectedMatrixCell, snapshot]);
  const selectedRow = matchedRows.find(row => row.stableRowId === selectedRowId) ?? null;
  const evidence = useQuery({
    queryKey: ['push-quality', 'transition-evidence-demo', selectedRow?.stableRowId],
    queryFn: async () => {
      if (!selectedRow) throw new Error('Stable row не выбрана');
      return buildPushTransitionEvidence(selectedRow);
    },
    enabled: Boolean(selectedRow),
    staleTime: Infinity,
  });

  const selectRun = (kind: 'baseline' | 'candidate', runId: string) => {
    setAutomaticPairing(false);
    setSelectedRowId(null);
    if (kind === 'baseline') setBaselineRunId(runId);
    else setCandidateRunId(runId);
    replaceFilters({ [kind]: runId });
  };

  const refresh = () => {
    void Promise.all([
      history.refetch(),
      trend.refetch(),
      ...transitionTrendQueries.map(query => query.refetch()),
      ...runSummaryQueries.map(query => query.refetch()),
      compare.refetch(),
      candidateSummary.refetch(),
      candidateExplanation.refetch(),
      automaticPair.refetch(),
      confirmedPreviousPair.refetch(),
    ]);
  };

  const loading = projects.isPending || history.isPending || trend.isPending;
  const pairSearchPending = automaticPairing && (
    loading
    || (automaticPairCandidates.length > 0 && automaticPair.isPending)
  );
  const pairSearchExhausted = automaticPairing
    && !loading
    && (automaticPairCandidates.length === 0 || automaticPair.data === null)
    && !automaticPair.error;
  const pairLoading = pairReady && compare.isPending;
  const primaryError = projects.error ?? history.error ?? trend.error;

  return (
    <PushQualitySectionShell
      activeSection="transitions"
      defaultProjectListVisible={false}
      title="Переходы качества"
      projectId={projectId}
      onProjectChange={(nextProjectId) => {
        setProjectId(nextProjectId);
        setBaselineRunId(null);
        setCandidateRunId(null);
        setAutomaticPairing(true);
        setSelectedRowId(null);
        replaceFilters({ projectId: nextProjectId, baseline: null, candidate: null });
      }}
      navigationActions={(
        <PushButton
          appearance="transparent"
          icon={<RefreshCw aria-hidden="true" />}
          aria-label="Обновить переходы качества"
          title="Обновить переходы качества"
          onClick={refresh}
        />
      )}
      contentClassName={styles.shellContent}
    >
      <main className={styles.page} data-quality-transitions="true">
        <div className={styles.inner}>
          <header className={styles.pageHeading}>
            <div>
              <div className={styles.headingTitleRow}>
                <h1>Матрица переходов baseline → candidate</h1>
                <PushStatusBadge tone="warning">Демонстрационный row lineage</PushStatusBadge>
              </div>
              <p>Показывает, сколько конкретных строк улучшилось, ухудшилось, осталось без изменения или не смогло быть сопоставлено.</p>
            </div>
            <span className={styles.runWindow}>До {MAX_RUNS} full batch runs · {WINDOW_DAYS} дней</span>
          </header>

          <TransitionPairLedger
            baselineRun={baselineRun}
            candidateRun={candidateRun}
            metric={relevantMetric}
            compatible={pairCompatible}
            pairing={pairSearchPending || pairLoading}
            snapshot={snapshot}
          />

          {primaryError && (
            <PushFeedbackBanner intent="error" title="Не удалось загрузить историю аудитов">
              <PushFeedbackBody>
                <span>{pushErrorText(primaryError, 'История запусков временно недоступна.')}</span>
                <PushButton appearance="transparent" onClick={() => void history.refetch()}>
                  Повторить
                </PushButton>
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}

          <section className={styles.pairControls} aria-label="Пара запусков для переходов">
            <RunCombobox
              id="transition-baseline-run"
              label="Baseline full batch audit"
              value={baselineRunId}
              runs={runs}
              excludedRunId={candidateRunId}
              disabled={loading || pairSearchPending || runs.length < 2}
              onChange={runId => selectRun('baseline', runId)}
            />
            <PushSemanticButton
              type="button"
              className={styles.swapRuns}
              disabled={!baselineRunId || !candidateRunId}
              aria-label="Поменять baseline и candidate местами"
              title="Поменять baseline и candidate местами"
              onClick={() => {
                setAutomaticPairing(false);
                const nextBaseline = candidateRunId;
                const nextCandidate = baselineRunId;
                setBaselineRunId(nextBaseline);
                setCandidateRunId(nextCandidate);
                setSelectedRowId(null);
                replaceFilters({ baseline: nextBaseline, candidate: nextCandidate });
              }}
            >
              <ArrowLeftRight aria-hidden="true" />
            </PushSemanticButton>
            <RunCombobox
              id="transition-candidate-run"
              label="Candidate full batch audit"
              value={candidateRunId}
              runs={runs}
              excludedRunId={baselineRunId}
              disabled={loading || pairSearchPending || runs.length < 2}
              onChange={runId => selectRun('candidate', runId)}
            />
            <div className={styles.quickPairActions}>
              <PushButton
                appearance="secondary"
                disabled={confirmedPreviousPair.isFetching
                  || !confirmedPreviousPair.data
                  || confirmedPreviousPair.data.baselineRunId === baselineRunId}
                onClick={() => confirmedPreviousPair.data
                  && selectRun('baseline', confirmedPreviousPair.data.baselineRunId)}
              >
                {confirmedPreviousPair.isFetching ? 'Проверяем пару…' : 'Предыдущий совместимый'}
              </PushButton>
              <small>{confirmedPreviousPair.data
                ? confirmedPreviousPair.data.baselineRunId === baselineRunId
                  ? 'Текущая пара подтверждена compare API.'
                  : 'Compare API подтвердил более ранний baseline.'
                : confirmedPreviousPair.isFetching
                  ? 'Проверяем равную population от новых запусков к старым.'
                  : 'Подтверждённой более ранней пары для candidate нет.'}</small>
            </div>
          </section>

          {runs.length > 0 && (
            <TransitionTrendBoard
              series={transitionTrendSeries}
              runs={runs}
              baselineRunId={baselineRunId}
              candidateRunId={candidateRunId}
              segmentByRun={segmentByRun}
            />
          )}

          {runs.length > 0 && (
            <TransitionGroupHeatmap
              runs={runs}
              lanes={groupHeatmapLanes}
              baselineRunId={baselineRunId}
              candidateRunId={candidateRunId}
              segmentByRun={segmentByRun}
              pending={runSummaryQueries.some(query => query.isPending)}
              availableSummaries={summariesByRun.size}
            />
          )}

          {runs.length > 0 && (
            <RunContextTimeline
              runs={runs}
              baselineRunId={baselineRunId}
              candidateRunId={candidateRunId}
              segmentByRun={segmentByRun}
            />
          )}

          <div className={styles.demoBanner}>
            <Info aria-hidden="true" />
            <p><strong>Источник правды разделён:</strong> run snapshots, metric trends, evaluator summaries, score, rows, checks и compatibility приходят из production API. Matrix counts, matching states, coverage change, hard gates и row evidence — демонстрационные данные будущего stable-row lineage contract.</p>
          </div>

          {pairSearchPending ? (
            <div className={styles.loadingState} aria-live="polite">
              <PushSpinner />
              <span>Ищем последнюю пару, подтверждённую compare API…</span>
            </div>
          ) : automaticPairing && automaticPair.error ? (
            <PushFeedbackBanner intent="error" title="Не удалось подобрать совместимую пару">
              <PushFeedbackBody>
                <span>{pushErrorText(automaticPair.error, 'Compare API временно недоступен.')}</span>
                <PushButton appearance="transparent" onClick={() => void automaticPair.refetch()}>
                  Повторить подбор
                </PushButton>
              </PushFeedbackBody>
            </PushFeedbackBanner>
          ) : pairSearchExhausted ? (
            <PushPageState
              kind="empty"
              title="В последних full batch audits нет совместимой пары"
              description="Одинаковая population не получила COMPATIBLE / COMPARABLE от compare API. Можно выбрать два запуска вручную и изучить причины."
            />
          ) : !pairReady && !loading ? (
            <PushPageState
              kind="empty"
              title="Нужны два разных завершённых full batch audit"
              description="Выберите baseline и candidate. ROW_CORRECTION не участвует в сравнении."
            />
          ) : pairReady ? (
            <>
              <CompatibilityRail
                loading={pairLoading}
                compatible={pairCompatible}
                compare={compare.data}
                facts={compatibilityFacts}
                relevantMetric={relevantMetric}
              />

              {compare.error && (
                <PushFeedbackBanner intent="error" title="Server compare недоступен">
                  <PushFeedbackBody>
                    <span>{pushErrorText(compare.error, 'Сервер не подтвердил сопоставимость пары.')}</span>
                    <PushButton appearance="transparent" onClick={() => void compare.refetch()}>
                      Повторить
                    </PushButton>
                  </PushFeedbackBody>
                </PushFeedbackBanner>
              )}

              <section className={styles.analysisControls} aria-label="Режим и фильтры матрицы">
                <div className={styles.modeTabsFrame}>
                  <span className={styles.modeTabsHint} aria-hidden="true">
                    Прокрутите режимы →
                  </span>
                  <div
                    ref={modeTabsRef}
                    className={styles.modeTabs}
                    role="tablist"
                    aria-label="Измерение переходов"
                  >
                    {PUSH_TRANSITION_MODE_OPTIONS.map((option, index) => (
                      <PushSemanticButton
                        key={option.id}
                        type="button"
                        role="tab"
                        aria-selected={mode === option.id}
                        aria-controls="transition-analysis-panel"
                        tabIndex={mode === option.id ? 0 : -1}
                        onKeyDown={event => handleModeKeyDown(event, index)}
                        onClick={() => activateMode(option.id)}
                      >
                        {option.label}
                      </PushSemanticButton>
                    ))}
                  </div>
                </div>
                <div className={styles.independentFilters}>
                  <FilterField label="UI-макрогруппа">
                    <FilterSelect
                      value={uiGroup}
                      aria-label="UI-макрогруппа"
                      onChange={event => setUiGroup(event.currentTarget.value)}
                    >
                      <option value="all">Все UI-макрогруппы</option>
                      {uiGroupOptions.map(option => (
                        <option key={option.value} value={option.value}>{option.label}</option>
                      ))}
                    </FilterSelect>
                  </FilterField>
                  <FilterField label="Formula group">
                    <FilterSelect
                      value={formulaGroup}
                      aria-label="Formula group — независимый фильтр"
                      onChange={event => setFormulaGroup(event.currentTarget.value)}
                    >
                      <option value="all">Все formula groups</option>
                      {formulaGroupOptions.map(option => (
                        <option key={option.value} value={option.value}>{option.label}</option>
                      ))}
                    </FilterSelect>
                  </FilterField>
                  <FilterField label="Evaluator">
                    <FilterSelect
                      value={evaluator}
                      aria-label="Evaluator — независимый фильтр"
                      onChange={event => setEvaluator(event.currentTarget.value)}
                    >
                      <option value="all">Все evaluators</option>
                      {evaluatorOptions.map(option => (
                        <option key={option.value} value={option.value}>{option.label}</option>
                      ))}
                    </FilterSelect>
                  </FilterField>
                </div>
              </section>

              {pairLoading ? (
                <div className={styles.matrixLoading}>
                  <PushSpinner />
                  <strong>Server compare проверяет пару запусков</strong>
                  <span>Матрица появится только после COMPATIBLE / COMPARABLE.</span>
                </div>
              ) : pairCompatible && !compare.error ? (
                <div id="transition-analysis-panel" role="tabpanel">
                  <div className={styles.analysisGrid}>
                    <TransitionMatrix
                      snapshot={snapshot}
                      selected={selectedCell}
                      onSelect={(baselineState, candidateState) => {
                        setSelectedCell({ baselineState, candidateState });
                        setSelectedRowId(null);
                      }}
                    />
                    <ImpactRail snapshot={snapshot} />
                  </div>
                  <div className={styles.detailGrid}>
                    <MatchedRowsPanel
                      snapshot={snapshot}
                      selectedCell={selectedCell}
                      rows={matchedRows}
                      selectedRowId={selectedRowId}
                      onSelectRow={setSelectedRowId}
                    />
                    <EvidencePanel
                      row={selectedRow}
                      loading={evidence.isPending && Boolean(selectedRow)}
                      evidence={evidence.data}
                      onOpenAudit={() => {
                        if (!candidateRunId || !selectedRow) return;
                        navigate(`/ai-agent-testing/push-quality/${encodeURIComponent(candidateRunId)}`);
                      }}
                    />
                  </div>
                </div>
              ) : !compare.error ? (
                <IncompatibleView
                  baselineRun={baselineRun}
                  candidateRun={candidateRun}
                  baselineTrend={baselineTrend}
                  candidateTrend={candidateTrend}
                  facts={compatibilityFacts}
                />
              ) : null}
            </>
          ) : (
            <div className={styles.loadingState}>
              <PushSpinner />
              <span>Загружаем завершённые full batch audits…</span>
            </div>
          )}
        </div>
      </main>
    </PushQualitySectionShell>
  );
};
