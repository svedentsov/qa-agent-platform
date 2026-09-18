import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
} from './PushQualityPlatformUi';
import { FileUp, Pause, Play, Plus, RefreshCw } from 'lucide-react';
import { useQuery } from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import { ApiError } from '../../api';
import { Button as ThemeButton } from '../../components/elements';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import { cspClassName } from '../../security/cspDynamicStyles';
import {
  getPushEvaluationDraftPreview,
  getPushEvaluationStatus,
  listPushEvaluationProjects,
  listPushEvaluationProfiles,
  listPushEvaluationRescoreProfiles,
  listPushReferenceSnapshots,
} from './api';
import type {
  PushColumnMappingProposal,
  PushEvaluationResponse,
} from './types';
import { PushEvaluationHistory } from './PushEvaluationHistory';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import {
  clampRunSummaryRailWidth,
  PushQualityRunReport,
  RUN_SUMMARY_RAIL_STORAGE_KEY,
  runSectionId,
  storedRunSummaryRailWidth,
  TERMINAL_STATUSES,
  usePushQualityRunReportNavigation,
  visibleRunProgress,
  type SelectedRunTab,
} from './PushQualityRunReport';
import {
  PushQualityRunMappingFields,
  PushQualityRunSetup,
} from './PushQualityRunSetup';
import {
  emptyPushColumnMapping,
  isSupportedUploadFile,
  usePushQualityRunCommands,
} from './usePushQualityRunCommands';
import {
  pushErrorText,
} from './pushQualityLabels';
import {
  pushIdentityQuery,
  pushQualityKeys,
  resolvePushQualityProjectId,
} from './pushQualityQueryKeys';
import styles from './PushQualityPage.module.css';
import { buildPushQualityTriageRoute } from './pushQualityTriageRoute';
import {
  buildPushQualityRunUrl,
  createProvisionalPushQualityAuditId,
  readProvisionalPushQualityAuditRoute,
  storeProvisionalPushQualityAuditRoute,
} from './pushQualityNewAuditRoute';
import { readPushQualityResizableRailMetrics } from './pushQualityResizableRailMetrics';
import {
  parsePushQualityTableFilterUrl,
  serializePushQualityTableFilterUrl,
  type PushQualityChecksFilterState,
  type PushQualityResultsFilterState,
  type PushQualitySourceRowsFilterState,
} from './pushQualityTableFilterUrl';

const XLSX_MEDIA_TYPE = 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet';

const rescoreProfileKey = (profileId: string, profileVersion: number): string => (
  `${profileId}:${profileVersion}`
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

export const PushQualityWorkspace: React.FC<Props> = ({ initialRunId }) => {
  const { navigate, pathname, replace, search } = useRouter();
  const runSummaryRailMetrics = useMemo(
    readPushQualityResizableRailMetrics,
    [],
  );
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
  const provisionalAuditRoute = useMemo(
    () => initialRunId
      ? readProvisionalPushQualityAuditRoute(initialRunId)
      : null,
    [initialRunId],
  );
  const isProvisionalAudit = Boolean(
    initialRunId
    && provisionalAuditRoute?.runId === initialRunId,
  );
  const provisionalAuditProjectMatches = Boolean(
    isProvisionalAudit
    && provisionalAuditRoute?.projectId === requestedProjectId,
  );
  const [pendingFilterUrl, setPendingFilterUrl] = useState<{
    baseSearch: string;
    url: string;
  } | null>(null);
  const effectiveFilterUrl = pendingFilterUrl?.baseSearch === search
    ? pendingFilterUrl.url
    : search;
  const tableFilterUrl = useMemo(
    () => parsePushQualityTableFilterUrl(effectiveFilterUrl),
    [effectiveFilterUrl],
  );
  const sourceRowFilters = tableFilterUrl.state.sourceRows;
  const checksFilters = tableFilterUrl.state.checks;
  const resultsFilters = tableFilterUrl.state.results;
  const sourceFilterErrors = useMemo(() => tableFilterUrl.errors.filter(
    error => error.scope === 'sourceRows',
  ), [tableFilterUrl]);
  const checksFilterErrors = useMemo(() => tableFilterUrl.errors.filter(
    error => error.scope === 'checks',
  ), [tableFilterUrl]);
  const resultsFilterErrors = useMemo(() => tableFilterUrl.errors.filter(
    error => error.scope === 'results',
  ), [tableFilterUrl]);
  const latestFilterUrlRef = useRef(`${pathname}${search}${window.location.hash}`);
  useEffect(() => {
    latestFilterUrlRef.current = `${pathname}${search}${window.location.hash}`;
    setPendingFilterUrl(null);
  }, [pathname, search]);
  const currentFilterUrl = useCallback(() => {
    const current = new URL(latestFilterUrlRef.current, window.location.origin);
    current.hash = window.location.hash;
    return `${current.pathname}${current.search}${current.hash}`;
  }, []);
  const updateSourceRowFilters = useCallback((next: PushQualitySourceRowsFilterState) => {
    const target = serializePushQualityTableFilterUrl(
      currentFilterUrl(), 'sourceRows', next,
    );
    latestFilterUrlRef.current = target;
    setPendingFilterUrl({ baseSearch: search, url: target });
    replace(target);
  }, [currentFilterUrl, replace, search]);
  const updateChecksFilters = useCallback((next: PushQualityChecksFilterState) => {
    const target = serializePushQualityTableFilterUrl(
      currentFilterUrl(), 'checks', next,
    );
    latestFilterUrlRef.current = target;
    setPendingFilterUrl({ baseSearch: search, url: target });
    replace(target);
  }, [currentFilterUrl, replace, search]);
  const updateResultsFilters = useCallback((next: PushQualityResultsFilterState) => {
    const target = serializePushQualityTableFilterUrl(
      currentFilterUrl(), 'results', next,
    );
    latestFilterUrlRef.current = target;
    setPendingFilterUrl({ baseSearch: search, url: target });
    replace(target);
  }, [currentFilterUrl, replace, search]);
  const [projectId, setProjectId] = useState(
    requestedAllProjects ? '' : requestedProjectId || storedProjectId || '',
  );
  const [newAuditRouteError, setNewAuditRouteError] = useState(false);
  const provisionalAuditProjectReady = Boolean(
    provisionalAuditProjectMatches
    && provisionalAuditRoute?.projectId === projectId
    && !requestedAllProjects,
  );
  const activeProjectId = useRef(projectId);
  activeProjectId.current = projectId;

  useEffect(() => {
    if (
      !isProvisionalAudit
      || !initialRunId
      || !provisionalAuditRoute
      || provisionalAuditRoute.projectId === requestedProjectId
    ) {
      return;
    }
    replace(buildPushQualityRunUrl(
      initialRunId,
      provisionalAuditRoute.projectId,
    ));
  }, [
    initialRunId,
    isProvisionalAudit,
    provisionalAuditRoute,
    replace,
    requestedProjectId,
  ]);
  const [file, setFile] = useState<File | null>(null);
  const [runSummaryRailWidth, setRunSummaryRailWidth] = useState(
    () => storedRunSummaryRailWidth(
      runSummaryRailMetrics.defaultRailWidth,
      runSummaryRailMetrics.minimumRailWidth,
    ),
  );
  const [summaryChartsTarget, setSummaryChartsTarget] = useState<HTMLElement | null>(null);
  const [runSummaryRailMaximumWidth, setRunSummaryRailMaximumWidth] = useState(
    runSummaryRailMetrics.maximumRailWidth,
  );
  const displayedRunSummaryRailWidth = clampRunSummaryRailWidth(
    runSummaryRailWidth,
    runSummaryRailMaximumWidth,
    runSummaryRailMetrics.minimumRailWidth,
  );
  const runSummaryLayoutRef = useRef<HTMLDivElement>(null);
  const runSummaryRailResizeSessionRef = useRef<{
    pointerId: number;
    startX: number;
    startWidth: number;
    maximumWidth: number;
  } | null>(null);
  const [storedDraft, setDraft] =
    useState<PushEvaluationResponse | null>(null);
  const [mapping, setMapping] = useState<PushColumnMappingProposal>(
    emptyPushColumnMapping,
  );
  const mappedDraftRunId = useRef<string | null>(null);
  const [profileId, setProfileId] = useState('');
  const [auditName, setAuditName] = useState('');
  const [auditDescription, setAuditDescription] = useState('');
  const [savedAuditMetadata, setSavedAuditMetadata] = useState<{
    runId: string;
    auditName: string;
    auditDescription: string;
  } | null>(null);
  const auditMetadataHydratedRunId = useRef<string | null>(null);
  const auditMetadataRevision = useRef(0);
  const [selectedRescoreProfileKey, setSelectedRescoreProfileKey] = useState('');
  const [referenceSnapshotId, setReferenceSnapshotId] = useState('');
  const [campaignContext, setCampaignContext] = useState('');
  const fileInput = useRef<HTMLInputElement>(null);
  const previousInitialRunId = useRef(initialRunId);
  const returningToRoot = !initialRunId
    && Boolean(previousInitialRunId.current);
  const draftFromState = returningToRoot
    ? null
    : initialRunId
      ? (storedDraft?.runId === initialRunId ? storedDraft : null)
      : storedDraft;

  useEffect(() => {
    const previousRunId = previousInitialRunId.current;
    previousInitialRunId.current = initialRunId;
    if (!initialRunId && previousRunId) {
      setDraft(null);
    } else if (initialRunId && !isProvisionalAudit) {
      setDraft((current) => (
        current?.runId === initialRunId ? current : null
      ));
    }
  }, [initialRunId, isProvisionalAudit]);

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
  const activeRunId = initialRunId ?? draftFromState?.runId;
  const statusQuery = useQuery({
    queryKey: pushQualityKeys.run(activeRunId),
    queryFn: () => getPushEvaluationStatus(activeRunId!),
    enabled: Boolean(
      activeRunId
      && !isProvisionalAudit
      && !file
      && (initialRunId || draftFromState?.evaluationStarted),
    ),
    staleTime: 2_000,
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
  const draft = returningToRoot
    ? null
    : draftFromState ?? (
      queriedRun && !queriedRun.evaluationStarted ? queriedRun : null
    );
  const run = queriedRun ?? draft;
  const metadataTarget = draft ?? (
    initialRunId && run && !run.evaluationStarted ? run : null
  );
  const normalizedAuditName = auditName.trim();
  const normalizedAuditDescription = auditDescription.trim();
  const auditNameValid = normalizedAuditName.length > 0
    && normalizedAuditName.length <= 160;
  const auditDescriptionValid = auditDescription.length <= 1000;
  const metadataBaselineReady = !metadataTarget
    || savedAuditMetadata?.runId === metadataTarget.runId;
  const auditMetadataDirty = Boolean(metadataTarget && (
    !metadataBaselineReady
    || normalizedAuditName !== savedAuditMetadata?.auditName
    || normalizedAuditDescription !== savedAuditMetadata?.auditDescription
  ));

  useEffect(() => {
    if (isProvisionalAudit && initialRunId) {
      if (auditMetadataHydratedRunId.current !== initialRunId) {
        auditMetadataHydratedRunId.current = initialRunId;
        setAuditName('');
        setAuditDescription('');
        setSavedAuditMetadata(null);
        auditMetadataRevision.current = 0;
      }
      return;
    }
    const source = draft ?? (
      initialRunId && run && !run.evaluationStarted ? run : null
    );
    if (!source || auditMetadataHydratedRunId.current === source.runId) return;
    auditMetadataHydratedRunId.current = source.runId;
    setAuditName(source.auditName);
    setAuditDescription(source.auditDescription ?? '');
    setSavedAuditMetadata({
      runId: source.runId,
      auditName: source.auditName,
      auditDescription: source.auditDescription ?? '',
    });
    auditMetadataRevision.current = 0;
  }, [draft, initialRunId, isProvisionalAudit, run]);

  const rescoreAvailable = Boolean(
    initialRunId && run?.allowedActions.includes('RESCORE'),
  );
  const rescoreProfilesQuery = useQuery({
    queryKey: pushQualityKeys.rescoreProfiles(run?.projectId ?? projectId),
    queryFn: () => listPushEvaluationRescoreProfiles(
      run?.projectId ?? projectId,
    ),
    enabled: rescoreAvailable && Boolean(run?.projectId ?? projectId),
    retry: false,
    ...pushIdentityQuery,
  });
  const rescoreProfiles = rescoreProfilesQuery.data ?? [];

  useEffect(() => {
    const evaluatorPlan = run?.evaluatorPlan;
    if (!evaluatorPlan) {
      setSelectedRescoreProfileKey('');
      return;
    }
    setSelectedRescoreProfileKey(rescoreProfileKey(
      evaluatorPlan.profileId,
      evaluatorPlan.profileVersion,
    ));
  }, [run?.runId, run?.evaluatorPlan?.profileId, run?.evaluatorPlan?.profileVersion]);

  const shouldLoadDraftPreview = Boolean(
    initialRunId
    && !file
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
  const visibleProgress = run
    ? visibleRunProgress(run)
    : { progress: 0, processedRows: 0 };
  const {
    selectedRunTab,
    selectedRunTabs,
    selectRunTab,
    selectBlockingEvaluator,
    reportContentRef,
  } = usePushQualityRunReportNavigation({
    initialRunId,
    run,
    search,
    navigate,
    visibleProgress,
  });
  const profiles = profilesQuery.data ?? [];
  const selectedProfile = profiles.find(
    (profile) => profile.id === profileId,
  ) ?? null;
  const referenceSnapshots = referenceSnapshotsQuery.data ?? [];
  const currentRescoreProfile = run?.evaluatorPlan
    ? {
      id: run.evaluatorPlan.profileId,
      version: run.evaluatorPlan.profileVersion,
      name: `Профиль версии ${run.evaluatorPlan.profileVersion}`,
    }
    : null;
  const selectedRescoreProfile = rescoreProfiles.find(profile => (
    rescoreProfileKey(profile.id, profile.version)
      === selectedRescoreProfileKey
  )) ?? null;
  const effectiveRescoreProfile = selectedRescoreProfile ?? currentRescoreProfile;
  const currentRescoreProfileKey = currentRescoreProfile
    ? rescoreProfileKey(currentRescoreProfile.id, currentRescoreProfile.version)
    : '';
  const rescoreProfileIsReplacement = Boolean(
    effectiveRescoreProfile
    && currentRescoreProfileKey
    && rescoreProfileKey(
      effectiveRescoreProfile.id,
      effectiveRescoreProfile.version,
    ) !== currentRescoreProfileKey,
  );
  const showRunSummaryRail = Boolean(
    initialRunId
    && (run || isProvisionalAudit),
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
      runSummaryRailMetrics.minimumRailWidth,
      Math.min(
        runSummaryRailMetrics.maximumRailWidth,
        Math.floor(
          bounds.width
          - horizontalPadding
          - runSummaryRailMetrics.minimumMainWidth
          - runSummaryRailMetrics.resizeHandleWidth,
        ),
      ),
    );
  }, [runSummaryRailMaximumWidth, runSummaryRailMetrics]);

  useEffect(() => {
    const layout = runSummaryLayoutRef.current;
    if (!layout || !showRunSummaryRail) {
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
        runSummaryRailMetrics.minimumRailWidth,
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
  }, [runSummaryRailMetrics.minimumRailWidth]);

  const resetRunSummaryRailWidth = useCallback(() => {
    const maximumWidth = measureRunSummaryRailMaximumWidth();
    setRunSummaryRailMaximumWidth(maximumWidth);
    setRunSummaryRailWidth(clampRunSummaryRailWidth(
      runSummaryRailMetrics.defaultRailWidth,
      maximumWidth,
      runSummaryRailMetrics.minimumRailWidth,
    ));
  }, [measureRunSummaryRailMaximumWidth, runSummaryRailMetrics]);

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
      runSummaryRailMetrics.minimumRailWidth,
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
    runSummaryRailMetrics.minimumRailWidth,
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
      runSummaryRailMetrics.minimumRailWidth,
    ));
  }, [finishRunSummaryRailResize, runSummaryRailMetrics.minimumRailWidth]);

  const handleRunSummaryRailResizeKeyDown = useCallback((
    event: React.KeyboardEvent<HTMLDivElement>,
  ) => {
    if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return;
    event.preventDefault();
    const maximumWidth = measureRunSummaryRailMaximumWidth();
    setRunSummaryRailMaximumWidth(maximumWidth);
    setRunSummaryRailWidth(current => {
      const displayedCurrent = clampRunSummaryRailWidth(
        current,
        maximumWidth,
        runSummaryRailMetrics.minimumRailWidth,
      );
      if (event.key === 'Home') return runSummaryRailMetrics.minimumRailWidth;
      if (event.key === 'End') return maximumWidth;
      const delta = event.key === 'ArrowLeft'
        ? runSummaryRailMetrics.keyboardStep
        : -runSummaryRailMetrics.keyboardStep;
      return clampRunSummaryRailWidth(
        displayedCurrent + delta,
        maximumWidth,
        runSummaryRailMetrics.minimumRailWidth,
      );
    });
  }, [measureRunSummaryRailMaximumWidth, runSummaryRailMetrics]);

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

  useEffect(() => {
    if (!draft || draft.evaluationStarted) return;
    if (mappedDraftRunId.current === draft.runId) return;
    setMapping(draft.preflight.proposedColumnMapping ?? emptyPushColumnMapping);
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

  const handleNewDraftCreated = (
    response: PushEvaluationResponse,
    metadata: {
      auditName: string;
      auditDescription: string;
      auditMetadataRevision: number;
    },
  ) => {
    auditMetadataHydratedRunId.current = response.runId;
    setSavedAuditMetadata({
      runId: response.runId,
      auditName: response.auditName,
      auditDescription: response.auditDescription ?? '',
    });
    if (!metadata.auditName.trim()) setAuditName(response.auditName);
    if (!metadata.auditDescription.trim()) {
      setAuditDescription(response.auditDescription ?? '');
    }
  };

  const handleAuditMetadataSaved = (
    response: PushEvaluationResponse,
    revision: number,
  ) => {
    setSavedAuditMetadata({
      runId: response.runId,
      auditName: response.auditName,
      auditDescription: response.auditDescription ?? '',
    });
    if (auditMetadataRevision.current === revision) {
      setAuditName(response.auditName);
      setAuditDescription(response.auditDescription ?? '');
    }
  };

  const commands = usePushQualityRunCommands({
    draft,
    run,
    projectId,
    auditName,
    auditDescription,
    auditMetadataRevision: auditMetadataRevision.current,
    auditMetadataDirty,
    auditMetadataBaselineReady: metadataBaselineReady,
    onNewDraftCreated: handleNewDraftCreated,
    onAuditMetadataSaved: handleAuditMetadataSaved,
    activeProjectId,
    file,
    setFile,
    setDraft,
    setMapping,
    mappedDraftRunId,
    mapping,
    profileId,
    setProfileId,
    campaignContext,
    referenceSnapshotId,
    profiles,
    initialRunId,
    fileInput,
    setProjectId,
    setStoredProjectId,
    navigate,
    replace,
    rescoreAvailable,
    effectiveRescoreProfile,
    rescoreProfileIsReplacement,
  });
  const {
    uploadMutation,
    metadataMutation,
    startMutation,
    cancelMutation,
    pauseMutation,
    resumeMutation,
    retryMutation,
    rescoreMutation,
    runCommandPendingLabel,
    runCommandError,
    chooseAndUploadFile,
    changeProfile,
    changeProject,
    reset,
    startFullAuditAgain,
    cancelCurrentRun,
  } = commands;

  const saveAuditMetadata = useCallback(() => {
    if (!metadataTarget || !auditNameValid || !auditDescriptionValid) return;
    metadataMutation.mutate({
      draft: metadataTarget,
      auditName: normalizedAuditName,
      auditDescription: normalizedAuditDescription || null,
      auditMetadataRevision: auditMetadataRevision.current,
    });
  }, [
    auditDescriptionValid,
    auditNameValid,
    metadataMutation,
    metadataTarget,
    normalizedAuditDescription,
    normalizedAuditName,
  ]);

  useEffect(() => {
    if (
      !metadataTarget
      || metadataTarget.evaluationStarted
      || isProvisionalAudit
      || !metadataBaselineReady
      || !auditMetadataDirty
      || !auditNameValid
      || !auditDescriptionValid
      || uploadMutation.isPending
      || metadataMutation.isPending
      || metadataMutation.isError
    ) {
      return undefined;
    }
    const timer = window.setTimeout(saveAuditMetadata, 500);
    return () => window.clearTimeout(timer);
  }, [
    auditDescriptionValid,
    auditMetadataDirty,
    auditNameValid,
    isProvisionalAudit,
    metadataBaselineReady,
    metadataMutation.isError,
    metadataMutation.isPending,
    saveAuditMetadata,
    uploadMutation.isPending,
  ]);

  const isReplacingCurrentRun = Boolean(
    initialRunId
    && !isProvisionalAudit
    && run
    && !run.evaluationStarted
    && file
    && uploadMutation.isPending,
  );
  const metadataReadyForFileChange = isProvisionalAudit || Boolean(
    metadataTarget
    && metadataBaselineReady
    && !auditMetadataDirty
    && auditNameValid
    && auditDescriptionValid
    && !metadataMutation.isPending
    && !metadataMutation.isError,
  );
  const fileUploadEnabled = Boolean(
    projectId
    && !requestedAllProjects
    && !projectsQuery.isLoading
    && !uploadMutation.isPending
    && metadataReadyForFileChange
    && (isProvisionalAudit
      ? provisionalAuditProjectReady
      : draft && !draft.evaluationStarted && draft.projectId === projectId),
  );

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
    && auditNameValid
    && auditDescriptionValid
    && metadataBaselineReady
    && !auditMetadataDirty
    && !metadataMutation.isPending
    && !metadataMutation.isError
    && !file
    && !uploadMutation.isPending
    && !startMutation.isPending,
  );

  const beginNewAudit = () => {
    if (!projectId || requestedAllProjects) return;
    const runId = createProvisionalPushQualityAuditId();
    if (!runId || !storeProvisionalPushQualityAuditRoute({ runId, projectId })) {
      setNewAuditRouteError(true);
      return;
    }
    setNewAuditRouteError(false);
    navigate(buildPushQualityRunUrl(runId, projectId));
  };

  const updateMapping = (
    field: keyof PushColumnMappingProposal,
    value: string,
  ) => setMapping(current => ({
    ...current,
    [field]: value || null,
  }));

  const agentOpsUrl = run?.evaluationStarted
    ? `/agentops/metrics-hub?source=push-quality&projectId=${
      encodeURIComponent(run.projectId)
    }&pushRunId=${encodeURIComponent(run.runId)}`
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
  const startAuditAction = run && !run.evaluationStarted ? (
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
  ) : isProvisionalAudit ? (
    <PushButton appearance="primary" icon={<Play />} disabled>
      Запустить аудит
    </PushButton>
  ) : null;
  const fileSelectionControl = (
    <>
      <input
        ref={fileInput}
        type="file"
        aria-label="CSV- или XLSX-файл с push и пользовательскими инсайтами"
        accept={`.csv,.xlsx,text/csv,${XLSX_MEDIA_TYPE}`}
        disabled={!fileUploadEnabled}
        hidden
        onChange={event => chooseAndUploadFile(
          event.target.files?.[0] ?? null,
        )}
      />
      <ThemeButton
        variant="primary"
        icon={<FileUp />}
        loading={uploadMutation.isPending}
        disabled={!fileUploadEnabled}
        title={!projectId || (isProvisionalAudit && !provisionalAuditProjectReady)
          ? 'Аудит привязан к выбранному проекту'
          : !metadataReadyForFileChange
            ? 'Сначала сохраните название и описание аудита'
            : undefined}
        onClick={() => {
          if (fileInput.current) {
            fileInput.current.value = '';
            fileInput.current.click();
          }
        }}
      >
        Выбрать CSV или XLSX
      </ThemeButton>
      <span className={styles.visuallyHidden} role="status" aria-live="polite">
        {uploadMutation.isPending ? 'Загружаем и проверяем файл' : ''}
      </span>
    </>
  );
  const fileSelectionFeedback = (
    <>
      {isProvisionalAudit
        && !provisionalAuditProjectReady
        && provisionalAuditRoute && (
          <div className={styles.newAuditProjectRecovery} role="alert">
            <PushFeedbackBanner intent="warning">
              <PushFeedbackBody>
                Подготовка привязана к проекту{' '}
                {projectsQuery.data?.find(candidate => (
                  candidate.id === provisionalAuditRoute.projectId
                ))?.name ?? 'из которого был создан аудит'}.
                Выберите этот проект, чтобы продолжить загрузку.
              </PushFeedbackBody>
            </PushFeedbackBanner>
            <PushButton
              appearance="secondary"
              onClick={() => navigate(
                `/ai-agent-testing/push-quality/audits?projectId=${
                  encodeURIComponent(provisionalAuditRoute.projectId)
                }`,
              )}
            >
              К списку аудитов этого проекта
            </PushButton>
          </div>
        )}
      {file && !isSupportedUploadFile(file) && (
        <PushFeedbackBanner intent="error">
          <PushFeedbackBody>Нужен файл с расширением .csv или .xlsx.</PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {file && file.size > 10 * 1024 * 1024 && (
        <PushFeedbackBanner intent="error">
          <PushFeedbackBody>Файл превышает лимит 10 МиБ.</PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {uploadMutation.isError && (
        <PushFeedbackBanner intent="error">
          <PushFeedbackBody>{errorText(uploadMutation.error)}</PushFeedbackBody>
        </PushFeedbackBanner>
      )}
    </>
  );
  const fileSelectionAction = initialRunId && !isProvisionalAudit
    && run && !run.evaluationStarted && file && !uploadMutation.isPending
    ? (
      <PushButton
        appearance="secondary"
        onClick={() => chooseAndUploadFile(null)}
      >
        Отменить замену файла
      </PushButton>
    ) : null;

  return (
    <PushQualitySectionShell
      activeSection="audits"
      hideSectionNavigation={Boolean(initialRunId)}
      title="Аудит push-контента"
      projectId={projectId}
      breadcrumbFileName={
        file?.name
        ?? run?.sourceFilename
        ?? (run?.sourceSha256
          ? `CSV · ${run.sourceSha256.slice(0, 12)}`
          : null)
        ?? (isProvisionalAudit ? 'Новый аудит' : null)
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
          {rescoreAvailable && (
            <label className={styles.runRescoreNavigationField}>
              <span>Профиль оценки</span>
              <select
                aria-label="Профиль оценки для пересчёта"
                value={selectedRescoreProfileKey}
                onChange={event => setSelectedRescoreProfileKey(event.target.value)}
                disabled={rescoreProfilesQuery.isLoading || rescoreMutation.isPending}
              >
                <option value="">
                  {rescoreProfilesQuery.isLoading
                    ? 'Загрузка профилей…'
                    : 'Выберите профиль'}
                </option>
                {rescoreProfiles.map(profile => (
                  <option
                    key={rescoreProfileKey(profile.id, profile.version)}
                    value={rescoreProfileKey(profile.id, profile.version)}
                  >
                    {profile.name} · версия {profile.version}
                  </option>
                ))}
              </select>
            </label>
          )}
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
              title="Продолжить с сохранённой позиции. Готовые строки сохраняются; оставшиеся проверки могут обращаться к модели."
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
                {run.status === 'FAILED' ? 'Продолжить аудит' : 'Повторить этап'}
            </PushButton>
          )}
          {rescoreAvailable ? (
            <PushButton
              appearance="secondary"
              aria-label={rescoreProfileIsReplacement
                ? 'Пересчитать аудит с новым профилем'
                : 'Повторить весь аудит'}
              icon={rescoreMutation.isPending
                ? <PushSpinner size="tiny" />
                : <RefreshCw />}
              disabled={rescoreMutation.isPending
                || !effectiveRescoreProfile
                || retryMutation.isPending
                || cancelMutation.isPending
                || pauseMutation.isPending
                || resumeMutation.isPending}
              onClick={() => { void startFullAuditAgain(); }}
            >
              {rescoreProfileIsReplacement
                ? 'Пересчитать аудит'
                : 'Повторить аудит'}
            </PushButton>
          ) : !run && !initialRunId ? (
            <div className={styles.uploadAction}>
              <ThemeButton
                variant="primary"
                icon={<Plus />}
                disabled={
                  !projectId
                  || requestedAllProjects
                  || projectsQuery.isLoading
                }
                title={!projectId || requestedAllProjects
                  ? 'Выберите отдельный проект в списке слева'
                  : undefined}
                onClick={beginNewAudit}
              >
                Новый аудит
              </ThemeButton>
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
      actions={initialRunId ? startAuditAction ?? undefined
        : (agentOpsUrl || run) ? (
        <div className={styles.inlineActions}>
          {startAuditAction}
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
        data-history-view={!run && !initialRunId ? 'true' : undefined}
      >
        <div className={styles.content}>
        <div
          ref={runSummaryLayoutRef}
          id={initialRunId ? 'push-quality-run-panel' : undefined}
          className={cspClassName(
            showRunSummaryRail ? {
              '--push-run-summary-rail-width': `${displayedRunSummaryRailWidth}px`,
            } : undefined,
            styles.body,
          )}
          data-run-detail={initialRunId ? 'true' : undefined}
          data-run-tab={initialRunId ? selectedRunTab : undefined}
          data-run-summary={showRunSummaryRail ? 'true' : undefined}
          data-history-view={!run && !initialRunId ? 'true' : undefined}
          role="region"
          aria-label={isProvisionalAudit
            ? 'Подготовка нового аудита'
            : initialRunId
              ? 'Единый отчёт по выбранному файлу'
              : 'Рабочая область аудита push-контента'}
        >
          <PushQualityRunReport
            run={isReplacingCurrentRun ? null : run}
            setupPanel={(isProvisionalAudit || isReplacingCurrentRun
              || (initialRunId && draft && !draft.evaluationStarted)) ? (
              <PushQualityRunMappingFields
                mapping={isReplacingCurrentRun ? emptyPushColumnMapping : mapping}
                headers={isReplacingCurrentRun ? [] : headers}
                disabled={!draft || isReplacingCurrentRun}
                insightMappingIncomplete={isReplacingCurrentRun
                  ? false : insightMappingIncomplete}
                campaignContext={campaignContext}
                onCampaignContextChange={setCampaignContext}
                onMappingChange={updateMapping}
              />
            ) : null}
            draftSchemaReady={schemaReady}
            initialRunId={isProvisionalAudit || isReplacingCurrentRun
              ? undefined : initialRunId}
            provisional={isProvisionalAudit || isReplacingCurrentRun}
            progress={visibleProgress}
            reportContentRef={reportContentRef}
            sourceRowFilters={sourceRowFilters}
            checksFilters={checksFilters}
            resultsFilters={resultsFilters}
            sourceFilterErrors={sourceFilterErrors}
            checksFilterErrors={checksFilterErrors}
            resultsFilterErrors={resultsFilterErrors}
            summaryChartsTarget={summaryChartsTarget}
            rescoreAvailable={rescoreAvailable}
            rescoreProfiles={rescoreProfiles}
            rescoreProfilesLoading={rescoreProfilesQuery.isLoading}
            rescoreProfilesError={rescoreProfilesQuery.isError}
            selectedRescoreProfileKey={selectedRescoreProfileKey}
            onRescoreProfileChange={setSelectedRescoreProfileKey}
            onRescore={() => { void startFullAuditAgain(); }}
            rescorePending={rescoreMutation.isPending}
            summaryRailResizeHandle={showRunSummaryRail ? (
              <div
                className={styles.runSummaryRailResizeHandle}
                role="separator"
                aria-label="Изменить ширину сводки аудита"
                aria-orientation="vertical"
                aria-valuemin={runSummaryRailMetrics.minimumRailWidth}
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
            ) : null}
            onSourceRowsFiltersChange={updateSourceRowFilters}
            onChecksFiltersChange={updateChecksFilters}
            onResultsFiltersChange={updateResultsFilters}
            onSelectRunTab={selectRunTab}
            onSelectBlockingEvaluator={selectBlockingEvaluator}
            onSummaryChartsTargetChange={setSummaryChartsTarget}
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
          {initialRunId && !isProvisionalAudit && !isReplacingCurrentRun
            && statusQuery.isLoading && (
            <section
              id={runSectionId('overview')}
              className={styles.card}
              aria-live="polite"
            >
              <PushSpinner label="Загружаем запуск проверки…" />
            </section>
          )}
          {initialRunId && !isProvisionalAudit && !isReplacingCurrentRun
            && statusQuery.isError && (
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
          {!run && (!initialRunId || isProvisionalAudit)
            && (projectsQuery.isError || newAuditRouteError) && (
            <section
              className={styles.uploadFeedback}
              aria-live="polite"
            >
              {projectsQuery.isError && (
                <PushFeedbackBanner intent="error">
                  <PushFeedbackBody>Не удалось загрузить доступные проекты.</PushFeedbackBody>
                </PushFeedbackBanner>
              )}
              {newAuditRouteError && (
                <PushFeedbackBanner intent="error">
                  <PushFeedbackBody>
                    Не удалось подготовить новый аудит. Повторите попытку.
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


          {(isProvisionalAudit || isReplacingCurrentRun
            || (draft && !draft.evaluationStarted)) && (
            <PushQualityRunSetup
              draft={isProvisionalAudit || isReplacingCurrentRun ? null : draft}
              provisional={isProvisionalAudit || isReplacingCurrentRun}
              fileSelectionControl={fileSelectionControl}
              fileSelectionFeedback={fileSelectionFeedback}
              fileSelectionAction={fileSelectionAction}
              selectedFileName={initialRunId
                && !isProvisionalAudit
                && !isReplacingCurrentRun
                ? draft?.sourceFilename ?? ''
                : file?.name ?? draft?.sourceFilename ?? ''}
              auditName={auditName}
              auditDescription={auditDescription}
              auditMetadataSaveState={isProvisionalAudit || !metadataTarget
                ? 'local'
                : metadataMutation.isError
                  ? 'error'
                  : metadataMutation.isPending
                    ? 'saving'
                    : auditMetadataDirty
                      ? 'unsaved'
                      : 'saved'}
              auditMetadataError={metadataMutation.error}
              auditMetadataControlsDisabled={uploadMutation.isPending
                || metadataMutation.isPending}
              onAuditNameChange={value => {
                auditMetadataRevision.current += 1;
                setAuditName(value);
                if (metadataMutation.isError) metadataMutation.reset();
              }}
              onAuditDescriptionChange={value => {
                auditMetadataRevision.current += 1;
                setAuditDescription(value);
                if (metadataMutation.isError) metadataMutation.reset();
              }}
              onRetryAuditMetadataSave={saveAuditMetadata}
              initialRunId={initialRunId}
              selectedRunTab={selectedRunTab}
              overviewSectionId={runSectionId('overview')}
              mapping={isProvisionalAudit || isReplacingCurrentRun
                ? emptyPushColumnMapping : mapping}
              headers={isProvisionalAudit || isReplacingCurrentRun ? [] : headers}
              previewRows={isProvisionalAudit || isReplacingCurrentRun
                ? [] : previewRows}
              automaticSchemaReady={isProvisionalAudit || isReplacingCurrentRun
                ? false : automaticSchemaReady}
              schemaReady={isProvisionalAudit || isReplacingCurrentRun
                ? false : schemaReady}
              insightMappingIncomplete={insightMappingIncomplete}
              effectiveIgnoredHeaders={isProvisionalAudit || isReplacingCurrentRun
                ? [] : effectiveIgnoredHeaders}
              unresolvedPreflightErrors={isProvisionalAudit || isReplacingCurrentRun
                ? [] : unresolvedPreflightErrors}
              profileId={profileId}
              profiles={profiles}
              profilesLoading={profilesQuery.isLoading}
              profilesSuccess={profilesQuery.isSuccess}
              profilesError={profilesQuery.isError}
              selectedProfile={selectedProfile}
              referenceSnapshotId={referenceSnapshotId}
              referenceSnapshots={referenceSnapshots}
              referenceSnapshotsLoading={referenceSnapshotsQuery.isLoading}
              campaignContext={campaignContext}
              draftPreviewFetching={draftPreviewQuery.isFetching}
              draftPreviewError={draftPreviewQuery.isError}
              startError={startMutation.isError ? startMutation.error : null}
              onMappingChange={updateMapping}
              onProfileChange={changeProfile}
              onReferenceSnapshotChange={setReferenceSnapshotId}
              onCampaignContextChange={setCampaignContext}
              onRefreshPreview={() => void draftPreviewQuery.refetch()}
              errorText={errorText}
            />
          )}
          </PushQualityRunReport>
        </div>
      </div>
      </div>
    </PushQualitySectionShell>
  );
};
