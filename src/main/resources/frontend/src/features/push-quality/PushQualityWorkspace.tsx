import {
  Button,
  MessageBar,
  MessageBarBody,
  ProgressBar,
  Spinner,
  Text,
} from '@fluentui/react-components';
import {
  ArrowClockwise20Regular,
  CheckmarkCircle20Regular,
  Pause20Regular,
  Play20Regular,
} from '@fluentui/react-icons';
import {
  useMutation,
  useQuery,
  useQueryClient,
} from '@tanstack/react-query';
import { Upload } from 'lucide-react';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import { confirmAction } from '@/components/confirmation/confirmAction';
import {
  AppStatusBadge,
  type AppStatusTone,
} from '../../components/fluent';
import { Button as ThemeButton } from '../../components/elements';
import type { ColumnDef } from '../../components/table';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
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
import { PushDataTable } from './PushDataTable';
import type {
  PushColumnMapping,
  PushEvaluationResponse,
  StartPushEvaluationRequest,
} from './types';
import { PushEvaluationHistory } from './PushEvaluationHistory';
import {
  PushMetricDashboard,
  type PushMetricSnapshotContext,
} from './PushMetricDashboard';
import { PushScoreExplanation } from './PushScoreExplanation';
import { PushSourceRowsTable } from './PushSourceRowsTable';
import { PushRunComparison } from './PushRunComparison';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import {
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
import { formatPushDateTime } from './pushQualityFormatting';

const PROVIDERS = {
  FCM: '00000000-0000-4000-8000-000000000001',
  APNS: '00000000-0000-4000-8000-000000000002',
  CUSTOM: '00000000-0000-4000-8000-000000000003',
} as const;

const TERMINAL_STATUSES = new Set([
  'COMPLETED',
  'FAILED',
  'CANCELLED',
]);

const LIVE_CHECKPOINT_STATUSES = new Set([
  'VALIDATING',
  'EVALUATING',
]);

type VisibleRunProgress = {
  progress: number;
  processedRows: number;
};

type PreviewTableRow = Record<string, string> & {
  __rowId: string;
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
  return {
    progress: run.progress,
    processedRows: run.processedRows,
  };
};

const emptyMapping: PushColumnMapping = {
  userId: '',
  title: '',
  description: '',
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

const humanJobStatus = (status: string): string => ({
  QUEUED: 'В очереди',
  CLAIMED: 'Выполняется',
  RUNNING: 'Выполняется',
  RETRY_WAIT: 'Ожидает повтора',
  PAUSED: 'На паузе',
  COMPLETED: 'Завершено',
  FAILED: 'Ошибка',
  CANCELLED: 'Отменено',
}[status] ?? pushMachineValueLabel(status));

const errorText = (error: unknown): string => pushErrorText(
  error,
  'Не удалось выполнить запрос',
);

type Props = {
  initialRunId?: string;
};

type SelectedRunTab =
  | 'overview'
  | 'score'
  | 'sourceRows'
  | 'comparison';

const SELECTED_RUN_TABS: readonly SelectedRunTab[] = [
  'overview',
  'sourceRows',
  'score',
  'comparison',
];

const runSectionId = (tab: SelectedRunTab): string => (
  `push-quality-section-${tab}`
);

const selectedRunTabFromLocation = (search: string): SelectedRunTab => {
  const hashTab = decodeURIComponent(window.location.hash.replace(/^#/, ''))
    .replace(/^push-quality-section-/, '');
  if (SELECTED_RUN_TABS.includes(hashTab as SelectedRunTab)) {
    return hashTab as SelectedRunTab;
  }
  const view = new URLSearchParams(search).get('view') ?? '';
  return SELECTED_RUN_TABS.includes(view as SelectedRunTab)
    ? view as SelectedRunTab
    : 'overview';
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
  onNavigate: (href: string) => void;
};

const pushRunFilename = (run: PushEvaluationResponse): string => (
  run.sourceFilename ?? `CSV · ${run.sourceSha256.slice(0, 12)}`
);

const PushRunSummaryRail: React.FC<PushRunSummaryRailProps> = ({
  run,
  progress,
  onNavigate,
}) => {
  const [mobileProvenanceOpen, setMobileProvenanceOpen] = useState(false);
  const score = run.totalScore == null
    ? 'Нет данных'
    : run.totalScore.toLocaleString('ru-RU', {
      maximumFractionDigits: 1,
    });
  const verdict = run.verdict
    ? pushMachineValueLabel(run.verdict)
    : 'Решение ещё не принято';
  const filename = pushRunFilename(run);
  const provenanceId = `push-run-provenance-${run.runId}`;
  const pausePending = run.job?.pauseRequestedAt != null
    && run.job.status !== 'PAUSED';
  const paused = run.job?.status === 'PAUSED';
  const statusTone: AppStatusTone = paused || pausePending
    ? 'warning'
    : run.status === 'COMPLETED'
    ? 'success'
    : run.status === 'FAILED' || run.status === 'CANCELLED'
      ? 'danger'
      : 'informative';
  const statusLabel = paused
    ? 'Аудит приостановлен'
    : pausePending
      ? 'Пауза после текущей строки'
      : humanStatus(run.status);
  const verdictTone: AppStatusTone = run.verdict === 'READY' || run.verdict === 'PASS'
    ? 'success'
    : run.verdict === 'REVIEW'
      ? 'warning'
      : run.verdict === 'BLOCK' || run.verdict === 'FAIL'
        ? 'danger'
        : 'neutral';
  const evaluatorPlan = run.evaluatorPlan ?? null;
  const profileHref = evaluatorPlan
    ? `/ai-agent-testing/push-quality/profiles/${evaluatorPlan.profileFamilyId}`
      + `/versions/${evaluatorPlan.profileVersion}?projectId=${encodeURIComponent(run.projectId)}`
    : null;
  const evaluatorHref = (evaluatorCode: string) => (
    '/ai-agent-testing/push-quality/evaluators?'
      + `projectId=${encodeURIComponent(run.projectId)}`
      + `&peek=${encodeURIComponent(evaluatorCode)}`
  );

  return (
    <aside
      className={styles.runSummaryRail}
      aria-labelledby="push-run-summary-title"
    >
      <div className={styles.runSummaryIdentity}>
        <Text size={200} weight="semibold">Текущий файл</Text>
        <Text as="h2" id="push-run-summary-title" title={filename} size={400} weight="semibold">
          {filename}
        </Text>
        <AppStatusBadge tone={statusTone}>
          {statusLabel}
        </AppStatusBadge>
      </div>

      <section
        className={styles.runSummaryScore}
        aria-label="Итог аудита"
      >
        <Text size={200} weight="semibold">Итоговая оценка</Text>
        <div>
          <strong>{score}</strong>
          {run.totalScore != null && <small>из 100</small>}
        </div>
        <AppStatusBadge tone={verdictTone}>
          {verdict}
        </AppStatusBadge>
      </section>

      <Button
        className={styles.runSummaryMobileToggle}
        appearance="subtle"
        aria-controls={provenanceId}
        aria-expanded={mobileProvenanceOpen}
        onClick={() => setMobileProvenanceOpen(open => !open)}
      >
        {mobileProvenanceOpen
          ? 'Скрыть доказательства запуска'
          : 'Показать доказательства запуска'}
      </Button>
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
            <Text as="h3" weight="semibold">Конфигурируемый план</Text>
            <Text size={200}>
              В запуске закреплена схема публикации {evaluatorPlan.publicationVersion};
              текущая библиотека или профиль не могут изменить этот снимок.
            </Text>
            <dl className={styles.runSummaryMetadata}>
              <div>
                <dt>Профиль</dt>
                <dd>
                  <Button
                    appearance="subtle"
                    size="small"
                    onClick={() => profileHref && onNavigate(profileHref)}
                  >
                    Версия {evaluatorPlan.profileVersion}
                  </Button>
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
                  <Button
                    appearance="subtle"
                    size="small"
                    onClick={() => onNavigate(evaluatorHref(binding.evaluatorCode))}
                    title={`${binding.familyCode} · ${binding.taskType}`}
                  >
                    {binding.evaluatorCode} · v{binding.evaluatorVersion}
                  </Button>
                </li>
              ))}
            </ul>
          </section>
        </>
      )}
      <section className={styles.runSummarySection}>
        <Text as="h3" weight="semibold">Сводка</Text>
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
        <Text as="h3" weight="semibold">Информация о запуске</Text>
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
    useState<SelectedRunTab>(initialRunId ? requestedRunTab : 'overview');
  const selectedRunTabRef = useRef(selectedRunTab);
  const pendingRunTabScroll = useRef<SelectedRunTab | null>(null);
  const [metricSnapshotContext, setMetricSnapshotContext] =
    useState<PushMetricSnapshotContext | null>(null);
  const [storedDraft, setDraft] =
    useState<PushEvaluationResponse | null>(null);
  const [mapping, setMapping] = useState<PushColumnMapping>(emptyMapping);
  const [profileId, setProfileId] = useState('');
  const [referenceSnapshotId, setReferenceSnapshotId] = useState('');
  const [campaignType, setCampaignType] =
    useState<StartPushEvaluationRequest['campaignType']>('promo');
  const [locale, setLocale] = useState('ru-RU');
  const [platform, setPlatform] =
    useState<StartPushEvaluationRequest['platform']>('ANDROID');
  const [provider, setProvider] =
    useState<keyof typeof PROVIDERS>('FCM');
  const [campaignContext, setCampaignContext] = useState('');
  const idempotencyKey = useRef(createIdempotencyKey());
  const rescoreIdempotencyKey = useRef(createIdempotencyKey());
  const uploadSequence = useRef(0);
  const fileInput = useRef<HTMLInputElement>(null);
  const setupHeading = useRef<HTMLHeadingElement>(null);
  const previousInitialRunId = useRef(initialRunId);
  const hydratedDraftRunId = useRef<string | null>(null);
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
      hydratedDraftRunId.current = null;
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
    setSelectedRunTab(initialRunId ? requestedRunTab : 'overview');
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
    refetchInterval: (query) => {
      const status = query.state.data?.status;
      return status && TERMINAL_STATUSES.has(status) ? false : 2000;
    },
    ...pushIdentityQuery,
  });

  const queriedRun = statusQuery.data?.runId === activeRunId
    ? statusQuery.data
    : null;
  const run = queriedRun ?? draft;
  const scopedProjectId = run?.projectId ?? projectId;
  const scopedProjectName = projectsQuery.data?.find(
    (project) => project.id === scopedProjectId,
  )?.name ?? (
    scopedProjectId ? `ID ${scopedProjectId.slice(0, 8)}…` : 'не выбран'
  );
  const snapshotGeneratedAt = metricSnapshotContext
    && run
    && metricSnapshotContext.runId === run.runId
    ? metricSnapshotContext.generatedAt
    : null;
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
    }> = [{
      id: 'overview',
      label: run?.evaluationStarted ? 'Итоги' : 'Настройка',
      panelId: runSectionId('overview'),
    }];
    if (
      run?.status === 'COMPLETED'
      || (
        run?.evaluationStarted
        && !TERMINAL_STATUSES.has(run.status)
        && visibleProgress.processedRows > 0
      )
    ) {
      items.push({
        id: 'sourceRows',
        label: 'Строки файла',
        panelId: runSectionId('sourceRows'),
      });
    }
    if (run?.status === 'COMPLETED') {
      if (run.totalScore != null) {
        items.push({
          id: 'score',
          label: 'Расчёт оценки',
          panelId: runSectionId('score'),
        });
      }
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
    run?.totalScore,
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

  useEffect(() => {
    selectedRunTabRef.current = selectedRunTab;
  }, [selectedRunTab]);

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
      const nextTab = selectedRunTabFromLocation(window.location.search);
      selectedRunTabRef.current = nextTab;
      pendingRunTabScroll.current = nextTab;
      setSelectedRunTab(nextTab);
      window.requestAnimationFrame(() => {
        document.getElementById(runSectionId(nextTab))?.scrollIntoView?.({
          behavior: 'smooth',
          block: 'start',
        });
      });
    };
    window.addEventListener('hashchange', syncHashNavigation);
    return () => window.removeEventListener('hashchange', syncHashNavigation);
  }, [initialRunId]);

  useEffect(() => {
    const loaded = statusQuery.data;
    if (!loaded || loaded.runId !== activeRunId) return;
    setDraft(loaded);
    if (loaded.projectId !== projectId) {
      setProjectId(loaded.projectId);
      setStoredProjectId(loaded.projectId);
    } else if (
      !loaded.evaluationStarted
      && hydratedDraftRunId.current !== loaded.runId
    ) {
      setMapping(
        loaded.preflight.proposedColumnMapping ?? emptyMapping,
      );
      hydratedDraftRunId.current = loaded.runId;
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
    if (requestedAllProjects && !initialRunId) {
      if (projectId) {
        activeProjectId.current = '';
        setProjectId('');
        setProfileId('');
        setFile(null);
        setDraft(null);
        setMapping(emptyMapping);
        hydratedDraftRunId.current = null;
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
      setMapping(emptyMapping);
      hydratedDraftRunId.current = null;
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
      setMapping(response.preflight.proposedColumnMapping ?? emptyMapping);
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
        columnMapping: mapping,
        evaluationProfileId: profileId,
        campaignType,
        locale: locale.trim(),
        platform,
        providerProfileId: PROVIDERS[provider],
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

  useEffect(() => {
    if (!draft || draft.evaluationStarted) return;
    setupHeading.current?.focus();
  }, [draft]);

  const headers = draft?.preflight.headers ?? [];
  const previewColumns = useMemo<ColumnDef<PreviewTableRow>[]>(() => (
    headers.map((header, index) => ({
      key: header,
      label: header,
      width: 'minmax(180px, 1fr)',
      sortable: true,
      visible: true,
      order: index,
      render: row => (
        <span className={styles.tableCellLine} title={row[header] ?? ''}>
          {row[header] ?? ''}
        </span>
      ),
    }))
  ), [headers]);
  const previewTableRows = useMemo<PreviewTableRow[]>(() => (
    (
      draft?.status === 'UPLOADED'
      && !draft.evaluationStarted
      && draft.sourceState === 'AVAILABLE'
        ? (
          draft.preflight.previewRows.length > 0
            ? draft.preflight.previewRows
            : draftPreviewQuery.data?.previewRows ?? []
        )
        : []
    ).map((row, index) => ({
      ...row,
      __rowId: `${draft?.runId ?? 'preview'}-${index}`,
    }))
  ), [
    draft?.evaluationStarted,
    draft?.preflight.previewRows,
    draft?.runId,
    draft?.sourceState,
    draft?.status,
    draftPreviewQuery.data?.previewRows,
  ]);
  const mappingComplete = useMemo(() => {
    const values = Object.values(mapping);
    return values.every(Boolean)
      && new Set(values).size === 3
      && values.every((value) => headers.includes(value));
  }, [headers, mapping]);
  const correctedMappingCanStart = Boolean(
    draft?.preflight.status === 'NEEDS_MAPPING'
    && draft.sourceState === 'AVAILABLE',
  );
  const canStart = Boolean(
    draft
    && !draft.evaluationStarted
    && draft.status === 'UPLOADED'
    && (draft.startAllowed || correctedMappingCanStart)
    && mappingComplete
    && profileId
    && locale.trim()
    && !startMutation.isPending,
  );

  const chooseFile = (next: File | null): number => {
    const nextSequence = uploadSequence.current + 1;
    uploadSequence.current = nextSequence;
    setFile(next);
    setDraft(null);
    setMapping(emptyMapping);
    uploadMutation.reset();
    startMutation.reset();
    cancelMutation.reset();
    pauseMutation.reset();
    resumeMutation.reset();
    retryMutation.reset();
    rescoreMutation.reset();
    return nextSequence;
  };

  const chooseAndUploadFile = (next: File | null) => {
    const sequence = chooseFile(next);
    if (
      next
      && projectId
      && next.name.toLowerCase().endsWith('.csv')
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

  const updateMapping = (
    field: keyof PushColumnMapping,
    value: string,
  ) => setMapping((current) => ({ ...current, [field]: value }));

  const reset = () => {
    chooseFile(null);
    idempotencyKey.current = createIdempotencyKey();
    if (fileInput.current) fileInput.current.value = '';
    if (initialRunId) navigate('/ai-agent-testing/push-quality/audits');
  };

  const selectRunTab = useCallback((nextTab: SelectedRunTab) => {
    selectedRunTabRef.current = nextTab;
    pendingRunTabScroll.current = nextTab;
    setSelectedRunTab(nextTab);
    if (!initialRunId) return;

    const parameters = new URLSearchParams(window.location.search);
    parameters.delete('view');
    const query = parameters.toString();
    navigate(`/ai-agent-testing/push-quality/${encodeURIComponent(
      initialRunId,
    )}${query ? `?${query}` : ''}#${runSectionId(nextTab)}`);
    window.requestAnimationFrame(() => {
      document.getElementById(runSectionId(nextTab))?.scrollIntoView?.({
        behavior: 'smooth',
        block: 'start',
      });
    });
  }, [initialRunId, navigate]);

  useEffect(() => {
    if (!initialRunId || !run?.runId || !window.location.hash) return;
    const targetTab = selectedRunTabFromLocation(window.location.search);
    const target = document.getElementById(runSectionId(targetTab));
    if (!target) return;
    selectedRunTabRef.current = targetTab;
    pendingRunTabScroll.current = targetTab;
    setSelectedRunTab(targetTab);
    const frame = window.requestAnimationFrame(() => {
      target.scrollIntoView?.({ behavior: 'smooth', block: 'start' });
    });
    return () => window.cancelAnimationFrame(frame);
  }, [initialRunId, run?.runId]);

  useEffect(() => {
    if (!initialRunId || !run?.runId) return undefined;

    const sections = selectedRunTabs.flatMap((item) => {
      const element = document.getElementById(item.panelId);
      return element ? [{ element, tab: item.id }] : [];
    });
    if (sections.length === 0) return undefined;

    let scrollRoot: HTMLElement | null = sections[0].element.parentElement;
    while (scrollRoot) {
      const overflowY = window.getComputedStyle(scrollRoot).overflowY;
      if (/(auto|scroll|overlay)/.test(overflowY)) break;
      scrollRoot = scrollRoot.parentElement;
    }

    const updateActiveSection = () => {
      const renderedSections = sections.map(({ element, tab }) => ({
        rect: element.getBoundingClientRect(),
        tab,
      }));
      if (!renderedSections.some(({ rect }) => rect.height > 0)) return;

      const scrollingElement = document.scrollingElement;
      const scrollTop = scrollRoot?.scrollTop ?? scrollingElement?.scrollTop ?? 0;
      const scrollHeight = scrollRoot?.scrollHeight
        ?? scrollingElement?.scrollHeight
        ?? 0;
      const clientHeight = scrollRoot?.clientHeight
        ?? scrollingElement?.clientHeight
        ?? window.innerHeight;
      const atScrollEnd = scrollHeight > clientHeight
        && scrollTop >= scrollHeight - clientHeight - 2;
      const activationLine = (scrollRoot?.getBoundingClientRect().top ?? 0) + 48;
      let nextTab = renderedSections[0].tab;

      if (atScrollEnd) {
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

    const scrollTarget: HTMLElement | Window = scrollRoot ?? window;
    scrollTarget.addEventListener('scroll', scheduleUpdate, { passive: true });
    window.addEventListener('resize', scheduleUpdate);
    scheduleUpdate();
    return () => {
      scrollTarget.removeEventListener('scroll', scheduleUpdate);
      window.removeEventListener('resize', scheduleUpdate);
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
  const startFullAuditAgain = async () => {
    if (!run || !rescoreAvailable) return;
    if (await confirmAction({
      title: 'Повторить весь аудит?',
      message: 'Будет создан новый неизменяемый запуск для повторной проверки всего CSV '
        + 'со снимком конфигурации исходного аудита. Исходный запуск и его диагностика '
        + 'не изменятся. Чтобы применить текущий конфигурируемый план, загрузите CSV как новый аудит.',
      confirmLabel: 'Повторить аудит',
      tone: 'warning',
    })) {
      rescoreMutation.mutate({
        runId: run.runId,
        idempotencyKey: rescoreIdempotencyKey.current,
      });
    }
  };

  const cancelCurrentRun = async () => {
    if (!run) return;
    if (await confirmAction({
      title: 'Отменить аудит?',
      message: 'Уже сохранённые диагностические данные останутся доступны.',
      confirmLabel: 'Отменить аудит',
      tone: 'warning',
    })) {
      cancelMutation.mutate(run.runId);
    }
  };

  const hasRunNavigationActions = Boolean(run && (
    run.allowedActions.includes('PAUSE')
    || run.allowedActions.includes('RESUME')
    || run.allowedActions.includes('CANCEL')
  ));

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
          {initialRunId && (
            <Button
              appearance="secondary"
              onClick={() => navigate(
                `/ai-agent-testing/push-quality/${encodeURIComponent(initialRunId)}`
                + `/v2${projectId
                  ? `?projectId=${encodeURIComponent(projectId)}`
                  : ''}${window.location.hash || '#push-quality-section-overview'}`,
              )}
            >
              Версия 2
            </Button>
          )}
          {rescoreAvailable ? (
            <Button
              appearance="secondary"
              aria-label="Повторить весь аудит"
              icon={rescoreMutation.isPending
                ? <Spinner size="tiny" />
                : <ArrowClockwise20Regular />}
              disabled={rescoreMutation.isPending
                || retryMutation.isPending
                || cancelMutation.isPending
                || pauseMutation.isPending
                || resumeMutation.isPending}
              onClick={() => { void startFullAuditAgain(); }}
            >
              Повторить аудит
            </Button>
          ) : !run && !initialRunId ? (
            <div
              className={styles.uploadAction}
              aria-labelledby="upload-title"
              aria-busy={uploadMutation.isPending}
            >
              <h2 id="upload-title" className={styles.visuallyHidden}>
                Загрузите CSV с push-сообщениями
              </h2>
              <input
                ref={fileInput}
                type="file"
                aria-label="CSV-файл с push-сообщениями"
                accept=".csv,text/csv"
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
                icon={<Upload size={16} />}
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
                Загрузить файлы
              </ThemeButton>
              <span
                className={styles.visuallyHidden}
                role="status"
                aria-live="polite"
              >
                {uploadMutation.isPending
                  ? 'Загружаем и проверяем CSV-файл'
                  : ''}
              </span>
            </div>
          ) : null}
          {run?.allowedActions.includes('PAUSE') && (
            <Button
              appearance="secondary"
              icon={pauseMutation.isPending
                ? <Spinner size="tiny" />
                : <Pause20Regular />}
              disabled={pauseMutation.isPending
                || resumeMutation.isPending
                || cancelMutation.isPending
                || retryMutation.isPending
                || rescoreMutation.isPending}
              onClick={() => pauseMutation.mutate(run.runId)}
            >
              Поставить на паузу
            </Button>
          )}
          {run?.allowedActions.includes('RESUME') && (
            <Button
              appearance="secondary"
              icon={resumeMutation.isPending
                ? <Spinner size="tiny" />
                : <Play20Regular />}
              disabled={resumeMutation.isPending
                || pauseMutation.isPending
                || cancelMutation.isPending
                || retryMutation.isPending
                || rescoreMutation.isPending}
              onClick={() => resumeMutation.mutate(run.runId)}
            >
              Возобновить аудит
            </Button>
          )}
          {run?.allowedActions.includes('CANCEL') && (
            <Button
              appearance="secondary"
              disabled={cancelMutation.isPending
                || retryMutation.isPending
                || rescoreMutation.isPending
                || pauseMutation.isPending
                || resumeMutation.isPending}
              onClick={() => { void cancelCurrentRun(); }}
            >
              Отменить аудит
            </Button>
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
        <Button
          appearance="primary"
          icon={startMutation.isPending
            ? <Spinner size="tiny" />
            : <Play20Regular />}
          disabled={!canStart}
          onClick={() => startMutation.mutate()}
        >
          Запустить аудит
        </Button>
      ) : !initialRunId ? (
        <div className={styles.inlineActions}>
          {agentOpsUrl && (
            <Button
              as="a"
              appearance="secondary"
              href={agentOpsUrl}
              aria-label="Открыть карточку показателей в AgentOps"
              title="Открыть карточку показателей в AgentOps"
            >
              AgentOps
            </Button>
          )}
          {run && (
            <Button
              appearance="secondary"
              icon={<ArrowClockwise20Regular />}
              onClick={reset}
            >
              Новый файл
            </Button>
          )}
        </div>
      ) : undefined}
    >
      <div
        className={styles.page}
        data-push-quality-page
        data-history-view={!run && !initialRunId ? 'true' : undefined}
      >
        <div className={styles.content}>
        <div
          id={initialRunId ? 'push-quality-run-panel' : undefined}
          className={styles.body}
          data-run-detail={initialRunId ? 'true' : undefined}
          data-run-tab={initialRunId ? selectedRunTab : undefined}
          data-run-summary={showRunSummaryRail ? 'true' : undefined}
          data-history-view={!run && !initialRunId ? 'true' : undefined}
          role="region"
          aria-label={initialRunId
            ? 'Единый отчёт по выбранному файлу'
            : 'Рабочая область аудита push-контента'}
        >
          <div className={styles.runReportContent}>
          {initialRunId && statusQuery.isLoading && (
            <section
              id={runSectionId('overview')}
              className={styles.card}
              aria-live="polite"
            >
              <Spinner label="Загружаем запуск проверки…" />
            </section>
          )}
          {initialRunId && statusQuery.isError && (
            <MessageBar intent="error">
              <MessageBarBody>
                Не удалось открыть запуск проверки:{' '}
                {errorText(statusQuery.error)}
              </MessageBarBody>
            </MessageBar>
          )}
          {!run && !initialRunId && (
            (
              file && !file.name.toLowerCase().endsWith('.csv')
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
              {file && !file.name.toLowerCase().endsWith('.csv') && (
                <MessageBar intent="error">
                  <MessageBarBody>Нужен файл с расширением .csv.</MessageBarBody>
                </MessageBar>
              )}
              {file && file.size > 10 * 1024 * 1024 && (
                <MessageBar intent="error">
                  <MessageBarBody>Файл превышает лимит 10 МиБ.</MessageBarBody>
                </MessageBar>
              )}
              {projectsQuery.isError && (
                <MessageBar intent="error">
                  <MessageBarBody>Не удалось загрузить доступные проекты.</MessageBarBody>
                </MessageBar>
              )}
              {uploadMutation.isError && (
                <MessageBar intent="error">
                  <MessageBarBody>
                    {errorText(uploadMutation.error)}
                  </MessageBarBody>
                </MessageBar>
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
            <>
              <MessageBar
                id={initialRunId ? runSectionId('overview') : undefined}
                intent="info"
              >
                <MessageBarBody>
                  <strong>Файл загружен — оценка ещё не запущена.</strong>
                  {' '}Проверьте предварительные результаты и нажмите
                  «Запустить аудит».
                </MessageBarBody>
              </MessageBar>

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

              {draft.preflightErrors.length > 0 && (
                <MessageBar intent="error">
                  <MessageBarBody>
                    {draft.preflightErrors.map((error) => (
                      pushPreflightErrorLabel(
                        error.code,
                        error.field,
                        error.message,
                      )
                    )).join(' · ')}
                  </MessageBarBody>
                </MessageBar>
              )}

              <section className={styles.card} aria-labelledby="preview-title">
                <div className={styles.sectionHeading}>
                  <div>
                    <h2 id="preview-title">Предпросмотр первых строк</h2>
                  </div>
                  <CheckmarkCircle20Regular />
                </div>
                <PushDataTable<PreviewTableRow>
                  tableId="push-quality-upload-preview"
                  ariaLabel="Предпросмотр первых строк загруженного файла"
                  data={previewTableRows}
                  defaultColumns={previewColumns}
                  getItemId={row => row.__rowId}
                  pagination={false}
                  emptyMessage={draftPreviewQuery.isFetching
                    ? 'Восстанавливаем предпросмотр файла…'
                    : draftPreviewQuery.isError
                      ? 'Не удалось восстановить предпросмотр файла'
                      : 'В файле нет строк для предпросмотра'}
                />
              </section>

              <section className={styles.card} aria-labelledby="setup-title">
                <div className={styles.sectionHeading}>
                  <div>
                    <h2
                      ref={setupHeading}
                      id="setup-title"
                      tabIndex={-1}
                    >
                      Настройте аудит
                    </h2>
                    <p>Изменения формы сами по себе не запускают оценку.</p>
                  </div>
                </div>

                <div className={styles.formGrid}>
                  {([
                    ['userId', 'Идентификатор получателя'],
                    ['title', 'Заголовок'],
                    ['description', 'Описание'],
                  ] as const).map(([field, label]) => (
                    <label className={styles.field} key={field}>
                      <span>{label}</span>
                      <select
                        value={mapping[field]}
                        onChange={(event) => updateMapping(
                          field,
                          event.target.value,
                        )}
                      >
                        <option value="">Выберите колонку</option>
                        {headers.map((header) => (
                          <option key={header} value={header}>{header}</option>
                        ))}
                      </select>
                    </label>
                  ))}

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
                    <span>Тип кампании</span>
                    <select
                      value={campaignType}
                      onChange={(event) => setCampaignType(
                        event.target.value as typeof campaignType,
                      )}
                    >
                      <option value="promo">Промо</option>
                      <option value="reactivation">Реактивация</option>
                      <option value="service">Сервисная</option>
                    </select>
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

                  <label className={styles.field}>
                    <span>Локаль</span>
                    <input
                      value={locale}
                      onChange={(event) => setLocale(event.target.value)}
                      placeholder="ru-RU"
                    />
                  </label>

                  <label className={styles.field}>
                    <span>Платформа</span>
                    <select
                      value={platform}
                      onChange={(event) => setPlatform(
                        event.target.value as typeof platform,
                      )}
                    >
                      <option value="ANDROID">Android</option>
                      <option value="IOS">iOS</option>
                    </select>
                  </label>

                  <label className={styles.field}>
                    <span>Провайдер</span>
                    <select
                      value={provider}
                      onChange={(event) => setProvider(
                        event.target.value as keyof typeof PROVIDERS,
                      )}
                    >
                      <option value="FCM">FCM</option>
                      <option value="APNS">APNS</option>
                      <option value="CUSTOM">Пользовательский</option>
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
                  <MessageBar intent="warning">
                    <MessageBarBody>
                      Для проекта нет опубликованного профиля оценки.
                    </MessageBarBody>
                  </MessageBar>
                )}
                {profilesQuery.isError && (
                  <MessageBar intent="error">
                    <MessageBarBody>
                      Не удалось загрузить профили оценки.
                    </MessageBarBody>
                  </MessageBar>
                )}
                {!mappingComplete && (
                  <p className={styles.validationHint}>
                    Сопоставьте три разные колонки CSV.
                  </p>
                )}
                {startMutation.isError && (
                  <MessageBar intent="error">
                    <MessageBarBody>
                      {errorText(startMutation.error)}
                    </MessageBarBody>
                  </MessageBar>
                )}

                {!initialRunId && <div className={styles.startBar}>
                  <div>
                    <strong>Готовы начать?</strong>
                    <span>
                      Только эта кнопка создаёт фоновое задание оценки.
                    </span>
                  </div>
                  <Button
                    appearance="primary"
                    size="large"
                    icon={startMutation.isPending
                      ? <Spinner size="tiny" />
                      : <Play20Regular />}
                    disabled={!canStart}
                    onClick={() => startMutation.mutate()}
                  >
                    Запустить аудит
                  </Button>
                </div>}
              </section>
            </>
          )}

          {run?.evaluationStarted && (
            <section
              id={initialRunId ? runSectionId('overview') : undefined}
              className={`${styles.card} ${styles.runStatusCard}`}
              data-status={run.status}
              aria-live="polite"
              aria-busy={statusQuery.isFetching}
            >
              <div className={styles.runStatusHeader}>
                <div className={styles.runStatusIdentity}>
                  <span
                    className={styles.runStatusIcon}
                    aria-hidden="true"
                  >
                    {run.status === 'COMPLETED'
                      ? <CheckmarkCircle20Regular />
                      : <span />}
                  </span>
                  <div>
                    <div className={styles.runStatusTitleRow}>
                      <h2>{humanStatus(run.status)}</h2>
                      {run.status === 'COMPLETED' && (
                        <span
                          className={styles.runStatusVerdict}
                          data-verdict={run.verdict}
                        >
                          {pushMachineValueLabel(run.verdict)}
                        </span>
                      )}
                    </div>
                    <p className={styles.runStatusScope}>
                      <span
                        className={styles.runStatusFilename}
                        title={pushRunFilename(run)}
                      >
                        {pushRunFilename(run)}
                      </span>
                      <span aria-hidden="true">·</span>
                      <span className={styles.runStatusProject}>
                        Проект:{' '}
                        <strong title={scopedProjectId}>{scopedProjectName}</strong>
                      </span>
                    </p>
                    <p className={styles.runStatusSnapshot}>
                      {run.status === 'COMPLETED' && (
                        <>
                          <span>Снимок метрик:</span>
                          {snapshotGeneratedAt ? (
                            <time dateTime={snapshotGeneratedAt}>
                              {formatPushDateTime(snapshotGeneratedAt)}
                            </time>
                          ) : (
                            <span>загружается…</span>
                          )}
                          <span aria-hidden="true">·</span>
                        </>
                      )}
                      <span>Запуск:</span>
                      <code title={run.runId}>{run.runId}</code>
                    </p>
                  </div>
                </div>
                <span
                  className={styles.visuallyHidden}
                  role="status"
                  aria-live="polite"
                >
                  {statusQuery.isFetching ? 'Обновляем прогресс в фоне' : ''}
                </span>
              </div>
              <div className={styles.progressMeta}>
                <strong>{Math.round(visibleProgress.progress * 100)}%</strong>
                <ProgressBar
                  aria-label="Прогресс аудита"
                  value={Math.max(0, Math.min(1, visibleProgress.progress))}
                />
                <span>
                  {visibleProgress.processedRows.toLocaleString('ru-RU')} из{' '}
                  {run.totalRows.toLocaleString('ru-RU')} строк
                </span>
              </div>
              <div className={styles.runStatusDetails}>
              {run.parentRunId && (
                <details className={styles.runTechnical}>
                  <summary>Связи повторного запуска</summary>
                  <div
                    className={styles.diagnosticGrid}
                    aria-label="Связи повторного запуска"
                  >
                    <div className={styles.diagnosticItem}>
                      <span>Тип запуска</span>
                      <strong>{pushMachineValueLabel(run.runType)}</strong>
                    </div>
                    <div className={styles.diagnosticItem}>
                      <span>Родительский запуск</span>
                      <code>{run.parentRunId}</code>
                    </div>
                    <div className={styles.diagnosticItem}>
                      <span>Корневой запуск</span>
                      <code>{run.rootRunId ?? run.parentRunId}</code>
                    </div>
                  </div>
                </details>
              )}
              {run.failureCode && (
                <MessageBar intent="error">
                  <MessageBarBody>
                    {pushReasonLabel(run.failureCode)}{' '}
                    <code>{run.failureCode}</code>
                  </MessageBarBody>
                </MessageBar>
              )}
              {run.partialFailure && (
                <MessageBar intent="warning">
                  <MessageBarBody>
                    Часть проверок не завершена: {run.partialFailureCount}.
                    Сохранённые результаты доступны, а повтор запускается
                    только для этапа, который можно повторить.
                  </MessageBarBody>
                </MessageBar>
              )}
              {run.job && (
                <details
                  className={styles.runTechnical}
                  open={LIVE_CHECKPOINT_STATUSES.has(run.status)}
                >
                  <summary>Диагностика задания</summary>
                  <div
                    className={styles.diagnosticGrid}
                    aria-label="Диагностика задания"
                  >
                    <div className={styles.diagnosticItem}>
                      <span>Состояние задания</span>
                      <strong>
                        {run.job.pauseRequestedAt
                          && run.job.status !== 'PAUSED'
                          ? 'Пауза после текущей строки'
                          : humanJobStatus(run.job.status)}
                      </strong>
                    </div>
                    <div className={styles.diagnosticItem}>
                      <span>Контрольная точка</span>
                      <strong>{run.job.checkpointRowNumber}</strong>
                    </div>
                    <div className={styles.diagnosticItem}>
                      <span>Попыток</span>
                      <strong>{run.job.attemptCount}</strong>
                    </div>
                    <div className={styles.diagnosticItem}>
                      <span>Следующая попытка</span>
                      <strong>{formatPushDateTime(run.job.nextAttemptAt)}</strong>
                    </div>
                    {run.job.failureCode && (
                      <div className={styles.diagnosticItem}>
                        <span>Код диагностики</span>
                        <code>{run.job.failureCode}</code>
                      </div>
                    )}
                  </div>
                </details>
              )}
              {run.allowedActions.includes('RETRY') && (
                <div className={styles.runActions}>
                  <Button
                    appearance="secondary"
                    icon={retryMutation.isPending
                      ? <Spinner size="tiny" />
                      : <ArrowClockwise20Regular />}
                    disabled={retryMutation.isPending
                      || cancelMutation.isPending
                      || rescoreMutation.isPending
                      || pauseMutation.isPending
                      || resumeMutation.isPending}
                    onClick={() => retryMutation.mutate(run)}
                  >
                    Повторить этап
                  </Button>
                </div>
              )}
              {(cancelMutation.isError
                || pauseMutation.isError
                || resumeMutation.isError
                || retryMutation.isError
                || rescoreMutation.isError) && (
                <MessageBar intent="error">
                  <MessageBarBody>
                    {errorText(
                      cancelMutation.error
                        ?? pauseMutation.error
                        ?? resumeMutation.error
                        ?? retryMutation.error
                        ?? rescoreMutation.error,
                    )}
                  </MessageBarBody>
                </MessageBar>
              )}
              {run.timeline.length > 0 && (
                <details className={styles.runTechnical}>
                  <summary>
                    История состояний · {run.timeline.length}
                  </summary>
                  <div className={styles.timeline}>
                    <ol>
                      {run.timeline.map((transition) => (
                        <li key={transition.sequenceNumber}>
                          <div>
                            <strong>
                              {humanStatus(transition.newStatus)}
                            </strong>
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
              </div>
            </section>
          )}
          {run?.evaluationStarted
            && !TERMINAL_STATUSES.has(run.status)
            && visibleProgress.processedRows > 0
            && initialRunId && (
              <section
                id={runSectionId('sourceRows')}
                className={styles.runReportPanel}
                aria-label="Строки файла"
              >
                <PushSourceRowsTable
                  runId={run.runId}
                  live
                  sourceState={run.sourceState}
                  expectedTotalChecks={run.evaluatorPlan?.bindings.length}
                />
              </section>
          )}
          {run?.evaluationStarted
            && !TERMINAL_STATUSES.has(run.status)
            && visibleProgress.processedRows > 0
            && !initialRunId && (
              <PushSourceRowsTable
                runId={run.runId}
                live
                sourceState={run.sourceState}
                expectedTotalChecks={run.evaluatorPlan?.bindings.length}
              />
          )}
          {run?.status === 'COMPLETED' && !initialRunId && (
            <>
              <PushMetricDashboard
                projectId={projectId}
                runId={run.runId}
                sourceState={run.sourceState}
                expectedTotalChecks={run.evaluatorPlan?.bindings.length}
                onSnapshotContextChange={setMetricSnapshotContext}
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
                onOpenFindings={() => selectRunTab('sourceRows')}
                onSnapshotContextChange={setMetricSnapshotContext}
                sourceRowsSectionId={runSectionId('sourceRows')}
              />
          )}
          {run?.status === 'COMPLETED'
            && initialRunId
            && run.totalScore != null && (
              <section
                id={runSectionId('score')}
                className={styles.runReportPanel}
                aria-label="Расчёт оценки"
              >
                <PushScoreExplanation
                  runId={run.runId}
                />
              </section>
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
            <PushRunSummaryRail
              run={run}
              progress={visibleProgress}
              onNavigate={navigate}
            />
          )}
        </div>
      </div>
      </div>
    </PushQualitySectionShell>
  );
};
