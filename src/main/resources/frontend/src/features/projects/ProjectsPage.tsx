import React, { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Archive, ExternalLink, FolderKanban, Loader2, Pencil, Plus, RotateCcw } from 'lucide-react';
import toast from 'react-hot-toast';
import {
  Button,
  FormGroup,
  Heading,
  Input,
  ModalOverlay,
  ProjectSidebar,
  SectionHeader,
  Select,
  SidebarToggleButton,
  Textarea,
} from '../../components';
import { Content, SidebarLayoutShell } from '../../components/containers';
import { confirmAction } from '../../components/confirmation/confirmAction';
import { useRouter } from '../../hooks/useRouter';
import * as projectApi from './projectApi';
import type { Project, ProjectFormData, ProjectStatusFilter } from './projectTypes';
import styles from './ProjectsPage.module.css';

const EMPTY_FORM: ProjectFormData = { name: '', description: '', confluenceUrl: '', jiraProjectKey: '' };
const STATUS_OPTIONS = [
  { value: 'ACTIVE', label: 'Активные' },
  { value: 'ARCHIVED', label: 'Архивные' },
  { value: 'ALL', label: 'Все' },
];

const getProjectId = (pathname: string) => pathname.match(/^\/projects\/([a-f0-9-]+)$/i)?.[1] ?? null;
const getProjectPath = (id: string) => `/projects/${id}`;
const formatDate = (value: string) => new Intl.DateTimeFormat('ru-RU', { dateStyle: 'medium' }).format(new Date(value));

export const ProjectsPage: React.FC = () => {
  const { navigate, pathname, search, replace } = useRouter();
  const queryClient = useQueryClient();
  const projectId = getProjectId(pathname);
  const query = useMemo(() => new URLSearchParams(search), [search]);
  const status = (['ACTIVE', 'ARCHIVED', 'ALL'].includes(query.get('status') ?? '')
    ? query.get('status')
    : 'ACTIVE') as ProjectStatusFilter;
  const [sidebarSearch, setSidebarSearch] = useState('');
  const [isEditorOpen, setEditorOpen] = useState(false);
  const [editingProject, setEditingProject] = useState<Project | null>(null);
  const [form, setForm] = useState<ProjectFormData>(EMPTY_FORM);

  const listQuery = useQuery({
    queryKey: ['projects', status],
    queryFn: () => projectApi.getProjects(status),
  });
  const detailQuery = useQuery({
    queryKey: ['project', projectId],
    queryFn: () => projectApi.getProject(projectId!),
    enabled: Boolean(projectId),
  });

  const invalidateProjects = () => queryClient.invalidateQueries({ queryKey: ['projects'] });
  const saveMutation = useMutation({
    mutationFn: () => editingProject
      ? projectApi.updateProject(editingProject.id, form)
      : projectApi.createProject(form),
    onSuccess: (project) => {
      invalidateProjects();
      queryClient.setQueryData(['project', project.id], project);
      toast.success(editingProject ? 'Проект обновлён' : 'Проект создан');
      setEditorOpen(false);
      if (!editingProject) {
        navigate(getProjectPath(project.id));
      }
    },
    onError: (error: Error) => toast.error(error.message),
  });
  const statusMutation = useMutation({
    mutationFn: ({ id, archived }: { id: string; archived: boolean }) => archived
      ? projectApi.archiveProject(id)
      : projectApi.restoreProject(id),
    onSuccess: (_result, { archived }) => {
      invalidateProjects();
      if (projectId) {
        queryClient.invalidateQueries({ queryKey: ['project', projectId] });
      }
      toast.success(archived ? 'Проект архивирован' : 'Проект восстановлен');
    },
    onError: (error: Error) => toast.error(error.message),
  });

  useEffect(() => {
    if (!isEditorOpen) {
      return;
    }

    setForm(editingProject ? {
      name: editingProject.name,
      description: editingProject.description ?? '',
      confluenceUrl: editingProject.confluenceUrl ?? '',
      jiraProjectKey: editingProject.jiraProjectKey ?? '',
    } : EMPTY_FORM);
  }, [editingProject, isEditorOpen]);

  const sidebarItems = useMemo(() => (listQuery.data ?? []).map((project) => ({
    id: project.id,
    title: project.name,
    href: getProjectPath(project.id),
    description: [
      project.description,
      project.jiraProjectKey ? `Jira: ${project.jiraProjectKey}` : null,
    ].filter(Boolean).join(' · ') || undefined,
    archived: project.status === 'ARCHIVED',
    archivedLabel: 'В архиве',
    metrics: [{
      key: 'test-cases',
      label: 'Тест-кейсы',
      value: project.totalTestCases,
    }],
  })), [listQuery.data]);

  const updateStatus = (nextStatus: ProjectStatusFilter) => {
    const params = new URLSearchParams(search);
    params.delete('q');
    if (nextStatus === 'ACTIVE') {
      params.delete('status');
    } else {
      params.set('status', nextStatus);
    }
    replace(`${pathname}${params.toString() ? `?${params.toString()}` : ''}`);
  };

  const openCreate = () => {
    setEditingProject(null);
    setEditorOpen(true);
  };
  const openEdit = (project: Project) => {
    setEditingProject(project);
    setEditorOpen(true);
  };
  const changeStatus = async (project: Project) => {
    const archive = project.status === 'ACTIVE';
    const confirmed = await confirmAction({
      title: archive ? 'Архивировать проект?' : 'Восстановить проект?',
      message: archive
        ? 'Проект останется доступен в архиве.'
        : 'Проект снова станет активным.',
      confirmLabel: archive ? 'Архивировать' : 'Восстановить',
      tone: archive ? 'warning' : 'neutral',
    });
    if (confirmed) {
      statusMutation.mutate({ id: project.id, archived: archive });
    }
  };

  const renderEditor = () => (
    <ModalOverlay
      isOpen={isEditorOpen}
      onClose={() => setEditorOpen(false)}
      title={editingProject ? 'Редактировать проект' : 'Новый проект'}
    >
      <form className={styles.form} onSubmit={(event) => { event.preventDefault(); saveMutation.mutate(); }}>
        <FormGroup label="Название" required>
          <Input
            aria-label="Название проекта"
            value={form.name}
            required
            maxLength={255}
            onChange={(event) => setForm({ ...form, name: event.target.value })}
          />
        </FormGroup>
        <FormGroup label="Описание">
          <Textarea
            aria-label="Описание проекта"
            value={form.description}
            rows={4}
            onChange={(event) => setForm({ ...form, description: event.target.value })}
          />
        </FormGroup>
        <FormGroup label="Confluence URL">
          <Input
            aria-label="Confluence URL"
            type="url"
            value={form.confluenceUrl}
            onChange={(event) => setForm({ ...form, confluenceUrl: event.target.value })}
          />
        </FormGroup>
        <FormGroup label="Jira project key">
          <Input
            aria-label="Jira project key"
            value={form.jiraProjectKey}
            maxLength={50}
            onChange={(event) => setForm({ ...form, jiraProjectKey: event.target.value })}
          />
        </FormGroup>
        <div className={styles.formActions}>
          <Button type="button" variant="outline" onClick={() => setEditorOpen(false)}>
            Отмена
          </Button>
          <Button type="submit" loading={saveMutation.isPending}>
            Сохранить
          </Button>
        </div>
      </form>
    </ModalOverlay>
  );

  const renderCatalogState = () => {
    if (listQuery.isLoading) {
      return (
        <div className={styles.state}>
          <Loader2 className="animate-spin" size={32} />
          <span>Загрузка проектов…</span>
        </div>
      );
    }

    if (listQuery.isError) {
      return <div className={styles.state}>Не удалось загрузить каталог проектов.</div>;
    }

    if (listQuery.data?.length === 0) {
      return (
        <div className={styles.state}>
          <FolderKanban size={48} aria-hidden="true" />
          <Heading level={3}>Нет проектов</Heading>
          <p>Создайте первый проект, чтобы объединить тестирование, задачи и аудит.</p>
          <Button icon={<Plus size={16} />} onClick={openCreate}>Создать проект</Button>
        </div>
      );
    }

    return (
      <div className={styles.state}>
        <FolderKanban size={48} aria-hidden="true" />
        <Heading level={3}>Выберите проект</Heading>
        <p>Откройте проект из списка слева, чтобы посмотреть его данные и перейти в связанные разделы.</p>
      </div>
    );
  };

  const renderProjectContent = () => {
    if (detailQuery.isLoading) {
      return (
        <div className={styles.state}>
          <Loader2 className="animate-spin" size={32} />
          <span>Загрузка проекта…</span>
        </div>
      );
    }

    if (detailQuery.isError || !detailQuery.data) {
      return <div className={styles.state}>Не удалось загрузить проект.</div>;
    }

    const project = detailQuery.data;
    const isArchived = project.status === 'ARCHIVED';

    return (
      <div className={styles.detailWorkspace}>
        <SectionHeader
          className={styles.detailHeader}
          title={<Heading level={2}>{project.name}</Heading>}
          subtitle={`Обновлён ${formatDate(project.updatedAt)}`}
          actions={(
            <div className={styles.projectActions}>
              <Button variant="outline" icon={<Pencil size={16} />} onClick={() => openEdit(project)}>
                Редактировать
              </Button>
              <Button
                variant="outline"
                icon={isArchived ? <RotateCcw size={16} /> : <Archive size={16} />}
                loading={statusMutation.isPending}
                onClick={() => changeStatus(project)}
              >
                {isArchived ? 'Восстановить' : 'Архивировать'}
              </Button>
            </div>
          )}
        />

        <div className={styles.detailsGrid}>
          <Content variant="section" className={styles.detailsSection}>
            <Heading level={3}>О проекте</Heading>
            <p className={styles.description}>
              {project.description || 'Описание не добавлено.'}
            </p>
            <dl className={styles.metadata}>
              <dt>Статус</dt>
              <dd>{isArchived ? 'Архивирован' : 'Активен'}</dd>
              <dt>Jira</dt>
              <dd>{project.jiraProjectKey || 'Не указано'}</dd>
              <dt>Confluence</dt>
              <dd>
                {project.confluenceUrl ? (
                  <a className={styles.externalLink} href={project.confluenceUrl} target="_blank" rel="noreferrer">
                    Открыть страницу <ExternalLink size={14} aria-hidden="true" />
                  </a>
                ) : 'Не указано'}
              </dd>
              <dt>Создан</dt>
              <dd>{formatDate(project.createdAt)}</dd>
            </dl>
          </Content>

          <Content variant="section" className={styles.detailsSection}>
            <Heading level={3}>Связанные разделы</Heading>
            <div className={styles.integrationActions}>
              <Button variant="outline" onClick={() => navigate(`/tms/projects/${project.id}`)}>Тестирование</Button>
              <Button variant="outline" onClick={() => navigate(`/issues/projects/${project.id}`)}>Задачи</Button>
              <Button variant="outline" onClick={() => navigate(`/ai-agent-testing/push-quality?projectId=${project.id}`)}>Push Quality</Button>
              <Button variant="outline" onClick={() => navigate(`/audit?projectId=${project.id}`)}>Аудит</Button>
            </div>
            <dl className={styles.metadata}>
              <dt>Всего тест-кейсов</dt>
              <dd>{project.totalTestCases}</dd>
              <dt>Активных</dt>
              <dd>{project.activeTestCases}</dd>
              <dt>Черновиков</dt>
              <dd>{project.draftTestCases}</dd>
            </dl>
          </Content>
        </div>
      </div>
    );
  };

  return (
    <main className={styles.page}>
      <SidebarLayoutShell
        header={(
          <SectionHeader
            className={styles.pageHeader}
            isPageHeader
            icon={<SidebarToggleButton sidebarLabel="список проектов" />}
            title={<Heading level={2}>Проекты</Heading>}
            actions={(
              <Select
                className={styles.statusFilter}
                selectSize="small"
                value={status}
                options={STATUS_OPTIONS}
                aria-label="Статус проектов"
                onChange={(event) => updateStatus(event.target.value as ProjectStatusFilter)}
              />
            )}
          />
        )}
        sidebar={(
          <ProjectSidebar
            className={styles.sidebar}
            title="Проекты"
            items={sidebarItems}
            activeId={projectId}
            isLoading={listQuery.isLoading}
            searchValue={sidebarSearch}
            onSearchChange={setSidebarSearch}
            searchPlaceholder="Поиск проектов…"
            searchAriaLabel="Поиск проектов"
            emptyText={listQuery.isError ? 'Не удалось загрузить каталог.' : 'Нет проектов.'}
            emptySearchText="Проекты не найдены."
            createActionLabel="Создать проект"
            isCreating={saveMutation.isPending && !editingProject}
            onCreate={openCreate}
            onSelect={(id) => navigate(getProjectPath(id))}
            ariaLabel="Список проектов"
          />
        )}
        persistenceKey="projects-catalog"
        workspaceClassName={styles.workspace}
        contentClassName={styles.content}
      >
        {projectId ? renderProjectContent() : renderCatalogState()}
      </SidebarLayoutShell>
      {renderEditor()}
    </main>
  );
};
