import React, { useCallback, useMemo, useRef } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import {
  Archive,
  ArchiveRestore,
  Boxes,
  Edit,
  Trash,
} from 'lucide-react';
import { NavigationList } from '../../../components/navigation-list';
import type { NavigationListEntry } from '../../../components/navigation-list';
import { StorybookScrollArea } from '../../../components/scroll';
import { ProjectSidebarHeader } from '../../../components/project-sidebar/molecules/ProjectSidebarHeader';
import * as api from '../api/testCaseApi';
import { TestCaseProject } from '../types';
import { useTestCasesStore } from '../useTestCasesStore';
import { useRouter } from '../../../hooks/useRouter';
import { alertAction, confirmAction } from '@/components/confirmation/confirmAction';
import projectSidebarStyles from '../../../components/project-sidebar/styles/ProjectSidebar.module.css';
import styles from './ProjectListSidebar.module.css';
import {
  deleteProject as deleteCanonicalProject,
  getProjectUsage,
  patchProject as patchCanonicalProject,
} from '../../projects/projectApi';
import { projectKeys } from '../../projects/projectQueryKeys';
import {
  getProjectDeletionBlockerNotice,
  getProjectDeletionCheckUnavailableNotice,
} from '../../projects/projectLabels';

interface ProjectListSidebarProps {
  currentProjectId: string | null;
  projectHrefBase?: string;
  projectHrefBuilder?: (projectId: string) => string;
  showAllProjects?: boolean;
  allProjectsActive?: boolean;
  allProjectsHref?: string;
  onSelectAllProjects?: () => void;
  onSelectProject: (projectId: string) => void;
  onEditProject: (project: TestCaseProject) => void;
  onArchiveProject: (projectId: string) => void;
  onUnarchiveProject: (projectId: string) => void;
  onProjectsChanged?: () => void;
}

const ALL_PROJECTS_ITEM_ID = '__all-projects__';

const getProjectErrorMessage = (error: unknown) => {
  if (typeof error === 'object' && error && 'responseBody' in error) {
    const responseBody = (error as {
      responseBody?: {
        message?: string;
        summary?: string;
        detail?: string;
        details?: { error?: string };
      };
    }).responseBody;
    return responseBody?.message
      ?? responseBody?.summary
      ?? responseBody?.detail
      ?? responseBody?.details?.error
      ?? (error instanceof Error ? error.message : 'Неизвестная ошибка');
  }

  return error instanceof Error ? error.message : 'Неизвестная ошибка';
};

export const ProjectListSidebar: React.FC<ProjectListSidebarProps> = ({
  currentProjectId,
  projectHrefBase = '/tms/projects',
  projectHrefBuilder,
  showAllProjects = false,
  allProjectsActive = false,
  allProjectsHref,
  onSelectAllProjects,
  onSelectProject,
  onEditProject,
  onArchiveProject,
  onUnarchiveProject,
  onProjectsChanged,
}) => {
  const projectSearchTerm = useTestCasesStore((state) => state.projectSearchTerm);
  const setProjectSearchTerm = useTestCasesStore((state) => state.setProjectSearchTerm);
  const queryClient = useQueryClient();
  const { navigate } = useRouter();
  const lastReorderRef = useRef<string>('');
  const contentRef = useRef<HTMLDivElement>(null);
  const [contentScrollEdges, setContentScrollEdges] = React.useState({ top: false, bottom: false });
  const titleId = `project-list-sidebar-title-${React.useId().replace(/:/g, '')}`;

  const updateContentScrollEdges = useCallback(() => {
    const scrollElement = contentRef.current;

    if (!scrollElement) {
      setContentScrollEdges((current) => (
        current.top || current.bottom ? { top: false, bottom: false } : current
      ));
      return;
    }

    const maxScrollTop = scrollElement.scrollHeight - scrollElement.clientHeight;
    const hasOverflow = maxScrollTop > 1;
    const nextEdges = {
      top: hasOverflow && scrollElement.scrollTop > 1,
      bottom: hasOverflow && scrollElement.scrollTop < maxScrollTop - 1,
    };

    setContentScrollEdges((current) => (
      current.top === nextEdges.top && current.bottom === nextEdges.bottom
        ? current
        : nextEdges
    ));
  }, []);

  const handleContentScroll = useCallback(() => {
    updateContentScrollEdges();
  }, [updateContentScrollEdges]);

  const { data: projects = [], isLoading } = useQuery({
    queryKey: ['testCaseProjects'],
    queryFn: api.getProjects,
  });

  const resolveProjectHref = useCallback((projectId: string) => {
    if (projectHrefBuilder) {
      return projectHrefBuilder(projectId);
    }

    const href = `${projectHrefBase}/${projectId}`;

    if (projectHrefBase !== '/tms/projects' || typeof window === 'undefined') {
      return href;
    }

    const tab = new URLSearchParams(window.location.search).get('tab');
    return tab ? `${href}?tab=${tab}` : href;
  }, [projectHrefBase, projectHrefBuilder]);

  const createProjectMutation = useMutation({
    mutationFn: api.createProjectQuick,
    onSuccess: (newProject) => {
      toast.success('Проект создан');
      void queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
      onProjectsChanged?.();
      navigate(resolveProjectHref(newProject.id));
    },
    onError: (error: Error) => {
      toast.error(`Ошибка создания проекта: ${error.message}`);
    },
  });

  const renameMutation = useMutation({
    mutationFn: ({ projectId, name }: { projectId: string; name: string }) => {
      const project = projects.find((candidate) => candidate.id === projectId);
      if (!project) {
        return Promise.reject(new Error('Проект больше недоступен'));
      }
      return patchCanonicalProject(projectId, {
        expectedUpdatedAt: project.updatedAt,
        name: name.trim(),
      });
    },
    onSuccess: () => {
      toast.success('Проект переименован');
      void queryClient.invalidateQueries({ queryKey: projectKeys.lists() });
      void queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
      onProjectsChanged?.();
    },
    onError: (error: unknown) => {
      toast.error(`Ошибка переименования проекта: ${getProjectErrorMessage(error)}`);
    },
  });

  const deleteMutation = useMutation({
    mutationFn: deleteCanonicalProject,
    onSuccess: () => {
      toast.success('Проект удален');
      void queryClient.invalidateQueries({ queryKey: projectKeys.lists() });
      void queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
      onProjectsChanged?.();
    },
    onError: (error: unknown) => {
      toast.error(`Ошибка удаления проекта: ${getProjectErrorMessage(error)}`);
    },
  });

  const handleArchiveProject = useCallback(async (project: TestCaseProject) => {
    if (await confirmAction(`Архивировать проект "${project.name}"?`)) {
      onArchiveProject(project.id);
    }
  }, [onArchiveProject]);

  const handleUnarchiveProject = useCallback(async (project: TestCaseProject) => {
    if (await confirmAction(`Вернуть проект "${project.name}" из архива?`)) {
      onUnarchiveProject(project.id);
    }
  }, [onUnarchiveProject]);

  const handleDeleteProject = useCallback(async (project: TestCaseProject) => {
    try {
      const usage = await getProjectUsage(project.id);
      if (!usage.deletable) {
        await alertAction(getProjectDeletionBlockerNotice(usage.deletionBlockers));
        return;
      }

      if (await confirmAction(`Удалить проект "${project.name}"? Это действие нельзя отменить.`)) {
        deleteMutation.mutate(project.id);
      }
    } catch {
      await alertAction(getProjectDeletionCheckUnavailableNotice());
    }
  }, [deleteMutation]);

  const handleReorderProjects = useCallback(async (projectIds: string[]) => {
    const requestKey = projectIds.join(',');
    if (lastReorderRef.current === requestKey) {
      return;
    }

    lastReorderRef.current = requestKey;

    try {
      await api.reorderProjects(projectIds);
      toast.success('Порядок проектов сохранен');
      void queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
      onProjectsChanged?.();
    } catch (error) {
      toast.error(`Ошибка сохранения порядка: ${getProjectErrorMessage(error)}`);
      throw error;
    } finally {
      lastReorderRef.current = '';
    }
  }, [onProjectsChanged, queryClient]);

  const handleRenameProject = useCallback((projectId: string, name: string) => {
    renameMutation.mutate({ projectId, name });
  }, [renameMutation]);

  const items = useMemo<NavigationListEntry[]>(() => projects.map((project) => {
    const isArchived = project.status === 'ARCHIVED';

    return {
      id: project.id,
      title: project.name,
      href: resolveProjectHref(project.id),
      description: project.description,
      timestamp: project.updatedAt,
      isMuted: isArchived,
      badge: isArchived ? <Archive size={14} aria-label="В архиве" /> : undefined,
      searchText: [
        project.name,
        project.description ?? '',
        project.status,
        project.jiraProjectKey ?? '',
      ].join(' '),
      actions: [
        {
          key: 'edit',
          label: 'Редактировать',
          icon: <Edit size={16} />,
          onClick: () => onEditProject(project),
        },
        isArchived
          ? {
              key: 'unarchive',
              label: 'Вернуть из архива',
              icon: <ArchiveRestore size={16} />,
              onClick: () => handleUnarchiveProject(project),
            }
          : {
              key: 'archive',
              label: 'Архивировать',
              icon: <Archive size={16} />,
              onClick: () => handleArchiveProject(project),
            },
        {
          key: 'delete',
          label: 'Удалить',
          icon: <Trash size={16} />,
          onClick: () => handleDeleteProject(project),
          variant: 'danger' as const,
        },
      ],
    };
  }), [
    resolveProjectHref,
    handleArchiveProject,
    handleDeleteProject,
    handleUnarchiveProject,
    onEditProject,
    projects,
  ]);
  const allProjectsItem = useMemo<NavigationListEntry>(() => ({
    id: ALL_PROJECTS_ITEM_ID,
    title: 'Все проекты',
    href: allProjectsHref,
    description: 'Файлы и метрики по всей системе',
    leadingIcon: <Boxes size={16} />,
    searchText: 'Все проекты файлы метрики вся система',
  }), [allProjectsHref]);
  const allProjectsMatchesSearch = useMemo(() => {
    const query = projectSearchTerm.trim().toLocaleLowerCase('ru-RU');
    if (!query) return true;
    return `${allProjectsItem.title} ${allProjectsItem.searchText}`
      .toLocaleLowerCase('ru-RU')
      .includes(query);
  }, [allProjectsItem, projectSearchTerm]);

  React.useLayoutEffect(() => {
    updateContentScrollEdges();

    const scrollElement = contentRef.current;
    if (!scrollElement || typeof ResizeObserver === 'undefined') {
      return undefined;
    }

    const resizeObserver = new ResizeObserver(updateContentScrollEdges);
    resizeObserver.observe(scrollElement);
    if (scrollElement.firstElementChild instanceof Element) {
      resizeObserver.observe(scrollElement.firstElementChild);
    }

    return () => resizeObserver.disconnect();
  }, [isLoading, items.length, projectSearchTerm, updateContentScrollEdges]);

  const sidebarClasses = [
    projectSidebarStyles.sidebar,
    styles.sidebar,
  ].filter(Boolean).join(' ');
  const contentFrameClasses = [
    styles.sidebarContentFrame,
    contentScrollEdges.top ? styles.sidebarContentScrolledTop : '',
    contentScrollEdges.bottom ? styles.sidebarContentScrolledBottom : '',
  ].filter(Boolean).join(' ');

  return (
    <aside
      className={sidebarClasses}
      aria-labelledby={titleId}
    >
      <ProjectSidebarHeader
        title="Проекты"
        titleId={titleId}
        layout="searchAction"
        searchValue={projectSearchTerm}
        onSearchChange={setProjectSearchTerm}
        searchPlaceholder="Поиск проектов..."
        searchAriaLabel="Поиск проектов"
        createActionLabel="Создать проект"
        isCreating={createProjectMutation.isPending}
        onCreate={() => createProjectMutation.mutate()}
      />

      <div className={contentFrameClasses}>
        <StorybookScrollArea
          ref={contentRef}
          className={`${projectSidebarStyles.content} ${styles.sidebarContent}`}
          onScroll={handleContentScroll}
          data-sidebar-scroll-behavior="native"
        >
          {showAllProjects && allProjectsMatchesSearch && (
            <div className={styles.allProjectsEntry}>
              <NavigationList
                items={[allProjectsItem]}
                isLoading={false}
                activeItemId={allProjectsActive ? ALL_PROJECTS_ITEM_ID : null}
                searchTerm=""
                titleTypography="compact"
                emptyLabel=""
                emptySearchLabel=""
                fallbackDescription=""
                loadingLabel=""
                highlightCacheKey="all-projects-list"
                getItemUrl={(item) => item.href}
                onNavigate={() => onSelectAllProjects?.()}
              />
            </div>
          )}
          <NavigationList
            items={items}
            isLoading={isLoading}
            activeItemId={currentProjectId}
            searchTerm={projectSearchTerm}
            titleTypography="compact"
            emptyLabel="Нет проектов."
            emptySearchLabel="Проекты не найдены."
            fallbackDescription="Нет описания"
            loadingLabel="Загрузка проектов"
            highlightCacheKey="tms-project-list"
            getItemUrl={(item) => item.href}
            onNavigate={onSelectProject}
            onRename={handleRenameProject}
            onReorder={handleReorderProjects}
          />
        </StorybookScrollArea>
      </div>
    </aside>
  );
};
