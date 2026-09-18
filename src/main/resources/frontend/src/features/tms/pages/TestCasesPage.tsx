import React, { useEffect, useCallback, useMemo, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Folder, Loader2, Plus } from 'lucide-react';
import * as api from '../api/testCaseApi';
import { ProjectListSidebar } from '../components/ProjectListSidebar';
import { ProjectTestCasesContent } from '../components/ProjectTestCasesContent';
import { ProjectPanel } from '../components/ProjectPanel';
import { TestCaseProject } from '../types';
import { usePageTitleStore } from '../../../state/usePageTitleStore';
import { useRouter } from '../../../hooks/useRouter';
import { useTestCasesStore } from '../useTestCasesStore';
import {
  archiveProject as archiveCanonicalProject,
  restoreProject as restoreCanonicalProject,
} from '../../projects/projectApi';
import { projectKeys } from '../../projects/projectQueryKeys';
import {
  Heading,
  SectionHeader,
  SidebarLayoutShell,
  SidebarToggleButton,
} from '../../../components';
import styles from './TestCasesPage.module.css';

const VALID_PROJECT_TABS = new Set(['list', 'runs', 'plans', 'reports', 'traceability', 'sources']);

const getCurrentProjectTab = () => {
  const tab = new URLSearchParams(window.location.search).get('tab');
  return tab && VALID_PROJECT_TABS.has(tab) ? tab : 'list';
};

export const TestCasesPage: React.FC = () => {
  const setToolbar = usePageTitleStore((state) => state.setToolbar);
  const queryClient = useQueryClient();
  const { navigate, pathname } = useRouter();

  const selectedProjectId = useTestCasesStore((state) => state.selectedProjectId);
  const setSelectedProjectId = useTestCasesStore((state) => state.setSelectedProjectId);

  const [isPanelOpen, setIsPanelOpen] = useState(false);
  const [panelMode, setPanelMode] = useState<'create' | 'edit'>('create');
  const [editingProject, setEditingProject] = useState<TestCaseProject | null>(null);

  const { data: projects = [], isLoading } = useQuery({
    queryKey: ['testCaseProjects'],
    queryFn: api.getProjects,
  });

  const urlProjectId = useMemo((): string | null => {
    const match = pathname.match(/\/tms\/projects\/([a-f0-9-]+)/i);
    return match ? match[1] : null;
  }, [pathname]);

  const buildProjectPath = useCallback((projectId: string) => (
    `/tms/projects/${projectId}?tab=${getCurrentProjectTab()}`
  ), []);

  const currentProject = useMemo(() => (
    selectedProjectId ? projects.find(project => project.id === selectedProjectId) || null : null
  ), [projects, selectedProjectId]);

  useEffect(() => {
    if (projects.length === 0) {
      if (selectedProjectId) {
        setSelectedProjectId(null);
      }
      return;
    }

    const urlProject = urlProjectId
      ? projects.find(project => project.id === urlProjectId)
      : undefined;

    if (urlProject) {
      if (selectedProjectId !== urlProject.id) {
        setSelectedProjectId(urlProject.id);
      }
      return;
    }

    const fallbackProject = currentProject || projects.find(project => project.status === 'ACTIVE') || projects[0];

    if (selectedProjectId !== fallbackProject.id) {
      setSelectedProjectId(fallbackProject.id);
    }

    if (urlProjectId || !pathname.includes('/tms/projects/')) {
      navigate(buildProjectPath(fallbackProject.id));
    }
  }, [
    buildProjectPath,
    currentProject,
    navigate,
    pathname,
    projects,
    selectedProjectId,
    setSelectedProjectId,
    urlProjectId,
  ]);

  useEffect(() => {
    setToolbar(null);
    return () => setToolbar(null);
  }, [setToolbar]);

  const handleCreateProject = () => {
    setPanelMode('create');
    setEditingProject(null);
    setIsPanelOpen(true);
  };

  const handleEditProject = (project: TestCaseProject) => {
    setEditingProject(project);
    setPanelMode('edit');
    setIsPanelOpen(true);
  };

  const handleArchiveProject = useCallback(async (projectId: string) => {
    try {
      await archiveCanonicalProject(projectId);
      queryClient.invalidateQueries({ queryKey: projectKeys.lists() });
      queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
    } catch (error) {
      console.error('Не удалось архивировать проект:', error);
    }
  }, [queryClient]);

  const handleUnarchiveProject = useCallback(async (projectId: string) => {
    try {
      await restoreCanonicalProject(projectId);
      queryClient.invalidateQueries({ queryKey: projectKeys.lists() });
      queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
    } catch (error) {
      console.error('Не удалось восстановить проект из архива:', error);
    }
  }, [queryClient]);

  const handleSelectProject = (projectId: string) => {
    navigate(buildProjectPath(projectId));
    setSelectedProjectId(projectId);
  };

  const handleOpenTestCaseEditor = (testCaseId?: string) => {
    if (testCaseId) {
      navigate(`/tms/${testCaseId}/edit`);
      return;
    }

    if (currentProject) {
      navigate(`/tms/new?projectId=${currentProject.id}`);
    }
  };

  const renderNoProjectSelected = () => (
    <div className={styles.noSelection}>
      <Folder size={48} className={styles.noSelectionIcon} />
      <p>Выберите проект из списка слева</p>
    </div>
  );

  const renderNoProjectsEmptyState = () => (
    <div className={styles.noProjectsContent}>
      <Folder size={64} className={styles.noProjectsIcon} />
      <h3>Нет проектов</h3>
      <p>Создайте первый проект для управления тест-кейсами</p>
      <button
        type="button"
        className={styles.primaryButton}
        onClick={handleCreateProject}
      >
        <Plus size={16} />
        Создать проект
      </button>
    </div>
  );

  const projectSidebar = (
    <ProjectListSidebar
      currentProjectId={currentProject?.id || null}
      onSelectProject={handleSelectProject}
      onEditProject={handleEditProject}
      onArchiveProject={handleArchiveProject}
      onUnarchiveProject={handleUnarchiveProject}
    />
  );

  const fallbackHeader = (
    <SectionHeader
      isPageHeader
      icon={<SidebarToggleButton sidebarLabel="список проектов" />}
      title={<Heading level={2}>Тестирование</Heading>}
    />
  );

  return (
    <div className={styles.pageWrapper}>
      {isLoading ? (
        <SidebarLayoutShell
          header={fallbackHeader}
          sidebar={projectSidebar}
          persistenceKey="tms-project-list"
          workspaceClassName={styles.layout}
          contentClassName={styles.content}
        >
          <div className={styles.loadingState}>
            <Loader2 className={styles.spinner} size={32} />
            <span>Загрузка проектов...</span>
          </div>
        </SidebarLayoutShell>
      ) : currentProject ? (
        <ProjectTestCasesContent
          projectId={currentProject.id}
          sidebar={projectSidebar}
          onEditTestCase={handleOpenTestCaseEditor}
          onCreateTestCase={() => handleOpenTestCaseEditor()}
        />
      ) : (
        <SidebarLayoutShell
          header={fallbackHeader}
          sidebar={projectSidebar}
          persistenceKey="tms-project-list"
          workspaceClassName={styles.layout}
          contentClassName={styles.content}
        >
          {projects.length === 0 ? (
            renderNoProjectsEmptyState()
          ) : (
            renderNoProjectSelected()
          )}
        </SidebarLayoutShell>
      )}

      <ProjectPanel
        isOpen={isPanelOpen}
        onClose={() => {
          setIsPanelOpen(false);
          setEditingProject(null);
        }}
        mode={panelMode}
        project={editingProject}
      />
    </div>
  );
};
