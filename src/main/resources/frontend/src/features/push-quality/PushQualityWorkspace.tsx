import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushProgressBar,
  PushSpinner,
  PushStatusBadge,
  type PushStatusTone,
  PushText,
} from './PushQualityPlatformUi';
import {
  CircleCheck,
  CircleX,
  FileUp,
  Pause,
  Play,
  RefreshCw,
} from 'lucide-react';
import {
  useMutation,
  useQuery,
  useQueryClient,
} from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import { confirmAction } from '@/components/confirmation/confirmAction';
import { ApiError } from '../../api';
import { Button as ThemeButton } from '../../components/elements';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import { cspClassName } from '../../security/cspDynamicStyles';
import {
  cancelPushEvaluation,
  getPushEvaluationDraftPreview,
  getPushEvaluationStatus,
  listPushEvaluationProjects,
  listPushEvaluationProfiles,
  listPushReferenceSnapshots,
  pausePushEvaluation,
  rescorePushEvaluation,
  resumePushEvaluation,
  retryPushEvaluation,
  startPushEvaluation,
  uploadPushEvaluationCsv,
} from './api';
import {
  listPushEvaluators,
  type PushEvaluatorFilters,
} from './pushEvaluatorApi';
import { listGlobalPushEvaluators } from './pushGlobalEvaluatorApi';
import { PushDraftRowsPreviewTable } from './PushDraftRowsPreviewTable';
import type {
  PushColumnMapping,
  PushColumnMappingProposal,
  PushEvaluationResponse,
  StartPushEvaluationRequest,
} from './types';
import { PushEvaluationHistory } from './PushEvaluationHistory';
import {
  PushMetricDashboard,
} from './PushMetricDashboard';
import { PushScoreGroupHexagon } from './PushScoreGroupHexagon';
import { PushScoreExplanation } from './PushScoreExplanation';
import { PushSourceRowsTable } from './PushSourceRowsTable';
import { PushRunComparison } from './PushRunComparison';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import {
  PUSH_QUALITY_COLUMN_LABELS,
  pushErrorText,
  pushMachineValueLabel,
  pushPreflightErrorLabel,
  pushReasonLabel,
} from './pushQualityLabels';
import {
  invalidatePushQualityMutation,
  pushIdentityQuery,
  pushQualityKeys,
  resolvePushQualityProjectId,
} from './pushQualityQueryKeys';
import styles from './PushQualityPage.module.css';
import { useIdempotentOperation } from './useIdempotentOperation';
import {
  formatPushDateTime,
  formatPushScore,
  pushScoreTone,
} from './pushQualityFormatting';
import { buildPushQualityTriageRoute } from './pushQualityTriageRoute';

const TERMINAL_STATUSES = new Set([
  'COMPLETED',
  'FAILED',
  'CANCELLED',
]);

const RUN_EVALUATOR_CATALOG_FILTERS: PushEvaluatorFilters = {
  lifecycle: 'ALL',
  sort: 'POLICY_ORDER',
  limit: 200,
  offset: 0,
};

const LIVE_CHECKPOINT_STATUSES = new Set([
  'VALIDATING',
  'EVALUATING',
]);

const XLSX_MEDIA_TYPE = 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet';
const isSupportedUploadFile = (file: File): boolean => (
  /\.(csv|xlsx)$/i.test(file.name)
);

type VisibleRunProgress = {
  progress: number;
  processedRows: number;
};

const visibleRunProgress = (
  run: PushEvaluationResponse,
): VisibleRunProgress => {
  if (LIVE_CHECKPOINT_STATUSES.has(run.status) && run.job) {
    const processedRows = Math.max(
      0,
      Math.min(run.totalRows, run.job.checkpointRowNumber),
    );
    return {
      progress: run.totalRows > 0 ? processedRows / run.totalRows : 0,
      processedRows,
    };
  }
  const processedRows = Math.max(
    0,
    Math.min(run.totalRows, run.processedRows),
  );
  return {
    progress: run.totalRows > 0
      ? processedRows / run.totalRows
      : Math.max(0, Math.min(1, run.progress)),
    processedRows,
  };
};

const REQUIRED_INPUT_HEADERS = [
  ['pushTitle', 'push_title', PUSH_QUALITY_COLUMN_LABELS.pushTitle],
  ['pushText', 'push_text', PUSH_QUALITY_COLUMN_LABELS.pushText],
] as const;

const OPTIONAL_INPUT_HEADERS = [
  ['id', 'id', 'Идентификатор пользователя'],
  ['insightTitle', 'insight_title', PUSH_QUALITY_COLUMN_LABELS.insightTitle],
  [
    'insightDescription',
    'insight_description',
    PUSH_QUALITY_COLUMN_LABELS.insightDescription,
  ],
] as const;

const ALL_INPUT_HEADERS = [
  ...REQUIRED_INPUT_HEADERS,
  ...OPTIONAL_INPUT_HEADERS,
] as const;

const emptyMapping: PushColumnMappingProposal = {
  id: null,
  insightTitle: null,
  insightDescription: null,
  pushTitle: null,
  pushText: null,
};

const completeColumnMapping = (
  mapping: PushColumnMappingProposal,
): PushColumnMapping => {
  if (!mapping.pushTitle || !mapping.pushText) {
    throw new Error('Сопоставьте заголовок и текст push');
  }
  const insightPairComplete = Boolean(mapping.insightTitle)
    === Boolean(mapping.insightDescription);
  const values = Object.values(mapping).filter(
    (value): value is string => Boolean(value),
  );
  if (!insightPairComplete || new Set(values).size !== values.length) {
    throw new Error(
      'Выберите разные колонки; для инсайта укажите оба поля или ни одного',
    );
  }
  return {
    pushTitle: mapping.pushTitle,
    pushText: mapping.pushText,
    id: mapping.id,
    insightTitle: mapping.insightTitle,
    insightDescription: mapping.insightDescription,
  };
};

const createIdempotencyKey = (): string => (
  typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
    ? crypto.randomUUID()
    : `push-start-${Date.now()}-${Math.random().toString(16).slice(2)}`
);

const humanStatus = (status: string): string => ({
  UPLOADED: 'Файл загружен — оценка ещё не запущена',
  VALIDATING: 'Проверяем структуру и данные',
  EVALUATING: 'Выполняем проверки содержимого',
  DETERMINISTIC_RUNNING: 'Выполняем детерминированные проверки',
  SEMANTIC_RUNNING: 'Выполняем смысловую проверку',
  AGGREGATING: 'Собираем итог',
  COMPLETED: 'Аудит завершён',
  PARTIAL: 'Аудит завершён частично',
  FAILED: 'Аудит завершился с ошибкой',
  CANCELLED: 'Аудит отменён',
}[status] ?? pushMachineValueLabel(status));

const runStatusHistoryId = (runId: string): string => (
  `push-run-status-history-${runId}`
);

const errorText = (error: unknown): string => pushErrorText(
  error,
  'Не удалось выполнить запрос',
);

const isLegacyRunUnavailable = (error: unknown): boolean => (
  error instanceof ApiError && error.status === 410
);

type Props = {
  initialRunId?: string;
};

type SelectedRunTab =
  | 'overview'
  | 'sourceRows'
  | 'evaluatorResults'
  | 'allEvaluatorResults'
  | 'comparison';

type RunSection = SelectedRunTab | 'score';

const SELECTED_RUN_TABS: readonly SelectedRunTab[] = [
  'sourceRows',
  'evaluatorResults',
  'allEvaluatorResults',
  'overview',
  'comparison',
];

const RUN_SECTIONS: readonly RunSection[] = [
  ...SELECTED_RUN_TABS,
  'score',
];

const runSectionId = (tab: RunSection): string => (
  `push-quality-section-${tab}`
);

const RUN_SUMMARY_RAIL_MIN_WIDTH = 260;
const RUN_SUMMARY_RAIL_DEFAULT_WIDTH = RUN_SUMMARY_RAIL_MIN_WIDTH;
const RUN_REPORT_MIN_WIDTH = 520;
const RUN_SUMMARY_RAIL_RESIZE_HANDLE_WIDTH = 10;
const RUN_SUMMARY_RAIL_KEYBOARD_STEP = 24;
const RUN_SUMMARY_RAIL_INITIAL_MAX_WIDTH = 520;
const RUN_SUMMARY_RAIL_STORAGE_KEY = 'push-quality-run-summary-rail-width-v1';

const clampRunSummaryRailWidth = (
  width: number,
  maximumWidth: number,
): number => (
  Math.min(
    Math.max(RUN_SUMMARY_RAIL_MIN_WIDTH, maximumWidth),
    Math.max(RUN_SUMMARY_RAIL_MIN_WIDTH, Math.round(width)),
  )
);

const storedRunSummaryRailWidth = (): number => {
  if (typeof window === 'undefined') return RUN_SUMMARY_RAIL_DEFAULT_WIDTH;
  const stored = Number.parseInt(
    window.localStorage.getItem(RUN_SUMMARY_RAIL_STORAGE_KEY) ?? '',
    10,
  );
  return Number.isFinite(stored) && stored >= RUN_SUMMARY_RAIL_MIN_WIDTH
    ? stored
    : RUN_SUMMARY_RAIL_DEFAULT_WIDTH;
};

const explicitRunSectionFromLocation = (search: string): RunSection | null => {
  const hashTab = decodeURIComponent(window.location.hash.replace(/^#/, ''))
    .replace(/^push-quality-section-/, '');
  if (RUN_SECTIONS.includes(hashTab as RunSection)) {
    return hashTab as RunSection;
  }
  const view = new URLSearchParams(search).get('view') ?? '';
  return RUN_SECTIONS.includes(view as RunSection)
    ? view as RunSection
    : null;
};

const selectedRunTabFromLocation = (
  search: string,
): SelectedRunTab | null => {
  const section = explicitRunSectionFromLocation(search);
  if (!section) return null;
  return section === 'score' ? 'overview' : section;
};

type UploadRequest = {
  file: File;
  projectId: string;
  sequence: number;
  apiVersion: 'v1';
};

type PushRunSummaryRailProps = {
  run: PushEvaluationResponse;
  progress: VisibleRunProgress;
};

type PushRunResultSummary = {
  score: string;
  progressRatio: number;
  progressPercent: number;
  finalScoreAvailable: boolean;
  intermediateResultAvailable: boolean;
  scoreHeading: string;
  verdict: string;
  verdictTone: PushStatusTone;
};

const pushRunResultSummary = (
  run: PushEvaluationResponse,
  progress: VisibleRunProgress,
): PushRunResultSummary => {
  const score = run.totalScore == null
    ? 'Нет данных'
    : formatPushScore(run.totalScore);
  const progressRatio = Math.max(0, Math.min(1, progress.progress));
  const progressPercent = Math.round(progressRatio * 100);
  const finalScoreAvailable = run.status === 'COMPLETED'
    && run.totalScore != null;
  const intermediateResultAvailable = !finalScoreAvailable
    && progress.processedRows > 0;
  const scoreHeading = finalScoreAvailable
    ? 'Итоговая оценка'
    : intermediateResultAvailable
      ? run.totalScore == null
        ? 'Промежуточный результат'
        : 'Промежуточная оценка'
      : 'Итоговая оценка';
  const verdict = run.verdict
    ? pushMachineValueLabel(run.verdict)
    : intermediateResultAvailable
      ? TERMINAL_STATUSES.has(run.status)
        ? 'Доступна обработанная часть'
        : 'Результат формируется'
      : 'Решение ещё не принято';
  const verdictTone: PushStatusTone = run.verdict === 'READY' || run.verdict === 'PASS'
    ? 'success'
    : run.verdict === 'REVIEW'
      ? 'warning'
      : run.verdict === 'BLOCK' || run.verdict === 'FAIL'
        ? 'danger'
        : intermediateResultAvailable
          ? TERMINAL_STATUSES.has(run.status) ? 'warning' : 'informative'
          : 'neutral';

  return {
    score,
    progressRatio,
    progressPercent,
    finalScoreAvailable,
    intermediateResultAvailable,
    scoreHeading,
    verdict,
    verdictTone,
  };
};

const PushRunIntermediateOverview: React.FC<PushRunSummaryRailProps> = ({
  run,
  progress,
}) => {
  const summary = pushRunResultSummary(run, progress);
  const titleId = `push-run-intermediate-title-${run.runId}`;
  const terminal = TERMINAL_STATUSES.has(run.status);

  return (
    <section
      id={runSectionId('overview')}
      className={`${styles.card} ${styles.runIntermediateOverview}`}
      aria-labelledby={titleId}
      data-run-intermediate-overview="true"
    >
      <div className={styles.sectionHeading}>
        <div>
          <h2 id={titleId}>
            {terminal ? 'Итоги обработанной части' : 'Промежуточные итоги'}
          </h2>
          <p>
            {terminal
              ? 'Показаны сохранённые результаты обработанной части файла.'
              : 'Расчёт обновляется по мере обработки строк; итоговые значения могут измениться.'}
          </p>
        </div>
        <PushStatusBadge tone={summary.verdictTone}>
          {summary.verdict}
        </PushStatusBadge>
      </div>

      <dl className={styles.runIntermediateFacts}>
        <div>
          <dt>Промежуточная оценка</dt>
          <dd>{run.totalScore == null ? '—' : summary.score}</dd>
          <span>{run.totalScore == null ? 'Пока недоступна' : 'из 100'}</span>
        </div>
        <div>
          <dt>Проверено строк</dt>
          <dd>{progress.processedRows.toLocaleString('ru-RU')}</dd>
          <span>из {run.totalRows.toLocaleString('ru-RU')}</span>
        </div>
        <div>
          <dt>Прогресс</dt>
          <dd>{summary.progressPercent}%</dd>
          <span>обработки файла</span>
        </div>
        <div>
          <dt>Ошибок этапов</dt>
          <dd>{run.partialFailureCount.toLocaleString('ru-RU')}</dd>
          <span>{run.partialFailure ? 'Требуют внимания' : 'Не обнаружено'}</span>
        </div>
      </dl>

      <div className={styles.runIntermediateProgress}>
        <div className={styles.runIntermediateProgressLabel}>
          <span>Обработка строк</span>
          <strong>
            {progress.processedRows.toLocaleString('ru-RU')} из{' '}
            {run.totalRows.toLocaleString('ru-RU')}
          </strong>
        </div>
        <PushProgressBar
          value={summary.progressRatio}
          aria-label="Прогресс промежуточных итогов"
        />
      </div>
    </section>
  );
};

const PushRunSummaryRail: React.FC<PushRunSummaryRailProps> = ({
  run,
  progress,
}) => {
  const [mobileProvenanceOpen, setMobileProvenanceOpen] = useState(false);
  const [statusHistoryOpen, setStatusHistoryOpen] = useState(false);
  const {
    score,
    progressRatio,
    progressPercent,
    intermediateResultAvailable,
    scoreHeading,
    verdict,
    verdictTone,
  } = pushRunResultSummary(run, progress);
  const provenanceId = `push-run-provenance-${run.runId}`;
  const evaluatorPlan = run.evaluatorPlan ?? null;
  const evaluatorCatalog = useQuery({
    queryKey: pushQualityKeys.evaluatorCatalog(
      run.projectId,
      RUN_EVALUATOR_CATALOG_FILTERS,
    ),
    queryFn: () => listPushEvaluators(
      run.projectId,
      RUN_EVALUATOR_CATALOG_FILTERS,
    ),
    enabled: Boolean(evaluatorPlan?.bindings.length),
    ...pushIdentityQuery,
  });
  const evaluatorGlobalEvaluatorCatalog = useQuery({
    queryKey: ['push-evaluator-template-catalog'],
    queryFn: listGlobalPushEvaluators,
    enabled: Boolean(evaluatorPlan?.bindings.length),
    ...pushIdentityQuery,
  });
  const evaluatorLabels = useMemo(() => {
    const labels = new Map<string, string>();
    for (const item of evaluatorCatalog.data?.items ?? []) {
      if (item.label && item.label !== item.evaluatorCode) {
        labels.set(item.evaluatorCode, item.label);
      }
    }
    for (const evaluator of evaluatorGlobalEvaluatorCatalog.data?.evaluators ?? []) {
      if (evaluator.label && evaluator.label !== evaluator.evaluatorCode) {
        labels.set(evaluator.evaluatorCode, evaluator.label);
      }
    }
    return labels;
  }, [
    evaluatorCatalog.data?.items,
    evaluatorGlobalEvaluatorCatalog.data?.evaluators,
  ]);
  const profileHref = evaluatorPlan
    ? `/ai-agent-testing/push-quality/profiles/${evaluatorPlan.profileFamilyId}`
      + `/versions/${evaluatorPlan.profileVersion}?projectId=${encodeURIComponent(run.projectId)}`
    : null;
  const evaluatorHref = (evaluatorCode: string) => (
    `/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(
      evaluatorCode,
    )}?projectId=${encodeURIComponent(run.projectId)}`
  );
  useEffect(() => {
    setStatusHistoryOpen(false);
  }, [run.runId]);

  return (
    <aside
      className={styles.runSummaryRail}
      aria-label="Сводка аудита"
      data-summary-rail="true"
    >
      <section
        className={styles.runSummaryScore}
        aria-label="Итог аудита"
        data-score-tone={pushScoreTone(run.totalScore)}
      >
        <PushText size={200} weight="semibold">{scoreHeading}</PushText>
        {run.totalScore != null ? (
          <div className={styles.runSummaryScoreValue}>
            <strong>{score}</strong>
            <small>из 100</small>
          </div>
        ) : intermediateResultAvailable ? (
          <div className={styles.runSummaryScoreValue}>
            <strong>{progressPercent}%</strong>
            <small>обработано</small>
          </div>
        ) : (
          <PushText className={styles.runSummaryScoreEmpty} size={300}>
            Оценка появится после обработки первых строк
          </PushText>
        )}
        {intermediateResultAvailable && (
          <div className={styles.runSummaryScoreProgress}>
            <PushProgressBar
              value={progressRatio}
              aria-label="Прогресс промежуточного результата"
            />
            <PushText size={200}>
              {progress.processedRows.toLocaleString('ru-RU')} из{' '}
              {run.totalRows.toLocaleString('ru-RU')} строк обработано
            </PushText>
          </div>
        )}
        <PushStatusBadge tone={verdictTone}>
          {verdict}
        </PushStatusBadge>
        {run.timeline.length > 0 && (
          <details
            id={runStatusHistoryId(run.runId)}
            className={styles.runSummaryHistory}
            open={statusHistoryOpen}
            onToggle={(event) => {
              setStatusHistoryOpen(event.currentTarget.open);
            }}
          >
            <summary>История состояний · {run.timeline.length}</summary>
            <div className={styles.timeline}>
              <ol>
                {run.timeline.map((transition) => (
                  <li key={transition.sequenceNumber}>
                    <div>
                      <strong>{humanStatus(transition.newStatus)}</strong>
                      <time dateTime={transition.occurredAt}>
                        {formatPushDateTime(transition.occurredAt)}
                      </time>
                    </div>
                    <span>
                      {transition.previousStatus
                        ? `${humanStatus(transition.previousStatus)} → `
                        : ''}
                      {humanStatus(transition.newStatus)}
                    </span>
                    {transition.reasonCode && (
                      <span>
                        {pushReasonLabel(transition.reasonCode)}{' '}
                        <code>{transition.reasonCode}</code>
                      </span>
                    )}
                  </li>
                ))}
              </ol>
            </div>
          </details>
        )}
      </section>

      {run.status === 'COMPLETED' && run.totalScore != null && (
        <PushScoreGroupHexagon
          runId={run.runId}
          targetSectionId={runSectionId('evaluatorResults')}
        />
      )}

      {run.status === 'COMPLETED' && run.totalScore != null && (
        <PushScoreExplanation
          runId={run.runId}
          sectionId={runSectionId('score')}
          variant="rail"
        />
      )}

      <PushButton
        className={styles.runSummaryMobileToggle}
        appearance="subtle"
        aria-controls={provenanceId}
        aria-expanded={mobileProvenanceOpen}
        onClick={() => setMobileProvenanceOpen(open => !open)}
      >
        {mobileProvenanceOpen
          ? 'Скрыть доказательства запуска'
          : 'Показать доказательства запуска'}
      </PushButton>
      <div
        id={provenanceId}
        className={styles.runSummaryProvenance}
        data-mobile-expanded={mobileProvenanceOpen ? 'true' : 'false'}
      >
      {evaluatorPlan && (
        <>
          <section
            className={styles.runSummarySection}
            aria-label="Зафиксированный конфигурируемый план проверки"
          >
            <PushText as="h3" weight="semibold">Конфигурируемый план</PushText>
            <PushText size={200}>
              В запуске закреплена схема публикации {evaluatorPlan.publicationVersion};
              текущая библиотека или профиль не могут изменить этот снимок.
            </PushText>
            <dl className={styles.runSummaryMetadata}>
              <div>
                <dt>Профиль</dt>
                <dd>
                  <PushButton
                    as="a"
                    appearance="subtle"
                    size="small"
                    href={profileHref ?? '#'}
                    aria-disabled={!profileHref || undefined}
                    onClick={event => {
                      if (!profileHref) event.preventDefault();
                    }}
                  >
                    Версия {evaluatorPlan.profileVersion}
                  </PushButton>
                </dd>
              </div>
              <div>
                <dt>План</dt>
                <dd>
                  <code title={evaluatorPlan.executionPlanDigest}>
                    {evaluatorPlan.executionPlanDigest.slice(0, 12)}…
                  </code>
                </dd>
              </div>
              <div>
                <dt>Проверок</dt>
                <dd>{evaluatorPlan.bindings.length}</dd>
              </div>
            </dl>
            <ul className={styles.runEvaluatorPlanBindings}>
              {evaluatorPlan.bindings.map((binding) => (
                <li key={binding.evaluatorVersionId}>
                  <PushButton
                    as="a"
                    appearance="subtle"
                    size="small"
                    href={evaluatorHref(binding.evaluatorCode)}
                    title={`${binding.familyCode} · ${binding.taskType}`}
                  >
                    <span className={styles.runEvaluatorPlanBindingLabel}>
                      {evaluatorLabels.get(binding.evaluatorCode)
                        ?? binding.evaluatorCode}
                    </span>
                    <span className={styles.runEvaluatorPlanBindingMeta}>
                      {binding.evaluatorCode} · v{binding.evaluatorVersion}
                    </span>
                  </PushButton>
                </li>
              ))}
            </ul>
          </section>
        </>
      )}
      <section className={styles.runSummarySection}>
        <PushText as="h3" weight="semibold">Сводка</PushText>
        <dl className={styles.runSummaryFacts}>
          <div>
            <dt>Проверено строк</dt>
            <dd>{progress.processedRows.toLocaleString('ru-RU')}</dd>
          </div>
          <div>
            <dt>Всего строк</dt>
            <dd>{run.totalRows.toLocaleString('ru-RU')}</dd>
          </div>
          <div>
            <dt>Ошибок этапов</dt>
            <dd>{run.partialFailureCount.toLocaleString('ru-RU')}</dd>
          </div>
          <div>
            <dt>Версия решения</dt>
            <dd>{run.decisionVersion}</dd>
          </div>
        </dl>
      </section>

      <section className={styles.runSummarySection}>
        <PushText as="h3" weight="semibold">Информация о запуске</PushText>
        <dl className={styles.runSummaryMetadata}>
          <div>
            <dt>Запущен</dt>
            <dd>{formatPushDateTime(run.startedAt)}</dd>
          </div>
          <div>
            <dt>Завершён</dt>
            <dd>{formatPushDateTime(run.completedAt)}</dd>
          </div>
          <div>
            <dt>Источник</dt>
            <dd>{pushMachineValueLabel(run.sourceState)}</dd>
          </div>
          <div>
            <dt>Запуск</dt>
            <dd>
              <code title={run.runId}>{run.runId.slice(0, 8)}…</code>
            </dd>
          </div>
        </dl>
      </section>
      </div>

    </aside>
  );
};

export const PushQualityWorkspace: React.FC<Props> = ({ initialRunId }) => {
  const { navigate, search } = useRouter();
  const queryClient = useQueryClient();
  const storedProjectId = useTestCasesStore((state) => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(
    (state) => state.setSelectedProjectId,
  );
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const requestedAllProjects = useMemo(
    () => new URLSearchParams(search).get('scope') === 'all',
    [search],
  );
  const requestedRunTab = useMemo(
    () => selectedRunTabFromLocation(search),
    [search],
  );
  const [projectId, setProjectId] = useState(
    requestedAllProjects ? '' : requestedProjectId || storedProjectId || '',
  );
  const activeProjectId = useRef(projectId);
  activeProjectId.current = projectId;
  const [file, setFile] = useState<File | null>(null);
  const [selectedRunTab, setSelectedRunTab] =
    useState<SelectedRunTab>(
      initialRunId ? requestedRunTab ?? 'overview' : 'overview',
    );
  const selectedRunTabRef = useRef(selectedRunTab);
  const defaultRunTabAppliedRef = useRef<string | null>(null);
  const pendingRunTabScroll = useRef<SelectedRunTab | null>(null);
  const [runSummaryRailWidth, setRunSummaryRailWidth] = useState(
    storedRunSummaryRailWidth,
  );
  const [runSummaryRailMaximumWidth, setRunSummaryRailMaximumWidth] = useState(
    RUN_SUMMARY_RAIL_INITIAL_MAX_WIDTH,
  );
  const displayedRunSummaryRailWidth = clampRunSummaryRailWidth(
    runSummaryRailWidth,
    runSummaryRailMaximumWidth,
  );
  const runSummaryLayoutRef = useRef<HTMLDivElement>(null);
  const runReportContentRef = useRef<HTMLDivElement>(null);
  const runSummaryRailResizeSessionRef = useRef<{
    pointerId: number;
    startX: number;
    startWidth: number;
    maximumWidth: number;
  } | null>(null);
  const [storedDraft, setDraft] =
    useState<PushEvaluationResponse | null>(null);
  const [mapping, setMapping] = useState<PushColumnMappingProposal>(
    emptyMapping,
  );
  const mappedDraftRunId = useRef<string | null>(null);
  const [profileId, setProfileId] = useState('');
  const [referenceSnapshotId, setReferenceSnapshotId] = useState('');
  const [campaignContext, setCampaignContext] = useState('');
  const idempotencyKey = useRef(createIdempotencyKey());
  const rescoreIdempotencyKey = useRef(createIdempotencyKey());
  const uploadSequence = useRef(0);
  const fileInput = useRef<HTMLInputElement>(null);
  const previousInitialRunId = useRef(initialRunId);
  const returningToRoot = !initialRunId
    && Boolean(previousInitialRunId.current);
  const draft = returningToRoot
    ? null
    : initialRunId
      ? (storedDraft?.runId === initialRunId ? storedDraft : null)
      : storedDraft;

  useEffect(() => {
    const previousRunId = previousInitialRunId.current;
    previousInitialRunId.current = initialRunId;
    if (previousRunId !== initialRunId) {
    }
    if (!initialRunId && previousRunId) {
      setDraft(null);
    } else if (initialRunId) {
      setDraft((current) => (
        current?.runId === initialRunId ? current : null
      ));
    }
  }, [initialRunId]);

  useEffect(() => {
    setSelectedRunTab(
      initialRunId ? requestedRunTab ?? 'overview' : 'overview',
    );
  }, [initialRunId, requestedRunTab]);

  const projectsQuery = useQuery({
    queryKey: pushQualityKeys.projects(),
    queryFn: listPushEvaluationProjects,
    ...pushIdentityQuery,
  });
  const profilesQuery = useQuery({
    queryKey: pushQualityKeys.profiles(projectId),
    queryFn: () => listPushEvaluationProfiles(projectId),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const referenceSnapshotsQuery = useQuery({
    queryKey: pushQualityKeys.referenceSnapshots(projectId),
    queryFn: () => listPushReferenceSnapshots(projectId),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const activeRunId = initialRunId ?? draft?.runId;
  const statusQuery = useQuery({
    queryKey: pushQualityKeys.run(activeRunId),
    queryFn: () => getPushEvaluationStatus(activeRunId!),
    enabled: Boolean(
      activeRunId && (initialRunId || draft?.evaluationStarted),
    ),
    retry: (failureCount, error) => (
      !(error instanceof ApiError && error.status >= 400 && error.status < 500)
      && failureCount < 2
    ),
    refetchInterval: (query) => {
      if (query.state.error) return false;
      const status = query.state.data?.status;
      return status && TERMINAL_STATUSES.has(status) ? false : 2000;
    },
    ...pushIdentityQuery,
  });

  const queriedRun = statusQuery.data?.runId === activeRunId
    ? statusQuery.data
    : null;
  const run = queriedRun ?? draft;

  const shouldLoadDraftPreview = Boolean(
    initialRunId
    && run?.runId === initialRunId
    && run.status === 'UPLOADED'
    && !run.evaluationStarted
    && run.sourceState === 'AVAILABLE',
  );
  const draftPreviewQuery = useQuery({
    queryKey: pushQualityKeys.draftPreview(activeRunId),
    queryFn: () => getPushEvaluationDraftPreview(activeRunId!),
    enabled: shouldLoadDraftPreview,
    staleTime: Infinity,
    ...pushIdentityQuery,
  });
  const retryOperation = useIdempotentOperation('run-retry', [
    run?.projectId ?? projectId,
    run?.runId ?? activeRunId ?? '00000000-0000-0000-0000-000000000000',
  ]);
  const visibleProgress = run
    ? visibleRunProgress(run)
    : { progress: 0, processedRows: 0 };
  const selectedRunTabs = useMemo(() => {
    const items: Array<{
      id: SelectedRunTab;
      label: string;
      panelId: string;
    }> = [];
    const rowsAvailable = Boolean(
      run?.status === 'COMPLETED'
      || (
        run?.evaluationStarted
        && visibleProgress.processedRows > 0
      )
    );
    const overviewItem = {
      id: 'overview' as const,
      label: run?.evaluationStarted ? 'Итоги' : 'Настройка',
      panelId: runSectionId('overview'),
    };

    if (rowsAvailable) {
      items.push({
        id: 'sourceRows',
        label: 'Строки файла',
        panelId: runSectionId('sourceRows'),
      });
      items.push({
        id: 'evaluatorResults',
        label: 'Проверки',
        panelId: runSectionId('evaluatorResults'),
      });
      items.push({
        id: 'allEvaluatorResults',
        label: 'Все проверки',
        panelId: runSectionId('allEvaluatorResults'),
      });
    }
    items.push(overviewItem);
    if (run?.status === 'COMPLETED') {
      items.push({
        id: 'comparison',
        label: 'Сравнение',
        panelId: runSectionId('comparison'),
      });
    }
    return items;
  }, [
    run?.evaluationStarted,
    run?.status,
    visibleProgress.processedRows,
  ]);
  const profiles = profilesQuery.data ?? [];
  const selectedProfile = profiles.find(
    (profile) => profile.id === profileId,
  ) ?? null;
  const referenceSnapshots = referenceSnapshotsQuery.data ?? [];
  const showRunSummaryRail = Boolean(
    initialRunId
    && run?.evaluationStarted,
  );
  const showPendingSetupRail = Boolean(
    draft
    && !draft.evaluationStarted
    && (!initialRunId || selectedRunTab === 'overview'),
  );

  const measureRunSummaryRailMaximumWidth = useCallback(() => {
    const layout = runSummaryLayoutRef.current;
    if (!layout) return runSummaryRailMaximumWidth;
    const bounds = layout.getBoundingClientRect();
    if (bounds.width <= 0) return runSummaryRailMaximumWidth;
    const computedStyle = window.getComputedStyle(layout);
    const horizontalPadding = (
      Number.parseFloat(computedStyle.paddingLeft || '0')
      + Number.parseFloat(computedStyle.paddingRight || '0')
    );
    return Math.max(
      RUN_SUMMARY_RAIL_MIN_WIDTH,
      Math.floor(
        bounds.width
        - horizontalPadding
        - RUN_REPORT_MIN_WIDTH
        - RUN_SUMMARY_RAIL_RESIZE_HANDLE_WIDTH,
      ),
    );
  }, [runSummaryRailMaximumWidth]);

  useEffect(() => {
    const layout = runSummaryLayoutRef.current;
    if (!layout || (!showRunSummaryRail && !showPendingSetupRail)) {
      return undefined;
    }

    const updateBounds = () => {
      setRunSummaryRailMaximumWidth(measureRunSummaryRailMaximumWidth());
    };

    updateBounds();
    const resizeObserver = typeof ResizeObserver === 'function'
      ? new ResizeObserver(updateBounds)
      : null;
    resizeObserver?.observe(layout);
    window.addEventListener('resize', updateBounds);

    return () => {
      resizeObserver?.disconnect();
      window.removeEventListener('resize', updateBounds);
    };
  }, [
    measureRunSummaryRailMaximumWidth,
    showPendingSetupRail,
    showRunSummaryRail,
  ]);

  useEffect(() => {
    window.localStorage.setItem(
      RUN_SUMMARY_RAIL_STORAGE_KEY,
      String(runSummaryRailWidth),
    );
  }, [runSummaryRailWidth]);

  useEffect(() => () => {
    document.documentElement.classList.remove(
      'push-quality-summary-rail-resizing',
    );
  }, []);

  useEffect(() => {
    const handlePointerMove = (event: PointerEvent) => {
      const session = runSummaryRailResizeSessionRef.current;
      if (!session || session.pointerId !== event.pointerId) return;
      event.preventDefault();
      setRunSummaryRailWidth(clampRunSummaryRailWidth(
        session.startWidth + session.startX - event.clientX,
        session.maximumWidth,
      ));
    };
    const finishPointerResize = (event: PointerEvent, cancelled: boolean) => {
      const session = runSummaryRailResizeSessionRef.current;
      if (!session || session.pointerId !== event.pointerId) return;
      runSummaryRailResizeSessionRef.current = null;
      if (cancelled) setRunSummaryRailWidth(session.startWidth);
      document.documentElement.classList.remove(
        'push-quality-summary-rail-resizing',
      );
    };
    const handlePointerUp = (event: PointerEvent) => {
      finishPointerResize(event, false);
    };
    const handlePointerCancel = (event: PointerEvent) => {
      finishPointerResize(event, true);
    };

    window.addEventListener('pointermove', handlePointerMove, { passive: false });
    window.addEventListener('pointerup', handlePointerUp);
    window.addEventListener('pointercancel', handlePointerCancel);
    return () => {
      window.removeEventListener('pointermove', handlePointerMove);
      window.removeEventListener('pointerup', handlePointerUp);
      window.removeEventListener('pointercancel', handlePointerCancel);
    };
  }, []);

  const resetRunSummaryRailWidth = useCallback(() => {
    const maximumWidth = measureRunSummaryRailMaximumWidth();
    setRunSummaryRailMaximumWidth(maximumWidth);
    setRunSummaryRailWidth(clampRunSummaryRailWidth(
      RUN_SUMMARY_RAIL_DEFAULT_WIDTH,
      maximumWidth,
    ));
  }, [measureRunSummaryRailMaximumWidth]);

  const finishRunSummaryRailResize = useCallback((
    event: React.PointerEvent<HTMLDivElement>,
    cancelled: boolean,
  ) => {
    const session = runSummaryRailResizeSessionRef.current;
    if (!session || session.pointerId !== event.pointerId) return;
    runSummaryRailResizeSessionRef.current = null;
    if (event.currentTarget.hasPointerCapture?.(event.pointerId)) {
      event.currentTarget.releasePointerCapture?.(event.pointerId);
    }
    if (cancelled) setRunSummaryRailWidth(session.startWidth);
    document.documentElement.classList.remove(
      'push-quality-summary-rail-resizing',
    );
  }, []);

  const handleRunSummaryRailResizePointerDown = useCallback((
    event: React.PointerEvent<HTMLDivElement>,
  ) => {
    if (event.button !== 0 && event.button !== undefined) return;

    event.preventDefault();
    const maximumWidth = measureRunSummaryRailMaximumWidth();
    const startWidth = clampRunSummaryRailWidth(
      displayedRunSummaryRailWidth,
      maximumWidth,
    );
    runSummaryRailResizeSessionRef.current = {
      pointerId: event.pointerId,
      startX: event.clientX,
      startWidth,
      maximumWidth,
    };
    setRunSummaryRailMaximumWidth(maximumWidth);
    setRunSummaryRailWidth(startWidth);
    document.documentElement.classList.add(
      'push-quality-summary-rail-resizing',
    );
    try {
      event.currentTarget.setPointerCapture?.(event.pointerId);
    } catch {
      // The window-level pointer listeners keep resizing reliable even when
      // pointer capture is unavailable in an embedded browser.
    }
  }, [
    displayedRunSummaryRailWidth,
    measureRunSummaryRailMaximumWidth,
  ]);

  const handleRunSummaryRailResizePointerMove = useCallback((
    event: React.PointerEvent<HTMLDivElement>,
  ) => {
    const session = runSummaryRailResizeSessionRef.current;
    if (!session || session.pointerId !== event.pointerId) return;
    if (event.buttons === 0) {
      finishRunSummaryRailResize(event, false);
      return;
    }
    setRunSummaryRailWidth(clampRunSummaryRailWidth(
      session.startWidth + session.startX - event.clientX,
      session.maximumWidth,
    ));
  }, [finishRunSummaryRailResize]);

  const handleRunSummaryRailResizeKeyDown = useCallback((
    event: React.KeyboardEvent<HTMLDivElement>,
  ) => {
    if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return;
    event.preventDefault();
    const maximumWidth = measureRunSummaryRailMaximumWidth();
    setRunSummaryRailMaximumWidth(maximumWidth);
    setRunSummaryRailWidth(current => {
      const displayedCurrent = clampRunSummaryRailWidth(current, maximumWidth);
      if (event.key === 'Home') return RUN_SUMMARY_RAIL_MIN_WIDTH;
      if (event.key === 'End') return maximumWidth;
      const delta = event.key === 'ArrowLeft'
        ? RUN_SUMMARY_RAIL_KEYBOARD_STEP
        : -RUN_SUMMARY_RAIL_KEYBOARD_STEP;
      return clampRunSummaryRailWidth(displayedCurrent + delta, maximumWidth);
    });
  }, [measureRunSummaryRailMaximumWidth]);

  useEffect(() => {
    selectedRunTabRef.current = selectedRunTab;
  }, [selectedRunTab]);

  const scrollCentralRunSectionIntoView = useCallback((
    tab: SelectedRunTab,
    behavior: ScrollBehavior = 'smooth',
  ): boolean => {
    const target = document.getElementById(runSectionId(tab));
    const report = runReportContentRef.current;
    if (!target || !report?.contains(target)) return false;
    target.scrollIntoView?.({ behavior, block: 'start' });
    return true;
  }, []);

  useEffect(() => {
    if (!initialRunId) {
      defaultRunTabAppliedRef.current = null;
      return;
    }
    if (
      !run?.runId
      || requestedRunTab !== null
      || defaultRunTabAppliedRef.current === run.runId
    ) return;

    const firstAvailableTab = selectedRunTabs[0]?.id;
    if (!firstAvailableTab) return;
    defaultRunTabAppliedRef.current = run.runId;
    selectedRunTabRef.current = firstAvailableTab;
    pendingRunTabScroll.current = firstAvailableTab;
    setSelectedRunTab(firstAvailableTab);
    scrollCentralRunSectionIntoView(firstAvailableTab, 'auto');

    let releaseFrame: number | null = null;
    const scrollFrame = window.requestAnimationFrame(() => {
      scrollCentralRunSectionIntoView(firstAvailableTab, 'auto');
      releaseFrame = window.requestAnimationFrame(() => {
        if (pendingRunTabScroll.current === firstAvailableTab) {
          pendingRunTabScroll.current = null;
        }
      });
    });
    return () => {
      window.cancelAnimationFrame(scrollFrame);
      if (releaseFrame !== null) window.cancelAnimationFrame(releaseFrame);
    };
  }, [
    initialRunId,
    requestedRunTab,
    run?.runId,
    scrollCentralRunSectionIntoView,
    selectedRunTabs,
  ]);

  useEffect(() => {
    if (initialRunId && requestedRunTab !== 'overview' && !run) return;
    if (!selectedRunTabs.some((item) => item.id === selectedRunTab)) {
      selectedRunTabRef.current = 'overview';
      pendingRunTabScroll.current = null;
      setSelectedRunTab('overview');
    }
  }, [
    initialRunId,
    requestedRunTab,
    run,
    selectedRunTab,
    selectedRunTabs,
  ]);

  useEffect(() => {
    if (!initialRunId) return undefined;
    const syncHashNavigation = () => {
      const nextSection = explicitRunSectionFromLocation(
        window.location.search,
      ) ?? selectedRunTabs[0]?.id ?? 'overview';
      if (nextSection === 'score') {
        pendingRunTabScroll.current = null;
        window.requestAnimationFrame(() => {
          document.getElementById(runSectionId('score'))?.scrollIntoView?.({
            behavior: 'smooth',
            block: 'start',
          });
        });
        return;
      }
      const nextTab = nextSection;
      selectedRunTabRef.current = nextTab;
      pendingRunTabScroll.current = nextTab;
      setSelectedRunTab(nextTab);
      window.requestAnimationFrame(() => {
        scrollCentralRunSectionIntoView(nextTab);
      });
    };
    window.addEventListener('hashchange', syncHashNavigation);
    return () => window.removeEventListener('hashchange', syncHashNavigation);
  }, [initialRunId, scrollCentralRunSectionIntoView, selectedRunTabs]);

  useEffect(() => {
    const loaded = statusQuery.data;
    if (!loaded || loaded.runId !== activeRunId) return;
    setDraft(loaded);
    if (loaded.projectId !== projectId) {
      setProjectId(loaded.projectId);
      setStoredProjectId(loaded.projectId);
    }
  }, [
    activeRunId,
    projectId,
    setStoredProjectId,
    statusQuery.data,
  ]);

  const syncRun = (response: PushEvaluationResponse) => {
    queryClient.setQueryData(
      pushQualityKeys.run(response.runId),
      response,
    );
    void invalidatePushQualityMutation(queryClient, {
      type: 'RUN_SNAPSHOT_APPLIED',
      projectId: response.projectId,
      runId: response.runId,
    });
    if (response.projectId === activeProjectId.current) {
      setDraft(response);
    }
  };

  useEffect(() => {
    if (!draft || draft.evaluationStarted) return;
    if (mappedDraftRunId.current === draft.runId) return;
    setMapping(draft.preflight.proposedColumnMapping ?? emptyMapping);
    mappedDraftRunId.current = draft.runId;
  }, [draft]);

  useEffect(() => {
    if (requestedAllProjects && !initialRunId) {
      if (projectId) {
        activeProjectId.current = '';
        setProjectId('');
        setProfileId('');
        setFile(null);
        setDraft(null);
      }
      return;
    }
    if (!projectsQuery.data?.length) return;
    const next = resolvePushQualityProjectId(
      requestedProjectId,
      projectId,
      storedProjectId,
      projectsQuery.data,
    );
    if (next !== projectId) {
      activeProjectId.current = next;
      setProjectId(next);
      setProfileId('');
      setFile(null);
      setDraft(null);
    }
    if (next !== storedProjectId) setStoredProjectId(next);
  }, [
    projectId,
    initialRunId,
    projectsQuery.data,
    requestedAllProjects,
    requestedProjectId,
    setStoredProjectId,
    storedProjectId,
  ]);

  useEffect(() => {
    const fallbackProfile = profiles.find((profile) => profile.defaultProfile)
      ?? profiles[0];
    if (!fallbackProfile) return;
    if (!profileId) setProfileId(fallbackProfile.id);
    if (profileId && !profiles.some((profile) => profile.id === profileId)) {
      setProfileId(fallbackProfile.id);
    }
  }, [profileId, profiles]);

  useEffect(() => {
    if (referenceSnapshotId
      && !referenceSnapshots.some(
        (snapshot) => snapshot.id === referenceSnapshotId,
      )) {
      setReferenceSnapshotId('');
    }
  }, [referenceSnapshotId, referenceSnapshots]);

  const uploadMutation = useMutation({
    mutationFn: (request: UploadRequest) => (
      uploadPushEvaluationCsv(
        request.projectId,
        request.file,
      )
    ),
    onSuccess: (response, request) => {
      void invalidatePushQualityMutation(queryClient, {
        type: 'HISTORY_CHANGED',
        projectId: response.projectId,
      });
      if (
        request.sequence !== uploadSequence.current
        || response.projectId !== request.projectId
      ) {
        return;
      }
      setDraft({
        ...response,
        apiVersion: 'v1',
      });
      idempotencyKey.current = createIdempotencyKey();
    },
  });

  const startMutation = useMutation({
    mutationFn: () => startPushEvaluation(
      {
        ...draft!,
        apiVersion: 'v1',
      },
      {
        columnMapping: completeColumnMapping(mapping),
        evaluationProfileId: profileId,
        campaignContext: campaignContext.trim() || null,
        referenceSnapshotId: referenceSnapshotId || null,
      },
      idempotencyKey.current,
    ),
    onSuccess: syncRun,
  });

  const cancelMutation = useMutation({
    mutationFn: (runId: string) => cancelPushEvaluation(runId),
    onSuccess: syncRun,
  });

  const pauseMutation = useMutation({
    mutationFn: (runId: string) => pausePushEvaluation(runId),
    onSuccess: syncRun,
  });

  const resumeMutation = useMutation({
    mutationFn: (runId: string) => resumePushEvaluation(runId),
    onSuccess: syncRun,
  });

  const retryMutation = useMutation({
    mutationFn: async (source: PushEvaluationResponse) => {
      const operation = await retryOperation.prepare(
        { reasonCode: 'USER_TECHNICAL_RETRY' },
        {
          runStatus: source.status,
          jobStatus: source.job?.status ?? null,
          checkpointRowNumber: source.job?.checkpointRowNumber ?? null,
          attemptCount: source.job?.attemptCount ?? null,
          nextAttemptAt: source.job?.nextAttemptAt ?? null,
          failureCode: source.job?.failureCode ?? source.failureCode,
        },
      );
      return retryPushEvaluation(source.runId, operation.idempotencyKey);
    },
    onSuccess: async (_, source) => {
      retryOperation.acknowledge();
      const refreshed = await getPushEvaluationStatus(source.runId);
      syncRun(refreshed);
    },
  });

  const rescoreMutation = useMutation({
    mutationFn: ({
      runId,
      idempotencyKey: commandKey,
    }: {
      runId: string;
      idempotencyKey: string;
    }) => rescorePushEvaluation(runId, commandKey),
    onSuccess: (response) => {
      syncRun(response);
      navigate(`/ai-agent-testing/push-quality/${response.runId}`);
    },
  });

  useEffect(() => {
    rescoreIdempotencyKey.current = createIdempotencyKey();
  }, [draft?.runId]);

  const headers = draft?.preflight.headers ?? [];
  const previewRows = useMemo<Array<Record<string, string>>>(() => (
    (
      draft?.status === 'UPLOADED'
      && !draft.evaluationStarted
      && draft.sourceState === 'AVAILABLE'
        ? (
          (draftPreviewQuery.data?.previewRows.length ?? 0) > 0
            ? draftPreviewQuery.data!.previewRows
            : draft.preflight.previewRows
        )
        : []
    )
  ), [
    draft?.evaluationStarted,
    draft?.preflight.previewRows,
    draft?.runId,
    draft?.sourceState,
    draft?.status,
    draftPreviewQuery.data?.previewRows,
  ]);
  const automaticSchemaReady = Boolean(
    draft?.schemaReady
    && draft.preflight.status === 'READY'
    && draft.preflight.inputSchemaVersion === 'push-candidate-row-v2',
  );
  const mappingComplete = useMemo(() => {
    const values = Object.values(mapping).filter(
      (value): value is string => Boolean(value),
    );
    return Boolean(mapping.pushTitle)
      && Boolean(mapping.pushText)
      && Boolean(mapping.insightTitle) === Boolean(mapping.insightDescription)
      && new Set(values).size === values.length
      && values.every(value => headers.includes(value));
  }, [headers, mapping]);
  const insightMappingIncomplete = Boolean(mapping.insightTitle)
    !== Boolean(mapping.insightDescription);
  const unresolvedPreflightErrors = useMemo(() => (
    draft?.preflightErrors.filter((error) => {
      if (error.code === 'INSIGHT_PAIR_INCOMPLETE') {
        return insightMappingIncomplete;
      }
      if (error.code !== 'MAPPING_REQUIRED') return true;
      if (error.field === 'pushTitle') return !mapping.pushTitle;
      if (error.field === 'pushText') return !mapping.pushText;
      if (
        error.field === 'id'
        || error.field === 'insightTitle'
        || error.field === 'insightDescription'
      ) {
        return false;
      }
      return true;
    }) ?? []
  ), [
    draft?.preflightErrors,
    insightMappingIncomplete,
    mapping.insightDescription,
    mapping.insightTitle,
    mapping.pushText,
    mapping.pushTitle,
  ]);
  const effectiveIgnoredHeaders = useMemo(() => {
    const selected = new Set(Object.values(mapping).filter(Boolean));
    return headers.filter(header => !selected.has(header));
  }, [headers, mapping]);
  const schemaReady = Boolean(
    draft?.preflight.inputSchemaVersion === 'push-candidate-row-v2'
    && mappingComplete,
  );
  const correctedMappingCanStart = Boolean(
    draft?.preflight.status === 'NEEDS_MAPPING'
    && draft.sourceState === 'AVAILABLE',
  );
  const canStart = Boolean(
    draft
    && !draft.evaluationStarted
    && draft.status === 'UPLOADED'
    && (draft.startAllowed || correctedMappingCanStart)
    && schemaReady
    && profileId
    && !startMutation.isPending,
  );

  const chooseFile = (next: File | null): number => {
    const nextSequence = uploadSequence.current + 1;
    uploadSequence.current = nextSequence;
    setFile(next);
    setDraft(null);
    setMapping(emptyMapping);
    mappedDraftRunId.current = null;
    uploadMutation.reset();
    startMutation.reset();
    cancelMutation.reset();
    pauseMutation.reset();
    resumeMutation.reset();
    retryMutation.reset();
    rescoreMutation.reset();
    return nextSequence;
  };

  const updateMapping = (
    field: keyof PushColumnMappingProposal,
    value: string,
  ) => setMapping(current => ({
    ...current,
    [field]: value || null,
  }));

  const chooseAndUploadFile = (next: File | null) => {
    const sequence = chooseFile(next);
    if (
      next
      && projectId
      && isSupportedUploadFile(next)
      && next.size <= 10 * 1024 * 1024
    ) {
      uploadMutation.mutate({
        file: next,
        projectId,
        sequence,
        apiVersion: 'v1',
      });
    }
  };

  const changeProfile = (nextProfileId: string) => {
    const nextProfile = profiles.find(
      profile => profile.id === nextProfileId,
    );
    setProfileId(nextProfileId);
    if (
      file
      && projectId
      && nextProfile
    ) {
      const sequence = chooseFile(file);
      uploadMutation.mutate({
        file,
        projectId,
        sequence,
        apiVersion: 'v1',
      });
    }
  };

  const changeProject = (nextProjectId: string) => {
    activeProjectId.current = nextProjectId;
    setProjectId(nextProjectId);
    if (nextProjectId) setStoredProjectId(nextProjectId);
    setProfileId('');
    chooseFile(null);
  };

  const reset = () => {
    chooseFile(null);
    idempotencyKey.current = createIdempotencyKey();
    if (fileInput.current) fileInput.current.value = '';
    if (initialRunId) navigate('/ai-agent-testing/push-quality/audits');
  };

  const selectRunTab = useCallback((
    nextTab: SelectedRunTab,
    navigationTarget?: string,
  ) => {
    selectedRunTabRef.current = nextTab;
    pendingRunTabScroll.current = nextTab;
    setSelectedRunTab(nextTab);
    if (!initialRunId) return;

    const parameters = new URLSearchParams(window.location.search);
    parameters.delete('view');
    const query = parameters.toString();
    navigate(navigationTarget ?? `/ai-agent-testing/push-quality/${encodeURIComponent(
      initialRunId,
    )}${query ? `?${query}` : ''}#${runSectionId(nextTab)}`);
    window.requestAnimationFrame(() => {
      scrollCentralRunSectionIntoView(nextTab);
    });
  }, [initialRunId, navigate, scrollCentralRunSectionIntoView]);

  useEffect(() => {
    if (!initialRunId || !run?.runId || !window.location.hash) return;
    const targetSection = explicitRunSectionFromLocation(
      window.location.search,
    );
    if (!targetSection) return;
    const target = document.getElementById(runSectionId(targetSection));
    if (!target) return;
    if (targetSection === 'score') {
      const frame = window.requestAnimationFrame(() => {
        target.scrollIntoView?.({ behavior: 'smooth', block: 'start' });
      });
      return () => window.cancelAnimationFrame(frame);
    }
    const targetTab = targetSection;
    selectedRunTabRef.current = targetTab;
    pendingRunTabScroll.current = targetTab;
    setSelectedRunTab(targetTab);
    const frame = window.requestAnimationFrame(() => {
      scrollCentralRunSectionIntoView(targetTab);
    });
    return () => window.cancelAnimationFrame(frame);
  }, [initialRunId, run?.runId, scrollCentralRunSectionIntoView]);

  useEffect(() => {
    if (!initialRunId || !run?.runId) return undefined;

    const reportContent = runReportContentRef.current;
    if (!reportContent) return undefined;

    let scrollRoot: HTMLElement | null = reportContent.parentElement;
    while (scrollRoot) {
      const overflowY = window.getComputedStyle(scrollRoot).overflowY;
      if (/(auto|scroll|overlay)/.test(overflowY)) break;
      scrollRoot = scrollRoot.parentElement;
    }

    const updateActiveSection = () => {
      const renderedSections = selectedRunTabs.flatMap((item) => {
        const element = document.getElementById(item.panelId);
        return element && reportContent.contains(element)
          ? [{ rect: element.getBoundingClientRect(), tab: item.id }]
          : [];
      });
      if (!renderedSections.some(({ rect }) => rect.height > 0)) return;

      const scrollingElement = document.scrollingElement;
      const scrollTop = scrollRoot?.scrollTop ?? scrollingElement?.scrollTop ?? 0;
      const scrollHeight = scrollRoot?.scrollHeight
        ?? scrollingElement?.scrollHeight
        ?? 0;
      const clientHeight = scrollRoot?.clientHeight
        ?? scrollingElement?.clientHeight
        ?? window.innerHeight;
      const atScrollStart = scrollTop <= 2;
      const atScrollEnd = scrollHeight > clientHeight
        && scrollTop >= scrollHeight - clientHeight - 2;
      const activationLine = (scrollRoot?.getBoundingClientRect().top ?? 0) + 48;
      let nextTab = renderedSections[0].tab;

      if (atScrollStart) {
        nextTab = renderedSections[0].tab;
      } else if (atScrollEnd) {
        nextTab = renderedSections[renderedSections.length - 1].tab;
      } else {
        renderedSections.forEach(({ rect, tab }) => {
          if (rect.top <= activationLine) nextTab = tab;
        });
      }

      const pendingTab = pendingRunTabScroll.current;
      if (pendingTab) {
        if (nextTab !== pendingTab) return;
        pendingRunTabScroll.current = null;
      }
      if (selectedRunTabRef.current === nextTab) return;

      selectedRunTabRef.current = nextTab;
      setSelectedRunTab(nextTab);
      const nextHash = `#${runSectionId(nextTab)}`;
      if (window.location.hash !== nextHash) {
        window.history.replaceState(
          window.history.state,
          '',
          `${window.location.pathname}${window.location.search}${nextHash}`,
        );
      }
    };

    let frame: number | null = null;
    const scheduleUpdate = () => {
      if (frame !== null) return;
      frame = window.requestAnimationFrame(() => {
        frame = null;
        updateActiveSection();
      });
    };

    const releasePendingTabScroll = () => {
      if (!pendingRunTabScroll.current) return;
      pendingRunTabScroll.current = null;
      scheduleUpdate();
    };

    const scrollTarget: HTMLElement | Window = scrollRoot ?? window;
    scrollTarget.addEventListener('scroll', scheduleUpdate, { passive: true });
    scrollTarget.addEventListener('scrollend', releasePendingTabScroll, {
      passive: true,
    });
    scrollTarget.addEventListener('wheel', releasePendingTabScroll, {
      passive: true,
    });
    scrollTarget.addEventListener('touchstart', releasePendingTabScroll, {
      passive: true,
    });
    window.addEventListener('resize', scheduleUpdate);
    const reportObserver = new MutationObserver(scheduleUpdate);
    reportObserver.observe(reportContent, { childList: true, subtree: true });
    scheduleUpdate();
    return () => {
      scrollTarget.removeEventListener('scroll', scheduleUpdate);
      scrollTarget.removeEventListener('scrollend', releasePendingTabScroll);
      scrollTarget.removeEventListener('wheel', releasePendingTabScroll);
      scrollTarget.removeEventListener('touchstart', releasePendingTabScroll);
      window.removeEventListener('resize', scheduleUpdate);
      reportObserver.disconnect();
      if (frame !== null) window.cancelAnimationFrame(frame);
    };
  }, [initialRunId, run?.runId, selectedRunTabs]);

  const agentOpsUrl = run?.evaluationStarted
    ? `/agentops/metrics-hub?source=push-quality&projectId=${
      encodeURIComponent(run.projectId)
    }&pushRunId=${encodeURIComponent(run.runId)}`
    : null;
  const rescoreAvailable = Boolean(
    initialRunId && run?.allowedActions.includes('RESCORE'),
  );
  const startFullAuditAgain = useCallback(async () => {
    if (!run || !rescoreAvailable) return;
    if (await confirmAction({
      title: 'Повторить весь аудит?',
      message: 'Будет создан новый неизменяемый запуск для повторной проверки всего файла '
        + 'со снимком конфигурации исходного аудита. Исходный запуск и его диагностика '
        + 'не изменятся. Чтобы применить текущий конфигурируемый план, загрузите файл как новый аудит.',
      confirmLabel: 'Повторить аудит',
      tone: 'warning',
    })) {
      rescoreMutation.mutate({
        runId: run.runId,
        idempotencyKey: rescoreIdempotencyKey.current,
      });
    }
  }, [rescoreAvailable, rescoreMutation, run]);

  const cancelCurrentRun = useCallback(async () => {
    if (!run) return;
    if (await confirmAction({
      title: 'Отменить аудит?',
      message: 'Уже сохранённые диагностические данные останутся доступны.',
      confirmLabel: 'Отменить аудит',
      tone: 'warning',
    })) {
      cancelMutation.mutate(run.runId);
    }
  }, [cancelMutation, run]);

  const runCommandPending = startMutation.isPending
    || resumeMutation.isPending
    || retryMutation.isPending
    || rescoreMutation.isPending
    || cancelMutation.isPending;
  const runCommandPendingLabel = startMutation.isPending
    || resumeMutation.isPending
    ? 'Запускаем проверки аудита…'
    : retryMutation.isPending || rescoreMutation.isPending
      ? 'Перезапускаем проверки аудита…'
      : cancelMutation.isPending
        ? 'Останавливаем проверки аудита…'
        : '';
  const runCommandError = cancelMutation.isError
    ? {
        error: cancelMutation.error,
        fallback: 'Не удалось остановить проверки аудита.',
      }
    : resumeMutation.isError
      ? {
          error: resumeMutation.error,
          fallback: 'Не удалось запустить проверки аудита.',
        }
      : retryMutation.isError
        ? {
            error: retryMutation.error,
            fallback: 'Не удалось перезапустить этап проверок.',
          }
        : rescoreMutation.isError
          ? {
              error: rescoreMutation.error,
              fallback: 'Не удалось запустить повторный аудит.',
            }
          : null;
  const hasRunNavigationActions = Boolean(run && (
    run.allowedActions.includes('RETRY')
    || run.allowedActions.includes('PAUSE')
    || run.allowedActions.includes('RESUME')
    || run.allowedActions.includes('CANCEL')
  ));
  const triageHref = run
    && initialRunId
    && run.evaluationStarted
    && visibleProgress.processedRows > 0
    ? `${buildPushQualityTriageRoute(run.runId)}${run.projectId
      ? `?projectId=${encodeURIComponent(run.projectId)}`
      : ''}`
    : null;

  return (
    <PushQualitySectionShell
      activeSection="audits"
      title="Аудит push-контента"
      projectId={projectId}
      breadcrumbFileName={
        run?.sourceFilename
        ?? file?.name
        ?? (run?.sourceSha256
          ? `CSV · ${run.sourceSha256.slice(0, 12)}`
          : null)
      }
      onProjectChange={(nextProjectId) => {
        changeProject(nextProjectId);
        navigate(`/ai-agent-testing/push-quality/audits${
          nextProjectId
            ? `?projectId=${encodeURIComponent(nextProjectId)}`
            : ''
          }`);
      }}
      navigationActions={(
        rescoreAvailable
        || (!run && !initialRunId)
        || hasRunNavigationActions
        || Boolean(initialRunId)
      ) ? (
        <>
          {triageHref && (
            <PushButton
              as="a"
              appearance="secondary"
              href={triageHref}
            >
              Триаж строк
            </PushButton>
          )}
          {run?.allowedActions.includes('RETRY') && (
            <PushButton
              appearance="secondary"
              icon={retryMutation.isPending
                ? <PushSpinner size="tiny" />
                : <RefreshCw />}
              disabled={retryMutation.isPending
                || cancelMutation.isPending
                || rescoreMutation.isPending
                || pauseMutation.isPending
                || resumeMutation.isPending}
              onClick={() => retryMutation.mutate(run)}
            >
              Повторить этап
            </PushButton>
          )}
          {rescoreAvailable ? (
            <PushButton
              appearance="secondary"
              aria-label="Повторить весь аудит"
              icon={rescoreMutation.isPending
                ? <PushSpinner size="tiny" />
                : <RefreshCw />}
              disabled={rescoreMutation.isPending
                || retryMutation.isPending
                || cancelMutation.isPending
                || pauseMutation.isPending
                || resumeMutation.isPending}
              onClick={() => { void startFullAuditAgain(); }}
            >
              Повторить аудит
            </PushButton>
          ) : !run && !initialRunId ? (
            <div
              className={styles.uploadAction}
              aria-labelledby="upload-title"
              aria-busy={uploadMutation.isPending}
            >
              <h2 id="upload-title" className={styles.visuallyHidden}>
                Загрузите CSV или XLSX с push и пользовательскими инсайтами
              </h2>
              <input
                ref={fileInput}
                type="file"
                aria-label="CSV- или XLSX-файл с push и пользовательскими инсайтами"
                accept={`.csv,.xlsx,text/csv,${XLSX_MEDIA_TYPE}`}
                disabled={
                  !projectId
                  || projectsQuery.isLoading
                  || uploadMutation.isPending
                }
                hidden
                onChange={(event) => chooseAndUploadFile(
                  event.target.files?.[0] ?? null,
                )}
              />
              <ThemeButton
                variant="primary"
                icon={<FileUp />}
                loading={uploadMutation.isPending}
                disabled={
                  !projectId
                  || projectsQuery.isLoading
                }
                title={!projectId
                  ? 'Выберите проект в списке слева'
                  : undefined}
                onClick={() => {
                  if (fileInput.current) {
                    fileInput.current.value = '';
                    fileInput.current.click();
                  }
                }}
              >
                Загрузить файл
              </ThemeButton>
              <span
                className={styles.visuallyHidden}
                role="status"
                aria-live="polite"
              >
                {uploadMutation.isPending
                  ? 'Загружаем и проверяем файл'
                  : ''}
              </span>
            </div>
          ) : null}
          {run?.allowedActions.includes('CANCEL') && (
            <PushButton
              appearance="secondary"
              disabled={cancelMutation.isPending
                || retryMutation.isPending
                || rescoreMutation.isPending
                || pauseMutation.isPending
                || resumeMutation.isPending}
              onClick={() => { void cancelCurrentRun(); }}
            >
              Отменить аудит
            </PushButton>
          )}
          {run?.allowedActions.includes('PAUSE') && (
            <PushButton
              appearance="secondary"
              icon={pauseMutation.isPending
                ? <PushSpinner size="tiny" />
                : <Pause />}
              disabled={pauseMutation.isPending
                || resumeMutation.isPending
                || cancelMutation.isPending
                || retryMutation.isPending
                || rescoreMutation.isPending}
              onClick={() => pauseMutation.mutate(run.runId)}
            >
              Поставить на паузу
            </PushButton>
          )}
          {run?.allowedActions.includes('RESUME') && (
            <PushButton
              appearance="secondary"
              icon={resumeMutation.isPending
                ? <PushSpinner size="tiny" />
                : <Play />}
              disabled={resumeMutation.isPending
                || pauseMutation.isPending
                || cancelMutation.isPending
                || retryMutation.isPending
                || rescoreMutation.isPending}
              onClick={() => resumeMutation.mutate(run.runId)}
            >
              Возобновить аудит
            </PushButton>
          )}
        </>
      ) : undefined}
      contextNavigation={initialRunId ? {
        kind: 'anchors',
        ariaLabel: 'Разделы выбранного файла',
        selectedValue: selectedRunTab,
        items: selectedRunTabs,
        onSelect: (id) => {
          selectRunTab(id as SelectedRunTab);
        },
      } : undefined}
      actions={initialRunId && run && !run.evaluationStarted ? (
        <PushButton
          appearance="primary"
          icon={startMutation.isPending
            ? <PushSpinner size="tiny" />
            : <Play />}
          disabled={!canStart}
          onClick={() => startMutation.mutate()}
        >
          Запустить аудит
        </PushButton>
      ) : !initialRunId && (agentOpsUrl || run) ? (
        <div className={styles.inlineActions}>
          {agentOpsUrl && (
            <PushButton
              as="a"
              appearance="secondary"
              href={agentOpsUrl}
              aria-label="Открыть карточку показателей в AgentOps"
              title="Открыть карточку показателей в AgentOps"
            >
              AgentOps
            </PushButton>
          )}
          {run && (
            <PushButton
              appearance="secondary"
              icon={<RefreshCw />}
              onClick={reset}
            >
              Новый файл
            </PushButton>
          )}
        </div>
      ) : undefined}
    >
      <div
        className={styles.page}
        data-push-quality-page
        data-run-summary={showRunSummaryRail ? 'true' : undefined}
        data-pending-setup={showPendingSetupRail ? 'true' : undefined}
        data-history-view={!run && !initialRunId ? 'true' : undefined}
      >
        <div className={styles.content}>
        <div
          ref={runSummaryLayoutRef}
          id={initialRunId ? 'push-quality-run-panel' : undefined}
          className={cspClassName(
            showRunSummaryRail || showPendingSetupRail ? {
              '--push-run-summary-rail-width': `${displayedRunSummaryRailWidth}px`,
            } : undefined,
            styles.body,
          )}
          data-run-detail={initialRunId ? 'true' : undefined}
          data-run-tab={initialRunId ? selectedRunTab : undefined}
          data-run-summary={showRunSummaryRail ? 'true' : undefined}
          data-pending-setup={showPendingSetupRail ? 'true' : undefined}
          data-history-view={!run && !initialRunId ? 'true' : undefined}
          role="region"
          aria-label={initialRunId
            ? 'Единый отчёт по выбранному файлу'
            : 'Рабочая область аудита push-контента'}
        >
          <div
            ref={runReportContentRef}
            data-run-report-content="true"
            className={styles.runReportContent}
          >
          <span
            className={styles.visuallyHidden}
            role="status"
            aria-live="polite"
          >
            {runCommandPendingLabel}
          </span>
          {runCommandError && (
            <PushFeedbackBanner intent="error" data-push-run-command-error>
              <PushFeedbackBody>
                {pushErrorText(runCommandError.error, runCommandError.fallback)}
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {initialRunId && statusQuery.isLoading && (
            <section
              id={runSectionId('overview')}
              className={styles.card}
              aria-live="polite"
            >
              <PushSpinner label="Загружаем запуск проверки…" />
            </section>
          )}
          {initialRunId && statusQuery.isError && (
            <section
              id={runSectionId('overview')}
              className={styles.card}
              aria-live="polite"
            >
              <PushFeedbackBanner
                className={styles.runLoadFailure}
                intent={isLegacyRunUnavailable(statusQuery.error)
                  ? 'warning'
                  : 'error'}
              >
                <PushFeedbackBody>
                  {isLegacyRunUnavailable(statusQuery.error)
                    ? errorText(statusQuery.error)
                    : `Не удалось открыть запуск проверки: ${
                      errorText(statusQuery.error)
                    }`}
                </PushFeedbackBody>
              </PushFeedbackBanner>
              <div className={styles.runActions}>
                {!isLegacyRunUnavailable(statusQuery.error) && (
                  <PushButton
                    icon={<RefreshCw />}
                    onClick={() => void statusQuery.refetch()}
                  >
                    Повторить запрос
                  </PushButton>
                )}
                <PushButton
                  appearance="primary"
                  onClick={() => navigate(
                    `/ai-agent-testing/push-quality/audits?projectId=${
                      encodeURIComponent(projectId)
                    }`,
                  )}
                >
                  Создать новый аудит
                </PushButton>
              </div>
            </section>
          )}
          {!run && !initialRunId && (
            (
              file && !isSupportedUploadFile(file)
            )
            || (
              file && file.size > 10 * 1024 * 1024
            )
            || projectsQuery.isError
            || uploadMutation.isError
          ) && (
            <section
              className={styles.uploadFeedback}
              aria-live="polite"
            >
              {file && !isSupportedUploadFile(file) && (
                <PushFeedbackBanner intent="error">
                  <PushFeedbackBody>
                    Нужен файл с расширением .csv или .xlsx.
                  </PushFeedbackBody>
                </PushFeedbackBanner>
              )}
              {file && file.size > 10 * 1024 * 1024 && (
                <PushFeedbackBanner intent="error">
                  <PushFeedbackBody>Файл превышает лимит 10 МиБ.</PushFeedbackBody>
                </PushFeedbackBanner>
              )}
              {projectsQuery.isError && (
                <PushFeedbackBanner intent="error">
                  <PushFeedbackBody>Не удалось загрузить доступные проекты.</PushFeedbackBody>
                </PushFeedbackBanner>
              )}
              {uploadMutation.isError && (
                <PushFeedbackBanner intent="error">
                  <PushFeedbackBody>
                    {errorText(uploadMutation.error)}
                  </PushFeedbackBody>
                </PushFeedbackBanner>
              )}
            </section>
          )}
          {!run && !initialRunId && (
            <PushEvaluationHistory
              projectId={projectId}
              allProjects={requestedAllProjects}
              projects={projectsQuery.data ?? []}
              projectsLoading={projectsQuery.isLoading}
              onOpen={(runId, runProjectId) => {
                const parameters = new URLSearchParams();
                if (runProjectId) parameters.set('projectId', runProjectId);
                const query = parameters.toString();
                navigate(`/ai-agent-testing/push-quality/${
                  encodeURIComponent(runId)
                }${query ? `?${query}` : ''}`);
              }}
              onOpenScore={(runId, runProjectId) => {
                const parameters = new URLSearchParams();
                const scoreProjectId = runProjectId ?? projectId;
                if (scoreProjectId) parameters.set('projectId', scoreProjectId);
                navigate(`/ai-agent-testing/push-quality/${
                  encodeURIComponent(runId)
                }?${parameters.toString()}#${runSectionId('score')}`);
              }}
            />
          )}

          {draft
            && !draft.evaluationStarted
            && (!initialRunId || selectedRunTab === 'overview') && (
            <div
              className={styles.pendingAuditLayout}
              data-pending-audit-layout="split"
            >
              <div
                className={styles.pendingAuditMain}
                data-pending-audit-main="true"
              >
              <PushFeedbackBanner
                id={initialRunId ? runSectionId('overview') : undefined}
                intent="info"
              >
                <PushFeedbackBody>
                  <strong>Файл загружен — оценка ещё не запущена.</strong>
                  {' '}Проверьте предварительные результаты и нажмите
                  «Запустить аудит».
                </PushFeedbackBody>
              </PushFeedbackBanner>

              <section className={styles.summaryGrid}>
                <article className={styles.metricCard}>
                  <span>Строк</span>
                  <strong>{draft.preflight.totalRows.toLocaleString('ru-RU')}</strong>
                </article>
                <article className={styles.metricCard}>
                  <span>Кодировка</span>
                  <strong>{draft.preflight.encoding}</strong>
                </article>
                <article className={styles.metricCard}>
                  <span>Разделитель</span>
                  <strong>{draft.preflight.delimiter === ',' ? 'Запятая' : draft.preflight.delimiter}</strong>
                </article>
                <article className={styles.metricCard}>
                  <span>SHA-256</span>
                  <code title={draft.sourceSha256}>
                    {draft.sourceSha256.slice(0, 12)}…
                  </code>
                </article>
              </section>

              {unresolvedPreflightErrors.length > 0 && (
                <PushFeedbackBanner intent="error">
                  <PushFeedbackBody>
                    {unresolvedPreflightErrors.map((error) => (
                      pushPreflightErrorLabel(
                        error.code,
                        error.field,
                        error.message,
                      )
                    )).join(' · ')}
                  </PushFeedbackBody>
                </PushFeedbackBanner>
              )}

              <PushDraftRowsPreviewTable
                runId={draft.runId}
                headers={headers}
                mapping={mapping}
                rows={previewRows}
                isFetching={draftPreviewQuery.isFetching}
                isError={draftPreviewQuery.isError}
                onRefresh={() => void draftPreviewQuery.refetch()}
              />
              </div>

              <div
                className={styles.runSummaryRailResizeHandle}
                role="separator"
                aria-label="Изменить ширину панели настройки аудита"
                aria-orientation="vertical"
                aria-valuemin={RUN_SUMMARY_RAIL_MIN_WIDTH}
                aria-valuemax={runSummaryRailMaximumWidth}
                aria-valuenow={displayedRunSummaryRailWidth}
                aria-valuetext={`${displayedRunSummaryRailWidth} пикселей`}
                tabIndex={0}
                title="Перетащите для изменения ширины. Стрелки — изменить, Home — минимальная ширина, End — максимальная, двойной клик — сбросить"
                onPointerDown={handleRunSummaryRailResizePointerDown}
                onPointerMove={handleRunSummaryRailResizePointerMove}
                onPointerUp={event => finishRunSummaryRailResize(event, false)}
                onPointerCancel={event => finishRunSummaryRailResize(event, true)}
                onKeyDown={handleRunSummaryRailResizeKeyDown}
                onDoubleClick={resetRunSummaryRailWidth}
              />

              <aside
                className={styles.pendingAuditRail}
                data-pending-audit-rail="true"
                aria-label="Настройка аудита"
              >
              <section
                className={`${styles.card} ${styles.pendingSetupCard}`}
                aria-labelledby="setup-title"
              >
                <div className={styles.sectionHeading}>
                  <div>
                    <h2 id="setup-title">
                      Настройте аудит
                    </h2>
                    <p>Изменения формы сами по себе не запускают оценку.</p>
                  </div>
                </div>

                <div
                  className={styles.schemaChecklist}
                  data-ready={schemaReady}
                  role="status"
                  aria-live="polite"
                >
                  <div className={styles.schemaChecklistHeader}>
                    <div>
                      <strong>
                        {automaticSchemaReady
                          ? 'Колонки Input v2 распознаны автоматически'
                          : schemaReady
                            ? 'Ручное сопоставление заполнено'
                            : 'Сопоставьте обязательные поля'}
                      </strong>
                      <span>
                        Для запуска достаточно заголовка и текста push. ID и
                        инсайт добавляют контекст для дополнительных проверок.
                      </span>
                    </div>
                    <PushStatusBadge
                      tone={schemaReady ? 'success' : 'danger'}
                      icon={schemaReady
                        ? <CircleCheck />
                        : <CircleX />}
                    >
                      Input v2 · Push обязателен
                    </PushStatusBadge>
                  </div>

                  <ul className={styles.schemaHeaderList}>
                    {REQUIRED_INPUT_HEADERS.map(([field, header, label]) => {
                      const mappedHeader = mapping[field];
                      const present = Boolean(mappedHeader);
                      return (
                        <li key={header} data-present={present}>
                          <span
                            className={styles.schemaHeaderIcon}
                            aria-hidden="true"
                          >
                            {present
                              ? <CircleCheck />
                              : <CircleX />}
                          </span>
                          <code>{header}</code>
                          <span>{label}</span>
                          <small>
                            {mappedHeader ? `→ ${mappedHeader}` : 'Не выбрано'}
                          </small>
                        </li>
                      );
                    })}
                  </ul>

                  <div className={styles.schemaChecklistHeader}>
                    <div>
                      <strong>Необязательный контекст</strong>
                      <span>
                        Можно не передавать ID и инсайт. Если используется
                        инсайт, выберите обе его колонки.
                      </span>
                    </div>
                  </div>
                  <ul className={styles.schemaHeaderList}>
                    {OPTIONAL_INPUT_HEADERS.map(([field, header, label]) => {
                      const mappedHeader = mapping[field];
                      const present = Boolean(mappedHeader);
                      return (
                        <li key={header} data-present={present}>
                          <span
                            className={styles.schemaHeaderIcon}
                            aria-hidden="true"
                          >
                            {present
                              ? <CircleCheck />
                              : <span>○</span>}
                          </span>
                          <code>{header}</code>
                          <span>{label}</span>
                          <small>
                            {mappedHeader ? `→ ${mappedHeader}` : 'Не используется'}
                          </small>
                        </li>
                      );
                    })}
                  </ul>

                  <details
                    key={draft.runId}
                    className={styles.mappingDisclosure}
                    open={!automaticSchemaReady || undefined}
                  >
                    <summary>Ручное сопоставление колонок</summary>
                    <p>
                      Заголовок и текст push обязательны. ID и пару полей
                      инсайта можно оставить в состоянии «Не использовать».
                    </p>
                    <div className={styles.mappingGrid}>
                      {ALL_INPUT_HEADERS.map(([field, header, label]) => {
                        const optional = OPTIONAL_INPUT_HEADERS.some(
                          ([optionalField]) => optionalField === field,
                        );
                        return (
                        <label className={styles.field} key={field}>
                          <span>
                            {label} <code>{header}</code>
                            {optional ? ' · необязательно' : ''}
                          </span>
                          <select
                            aria-label={`Колонка для ${header}`}
                            value={mapping[field] ?? ''}
                            onChange={event => updateMapping(
                              field,
                              event.target.value,
                            )}
                          >
                            <option value="">
                              {optional ? 'Не использовать' : 'Выберите колонку'}
                            </option>
                            {headers.map((candidate) => {
                              const selectedElsewhere = Object.entries(mapping)
                                .some(([key, value]) => (
                                  key !== field && value === candidate
                                ));
                              return (
                                <option
                                  key={candidate}
                                  value={candidate}
                                  disabled={selectedElsewhere}
                                >
                                  {candidate}
                                </option>
                              );
                            })}
                          </select>
                        </label>
                        );
                      })}
                    </div>
                  </details>

                  {insightMappingIncomplete && (
                    <p className={styles.validationHint} role="alert">
                      Для инсайта выберите одновременно `insight_title` и
                      `insight_description` либо не используйте оба поля.
                    </p>
                  )}

                  {effectiveIgnoredHeaders.length > 0 && (
                    <p className={styles.ignoredHeaders}>
                      <strong>Не участвуют в проверке:</strong>{' '}
                      {effectiveIgnoredHeaders.map((header) => (
                        <code key={header}>{header}</code>
                      ))}
                    </p>
                  )}
                </div>

                <div className={styles.formGrid}>
                  <label className={styles.field}>
                    <span>Профиль оценки</span>
                    <select
                      value={profileId}
                      onChange={(event) => changeProfile(event.target.value)}
                      disabled={profilesQuery.isLoading}
                    >
                      <option value="">
                        {profilesQuery.isLoading
                          ? 'Загрузка профилей…'
                          : 'Выберите профиль'}
                      </option>
                      {profiles.map((profile) => (
                        <option key={profile.id} value={profile.id}>
                          {profile.name} · v{profile.version}
                          {profile.defaultProfile ? ' · По умолчанию' : ''}
                        </option>
                      ))}
                    </select>
                    {selectedProfile && (
                      <span className={styles.fieldHint}>
                        {selectedProfile.aiMode === 'DECISION'
                          ? 'AI-проверки этой версии могут влиять на итог.'
                          : selectedProfile.aiMode === 'LEGACY'
                            ? 'Системный неизменяемый профиль предыдущей версии.'
                            : 'AI-проверки используются как подсказки и не могут самостоятельно ужесточить итог.'}
                      </span>
                    )}
                  </label>

                  <label className={styles.field}>
                    <span>Источник истины</span>
                    <select
                      value={referenceSnapshotId}
                      onChange={(event) => setReferenceSnapshotId(
                        event.target.value,
                      )}
                      disabled={referenceSnapshotsQuery.isLoading}
                    >
                      <option value="">
                        {referenceSnapshotsQuery.isLoading
                          ? 'Загрузка снимков…'
                          : 'Без проверки по источникам истины'}
                      </option>
                      {referenceSnapshots.map((snapshot) => (
                        <option key={snapshot.id} value={snapshot.id}>
                          {snapshot.name} · v{snapshot.version}
                        </option>
                      ))}
                    </select>
                  </label>

                  <label className={`${styles.field} ${styles.fullWidth}`}>
                    <span>Контекст кампании (необязательно)</span>
                    <textarea
                      value={campaignContext}
                      onChange={(event) => setCampaignContext(event.target.value)}
                      maxLength={4000}
                      placeholder="Цель, ограничения и допустимый тон коммуникации"
                    />
                  </label>
                </div>

                {profilesQuery.isSuccess && profiles.length === 0 && (
                  <PushFeedbackBanner intent="warning">
                    <PushFeedbackBody>
                      Для проекта нет опубликованного профиля оценки.
                    </PushFeedbackBody>
                  </PushFeedbackBanner>
                )}
                {profilesQuery.isError && (
                  <PushFeedbackBanner intent="error">
                    <PushFeedbackBody>
                      Не удалось загрузить профили оценки.
                    </PushFeedbackBody>
                  </PushFeedbackBanner>
                )}
                {!schemaReady && (
                  <p className={styles.validationHint}>
                    {`Сопоставьте разные колонки для «${PUSH_QUALITY_COLUMN_LABELS.pushTitle}» и «${PUSH_QUALITY_COLUMN_LABELS.pushText}». ID и инсайт можно не использовать.`}
                  </p>
                )}
                {startMutation.isError && (
                  <PushFeedbackBanner intent="error">
                    <PushFeedbackBody>
                      {errorText(startMutation.error)}
                    </PushFeedbackBody>
                  </PushFeedbackBanner>
                )}

                {!initialRunId && <div className={styles.startBar}>
                  <div>
                    <strong>Готовы начать?</strong>
                    <span>
                      Только эта кнопка создаёт фоновое задание оценки.
                    </span>
                  </div>
                  <PushButton
                    appearance="primary"
                    size="large"
                    icon={startMutation.isPending
                      ? <PushSpinner size="tiny" />
                      : <Play />}
                    disabled={!canStart}
                    onClick={() => startMutation.mutate()}
                  >
                    Запустить аудит
                  </PushButton>
                </div>}
              </section>
              </aside>
            </div>
          )}

          {run?.evaluationStarted
            && run.status !== 'COMPLETED'
            && initialRunId && (
              <section
                id={runSectionId('sourceRows')}
                className={styles.runReportPanel}
                aria-label="Строки файла"
              >
                <PushSourceRowsTable
                  runId={run.runId}
                  live
                  poll={!TERMINAL_STATUSES.has(run.status)}
                  sourceState={run.sourceState}
                  expectedTotalChecks={run.evaluatorPlan?.bindings.length}
                  evaluatorResultsSectionId={runSectionId('evaluatorResults')}
                  allEvaluatorResultsSectionId={runSectionId('allEvaluatorResults')}
                />
              </section>
          )}
          {run?.evaluationStarted
            && run.status !== 'COMPLETED'
            && initialRunId && (
              <PushRunIntermediateOverview
                run={run}
                progress={visibleProgress}
              />
          )}
          {run?.evaluationStarted
            && !TERMINAL_STATUSES.has(run.status)
            && !initialRunId && (
                <PushSourceRowsTable
                  runId={run.runId}
                  live
                  sourceState={run.sourceState}
                  expectedTotalChecks={run.evaluatorPlan?.bindings.length}
                  evaluatorResultsSectionId={runSectionId('evaluatorResults')}
                  allEvaluatorResultsSectionId={runSectionId('allEvaluatorResults')}
                />
          )}
          {run?.status === 'COMPLETED' && !initialRunId && (
            <>
              <PushMetricDashboard
                projectId={projectId}
                runId={run.runId}
                sourceState={run.sourceState}
                expectedTotalChecks={run.evaluatorPlan?.bindings.length}
              />
              <PushRunComparison
                projectId={projectId}
                candidateRunId={run.runId}
              />
            </>
          )}
          {run?.status === 'COMPLETED'
            && initialRunId && (
              <PushMetricDashboard
                projectId={projectId}
                runId={run.runId}
                sourceState={run.sourceState}
                expectedTotalChecks={run.evaluatorPlan?.bindings.length}
                view="unified"
                onOpenFindings={(target) => selectRunTab('sourceRows', target)}
                sourceRowsSectionId={runSectionId('sourceRows')}
                evaluatorResultsSectionId={runSectionId('evaluatorResults')}
                allEvaluatorResultsSectionId={runSectionId('allEvaluatorResults')}
                overviewSectionId={runSectionId('overview')}
              />
          )}
          {run?.status === 'COMPLETED' && initialRunId && (
            <section
              id={runSectionId('comparison')}
              className={styles.runReportPanel}
              aria-label="Сравнение"
            >
              <PushRunComparison
                projectId={projectId}
                candidateRunId={run.runId}
              />
            </section>
          )}
          </div>
          {showRunSummaryRail && run && (
            <>
              <div
                className={styles.runSummaryRailResizeHandle}
                role="separator"
                aria-label="Изменить ширину сводки аудита"
                aria-orientation="vertical"
                aria-valuemin={RUN_SUMMARY_RAIL_MIN_WIDTH}
                aria-valuemax={runSummaryRailMaximumWidth}
                aria-valuenow={displayedRunSummaryRailWidth}
                aria-valuetext={`${displayedRunSummaryRailWidth} пикселей`}
                tabIndex={0}
                title="Перетащите для изменения ширины. Стрелки — изменить, Home — минимальная ширина, End — максимальная, двойной клик — сбросить"
                onPointerDown={handleRunSummaryRailResizePointerDown}
                onPointerMove={handleRunSummaryRailResizePointerMove}
                onPointerUp={event => finishRunSummaryRailResize(event, false)}
                onPointerCancel={event => finishRunSummaryRailResize(event, true)}
                onKeyDown={handleRunSummaryRailResizeKeyDown}
                onDoubleClick={resetRunSummaryRailWidth}
              />
              <PushRunSummaryRail
                run={run}
                progress={visibleProgress}
              />
            </>
          )}
        </div>
      </div>
      </div>
    </PushQualitySectionShell>
  );
};
