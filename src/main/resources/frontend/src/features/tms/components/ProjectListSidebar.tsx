import React, { useCallback, useMemo, useRef } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Archive, ArchiveRestore, CheckCircle, Clock, Edit, FileText, Folder, Trash } from 'lucide-react';
import { ProjectSidebar } from '../../../components/project-sidebar';
import type { ProjectSidebarItem as ProjectSidebarModel } from '../../../components/project-sidebar';
import * as api from '../api/testCaseApi';
import { TestCaseProject } from '../types';
import { useTestCasesStore } from '../useTestCasesStore';
import { formatChatDateSmart } from '../../../utils/formatters';
import { useRouter } from '../../../hooks/useRouter';

interface ProjectListSidebarProps {
  currentProjectId: string | null;
  projectHrefBase?: string;
  onSelectProject: (projectId: string) => void;
  onEditProject: (project: TestCaseProject) => void;
  onArchiveProject: (projectId: string) => void;
  onUnarchiveProject: (projectId: string) => void;
}

const getProjectErrorMessage = (error: unknown) => {
  if (error instanceof Error) {
    return error.message;
  }

  if (typeof error === 'object' && error && 'responseBody' in error) {
    const responseBody = (error as { responseBody?: { message?: string } }).responseBody;
    return responseBody?.message ?? 'Неизвестная ошибка';
  }

  return 'Неизвестная ошибка';
};

export const ProjectListSidebar: React.FC<ProjectListSidebarProps> = ({
  currentProjectId,
  projectHrefBase = '/tms/projects',
  onSelectProject,
  onEditProject,
  onArchiveProject,
  onUnarchiveProject,
}) => {
  const projectSearchTerm = useTestCasesStore((state) => state.projectSearchTerm);
  const setProjectSearchTerm = useTestCasesStore((state) => state.setProjectSearchTerm);
  const queryClient = useQueryClient();
  const { navigate } = useRouter();
  const lastReorderRef = useRef<string>('');

  const { data: projects = [], isLoading } = useQuery({
    queryKey: ['testCaseProjects'],
    queryFn: api.getProjects,
  });

  const createProjectMutation = useMutation({
    mutationFn: api.createProjectQuick,
    onSuccess: (newProject) => {
      toast.success('Проект создан');
      queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
      navigate(`${projectHrefBase}/${newProject.id}`);
    },
    onError: (error: Error) => {
      toast.error(`Ошибка создания проекта: ${error.message}`);
    },
  });

  const deleteMutation = useMutation({
    mutationFn: api.deleteProject,
    onSuccess: () => {
      toast.success('Проект удален');
      queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
    },
    onError: (error: Error) => {
      toast.error(`Ошибка удаления проекта: ${error.message}`);
    },
  });

  const handleArchiveProject = useCallback((project: TestCaseProject) => {
    if (confirm(`Архивировать проект "${project.name}"?`)) {
      onArchiveProject(project.id);
    }
  }, [onArchiveProject]);

  const handleUnarchiveProject = useCallback((project: TestCaseProject) => {
    if (confirm(`Вернуть проект "${project.name}" из архива?`)) {
      onUnarchiveProject(project.id);
    }
  }, [onUnarchiveProject]);

  const handleDeleteProject = useCallback((project: TestCaseProject) => {
    if (confirm(`Удалить проект "${project.name}"? Это действие нельзя отменить.`)) {
      deleteMutation.mutate(project.id);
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
      queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
    } catch (error) {
      toast.error(`Ошибка сохранения порядка: ${getProjectErrorMessage(error)}`);
      throw error;
    } finally {
      lastReorderRef.current = '';
    }
  }, [queryClient]);

  const items = useMemo<ProjectSidebarModel[]>(() => projects.map((project) => {
    const isArchived = project.status === 'ARCHIVED';

    return {
      id: project.id,
      title: project.name,
      href: `${projectHrefBase}/${project.id}`,
      description: project.description,
      archived: isArchived,
      archivedLabel: 'В архиве',
      icon: <Folder size={16} />,
      trailingText: formatChatDateSmart(project.updatedAt),
      metrics: [
        {
          key: 'total',
          label: 'Всего тест-кейсов',
          value: project.totalTestCases,
          icon: <FileText size={12} />,
        },
        {
          key: 'active',
          label: 'Активные',
          value: project.activeTestCases,
          icon: <CheckCircle size={12} />,
        },
        {
          key: 'draft',
          label: 'Черновики',
          value: project.draftTestCases,
          icon: <Clock size={12} />,
        },
      ],
      actions: [
        {
          key: 'edit',
          label: 'Редактировать',
          icon: <Edit size={14} />,
          onClick: () => onEditProject(project),
        },
        isArchived
          ? {
              key: 'unarchive',
              label: 'Вернуть из архива',
              icon: <ArchiveRestore size={14} />,
              onClick: () => handleUnarchiveProject(project),
            }
          : {
              key: 'archive',
              label: 'Архивировать',
              icon: <Archive size={14} />,
              onClick: () => handleArchiveProject(project),
            },
        {
          key: 'delete',
          label: 'Удалить',
          icon: <Trash size={14} />,
          onClick: () => handleDeleteProject(project),
          variant: 'danger' as const,
        },
      ],
    };
  }), [
    handleArchiveProject,
    handleDeleteProject,
    handleUnarchiveProject,
    onEditProject,
    projectHrefBase,
    projects,
  ]);

  return (
    <ProjectSidebar
      title="Проекты"
      ariaLabel="Список проектов"
      items={items}
      activeId={currentProjectId}
      isLoading={isLoading}
      searchValue={projectSearchTerm}
      onSearchChange={setProjectSearchTerm}
      searchPlaceholder="Поиск проектов..."
      searchAriaLabel="Поиск проектов"
      emptyText="Нет проектов."
      emptySearchText="Проекты не найдены."
      createActionLabel="Создать проект"
      isCreating={createProjectMutation.isPending}
      onCreate={() => createProjectMutation.mutate()}
      onSelect={onSelectProject}
      onReorder={handleReorderProjects}
    />
  );
};
