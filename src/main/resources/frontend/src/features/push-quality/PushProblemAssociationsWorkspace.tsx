import {
  useQuery } from '@tanstack/react-query';
import {
  ArrowLeft,
  ChevronDown,
  CircleHelp,
  ExternalLink,
  RefreshCw,
  SlidersHorizontal,
  X,
} from 'lucide-react';
import React, {
  memo,
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import { SearchInput } from '../../components/SearchInput';
import { TablePagination } from '../../components/table';
import { FilterField, FilterSelect } from '../../components/table-toolbar';
import { ToggleGroup } from '../../components/toggle-group';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  getPushProblemAssociationOccurrences,
  getPushProblemAssociations,
  getPushRowDetail,
  listPushEvaluationProjects,
  type PushProblemAssociationFilters,
} from './api';
import {
  filterPushProblemAssociationEvaluators,
  formatPushProblemAssociationMetric,
  groupPushProblemAssociationEvaluators,
  parsePushProblemAssociationUrlState,
  PUSH_PROBLEM_ASSOCIATION_DEFAULT_FILTERS,
  pushProblemAssociationGroupLabel,
  pushProblemAssociationMetricBin,
  pushProblemAssociationPairIndex,
  pushProblemAssociationPairKey,
  sortPushProblemAssociationPairs,
  validatePushProblemAssociations,
  writePushProblemAssociationUrlState,
  type PushProblemAssociationDetailTab,
  type PushProblemAssociationGrouping,
  type PushProblemAssociationMetric,
  type PushProblemAssociationUrlState,
  type PushProblemAssociationView,
} from './pushProblemAssociationsModel';
import {
  pushIdentityQuery,
  pushQualityKeys,
  resolvePushQualityProjectId,
} from './pushQualityQueryKeys';
import {
  buildPushQualityEvaluatorAnalysisRoute,
  buildPushQualityRowNextRoute,
} from './pushQualityRowNextRoute';
import { buildPushQualityTriageRoute } from './pushQualityTriageRoute';
import {
  PushSemanticButton,
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushInput,
  PushPageState,
  PushSpinner,
  PushStatusBadge,
} from './PushQualityPlatformUi';
import { PushQualityResizableRailLayout } from './PushQualityResizableRailLayout';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import { parseV2EvaluatorResults } from './pushQualityRowV2Presentation';
import type {
  PushProblemAssociationEvaluator,
  PushProblemAssociationMetricScale,
  PushProblemAssociationOccurrence,
  PushProblemAssociationPair,
  PushProblemAssociationsResponse,
} from './pushQualityApiContract.generated';
import styles from './PushProblemAssociations.module.css';

const PAIR_PAGE_SIZE = 25;
const OCCURRENCE_PAGE_SIZE = 25;

const metricLabel = (metric: PushProblemAssociationMetric): string => ({
  jaccard: 'Jaccard',
  count: 'Совместные строки',
  lift: 'Lift',
}[metric]);

const groupingLabel = (grouping: PushProblemAssociationGrouping): string => (
  grouping === 'macro' ? 'Макрогруппа' : 'Score group'
);

const formatDateTime = (value: string | null | undefined): string => {
  if (!value) return '—';
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(value));
};

const formatDate = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: 'short',
  year: 'numeric',
}).format(new Date(value));

const formatInteger = (value: number): string => value.toLocaleString('ru-RU');

const formatRatio = (value: number | null): string => value === null
  ? '—'
  : value.toLocaleString('ru-RU', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });

const statusTone = (value: string | null) => {
  if (value === 'PASS' || value === 'COMPLETED') return 'success' as const;
  if (value === 'BLOCK' || value === 'FAILED') return 'danger' as const;
  if (value === 'REVIEW') return 'warning' as const;
  return 'neutral' as const;
};

const useMediaQuery = (query: string): boolean => {
  const [matches, setMatches] = useState(() => (
    typeof window !== 'undefined' && window.matchMedia(query).matches
  ));
  useEffect(() => {
    const media = window.matchMedia(query);
    const update = () => setMatches(media.matches);
    update();
    media.addEventListener('change', update);
    return () => media.removeEventListener('change', update);
  }, [query]);
  return matches;
};

const scaleForMetric = (
  response: PushProblemAssociationsResponse,
  metric: PushProblemAssociationMetric,
): PushProblemAssociationMetricScale => response.scales[
  metric === 'count' ? 'count' : metric
];

const pairTitle = (
  pair: PushProblemAssociationPair,
  left: PushProblemAssociationEvaluator,
  right: PushProblemAssociationEvaluator,
  metric: PushProblemAssociationMetric,
): string => (
  `${left.evaluatorName} (${left.evaluatorCode}) и `
  + `${right.evaluatorName} (${right.evaluatorCode}). `
  + (metric === 'jaccard'
    ? `Jaccard = AB / U: ${formatPushProblemAssociationMetric(pair, metric)}. `
    : `${metricLabel(metric)}: ${formatPushProblemAssociationMetric(pair, metric)}. `)
  + `AB: ${pair.coAffectedRows}; N: ${pair.eligibleRows}; `
  + `A: ${pair.leftProblemRows}; B: ${pair.rightProblemRows}; `
  + `U: ${pair.unionProblemRows}; поддержка: ${pair.supportRuns} запусков; `
  + `последнее наблюдение: ${formatDateTime(pair.latestOccurrenceAt)}.`
);

type MatrixCellProps = {
  pair: PushProblemAssociationPair | null;
  left: PushProblemAssociationEvaluator;
  right: PushProblemAssociationEvaluator;
  metric: PushProblemAssociationMetric;
  scale: PushProblemAssociationMetricScale;
  lowSupportMode: 'hide' | 'dim';
  selected: boolean;
  focused: boolean;
  cellKey: string;
  onSelect: (pair: PushProblemAssociationPair, trigger: HTMLButtonElement) => void;
  onFocus: () => void;
  onKeyDown: (event: React.KeyboardEvent<HTMLButtonElement>) => void;
  register: (key: string, element: HTMLButtonElement | null) => void;
};

const AssociationMatrixCell = memo(({
  pair,
  left,
  right,
  metric,
  scale,
  lowSupportMode,
  selected,
  focused,
  cellKey,
  onSelect,
  onFocus,
  onKeyDown,
  register,
}: MatrixCellProps) => {
  if (!pair) {
    return (
      <td className={styles.matrixCell} data-empty="true">
        <span aria-label={`${left.evaluatorName} и ${right.evaluatorName}: нет сопоставимых данных`}>—</span>
      </td>
    );
  }
  if (pair.lowSupport && lowSupportMode === 'hide') {
    return (
      <td className={styles.matrixCell} data-low-support="hidden">
        <span
          className={styles.hatch}
          aria-label={`${left.evaluatorName} и ${right.evaluatorName}: малая поддержка, значение скрыто`}
          title="Малая поддержка — значение скрыто"
        />
      </td>
    );
  }
  const bin = pushProblemAssociationMetricBin(pair, metric, scale);
  return (
    <td
      className={styles.matrixCell}
      data-bin={bin ?? 'undefined'}
      data-low-support={pair.lowSupport ? 'dim' : undefined}
      data-selected={selected || undefined}
    >
      <PushSemanticButton
        ref={element => register(cellKey, element)}
        type="button"
        tabIndex={focused ? 0 : -1}
        aria-pressed={selected}
        aria-label={pairTitle(pair, left, right, metric)}
        title={pairTitle(pair, left, right, metric)}
        onClick={event => onSelect(pair, event.currentTarget)}
        onFocus={onFocus}
        onKeyDown={onKeyDown}
      >
        {formatPushProblemAssociationMetric(pair, metric)}
        {pair.lowSupport && <i aria-hidden="true" />}
      </PushSemanticButton>
    </td>
  );
});

AssociationMatrixCell.displayName = 'AssociationMatrixCell';

type AssociationMatrixProps = {
  evaluators: PushProblemAssociationEvaluator[];
  groups: ReturnType<typeof groupPushProblemAssociationEvaluators>;
  pairs: ReadonlyMap<string, PushProblemAssociationPair>;
  metric: PushProblemAssociationMetric;
  scale: PushProblemAssociationMetricScale;
  lowSupportMode: 'hide' | 'dim';
  selectedPairKey: string;
  onSelect: (pair: PushProblemAssociationPair, trigger: HTMLButtonElement) => void;
};

const AssociationMatrix = ({
  evaluators,
  groups,
  pairs,
  metric,
  scale,
  lowSupportMode,
  selectedPairKey,
  onSelect,
}: AssociationMatrixProps) => {
  const buttonRefs = useRef(new Map<string, HTMLButtonElement>());
  const [focused, setFocused] = useState({ row: 0, column: 1 });
  const groupRanges = useMemo(() => {
    let cursor = 0;
    return groups.map(group => {
      const start = cursor;
      const end = start + group.evaluators.length - 1;
      cursor = end + 1;
      return { start, end };
    });
  }, [groups]);

  useEffect(() => {
    if (evaluators.length < 2) return;
    if (focused.row >= evaluators.length || focused.column >= evaluators.length
      || focused.row === focused.column) {
      setFocused({ row: 0, column: 1 });
    }
  }, [evaluators.length, focused.column, focused.row]);

  const register = useCallback((key: string, element: HTMLButtonElement | null) => {
    if (element) buttonRefs.current.set(key, element);
    else buttonRefs.current.delete(key);
  }, []);

  useEffect(() => {
    if (buttonRefs.current.has(`${focused.row}:${focused.column}`)) return;
    const firstAvailable = buttonRefs.current.keys().next().value as string | undefined;
    if (!firstAvailable) return;
    const [row, column] = firstAvailable.split(':').map(Number);
    setFocused({ row, column });
  }, [evaluators, focused.column, focused.row, lowSupportMode, pairs]);

  const focusCell = useCallback((
    row: number,
    column: number,
    rowStep: number,
    columnStep: number,
  ) => {
    const size = evaluators.length;
    let nextRow = Math.min(Math.max(row, 0), size - 1);
    let nextColumn = Math.min(Math.max(column, 0), size - 1);
    for (let attempt = 0; attempt < size * size; attempt += 1) {
      const key = `${nextRow}:${nextColumn}`;
      const target = buttonRefs.current.get(key);
      if (nextRow !== nextColumn && target) {
        setFocused({ row: nextRow, column: nextColumn });
        target.focus();
        return;
      }
      nextRow = Math.min(Math.max(nextRow + rowStep, 0), size - 1);
      nextColumn = Math.min(Math.max(nextColumn + columnStep, 0), size - 1);
      if ((rowStep < 0 && nextRow === 0)
        || (rowStep > 0 && nextRow === size - 1)
        || (columnStep < 0 && nextColumn === 0)
        || (columnStep > 0 && nextColumn === size - 1)) {
        const edge = buttonRefs.current.get(`${nextRow}:${nextColumn}`);
        if (edge && nextRow !== nextColumn) {
          setFocused({ row: nextRow, column: nextColumn });
          edge.focus();
        }
        return;
      }
    }
  }, [evaluators.length]);

  const focusRow = useCallback((targetRow: number, preferredColumn: number) => {
    const size = evaluators.length;
    const row = Math.min(Math.max(targetRow, 0), size - 1);
    const candidates: number[] = [];
    for (let offset = 0; offset < size; offset += 1) {
      const before = preferredColumn - offset;
      const after = preferredColumn + offset;
      if (before >= 0 && before < size && !candidates.includes(before)) candidates.push(before);
      if (after >= 0 && after < size && !candidates.includes(after)) candidates.push(after);
    }
    for (const column of candidates) {
      if (row === column) continue;
      const target = buttonRefs.current.get(`${row}:${column}`);
      if (!target) continue;
      setFocused({ row, column });
      target.focus();
      return;
    }
  }, [evaluators.length]);

  const groupBoundaryRow = useCallback((row: number, direction: -1 | 1) => {
    const currentIndex = groupRanges.findIndex(range => row >= range.start && row <= range.end);
    if (currentIndex < 0) return row;
    const current = groupRanges[currentIndex];
    if (direction < 0) {
      if (row > current.start) return current.start;
      return groupRanges[currentIndex - 1]?.start ?? current.start;
    }
    if (row < current.end) return current.end;
    return groupRanges[currentIndex + 1]?.end ?? current.end;
  }, [groupRanges]);

  const handleKeyDown = useCallback((
    event: React.KeyboardEvent<HTMLButtonElement>,
    row: number,
    column: number,
  ) => {
    const size = evaluators.length;
    if ((event.ctrlKey || event.metaKey) && event.key === 'Home') {
      event.preventDefault();
      focusCell(0, 0, 0, 1);
    } else if ((event.ctrlKey || event.metaKey) && event.key === 'End') {
      event.preventDefault();
      focusCell(size - 1, size - 1, 0, -1);
    } else if (event.key === 'ArrowLeft') {
      event.preventDefault();
      focusCell(row, column - 1, 0, -1);
    } else if (event.key === 'ArrowRight') {
      event.preventDefault();
      focusCell(row, column + 1, 0, 1);
    } else if (event.key === 'ArrowUp') {
      event.preventDefault();
      focusCell(row - 1, column, -1, 0);
    } else if (event.key === 'ArrowDown') {
      event.preventDefault();
      focusCell(row + 1, column, 1, 0);
    } else if (event.key === 'Home') {
      event.preventDefault();
      focusCell(row, 0, 0, 1);
    } else if (event.key === 'End') {
      event.preventDefault();
      focusCell(row, size - 1, 0, -1);
    } else if (event.key === 'PageUp') {
      event.preventDefault();
      focusRow(groupBoundaryRow(row, -1), column);
    } else if (event.key === 'PageDown') {
      event.preventDefault();
      focusRow(groupBoundaryRow(row, 1), column);
    }
  }, [evaluators.length, focusCell, focusRow, groupBoundaryRow]);

  const selectedOrdinals = selectedPairKey
    ? new Set(selectedPairKey.split(':').map(Number))
    : new Set<number>();

  return (
    <div className={styles.matrixScroller} tabIndex={-1}>
      <table
        className={styles.matrixTable}
        data-metric={metric}
        role="grid"
        aria-label={`Матрица связанных проблем, метрика ${metricLabel(metric)}`}
        aria-rowcount={evaluators.length}
        aria-colcount={evaluators.length}
      >
        <caption>
          Симметричная матрица проверок. Диагональ помечена self и не выбирается.
          Стрелки перемещают фокус, Home и End — по строке, Page Up и Page Down — по группам,
          Ctrl+Home и Ctrl+End — к границам матрицы. Enter или пробел выбирают пару.
        </caption>
        <thead>
          <tr className={styles.columnGroupRow}>
            <th className={styles.corner} rowSpan={2}>Проверка</th>
            {groups.map(group => (
              <th key={group.id} colSpan={group.evaluators.length} scope="colgroup">
                {group.label}
              </th>
            ))}
          </tr>
          <tr className={styles.columnCodeRow}>
            {evaluators.map(evaluator => (
              <th
                key={evaluator.evaluatorCode}
                scope="col"
                aria-label={`${evaluator.evaluatorName}, ${evaluator.evaluatorCode}`}
                title={`${evaluator.evaluatorName} · ${evaluator.evaluatorCode}`}
                data-selected-axis={selectedOrdinals.has(evaluator.ordinal) || undefined}
              >
                <span>{evaluator.evaluatorCode}</span>
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {groups.flatMap(group => [
            <tr key={`group:${group.id}`} className={styles.rowGroupRow}>
              <th colSpan={evaluators.length + 1}>{group.label}</th>
            </tr>,
            ...group.evaluators.map((rowEvaluator, rowIndexInGroup) => {
              const row = evaluators.indexOf(rowEvaluator);
              return (
                <tr key={rowEvaluator.evaluatorCode}>
                  <th
                    scope="row"
                    className={styles.rowHeader}
                    data-group-start={rowIndexInGroup === 0 || undefined}
                    data-selected-axis={selectedOrdinals.has(rowEvaluator.ordinal) || undefined}
                  >
                    <strong>{rowEvaluator.evaluatorName}</strong>
                    <span>{rowEvaluator.evaluatorCode}</span>
                  </th>
                  {evaluators.map((columnEvaluator, column) => {
                    if (rowEvaluator.ordinal === columnEvaluator.ordinal) {
                      return (
                        <td key={columnEvaluator.evaluatorCode} className={styles.diagonalCell}>
                          <span aria-label={`${rowEvaluator.evaluatorName}: диагональ self, не является парой`}>self</span>
                        </td>
                      );
                    }
                    const key = pushProblemAssociationPairKey(
                      rowEvaluator.ordinal,
                      columnEvaluator.ordinal,
                    );
                    return (
                      <AssociationMatrixCell
                        key={columnEvaluator.evaluatorCode}
                        pair={pairs.get(key) ?? null}
                        left={rowEvaluator.ordinal < columnEvaluator.ordinal
                          ? rowEvaluator
                          : columnEvaluator}
                        right={rowEvaluator.ordinal < columnEvaluator.ordinal
                          ? columnEvaluator
                          : rowEvaluator}
                        metric={metric}
                        scale={scale}
                        lowSupportMode={lowSupportMode}
                        selected={selectedPairKey === key}
                        focused={focused.row === row && focused.column === column}
                        cellKey={`${row}:${column}`}
                        onSelect={onSelect}
                        onFocus={() => setFocused({ row, column })}
                        onKeyDown={event => handleKeyDown(event, row, column)}
                        register={register}
                      />
                    );
                  })}
                </tr>
              );
            }),
          ])}
        </tbody>
      </table>
    </div>
  );
};

const AssociationLegend = ({
  metric,
  scale,
}: {
  metric: PushProblemAssociationMetric;
  scale: PushProblemAssociationMetricScale;
}) => (
  <div className={styles.legend} aria-label={`Шкала ${metricLabel(metric)}`}>
    <strong>{metricLabel(metric)}</strong>
    {scale.boundaries.slice(0, -1).map((boundary, index) => {
      const upper = scale.boundaries[index + 1];
      const openEnded = upper >= 1_000_000_000;
      const label = openEnded
        ? `≥ ${formatRatio(boundary)}`
        : metric === 'count'
          ? `${formatInteger(boundary)}–${formatInteger(upper)}`
          : `${formatRatio(boundary)}–${formatRatio(upper)}`;
      return (
        <span key={`${boundary}:${upper}`}>
          <i data-bin={index} aria-hidden="true" />{label}
        </span>
      );
    })}
    <span><i className={styles.legendHatch} aria-hidden="true" />малая поддержка</span>
  </div>
);

type PairTableProps = {
  pairs: PushProblemAssociationPair[];
  evaluators: ReadonlyMap<number, PushProblemAssociationEvaluator>;
  metric: PushProblemAssociationMetric;
  selectedPairKey: string;
  page: number;
  onPageChange: (page: number) => void;
  onSelect: (pair: PushProblemAssociationPair, trigger: HTMLButtonElement) => void;
};

const PairTable = ({
  pairs,
  evaluators,
  metric,
  selectedPairKey,
  page,
  onPageChange,
  onSelect,
}: PairTableProps) => {
  const totalPages = Math.max(1, Math.ceil(pairs.length / PAIR_PAGE_SIZE));
  const safePage = Math.min(Math.max(1, page), totalPages);
  const items = pairs.slice(
    (safePage - 1) * PAIR_PAGE_SIZE,
    safePage * PAIR_PAGE_SIZE,
  );
  return (
    <div className={styles.pairTablePanel}>
      <div className={styles.tableScroller}>
        <table className={styles.pairTable}>
          <caption>Канонические пары проверок без зеркальных дублей</caption>
          <thead>
            <tr>
              <th>Проверка A</th>
              <th>Проверка B</th>
              <th>{metricLabel(metric)}</th>
              <th>Совместно / eligible</th>
              <th>Lift</th>
              <th>Запуски</th>
              <th>Последнее наблюдение</th>
              <th>Поддержка</th>
            </tr>
          </thead>
          <tbody>
            {items.map(pair => {
              const left = evaluators.get(pair.leftOrdinal)!;
              const right = evaluators.get(pair.rightOrdinal)!;
              const key = pushProblemAssociationPairKey(
                pair.leftOrdinal,
                pair.rightOrdinal,
              );
              return (
                <tr key={key} data-selected={selectedPairKey === key || undefined}>
                  <td><strong>{left.evaluatorName}</strong><code>{left.evaluatorCode}</code></td>
                  <td><strong>{right.evaluatorName}</strong><code>{right.evaluatorCode}</code></td>
                  <td>
                    <PushSemanticButton type="button" onClick={event => onSelect(pair, event.currentTarget)}>
                      {formatPushProblemAssociationMetric(pair, metric)}
                    </PushSemanticButton>
                  </td>
                  <td>{formatInteger(pair.coAffectedRows)} / {formatInteger(pair.eligibleRows)}</td>
                  <td>{formatPushProblemAssociationMetric(pair, 'lift')}</td>
                  <td>{pair.supportRuns}</td>
                  <td>{formatDateTime(pair.latestOccurrenceAt)}</td>
                  <td>
                    <PushStatusBadge tone={pair.lowSupport ? 'warning' : 'neutral'}>
                      {pair.lowSupport ? 'малая' : 'достаточная'}
                    </PushStatusBadge>
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
      <TablePagination
        currentPage={safePage}
        totalPages={totalPages}
        pageSize={PAIR_PAGE_SIZE}
        pageSizeOptions={[PAIR_PAGE_SIZE]}
        showAllRowsOption={false}
        selectedRowCount={selectedPairKey ? 1 : 0}
        totalRowCount={pairs.length}
        currentPageRowCount={items.length}
        onPageChange={onPageChange}
        onPageSizeChange={() => undefined}
      />
    </div>
  );
};

export const PushProblemAssociationsWorkspace: React.FC = () => {
  const { pathname, search, replace } = useRouter();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const mobile = useMediaQuery('(max-width: 767px)');
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const [projectId, setProjectId] = useState(requestedProjectId || storedProjectId || '');
  const [urlState, setUrlState] = useState<PushProblemAssociationUrlState>(
    () => parsePushProblemAssociationUrlState(search),
  );
  const [draftFilters, setDraftFilters] = useState<PushProblemAssociationFilters>(
    () => parsePushProblemAssociationUrlState(search).filters,
  );
  const [collapsedGroups, setCollapsedGroups] = useState<Set<string>>(new Set());
  const [pairPage, setPairPage] = useState(1);
  const [occurrencePage, setOccurrencePage] = useState(1);
  const [selectedOccurrence, setSelectedOccurrence] = useState<
  PushProblemAssociationOccurrence | null>(null);
  const [methodOpen, setMethodOpen] = useState(false);
  const [mobileFiltersOpen, setMobileFiltersOpen] = useState(false);
  const [announcement, setAnnouncement] = useState('');
  const pairReturnFocusRef = useRef<HTMLElement | null>(null);
  const inspectorRef = useRef<HTMLElement | null>(null);

  useEffect(() => {
    const parsed = parsePushProblemAssociationUrlState(search);
    setUrlState(parsed);
    setDraftFilters(parsed.filters);
  }, [search]);

  const projectsQuery = useQuery({
    queryKey: pushQualityKeys.projects(),
    queryFn: listPushEvaluationProjects,
    ...pushIdentityQuery,
  });

  useEffect(() => {
    if (!projectsQuery.data?.length) return;
    const resolved = resolvePushQualityProjectId(
      requestedProjectId,
      projectId,
      storedProjectId,
      projectsQuery.data,
    );
    if (!resolved) return;
    if (resolved !== projectId) setProjectId(resolved);
    if (resolved !== storedProjectId) setStoredProjectId(resolved);
    if (resolved !== requestedProjectId) {
      const next = new URLSearchParams(search);
      next.set('projectId', resolved);
      replace(`${pathname}?${next}`);
    }
  }, [
    pathname,
    projectId,
    projectsQuery.data,
    replace,
    requestedProjectId,
    search,
    setStoredProjectId,
    storedProjectId,
  ]);

  const updateUrlState = useCallback((
    updater: (current: PushProblemAssociationUrlState) =>
    PushProblemAssociationUrlState,
  ) => {
    setUrlState(current => {
      const next = updater(current);
      const nextSearch = writePushProblemAssociationUrlState(
        search,
        next,
        projectId,
      );
      replace(`${pathname}${nextSearch ? `?${nextSearch}` : ''}`);
      return next;
    });
  }, [pathname, projectId, replace, search]);

  const associationQuery = useQuery({
    queryKey: pushQualityKeys.problemAssociations(projectId, urlState.filters),
    queryFn: () => getPushProblemAssociations(projectId, urlState.filters),
    enabled: Boolean(projectId),
    retry: false,
    select: validatePushProblemAssociations,
    placeholderData: previous => previous?.projectId === projectId
      ? previous
      : undefined,
    gcTime: Infinity,
  });

  const response = associationQuery.data;
  const evaluatorByOrdinal = useMemo(() => new Map(
    (response?.evaluators ?? []).map(evaluator => [evaluator.ordinal, evaluator]),
  ), [response?.evaluators]);
  const pairIndex = useMemo(
    () => pushProblemAssociationPairIndex(response?.pairs ?? []),
    [response?.pairs],
  );
  const selectedLeft = response?.evaluators.find(
    item => item.evaluatorCode === urlState.leftEvaluator,
  ) ?? null;
  const selectedRight = response?.evaluators.find(
    item => item.evaluatorCode === urlState.rightEvaluator,
  ) ?? null;
  const selectedPairKey = selectedLeft && selectedRight
    ? pushProblemAssociationPairKey(selectedLeft.ordinal, selectedRight.ordinal)
    : '';
  const selectedPair = selectedPairKey
    ? pairIndex.get(selectedPairKey) ?? null
    : null;

  useEffect(() => {
    if (!response || !urlState.leftEvaluator || !urlState.rightEvaluator) return;
    if (selectedPair) return;
    setAnnouncement('Выбранная пара больше не входит в обновлённый снимок.');
    updateUrlState(current => ({
      ...current,
      leftEvaluator: '',
      rightEvaluator: '',
      detailTab: 'rows',
    }));
  }, [
    response,
    selectedPair,
    updateUrlState,
    urlState.leftEvaluator,
    urlState.rightEvaluator,
  ]);

  const filteredEvaluators = useMemo(() => filterPushProblemAssociationEvaluators(
    response?.evaluators ?? [],
    urlState.query,
  ), [response?.evaluators, urlState.query]);
  const allGroups = useMemo(() => groupPushProblemAssociationEvaluators(
    filteredEvaluators,
    urlState.grouping,
  ), [filteredEvaluators, urlState.grouping]);
  const visibleGroups = useMemo(() => allGroups.filter(
    group => !collapsedGroups.has(group.id),
  ), [allGroups, collapsedGroups]);
  const visibleEvaluators = useMemo(
    () => visibleGroups.flatMap(group => group.evaluators),
    [visibleGroups],
  );
  const visibleOrdinals = useMemo(
    () => new Set(visibleEvaluators.map(item => item.ordinal)),
    [visibleEvaluators],
  );
  const visiblePairs = useMemo(() => sortPushProblemAssociationPairs(
    (response?.pairs ?? []).filter(pair => (
      visibleOrdinals.has(pair.leftOrdinal)
      && visibleOrdinals.has(pair.rightOrdinal)
      && (urlState.lowSupport === 'dim' || !pair.lowSupport)
    )),
    urlState.metric,
  ), [response?.pairs, urlState.lowSupport, urlState.metric, visibleOrdinals]);

  useEffect(() => setPairPage(1), [
    urlState.metric,
    urlState.query,
    urlState.grouping,
    urlState.lowSupport,
  ]);

  useEffect(() => {
    setOccurrencePage(1);
    setSelectedOccurrence(null);
  }, [selectedPairKey]);

  const occurrenceQuery = useQuery({
    queryKey: pushQualityKeys.problemAssociationOccurrences(
      projectId,
      response?.snapshot.token ?? '',
      selectedLeft?.evaluatorCode ?? '',
      selectedRight?.evaluatorCode ?? '',
      occurrencePage,
      OCCURRENCE_PAGE_SIZE,
    ),
    queryFn: () => getPushProblemAssociationOccurrences(
      projectId,
      response!.snapshot.token,
      selectedLeft!.evaluatorCode,
      selectedRight!.evaluatorCode,
      occurrencePage - 1,
      OCCURRENCE_PAGE_SIZE,
    ),
    enabled: Boolean(response && selectedPair && selectedLeft && selectedRight),
    retry: false,
    ...pushIdentityQuery,
  });

  const rowDetailQuery = useQuery({
    queryKey: pushQualityKeys.row(
      selectedOccurrence?.runId ?? 'not-selected',
      selectedOccurrence?.rowId ?? 'not-selected',
      selectedOccurrence?.leftResult.rowEvaluationId,
    ),
    queryFn: () => getPushRowDetail(
      selectedOccurrence!.runId,
      selectedOccurrence!.rowId,
      selectedOccurrence!.leftResult.rowEvaluationId ?? undefined,
    ),
    enabled: Boolean(selectedOccurrence && urlState.detailTab === 'result'),
    retry: false,
    ...pushIdentityQuery,
  });

  const detailedResults = useMemo(
    () => parseV2EvaluatorResults(rowDetailQuery.data?.displayMetrics),
    [rowDetailQuery.data?.displayMetrics],
  );
  const leftDetailedResult = detailedResults.find(
    item => item.evaluatorCode === selectedLeft?.evaluatorCode,
  ) ?? null;
  const rightDetailedResult = detailedResults.find(
    item => item.evaluatorCode === selectedRight?.evaluatorCode,
  ) ?? null;
  const selectionOutsideView = Boolean(
    selectedLeft && selectedRight
    && (!visibleOrdinals.has(selectedLeft.ordinal)
      || !visibleOrdinals.has(selectedRight.ordinal)),
  );

  const changeProject = useCallback((nextProjectId: string) => {
    setProjectId(nextProjectId);
    setStoredProjectId(nextProjectId);
    const next: PushProblemAssociationUrlState = {
      ...parsePushProblemAssociationUrlState(''),
      filters: { ...PUSH_PROBLEM_ASSOCIATION_DEFAULT_FILTERS },
    };
    setUrlState(next);
    setDraftFilters(next.filters);
    const nextSearch = writePushProblemAssociationUrlState('', next, nextProjectId);
    replace(`${pathname}?${nextSearch}`);
  }, [pathname, replace, setStoredProjectId]);

  const applyFilters = useCallback(() => {
    const segmentId = draftFilters.segmentId
      ?? response?.selection.segmentId
      ?? undefined;
    updateUrlState(current => ({
      ...current,
      filters: { ...draftFilters, segmentId },
      lowSupport: draftFilters.includeLowSupport ? 'dim' : 'hide',
      leftEvaluator: '',
      rightEvaluator: '',
      detailTab: 'rows',
    }));
    setAnnouncement('Фильтры применены. Строится новый согласованный снимок.');
    if (mobile) setMobileFiltersOpen(false);
  }, [draftFilters, mobile, response?.selection.segmentId, updateUrlState]);

  const resetFilters = useCallback(() => {
    const defaults = { ...PUSH_PROBLEM_ASSOCIATION_DEFAULT_FILTERS };
    setDraftFilters(defaults);
    updateUrlState(current => ({
      ...current,
      filters: defaults,
      lowSupport: 'dim',
      leftEvaluator: '',
      rightEvaluator: '',
      detailTab: 'rows',
    }));
    if (mobile) setMobileFiltersOpen(false);
  }, [mobile, updateUrlState]);

  const selectPair = useCallback((
    pair: PushProblemAssociationPair,
    trigger: HTMLButtonElement,
  ) => {
    const left = evaluatorByOrdinal.get(pair.leftOrdinal);
    const right = evaluatorByOrdinal.get(pair.rightOrdinal);
    if (!left || !right) return;
    pairReturnFocusRef.current = trigger;
    updateUrlState(current => ({
      ...current,
      leftEvaluator: left.evaluatorCode,
      rightEvaluator: right.evaluatorCode,
      detailTab: 'rows',
    }));
    setAnnouncement(`Выбрана пара ${left.evaluatorName} и ${right.evaluatorName}.`);
  }, [evaluatorByOrdinal, updateUrlState]);

  const closeInspector = useCallback(() => {
    updateUrlState(current => ({
      ...current,
      leftEvaluator: '',
      rightEvaluator: '',
      detailTab: 'rows',
    }));
    window.requestAnimationFrame(() => pairReturnFocusRef.current?.focus());
  }, [updateUrlState]);

  useEffect(() => {
    if (!mobile || !selectedPairKey) return undefined;
    const previousOverflow = document.documentElement.style.overflow;
    document.documentElement.style.overflow = 'hidden';
    const focusFrame = window.requestAnimationFrame(() => {
      inspectorRef.current
        ?.querySelector<HTMLElement>('[data-mobile-inspector-back="true"]')
        ?.focus();
    });
    return () => {
      window.cancelAnimationFrame(focusFrame);
      document.documentElement.style.overflow = previousOverflow;
    };
  }, [mobile, selectedPairKey]);

  const handleInspectorKeyDown = useCallback((event: React.KeyboardEvent<HTMLElement>) => {
    if (event.key === 'Escape') {
      event.preventDefault();
      event.stopPropagation();
      closeInspector();
      return;
    }
    if (!mobile || event.key !== 'Tab') return;
    const inspector = inspectorRef.current;
    if (!inspector) return;
    const focusable = Array.from(inspector.querySelectorAll<HTMLElement>(
      'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), '
      + 'textarea:not([disabled]), [tabindex]:not([tabindex="-1"])',
    )).filter(element => element.getAttribute('aria-hidden') !== 'true');
    if (!focusable.length) {
      event.preventDefault();
      inspector.focus();
      return;
    }
    const first = focusable[0];
    const last = focusable[focusable.length - 1];
    if (event.shiftKey && document.activeElement === first) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && document.activeElement === last) {
      event.preventDefault();
      first.focus();
    }
  }, [closeInspector, mobile]);

  const setLocalState = useCallback((updates: Partial<
  Pick<PushProblemAssociationUrlState, 'metric' | 'grouping' | 'view' | 'query'>>
  ) => updateUrlState(current => ({ ...current, ...updates })), [updateUrlState]);

  const setDetailTab = useCallback((detailTab: PushProblemAssociationDetailTab) => {
    updateUrlState(current => ({ ...current, detailTab }));
  }, [updateUrlState]);

  const effectiveView: PushProblemAssociationView = mobile ? 'table' : urlState.view;
  const currentScale = response ? scaleForMetric(response, urlState.metric) : null;
  const committedFilterSummary = [
    urlState.filters.windowDays ? `последние ${urlState.filters.windowDays} дней` : 'свой период',
    `support ≥ ${urlState.filters.minimumSupportRows} строк`,
    `≥ ${urlState.filters.minimumSupportRuns} запусков`,
  ].join(' · ');

  return (
    <PushQualitySectionShell
      activeSection="related-issues"
      title="Связанные проблемы"
      projectId={projectId}
      onProjectChange={changeProject}
    >
      <div
        className={styles.page}
        data-push-quality-page="true"
        data-push-quality-scroll-container="true"
        onKeyDown={event => {
        if (event.key === 'Escape' && selectedPair) closeInspector();
        }}
      >
        <div className={styles.srOnly} role="status" aria-live="polite">{announcement}</div>
        <header className={styles.heading}>
          <div>
            <div className={styles.titleLine}>
              <h1>Связанные проблемы</h1>
              <PushButton
                appearance="transparent"
                icon={<CircleHelp aria-hidden="true" />}
                aria-label="Как рассчитываются связанные проблемы"
                aria-expanded={methodOpen}
                onClick={() => setMethodOpen(open => !open)}
              />
            </div>
            <p>
              Какие проверки часто дают проблемный сигнал на одних и тех же строках.
              Связь не доказывает общую причину.
            </p>
          </div>
          <div className={styles.headingActions}>
            {associationQuery.isFetching && !associationQuery.isPending && (
              <span className={styles.refreshState}><PushSpinner size="tiny" />Обновляем снимок</span>
            )}
            <PushButton
              appearance="subtle"
              icon={<RefreshCw aria-hidden="true" />}
              disabled={!projectId || associationQuery.isFetching}
              onClick={() => associationQuery.refetch()}
            >
              Обновить
            </PushButton>
          </div>
        </header>

        {methodOpen && (
          <PushFeedbackBanner intent="info" className={styles.methodBanner}>
            <PushFeedbackBody>
              <span>
                Проблема — score ниже {response?.problemPolicy.scoreBelow ?? 95}
                {' '}или сохранённый finding, включая hard gate. Jaccard = AB / (A ∪ B).
                Lift сравнивает наблюдаемую совместность с независимым ожиданием.
                Missing, skipped и unscored результаты исключены из denominator.
              </span>
            </PushFeedbackBody>
          </PushFeedbackBanner>
        )}

        {projectsQuery.isPending && !projectId && (
          <PushPageState kind="loading" title="Загружаем проекты" />
        )}

        {response && (
          <section className={styles.snapshotLedger} aria-label="Снимок и population">
            <dl>
              <dt>Период</dt>
              <dd>{formatDate(response.selection.from)} — {formatDate(response.selection.to)}</dd>
              <dd className={styles.snapshotMeta}>Europe/Moscow · снимок {formatDateTime(response.snapshot.generatedAt)}</dd>
            </dl>
            <dl>
              <dt>Segment</dt>
              <dd><code>{response.selection.segmentId?.replace('segment-', '') ?? '—'}</code></dd>
              <dd className={styles.snapshotMeta}>{response.comparability.status}</dd>
            </dl>
            <dl>
              <dt>Runs</dt>
              <dd>{response.population.includedRuns} / {response.population.foundRuns}</dd>
              <dd className={styles.snapshotMeta}>включено / найдено</dd>
            </dl>
            <dl>
              <dt>Row observations</dt>
              <dd>{formatInteger(response.population.rowObservations)}</dd>
              <dd className={styles.snapshotMeta}>наблюдения по запускам</dd>
            </dl>
            <dl>
              <dt>Evaluators</dt>
              <dd>{visibleEvaluators.length} / {response.population.evaluatorCount}</dd>
              <dd className={styles.snapshotMeta}>видно / frozen</dd>
            </dl>
            <dl>
              <dt>Results</dt>
              <dd>
                {formatInteger(response.population.eligibleResults)} /{' '}
                {formatInteger(response.population.observedResults)} /{' '}
                {formatInteger(response.population.expectedResults)}
              </dd>
              <dd className={styles.snapshotMeta}>eligible / observed / expected</dd>
            </dl>
            <dl>
              <dt>Policy</dt>
              <dd>{response.problemPolicy.version.replace('push-evaluator-', '')}</dd>
              <dd className={styles.snapshotMeta}>
                {response.problemPolicy.thresholdSource} · score &lt; {response.problemPolicy.scoreBelow}
              </dd>
            </dl>
          </section>
        )}

        {mobile && (
          <section className={styles.filterDisclosure} aria-label="Управление фильтрами population">
            <PushSemanticButton
              type="button"
              aria-expanded={mobileFiltersOpen}
              aria-controls="push-problem-association-filters"
              onClick={() => setMobileFiltersOpen(open => !open)}
            >
              <SlidersHorizontal aria-hidden="true" />
              <span>
                <strong>Фильтры population</strong>
                <small>{committedFilterSummary}</small>
              </span>
              <ChevronDown aria-hidden="true" data-open={mobileFiltersOpen || undefined} />
            </PushSemanticButton>
          </section>
        )}

        {(!mobile || mobileFiltersOpen) && (
        <section
          id="push-problem-association-filters"
          className={styles.filters}
          aria-label="Фильтры population"
        >
          <div className={styles.filterGrid}>
            <FilterField label="Период">
              <FilterSelect
                aria-label="Период"
                value={draftFilters.windowDays ?? 90}
                onChange={event => setDraftFilters(current => ({
                  ...current,
                  windowDays: Number(event.target.value),
                  from: undefined,
                  to: undefined,
                }))}
              >
                <option value={7}>Последние 7 дней</option>
                <option value={30}>Последние 30 дней</option>
                <option value={90}>Последние 90 дней</option>
              </FilterSelect>
            </FilterField>
            <FilterField label="Segment">
              <FilterSelect
                aria-label="Segment"
                value={draftFilters.segmentId ?? response?.selection.segmentId ?? ''}
                onChange={event => setDraftFilters(current => ({
                  ...current,
                  segmentId: event.target.value || undefined,
                }))}
                disabled={!response?.facets.segments.length}
              >
                {(response?.facets.segments ?? []).map(option => (
                  <option key={option.id} value={option.id}>
                    {option.label} · {option.runCount}
                  </option>
                ))}
              </FilterSelect>
            </FilterField>
            <FilterField label="Profile">
              <FilterSelect
                aria-label="Profile"
                value={draftFilters.profileId ?? ''}
                onChange={event => setDraftFilters(current => ({
                  ...current,
                  profileId: event.target.value || undefined,
                }))}
              >
                <option value="">Все профили</option>
                {(response?.facets.profiles ?? []).map(option => (
                  <option key={option.id} value={option.id}>{option.label}</option>
                ))}
              </FilterSelect>
            </FilterField>
            <FilterField label="Source">
              <FilterSelect
                aria-label="Source"
                value={draftFilters.source ?? ''}
                onChange={event => setDraftFilters(current => ({
                  ...current,
                  source: event.target.value || undefined,
                }))}
              >
                <option value="">Все источники</option>
                {(response?.facets.sources ?? []).map(option => (
                  <option key={option.id} value={option.id}>{option.label}</option>
                ))}
              </FilterSelect>
            </FilterField>
            <FilterField label="Run type">
              <FilterSelect
                aria-label="Run type"
                value={draftFilters.runTypes.join(',')}
                onChange={event => setDraftFilters(current => ({
                  ...current,
                  runTypes: event.target.value.split(',') as PushProblemAssociationFilters['runTypes'],
                }))}
              >
                <option value="INITIAL,FULL_RESCORE">Все полные</option>
                <option value="INITIAL">Первичные</option>
                <option value="FULL_RESCORE">Полные пересчёты</option>
              </FilterSelect>
            </FilterField>
            <FilterField label="Row verdict">
              <FilterSelect
                aria-label="Row verdict"
                value={draftFilters.rowVerdicts[0] ?? ''}
                onChange={event => setDraftFilters(current => ({
                  ...current,
                  rowVerdicts: event.target.value
                    ? [event.target.value as 'PASS' | 'REVIEW' | 'BLOCK']
                    : [],
                }))}
              >
                <option value="">Все verdict</option>
                <option value="PASS">PASS</option>
                <option value="REVIEW">REVIEW</option>
                <option value="BLOCK">BLOCK</option>
              </FilterSelect>
            </FilterField>
            <FilterField label="Мин. строк">
              <PushInput
                aria-label="Минимальная поддержка, строк"
                type="number"
                size="small"
                min={1}
                max={100000}
                value={draftFilters.minimumSupportRows}
                onChange={event => setDraftFilters(current => ({
                  ...current,
                  minimumSupportRows: Number(event.currentTarget.value),
                }))}
              />
            </FilterField>
            <FilterField label="Мин. запусков">
              <PushInput
                aria-label="Минимальная поддержка, запусков"
                type="number"
                size="small"
                min={1}
                max={10000}
                value={draftFilters.minimumSupportRuns}
                onChange={event => setDraftFilters(current => ({
                  ...current,
                  minimumSupportRuns: Number(event.currentTarget.value),
                }))}
              />
            </FilterField>
            <FilterField label="Малая поддержка">
              <FilterSelect
                aria-label="Малая поддержка"
                value={draftFilters.includeLowSupport ? 'dim' : 'hide'}
                onChange={event => setDraftFilters(current => ({
                  ...current,
                  includeLowSupport: event.target.value === 'dim',
                }))}
              >
                <option value="dim">Приглушать</option>
                <option value="hide">Скрывать</option>
              </FilterSelect>
            </FilterField>
          </div>
          <div className={styles.filterActions}>
            <PushButton appearance="subtle" onClick={resetFilters}>Сбросить</PushButton>
            <PushButton appearance="primary" onClick={applyFilters}>Применить</PushButton>
          </div>
        </section>
        )}

        <section className={styles.viewControls} aria-label="Представление матрицы">
          <div className={styles.groupToggles}>
            <span>Группировка</span>
            <ToggleGroup
              options={[
                { id: 'macro', label: 'Макрогруппа → family' },
                { id: 'score', label: 'Score group' },
              ]}
              activeOption={urlState.grouping}
              onChange={id => {
                setCollapsedGroups(new Set());
                setLocalState({ grouping: id as PushProblemAssociationGrouping });
              }}
              persistState={false}
              ariaLabel="Группировка проверок"
            />
          </div>
          <div className={styles.groupToggles}>
            <span>Метрика</span>
            <ToggleGroup
              options={[
                { id: 'jaccard', label: 'Jaccard' },
                { id: 'count', label: 'Совместные строки' },
                { id: 'lift', label: 'Lift' },
              ]}
              activeOption={urlState.metric}
              onChange={id => setLocalState({ metric: id as PushProblemAssociationMetric })}
              persistState={false}
              ariaLabel="Метрика связи"
            />
          </div>
          <SearchInput
            wrapperClassName={styles.search}
            size="default"
            value={urlState.query}
            placeholder="Поиск проверки…"
            aria-label="Поиск проверки"
            onChange={query => setLocalState({ query })}
          />
          {!mobile && (
            <ToggleGroup
              options={[
                { id: 'matrix', label: 'Матрица' },
                { id: 'table', label: 'Таблица' },
              ]}
              activeOption={urlState.view}
              onChange={id => setLocalState({ view: id as PushProblemAssociationView })}
              persistState={false}
              ariaLabel="Вид связей"
            />
          )}
        </section>

        {response && allGroups.length > 0 && (
          <div className={styles.groupBar} role="group" aria-label="Видимые группы проверок">
            {allGroups.map(group => {
              const collapsed = collapsedGroups.has(group.id);
              return (
                <PushSemanticButton
                  type="button"
                  key={group.id}
                  aria-expanded={!collapsed}
                  data-collapsed={collapsed || undefined}
                  onClick={() => setCollapsedGroups(current => {
                    const next = new Set(current);
                    if (next.has(group.id)) next.delete(group.id);
                    else next.add(group.id);
                    return next;
                  })}
                >
                  <span>{group.label}</span><small>{group.evaluators.length}</small>
                </PushSemanticButton>
              );
            })}
          </div>
        )}

        {associationQuery.isPending && (
          <PushPageState
            kind="loading"
            title="Строим матрицу связанных проблем"
            description="Выбираем один сопоставимый segment и считаем pair denominators на сервере."
          />
        )}
        {associationQuery.isError && !response && (
          <PushPageState
            kind="error"
            title="Матрица не загрузилась"
            description={associationQuery.error instanceof Error
              ? associationQuery.error.message
              : 'Проверьте фильтры и повторите запрос.'}
            action={<PushButton onClick={() => associationQuery.refetch()}>Повторить</PushButton>}
          />
        )}
        {response && response.population.includedRuns === 0 && (
          <PushPageState
            kind="empty"
            title="Нет сопоставимых завершённых запусков"
            description="Измените период, профиль или segment. Запуски разных конфигураций не объединяются."
          />
        )}
        {response && response.population.includedRuns > 0 && response.pairs.length === 0 && (
          <PushPageState
            kind="no-results"
            title="Нет пар с общим eligible denominator"
            description="Missing и unscored результаты не превращаются в нули; попробуйте другой segment."
          />
        )}

        {response && response.pairs.length > 0 && currentScale && (
          <>
            {selectionOutsideView && (
              <PushFeedbackBanner intent="warning" className={styles.outsideBanner}>
                <PushFeedbackBody>
                  <span>Выбранная пара вне текущего вида.</span>
                  <PushButton size="small" appearance="secondary" onClick={() => {
                    setCollapsedGroups(new Set());
                    setLocalState({ query: '' });
                  }}>
                    Вернуть в матрицу
                  </PushButton>
                  <PushButton size="small" appearance="subtle" onClick={closeInspector}>
                    Очистить выбор
                  </PushButton>
                </PushFeedbackBody>
              </PushFeedbackBanner>
            )}
            <PushQualityResizableRailLayout
              storageKey="push-problem-associations-ranking-width"
              railAriaLabel="Рейтинг связанных пар"
              resizeAriaLabel="Изменить ширину рейтинга"
              defaultRailWidth={344}
              minimumRailWidth={300}
              minimumMainWidth={620}
              maximumRailWidth={440}
              className={styles.workbench}
              main={(
                <section className={styles.matrixPanel} aria-labelledby="problem-matrix-title">
                  <header className={styles.matrixHeader}>
                    <div>
                      <h2 id="problem-matrix-title">
                        {effectiveView === 'matrix' ? 'Evaluator × Evaluator' : 'Канонические пары'}
                      </h2>
                      <p>
                        {visibleEvaluators.length} из {response.evaluators.length} проверок ·{' '}
                        {visiblePairs.length} пар · {groupingLabel(urlState.grouping)}
                      </p>
                    </div>
                    <AssociationLegend metric={urlState.metric} scale={currentScale} />
                  </header>
                  {effectiveView === 'matrix' ? (
                    visibleEvaluators.length >= 2 ? (
                      <AssociationMatrix
                        evaluators={visibleEvaluators}
                        groups={visibleGroups}
                        pairs={pairIndex}
                        metric={urlState.metric}
                        scale={currentScale}
                        lowSupportMode={urlState.lowSupport}
                        selectedPairKey={selectedPairKey}
                        onSelect={selectPair}
                      />
                    ) : (
                      <PushPageState
                        kind="no-results"
                        title="Оставьте минимум две проверки"
                        description="Очистите поиск или разверните группу."
                      />
                    )
                  ) : (
                    <PairTable
                      pairs={visiblePairs}
                      evaluators={evaluatorByOrdinal}
                      metric={urlState.metric}
                      selectedPairKey={selectedPairKey}
                      page={pairPage}
                      onPageChange={setPairPage}
                      onSelect={selectPair}
                    />
                  )}
                  <footer className={styles.matrixFootnote}>
                    Диагональ — self, это не pair. Пустая или заштрихованная ячейка не означает нулевую связь.
                    Наблюдение строки в двух запусках считается дважды.
                  </footer>
                </section>
              )}
              rail={(
                <section className={styles.rankingRail}>
                  <header>
                    <div><h2>Топ пар</h2><span>{visiblePairs.filter(pair => !pair.lowSupport).length}</span></div>
                    <p>Ранжирование по {metricLabel(urlState.metric)}, затем по поддержке.</p>
                  </header>
                  <ol>
                    {visiblePairs.filter(pair => !pair.lowSupport).slice(0, 50).map((pair, index) => {
                      const left = evaluatorByOrdinal.get(pair.leftOrdinal)!;
                      const right = evaluatorByOrdinal.get(pair.rightOrdinal)!;
                      const key = pushProblemAssociationPairKey(pair.leftOrdinal, pair.rightOrdinal);
                      const selected = selectedPairKey === key;
                      return (
                        <li key={key} data-selected={selected || undefined}>
                          <PushSemanticButton
                            type="button"
                            aria-pressed={selected}
                            aria-label={`${selected ? 'Выбрана. ' : ''}${pairTitle(pair, left, right, urlState.metric)}`}
                            onClick={event => selectPair(pair, event.currentTarget)}
                          >
                            <span className={styles.rank}>{index + 1}</span>
                            <span className={styles.rankNames}>
                              <strong>{left.evaluatorName}</strong><code>{left.evaluatorCode}</code>
                              <i aria-hidden="true">×</i>
                              <strong>{right.evaluatorName}</strong><code>{right.evaluatorCode}</code>
                            </span>
                            <span className={styles.rankMetric}>
                              <strong>{formatPushProblemAssociationMetric(pair, urlState.metric)}</strong>
                              <small>{pair.coAffectedRows} строк / {pair.supportRuns} запусков</small>
                            </span>
                          </PushSemanticButton>
                        </li>
                      );
                    })}
                  </ol>
                  {visiblePairs.every(pair => pair.lowSupport) && (
                    <PushPageState
                      kind="no-results"
                      title="Нет пар с достаточной поддержкой"
                      description="Уменьшите minimum support или расширьте период."
                    />
                  )}
                </section>
              )}
            />
          </>
        )}

        {selectedPair && selectedLeft && selectedRight && (
          <section
            ref={inspectorRef}
            className={styles.inspector}
            aria-labelledby="pair-inspector-title"
            role={mobile ? 'dialog' : undefined}
            aria-modal={mobile || undefined}
            tabIndex={mobile ? -1 : undefined}
            onKeyDown={handleInspectorKeyDown}
          >
            <header className={styles.inspectorHeader}>
              {mobile && (
                <PushButton
                  className={styles.mobileBackButton}
                  appearance="subtle"
                  icon={<ArrowLeft aria-hidden="true" />}
                  data-mobile-inspector-back="true"
                  onClick={closeInspector}
                >
                  Назад
                </PushButton>
              )}
              <div>
                <h2 id="pair-inspector-title">
                  <span className={styles.srOnly}>Выбрана пара: </span>
                  {selectedLeft.evaluatorName} <code>{selectedLeft.evaluatorCode}</code>
                  <i aria-hidden="true">×</i>
                  {selectedRight.evaluatorName} <code>{selectedRight.evaluatorCode}</code>
                </h2>
                <p>Связь показывает совместные наблюдения и не доказывает общую причину.</p>
              </div>
              <dl className={styles.pairSummary}>
                <div><dt>{metricLabel(urlState.metric)}</dt><dd>{formatPushProblemAssociationMetric(selectedPair, urlState.metric)}</dd></div>
                <div><dt>AB / N</dt><dd>{selectedPair.coAffectedRows} / {selectedPair.eligibleRows}</dd></div>
                <div><dt>Union</dt><dd>{selectedPair.unionProblemRows}</dd></div>
                <div><dt>Runs</dt><dd>{selectedPair.supportRuns}</dd></div>
                <div><dt>Последнее</dt><dd>{formatDateTime(selectedPair.latestOccurrenceAt)}</dd></div>
              </dl>
              {!mobile && (
                <PushButton
                  className={styles.desktopCloseButton}
                  appearance="transparent"
                  icon={<X aria-hidden="true" />}
                  aria-label="Закрыть детализацию пары"
                  onClick={closeInspector}
                />
              )}
            </header>
            <div className={styles.inspectorTabs} role="tablist" aria-label="Детализация пары">
              {([
                ['runs', `Запуски (${occurrenceQuery.data?.runs.length ?? selectedPair.supportRuns})`],
                ['rows', `Строки (${occurrenceQuery.data?.totalItems ?? selectedPair.coAffectedRows})`],
                ['result', 'Результаты строки'],
              ] as const).map(([id, label]) => (
                <PushSemanticButton
                  type="button"
                  role="tab"
                  key={id}
                  aria-selected={urlState.detailTab === id}
                  disabled={id === 'result' && !selectedOccurrence}
                  onClick={() => setDetailTab(id)}
                >
                  {label}
                </PushSemanticButton>
              ))}
            </div>

            {occurrenceQuery.isPending && (
              <div className={styles.inspectorState}><PushSpinner label="Загружаем наблюдения пары" /></div>
            )}
            {occurrenceQuery.isError && (
              <PushFeedbackBanner intent="error" className={styles.inspectorError}>
                <PushFeedbackBody>
                  <span>Наблюдения пары недоступны. Сводные метрики снимка сохранены.</span>
                  <PushButton size="small" onClick={() => occurrenceQuery.refetch()}>Повторить</PushButton>
                </PushFeedbackBody>
              </PushFeedbackBanner>
            )}
            {occurrenceQuery.data && urlState.detailTab === 'runs' && (
              <div className={styles.tableScroller} role="tabpanel">
                <table className={styles.detailTable}>
                  <thead><tr><th>Запуск</th><th>Дата</th><th>Источник</th><th>Совместно</th><th>Eligible</th><th>Доля</th><th /></tr></thead>
                  <tbody>
                    {occurrenceQuery.data.runs.map(run => (
                      <tr key={run.runId}>
                        <td><code>{run.runId.slice(0, 8)}</code></td>
                        <td>{formatDateTime(run.completedAt)}</td>
                        <td>{run.sourceFilename}</td>
                        <td>{run.coAffectedRows}</td>
                        <td>{run.eligibleRows}</td>
                        <td>{formatRatio(run.coProblemRate)}</td>
                        <td><a href={`/ai-agent-testing/push-quality/${run.runId}?projectId=${encodeURIComponent(projectId)}`}>Открыть аудит</a></td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
            {occurrenceQuery.data && urlState.detailTab === 'rows' && (
              <div role="tabpanel" className={styles.occurrencesPanel}>
                <div className={styles.tableScroller}>
                  <table className={styles.detailTable}>
                    <thead><tr><th>Run / row</th><th>Verdict</th><th>{selectedLeft.evaluatorCode}</th><th>{selectedRight.evaluatorCode}</th><th>Основание</th><th /></tr></thead>
                    <tbody>
                      {occurrenceQuery.data.items.map(item => (
                        <tr key={`${item.runId}:${item.rowId}`} data-selected={selectedOccurrence?.rowId === item.rowId || undefined}>
                          <td><strong>R-{String(item.rowNumber).padStart(5, '0')}</strong><small>{formatDateTime(item.completedAt)} · {item.sourceFilename}</small></td>
                          <td><PushStatusBadge tone={statusTone(item.effectiveVerdict)}>{item.effectiveVerdict ?? item.systemVerdict ?? '—'}</PushStatusBadge></td>
                          <td><strong>{item.leftResult.score ?? '—'}</strong><small>{item.leftResult.status}</small></td>
                          <td><strong>{item.rightResult.score ?? '—'}</strong><small>{item.rightResult.status}</small></td>
                          <td>{[...item.leftResult.problemBasis, ...item.rightResult.problemBasis].join(' · ')}</td>
                          <td>
                            <PushButton size="small" appearance="secondary" onClick={() => {
                              setSelectedOccurrence(item);
                              setDetailTab('result');
                            }}>
                              Сравнить
                            </PushButton>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
                <TablePagination
                  currentPage={occurrencePage}
                  totalPages={Math.max(1, occurrenceQuery.data.totalPages)}
                  pageSize={OCCURRENCE_PAGE_SIZE}
                  pageSizeOptions={[OCCURRENCE_PAGE_SIZE]}
                  showAllRowsOption={false}
                  selectedRowCount={selectedOccurrence ? 1 : 0}
                  totalRowCount={occurrenceQuery.data.totalItems}
                  currentPageRowCount={occurrenceQuery.data.items.length}
                  onPageChange={setOccurrencePage}
                  onPageSizeChange={() => undefined}
                />
              </div>
            )}
            {urlState.detailTab === 'result' && selectedOccurrence && (
              <div className={styles.resultInspector} role="tabpanel">
                <section className={styles.sourceRowCard}>
                  <header>
                    <div><h3>Строка R-{String(selectedOccurrence.rowNumber).padStart(5, '0')}</h3><span>{selectedOccurrence.sourceFilename}</span></div>
                    <PushStatusBadge tone={statusTone(selectedOccurrence.effectiveVerdict)}>
                      {selectedOccurrence.effectiveVerdict ?? selectedOccurrence.systemVerdict ?? '—'}
                    </PushStatusBadge>
                  </header>
                  {rowDetailQuery.isPending && <PushSpinner label="Загружаем evidence строки" />}
                  {rowDetailQuery.isError && (
                    <PushFeedbackBanner intent="error">Детальная строка недоступна; сохранённые причины пары остаются ниже.</PushFeedbackBanner>
                  )}
                  {rowDetailQuery.data?.contentVisibility === 'FULL' && rowDetailQuery.data.content ? (
                    <div className={styles.sourceCopy}>
                      <strong>{rowDetailQuery.data.content.title}</strong>
                      <p>{rowDetailQuery.data.content.description}</p>
                      {rowDetailQuery.data.content.insightTitle && <small>{rowDetailQuery.data.content.insightTitle}</small>}
                    </div>
                  ) : (
                    <p className={styles.retentionCopy}>Исходный текст скрыт или удалён по retention policy.</p>
                  )}
                  <div className={styles.sourceActions}>
                    <PushButton
                      as="a"
                      appearance="secondary"
                      href={`${buildPushQualityTriageRoute(selectedOccurrence.runId)}?projectId=${encodeURIComponent(projectId)}&rowId=${encodeURIComponent(selectedOccurrence.rowId)}`}
                    >
                      Открыть в триаже
                    </PushButton>
                    <PushButton
                      as="a"
                      appearance="primary"
                      icon={<ExternalLink aria-hidden="true" />}
                      href={buildPushQualityEvaluatorAnalysisRoute(
                        `${buildPushQualityRowNextRoute({
                          runId: selectedOccurrence.runId,
                          rowId: selectedOccurrence.rowId,
                          rowEvaluationId: selectedOccurrence.leftResult.rowEvaluationId ?? undefined,
                        })}?projectId=${encodeURIComponent(projectId)}`,
                        selectedLeft.evaluatorCode,
                      )}
                    >
                      Детальная страница
                    </PushButton>
                  </div>
                </section>
                {([
                  [selectedLeft, selectedOccurrence.leftResult, leftDetailedResult],
                  [selectedRight, selectedOccurrence.rightResult, rightDetailedResult],
                ] as const).map(([evaluator, result, detailResult]) => (
                  <section key={evaluator.evaluatorCode} className={styles.resultCard}>
                    <header>
                      <div><h3>{evaluator.evaluatorName}</h3><code>{evaluator.evaluatorCode} · v{evaluator.evaluatorVersion}</code></div>
                      <PushStatusBadge tone={statusTone(result.status)}>{result.status}</PushStatusBadge>
                    </header>
                    <div className={styles.resultScore}><strong>{result.score ?? '—'}</strong><span>из 100 · problem &lt; {result.problemThreshold}</span></div>
                    <dl>
                      <div><dt>Основание</dt><dd>{result.problemBasis.join(' · ') || '—'}</dd></div>
                      <div><dt>Применимость</dt><dd>{detailResult?.applicability ?? 'APPLICABLE'}</dd></div>
                      <div><dt>Score group</dt><dd>{evaluator.scoreGroupId}</dd></div>
                      <div><dt>Family</dt><dd>{evaluator.familyCode}</dd></div>
                    </dl>
                    <p>{detailResult?.reason ?? result.reason ?? 'Сохранённое обоснование недоступно.'}</p>
                    {detailResult?.evidence.length ? (
                      <ul>
                        {detailResult.evidence.map((evidence, index) => (
                          <li key={`${evidence.field}:${evidence.occurrence}:${index}`}>
                            <code>{evidence.field}</code><q>{evidence.quote}</q>
                          </li>
                        ))}
                      </ul>
                    ) : (
                      <small>{result.hasEvidence ? 'Evidence отмечено, полная структура недоступна.' : 'Structured evidence не записано.'}</small>
                    )}
                  </section>
                ))}
              </div>
            )}
          </section>
        )}
      </div>
    </PushQualitySectionShell>
  );
};

export default PushProblemAssociationsWorkspace;
