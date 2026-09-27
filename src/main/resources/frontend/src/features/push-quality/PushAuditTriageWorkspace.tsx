import { useQuery, useQueryClient } from '@tanstack/react-query';
import {
  AlertTriangle,
  ExternalLink,
  RefreshCw,
  RotateCcw,
} from 'lucide-react';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  useSyncExternalStore,
  type CSSProperties,
  type KeyboardEvent,
} from 'react';
import { SearchInput } from '../../components/SearchInput';
import { TablePagination } from '../../components/table';
import { ToggleGroup } from '../../components/toggle-group';
import { useDebounce } from '../../hooks/useDebounce';
import { useRouter } from '../../hooks/useRouter';
import {
  getPushEvaluationStatus,
  getPushEvaluatorTriageMatrix,
  getPushRowDetail,
} from './api';
import {
  filterPushTriageRows,
  groupPushTriageColumns,
  PUSH_TRIAGE_STATUS_LABELS,
  pushTriageCellAccessibleName,
  pushTriageCellRequiresAttention,
  pushTriageCellText,
  pushTriageCellTone,
  pushTriageRowMatchesCellFilter,
  sortPushTriageRows,
  type PushTriageDirection,
  type PushTriageFilters,
  type PushTriageMode,
  type PushTriageSort,
} from './pushAuditTriageModel';
import type {
  PushEvaluatorTriageMatrixCell,
  PushEvaluatorTriageMatrixColumn,
  PushEvaluatorTriageMatrixRow,
} from './pushQualityApiContract.generated';
import { pushEvaluatorGroupForFamily } from './pushQualityEvaluatorGroups';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import {
  currentPushQualityVisibility,
  pushQualityPollInterval,
  subscribeToPushQualityVisibility,
} from './pushQualityPolling';
import {
  buildPushQualityEvaluatorAnalysisRoute,
  buildPushQualityRowNextRoute,
} from './pushQualityRowNextRoute';
import {
  matchV2EvaluatorStages,
  parseV2EvaluatorResults,
  type V2EvaluatorResult,
} from './pushQualityRowV2Presentation';
import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushInput,
  PushPageState,
  PushSelect,
  PushSpinner,
  PushStatusBadge,
  type PushStatusTone,
} from './PushQualityPlatformUi';
import { PushQualityEvidenceRail } from './PushQualityEvidenceRail';
import { PushQualityResizableRailLayout } from './PushQualityResizableRailLayout';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import type { PushEvaluationResponse, PushRowDetail } from './types';
import styles from './PushAuditTriage.module.css';

const PAGE_SIZES = [25, 50];
const TERMINAL_RUN_STATUSES = new Set([
  'COMPLETED',
  'COMPLETED_WITH_WARNINGS',
  'FAILED',
  'CANCELLED',
]);
const STATUS_ORDER: PushEvaluatorTriageMatrixCell['status'][] = [
  'COMPLETED',
  'ABSTAINED',
  'SKIPPED',
  'UNAVAILABLE',
  'FAILED',
  'NOT_CALCULATED',
];

type SearchUpdate = Record<string, string | number | boolean | null | undefined>;

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

const useMediaQuery = (query: string): boolean => {
  const [matches, setMatches] = useState(() => (
    typeof window !== 'undefined'
    && typeof window.matchMedia === 'function'
    && window.matchMedia(query).matches
  ));

  useEffect(() => {
    if (typeof window.matchMedia !== 'function') return undefined;
    const media = window.matchMedia(query);
    const update = () => setMatches(media.matches);
    update();
    media.addEventListener('change', update);
    return () => media.removeEventListener('change', update);
  }, [query]);

  return matches;
};

const positiveInteger = (value: string | null, fallback: number): number => {
  const parsed = Number.parseInt(value ?? '', 10);
  return Number.isFinite(parsed) && parsed > 0 ? parsed : fallback;
};

const scoreParameter = (value: string | null): number | null => {
  if (value === null || value.trim() === '') return null;
  const parsed = Number(value);
  return Number.isFinite(parsed) && parsed >= 0 && parsed <= 100
    ? parsed
    : null;
};

const formatScore = (
  value: number | null | undefined,
  fractionDigits = 1,
): string => finite(value)
  ? value.toLocaleString('ru-RU', { maximumFractionDigits: fractionDigits })
  : 'Н/Р';

const formatInteger = (value: number): string => value.toLocaleString('ru-RU');

const formatDateTime = (value: string | null | undefined): string => {
  if (!value) return 'Н/Р';
  const parsed = new Date(value);
  if (Number.isNaN(parsed.getTime())) return 'Н/Р';
  return parsed.toLocaleString('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  });
};

const isRateLimitedError = (error: unknown): boolean => (
  error instanceof Error && /(?:\b429\b|rate.?limit)/i.test(error.message)
);

const errorHasStatus = (error: unknown, status: number): boolean => (
  error instanceof Error && new RegExp(`\\b${status}\\b`).test(error.message)
);

const runStatusLabel = (status: string | null | undefined): string => ({
  COMPLETED: 'Завершён',
  COMPLETED_WITH_WARNINGS: 'Завершён с отклонениями',
  RUNNING: 'Выполняется',
  QUEUED: 'В очереди',
  FAILED: 'Ошибка',
  CANCELLED: 'Отменён',
}[status ?? ''] ?? (status ? `Неизвестный статус запуска (${status})` : 'Н/Р'));

const verdictLabel = (verdict: string | null | undefined): string => ({
  PASS: 'Пройдено',
  REVIEW: 'Нужна проверка',
  BLOCK: 'Заблокировано',
  WARN: 'Предупреждение',
}[verdict ?? ''] ?? (verdict ? `Неизвестный вердикт (${verdict})` : 'Н/Р'));

const statusTone = (status: string | null | undefined): PushStatusTone => {
  if (status === 'COMPLETED') return 'success';
  if (status === 'FAILED' || status === 'CANCELLED') return 'danger';
  if (status === 'COMPLETED_WITH_WARNINGS') return 'warning';
  if (status === 'RUNNING' || status === 'QUEUED') return 'informative';
  return 'neutral';
};

const verdictTone = (verdict: string | null | undefined): PushStatusTone => {
  if (verdict === 'PASS') return 'success';
  if (verdict === 'BLOCK') return 'danger';
  if (verdict === 'REVIEW' || verdict === 'WARN') return 'warning';
  return 'neutral';
};

const statusCountTone = (
  status: PushEvaluatorTriageMatrixCell['status'],
): PushStatusTone => {
  if (status === 'COMPLETED') return 'success';
  if (status === 'FAILED') return 'danger';
  if (status === 'UNAVAILABLE') return 'warning';
  return 'neutral';
};

const cellKey = (rowId: string, evaluatorCode: string): string => (
  `${rowId}:${evaluatorCode}`
);

const rowTitle = (item: PushEvaluatorTriageMatrixRow): string => (
  item.row.content?.title?.trim()
  || item.row.id?.trim()
  || `Строка ${item.row.rowNumber}`
);

const rowDescription = (item: PushEvaluatorTriageMatrixRow): string => (
  item.row.content?.description?.trim()
  || item.row.content?.insightDescription?.trim()
  || 'Описание не задано'
);

const latestStage = (
  result: V2EvaluatorResult | null,
  detail: PushRowDetail | undefined,
) => {
  if (!result || !detail) return null;
  return matchV2EvaluatorStages(result, detail.semanticStages).reduce(
    (latest, stage) => (
      !latest || stage.attemptNumber >= latest.attemptNumber ? stage : latest
    ),
    null as PushRowDetail['semanticStages'][number] | null,
  );
};

const TriageSkeleton = () => (
  <div className={styles.triageSkeleton} role="status" aria-label="Собираем матрицу строк и проверок">
    <span className={styles.visuallyHidden}>Собираем матрицу строк и проверок</span>
    <div className={styles.skeletonLedger} aria-hidden="true">
      {Array.from({ length: 8 }, (_, index) => <i key={index} />)}
    </div>
    <div className={styles.skeletonFilters} aria-hidden="true">
      {Array.from({ length: 7 }, (_, index) => <i key={index} />)}
    </div>
    <div className={styles.skeletonMatrix} aria-hidden="true">
      <i className={styles.skeletonRowPane} />
      <div>
        {Array.from({ length: 48 }, (_, index) => <i key={index} />)}
      </div>
    </div>
  </div>
);

type EvidenceRailProps = {
  run: PushEvaluationResponse | undefined;
  row: PushEvaluatorTriageMatrixRow;
  column: PushEvaluatorTriageMatrixColumn;
  cell: PushEvaluatorTriageMatrixCell;
  detail: PushRowDetail | undefined;
  detailPending: boolean;
  detailError: unknown;
  modal: boolean;
  onRetry: () => void;
  onClose: () => void;
};

const EvidenceRail = ({
  run,
  row,
  column,
  cell,
  detail,
  detailPending,
  detailError,
  modal,
  onRetry,
  onClose,
}: EvidenceRailProps) => {
  const result = useMemo(() => (
    parseV2EvaluatorResults(detail?.displayMetrics).find(
      item => item.evaluatorCode === column.evaluatorCode,
    ) ?? null
  ), [column.evaluatorCode, detail?.displayMetrics]);
  const stage = useMemo(
    () => latestStage(result, detail),
    [detail, result],
  );
  const version = run?.evaluatorPlan?.bindings.find(
    binding => binding.evaluatorCode === column.evaluatorCode,
  )?.evaluatorVersion;
  const sourceState = detail?.sourceState ?? row.row.sourceState;
  const contentVisibility = detail?.contentVisibility ?? row.row.contentVisibility;
  const sourceContentAvailable = sourceState === 'AVAILABLE'
    && contentVisibility === 'FULL'
    && Boolean(detail?.content ?? row.row.content);
  const staleEvaluatorVersion = result && version
    ? result.evaluatorVersion !== version
    : false;
  const baseRowHref = buildPushQualityRowNextRoute({
    runId: run?.runId ?? '',
    rowId: row.row.rowId,
    rowEvaluationId: row.row.latestRowEvaluationId ?? undefined,
  });
  const rowUrl = new URL(baseRowHref, 'http://localhost');
  if (run?.projectId) rowUrl.searchParams.set('projectId', run.projectId);
  const rowHref = buildPushQualityEvaluatorAnalysisRoute(
    `${rowUrl.pathname}${rowUrl.search}`,
    column.evaluatorCode,
  );
  const evaluatorHref = `/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(
    column.evaluatorCode,
  )}${run?.projectId ? `?projectId=${encodeURIComponent(run.projectId)}` : ''}`;

  return (
    <PushQualityEvidenceRail
      headingId="push-triage-evidence-heading"
      focusKey={`${row.row.rowId}:${column.evaluatorCode}`}
      eyebrow="Доказательства"
      title={`Строка ${row.row.rowNumber} × ${column.evaluatorCode}`}
      subtitle={column.evaluatorName}
      modal={modal}
      classNames={{
        rail: styles.evidenceRail,
        header: styles.railHeader,
        eyebrow: styles.eyebrow,
        scroll: styles.railScroll,
        footer: styles.railActions,
      }}
      testId="push-triage-evidence"
      footer={(
        <>
          <PushButton as="a" href={rowHref} appearance="primary" icon={<ExternalLink aria-hidden="true" />}>
            Открыть строку
          </PushButton>
          <PushButton as="a" href={evaluatorHref} appearance="secondary">
            Открыть проверку
          </PushButton>
        </>
      )}
      onClose={onClose}
    >
        <section className={styles.railSection}>
          <h3>Исходная строка</h3>
          <dl className={styles.definitionList}>
            <div><dt>Состояние источника</dt><dd><code>{sourceState}</code></dd></div>
            <div><dt>Видимость</dt><dd><code>{contentVisibility}</code></dd></div>
          </dl>
          {!sourceContentAvailable ? (
            <PushFeedbackBanner
              intent="warning"
              title={sourceState === 'EXPIRED'
                ? 'Исходный текст удалён по правилам хранения'
                : 'Содержимое строки скрыто'}
            >
              <PushFeedbackBody>
                <span>Карта результатов и сохранённые данные остаются доступны; клиент не восстанавливает скрытый текст.</span>
              </PushFeedbackBody>
            </PushFeedbackBanner>
          ) : (
            <dl className={styles.sourceContent}>
              <div>
                <dt>Push</dt>
                <dd><strong>{detail?.content?.title ?? row.row.content?.title ?? 'Н/Р'}</strong></dd>
                <dd>{detail?.content?.description ?? row.row.content?.description ?? 'Н/Р'}</dd>
              </div>
              {(detail?.content?.insightTitle || row.row.content?.insightTitle) && (
                <div>
                  <dt>Дополнительный контекст</dt>
                  <dd><strong>{detail?.content?.insightTitle ?? row.row.content?.insightTitle}</strong></dd>
                  <dd>{detail?.content?.insightDescription ?? row.row.content?.insightDescription ?? 'Н/Р'}</dd>
                </div>
              )}
            </dl>
          )}
        </section>

        <section className={styles.railSection}>
          <h3>Проверка</h3>
          <dl className={styles.definitionList}>
            <div><dt>Код</dt><dd><code>{column.evaluatorCode}</code></dd></div>
            <div><dt>Группа</dt><dd>{pushEvaluatorGroupForFamily(column.familyCode).label}</dd></div>
            <div><dt>Семейство</dt><dd><code>{column.familyCode}</code></dd></div>
            <div><dt>Группа оценки</dt><dd><code>{column.scoreGroupId}</code></dd></div>
            <div><dt>Версия</dt><dd>{version ? `v${version}` : 'Н/Р'}</dd></div>
          </dl>
          {column.evaluatorDescription && <p className={styles.railCopy}>{column.evaluatorDescription}</p>}
          {staleEvaluatorVersion && (
            <PushFeedbackBanner intent="warning" title="Версия результата отличается от зафиксированного плана">
              <PushFeedbackBody>
                <span>Результат v{result.evaluatorVersion}; ожидается v{version}. Не используйте его как актуальное решение без проверки происхождения данных.</span>
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
        </section>

        <section className={styles.railSection}>
          <div className={styles.railSectionHeading}>
            <h3>Результат</h3>
            <PushStatusBadge tone={statusCountTone(cell.status)}>
              {PUSH_TRIAGE_STATUS_LABELS[cell.status]}
            </PushStatusBadge>
          </div>
          <div className={styles.resultScore} data-tone={pushTriageCellTone(cell, 'score')}>
            <span>{formatScore(cell.score, 0)}</span>
            <small>{finite(cell.score) ? 'из 100' : 'без числовой оценки'}</small>
          </div>

          {detailPending && <PushSpinner label="Загружаем доказательства" />}
          {detailError && (
            <PushFeedbackBanner
              intent="error"
              title={isRateLimitedError(detailError)
                ? 'Сервер ограничил частоту detail-запросов'
                : 'Детали строки недоступны'}
            >
              <PushFeedbackBody>
                <span>Сводный статус ячейки сохранён.</span>
                <PushButton size="small" appearance="secondary" onClick={onRetry}>
                  Повторить
                </PushButton>
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {!detailPending && !detailError && (
            <>
              {!result && (
                <PushFeedbackBanner intent="warning" title="Структурированный результат недоступен">
                  <PushFeedbackBody>
                    <span>Показан безопасный сводный статус из матрицы; detail-response не содержит результата этой проверки.</span>
                  </PushFeedbackBody>
                </PushFeedbackBanner>
              )}
              {result && (
                <dl className={styles.definitionList}>
                  <div><dt>Применимость</dt><dd><code>{result.applicability}</code></dd></div>
                  <div><dt>Результат обработки</dt><dd><code>{result.outcomeCode ?? 'Н/Р'}</code></dd></div>
                  <div><dt>Выполнение</dt><dd><code>{result.executionStatus}</code></dd></div>
                </dl>
              )}
              <p className={styles.reasonText}>
                {result?.reason
                  ?? (cell.hasEvidence
                    ? 'Структурное обоснование не прочитано клиентом.'
                    : 'Доказательства для этого результата не записаны.')}
              </p>
              {result?.evidence.length ? (
                <ul className={styles.evidenceList}>
                  {result.evidence.map((evidence, index) => (
                    <li key={`${evidence.field}:${evidence.occurrence}:${index}`}>
                      <code>{evidence.field}</code>
                      <q>{evidence.quote}</q>
                    </li>
                  ))}
                </ul>
              ) : null}
            </>
          )}
        </section>

        <section className={styles.railSection}>
          <h3>Выполнение</h3>
          <dl className={styles.definitionList}>
            <div><dt>Статус</dt><dd><code>{stage?.status ?? result?.executionStatus ?? cell.status}</code></dd></div>
            <div><dt>Модель</dt><dd>{stage?.modelFingerprint ?? detail?.lineage.modelFingerprint ?? 'Н/Р'}</dd></div>
            <div><dt>Токены</dt><dd>{stage ? `${formatInteger(stage.inputTokens)} + ${formatInteger(stage.outputTokens)}` : 'Н/Р'}</dd></div>
            <div><dt>Задержка</dt><dd>{stage ? `${formatInteger(stage.latencyMillis)} мс` : 'Н/Р'}</dd></div>
            <div><dt>Попытка</dt><dd>{stage?.attemptNumber ?? 'Н/Р'}</dd></div>
            <div><dt>Начато</dt><dd>{formatDateTime(stage?.startedAt)}</dd></div>
            <div><dt>Завершено</dt><dd>{formatDateTime(stage?.completedAt)}</dd></div>
            <div><dt>Идентификатор выполнения</dt><dd><code>{stage?.semanticExecutionId ?? detail?.semanticExecutionRef ?? 'Н/Р'}</code></dd></div>
            <div><dt>Происхождение</dt><dd>{detail ? `профиль ${detail.lineage.profileVersion ?? '—'} · запрос ${detail.lineage.promptVersion ?? '—'} · правила ${detail.lineage.rubricVersion ?? '—'}` : 'Н/Р'}</dd></div>
          </dl>
        </section>
    </PushQualityEvidenceRail>
  );
};

export const PushAuditTriageWorkspace = ({ runId }: { runId: string }) => {
  const { navigate, pathname, replace, search } = useRouter();
  const queryClient = useQueryClient();
  const overlayEvidence = useMediaQuery('(max-width: 1279px)');
  const pageRef = useRef<HTMLDivElement>(null);
  const matrixRef = useRef<HTMLDivElement>(null);
  const matrixHeadingRef = useRef<HTMLHeadingElement>(null);
  const selectedTriggerRef = useRef<HTMLElement | null>(null);
  const pendingFocusRef = useRef<{
    key?: string;
    trigger?: HTMLElement | null;
  } | null>(null);
  const groupHeaderRefs = useRef<Record<string, HTMLTableCellElement | null>>({});
  const [selectionAnnouncement, setSelectionAnnouncement] = useState('');
  const visibility = useSyncExternalStore(
    subscribeToPushQualityVisibility,
    currentPushQualityVisibility,
    (): DocumentVisibilityState => 'visible',
  );
  const parameters = useMemo(() => new URLSearchParams(search), [search]);
  const page = positiveInteger(parameters.get('page'), 1);
  const requestedSize = positiveInteger(parameters.get('size'), 25);
  const pageSize = PAGE_SIZES.includes(requestedSize) ? requestedSize : 25;
  const mode: PushTriageMode = parameters.get('mode') === 'state' ? 'state' : 'score';
  const sort: PushTriageSort = (
    ['row-number', 'row-score', 'attention', 'worst-score'].includes(
      parameters.get('sort') ?? '',
    ) ? parameters.get('sort') : 'row-number'
  ) as PushTriageSort;
  const direction: PushTriageDirection = parameters.get('direction') === 'desc'
    ? 'desc'
    : parameters.get('direction') === 'asc'
      ? 'asc'
      : sort === 'attention' ? 'desc' : 'asc';
  const query = parameters.get('q') ?? '';
  const groupFilter = parameters.get('macroGroup')
    ?? parameters.get('group')
    ?? '';
  const familyFilter = parameters.get('family') ?? '';
  const evaluatorFilter = parameters.get('evaluator') ?? '';
  const selectedRowId = parameters.get('rowId') ?? '';
  const selectedEvaluatorCode = parameters.get('evaluatorCode') ?? '';
  const filters: PushTriageFilters = {
    query,
    attentionOnly: parameters.get('attention') === '1',
    systemVerdict: parameters.get('systemVerdict') ?? '',
    effectiveVerdict: parameters.get('effectiveVerdict')
      ?? parameters.get('verdict')
      ?? '',
    severity: parameters.get('severity') ?? '',
    reviewState: parameters.get('reviewState')
      ?? parameters.get('review')
      ?? '',
    duplicate: parameters.get('duplicate') ?? '',
    clusterId: parameters.get('clusterId') ?? '',
    resultPresence: parameters.get('resultPresence') ?? '',
    status: parameters.get('cellStatus') ?? '',
    minimumScore: scoreParameter(parameters.get('minScore')),
    maximumScore: scoreParameter(parameters.get('maxScore')),
  };
  const advancedFilterFromUrl = Boolean(
    groupFilter
    || familyFilter
    || evaluatorFilter
    || filters.status
    || filters.minimumScore !== null
    || filters.maximumScore !== null,
  );
  const [advancedFiltersOpen, setAdvancedFiltersOpen] = useState(
    advancedFilterFromUrl,
  );

  useEffect(() => {
    if (advancedFilterFromUrl) setAdvancedFiltersOpen(true);
  }, [advancedFilterFromUrl]);

  const updateSearch = useCallback((updates: SearchUpdate) => {
    const next = new URLSearchParams(search);
    Object.entries(updates).forEach(([key, value]) => {
      if (value === null || value === undefined || value === '' || value === false) {
        next.delete(key);
      } else {
        next.set(key, value === true ? '1' : String(value));
      }
    });
    const serialized = next.toString();
    replace(`${pathname}${serialized ? `?${serialized}` : ''}`);
  }, [pathname, replace, search]);

  const updateFilters = useCallback((updates: SearchUpdate) => {
    updateSearch({ ...updates, page: null });
  }, [updateSearch]);

  const [searchDraft, setSearchDraft] = useState(query);
  const debouncedSearch = useDebounce(searchDraft, 300);

  useEffect(() => {
    setSearchDraft(query);
  }, [query]);

  useEffect(() => {
    if (debouncedSearch === query) return;
    updateFilters({ q: debouncedSearch });
  }, [debouncedSearch, query, updateFilters]);

  const runQuery = useQuery({
    queryKey: pushQualityKeys.run(runId),
    queryFn: () => getPushEvaluationStatus(runId),
    retry: false,
    refetchInterval: state => {
      if (state.state.error) return false;
      const status = state.state.data?.status;
      return pushQualityPollInterval(
        Boolean(status && !TERMINAL_RUN_STATUSES.has(status)),
        visibility,
      );
    },
    refetchIntervalInBackground: true,
    ...pushIdentityQuery,
  });
  const matrixQuery = useQuery({
    queryKey: pushQualityKeys.triageMatrix(runId, page - 1, pageSize, []),
    queryFn: () => getPushEvaluatorTriageMatrix(runId, page - 1, pageSize),
    enabled: Boolean(runQuery.data),
    retry: false,
    refetchInterval: state => {
      if (state.state.error) return false;
      return pushQualityPollInterval(
        Boolean(runQuery.data?.status
          && !TERMINAL_RUN_STATUSES.has(runQuery.data.status)),
        visibility,
      );
    },
    refetchIntervalInBackground: true,
    ...pushIdentityQuery,
  });

  const matrix = matrixQuery.data;

  useEffect(() => {
    if (!matrix || matrix.totalPages <= 1) return;
    const adjacentPages = [page - 2, page].filter(
      candidate => candidate >= 0 && candidate < matrix.totalPages,
    );
    adjacentPages.forEach(adjacentPage => {
      void queryClient.prefetchQuery({
        queryKey: pushQualityKeys.triageMatrix(
          runId,
          adjacentPage,
          pageSize,
          [],
        ),
        queryFn: () => getPushEvaluatorTriageMatrix(
          runId,
          adjacentPage,
          pageSize,
        ),
        ...pushIdentityQuery,
      });
    });
  }, [matrix, page, pageSize, queryClient, runId]);
  const allGroups = useMemo(
    () => groupPushTriageColumns(matrix?.columns ?? []),
    [matrix?.columns],
  );
  const allFamilies = useMemo(() => Array.from(new Set(
    (matrix?.columns ?? [])
      .filter(column => !groupFilter
        || pushEvaluatorGroupForFamily(column.familyCode).groupCode === groupFilter)
      .map(column => column.familyCode),
  )).sort((left, right) => left.localeCompare(right)), [groupFilter, matrix?.columns]);
  const visibleColumns = useMemo(() => (matrix?.columns ?? []).filter(column => {
    const group = pushEvaluatorGroupForFamily(column.familyCode);
    return (!groupFilter || group.groupCode === groupFilter)
      && (!familyFilter || column.familyCode === familyFilter)
      && (!evaluatorFilter || column.evaluatorCode === evaluatorFilter);
  }), [evaluatorFilter, familyFilter, groupFilter, matrix?.columns]);
  const visibleColumnCodes = useMemo(
    () => new Set(visibleColumns.map(column => column.evaluatorCode)),
    [visibleColumns],
  );
  const visibleGroups = useMemo(
    () => groupPushTriageColumns(visibleColumns),
    [visibleColumns],
  );

  useEffect(() => {
    const corrections: SearchUpdate = {};
    const legacyGroup = parameters.get('group');
    const legacyVerdict = parameters.get('verdict');
    const legacyReview = parameters.get('review');
    if (!parameters.has('macroGroup') && legacyGroup) {
      corrections.macroGroup = legacyGroup;
      corrections.group = null;
    }
    if (!parameters.has('effectiveVerdict') && legacyVerdict) {
      corrections.effectiveVerdict = legacyVerdict;
      corrections.verdict = null;
    }
    if (!parameters.has('reviewState') && legacyReview) {
      corrections.reviewState = legacyReview;
      corrections.review = null;
    }
    if (matrix && matrix.totalPages > 0 && page > matrix.totalPages) {
      corrections.page = matrix.totalPages === 1 ? null : matrix.totalPages;
      corrections.rowId = null;
      corrections.evaluatorCode = null;
    }
    if (matrix && groupFilter && !allGroups.some(
      group => group.definition.groupCode === groupFilter,
    )) {
      corrections.macroGroup = null;
      corrections.group = null;
      corrections.family = null;
      corrections.evaluator = null;
    }
    if (matrix && familyFilter && !allFamilies.includes(familyFilter)) {
      corrections.family = null;
      corrections.evaluator = null;
    }
    if (matrix && evaluatorFilter && !matrix.columns.some(
      column => column.evaluatorCode === evaluatorFilter,
    )) {
      corrections.evaluator = null;
    }
    if (Object.keys(corrections).length > 0) updateSearch(corrections);
  }, [
    allFamilies,
    allGroups,
    evaluatorFilter,
    familyFilter,
    groupFilter,
    matrix,
    page,
    parameters,
    updateSearch,
  ]);
  const scoreBelow = matrix?.attentionScoreBelow ?? 95;
  const projectedRows = useMemo(() => (matrix?.items ?? []).map(item => {
    const cells = item.cells.filter(cell => visibleColumnCodes.has(cell.evaluatorCode));
    const numericScores = cells.flatMap(cell => finite(cell.score) ? [cell.score] : []);
    return {
      ...item,
      cells,
      attentionCount: cells.filter(
        cell => pushTriageCellRequiresAttention(cell, scoreBelow),
      ).length,
      worstNumericScore: numericScores.length ? Math.min(...numericScores) : null,
    };
  }), [matrix?.items, scoreBelow, visibleColumnCodes]);
  const visibleRows = useMemo(() => sortPushTriageRows(
    filterPushTriageRows(projectedRows, filters, scoreBelow),
    sort,
    direction,
  ), [direction, filters, projectedRows, scoreBelow, sort]);

  const selectedRow = matrix?.items.find(
    item => item.row.rowId === selectedRowId,
  ) ?? null;
  const selectedColumn = matrix?.columns.find(
    column => column.evaluatorCode === selectedEvaluatorCode,
  ) ?? null;
  const selectedCell = selectedRow?.cells.find(
    cell => cell.evaluatorCode === selectedEvaluatorCode,
  ) ?? null;
  const selectionIsVisible = visibleRows.some(item => (
    item.row.rowId === selectedRowId
    && item.cells.some(cell => cell.evaluatorCode === selectedEvaluatorCode)
  ));

  const selectedDetailQuery = useQuery({
    queryKey: pushQualityKeys.row(
      runId,
      selectedRow?.row.rowId ?? 'not-selected',
      selectedRow?.row.latestRowEvaluationId,
    ),
    queryFn: () => getPushRowDetail(
      runId,
      selectedRow!.row.rowId,
      selectedRow!.row.latestRowEvaluationId ?? undefined,
    ),
    enabled: Boolean(selectedRow && selectedColumn && selectedCell),
    retry: false,
    refetchInterval: state => {
      if (state.state.error) return false;
      return pushQualityPollInterval(
        Boolean(runQuery.data?.status
          && !TERMINAL_RUN_STATUSES.has(runQuery.data.status)),
        visibility,
      );
    },
    refetchIntervalInBackground: true,
    ...pushIdentityQuery,
  });

  const focusMatrixTarget = useCallback((
    preferredKey?: string,
    preferredTrigger?: HTMLElement | null,
  ) => {
    const candidates = preferredKey
      ? Array.from(pageRef.current?.querySelectorAll<HTMLElement>(
        `[data-cell-key="${preferredKey}"]`,
      ) ?? [])
      : Array.from(pageRef.current?.querySelectorAll<HTMLElement>(
        '[data-cell-key]',
      ) ?? []);
    const target = preferredTrigger?.isConnected
      ? preferredTrigger
      : candidates.find(candidate => candidate.offsetParent !== null)
        ?? matrixHeadingRef.current
        ?? candidates[0]
        ?? matrixRef.current;
    target?.focus();
    selectedTriggerRef.current = null;
  }, []);

  useEffect(() => {
    if (selectedRowId || selectedEvaluatorCode || !pendingFocusRef.current) return undefined;
    const pending = pendingFocusRef.current;
    const frame = window.requestAnimationFrame(() => {
      focusMatrixTarget(pending.key, pending.trigger);
      if (pendingFocusRef.current === pending) pendingFocusRef.current = null;
    });
    return () => window.cancelAnimationFrame(frame);
  }, [focusMatrixTarget, selectedEvaluatorCode, selectedRowId]);

  useEffect(() => {
    if (!matrix || !selectedRowId || !selectedEvaluatorCode) return;
    if (!selectedRow || !selectedColumn || !selectedCell || !selectionIsVisible) {
      setSelectionAnnouncement(
        'Панель доказательств закрыта: выбранная ячейка больше не видна в текущем срезе.',
      );
      pendingFocusRef.current = {};
      updateSearch({ rowId: null, evaluatorCode: null });
    }
  }, [
    focusMatrixTarget,
    matrix,
    selectionIsVisible,
    selectedCell,
    selectedColumn,
    selectedEvaluatorCode,
    selectedRow,
    selectedRowId,
    updateSearch,
  ]);

  const closeEvidence = useCallback(() => {
    const previousKey = cellKey(selectedRowId, selectedEvaluatorCode);
    const previousTrigger = selectedTriggerRef.current;
    setSelectionAnnouncement('Панель доказательств закрыта.');
    pendingFocusRef.current = { key: previousKey, trigger: previousTrigger };
    updateSearch({ rowId: null, evaluatorCode: null });
  }, [selectedEvaluatorCode, selectedRowId, updateSearch]);

  const selectCell = useCallback((
    row: PushEvaluatorTriageMatrixRow,
    column: PushEvaluatorTriageMatrixColumn,
  ) => {
    updateSearch({
      rowId: row.row.rowId,
      evaluatorCode: column.evaluatorCode,
    });
  }, [updateSearch]);

  const focusCell = useCallback((rowIndex: number, columnIndex: number) => {
    const boundedRow = Math.max(0, Math.min(visibleRows.length - 1, rowIndex));
    const boundedColumn = Math.max(0, Math.min(visibleColumns.length - 1, columnIndex));
    matrixRef.current?.querySelector<HTMLElement>(
      `[data-cell-row="${boundedRow}"][data-cell-column="${boundedColumn}"]`,
    )?.focus();
  }, [visibleColumns.length, visibleRows.length]);

  const handleCellKeyDown = useCallback((
    event: KeyboardEvent<HTMLButtonElement>,
    rowIndex: number,
    columnIndex: number,
  ) => {
    if (event.key === 'Escape' && selectedCell) {
      event.preventDefault();
      closeEvidence();
      return;
    }
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      const row = visibleRows[rowIndex];
      const column = visibleColumns[columnIndex];
      if (row && column) selectCell(row, column);
      return;
    }
    let nextRow = rowIndex;
    let nextColumn = columnIndex;
    if (event.ctrlKey && event.key === 'Home') {
      nextRow = 0;
      nextColumn = 0;
    } else if (event.ctrlKey && event.key === 'End') {
      nextRow = visibleRows.length - 1;
      nextColumn = visibleColumns.length - 1;
    } else if (event.key === 'ArrowUp') nextRow -= 1;
    else if (event.key === 'ArrowDown') nextRow += 1;
    else if (event.key === 'ArrowLeft') nextColumn -= 1;
    else if (event.key === 'ArrowRight') nextColumn += 1;
    else if (event.key === 'Home') nextColumn = 0;
    else if (event.key === 'End') nextColumn = visibleColumns.length - 1;
    else return;
    event.preventDefault();
    focusCell(nextRow, nextColumn);
  }, [
    closeEvidence,
    focusCell,
    selectCell,
    selectedCell,
    visibleColumns,
    visibleRows,
  ]);

  const statusCounts = useMemo(() => {
    const counts = new Map(STATUS_ORDER.map(status => [status, 0]));
    projectedRows.forEach(item => item.cells.forEach(cell => {
      counts.set(cell.status, (counts.get(cell.status) ?? 0) + 1);
    }));
    return counts;
  }, [projectedRows]);
  const pageAttentionCount = projectedRows.reduce(
    (total, item) => total + item.attentionCount,
    0,
  );
  const absentResultCount = projectedRows.reduce(
    (total, item) => total + item.cells.filter(
      cell => cell.resultPresence === 'ABSENT',
    ).length,
    0,
  );
  const evaluatorCount = matrix?.columns.length
    ?? runQuery.data?.evaluatorPlan?.bindings.length
    ?? 0;
  const expectedCellCount = matrix?.columns.reduce(
    (total, column) => total + column.expectedRows,
    0,
  ) ?? ((runQuery.data?.totalRows ?? 0) * evaluatorCount);
  const observedCellCount = matrix?.columns.reduce(
    (total, column) => total + column.observedRows,
    0,
  ) ?? 0;
  const scoredCellCount = matrix?.columns.reduce(
    (total, column) => total + column.scoredRows,
    0,
  ) ?? 0;
  const failedCellCount = matrix?.columns.reduce(
    (total, column) => total + column.failedRows,
    0,
  ) ?? 0;
  const missingCellCount = matrix?.columns.reduce(
    (total, column) => total + column.missingRows,
    0,
  ) ?? 0;
  const completenessPercent = expectedCellCount > 0
    ? observedCellCount / expectedCellCount * 100
    : 0;
  const pageStatusDenominator = Array.from(statusCounts.values()).reduce(
    (total, count) => total + count,
    0,
  );
  const pageVerdictCounts = projectedRows.reduce(
    (counts, item) => {
      const verdict = item.row.effectiveVerdict;
      if (verdict === 'PASS' || verdict === 'REVIEW' || verdict === 'BLOCK') {
        counts[verdict] += 1;
      }
      return counts;
    },
    { PASS: 0, REVIEW: 0, BLOCK: 0 },
  );
  const visibleCellCount = projectedRows.length * visibleColumns.length;
  const hasCellFilter = Boolean(
    filters.status
    || filters.resultPresence
    || filters.attentionOnly
    || filters.minimumScore !== null
    || filters.maximumScore !== null,
  );
  const hasFilters = Boolean(
    filters.query
    || filters.attentionOnly
    || filters.systemVerdict
    || filters.effectiveVerdict
    || filters.severity
    || filters.reviewState
    || filters.duplicate
    || filters.clusterId
    || filters.resultPresence
    || filters.status
    || filters.minimumScore !== null
    || filters.maximumScore !== null
    || groupFilter
    || familyFilter
    || evaluatorFilter
    || sort !== 'row-number'
    || direction !== 'asc'
    || mode !== 'score',
  );
  const resetFilters = useCallback(() => updateFilters({
    q: null,
    attention: null,
    systemVerdict: null,
    effectiveVerdict: null,
    verdict: null,
    severity: null,
    reviewState: null,
    review: null,
    duplicate: null,
    clusterId: null,
    resultPresence: null,
    cellStatus: null,
    minScore: null,
    maxScore: null,
    macroGroup: null,
    group: null,
    family: null,
    evaluator: null,
    sort: null,
    direction: null,
    mode: null,
  }), [updateFilters]);

  const runHref = `/ai-agent-testing/push-quality/${encodeURIComponent(runId)}`
    + (runQuery.data?.projectId
      ? `?projectId=${encodeURIComponent(runQuery.data.projectId)}`
      : '');
  const checkMatrixHref = '/ai-agent-testing/push-quality/check-matrix'
    + (runQuery.data?.projectId
      ? `?projectId=${encodeURIComponent(runQuery.data.projectId)}`
      : '');
  const runIsActive = Boolean(runQuery.data?.status
    && !TERMINAL_RUN_STATUSES.has(runQuery.data.status));

  const matrixContent = (
    <main className={styles.matrixWorkspace}>
      <div className={styles.matrixHeading}>
        <div>
          <span className={styles.eyebrow}>Триаж строк</span>
          <h1 ref={matrixHeadingRef} tabIndex={-1}>Карта результатов «строки × проверки»</h1>
          <p>
            {visibleRows.length} из {projectedRows.length} строк на текущей странице · {visibleColumns.length} проверок
          </p>
        </div>
        <div className={styles.matrixHeadingMeta} aria-live="polite">
          <span>
            {matrixQuery.isFetching && !matrixQuery.isPending ? 'Обновляем · ' : ''}
            {formatInteger(visibleCellCount)} загруженных ячеек
          </span>
          <span>{formatInteger(pageAttentionCount)} требуют внимания</span>
          <a href={runHref}>Табличный список результатов</a>
        </div>
      </div>

      <nav className={styles.groupJumps} aria-label="Перейти к макрогруппе">
        {visibleGroups.map(group => (
          <PushButton
            key={group.definition.groupCode}
            appearance="transparent"
            size="small"
            onClick={() => groupHeaderRefs.current[
              group.definition.groupCode
            ]?.scrollIntoView({ block: 'nearest', inline: 'center' })}
          >
            {group.definition.label}
            <span>{group.columns.length}</span>
          </PushButton>
        ))}
      </nav>

      {visibleColumns.length === 0 ? (
        <PushPageState
          kind="no-results"
          title="Нет проверок для выбранного среза"
          description="Сбросьте фильтр макрогруппы или проверки."
          actionLabel="Сбросить фильтры"
          onAction={resetFilters}
        />
      ) : visibleRows.length === 0 ? (
        <PushPageState
          kind="no-results"
          title="На текущей странице строк не найдено"
          description="Фильтры применяются к загруженной странице. Сбросьте их или перейдите на другую страницу."
          actionLabel="Сбросить фильтры"
          onAction={resetFilters}
        />
      ) : (
        <>
          <div
            ref={matrixRef}
            className={styles.matrixScroller}
            data-push-quality-scroll-container="true"
            tabIndex={-1}
          >
            <table
              className={styles.matrixTable}
              style={{
                '--matrix-width': `${Math.max(286 + (visibleColumns.length * 72), 1)}px`,
              } as CSSProperties}
            >
              <caption className={styles.visuallyHidden}>
                Матрица результатов проверок push-строк. Стрелки перемещают фокус, Enter открывает доказательства.
              </caption>
              <colgroup>
                <col className={styles.rowColumn} />
                {visibleColumns.map(column => (
                  <col key={column.evaluatorCode} className={styles.evaluatorColumn} />
                ))}
              </colgroup>
              <thead>
                <tr>
                  <th className={styles.rowHeaderCell} rowSpan={2} scope="col">
                    Строка / push
                  </th>
                  {visibleGroups.map(group => (
                    <th
                      key={group.definition.groupCode}
                      ref={node => {
                        groupHeaderRefs.current[group.definition.groupCode] = node;
                      }}
                      className={styles.groupHeader}
                      colSpan={group.columns.length}
                      scope="colgroup"
                      data-group-code={group.definition.groupCode}
                    >
                      {group.definition.label}
                      <span>{group.columns.length}</span>
                    </th>
                  ))}
                </tr>
                <tr>
                  {visibleColumns.map(column => (
                    <th
                      key={column.evaluatorCode}
                      className={styles.evaluatorHeader}
                      scope="col"
                    >
                      <details className={styles.evaluatorMetadata}>
                        <summary aria-label={`Подробнее о проверке ${column.evaluatorCode} «${column.evaluatorName}»`}>
                          <code>{column.evaluatorCode}</code>
                          <span>{column.evaluatorName}</span>
                        </summary>
                        <div>
                          <strong>{column.evaluatorName}</strong>
                          {column.evaluatorDescription && <p>{column.evaluatorDescription}</p>}
                          <dl>
                            <div><dt>Family</dt><dd><code>{column.familyCode}</code></dd></div>
                            <div><dt>Score group</dt><dd><code>{column.scoreGroupId}</code></dd></div>
                            <div><dt>Coverage</dt><dd>{formatScore(column.coveragePercent)}%</dd></div>
                            <div><dt>Observed</dt><dd>{formatInteger(column.observedRows)} / {formatInteger(column.expectedRows)}</dd></div>
                            <div><dt>Средний score</dt><dd>{formatScore(column.averageScore)}</dd></div>
                            <div><dt>Статус</dt><dd><code>{column.status}</code></dd></div>
                          </dl>
                        </div>
                      </details>
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {visibleRows.map((item, rowIndex) => (
                  <tr key={item.row.rowId}>
                    <th className={styles.rowIdentity} scope="row">
                      <div className={styles.rowNumber}>{item.row.rowNumber}</div>
                      <div className={styles.rowCopy}>
                        <strong title={rowTitle(item)}>{rowTitle(item)}</strong>
                        <span title={rowDescription(item)}>{rowDescription(item)}</span>
                      </div>
                      <div className={styles.rowMetrics}>
                        <span>{formatScore(item.row.qualityScore)}</span>
                        <PushStatusBadge tone={verdictTone(item.row.effectiveVerdict)}>
                          {verdictLabel(item.row.effectiveVerdict)}
                        </PushStatusBadge>
                        <span
                          className={styles.rowCompletion}
                          title={`${item.row.completedChecks} из ${item.row.totalChecks} проверок завершено`}
                        >
                          {item.row.completedChecks}/{item.row.totalChecks}
                        </span>
                        {(item.row.requiresHumanReview
                          || item.row.reviewState !== 'UNREVIEWED') && (
                          <span
                            className={styles.manualReviewMarker}
                            title={`Ручная проверка: ${item.row.reviewState}`}
                            aria-label={`Ручная проверка: ${item.row.reviewState}`}
                          >R</span>
                        )}
                        {item.attentionCount > 0 && (
                          <span className={styles.attentionCount}>
                            <AlertTriangle aria-hidden="true" /> {item.attentionCount}
                          </span>
                        )}
                      </div>
                    </th>
                    {visibleColumns.map((column, columnIndex) => {
                      const cell = item.cells.find(
                        candidate => candidate.evaluatorCode === column.evaluatorCode,
                      );
                      if (!cell) return <td key={column.evaluatorCode} />;
                      const selected = selectedRowId === item.row.rowId
                        && selectedEvaluatorCode === column.evaluatorCode;
                      const filterMatch = !hasCellFilter
                        || pushTriageRowMatchesCellFilter(cell, filters, scoreBelow);
                      return (
                        <td key={column.evaluatorCode} className={styles.cellSlot}>
                          <PushButton
                            appearance="transparent"
                            className={styles.matrixCell}
                            data-cell-key={cellKey(item.row.rowId, column.evaluatorCode)}
                            data-cell-row={rowIndex}
                            data-cell-column={columnIndex}
                            data-tone={pushTriageCellTone(cell, mode)}
                            data-status={cell.status}
                            data-presence={cell.resultPresence}
                            data-filter-match={hasCellFilter ? String(filterMatch) : undefined}
                            data-selected={selected || undefined}
                            aria-label={pushTriageCellAccessibleName(
                              item,
                              column,
                              cell,
                              scoreBelow,
                            )}
                            aria-pressed={selected}
                            tabIndex={selected || (!selectionIsVisible && rowIndex === 0 && columnIndex === 0) ? 0 : -1}
                            onFocus={event => {
                              selectedTriggerRef.current = event.currentTarget;
                            }}
                            onClick={() => selectCell(item, column)}
                            onKeyDown={event => handleCellKeyDown(event, rowIndex, columnIndex)}
                          >
                            <span>{pushTriageCellText(cell, mode)}</span>
                            {cell.hasEvidence && <i aria-hidden="true" />}
                          </PushButton>
                        </td>
                      );
                    })}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          <div className={styles.mobileRows} aria-label="Строки и проверки">
            {visibleRows.map(item => (
              <article key={item.row.rowId} className={styles.mobileRowCard}>
                <header>
                  <div><span>Строка {item.row.rowNumber}</span><strong>{rowTitle(item)}</strong></div>
                  <span className={styles.mobileRowScore}>{formatScore(item.row.qualityScore)}</span>
                </header>
                <p>{rowDescription(item)}</p>
                <div className={styles.mobileRowMeta}>
                  <PushStatusBadge tone={verdictTone(item.row.effectiveVerdict)}>
                    {verdictLabel(item.row.effectiveVerdict)}
                  </PushStatusBadge>
                  <span>{item.row.completedChecks}/{item.row.totalChecks} завершено</span>
                  <span>{item.attentionCount} требуют внимания</span>
                  {(item.row.requiresHumanReview || item.row.reviewState !== 'UNREVIEWED')
                    && <span>Ручной review: {item.row.reviewState}</span>}
                </div>
                <details className={styles.mobileCheckDisclosure}>
                  <summary>Показать {visibleColumns.length} проверок</summary>
                  <div className={styles.mobileChecks}>
                    {visibleColumns.map(column => {
                      const cell = item.cells.find(
                        candidate => candidate.evaluatorCode === column.evaluatorCode,
                      );
                      if (!cell) return null;
                      const selected = selectedRowId === item.row.rowId
                        && selectedEvaluatorCode === column.evaluatorCode;
                      const filterMatch = !hasCellFilter
                        || pushTriageRowMatchesCellFilter(cell, filters, scoreBelow);
                      return (
                        <PushButton
                          key={column.evaluatorCode}
                          appearance="transparent"
                          data-cell-key={cellKey(item.row.rowId, column.evaluatorCode)}
                          data-tone={pushTriageCellTone(cell, mode)}
                          data-status={cell.status}
                          data-presence={cell.resultPresence}
                          data-filter-match={hasCellFilter ? String(filterMatch) : undefined}
                          data-selected={selected || undefined}
                          aria-pressed={selected}
                          aria-label={pushTriageCellAccessibleName(item, column, cell, scoreBelow)}
                          onFocus={event => {
                            selectedTriggerRef.current = event.currentTarget;
                          }}
                          onClick={() => selectCell(item, column)}
                        >
                          <span><code>{column.evaluatorCode}</code><small>{column.evaluatorName}</small></span>
                          <strong>{pushTriageCellText(cell, mode)}</strong>
                        </PushButton>
                      );
                    })}
                  </div>
                </details>
              </article>
            ))}
          </div>
        </>
      )}
    </main>
  );

  return (
    <PushQualitySectionShell
      activeSection="audits"
      layout="detail-first"
      title="Триаж результатов аудита"
      projectId={runQuery.data?.projectId ?? ''}
      breadcrumbFileName={runQuery.data?.sourceFilename ?? null}
      breadcrumbFileHref={runHref}
      onProjectChange={projectId => navigate(
        `/ai-agent-testing/push-quality/audits${projectId
          ? `?projectId=${encodeURIComponent(projectId)}`
          : ''}`,
      )}
      actions={(
        <div className={styles.shellActions}>
          <a href={runHref}>К оценке файла</a>
          <a href={checkMatrixHref}>Матрица проверок</a>
          <PushButton
            appearance="secondary"
            size="small"
            icon={<RefreshCw aria-hidden="true" />}
            onClick={() => {
              void runQuery.refetch();
              void matrixQuery.refetch();
            }}
          >
            Обновить
          </PushButton>
        </div>
      )}
    >
      <div ref={pageRef} className={styles.page} data-push-quality-page="triage">
        <span className={styles.visuallyHidden} aria-live="polite">
          {selectionAnnouncement}
        </span>
        <section className={styles.runLedger} aria-label="Сводка аудита">
          <div className={styles.fileIdentity}>
            <span>Файл</span>
            <strong>{runQuery.data?.sourceFilename ?? 'Загружаем…'}</strong>
            <small>{runQuery.data ? `${formatInteger(runQuery.data.totalRows)} строк · ${formatInteger(evaluatorCount)} проверок` : '—'}</small>
          </div>
          <dl><dt>Популяция</dt><dd>{formatInteger(expectedCellCount)}</dd><small>ячеек во всём аудите</small></dl>
          <dl>
            <dt>Результаты</dt>
            <dd>{formatInteger(observedCellCount)} / {formatInteger(expectedCellCount)}</dd>
            <small>{formatScore(completenessPercent)}% · scored {formatInteger(scoredCellCount)}</small>
          </dl>
          <dl><dt>Score</dt><dd>{formatScore(runQuery.data?.totalScore, 2)}</dd><small>server-owned · coverage {formatScore(completenessPercent)}%</small></dl>
          <dl><dt>Системный вердикт</dt><dd><PushStatusBadge tone={verdictTone(runQuery.data?.verdict)}>{verdictLabel(runQuery.data?.verdict)}</PushStatusBadge></dd><small>не выводится из оценки</small></dl>
          <dl>
            <dt>Вердикты строк</dt>
            <dd className={styles.verdictCounts}>
              <span data-verdict="pass">{pageVerdictCounts.PASS}</span>
              <span data-verdict="review">{pageVerdictCounts.REVIEW}</span>
              <span data-verdict="block">{pageVerdictCounts.BLOCK}</span>
            </dd>
            <small>PASS / REVIEW / BLOCK · page</small>
          </dl>
          <dl>
            <dt>Статус</dt>
            <dd><PushStatusBadge tone={statusTone(runQuery.data?.status)}>{runStatusLabel(runQuery.data?.status)}</PushStatusBadge></dd>
            <small title={`Data watermark: ${formatDateTime(runQuery.data?.updatedAt)}`}>
              {runQuery.data ? `${formatInteger(runQuery.data.processedRows)} / ${formatInteger(runQuery.data.totalRows)} · ${formatDateTime(runQuery.data.updatedAt)}` : '—'}
            </small>
          </dl>
          <dl><dt>Внимание</dt><dd>{formatInteger(pageAttentionCount)}</dd><small>текущая страница</small></dl>
        </section>

        {(runIsActive || runQuery.data?.partialFailure) && (
          <PushFeedbackBanner
            intent="warning"
            title={runIsActive ? 'Запуск ещё выполняется — показан частичный снимок' : 'Запуск завершён с частичными данными'}
          >
            <PushFeedbackBody>
              <span>
                Готовность результатов {formatScore(completenessPercent)}% ({formatInteger(observedCellCount)} из {formatInteger(expectedCellCount)}).
                {missingCellCount > 0 ? ` Нет результата: ${formatInteger(missingCellCount)}.` : ''}
                {failedCellCount > 0 ? ` Ошибок выполнения: ${formatInteger(failedCellCount)}.` : ''}
                {runQuery.data?.partialFailureCount ? ` Частичных сбоев строк: ${formatInteger(runQuery.data.partialFailureCount)}.` : ''}
              </span>
            </PushFeedbackBody>
          </PushFeedbackBanner>
        )}

        <section className={styles.filters} aria-label="Фильтры триажа">
          <div className={styles.filterScope}>
            <strong>Фильтры на текущей странице</strong>
            <span>Сервер сначала пагинирует строки; срезы ниже не выдаются за глобальные.</span>
          </div>
          <div className={`${styles.filterGrid} ${styles.primaryFilters}`}>
            <label className={styles.searchFilter}>
              <span>Поиск push / insight</span>
              <SearchInput
                value={searchDraft}
                placeholder="Текст или номер строки"
                size="small"
                onChange={setSearchDraft}
              />
            </label>
            <label>
              <span>Effective verdict</span>
              <PushSelect size="small" value={filters.effectiveVerdict} onChange={(_, data) => updateFilters({ effectiveVerdict: data.value, verdict: null })}>
                <option value="">Все</option><option value="PASS">PASS</option><option value="REVIEW">REVIEW</option><option value="BLOCK">BLOCK</option>
              </PushSelect>
            </label>
            <label>
              <span>System verdict</span>
              <PushSelect size="small" value={filters.systemVerdict} onChange={(_, data) => updateFilters({ systemVerdict: data.value })}>
                <option value="">Все</option><option value="PASS">PASS</option><option value="REVIEW">REVIEW</option><option value="BLOCK">BLOCK</option>
              </PushSelect>
            </label>
            <label>
              <span>Severity</span>
              <PushSelect size="small" value={filters.severity} onChange={(_, data) => updateFilters({ severity: data.value })}>
                <option value="">Все</option><option value="INFO">Info</option><option value="MINOR">Minor</option><option value="MAJOR">Major</option><option value="CRITICAL">Critical</option>
              </PushSelect>
            </label>
            <label>
              <span>Ручной review</span>
              <PushSelect size="small" value={filters.reviewState} onChange={(_, data) => updateFilters({ reviewState: data.value, review: null })}>
                <option value="">Все</option><option value="UNREVIEWED">Не проверено</option><option value="PENDING">Ожидает решения</option><option value="APPROVED">Одобрено</option><option value="REJECTED">Отклонено</option><option value="OVERRIDDEN">Переопределено</option>
              </PushSelect>
            </label>
            <label>
              <span>Дубликаты</span>
              <PushSelect size="small" value={filters.duplicate} onChange={(_, data) => updateFilters({ duplicate: data.value })}>
                <option value="">Все</option><option value="NEAR_DUPLICATE">Семантические дубликаты</option><option value="CLUSTERED">В кластере</option><option value="UNIQUE">Уникальные</option>
              </PushSelect>
            </label>
            <label>
              <span>Cluster ID</span>
              <PushInput size="small" value={filters.clusterId} placeholder="Например, C-128" onChange={(_, data) => updateFilters({ clusterId: data.value })} />
            </label>
            <label className={styles.attentionToggle}>
              <input type="checkbox" checked={filters.attentionOnly} onChange={event => updateFilters({ attention: event.target.checked })} />
              <span>Только требующие внимания</span>
            </label>
          </div>

          <details
            className={styles.advancedFilters}
            open={advancedFiltersOpen}
            onToggle={event => setAdvancedFiltersOpen(event.currentTarget.open)}
          >
            <summary>Проверки и результаты</summary>
            <div className={styles.filterGrid}>
              <label>
                <span>Макрогруппа</span>
                <PushSelect size="small" value={groupFilter} onChange={(_, data) => updateFilters({ macroGroup: data.value, group: null, family: null, evaluator: null })}>
                  <option value="">Все группы</option>
                  {allGroups.map(group => <option key={group.definition.groupCode} value={group.definition.groupCode}>{group.definition.label}</option>)}
                </PushSelect>
              </label>
              <label>
                <span>Family</span>
                <PushSelect size="small" value={familyFilter} onChange={(_, data) => updateFilters({ family: data.value, evaluator: null })}>
                  <option value="">Все семейства</option>
                  {allFamilies.map(family => <option key={family} value={family}>{family}</option>)}
                </PushSelect>
              </label>
              <label>
                <span>Проверка</span>
                <PushSelect size="small" value={evaluatorFilter} onChange={(_, data) => updateFilters({ evaluator: data.value })}>
                  <option value="">Все проверки</option>
                  {(matrix?.columns ?? []).filter(column => (
                    (!groupFilter || pushEvaluatorGroupForFamily(column.familyCode).groupCode === groupFilter)
                    && (!familyFilter || column.familyCode === familyFilter)
                  )).map(column => <option key={column.evaluatorCode} value={column.evaluatorCode}>{column.evaluatorCode} · {column.evaluatorName}</option>)}
                </PushSelect>
              </label>
            <label>
              <span>Статус ячейки</span>
              <PushSelect size="small" value={filters.status} onChange={(_, data) => updateFilters({ cellStatus: data.value })}>
                <option value="">Все</option>
                {STATUS_ORDER.map(status => <option key={status} value={status}>{PUSH_TRIAGE_STATUS_LABELS[status]}</option>)}
              </PushSelect>
            </label>
            <label>
              <span>Score от</span>
              <PushInput size="small" type="number" min={0} max={100} value={filters.minimumScore ?? ''} onChange={(_, data) => updateFilters({ minScore: data.value })} />
            </label>
            <label>
              <span>Score до</span>
              <PushInput size="small" type="number" min={0} max={100} value={filters.maximumScore ?? ''} onChange={(_, data) => updateFilters({ maxScore: data.value })} />
            </label>
            <label>
              <span>Сортировка</span>
              <PushSelect size="small" value={sort} onChange={(_, data) => updateFilters({ sort: data.value, direction: null })}>
                <option value="row-number">Номер строки</option><option value="attention">Сначала внимание</option><option value="worst-score">Худшая проверка</option><option value="row-score">Оценка строки</option>
              </PushSelect>
            </label>
            <label>
              <span>Направление</span>
              <PushSelect size="small" value={direction} onChange={(_, data) => updateFilters({ direction: data.value })}>
                <option value="asc">По возрастанию</option><option value="desc">По убыванию</option>
              </PushSelect>
            </label>
            <ToggleGroup
              className={styles.modeToggle}
              options={[{ id: 'score', label: 'Score' }, { id: 'state', label: 'Статус' }]}
              activeOption={mode}
              onChange={value => updateFilters({ mode: value === 'state' ? 'state' : null })}
              size="sm"
              persistState={false}
              ariaLabel="Режим окраски матрицы"
            />
            <PushButton appearance="transparent" size="small" icon={<RotateCcw aria-hidden="true" />} disabled={!hasFilters} onClick={() => {
              setSearchDraft('');
              resetFilters();
            }}>
              Сбросить
            </PushButton>
            </div>
          </details>

          <div className={styles.filterResultCount} aria-live="polite">
            Найдено {formatInteger(visibleRows.length)} из {formatInteger(projectedRows.length)} строк на текущей странице
          </div>

          <div className={styles.statusStrip} aria-label="Статусы ячеек на загруженной странице">
            <span>На загруженной странице · знаменатель {formatInteger(pageStatusDenominator)}</span>
            {STATUS_ORDER.map(status => (
              <PushButton
                key={status}
                appearance="transparent"
                size="small"
                data-active={filters.status === status || undefined}
                onClick={() => updateFilters({ cellStatus: filters.status === status ? null : status })}
              >
                <PushStatusBadge tone={statusCountTone(status)}>{PUSH_TRIAGE_STATUS_LABELS[status]}</PushStatusBadge>
                <strong>{formatInteger(statusCounts.get(status) ?? 0)} / {formatInteger(pageStatusDenominator)}</strong>
              </PushButton>
            ))}
            <PushButton
              appearance="transparent"
              size="small"
              data-active={filters.resultPresence === 'ABSENT' || undefined}
              onClick={() => updateFilters({
                resultPresence: filters.resultPresence === 'ABSENT' ? null : 'ABSENT',
              })}
            >
              <PushStatusBadge tone="neutral">Нет результата</PushStatusBadge>
              <strong>{formatInteger(absentResultCount)} / {formatInteger(pageStatusDenominator)}</strong>
            </PushButton>
            <details className={styles.legend}>
              <summary>Легенда</summary>
              <div>
                <span><i data-tone="excellent" />99–100</span>
                <span><i data-tone="good" />95–98</span>
                <span><i data-tone="watch" />80–94</span>
                <span><i data-tone="risk" />0–79 / ERR</span>
                <span><code>А</code> без оценки</span>
                <span><code>П</code> пропущено</span>
                <span><code>НД</code> недоступно</span>
                <span><code>—</code> не рассчитано</span>
                <span><code>∅</code> нет результата</span>
              </div>
            </details>
          </div>
        </section>

        {runQuery.data && runQuery.isError && (
          <PushFeedbackBanner
            intent="warning"
            title={isRateLimitedError(runQuery.error)
              ? 'Обновление сводки временно ограничено сервером'
              : 'Сводка запуска временно не обновляется'}
          >
            <PushFeedbackBody>
              <span>Показан последний безопасный снимок от {formatDateTime(runQuery.data.updatedAt)}. Автоматический polling приостановлен до успешного запроса.</span>
              <PushButton size="small" appearance="secondary" onClick={() => void runQuery.refetch()}>
                Повторить
              </PushButton>
            </PushFeedbackBody>
          </PushFeedbackBanner>
        )}
        {matrix && matrixQuery.isError && (
          <PushFeedbackBanner
            intent="warning"
            title={isRateLimitedError(matrixQuery.error)
              ? 'Обновление матрицы временно ограничено сервером'
              : 'Матрица временно не обновляется'}
          >
            <PushFeedbackBody>
              <span>Показана последняя row-page; фильтры и selection сохранены. Data watermark: {formatDateTime(runQuery.data?.updatedAt)}.</span>
              <PushButton size="small" appearance="secondary" onClick={() => void matrixQuery.refetch()}>
                Повторить
              </PushButton>
            </PushFeedbackBody>
          </PushFeedbackBanner>
        )}

        {runQuery.isError && !runQuery.data ? (
          errorHasStatus(runQuery.error, 404) ? (
            <PushPageState
              kind="error"
              title="Аудит не найден"
              description="Запуск удалён, недоступен в этом проекте или ссылка устарела."
              actionLabel="К аудитам"
              onAction={() => navigate('/ai-agent-testing/push-quality/audits')}
            />
          ) : errorHasStatus(runQuery.error, 403) ? (
            <PushPageState
              kind="error"
              title="Доступ к аудиту запрещён"
              description="Данные другого проекта не показаны. Проверьте выбранный проект и права доступа."
              actionLabel="К аудитам"
              onAction={() => navigate('/ai-agent-testing/push-quality/audits')}
            />
          ) : (
            <PushPageState kind="error" title="Не удалось загрузить аудит" actionLabel="Повторить" onAction={() => void runQuery.refetch()} />
          )
        ) : runQuery.isPending || matrixQuery.isPending ? (
          <TriageSkeleton />
        ) : matrixQuery.isError && !matrix ? (
          <PushPageState kind="error" title="Матрица недоступна" description="Сводка аудита сохранена; повторите запрос матрицы." actionLabel="Повторить" onAction={() => void matrixQuery.refetch()} />
        ) : matrix?.totalItems === 0 ? (
          <PushPageState kind="empty" title="В аудите нет строк" description="Матрица появится после загрузки и оценки данных." />
        ) : (
          <div className={styles.workbench}>
            {selectedRow && selectedColumn && selectedCell ? (
              <PushQualityResizableRailLayout
                className={styles.resizableLayout}
                mainClassName={styles.resizableMain}
                railClassName={styles.resizableRail}
                main={matrixContent}
                rail={(
                  <EvidenceRail
                    run={runQuery.data}
                    row={selectedRow}
                    column={selectedColumn}
                    cell={selectedCell}
                    detail={selectedDetailQuery.data}
                    detailPending={selectedDetailQuery.isPending}
                    detailError={selectedDetailQuery.error}
                    modal={overlayEvidence}
                    onRetry={() => void selectedDetailQuery.refetch()}
                    onClose={closeEvidence}
                  />
                )}
                railAriaLabel="Доказательства выбранной ячейки"
                resizeAriaLabel="Изменить ширину панели доказательств"
                storageKey="push-quality-triage-evidence-rail-width"
                defaultRailWidth={344}
                minimumRailWidth={300}
                minimumMainWidth={560}
              />
            ) : matrixContent}
          </div>
        )}

        {matrix && matrix.totalItems > 0 && (
          <footer className={styles.pagination}>
            <TablePagination
              currentPage={page}
              totalPages={matrix.totalPages}
              pageSize={pageSize}
              pageSizeOptions={PAGE_SIZES}
              showAllRowsOption={false}
              selectedRowCount={0}
              currentPageRowCount={matrix.items.length}
              totalRowCount={matrix.totalItems}
              onPageChange={nextPage => updateSearch({ page: nextPage === 1 ? null : nextPage, rowId: null, evaluatorCode: null })}
              onPageSizeChange={nextSize => updateSearch({ size: nextSize === 25 ? null : nextSize, page: null, rowId: null, evaluatorCode: null })}
            />
            <span className={styles.keyboardHint}>Стрелки — навигация · Enter — evidence · Esc — закрыть</span>
            <PushButton appearance="transparent" size="small" icon={<RefreshCw aria-hidden="true" />} onClick={() => void matrixQuery.refetch()}>
              Обновить
            </PushButton>
          </footer>
        )}

      </div>
    </PushQualitySectionShell>
  );
};

export default PushAuditTriageWorkspace;
