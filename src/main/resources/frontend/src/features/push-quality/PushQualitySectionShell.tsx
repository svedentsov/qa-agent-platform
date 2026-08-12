import { useQuery } from '@tanstack/react-query';
import {
  useCallback,
  useMemo,
  useState,
  type ReactNode,
} from 'react';
import {
  SectionHeader,
  SidebarLayoutShell,
  SidebarToggleButton,
} from '../../components/containers';
import {
  NavigationList,
  type NavigationListEntry,
} from '../../components/navigation-list';
import { ProjectSidebarHeader } from '../../components/project-sidebar/molecules/ProjectSidebarHeader';
import {
  ToggleGroup,
  type ToggleOption,
} from '../../components/toggle-group';
import { useRouter } from '../../hooks/useRouter';
import { useUserStore } from '../../state/useUserStore';
import {
  canUseAdminControlPlane,
  PERMISSIONS,
} from '../iam/permissions/permissionSelectors';
import { listPushEvaluationProjects } from './api';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import styles from './PushQualitySectionShell.module.css';

export type PushQualitySection =
  | 'audits'
  | 'profiles'
  | 'evaluators'
  | 'templates'
  | 'references'
  | 'dictionaries'
  | 'personalization'
  | 'operations';

export interface PushQualitySectionShellProps {
  activeSection: PushQualitySection;
  title?: ReactNode;
  projectId: string;
  onProjectChange: (projectId: string) => void;
  actions?: ReactNode;
  navigationActions?: ReactNode;
  contextNavigation?: {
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
  { id: 'audits', label: 'Аудиты' },
  { id: 'profiles', label: 'Профили проверки' },
  { id: 'evaluators', label: 'Проверки' },
  { id: 'templates', label: 'Шаблоны проверок' },
  { id: 'references', label: 'Источники истины' },
  { id: 'dictionaries', label: 'Справочники' },
  { id: 'personalization', label: 'Персонализация' },
  { id: 'operations', label: 'Метрики' },
];

const SECTION_ROUTES: Record<PushQualitySection, string> = {
  audits: '/ai-agent-testing/push-quality',
  profiles: '/ai-agent-testing/push-quality/profiles',
  evaluators: '/ai-agent-testing/push-quality/evaluators',
  templates: '/ai-agent-testing/push-quality/templates',
  references: '/ai-agent-testing/push-quality/references',
  dictionaries: '/ai-agent-testing/push-quality/dictionaries',
  personalization: '/ai-agent-testing/push-quality/personalization',
  operations: '/ai-agent-testing/push-quality/operations',
};

const isPushQualitySection = (
  value: string,
): value is PushQualitySection => value in SECTION_ROUTES;

const sectionHref = (
  section: PushQualitySection,
  projectId: string,
): string => {
  const route = SECTION_ROUTES[section];
  if (!projectId) return route;

  const search = new URLSearchParams({ projectId });
  return `${route}?${search.toString()}`;
};

export const PushQualitySectionShell = ({
  activeSection,
  title = 'Аудит push-контента',
  projectId,
  onProjectChange,
  actions,
  navigationActions,
  contextNavigation,
  children,
  contentClassName = '',
  breadcrumbFileName,
  breadcrumbFileHref,
}: PushQualitySectionShellProps) => {
  const { navigate, pathname } = useRouter();
  const user = useUserStore(state => state.user);
  const canManageEvaluatorTemplates = canUseAdminControlPlane(
    user,
    PERMISSIONS.PUSH_QUALITY_PROMPT_EDIT,
  );
  const [projectSearch, setProjectSearch] = useState('');
  const projectsQuery = useQuery({
    queryKey: pushQualityKeys.projects(),
    queryFn: listPushEvaluationProjects,
    ...pushIdentityQuery,
  });

  const projectItems = useMemo<NavigationListEntry[]>(
    () => (projectsQuery.data ?? []).map((project) => ({
      id: project.id,
      title: project.name,
      href: sectionHref(activeSection, project.id),
      searchText: project.name,
    })),
    [activeSection, projectsQuery.data],
  );

  const handleSectionChange = useCallback((sectionId: string) => {
    if (!isPushQualitySection(sectionId)) {
      return;
    }
    if (
      sectionId === activeSection
      && pathname === SECTION_ROUTES[sectionId]
    ) return;
    navigate(sectionHref(sectionId, projectId));
  }, [activeSection, navigate, pathname, projectId]);

  const handleProjectChange = useCallback((nextProjectId: string) => {
    if (nextProjectId !== projectId) {
      onProjectChange(nextProjectId);
    }
  }, [onProjectChange, projectId]);

  const contentClasses = [
    styles.content,
    contentClassName,
  ].filter(Boolean).join(' ');
  const sidebarTitleId = 'push-quality-projects-title';
  const emptyLabel = projectsQuery.isError
    ? 'Не удалось загрузить проекты.'
    : 'Нет доступных проектов.';

  const sidebar = (
    <aside className={styles.sidebar} aria-labelledby={sidebarTitleId}>
      <ProjectSidebarHeader
        title="Проекты"
        titleId={sidebarTitleId}
        layout="searchAction"
        searchValue={projectSearch}
        onSearchChange={setProjectSearch}
        searchPlaceholder="Поиск проектов..."
        searchAriaLabel="Поиск проектов для аудита push-контента"
      />
      <div className={styles.sidebarList}>
        <NavigationList
          items={projectItems}
          isLoading={projectsQuery.isLoading}
          activeItemId={projectId || null}
          searchTerm={projectSearch}
          density="compact"
          titleTypography="compact"
          showItemActions={false}
          showItemContextMenu={false}
          emptyLabel={emptyLabel}
          emptySearchLabel="Проекты не найдены."
          loadingLabel="Загрузка проектов"
          highlightCacheKey="push-quality-project-list"
          getItemUrl={(item) => item.href}
          onNavigate={handleProjectChange}
        />
      </div>
    </aside>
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
    : SECTION_OPTIONS.filter(option => (
      option.id !== 'templates' || canManageEvaluatorTemplates
    ));
  const selectedNavigationOption = contextNavigation?.selectedValue
    ?? activeSection;
  const handleNavigationChange = contextNavigation?.onSelect
    ?? handleSectionChange;

  const sectionNavigation = (
    <div
      className={styles.sectionNavigationRow}
      data-push-quality-navigation-row="true"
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
        <ToggleGroup
          options={navigationOptions}
          activeOption={selectedNavigationOption}
          onChange={handleNavigationChange}
          persistState={false}
          semanticRole="tablist"
          ariaLabel={navigationLabel}
          className={styles.sectionToggleGroup}
        />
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
  const pushAuditHref = sectionHref('audits', projectId);
  const currentHref = `${window.location.pathname}${window.location.search}`;
  const auditOverviewTitle = activeSection === 'audits'
    && titleText === 'Аудит push-контента';
  const breadcrumbTitle = titleText ? (
    <nav className={styles.breadcrumbs} aria-label="Хлебные крошки">
      <ol>
        <li>
          {!breadcrumbFileName && auditOverviewTitle ? (
            <h1><button type="button" aria-current="page" onClick={() => navigate(currentHref)}>Аудит push-контента</button></h1>
          ) : (
            <button type="button" onClick={() => navigate(pushAuditHref)}>Аудит push-контента</button>
          )}
        </li>
        {breadcrumbFileName && (
          <li>
            {auditOverviewTitle ? (
              <h1><button type="button" aria-current="page" onClick={() => navigate(currentHref)}>{breadcrumbFileName}</button></h1>
            ) : (
              <button type="button" onClick={() => navigate(breadcrumbFileHref ?? pushAuditHref)}>{breadcrumbFileName}</button>
            )}
          </li>
        )}
        {!auditOverviewTitle && (
          <li><h1><button type="button" aria-current="page" onClick={() => navigate(currentHref)}>{titleText}</button></h1></li>
        )}
      </ol>
    </nav>
  ) : title;

  return (
    <SidebarLayoutShell
      data-push-quality-section-shell="true"
      data-push-quality-content-gutter="24px"
      className={styles.shell}
      workspaceClassName={styles.workspace}
      contentClassName={contentClasses}
      persistenceKey="push-quality-project-list"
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
      {sectionNavigation}
      <div className={styles.sectionBody}>
        {children}
      </div>
    </SidebarLayoutShell>
  );
};

export default PushQualitySectionShell;
