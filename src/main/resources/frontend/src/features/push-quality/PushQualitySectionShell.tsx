import {
  useMutation,
  useQueryClient,
} from '@tanstack/react-query';
import toast from 'react-hot-toast';
import {
  useCallback,
  useState,
  type ReactNode,
} from 'react';
import {
  SectionHeader,
  SidebarLayoutShell,
  SidebarToggleButton,
} from '../../components/containers';
import {
  ToggleGroup,
  type ToggleOption,
} from '../../components/toggle-group';
import { useRouter } from '../../hooks/useRouter';
import * as testCaseApi from '../tms/api/testCaseApi';
import { ProjectListSidebar } from '../tms/components/ProjectListSidebar';
import { ProjectPanel } from '../tms/components/ProjectPanel';
import type { TestCaseProject } from '../tms/types';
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
  | 'overview';

export interface PushQualitySectionShellProps {
  activeSection: PushQualitySection;
  layout?: 'standard' | 'detail-first';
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
}

const SECTION_OPTIONS: Array<{
  id: PushQualitySection;
  label: string;
}> = [
  { id: 'overview', label: 'Обзор' },
  { id: 'audits', label: 'Аудиты' },
  { id: 'profiles', label: 'Профили проверки' },
  { id: 'evaluators', label: 'Проверки' },
  { id: 'datasets', label: 'Датасеты' },
  { id: 'references', label: 'Источники истины' },
  { id: 'dictionaries', label: 'Справочники' },
  { id: 'personalization', label: 'Персонализация' },
];

const LEGACY_OPERATIONS_OPTION: ToggleOption = {
  id: 'operations',
  label: 'Метрики',
};

const ROOT_BREADCRUMB_LABEL = 'Аудит push-контента';

const SECTION_ROUTES: Record<PushQualitySection, string> = {
  audits: '/ai-agent-testing/push-quality/audits',
  profiles: '/ai-agent-testing/push-quality/profiles',
  evaluators: '/ai-agent-testing/push-quality/evaluators',
  datasets: '/ai-agent-testing/push-quality/datasets',
  references: '/ai-agent-testing/push-quality/references',
  dictionaries: '/ai-agent-testing/push-quality/dictionaries',
  personalization: '/ai-agent-testing/push-quality/personalization',
  operations: '/ai-agent-testing/push-quality/operations',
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
  ] as const) {
    if (pathname === `${root}/${section}`
      || pathname.startsWith(`${root}/${section}/`)) return section;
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
  if (section === 'operations' || section === 'overview') {
    const currentParameters = new URLSearchParams(currentSearch);
    ['windowDays', 'compare', 'granularity', 'model'].forEach((key) => {
      const value = currentParameters.get(key);
      if (value) nextSearch.set(key, value);
    });
  }

  const query = nextSearch.toString();
  return query ? `${route}?${query}` : route;
};

export const PushQualitySectionShell = ({
  activeSection,
  layout = 'standard',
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
}: PushQualitySectionShellProps) => {
  const {
    navigate,
    pathname,
    search,
    pendingPathname,
    isNavigationPending,
  } = useRouter();
  const queryClient = useQueryClient();
  const [editingProject, setEditingProject] = useState<TestCaseProject | null>(null);
  const allProjectsScope = supportsAllProjects(activeSection)
    && new URLSearchParams(search).get('scope') === 'all';

  const handleSectionChange = useCallback((sectionId: string) => {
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

  const navigationLabel = contextNavigation?.ariaLabel
    ?? 'Разделы аудита push-контента';
  const navigationOptions: ToggleOption[] = contextNavigation
    ? contextNavigation.items.map((item) => ({
      id: item.id,
      label: item.label,
      elementId: `push-quality-context-tab-${item.id}`,
      ariaControls: item.panelId,
    }))
    : activeSection === 'operations'
      ? [
        SECTION_OPTIONS[0],
        LEGACY_OPERATIONS_OPTION,
        ...SECTION_OPTIONS.slice(1),
      ]
      : SECTION_OPTIONS;
  const pendingSection = contextNavigation
    ? null
    : sectionFromPathname(pendingPathname);
  const selectedNavigationOption = contextNavigation?.selectedValue
    ?? pendingSection
    ?? activeSection;
  const contextNavigationKind = contextNavigation?.kind ?? 'tabs';
  const handleNavigationChange = contextNavigation?.onSelect
    ?? handleSectionChange;

  const sectionNavigation = (
    <div
      className={styles.sectionNavigationRow}
      data-push-quality-navigation-row="true"
      data-navigation-pending={isNavigationPending || undefined}
    >
      <label className={styles.mobileSectionPicker}>
        <span>Раздел</span>
        <select
          aria-label={navigationLabel}
          value={selectedNavigationOption}
          onChange={(event) => handleNavigationChange(event.target.value)}
        >
          {navigationOptions.map(option => (
            <option key={option.id} value={option.id}>
              {option.label}
            </option>
          ))}
        </select>
      </label>
      <nav
        className={styles.toggleGroupNav}
        aria-label={navigationLabel}
        data-toggle-group-nav="true"
      >
        {contextNavigationKind === 'anchors' ? (
          <div
            className={`${styles.sectionToggleGroup} ${styles.sectionAnchorGroup}`}
          >
            {navigationOptions.map((option) => {
              const isCurrent = selectedNavigationOption === option.id;
              return (
                <a
                  key={option.id}
                  id={option.elementId}
                  href={`#${option.ariaControls}`}
                  aria-controls={option.ariaControls}
                  aria-current={isCurrent ? 'location' : undefined}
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
          </div>
        ) : (
          <ToggleGroup
            options={navigationOptions}
            activeOption={selectedNavigationOption}
            onChange={handleNavigationChange}
            persistState={false}
            semanticRole="tablist"
            ariaLabel={navigationLabel}
            className={styles.sectionToggleGroup}
          />
        )}
      </nav>
      {(navigationActions || actions) && (
        <div className={styles.sectionNavigationActions}>
          {navigationActions}
          {actions}
        </div>
      )}
    </div>
  );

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
  const breadcrumbTitle = titleText ? (
    <nav className={styles.breadcrumbs} aria-label="Хлебные крошки">
      <ol>
        <li>
          {overviewRootTitle ? (
            <h1><button type="button" aria-current="page" onClick={() => navigate(currentHref)}>{ROOT_BREADCRUMB_LABEL}</button></h1>
          ) : (
            <button type="button" onClick={() => navigate(overviewHref)}>{ROOT_BREADCRUMB_LABEL}</button>
          )}
        </li>
        {!overviewRootTitle && sectionBreadcrumbLabel && (
          <li>
            {!sectionHasDescendant ? (
              <h1><button type="button" aria-current="page" onClick={() => navigate(currentHref)}>{sectionBreadcrumbLabel}</button></h1>
            ) : (
              <button type="button" onClick={() => navigate(activeSectionHref)}>{sectionBreadcrumbLabel}</button>
            )}
          </li>
        )}
        {distinctIntermediateBreadcrumb && (
          <li>
            {auditRunTitle ? (
              <h1><button type="button" aria-current="page" onClick={() => navigate(currentHref)}>{breadcrumbFileName}</button></h1>
            ) : (
              <button type="button" onClick={() => navigate(breadcrumbFileHref ?? activeSectionHref)}>{breadcrumbFileName}</button>
            )}
          </li>
        )}
        {distinctPageTitle && (
          <li><h1><button type="button" aria-current="page" onClick={() => navigate(currentHref)}>{titleText}</button></h1></li>
        )}
      </ol>
    </nav>
  ) : title;

  return (
    <>
      <SidebarLayoutShell
        data-push-quality-section-shell="true"
        data-push-quality-content-gutter="16px"
        data-push-quality-layout={layout}
        className={styles.shell}
        workspaceClassName={styles.workspace}
        contentClassName={contentClasses}
        defaultSidebarVisible={layout !== 'detail-first'}
        persistenceKey={layout === 'detail-first'
          ? 'push-quality-row-project-list'
          : 'push-quality-project-list'}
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
        <div className={styles.sectionBody}>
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
