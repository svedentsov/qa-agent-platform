import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import { SectionNavigation } from '../../components/toggle-group';
import {
  PushProgressBar,
  PushSelect,
  PushStatusBadge,
  PushText,
  type PushStatusTone,
} from './PushQualityPlatformUi';
import { PushMetricDashboard } from './PushMetricDashboard';
import { PushScoreGroupHexagon } from './PushScoreGroupHexagon';
import { PushScoreExplanation } from './PushScoreExplanation';
import { PushRunTopBlockingChecks } from './PushRunTopBlockingChecks';
import { PushRunComparison } from './PushRunComparison';
import type { PushAuditProfileOption } from './api';
import { PushSourceRowsTable } from './PushSourceRowsTable';
import {
  formatPushDateTime,
  formatPushScore,
  pushScoreTone,
} from './pushQualityFormatting';
import { pushMachineValueLabel } from './pushQualityLabels';
import styles from './PushQualityPage.module.css';
import type { PushEvaluationResponse } from './types';
import type {
  PushQualityChecksFilterState,
  PushQualityResultsFilterState,
  PushQualitySourceRowsFilterState,
  PushQualityTableFilterError,
} from './pushQualityTableFilterUrl';

export const TERMINAL_STATUSES = new Set([
  'COMPLETED',
  'FAILED',
  'CANCELLED',
]);

export const LIVE_CHECKPOINT_STATUSES = new Set([
  'VALIDATING',
  'EVALUATING',
]);

export type VisibleRunProgress = {
  progress: number;
  processedRows: number;
};

export const visibleRunProgress = (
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

const RUN_SUMMARY_RAIL_SECTIONS = [
  { id: 'summary', label: 'Сводка', panelId: 'push-run-rail-panel-summary' },
  { id: 'evidence', label: 'Доказательства', panelId: 'push-run-rail-panel-evidence' },
] as const;

const RUN_DRAFT_RAIL_SECTIONS = [
  RUN_SUMMARY_RAIL_SECTIONS[0],
  { id: 'setup', label: 'Настройка', panelId: 'push-run-rail-panel-setup' },
  RUN_SUMMARY_RAIL_SECTIONS[1],
] as const;

type RunSummaryRailSection = (typeof RUN_DRAFT_RAIL_SECTIONS)[number]['id'];

const handleRunSummaryRailTabKeyDown = (
  event: React.KeyboardEvent<HTMLButtonElement>,
  onChange: (section: RunSummaryRailSection) => void,
) => {
  const tabs = Array.from(
    event.currentTarget.parentElement?.querySelectorAll<HTMLButtonElement>('[role="tab"]') ?? [],
  );
  const currentIndex = tabs.indexOf(event.currentTarget);
  if (currentIndex < 0 || tabs.length === 0) return;

  let nextIndex: number | null = null;
  if (event.key === 'ArrowRight' || event.key === 'ArrowDown') {
    nextIndex = (currentIndex + 1) % tabs.length;
  } else if (event.key === 'ArrowLeft' || event.key === 'ArrowUp') {
    nextIndex = (currentIndex - 1 + tabs.length) % tabs.length;
  } else if (event.key === 'Home') {
    nextIndex = 0;
  } else if (event.key === 'End') {
    nextIndex = tabs.length - 1;
  }

  if (nextIndex === null) return;
  event.preventDefault();
  const nextTab = tabs[nextIndex];
  nextTab.focus();
  const sectionId = nextTab.dataset.highlightId;
  if (sectionId) onChange(sectionId as RunSummaryRailSection);
};

export type SelectedRunTab =
  | 'overview'
  | 'sourceRows'
  | 'evaluatorResults'
  | 'allEvaluatorResults';

type RunSection = SelectedRunTab | 'score';

const SELECTED_RUN_TABS: readonly SelectedRunTab[] = [
  'overview',
  'sourceRows',
  'evaluatorResults',
  'allEvaluatorResults',
];

const RUN_SECTIONS: readonly RunSection[] = [
  ...SELECTED_RUN_TABS,
  'score',
];

export const runSectionId = (tab: RunSection): string => (
  `push-quality-section-${tab}`
);
export const RUN_SUMMARY_RAIL_STORAGE_KEY = 'push-quality-run-summary-rail-width-v1';

export const clampRunSummaryRailWidth = (
  width: number,
  maximumWidth: number,
  minimumWidth: number,
): number => (
  Math.min(
    Math.max(minimumWidth, maximumWidth),
    Math.max(minimumWidth, Math.round(width)),
  )
);
export const storedRunSummaryRailWidth = (
  defaultWidth: number,
  minimumWidth: number,
): number => {
  if (typeof window === 'undefined') return defaultWidth;
  const stored = Number.parseInt(
    window.localStorage.getItem(RUN_SUMMARY_RAIL_STORAGE_KEY) ?? '',
    10,
  );
  return Number.isFinite(stored) && stored >= minimumWidth
    ? stored
    : defaultWidth;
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

export const selectedRunTabFromLocation = (
  search: string,
): SelectedRunTab | null => {
  const section = explicitRunSectionFromLocation(search);
  if (!section) return null;
  return section === 'score' ? 'overview' : section;
};

type RunNavigationItem = {
  id: SelectedRunTab;
  label: string;
  panelId: string;
};

type UsePushQualityRunReportNavigationOptions = {
  initialRunId?: string;
  run: PushEvaluationResponse | null;
  search: string;
  navigate: (path: string) => void;
  visibleProgress: VisibleRunProgress;
};

export const usePushQualityRunReportNavigation = ({
  initialRunId,
  run,
  search,
  navigate,
  visibleProgress,
}: UsePushQualityRunReportNavigationOptions) => {
  const requestedRunTab = useMemo(
    () => selectedRunTabFromLocation(search),
    [search],
  );
  const [selectedRunTab, setSelectedRunTab] = useState<SelectedRunTab>(
    initialRunId ? requestedRunTab ?? 'overview' : 'overview',
  );
  const selectedRunTabRef = useRef(selectedRunTab);
  const defaultRunTabAppliedRef = useRef<string | null>(null);
  const pendingRunTabScroll = useRef<SelectedRunTab | null>(null);
  const reportContentRef = useRef<HTMLDivElement>(null);

  const selectedRunTabs = useMemo(() => {
    const items: RunNavigationItem[] = [];
    const rowsAvailable = Boolean(
      run?.status === 'COMPLETED'
      || (run?.evaluationStarted && visibleProgress.processedRows > 0)
    );
    items.push({
      id: 'overview',
      label: 'Обзор',
      panelId: runSectionId('overview'),
    });
    if (rowsAvailable) {
      items.push(
        {
          id: 'sourceRows',
          label: 'Строки файла',
          panelId: runSectionId('sourceRows'),
        },
        {
          id: 'evaluatorResults',
          label: 'Проверки',
          panelId: runSectionId('evaluatorResults'),
        },
        {
          id: 'allEvaluatorResults',
          label: 'Все проверки',
          panelId: runSectionId('allEvaluatorResults'),
        },
      );
    }
    return items;
  }, [run?.evaluationStarted, run?.status, visibleProgress.processedRows]);

  const scrollCentralRunSectionIntoView = useCallback((
    tab: SelectedRunTab,
    behavior: ScrollBehavior = 'smooth',
  ): boolean => {
    const target = document.getElementById(runSectionId(tab));
    const report = reportContentRef.current;
    if (!target || !report?.contains(target)) return false;
    target.scrollIntoView?.({ behavior, block: 'start' });
    return true;
  }, []);

  useEffect(() => {
    setSelectedRunTab(
      initialRunId ? requestedRunTab ?? 'overview' : 'overview',
    );
  }, [initialRunId, requestedRunTab]);

  useEffect(() => {
    selectedRunTabRef.current = selectedRunTab;
  }, [selectedRunTab]);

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
    if (!selectedRunTabs.some(item => item.id === selectedRunTab)) {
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

  const selectBlockingEvaluator = useCallback((evaluatorCode: string) => {
    const targetRunId = initialRunId ?? run?.runId;
    if (!targetRunId) return;
    const parameters = new URLSearchParams(search);
    parameters.delete('view');
    const selectedResultEvaluators = parameters.getAll('resultsEvaluator');
    const isAlreadySelected = parameters.get('evaluatorCode') === evaluatorCode
      && parameters.get('checksEvaluator') === evaluatorCode
      && selectedResultEvaluators.length === 1
      && selectedResultEvaluators[0] === evaluatorCode
      && parameters.get('resultsEvaluatorMode') !== 'exclude';
    if (isAlreadySelected) {
      parameters.delete('evaluatorCode');
      parameters.delete('checksEvaluator');
      parameters.delete('resultsEvaluator');
      parameters.delete('resultsEvaluatorMode');
    } else {
      parameters.set('evaluatorCode', evaluatorCode);
      parameters.set('checksEvaluator', evaluatorCode);
      parameters.delete('resultsEvaluator');
      parameters.append('resultsEvaluator', evaluatorCode);
      parameters.delete('resultsEvaluatorMode');
    }
    const query = parameters.toString();
    const target = `/ai-agent-testing/push-quality/${encodeURIComponent(targetRunId)}${
      query ? `?${query}` : ''
    }#${runSectionId('sourceRows')}`;
    if (!initialRunId) {
      navigate(target);
      return;
    }
    selectRunTab('sourceRows', target);
  }, [initialRunId, navigate, run?.runId, search, selectRunTab]);

  useEffect(() => {
    if (!initialRunId || !run?.runId || !window.location.hash) return;
    const targetSection = explicitRunSectionFromLocation(window.location.search);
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
    if (!initialRunId) return undefined;
    const syncHashNavigation = () => {
      const nextSection = explicitRunSectionFromLocation(window.location.search)
        ?? selectedRunTabs[0]?.id
        ?? 'overview';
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
      window.requestAnimationFrame(() => scrollCentralRunSectionIntoView(nextTab));
    };
    window.addEventListener('hashchange', syncHashNavigation);
    return () => window.removeEventListener('hashchange', syncHashNavigation);
  }, [initialRunId, scrollCentralRunSectionIntoView, selectedRunTabs]);

  useEffect(() => {
    if (!initialRunId || !run?.runId) return undefined;
    const reportContent = reportContentRef.current;
    if (!reportContent) return undefined;

    let scrollRoot: HTMLElement | null = reportContent.parentElement;
    while (scrollRoot) {
      const overflowY = window.getComputedStyle(scrollRoot).overflowY;
      if (/(auto|scroll|overlay)/.test(overflowY)) break;
      scrollRoot = scrollRoot.parentElement;
    }

    const updateActiveSection = () => {
      const renderedSections = selectedRunTabs.flatMap(item => {
        const element = document.getElementById(item.panelId);
        return element && reportContent.contains(element)
          ? [{ rect: element.getBoundingClientRect(), tab: item.id }]
          : [];
      });
      if (!renderedSections.some(({ rect }) => rect.height > 0)) return;

      const scrollingElement = document.scrollingElement;
      const scrollTop = scrollRoot?.scrollTop ?? scrollingElement?.scrollTop ?? 0;
      const scrollHeight = scrollRoot?.scrollHeight ?? scrollingElement?.scrollHeight ?? 0;
      const clientHeight = scrollRoot?.clientHeight ?? scrollingElement?.clientHeight ?? window.innerHeight;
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
    scrollTarget.addEventListener('scrollend', releasePendingTabScroll, { passive: true });
    scrollTarget.addEventListener('wheel', releasePendingTabScroll, { passive: true });
    scrollTarget.addEventListener('touchstart', releasePendingTabScroll, { passive: true });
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

  return {
    requestedRunTab,
    selectedRunTab,
    selectedRunTabs,
    selectRunTab,
    selectBlockingEvaluator,
    reportContentRef,
  };
};

type PushRunSummaryRailProps = {
  run: PushEvaluationResponse;
  progress: VisibleRunProgress;
  selectedEvaluatorCode?: string;
  onEvaluatorSelect?: (evaluatorCode: string) => void;
  onSummaryChartsTargetChange?: (target: HTMLElement | null) => void;
};

type PushRunSummaryRailActions = {
  setupPanel: React.ReactNode;
  draftSchemaReady: boolean;
  rescoreAvailable: boolean;
  rescoreProfiles: PushAuditProfileOption[];
  rescoreProfilesLoading: boolean;
  rescoreProfilesError: boolean;
  selectedRescoreProfileKey: string;
  onRescoreProfileChange: (profileKey: string) => void;
  onRescore: () => void;
  rescorePending: boolean;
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

export const PushRunIntermediateOverview: React.FC<PushRunSummaryRailProps> = ({
  run,
  progress,
}) => {
  const titleId = `push-run-intermediate-title-${run.runId}`;
  const terminal = TERMINAL_STATUSES.has(run.status);
  const progressRatio = Math.max(0, Math.min(1, progress.progress));
  const progressPercent = Math.round(progressRatio * 100);
  const processedRows = progress.processedRows.toLocaleString('ru-RU');
  const totalRows = run.totalRows.toLocaleString('ru-RU');

  return (
    <section
      id={runSectionId('overview')}
      className={`${styles.card} ${styles.runIntermediateOverview}`}
      aria-labelledby={titleId}
      data-run-intermediate-overview="true"
    >
      <div className={styles.sectionHeading}>
        <div className={styles.runIntermediateHeading}>
          <div className={styles.runIntermediateTitleRow}>
            <h2 id={titleId}>Промежуточные итоги</h2>
          </div>
          <p>
            {terminal
              ? 'Показаны сохранённые результаты обработанной части файла.'
              : 'Расчёт обновляется по мере обработки строк; итоговые значения могут измениться.'}
          </p>
        </div>
      </div>
      <div className={styles.runIntermediateFacts}>
        <div className={styles.runIntermediateProgress}>
          <div className={styles.runIntermediateProgressLabel}>
            <span>Обработано строк</span>
            <span className={styles.runIntermediateProgressValue}>
              <strong>{processedRows}</strong>
              <span>из {totalRows}</span>
              <strong>{progressPercent}%</strong>
            </span>
          </div>
          <PushProgressBar
            value={progressRatio}
            aria-label="Прогресс промежуточных итогов"
            aria-valuetext={`${processedRows} из ${totalRows} строк обработано, ${progressPercent}%`}
          />
        </div>
      </div>
    </section>
  );
};

export const PushRunSummaryRail: React.FC<
  PushRunSummaryRailProps & PushRunSummaryRailActions
> = ({
  run,
  progress,
  setupPanel,
  draftSchemaReady,
  selectedEvaluatorCode,
  onEvaluatorSelect,
  onSummaryChartsTargetChange,
}) => {
  const [railSection, setRailSection] = useState<RunSummaryRailSection>(
    run.evaluationStarted ? 'summary' : 'setup',
  );
  const railSections = run.evaluationStarted
    ? RUN_SUMMARY_RAIL_SECTIONS
    : RUN_DRAFT_RAIL_SECTIONS;
  const railRef = useRef<HTMLElement>(null);
  const selectRailSection = useCallback((section: RunSummaryRailSection) => {
    setRailSection(section);
    if (railRef.current) railRef.current.scrollTop = 0;
  }, []);
  const {
    score,
    progressRatio,
    progressPercent,
    finalScoreAvailable,
    intermediateResultAvailable,
    scoreHeading,
    verdict,
    verdictTone,
  } = pushRunResultSummary(run, progress);
  useEffect(() => {
    setRailSection(run.evaluationStarted ? 'summary' : 'setup');
  }, [run.runId, run.evaluationStarted]);

  useEffect(() => {
    const showScoreFromHash = () => {
      if (window.location.hash === `#${runSectionId('score')}`) {
        setRailSection('summary');
      }
    };
    window.addEventListener('hashchange', showScoreFromHash);
    return () => window.removeEventListener('hashchange', showScoreFromHash);
  }, []);

  useEffect(() => {
    if (railSection !== 'summary'
      || window.location.hash !== `#${runSectionId('score')}`) return undefined;
    const frame = window.requestAnimationFrame(() => {
      document.getElementById(runSectionId('score'))?.scrollIntoView?.({
        behavior: 'smooth',
        block: 'start',
      });
    });
    return () => window.cancelAnimationFrame(frame);
  }, [railSection]);

  return (
    <aside
      ref={railRef}
      className={styles.runSummaryRail}
      aria-label="Сводка аудита"
      data-summary-rail="true"
    >
      <SectionNavigation
        activeItemId={railSection}
        ariaLabel="Навигация правой области аудита"
        className={styles.runSummaryNavigation}
        contentRole="tablist"
        indicatorCacheKey={`push-run-rail-navigation-${run.runId}`}
        mobileNavigation={(
          <PushSelect
            value={railSection}
            options={railSections.map(item => ({
              value: item.id,
              label: item.label,
            }))}
            aria-label="Навигация правой области аудита"
            onChange={(_, data) => selectRailSection(data.value as RunSummaryRailSection)}
          />
        )}
      >
        {railSections.map(item => {
          const selected = railSection === item.id;
          return (
            <button
              key={item.id}
              id={`push-run-rail-tab-${item.id}`}
              type="button"
              role="tab"
              aria-controls={item.panelId}
              aria-selected={selected}
              data-highlight-id={item.id}
              data-state={selected ? 'active' : 'inactive'}
              tabIndex={selected ? 0 : -1}
              onClick={() => selectRailSection(item.id)}
              onKeyDown={event => handleRunSummaryRailTabKeyDown(event, selectRailSection)}
            >
              {item.label}
            </button>
          );
        })}
      </SectionNavigation>
      <div
          id="push-run-rail-panel-summary"
          className={styles.runSummaryPanel}
          role="tabpanel"
          aria-labelledby="push-run-rail-tab-summary"
          hidden={railSection !== 'summary'}
        >
      <section
        className={styles.runSummaryScore}
        aria-label={run.evaluationStarted ? 'Итог аудита' : 'Состояние оценки'}
        data-score-tone={run.evaluationStarted ? pushScoreTone(run.totalScore) : 'neutral'}
      >
        {run.evaluationStarted ? (
          <>
            {(finalScoreAvailable || intermediateResultAvailable) && (
              <PushText
                className={styles.runSummaryScoreHeading}
                size={200}
                weight="semibold"
              >
                {scoreHeading}
              </PushText>
            )}
            {(finalScoreAvailable || (intermediateResultAvailable && run.totalScore != null)) && (
              <div className={styles.runSummaryScoreValue}>
                <strong>{score}</strong>
                <small>из 100</small>
              </div>
            )}
            <PushStatusBadge tone={verdictTone}>
              {verdict}
            </PushStatusBadge>
            {run.timeline.length > 0 && (
              <details className={styles.runSummaryHistory}>
                <summary>История состояний · {run.timeline.length}</summary>
                <ol>
                  {run.timeline.map(transition => (
                    <li key={transition.sequenceNumber}>
                      <span>
                        {transition.reasonCode === 'EVALUATION_COMPLETED'
                          ? 'Аудит завершён'
                          : pushMachineValueLabel(transition.newStatus)}
                      </span>
                      <time dateTime={transition.occurredAt}>
                        {formatPushDateTime(transition.occurredAt)}
                      </time>
                    </li>
                  ))}
                </ol>
              </details>
            )}
          </>
        ) : (
          <>
            <PushText
              className={styles.runSummaryScoreHeading}
              size={200}
              weight="semibold"
            >
              Итоговая оценка
            </PushText>
            <PushStatusBadge tone="neutral">Не запущен</PushStatusBadge>
            <p className={styles.runDraftRailState}>
              Появится после запуска аудита.
            </p>
          </>
        )}
      </section>

      <section
        className={styles.runSummarySection}
        aria-label={run.evaluationStarted ? 'Прогресс обработки строк' : 'Метаданные файла'}
        data-run-progress-summary={run.evaluationStarted ? 'true' : undefined}
      >
        {run.evaluationStarted ? (
          <div className={styles.runIntermediateFacts}>
            <dl className={styles.runSummaryMetadata}>
              <div>
                <dt>Версия решения</dt>
                <dd>{run.decisionVersion}</dd>
              </div>
            </dl>
            {progress.processedRows > 0 ? (
              <>
                <div className={styles.runIntermediateProgress}>
                  <div className={styles.runIntermediateProgressLabel}>
                    <span>Проверено строк</span>
                    <span className={styles.runIntermediateProgressValue}>
                      <span>
                        {progress.processedRows.toLocaleString('ru-RU')} из{' '}
                        {run.totalRows.toLocaleString('ru-RU')} строк обработано
                      </span>
                      <strong>{progressPercent}%</strong>
                    </span>
                  </div>
                  <PushProgressBar
                    value={progressRatio}
                    aria-label={finalScoreAvailable
                      ? 'Проверено строк'
                      : 'Прогресс промежуточного результата'}
                    aria-valuetext={`${progress.processedRows.toLocaleString('ru-RU')} из ${run.totalRows.toLocaleString('ru-RU')}, ${progressPercent}%`}
                  />
                </div>
                {(run.partialFailure || run.partialFailureCount > 0) && (
                  <>
                    <div className={styles.runIntermediateProgress}>
                      <div className={styles.runIntermediateProgressLabel}>
                        <span>Строк с ошибками</span>
                        <strong>
                          {run.partialFailureCount.toLocaleString('ru-RU')} из{' '}
                          {run.totalRows.toLocaleString('ru-RU')}
                        </strong>
                      </div>
                      <PushProgressBar
                        value={run.totalRows > 0
                          ? run.partialFailureCount / run.totalRows
                          : 0}
                        aria-label="Доля строк с ошибками"
                        aria-valuetext={`${run.partialFailureCount.toLocaleString('ru-RU')} из ${run.totalRows.toLocaleString('ru-RU')}`}
                      />
                    </div>
                    <div className={styles.runDraftRailState}>
                      <p>
                        Представление метрик: показатели относятся к завершённой части проверок.
                      </p>
                      <p>
                        Исполнение проверок: часть строк имеет неполный результат.
                      </p>
                    </div>
                  </>
                )}
              </>
            ) : (
              <p className={styles.runDraftRailState}>
                Оценка появится после обработки первых строк
              </p>
            )}
          </div>
        ) : (
          <>
            <PushText as="h3" weight="semibold">Метаданные файла</PushText>
            <dl className={styles.runSummaryMetadata}>
              <div>
                <dt>Файл</dt>
                <dd title={run.sourceFilename ?? undefined}>
                  {run.sourceFilename?.trim() || 'Не указано'}
                </dd>
              </div>
              <div>
                <dt>Загружен</dt>
                <dd>{formatPushDateTime(run.uploadedAt)}</dd>
              </div>
              <div>
                <dt>Строк</dt>
                <dd>{run.preflight.totalRows.toLocaleString('ru-RU')}</dd>
              </div>
              <div>
                <dt>Кодировка</dt>
                <dd>{run.preflight.encoding || '—'}</dd>
              </div>
              <div>
                <dt>Разделитель</dt>
                <dd>{run.preflight.delimiter === ',' ? 'Запятая' : run.preflight.delimiter || '—'}</dd>
              </div>
              <div>
                <dt>SHA-256</dt>
                <dd title={run.sourceSha256}>
                  <code>{run.sourceSha256.slice(0, 12)}…</code>
                </dd>
              </div>
              <div>
                <dt>Источник</dt>
                <dd>{pushMachineValueLabel(run.sourceState)}</dd>
              </div>
              <div>
                <dt>Колонки push</dt>
                <dd>{draftSchemaReady ? 'Сопоставлены' : 'Требуют настройки'}</dd>
              </div>
            </dl>
          </>
        )}
      </section>

      {run.evaluationStarted && run.status === 'COMPLETED' && run.totalScore != null && (
        <PushScoreGroupHexagon
          runId={run.runId}
          targetSectionId={runSectionId('evaluatorResults')}
        />
      )}

      {run.evaluationStarted && run.status === 'COMPLETED' && run.totalScore != null && (
        <PushScoreExplanation
          runId={run.runId}
          sectionId={runSectionId('score')}
          variant="rail"
        />
      )}
      {run.evaluationStarted && run.status === 'COMPLETED' && (
        <section
          className={styles.runSummarySection}
          aria-label="Распределения и состав"
        >
          <PushText as="h3" weight="semibold">Распределения и состав</PushText>
          <div ref={onSummaryChartsTargetChange} />
        </section>
      )}
      </div>
      {!run.evaluationStarted && (
        <div
          id="push-run-rail-panel-setup"
          className={styles.runSummaryPanel}
          role="tabpanel"
          aria-labelledby="push-run-rail-tab-setup"
          hidden={railSection !== 'setup'}
        >
          {setupPanel}
        </div>
      )}
      <div
          id="push-run-rail-panel-evidence"
          className={styles.runSummaryPanel}
          role="tabpanel"
          aria-labelledby="push-run-rail-tab-evidence"
          hidden={railSection !== 'evidence'}
        >
      {run.evaluationStarted ? (
        <>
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
            </dl>
          </section>
          {run.evaluatorPlan && (
            <section
              className={styles.runSummarySection}
              aria-label="Зафиксированный конфигурируемый план проверки"
            >
              <PushText as="h3" weight="semibold">Конфигурируемый план</PushText>
              <dl className={styles.runSummaryMetadata}>
                <div>
                  <dt>Профиль</dt>
                  <dd>
                    <a href={`/ai-agent-testing/push-quality/profiles/${encodeURIComponent(run.evaluatorPlan.profileFamilyId)}?projectId=${encodeURIComponent(run.projectId)}&version=${run.evaluatorPlan.profileVersion}`}>
                      Версия {run.evaluatorPlan.profileVersion}
                    </a>
                  </dd>
                </div>
                <div>
                  <dt>Публикация</dt>
                  <dd><code>{run.evaluatorPlan.publicationVersion}</code></dd>
                </div>
                <div>
                  <dt>План</dt>
                  <dd>
                    <code title={run.evaluatorPlan.executionPlanDigest}>
                      {run.evaluatorPlan.executionPlanDigest.slice(0, 12)}…
                    </code>
                  </dd>
                </div>
              </dl>
            </section>
          )}
          <PushRunTopBlockingChecks
            runId={run.runId}
            live={LIVE_CHECKPOINT_STATUSES.has(run.status)}
            active={railSection === 'evidence'}
            selectedEvaluatorCode={selectedEvaluatorCode}
            onEvaluatorSelect={onEvaluatorSelect}
          />
        </>
      ) : (
        <>
          <section className={styles.runSummarySection} aria-label="Доказательства оценки">
            <p className={styles.runDraftRailState}>
              Доказательства появятся после запуска аудита.
            </p>
          </section>
        </>
      )}
      </div>

    </aside>
  );
};

const PushProvisionalRunSummaryRail: React.FC<{
  setupPanel: React.ReactNode;
}> = ({ setupPanel }) => {
  const [railSection, setRailSection] = useState<RunSummaryRailSection>('setup');
  const railRef = useRef<HTMLElement>(null);
  const selectRailSection = useCallback((section: RunSummaryRailSection) => {
    setRailSection(section);
    if (railRef.current) railRef.current.scrollTop = 0;
  }, []);

  return (
    <aside
      ref={railRef}
      className={styles.runSummaryRail}
      aria-label="Сводка аудита"
      data-summary-rail="true"
      data-provisional-summary-rail="true"
    >
      <SectionNavigation
        activeItemId={railSection}
        ariaLabel="Навигация правой области аудита"
        className={styles.runSummaryNavigation}
        contentRole="tablist"
        indicatorCacheKey="push-run-rail-navigation-new-audit"
        mobileNavigation={(
          <PushSelect
            value={railSection}
            options={RUN_DRAFT_RAIL_SECTIONS.map(item => ({
              value: item.id,
              label: item.label,
            }))}
            aria-label="Навигация правой области аудита"
            onChange={(_, data) => selectRailSection(
              data.value as RunSummaryRailSection,
            )}
          />
        )}
      >
        {RUN_DRAFT_RAIL_SECTIONS.map(item => {
          const selected = railSection === item.id;
          return (
            <button
              key={item.id}
              id={`push-run-rail-tab-${item.id}`}
              type="button"
              role="tab"
              aria-controls={item.panelId}
              aria-selected={selected}
              data-highlight-id={item.id}
              data-state={selected ? 'active' : 'inactive'}
              tabIndex={selected ? 0 : -1}
              onClick={() => selectRailSection(item.id)}
              onKeyDown={event => handleRunSummaryRailTabKeyDown(
                event,
                selectRailSection,
              )}
            >
              {item.label}
            </button>
          );
        })}
      </SectionNavigation>
      <div
        id="push-run-rail-panel-summary"
        className={styles.runSummaryPanel}
        role="tabpanel"
        aria-labelledby="push-run-rail-tab-summary"
        hidden={railSection !== 'summary'}
      >
        <section className={styles.runSummaryScore}>
          <PushText
            className={styles.runSummaryScoreHeading}
            size={200}
            weight="semibold"
          >
            Сводка файла
          </PushText>
          <p className={styles.runDraftRailState}>
            После выбора файла появятся его свойства и предпросмотр.
          </p>
        </section>
      </div>
      <div
        id="push-run-rail-panel-setup"
        className={styles.runSummaryPanel}
        role="tabpanel"
        aria-labelledby="push-run-rail-tab-setup"
        hidden={railSection !== 'setup'}
      >
        {setupPanel}
      </div>
      <div
        id="push-run-rail-panel-evidence"
        className={styles.runSummaryPanel}
        role="tabpanel"
        aria-labelledby="push-run-rail-tab-evidence"
        hidden={railSection !== 'evidence'}
      >
        <section className={styles.runSummarySection}>
          <p className={styles.runDraftRailState}>
            Доказательства появятся после запуска аудита.
          </p>
        </section>
      </div>
    </aside>
  );
};

type PushQualityRunReportProps = {
  children?: React.ReactNode;
  provisional?: boolean;
  setupPanel: React.ReactNode;
  draftSchemaReady: boolean;
  run: PushEvaluationResponse | null;
  initialRunId?: string;
  progress: VisibleRunProgress;
  reportContentRef: React.RefObject<HTMLDivElement>;
  sourceRowFilters: PushQualitySourceRowsFilterState;
  checksFilters: PushQualityChecksFilterState;
  resultsFilters: PushQualityResultsFilterState;
  sourceFilterErrors: readonly PushQualityTableFilterError[];
  checksFilterErrors: readonly PushQualityTableFilterError[];
  resultsFilterErrors: readonly PushQualityTableFilterError[];
  summaryChartsTarget: HTMLElement | null;
  summaryRailResizeHandle?: React.ReactNode;
  rescoreAvailable: boolean;
  rescoreProfiles: PushAuditProfileOption[];
  rescoreProfilesLoading: boolean;
  rescoreProfilesError: boolean;
  selectedRescoreProfileKey: string;
  onRescoreProfileChange: (profileKey: string) => void;
  onRescore: () => void;
  rescorePending: boolean;
  onSourceRowsFiltersChange: (filters: PushQualitySourceRowsFilterState) => void;
  onChecksFiltersChange: (filters: PushQualityChecksFilterState) => void;
  onResultsFiltersChange: (filters: PushQualityResultsFilterState) => void;
  onSelectRunTab: (
    tab: SelectedRunTab,
    navigationTarget?: string,
  ) => void;
  onSelectBlockingEvaluator: (evaluatorCode: string) => void;
  onSummaryChartsTargetChange: (target: HTMLElement | null) => void;
};

export const PushQualityRunReport: React.FC<PushQualityRunReportProps> = ({
  children,
  provisional = false,
  setupPanel,
  draftSchemaReady,
  run,
  initialRunId,
  progress,
  reportContentRef,
  sourceRowFilters,
  checksFilters,
  resultsFilters,
  sourceFilterErrors,
  checksFilterErrors,
  resultsFilterErrors,
  summaryChartsTarget,
  summaryRailResizeHandle,
  rescoreAvailable,
  rescoreProfiles,
  rescoreProfilesLoading,
  rescoreProfilesError,
  selectedRescoreProfileKey,
  onRescoreProfileChange,
  onRescore,
  rescorePending,
  onSourceRowsFiltersChange,
  onChecksFiltersChange,
  onResultsFiltersChange,
  onSelectRunTab,
  onSelectBlockingEvaluator,
  onSummaryChartsTargetChange,
}) => (
  <>
    <div
      ref={reportContentRef}
      data-run-report-content="true"
      className={styles.runReportContent}
    >
      {children}
      {run?.evaluationStarted
        && run.status !== 'COMPLETED'
        && initialRunId && (
          <PushRunIntermediateOverview run={run} progress={progress} />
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
              filters={sourceRowFilters}
              onFiltersChange={onSourceRowsFiltersChange}
              checksFilterState={checksFilters}
              onChecksFilterStateChange={onChecksFiltersChange}
              resultsFilterState={resultsFilters}
              onResultsFilterStateChange={onResultsFiltersChange}
              sourceFilterErrors={sourceFilterErrors}
              checksFilterErrors={checksFilterErrors}
              resultsFilterErrors={resultsFilterErrors}
              evaluatorResultsSectionId={runSectionId('evaluatorResults')}
              allEvaluatorResultsSectionId={runSectionId('allEvaluatorResults')}
            />
          </section>
        )}
      {run?.evaluationStarted
        && !TERMINAL_STATUSES.has(run.status)
        && !initialRunId && (
          <PushSourceRowsTable
            runId={run.runId}
            live
            sourceState={run.sourceState}
            expectedTotalChecks={run.evaluatorPlan?.bindings.length}
            filters={sourceRowFilters}
            onFiltersChange={onSourceRowsFiltersChange}
            checksFilterState={checksFilters}
            onChecksFilterStateChange={onChecksFiltersChange}
            resultsFilterState={resultsFilters}
            onResultsFilterStateChange={onResultsFiltersChange}
            sourceFilterErrors={sourceFilterErrors}
            checksFilterErrors={checksFilterErrors}
            resultsFilterErrors={resultsFilterErrors}
            evaluatorResultsSectionId={runSectionId('evaluatorResults')}
            allEvaluatorResultsSectionId={runSectionId('allEvaluatorResults')}
          />
        )}
      {run?.status === 'COMPLETED' && !initialRunId && (
        <PushMetricDashboard
          runId={run.runId}
          summaryChartsTarget={summaryChartsTarget}
          sourceState={run.sourceState}
          expectedTotalChecks={run.evaluatorPlan?.bindings.length}
          partialFailure={run.partialFailure}
          partialFailureCount={run.partialFailureCount}
        />
      )}
      {run?.status === 'COMPLETED' && initialRunId && (
        <PushMetricDashboard
          runId={run.runId}
          summaryChartsTarget={summaryChartsTarget}
          sourceState={run.sourceState}
          expectedTotalChecks={run.evaluatorPlan?.bindings.length}
          partialFailure={run.partialFailure}
          partialFailureCount={run.partialFailureCount}
          view="unified"
          onOpenFindings={target => onSelectRunTab('sourceRows', target)}
          sourceRowsSectionId={runSectionId('sourceRows')}
          evaluatorResultsSectionId={runSectionId('evaluatorResults')}
          allEvaluatorResultsSectionId={runSectionId('allEvaluatorResults')}
          overviewSectionId={runSectionId('overview')}
          sourceRowFilters={sourceRowFilters}
          onSourceRowFiltersChange={onSourceRowsFiltersChange}
          checksFilterState={checksFilters}
          onChecksFilterStateChange={onChecksFiltersChange}
          resultsFilterState={resultsFilters}
          onResultsFilterStateChange={onResultsFiltersChange}
          sourceFilterErrors={sourceFilterErrors}
          checksFilterErrors={checksFilterErrors}
          resultsFilterErrors={resultsFilterErrors}
        />
      )}
      {run?.status === 'COMPLETED' && !initialRunId && (
        <PushRunComparison
          projectId={run.projectId}
          candidateRunId={run.runId}
        />
      )}
    </div>
    {provisional && !run && (
      <>
        {summaryRailResizeHandle}
        <PushProvisionalRunSummaryRail setupPanel={setupPanel} />
      </>
    )}
    {initialRunId && run && (
      <>
        {summaryRailResizeHandle}
        <PushRunSummaryRail
          run={run}
          setupPanel={setupPanel}
          draftSchemaReady={draftSchemaReady}
          onSummaryChartsTargetChange={onSummaryChartsTargetChange}
          progress={progress}
          selectedEvaluatorCode={sourceRowFilters.evaluatorCode}
          onEvaluatorSelect={onSelectBlockingEvaluator}
          rescoreAvailable={rescoreAvailable}
          rescoreProfiles={rescoreProfiles}
          rescoreProfilesLoading={rescoreProfilesLoading}
          rescoreProfilesError={rescoreProfilesError}
          selectedRescoreProfileKey={selectedRescoreProfileKey}
          onRescoreProfileChange={onRescoreProfileChange}
          onRescore={onRescore}
          rescorePending={rescorePending}
        />
      </>
    )}
  </>
);
