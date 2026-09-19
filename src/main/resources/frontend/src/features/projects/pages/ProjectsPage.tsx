import {useEffect, useMemo, useState} from 'react';
import {useRouter} from '../../../hooks/useRouter';
import {Button, SearchInput, Select} from '../../../components';
import {PageHeader} from '../../../components/containers';
import {DataTableToolbar} from '../../../components/table-toolbar';
import {alertAction, confirmAction} from '../../../components/confirmation/confirmAction';
import toast from 'react-hot-toast';
import * as projectApi from '../projectApi';
import {useProjectCommands} from '../hooks/useProjectCommands';
import {useProjectList} from '../hooks/useProjectResources';
import {getProjectDeletionBlockerNotice} from '../projectLabels';
import {
  getProjectListPath,
  getProjectPath,
  parseProjectFilters,
} from '../projectNavigation';
import type {Project, ProjectFilters, ProjectFormData} from '../projectTypes';
import {ProjectFormModal, toCreateProjectRequest, toPatchProjectRequest} from '../components/ProjectFormModal';
import {ProjectList} from '../components/ProjectList';
import styles from '../ProjectsPage.module.css';

const STATUS_OPTIONS = [
  {value: 'ACTIVE', label: 'Активные'},
  {value: 'ARCHIVED', label: 'Архив'},
  {value: 'ALL', label: 'Все'},
];
const SORT_OPTIONS = [
  {value: 'updatedAt', label: 'Обновлён'},
  {value: 'name', label: 'Название'},
  {value: 'createdAt', label: 'Создан'},
];
const DIRECTION_OPTIONS = [
  {value: 'desc', label: 'По убыванию'},
  {value: 'asc', label: 'По возрастанию'},
];

const isSameFilters = (left: ProjectFilters, right: ProjectFilters): boolean => (
  left.status === right.status
  && left.q === right.q
  && left.sort === right.sort
  && left.direction === right.direction
  && left.page === right.page
  && left.limit === right.limit
);

export const ProjectsCatalogPage = () => {
  const {pathname, search, navigate, replace} = useRouter();
  const filters = useMemo(() => parseProjectFilters(search), [search]);
  const [searchDraft, setSearchDraft] = useState(filters.q);
  const [isModalOpen, setModalOpen] = useState(false);
  const [editingProject, setEditingProject] = useState<Project | null>(null);
  const [submitError, setSubmitError] = useState<ReturnType<typeof projectApi.getProjectApiError> | null>(null);
  const [pendingProjectId, setPendingProjectId] = useState<string | null>(null);
  const [pendingAction, setPendingAction] = useState<'archive' | 'restore' | 'delete' | null>(null);
  const listQuery = useProjectList(filters);
  const commands = useProjectCommands();

  useEffect(() => setSearchDraft(filters.q), [filters.q]);

  useEffect(() => {
    if (searchDraft === filters.q) return undefined;
    const timeoutId = window.setTimeout(() => {
      const next = {...filters, q: searchDraft.trim(), page: 0};
      replace(getProjectListPath(next));
    }, 300);
    return () => window.clearTimeout(timeoutId);
  }, [filters, replace, searchDraft]);

  const updateFilters = (changes: Partial<ProjectFilters>) => {
    const next = {...filters, ...changes, page: changes.page ?? 0};
    replace(getProjectListPath(next));
  };

  const resetFilters = () => replace('/projects');
  const listReturnPath = `${pathname}${search}`;

  const openCreate = () => {
    setSubmitError(null);
    setEditingProject(null);
    setModalOpen(true);
  };

  const openEdit = (project: Project) => {
    setSubmitError(null);
    setEditingProject(project);
    setModalOpen(true);
  };

  const closeModal = () => {
    setModalOpen(false);
    setSubmitError(null);
    setEditingProject(null);
  };

  const handleSubmit = (form: ProjectFormData, initialForm: ProjectFormData) => {
    setSubmitError(null);
    if (editingProject) {
      const data = toPatchProjectRequest(initialForm, form, editingProject.updatedAt);
      if (Object.keys(data).length === 1) {
        closeModal();
        return;
      }
      commands.patch.mutate(
        {id: editingProject.id, data},
        {
          onSuccess: (project) => {
            toast.success('Проект обновлён');
            closeModal();
            navigate(getProjectPath(project.id, listReturnPath));
          },
          onError: (error) => setSubmitError(projectApi.getProjectApiError(error)),
        },
      );
      return;
    }

    commands.create.mutate(toCreateProjectRequest(form), {
      onSuccess: (project) => {
        toast.success('Проект создан');
        closeModal();
        navigate(getProjectPath(project.id));
      },
      onError: (error) => setSubmitError(projectApi.getProjectApiError(error)),
    });
  };

  const changeStatus = async (project: Project, action: 'archive' | 'restore') => {
    const confirmed = await confirmAction({
      title: action === 'archive' ? 'Архивировать проект?' : 'Восстановить проект?',
      message: action === 'archive'
        ? 'Данные проекта сохранятся, но он исчезнет из списка активных проектов.'
        : 'Проект снова станет доступен для новых операций.',
      confirmLabel: action === 'archive' ? 'Архивировать' : 'Восстановить',
      tone: action === 'archive' ? 'warning' : 'neutral',
    });
    if (!confirmed) return;

    setPendingProjectId(project.id);
    setPendingAction(action);
    const mutation = action === 'archive' ? commands.archive : commands.restore;
    mutation.mutate(project.id, {
      onSuccess: () => toast.success(action === 'archive' ? 'Проект архивирован' : 'Проект восстановлен'),
      onError: (error) => toast.error(projectApi.getProjectApiError(error).message),
      onSettled: () => {
        setPendingProjectId(null);
        setPendingAction(null);
      },
    });
  };

  const deleteProject = async (project: Project) => {
    if (!project.capabilities.delete) return;
    setPendingProjectId(project.id);
    setPendingAction('delete');
    let mutationStarted = false;
    try {
      const usage = await projectApi.getProjectUsage(project.id);
      if (!usage.deletable) {
        const notice = getProjectDeletionBlockerNotice(usage.deletionBlockers);
        await alertAction({
          title: notice.title,
          message: notice.message,
        });
        return;
      }
      const confirmed = await confirmAction({
        title: 'Удалить проект?',
        message: 'Удаление необратимо. Убедитесь, что проект действительно пуст.',
        confirmLabel: 'Удалить',
        tone: 'danger',
      });
      if (!confirmed) return;

      mutationStarted = true;
      commands.remove.mutate(project.id, {
        onSuccess: () => {
          toast.success('Проект удалён');
        },
        onError: async (error) => {
          const info = projectApi.getProjectApiError(error);
          if (info.code === 'PROJECT_IN_USE') {
            const latestUsage = await projectApi
              .getProjectUsage(project.id)
              .catch(() => null);
            void listQuery.refetch();
            const blockers = latestUsage?.deletionBlockers ?? [];
            const blockerText = blockers.length > 0
              ? ` Связи: ${blockers.map((blocker) => blocker.label).join(', ')}.`
              : '';
            await alertAction({
              title: 'Удаление недоступно',
              message: `${info.message}${blockerText}`,
            });
          } else {
            toast.error(info.message);
          }
        },
        onSettled: () => {
          setPendingProjectId(null);
          setPendingAction(null);
        },
      });
    } catch (error) {
      toast.error(projectApi.getProjectApiError(error).message);
    } finally {
      if (!mutationStarted) {
        setPendingProjectId(null);
        setPendingAction(null);
      }
    }
  };

  const updatePage = (page: number) => updateFilters({page});
  const hasActiveSearch = !isSameFilters(filters, parseProjectFilters(''));

  return (
    <main className={styles.page}>
      <PageHeader
        title="Проекты"
        subtitle="Каталог доступных проектов и их состояния"
        actions={listQuery.data?.canCreate === true
          ? <Button type="button" onClick={openCreate}>Создать проект</Button>
          : undefined}
      />
      <DataTableToolbar
        className={styles.toolbar}
        left={(
          <div className={styles.toolbarControls}>
            <SearchInput
              value={searchDraft}
              onChange={setSearchDraft}
              placeholder="Поиск по названию, описанию или Jira key"
              aria-label="Поиск проектов"
              wrapperClassName={styles.search}
            />
            <Select
              selectSize="small"
              value={filters.status}
              options={STATUS_OPTIONS}
              aria-label="Фильтр статуса проектов"
              onChange={(event) => updateFilters({status: event.target.value as ProjectFilters['status']})}
            />
            <span className={styles.resultCount} aria-live="polite">
              {listQuery.data ? `${listQuery.data.totalItems} ${listQuery.data.totalItems === 1 ? 'проект' : 'проектов'}` : '—'}
            </span>
          </div>
        )}
        right={(
          <div className={styles.toolbarControls}>
            <Select
              selectSize="small"
              value={filters.sort}
              options={SORT_OPTIONS}
              aria-label="Сортировка проектов"
              onChange={(event) => updateFilters({sort: event.target.value as ProjectFilters['sort']})}
            />
            <Select
              selectSize="small"
              value={filters.direction}
              options={DIRECTION_OPTIONS}
              aria-label="Направление сортировки"
              onChange={(event) => updateFilters({direction: event.target.value as ProjectFilters['direction']})}
            />
          </div>
        )}
      />
      <section className={styles.listArea}>
        <ProjectList
          data={listQuery.data}
          hasFilters={hasActiveSearch}
          isLoading={listQuery.isLoading}
          isFetching={listQuery.isFetching}
          isError={listQuery.isError}
          onRetry={() => { void listQuery.refetch(); }}
          onResetFilters={resetFilters}
          onOpen={(project) => navigate(getProjectPath(project.id, listReturnPath))}
          onEdit={openEdit}
          onArchive={(project) => { void changeStatus(project, 'archive'); }}
          onRestore={(project) => { void changeStatus(project, 'restore'); }}
          onDelete={(project) => { void deleteProject(project); }}
          pendingProjectId={pendingProjectId}
          pendingAction={pendingAction}
        />
        {listQuery.data && listQuery.data.totalPages > 1 && (
          <div className={styles.paginationControls}>
            <Button type="button" variant="outline" disabled={!listQuery.data.hasPrevious} onClick={() => updatePage(filters.page - 1)}>Назад</Button>
            <span>Страница {listQuery.data.page + 1} из {listQuery.data.totalPages}</span>
            <Button type="button" variant="outline" disabled={!listQuery.data.hasNext} onClick={() => updatePage(filters.page + 1)}>Далее</Button>
          </div>
        )}
        {hasActiveSearch && listQuery.data?.items.length === 0 && (
          <div className={styles.visuallyHidden}>Фильтры можно сбросить кнопкой в пустом состоянии.</div>
        )}
      </section>
      <ProjectFormModal
        isOpen={isModalOpen}
        mode={editingProject ? 'edit' : 'create'}
        project={editingProject}
        isSubmitting={commands.create.isPending || commands.patch.isPending}
        error={submitError}
        onClose={closeModal}
        onSubmit={handleSubmit}
      />
    </main>
  );
};
