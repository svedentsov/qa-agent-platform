import {
  Button,
  MessageBar,
  MessageBarBody,
  ProgressBar,
  Spinner,
} from '@fluentui/react-components';
import {
  ArrowClockwise20Regular,
  ArrowUpload20Regular,
  CheckmarkCircle20Regular,
  Play20Regular,
} from '@fluentui/react-icons';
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
import type { ColumnDef } from '../../components/table';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  cancelPushEvaluation,
  getPushEvaluationStatus,
  listPushEvaluationProjects,
  listPushEvaluationProfiles,
  listPushReferenceSnapshots,
  rescorePushEvaluation,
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
import { PushDevicePreview } from './PushDevicePreview';
import { PushFindingsTable } from './PushFindingsTable';
import { PushEvaluationHistory } from './PushEvaluationHistory';
import { PushMetricDashboard } from './PushMetricDashboard';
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
  | 'findings'
  | 'comparison';

const SELECTED_RUN_TABS: readonly SelectedRunTab[] = [
  'overview',
  'sourceRows',
  'findings',
  'score',
  'comparison',
];

const selectedRunTabFromView = (view: string): SelectedRunTab => (
  SELECTED_RUN_TABS.includes(view as SelectedRunTab)
    ? view as SelectedRunTab
    : 'overview'
);

type UploadRequest = {
  file: File;
  projectId: string;
  sequence: number;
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
  const requestedRunTab = useMemo(
    () => selectedRunTabFromView(
      new URLSearchParams(search).get('view') ?? '',
    ),
    [search],
  );
  const [projectId, setProjectId] = useState(
    requestedProjectId || storedProjectId || '',
  );
  const activeProjectId = useRef(projectId);
  activeProjectId.current = projectId;
  const [file, setFile] = useState<File | null>(null);
  const [selectedRunTab, setSelectedRunTab] =
    useState<SelectedRunTab>(initialRunId ? requestedRunTab : 'overview');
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
      panelId: 'push-quality-run-panel',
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
        panelId: 'push-quality-run-panel',
      });
      items.push({
        id: 'findings',
        label: 'Замечания',
        panelId: 'push-quality-run-panel',
      });
    }
    if (run?.status === 'COMPLETED') {
      if (run.totalScore != null) {
        items.push({
          id: 'score',
          label: 'Расчёт оценки',
          panelId: 'push-quality-run-panel',
        });
      }
      items.push({
        id: 'comparison',
        label: 'Сравнение',
        panelId: 'push-quality-run-panel',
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

  useEffect(() => {
    if (initialRunId && requestedRunTab !== 'overview' && !run) return;
    if (!selectedRunTabs.some((item) => item.id === selectedRunTab)) {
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
    }
    if (next !== storedProjectId) setStoredProjectId(next);
  }, [
    projectId,
    projectsQuery.data,
    requestedProjectId,
    setStoredProjectId,
    storedProjectId,
  ]);

  useEffect(() => {
    if (!profileId && profiles.length) setProfileId(profiles[0].id);
    if (profileId && profiles.length
      && !profiles.some((profile) => profile.id === profileId)) {
      setProfileId(profiles[0].id);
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
      uploadPushEvaluationCsv(request.projectId, request.file)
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
      setDraft(response);
      setMapping(response.preflight.proposedColumnMapping ?? emptyMapping);
      idempotencyKey.current = createIdempotencyKey();
    },
  });

  const startMutation = useMutation({
    mutationFn: () => startPushEvaluation(
      draft!,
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
    (draft?.preflight.previewRows ?? []).map((row, index) => ({
      ...row,
      __rowId: `${draft?.runId ?? 'preview'}-${index}`,
    }))
  ), [draft?.preflight.previewRows, draft?.runId]);
  const previewRow = draft?.preflight.previewRows[0];
  const previewTitle = previewRow?.[mapping.title] ?? '';
  const previewDescription = previewRow?.[mapping.description] ?? '';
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
      });
    }
  };

  const changeProject = (nextProjectId: string) => {
    activeProjectId.current = nextProjectId;
    setProjectId(nextProjectId);
    setStoredProjectId(nextProjectId || null);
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
    if (initialRunId) navigate('/ai-agent-testing/push-quality');
  };

  const selectRunTab = useCallback((nextTab: SelectedRunTab) => {
    setSelectedRunTab(nextTab);
    if (!initialRunId) return;

    // Another control (for example a dashboard drilldown) may have updated
    // the query string in the same event before opening this tab. Read the
    // browser URL so that the tab update does not discard those filters.
    const parameters = new URLSearchParams(window.location.search);
    parameters.set('view', nextTab);
    navigate(`/ai-agent-testing/push-quality/${
      encodeURIComponent(initialRunId)
    }?${parameters.toString()}`);
  }, [initialRunId, navigate]);

  const agentOpsUrl = run?.evaluationStarted
    ? `/agentops/metrics-hub?source=push-quality&projectId=${
      encodeURIComponent(run.projectId)
    }&pushRunId=${encodeURIComponent(run.runId)}`
    : null;

  return (
    <PushQualitySectionShell
      activeSection="audits"
      title="Аудит push-контента"
      projectId={projectId}
      onProjectChange={(nextProjectId) => {
        changeProject(nextProjectId);
        navigate(`/ai-agent-testing/push-quality${
          nextProjectId
            ? `?projectId=${encodeURIComponent(nextProjectId)}`
            : ''
          }`);
      }}
      navigationActions={!run && !initialRunId ? (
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
          <Button
            appearance="primary"
            icon={uploadMutation.isPending
              ? <Spinner size="tiny" />
              : <ArrowUpload20Regular />}
            disabled={
              !projectId
              || projectsQuery.isLoading
              || uploadMutation.isPending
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
          </Button>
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
      ) : undefined}
      contextNavigation={initialRunId ? {
        ariaLabel: 'Разделы выбранного файла',
        selectedValue: selectedRunTab,
        items: selectedRunTabs,
        onSelect: (id) => {
          selectRunTab(id as SelectedRunTab);
        },
      } : undefined}
      actions={(
        <div className={styles.inlineActions}>
          {agentOpsUrl && (
            <Button as="a" appearance="secondary" href={agentOpsUrl}>
              Открыть карточку показателей в AgentOps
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
      )}
    >
      <div
        className={styles.page}
        data-push-quality-page
        data-history-view={!run && !initialRunId ? 'true' : undefined}
        data-source-rows-view={initialRunId && selectedRunTab === 'sourceRows'
          ? 'true'
          : undefined}
      >
        <div className={styles.content}>
        <div
          id={initialRunId ? 'push-quality-run-panel' : undefined}
          className={styles.body}
          data-run-detail={initialRunId ? 'true' : undefined}
          data-run-tab={initialRunId ? selectedRunTab : undefined}
          data-history-view={!run && !initialRunId ? 'true' : undefined}
          data-source-rows-view={initialRunId && selectedRunTab === 'sourceRows'
            ? 'true'
            : undefined}
          role={initialRunId ? 'tabpanel' : 'region'}
          aria-label={initialRunId
            ? undefined
            : 'Рабочая область аудита push-контента'}
          aria-labelledby={initialRunId
            ? `push-quality-context-tab-${selectedRunTab}`
            : undefined}
        >
          {initialRunId
            && selectedRunTab === 'overview'
            && statusQuery.isLoading && (
            <section className={styles.card} aria-live="polite">
              <Spinner label="Загружаем запуск проверки…" />
            </section>
          )}
          {initialRunId
            && selectedRunTab === 'overview'
            && statusQuery.isError && (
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
              onOpen={(runId) => navigate(
                `/ai-agent-testing/push-quality/${encodeURIComponent(runId)}`,
              )}
              onOpenScore={(runId) => {
                const parameters = new URLSearchParams();
                if (projectId) parameters.set('projectId', projectId);
                parameters.set('view', 'score');
                navigate(`/ai-agent-testing/push-quality/${
                  encodeURIComponent(runId)
                }?${parameters.toString()}`);
              }}
            />
          )}

          {draft
            && !draft.evaluationStarted
            && (!initialRunId || selectedRunTab === 'overview') && (
            <>
              <MessageBar intent="info">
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
                  emptyMessage="В файле нет строк для предпросмотра"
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
                      onChange={(event) => setProfileId(event.target.value)}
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
                          && selectedProfile.calibrationState
                            === 'CALIBRATED_AT_PUBLICATION'
                          ? 'AI-проверки этой версии могут влиять на итог; при запуске сервер ещё раз проверит точную калибровку.'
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

                {(previewTitle || previewDescription) && (
                  <PushDevicePreview
                    title={previewTitle}
                    description={previewDescription}
                    initialPlatform={platform}
                  />
                )}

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

                <div className={styles.startBar}>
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
                </div>
              </section>
            </>
          )}

          {run?.evaluationStarted
            && (!initialRunId || selectedRunTab === 'overview') && (
            <section className={styles.card} aria-live="polite">
              <div className={styles.sectionHeading}>
                <div>
                  <h2>{humanStatus(run.status)}</h2>
                  <p>Идентификатор запуска: <code>{run.runId}</code></p>
                </div>
                {statusQuery.isFetching && <Spinner size="small" />}
              </div>
              <ProgressBar
                aria-label="Прогресс аудита"
                value={Math.max(0, Math.min(1, visibleProgress.progress))}
              />
              <div className={styles.progressMeta}>
                <span>{Math.round(visibleProgress.progress * 100)}%</span>
                <span>
                  {visibleProgress.processedRows.toLocaleString('ru-RU')} из{' '}
                  {run.totalRows.toLocaleString('ru-RU')} строк
                </span>
              </div>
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
                      <strong>{humanJobStatus(run.job.status)}</strong>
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
              {(run.allowedActions.includes('CANCEL')
                || run.allowedActions.includes('RETRY')
                || run.allowedActions.includes('RESCORE')) && (
                <div className={styles.runActions}>
                  {run.allowedActions.includes('RESCORE') && (
                    <Button
                      appearance="primary"
                      icon={rescoreMutation.isPending
                        ? <Spinner size="tiny" />
                        : <ArrowClockwise20Regular />}
                      disabled={rescoreMutation.isPending
                        || retryMutation.isPending
                        || cancelMutation.isPending}
                      onClick={async () => {
                        if (await confirmAction({
                          title: 'Повторить весь аудит?',
                          message: 'Будет создан новый неизменяемый запуск '
                            + 'для повторной проверки всего CSV. Исходный '
                            + 'запуск '
                            + 'и его диагностика не изменятся.',
                          confirmLabel: 'Повторить аудит',
                          tone: 'warning',
                        })) {
                          rescoreMutation.mutate({
                            runId: run.runId,
                            idempotencyKey:
                              rescoreIdempotencyKey.current,
                          });
                        }
                      }}
                    >
                      Повторить весь аудит
                    </Button>
                  )}
                  {run.allowedActions.includes('RETRY') && (
                    <Button
                      appearance="secondary"
                      icon={retryMutation.isPending
                        ? <Spinner size="tiny" />
                        : <ArrowClockwise20Regular />}
                      disabled={retryMutation.isPending
                        || cancelMutation.isPending
                        || rescoreMutation.isPending}
                      onClick={() => retryMutation.mutate(run)}
                    >
                      Повторить этап
                    </Button>
                  )}
                  {run.allowedActions.includes('CANCEL') && (
                    <Button
                      appearance="secondary"
                      disabled={cancelMutation.isPending
                        || retryMutation.isPending
                        || rescoreMutation.isPending}
                      onClick={async () => {
                        if (await confirmAction({
                          title: 'Отменить аудит?',
                          message: 'Уже сохранённые диагностические данные '
                            + 'останутся доступны.',
                          confirmLabel: 'Отменить аудит',
                          tone: 'warning',
                        })) {
                          cancelMutation.mutate(run.runId);
                        }
                      }}
                    >
                      Отменить аудит
                    </Button>
                  )}
                </div>
              )}
              {(cancelMutation.isError
                || retryMutation.isError
                || rescoreMutation.isError) && (
                <MessageBar intent="error">
                  <MessageBarBody>
                    {errorText(
                      cancelMutation.error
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
              {run.status === 'COMPLETED' && (
                <MessageBar intent="success">
                  <MessageBarBody>
                    Аудит завершён. Итоговый вердикт:{' '}
                    {pushMachineValueLabel(run.verdict)}.
                  </MessageBarBody>
                </MessageBar>
              )}
            </section>
          )}
          {run?.evaluationStarted
            && !TERMINAL_STATUSES.has(run.status)
            && visibleProgress.processedRows > 0
            && initialRunId
            && selectedRunTab === 'sourceRows' && (
              <PushSourceRowsTable
                runId={run.runId}
                live
                sourceState={run.sourceState}
              />
          )}
          {run?.evaluationStarted
            && !TERMINAL_STATUSES.has(run.status)
            && visibleProgress.processedRows > 0
            && (!initialRunId || selectedRunTab === 'findings') && (
              <PushFindingsTable
                runId={run.runId}
                live
                sourceState={run.sourceState}
              />
          )}
          {run?.status === 'COMPLETED' && !initialRunId && (
            <>
              <PushMetricDashboard
                projectId={projectId}
                runId={run.runId}
                sourceState={run.sourceState}
              />
              <PushRunComparison
                projectId={projectId}
                candidateRunId={run.runId}
              />
            </>
          )}
          {run?.status === 'COMPLETED'
            && initialRunId
            && selectedRunTab !== 'comparison'
            && selectedRunTab !== 'score' && (
              <PushMetricDashboard
                projectId={projectId}
                runId={run.runId}
                sourceState={run.sourceState}
                view={selectedRunTab === 'overview'
                  ? 'metrics'
                  : selectedRunTab}
                onOpenFindings={() => selectRunTab('findings')}
              />
          )}
          {run?.status === 'COMPLETED'
            && initialRunId
            && selectedRunTab === 'score' && (
              <PushScoreExplanation
                runId={run.runId}
                sourceState={run.sourceState}
              />
          )}
          {run?.status === 'COMPLETED'
            && initialRunId
            && selectedRunTab === 'comparison' && (
              <PushRunComparison
                projectId={projectId}
                candidateRunId={run.runId}
              />
          )}
        </div>
      </div>
      </div>
    </PushQualitySectionShell>
  );
};
