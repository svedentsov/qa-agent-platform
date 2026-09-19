import {useMemo, useState} from 'react';
import {ArrowLeft, Copy, ExternalLink} from 'lucide-react';
import {Button, Heading} from '../../../components';
import {Content, PageHeader} from '../../../components/containers';
import {alertAction, confirmAction} from '../../../components/confirmation/confirmAction';
import {useRouter} from '../../../hooks/useRouter';
import toast from 'react-hot-toast';
import * as projectApi from '../projectApi';
import {useProjectCommands} from '../hooks/useProjectCommands';
import {useProjectDetail, useProjectUsage} from '../hooks/useProjectResources';
import {sanitizeProjectReturnTo} from '../projectNavigation';
import {getProjectDeletionBlockerNotice} from '../projectLabels';
import type {ProjectDetail, ProjectFormData} from '../projectTypes';
import {ProjectActions} from '../components/ProjectActions';
import {ProjectFormModal, toPatchProjectRequest} from '../components/ProjectFormModal';
import {ProjectStatusBadge} from '../components/ProjectStatusBadge';
import {ProjectUsageList} from '../components/ProjectUsageList';
import styles from '../ProjectsPage.module.css';

const formatDate = (value: string): string => {
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? '—'
    : new Intl.DateTimeFormat('ru-RU', {dateStyle: 'medium', timeStyle: 'short'}).format(date);
};

const safeExternalHref = (value: string | null): string | null => {
  if (!value) return null;
  try {
    const url = new URL(value);
    return ['http:', 'https:'].includes(url.protocol) ? url.toString() : null;
  } catch {
    return null;
  }
};

const notFoundMessage = 'Проект не найден';

export const ProjectDetailsPage = ({projectId}: {projectId: string | null}) => {
  const {navigate, search} = useRouter();
  const [isModalOpen, setModalOpen] = useState(false);
  const [editSnapshot, setEditSnapshot] = useState<ProjectDetail | null>(null);
  const [submitError, setSubmitError] = useState<ReturnType<typeof projectApi.getProjectApiError> | null>(null);
  const [pendingAction, setPendingAction] = useState<'archive' | 'restore' | 'delete' | 'edit' | null>(null);
  const detailQuery = useProjectDetail(projectId);
  const usageQuery = useProjectUsage(projectId);
  const commands = useProjectCommands();
  const detail = detailQuery.data;
  const returnTo = useMemo(() => {
    return sanitizeProjectReturnTo(new URLSearchParams(search).get('returnTo'));
  }, [search]);

  const closeModal = () => {
    setModalOpen(false);
    setSubmitError(null);
    setEditSnapshot(null);
  };

  const changeStatus = async (action: 'archive' | 'restore') => {
    if (!detail) return;
    const confirmed = await confirmAction({
      title: action === 'archive' ? 'Архивировать проект?' : 'Восстановить проект?',
      message: action === 'archive'
        ? 'Данные проекта сохранятся, но новые операции будут недоступны.'
        : 'Проект снова станет активным.',
      confirmLabel: action === 'archive' ? 'Архивировать' : 'Восстановить',
      tone: action === 'archive' ? 'warning' : 'neutral',
    });
    if (!confirmed) return;

    setPendingAction(action);
    const mutation = action === 'archive' ? commands.archive : commands.restore;
    mutation.mutate(detail.id, {
      onSuccess: () => toast.success(action === 'archive' ? 'Проект архивирован' : 'Проект восстановлен'),
      onError: (error) => toast.error(projectApi.getProjectApiError(error).message),
      onSettled: () => setPendingAction(null),
    });
  };

  const deleteProject = async () => {
    if (!detail || !detail.capabilities.delete) return;
    setPendingAction('delete');
    try {
      const usage = await usageQuery.refetch();
      if (!usage.data?.deletable) {
        setPendingAction(null);
        const notice = getProjectDeletionBlockerNotice(usage.data?.deletionBlockers ?? []);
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
      if (!confirmed) {
        setPendingAction(null);
        return;
      }
      commands.remove.mutate(detail.id, {
        onSuccess: () => {
          toast.success('Проект удалён');
          navigate('/projects');
        },
        onError: async (error) => {
          const info = projectApi.getProjectApiError(error);
          setPendingAction(null);
          if (info.code === 'PROJECT_IN_USE') {
            const latestUsage = await usageQuery.refetch();
            void detailQuery.refetch();
            const blockers = latestUsage.data?.deletionBlockers ?? [];
            const blockerText = blockers.length > 0
              ? ` Связи: ${blockers.map((blocker) => blocker.label).join(', ')}.`
              : '';
            await alertAction({
              title: 'Удаление не выполнено',
              message: `${info.message}${blockerText}`,
            });
            return;
          }
          await alertAction({title: 'Удаление не выполнено', message: info.message});
        },
        onSettled: () => setPendingAction(null),
      });
    } catch (error) {
      setPendingAction(null);
      toast.error(projectApi.getProjectApiError(error).message);
    }
  };

  const openEdit = () => {
    if (!detail) return;
    setSubmitError(null);
    setEditSnapshot(detail);
    setModalOpen(true);
  };

  const handleSubmit = (form: ProjectFormData, initialForm: ProjectFormData) => {
    const patchSnapshot = editSnapshot ?? detail;
    if (!patchSnapshot) return;
    setSubmitError(null);
    const data = toPatchProjectRequest(initialForm, form, patchSnapshot.updatedAt);
    if (Object.keys(data).length === 1) {
      closeModal();
      return;
    }
    setPendingAction('edit');
    commands.patch.mutate(
      {id: patchSnapshot.id, data},
      {
        onSuccess: () => {
          toast.success('Проект обновлён');
          setPendingAction(null);
          closeModal();
        },
        onError: (error) => {
          setPendingAction(null);
          setSubmitError(projectApi.getProjectApiError(error));
        },
      },
    );
  };

  const copyProjectId = async () => {
    if (!detail) return;
    try {
      await navigator.clipboard.writeText(detail.id);
      toast.success('ID проекта скопирован');
    } catch {
      toast.error('Не удалось скопировать ID проекта');
    }
  };

  if (!projectId || (detailQuery.isError && projectApi.isProjectNotFoundError(detailQuery.error))) {
    return (
      <main className={styles.page}>
        <PageHeader title={notFoundMessage} actions={<Button type="button" variant="outline" onClick={() => navigate(returnTo)}>Вернуться к проектам</Button>} />
        <Content variant="section" className={styles.state}>
          <Heading level={2}>{notFoundMessage}</Heading>
          <p>Проверьте ссылку или выберите проект из каталога.</p>
        </Content>
      </main>
    );
  }

  if (detailQuery.isError) {
    return (
      <main className={styles.page}>
        <PageHeader
          title="Не удалось загрузить проект"
          actions={<Button type="button" variant="outline" onClick={() => { void detailQuery.refetch(); }}>Повторить</Button>}
        />
        <Content variant="section" className={styles.state}>
          <Heading level={2}>Не удалось загрузить проект</Heading>
          <p>Проверьте соединение и повторите запрос.</p>
        </Content>
      </main>
    );
  }

  if (detailQuery.isLoading || !detail) {
    return (
      <main className={styles.page}>
        <PageHeader title="Проект" />
        <Content variant="section" className={styles.loadingState}>Загружаем проект...</Content>
      </main>
    );
  }

  const confluenceHref = safeExternalHref(detail.confluenceUrl);
  const isArchived = detail.status === 'ARCHIVED';

  return (
    <main className={styles.page}>
      <PageHeader
        navigation={(
          <Button type="button" variant="link" icon={<ArrowLeft size={16} />} onClick={() => navigate(returnTo)}>
            Проекты
          </Button>
        )}
        title={detail.name}
        badges={<ProjectStatusBadge status={detail.status} />}
        subtitle={`Обновлён ${formatDate(detail.updatedAt)}`}
        actions={(
          <ProjectActions
            project={detail}
            onEdit={openEdit}
            onArchive={() => { void changeStatus('archive'); }}
            onRestore={() => { void changeStatus('restore'); }}
            onDelete={() => { void deleteProject(); }}
            pending={pendingAction}
          />
        )}
      />
      {isArchived && (
        <div className={styles.archiveBanner} role="status">
          Проект находится в архиве. Исторические данные доступны, новые операции ограничены.
        </div>
      )}
      <div className={styles.detailGrid}>
        <Content variant="section" className={styles.detailSection}>
          <Heading level={2}>О проекте</Heading>
          <p className={styles.description}>{detail.description || 'Описание не добавлено.'}</p>
          <dl className={styles.metadata}>
            <dt>Ключ проекта в Jira</dt><dd>{detail.jiraProjectKey || '—'}</dd>
            <dt>Confluence</dt>
            <dd>
              {confluenceHref ? (
                <a href={confluenceHref} target="_blank" rel="noopener noreferrer" className={styles.externalLink}>
                  Открыть страницу <ExternalLink size={14} aria-hidden="true" />
                </a>
              ) : '—'}
            </dd>
            <dt>Автор</dt><dd>{detail.createdBy || '—'}</dd>
            <dt>Создан</dt><dd>{formatDate(detail.createdAt)}</dd>
            <dt>Обновлён</dt><dd>{formatDate(detail.updatedAt)}</dd>
            <dt>ID</dt>
            <dd className={styles.idValue}>
              <code>{detail.id}</code>
              <Button type="button" variant="ghost" iconOnly icon={<Copy size={16} />} aria-label="Скопировать ID проекта" title="Скопировать ID" onClick={() => { void copyProjectId(); }} />
            </dd>
          </dl>
        </Content>
        <Content variant="section" className={styles.detailSection}>
          <Heading level={2}>Использование</Heading>
          <ProjectUsageList
            usage={detail.usage}
            deletionBlockers={detail.deletionBlockers}
            onNavigate={navigate}
          />
        </Content>
      </div>
      <ProjectFormModal
        isOpen={isModalOpen}
        mode="edit"
        project={detail}
        isSubmitting={commands.patch.isPending}
        error={submitError}
        onClose={closeModal}
        onSubmit={handleSubmit}
      />
    </main>
  );
};
