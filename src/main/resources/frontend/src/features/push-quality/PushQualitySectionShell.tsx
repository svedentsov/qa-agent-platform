import {
  useMutation,
  useQueryClient,
} from '@tanstack/react-query';
import toast from 'react-hot-toast';
import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type ReactNode,
  type WheelEvent as ReactWheelEvent,
} from 'react';
import {
  SectionHeader,
  SidebarLayoutShell,
  SidebarToggleButton,
} from '../../components/containers';
import { OptionMenuPanel } from '../../components/option-menu';
import { Popover } from '../../components/Popover';
import tooltipStyles from '../../components/shared/tooltip.module.css';
import { Tooltip } from '../../components/Tooltip';
import {
  SectionNavigation,
  ToggleGroup,
  type ToggleOption,
} from '../../components/toggle-group';
import { useRouter } from '../../hooks/useRouter';
import * as testCaseApi from '../tms/api/testCaseApi';
import { ProjectListSidebar } from '../tms/components/ProjectListSidebar';
import { ProjectPanel } from '../tms/components/ProjectPanel';
import type { TestCaseProject } from '../tms/types';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
import {
  PushSelect,
  PushSemanticButton,
} from './PushQualityPlatformUi';
import { pushQualityKeys } from './pushQualityQueryKeys';
import styles from './PushQualitySectionShell.module.css';

export type PushQualitySection =
  | 'audits'
  | 'datasets'
  | 'profiles'
  | 'evaluators'
  | 'references'
  | 'dictionaries'
  | 'personalization'
  | 'operations'
  | 'control-room'
  | 'investigation'
  | 'calendar'
  | 'dynamics'
  | 'regressions'
  | 'efficiency'
  | 'stability'
  | 'transitions'
  | 'health'
  | 'coverage'
  | 'matrix'
  | 'related-issues'
  | 'overview';

export interface PushQualitySectionShellProps {
  activeSection: PushQualitySection;
  layout?: 'standard' | 'detail-first';
  defaultProjectListVisible?: boolean;
  title?: ReactNode;
  projectId: string;
  onProjectChange: (projectId: string) => void;
  actions?: ReactNode;
  navigationActions?: ReactNode;
  hideSectionNavigation?: boolean;
  contextNavigation?: {
    kind?: 'tabs' | 'anchors';
    ariaLabel: string;
    selectedValue: string;
    items: Array<{
      id: string;
      label: string;
      panelId: string;
    }>;
    onSelect: (id: string) => void;
  };
  children: ReactNode;
  contentClassName?: string;
  breadcrumbFileName?: string | null;
  breadcrumbFileHref?: string | null;
  breadcrumbTitleMeta?: string | null;
  breadcrumbTitleTooltip?: ReactNode;
  breadcrumbTitleAction?: {
    ariaLabel: string;
    onClick: () => void;
  };
  breadcrumbTitleMetaAction?: {
    ariaLabel: string;
    expanded: boolean;
    onClick: () => void;
  };
}

const SECTION_OPTIONS: Array<{
  id: PushQualitySection;
  label: string;
}> = [
  { id: 'overview', label: 'Обзор' },
  { id: 'control-room', label: 'Диспетчерская' },
  { id: 'investigation', label: 'Исследование' },
  { id: 'calendar', label: 'Календарь качества' },
  { id: 'dynamics', label: 'Динамика групп' },
  { id: 'regressions', label: 'Регрессии' },
  { id: 'efficiency', label: 'Эффективность' },
  { id: 'stability', label: 'Стабильность' },
  { id: 'transitions', label: 'Переходы качества' },
  { id: 'health', label: 'Здоровье проверок' },
  { id: 'coverage', label: 'Доверие к score' },
  { id: 'matrix', label: 'Матрица проверок' },
  { id: 'related-issues', label: 'Связанные проблемы' },
  { id: 'audits', label: 'Аудиты' },
  { id: 'profiles', label: 'Профили проверки' },
  { id: 'evaluators', label: 'Проверки' },
  { id: 'dictionaries', label: 'Справочники' },
  { id: 'datasets', label: 'Датасеты' },
  { id: 'references', label: 'Источники истины' },
  { id: 'personalization', label: 'Персонализация' },
];

const OVERVIEW_MENU_SECTION_IDS = [
  'control-room',
  'investigation',
  'calendar',
  'dynamics',
  'regressions',
  'efficiency',
  'stability',
  'transitions',
  'health',
  'coverage',
  'matrix',
  'related-issues',
] as const satisfies readonly PushQualitySection[];

const OVERVIEW_MENU_SECTION_SET = new Set<PushQualitySection>(
  OVERVIEW_MENU_SECTION_IDS,
);

const OVERVIEW_DESTINATION_SECTION_SET = new Set<PushQualitySection>([
  'overview',
  ...OVERVIEW_MENU_SECTION_IDS,
]);

const OVERVIEW_MENU_OPTIONS = SECTION_OPTIONS.filter(option => (
  OVERVIEW_DESTINATION_SECTION_SET.has(option.id)
));

const PRIMARY_SECTION_OPTIONS = SECTION_OPTIONS.filter(option => (
  !OVERVIEW_MENU_SECTION_SET.has(option.id)
));

const LEGACY_OPERATIONS_OPTION: ToggleOption = {
  id: 'operations',
  label: 'Метрики',
};

const ROOT_BREADCRUMB_LABEL = 'Аудит push-контента';

export const PUSH_QUALITY_PROJECT_LIST_PERSISTENCE_KEY =
  'push-quality-project-list';
export const PUSH_QUALITY_PROJECT_LIST_DEFAULT_VISIBLE = true;
export const PUSH_QUALITY_OVERVIEW_SECTION_PERSISTENCE_KEY =
  'push-quality-overview-section';

const isOverviewDestinationSection = (
  section: PushQualitySection,
): boolean => OVERVIEW_DESTINATION_SECTION_SET.has(section);

const overviewSectionPersistenceKey = (projectId: string): string => (
  `${PUSH_QUALITY_OVERVIEW_SECTION_PERSISTENCE_KEY}:${projectId || 'all-projects'}`
);

const readOverviewSectionPreference = (
  projectId: string,
): PushQualitySection => {
  if (typeof window === 'undefined') return 'overview';
  try {
    const storedSection = window.localStorage.getItem(
      overviewSectionPersistenceKey(projectId),
    );
    if (
      storedSection
      && isPushQualitySection(storedSection)
      && isOverviewDestinationSection(storedSection)
    ) {
      return storedSection;
    }
  } catch {
    // Navigation remains usable when browser storage is unavailable.
  }
  return 'overview';
};

const persistOverviewSectionPreference = (
  projectId: string,
  section: PushQualitySection,
): void => {
  if (typeof window === 'undefined') return;
  try {
    window.localStorage.setItem(
      overviewSectionPersistenceKey(projectId),
      section,
    );
  } catch {
    // Navigation remains usable when browser storage is unavailable.
  }
};

const SECTION_ROUTES: Record<PushQualitySection, string> = {
  audits: '/ai-agent-testing/push-quality/audits',
  profiles: '/ai-agent-testing/push-quality/profiles',
  evaluators: '/ai-agent-testing/push-quality/evaluators',
  datasets: '/ai-agent-testing/push-quality/datasets',
  references: '/ai-agent-testing/push-quality/references',
  dictionaries: '/ai-agent-testing/push-quality/dictionaries',
  personalization: '/ai-agent-testing/push-quality/personalization',
  operations: '/ai-agent-testing/push-quality/operations',
  'control-room': '/ai-agent-testing/push-quality/control-room',
  investigation: '/ai-agent-testing/push-quality/investigation',
  calendar: '/ai-agent-testing/push-quality/calendar',
  dynamics: '/ai-agent-testing/push-quality/dynamics',
  regressions: '/ai-agent-testing/push-quality/regressions',
  efficiency: '/ai-agent-testing/push-quality/efficiency',
  stability: '/ai-agent-testing/push-quality/stability',
  transitions: '/ai-agent-testing/push-quality/transitions',
  health: '/ai-agent-testing/push-quality/health',
  coverage: '/ai-agent-testing/push-quality/coverage',
  matrix: '/ai-agent-testing/push-quality/check-matrix',
  'related-issues': '/ai-agent-testing/push-quality/related-issues',
  overview: '/ai-agent-testing/push-quality',
};

const isPushQualitySection = (
  value: string,
): value is PushQualitySection => value in SECTION_ROUTES;

const ALL_PROJECTS_SECTIONS = new Set<PushQualitySection>([
  'audits',
  'overview',
]);

const supportsAllProjects = (section: PushQualitySection): boolean => (
  ALL_PROJECTS_SECTIONS.has(section)
);

export const removeOrphanedRechartsMeasurement = (
  routeBody: HTMLElement | null,
): void => {
  if (!routeBody || routeBody.querySelector('.recharts-wrapper')) return;
  document.getElementById('recharts_measurement_span')?.remove();
};

const sectionFromPathname = (
  pathname: string | null,
): PushQualitySection | null => {
  if (!pathname) return null;
  const root = '/ai-agent-testing/push-quality';
  if (pathname === root || pathname === `${root}/overview`) return 'overview';
  if (pathname === `${root}/templates`
    || pathname.startsWith(`${root}/evaluators`)) return 'evaluators';
  for (const section of [
    'audits',
    'profiles',
    'datasets',
    'references',
    'dictionaries',
    'personalization',
    'operations',
    'control-room',
    'investigation',
    'calendar',
    'dynamics',
    'regressions',
    'efficiency',
    'stability',
    'transitions',
    'health',
    'coverage',
    'check-matrix',
    'related-issues',
  ] as const) {
    if (pathname === `${root}/${section}`
      || pathname.startsWith(`${root}/${section}/`)) {
      return section === 'check-matrix' ? 'matrix' : section;
    }
  }
  return pathname.startsWith(`${root}/`) ? 'audits' : null;
};

const sectionHref = (
  section: PushQualitySection,
  projectId: string,
  currentSearch = '',
  allProjects = false,
): string => {
  const route = SECTION_ROUTES[section];
  const nextSearch = new URLSearchParams();
  if (allProjects && supportsAllProjects(section)) {
    nextSearch.set('scope', 'all');
  } else if (projectId) {
    nextSearch.set('projectId', projectId);
  }
  if (section === 'operations'
    || section === 'overview'
    || section === 'control-room'
    || section === 'investigation'
    || section === 'calendar'
    || section === 'dynamics'
    || section === 'regressions'
    || section === 'efficiency'
    || section === 'stability'
    || section === 'transitions'
    || section === 'health'
    || section === 'coverage'
    || section === 'matrix'
    || section === 'related-issues') {
    const currentParameters = new URLSearchParams(currentSearch);
    ['windowDays', 'compare', 'granularity', 'model', 'runScope', 'metric'].forEach((key) => {
      const value = currentParameters.get(key);
      if (value) nextSearch.set(key, value);
    });
    if (section === 'transitions') {
      ['baseline', 'candidate', 'mode'].forEach((key) => {
        const value = currentParameters.get(key);
        if (value) nextSearch.set(key, value);
      });
    }
  }

  const query = nextSearch.toString();
  return query ? `${route}?${query}` : route;
};

export const PushQualitySectionShell = ({
  activeSection,
  layout = 'standard',
  defaultProjectListVisible = PUSH_QUALITY_PROJECT_LIST_DEFAULT_VISIBLE,
  title = ROOT_BREADCRUMB_LABEL,
  projectId,
  onProjectChange,
  actions,
  navigationActions,
  hideSectionNavigation = false,
  contextNavigation,
  children,
  contentClassName = '',
  breadcrumbFileName,
  breadcrumbFileHref,
  breadcrumbTitleMeta,
  breadcrumbTitleTooltip,
  breadcrumbTitleAction,
  breadcrumbTitleMetaAction,
}: PushQualitySectionShellProps) => {
  const {
    navigate,
    pathname,
    search,
    isNavigationPending,
  } = useRouter();
  const queryClient = useQueryClient();
  const sectionBodyRef = useRef<HTMLDivElement>(null);
  const overviewMenuTriggerRef = useRef<HTMLAnchorElement>(null);
  const [isOverviewMenuOpen, setIsOverviewMenuOpen] = useState(false);
  const [preferredOverviewSection, setPreferredOverviewSection] =
    useState<PushQualitySection>(() => (
      isOverviewDestinationSection(activeSection)
        ? activeSection
        : readOverviewSectionPreference(projectId)
    ));
  const [editingProject, setEditingProject] = useState<TestCaseProject | null>(null);
  const allProjectsScope = supportsAllProjects(activeSection)
    && new URLSearchParams(search).get('scope') === 'all';

  const handleSectionNavigationWheel = useCallback((event: ReactWheelEvent<HTMLDivElement>) => {
    if (
      event.ctrlKey
      || event.metaKey
      || event.deltaY === 0
      || Math.abs(event.deltaX) > Math.abs(event.deltaY)
    ) return;

    const routeBody = sectionBodyRef.current;
    if (!routeBody) return;
    const normalizedDelta = event.deltaMode === 1
      ? event.deltaY * 16
      : event.deltaMode === 2
        ? event.deltaY * routeBody.clientHeight
        : event.deltaY;
    const scrollHost = Array.from(routeBody.querySelectorAll<HTMLElement>(
      '[data-push-quality-scroll-container="true"], [data-push-quality-page]',
    )).find((candidate) => {
      const maximumScrollTop = candidate.scrollHeight - candidate.clientHeight;
      if (maximumScrollTop <= 1) return false;
      return normalizedDelta < 0
        ? candidate.scrollTop > 0
        : candidate.scrollTop < maximumScrollTop;
    });
    if (!scrollHost) return;

    const maximumScrollTop = scrollHost.scrollHeight - scrollHost.clientHeight;
    const nextScrollTop = Math.max(
      0,
      Math.min(scrollHost.scrollTop + normalizedDelta, maximumScrollTop),
    );
    if (nextScrollTop === scrollHost.scrollTop) return;

    event.preventDefault();
    scrollHost.scrollTop = nextScrollTop;
  }, []);

  const handleSectionChange = useCallback((sectionId: string) => {
    setIsOverviewMenuOpen(false);
    if (!isPushQualitySection(sectionId)) {
      return;
    }
    if (
      sectionId === activeSection
      && pathname === SECTION_ROUTES[sectionId]
    ) return;
    navigate(sectionHref(
      sectionId,
      projectId,
      search,
      allProjectsScope && supportsAllProjects(sectionId),
    ));
  }, [activeSection, allProjectsScope, navigate, pathname, projectId, search]);

  const handleOverviewSectionChange = useCallback((sectionId: string) => {
    if (
      !isPushQualitySection(sectionId)
      || !isOverviewDestinationSection(sectionId)
    ) return;
    setPreferredOverviewSection(sectionId);
    persistOverviewSectionPreference(projectId, sectionId);
    handleSectionChange(sectionId);
  }, [handleSectionChange, projectId]);

  useEffect(() => {
    const routeSection = sectionFromPathname(pathname) ?? activeSection;
    if (isOverviewDestinationSection(routeSection)) {
      setPreferredOverviewSection(routeSection);
      persistOverviewSectionPreference(projectId, routeSection);
      return;
    }
    setPreferredOverviewSection(readOverviewSectionPreference(projectId));
  }, [activeSection, pathname, projectId]);

  const handleProjectChange = useCallback((nextProjectId: string) => {
    if (nextProjectId !== projectId) {
      onProjectChange(nextProjectId);
    }
  }, [onProjectChange, projectId]);

  const projectHrefBuilder = useCallback(
    (nextProjectId: string) => sectionHref(activeSection, nextProjectId, search),
    [activeSection, search],
  );
  const allProjectsHref = sectionHref(activeSection, '', search, true);
  const handleAllProjectsChange = useCallback(() => {
    if (!allProjectsScope || projectId) onProjectChange('');
    navigate(allProjectsHref);
  }, [allProjectsHref, allProjectsScope, navigate, onProjectChange, projectId]);

  const invalidatePushProjects = useCallback(() => {
    void queryClient.invalidateQueries({ queryKey: pushQualityKeys.projects() });
  }, [queryClient]);

  const archiveProjectMutation = useMutation({
    mutationFn: testCaseApi.archiveProject,
    onSuccess: () => {
      toast.success('Проект архивирован');
      void queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
      invalidatePushProjects();
    },
    onError: (error: Error) => {
      toast.error(`Не удалось архивировать проект: ${error.message}`);
    },
  });

  const unarchiveProjectMutation = useMutation({
    mutationFn: testCaseApi.unarchiveProject,
    onSuccess: () => {
      toast.success('Проект восстановлен');
      void queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
      invalidatePushProjects();
    },
    onError: (error: Error) => {
      toast.error(`Не удалось восстановить проект: ${error.message}`);
    },
  });

  const closeProjectPanel = useCallback(() => {
    setEditingProject(null);
    invalidatePushProjects();
  }, [invalidatePushProjects]);

  const contentClasses = [
    styles.content,
    contentClassName,
  ].filter(Boolean).join(' ');

  const sidebar = (
    <ProjectListSidebar
      currentProjectId={projectId || null}
      projectHrefBuilder={projectHrefBuilder}
      showAllProjects={supportsAllProjects(activeSection)}
      allProjectsActive={allProjectsScope}
      allProjectsHref={allProjectsHref}
      onSelectAllProjects={handleAllProjectsChange}
      onSelectProject={handleProjectChange}
      onEditProject={setEditingProject}
      onArchiveProject={(nextProjectId) => archiveProjectMutation.mutate(nextProjectId)}
      onUnarchiveProject={(nextProjectId) => unarchiveProjectMutation.mutate(nextProjectId)}
      onProjectsChanged={invalidatePushProjects}
    />
  );

  const keepsAuditSectionNavigation = activeSection === 'audits'
    && contextNavigation?.kind === 'anchors';
  const sectionContextNavigation = keepsAuditSectionNavigation
    ? undefined
    : contextNavigation;
  const navigationLabel = sectionContextNavigation?.ariaLabel
    ?? 'Разделы аудита push-контента';
  const preferredOverviewOption = SECTION_OPTIONS.find(
    option => option.id === preferredOverviewSection,
  ) ?? SECTION_OPTIONS[0];
  const primaryNavigationOptions: ToggleOption[] = [
    {
      ...PRIMARY_SECTION_OPTIONS[0],
      label: preferredOverviewOption.label,
    },
    ...PRIMARY_SECTION_OPTIONS.slice(1),
  ];
  const navigationOptions: ToggleOption[] = sectionContextNavigation
    ? sectionContextNavigation.items.map((item) => ({
      id: item.id,
      label: item.label,
      elementId: `push-quality-context-tab-${item.id}`,
      ariaControls: item.panelId,
    }))
    : activeSection === 'operations'
      ? [
        primaryNavigationOptions[0],
        LEGACY_OPERATIONS_OPTION,
        ...primaryNavigationOptions.slice(1),
      ]
      : primaryNavigationOptions;
  const resolvedNavigationOption = sectionContextNavigation?.selectedValue
    ?? activeSection;
  const selectedNavigationOption = !sectionContextNavigation
    && isPushQualitySection(resolvedNavigationOption)
    && OVERVIEW_MENU_SECTION_SET.has(resolvedNavigationOption)
    ? 'overview'
    : resolvedNavigationOption;
  const overviewMenuSelectedValues = !sectionContextNavigation
    ? [preferredOverviewSection]
    : [];
  const contextNavigationKind = sectionContextNavigation?.kind ?? 'tabs';
  const handleNavigationChange = sectionContextNavigation?.onSelect
    ?? handleSectionChange;
  const mobileNavigationOptions = sectionContextNavigation
    ? navigationOptions.map(option => ({ value: option.id, label: option.label }))
    : [
      SECTION_OPTIONS[0],
      LEGACY_OPERATIONS_OPTION,
      ...SECTION_OPTIONS.slice(1),
    ].map(option => ({ value: option.id, label: option.label }));
  const mobileNavigationValue = sectionContextNavigation
    ? selectedNavigationOption
    : resolvedNavigationOption;

  useEffect(() => {
    let followupFrame: number | null = null;
    const frame = window.requestAnimationFrame(() => {
      const routeBody = sectionBodyRef.current;
      if (!routeBody) return;
      removeOrphanedRechartsMeasurement(routeBody);
      document.documentElement.scrollTop = 0;
      document.documentElement.scrollLeft = 0;
      document.body.scrollTop = 0;
      document.body.scrollLeft = 0;
      Array.from(routeBody.children).forEach((child) => {
        if (child instanceof HTMLElement) child.scrollTop = 0;
      });
      followupFrame = window.requestAnimationFrame(() => {
        removeOrphanedRechartsMeasurement(sectionBodyRef.current);
      });

      const rawHash = window.location.hash.replace(/^#/, '');
      if (!rawHash) return;
      let targetId = rawHash;
      try {
        targetId = decodeURIComponent(rawHash);
      } catch {
        // Keep the raw fragment for malformed but still addressable IDs.
      }
      const target = document.getElementById(targetId);
      const targetOwnsScroll = target?.closest(
        '[data-push-quality-scroll-container="true"]',
      );
      if (target && !targetOwnsScroll && 'scrollIntoView' in target) {
        target.scrollIntoView({ behavior: 'auto', block: 'start' });
      }
    });
    return () => {
      window.cancelAnimationFrame(frame);
      if (followupFrame !== null) window.cancelAnimationFrame(followupFrame);
    };
  }, [pathname]);

  const sectionNavigation = (
    <SectionNavigation
      activeItemId={selectedNavigationOption}
      ariaLabel={navigationLabel}
      className={styles.sectionNavigation}
      contentRole={sectionContextNavigation && contextNavigationKind !== 'anchors'
        ? undefined
        : 'tablist'}
      indicatorCacheKey="push-quality-section-navigation"
      mobileNavigation={(
        <PushSelect
          value={mobileNavigationValue}
          options={mobileNavigationOptions}
          aria-label={navigationLabel}
          onChange={(_, data) => handleNavigationChange(data.value)}
        />
      )}
      actions={(navigationActions || actions) ? (
        <>
          {navigationActions}
          {actions}
        </>
      ) : undefined}
      onWheel={handleSectionNavigationWheel}
      dataAttributes={{
        'data-push-quality-navigation-row': 'true',
        'data-navigation-pending': isNavigationPending ? 'true' : undefined,
      }}
    >
        {sectionContextNavigation && contextNavigationKind === 'anchors' ? (
          <>
            {navigationOptions.map((option) => {
              const isCurrent = selectedNavigationOption === option.id;
              return (
                <a
                  key={option.id}
                  id={option.elementId}
                  href={`#${option.ariaControls}`}
                  aria-controls={option.ariaControls}
                  aria-current={isCurrent ? 'location' : undefined}
                  aria-selected={isCurrent}
                  data-highlight-id={option.id}
                  data-state={isCurrent ? 'active' : 'inactive'}
                  onClick={(event) => {
                    if (
                      event.button !== 0
                      || event.metaKey
                      || event.ctrlKey
                      || event.shiftKey
                      || event.altKey
                    ) return;
                    event.preventDefault();
                    handleNavigationChange(option.id);
                  }}
                >
                  <span>{option.label}</span>
                </a>
              );
            })}
          </>
        ) : sectionContextNavigation ? (
          <ToggleGroup
            options={navigationOptions}
            activeOption={selectedNavigationOption}
            onChange={handleNavigationChange}
            persistState={false}
            semanticRole="tablist"
            ariaLabel={navigationLabel}
          />
        ) : (
          <>
            {navigationOptions.map((option) => {
              if (!isPushQualitySection(option.id)) return null;
              const targetSection = option.id === 'overview'
                ? preferredOverviewSection
                : option.id;
              const isCurrent = resolvedNavigationOption === targetSection;
              const isHighlighted = selectedNavigationOption === option.id;
              const href = sectionHref(
                targetSection,
                projectId,
                search,
                allProjectsScope && supportsAllProjects(targetSection),
              );
              const navigationLink = (
                <PushQualityNavigationLink
                  key={option.id}
                  ref={option.id === 'overview'
                    ? overviewMenuTriggerRef
                    : undefined}
                  id={option.elementId}
                  href={href}
                  role="tab"
                  aria-controls={option.ariaControls}
                  aria-current={isCurrent ? 'location' : undefined}
                  aria-selected={isHighlighted}
                  data-highlight-id={option.id}
                  data-state={isHighlighted ? 'active' : 'inactive'}
                  title={option.id === 'overview'
                    ? 'ПКМ или Shift+F10: дополнительные разделы'
                    : undefined}
                  onContextMenu={option.id === 'overview' ? (event) => {
                    event.preventDefault();
                    event.stopPropagation();
                    setIsOverviewMenuOpen(true);
                  } : undefined}
                  onKeyDown={option.id === 'overview' ? (event) => {
                    if (
                      event.key !== 'ContextMenu'
                      && !(event.shiftKey && event.key === 'F10')
                    ) return;
                    event.preventDefault();
                    event.stopPropagation();
                    setIsOverviewMenuOpen(true);
                  } : undefined}
                  onNavigate={() => handleSectionChange(targetSection)}
                >
                  <span>{option.label}</span>
                </PushQualityNavigationLink>
              );
              if (option.id !== 'overview') {
                return navigationLink;
              }
              return (
                <Popover
                  key={option.id}
                  trigger={navigationLink}
                  isOpen={isOverviewMenuOpen}
                  onClose={() => setIsOverviewMenuOpen(false)}
                  triggerRef={overviewMenuTriggerRef}
                  position="bottom-start"
                  role="dialog"
                  ariaLabel="Разделы обзора"
                >
                  <OptionMenuPanel
                    label="Разделы обзора"
                    ariaLabel="Разделы обзора"
                    options={OVERVIEW_MENU_OPTIONS.map(menuOption => ({
                      value: menuOption.id,
                      label: menuOption.label,
                    }))}
                    selectedValues={overviewMenuSelectedValues}
                    selectionRole="radio"
                    optionsRole="radiogroup"
                    onSelect={handleOverviewSectionChange}
                  />
                </Popover>
              );
            })}
          </>
        )}
    </SectionNavigation>
  );

  const auditContextNavigation = keepsAuditSectionNavigation
    && contextNavigation
    ? (
      <SectionNavigation
        activeItemId={contextNavigation.selectedValue}
        ariaLabel={contextNavigation.ariaLabel}
        className={styles.sectionNavigation}
        contentRole="tablist"
        indicatorCacheKey="push-quality-selected-file-navigation"
        mobileNavigation={(
          <PushSelect
            value={contextNavigation.selectedValue}
            options={contextNavigation.items.map(item => ({
              value: item.id,
              label: item.label,
            }))}
            aria-label={contextNavigation.ariaLabel}
            onChange={(_, data) => contextNavigation.onSelect(data.value)}
          />
        )}
        actions={hideSectionNavigation && (navigationActions || actions) ? (
          <>
            {navigationActions}
            {actions}
          </>
        ) : undefined}
        onWheel={handleSectionNavigationWheel}
        dataAttributes={{
          'data-push-quality-navigation-row': 'true',
          'data-push-quality-file-context-navigation': 'true',
        }}
      >
        {contextNavigation.items.map((item) => {
          const isCurrent = contextNavigation.selectedValue === item.id;
          return (
            <a
              key={item.id}
              id={`push-quality-context-tab-${item.id}`}
              href={`#${item.panelId}`}
              aria-controls={item.panelId}
              aria-current={isCurrent ? 'location' : undefined}
              aria-selected={isCurrent}
              data-highlight-id={item.id}
              data-state={isCurrent ? 'active' : 'inactive'}
              onClick={(event) => {
                if (
                  event.button !== 0
                  || event.metaKey
                  || event.ctrlKey
                  || event.shiftKey
                  || event.altKey
                ) return;
                event.preventDefault();
                contextNavigation.onSelect(item.id);
              }}
            >
              <span>{item.label}</span>
            </a>
          );
        })}
      </SectionNavigation>
    )
    : null;

  const titleText = typeof title === 'string' ? title : null;
  const overviewHref = sectionHref(
    'overview',
    projectId,
    search,
    allProjectsScope,
  );
  const activeSectionHref = sectionHref(
    activeSection,
    projectId,
    search,
    allProjectsScope,
  );
  const currentHref = `${pathname}${search}`;
  const sectionBreadcrumbLabel = activeSection === 'operations'
    ? LEGACY_OPERATIONS_OPTION.label
    : SECTION_OPTIONS.find(option => option.id === activeSection)?.label
      ?? titleText;
  const overviewRootTitle = activeSection === 'overview' && !breadcrumbFileName;
  const auditRunTitle = activeSection === 'audits'
    && titleText === ROOT_BREADCRUMB_LABEL
    && Boolean(breadcrumbFileName);
  const distinctPageTitle = Boolean(
    titleText
    && titleText !== ROOT_BREADCRUMB_LABEL
    && titleText !== sectionBreadcrumbLabel
    && titleText !== breadcrumbFileName,
  );
  const sectionHasDescendant = Boolean(
    breadcrumbFileName || distinctPageTitle,
  );
  const distinctIntermediateBreadcrumb = breadcrumbFileName
    && breadcrumbFileName !== sectionBreadcrumbLabel;
  const currentPageTitleControl = breadcrumbTitleAction ? (
    <PushSemanticButton
      type="button"
      data-push-quality-breadcrumb-title-action="true"
      aria-label={breadcrumbTitleAction.ariaLabel}
      aria-current="page"
      title={breadcrumbTitleAction.ariaLabel}
      onClick={breadcrumbTitleAction.onClick}
    >
      {titleText}
    </PushSemanticButton>
  ) : (
    <PushQualityNavigationLink
      href={currentHref}
      aria-current="page"
      onNavigate={() => navigate(currentHref)}
    >
      {titleText}
    </PushQualityNavigationLink>
  );
  const breadcrumbTitle = titleText ? (
    <nav className={styles.breadcrumbs} aria-label="Хлебные крошки">
      <ol>
        <li>
          {overviewRootTitle ? (
            <h1>
              <PushQualityNavigationLink
                href={currentHref}
                aria-current="page"
                onNavigate={() => navigate(currentHref)}
              >
                {ROOT_BREADCRUMB_LABEL}
              </PushQualityNavigationLink>
            </h1>
          ) : (
            <PushQualityNavigationLink
              href={overviewHref}
              onNavigate={() => navigate(overviewHref)}
            >
              {ROOT_BREADCRUMB_LABEL}
            </PushQualityNavigationLink>
          )}
        </li>
        {!overviewRootTitle && sectionBreadcrumbLabel && (
          <li>
            {!sectionHasDescendant ? (
              <h1>
                <PushQualityNavigationLink
                  href={currentHref}
                  aria-current="page"
                  onNavigate={() => navigate(currentHref)}
                >
                  {sectionBreadcrumbLabel}
                </PushQualityNavigationLink>
              </h1>
            ) : (
              <PushQualityNavigationLink
                href={activeSectionHref}
                onNavigate={() => navigate(activeSectionHref)}
              >
                {sectionBreadcrumbLabel}
              </PushQualityNavigationLink>
            )}
          </li>
        )}
        {distinctIntermediateBreadcrumb && (
          <li>
            {auditRunTitle ? (
              <h1>
                <PushQualityNavigationLink
                  href={currentHref}
                  aria-current="page"
                  onNavigate={() => navigate(currentHref)}
                >
                  {breadcrumbFileName}
                </PushQualityNavigationLink>
              </h1>
            ) : (
              <PushQualityNavigationLink
                href={breadcrumbFileHref ?? activeSectionHref}
                onNavigate={() => navigate(breadcrumbFileHref ?? activeSectionHref)}
              >
                {breadcrumbFileName}
              </PushQualityNavigationLink>
            )}
          </li>
        )}
        {distinctPageTitle && (
          <li>
            <h1 className={styles.breadcrumbCurrentTitle}>
              {breadcrumbTitleTooltip ? (
                <Tooltip
                  inline
                  content={breadcrumbTitleTooltip}
                  contentClassName={tooltipStyles.tooltipBody}
                  triggerClassName={styles.breadcrumbTitleTooltipTrigger}
                  dismissOnClick
                >
                  {currentPageTitleControl}
                </Tooltip>
              ) : currentPageTitleControl}
              {breadcrumbTitleMeta && (
                breadcrumbTitleMetaAction ? (
                  <PushSemanticButton
                    type="button"
                    className={styles.breadcrumbTitleMeta}
                    data-push-quality-breadcrumb-title-meta="true"
                    data-push-quality-breadcrumb-title-meta-action="true"
                    aria-label={breadcrumbTitleMetaAction.ariaLabel}
                    aria-haspopup="dialog"
                    aria-expanded={breadcrumbTitleMetaAction.expanded}
                    title={breadcrumbTitleMetaAction.ariaLabel}
                    onClick={breadcrumbTitleMetaAction.onClick}
                  >
                    {breadcrumbTitleMeta}
                  </PushSemanticButton>
                ) : (
                  <span
                    className={styles.breadcrumbTitleMeta}
                    data-push-quality-breadcrumb-title-meta="true"
                  >
                    {breadcrumbTitleMeta}
                  </span>
                )
              )}
            </h1>
          </li>
        )}
      </ol>
    </nav>
  ) : title;

  return (
    <>
      <SidebarLayoutShell
        aria-busy={isNavigationPending}
        data-push-quality-section-shell="true"
        data-push-quality-navigation-state={
          isNavigationPending ? 'preparing' : 'ready'
        }
        data-push-quality-project-id={projectId ?? ''}
        data-push-quality-route={pathname}
        data-push-quality-content-gutter="8px"
        data-push-quality-focus-appearance="quiet"
        data-push-quality-layout={layout}
        className={styles.shell}
        workspaceClassName={styles.workspace}
        contentClassName={contentClasses}
        defaultSidebarVisible={defaultProjectListVisible}
        compactSidebarDefaultVisible={defaultProjectListVisible && !projectId}
        compactSidebarResetKey={projectId || activeSection}
        persistenceKey={PUSH_QUALITY_PROJECT_LIST_PERSISTENCE_KEY}
        header={(
          <SectionHeader
            isPageHeader
            className={styles.header}
            icon={<SidebarToggleButton sidebarLabel="список проектов" />}
            title={breadcrumbTitle}
          />
        )}
        sidebar={sidebar}
      >
        {!hideSectionNavigation && sectionNavigation}
        <div ref={sectionBodyRef} className={styles.sectionBody}>
          {auditContextNavigation}
          {children}
        </div>
      </SidebarLayoutShell>
      <ProjectPanel
        isOpen={editingProject !== null}
        mode="edit"
        project={editingProject}
        onClose={closeProjectPanel}
      />
    </>
  );
};

export default PushQualitySectionShell;
