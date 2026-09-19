import {RefreshCw} from 'lucide-react';
import {Button} from '../../../components';
import {Content} from '../../../components/containers';
import type {Project, ProjectListResponse} from '../projectTypes';
import {ProjectActions} from './ProjectActions';
import {ProjectStatusBadge} from './ProjectStatusBadge';
import styles from '../ProjectsPage.module.css';

export interface ProjectListProps {
  data?: ProjectListResponse;
  hasFilters: boolean;
  isLoading: boolean;
  isFetching: boolean;
  isError: boolean;
  onRetry: () => void;
  onResetFilters: () => void;
  onOpen: (project: Project) => void;
  onEdit: (project: Project) => void;
  onArchive: (project: Project) => void;
  onRestore: (project: Project) => void;
  onDelete: (project: Project) => void;
  pendingProjectId?: string | null;
  pendingAction?: 'edit' | 'archive' | 'restore' | 'delete' | null;
}

const formatDate = (value: string): string => {
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? '—'
    : new Intl.DateTimeFormat('ru-RU', {dateStyle: 'medium', timeStyle: 'short'}).format(date);
};

const formatCount = (value: number | null | undefined): string => (
  value === null || value === undefined ? 'Нет данных' : new Intl.NumberFormat('ru-RU').format(value)
);

const ProjectRow = ({
  project,
  onOpen,
  onEdit,
  onArchive,
  onRestore,
  onDelete,
  pendingProjectId,
  pendingAction,
}: {
  project: Project;
  onOpen: (project: Project) => void;
  onEdit: (project: Project) => void;
  onArchive: (project: Project) => void;
  onRestore: (project: Project) => void;
  onDelete: (project: Project) => void;
  pendingProjectId?: string | null;
  pendingAction?: 'edit' | 'archive' | 'restore' | 'delete' | null;
}) => {
  return (
    <tr
      className={styles.projectRow}
      data-project-row="true"
    >
      <th scope="row" className={styles.projectNameCell}>
        <button
          type="button"
          className={styles.projectRowOpen}
          aria-label={`Открыть проект «${project.name}»`}
          onClick={() => onOpen(project)}
        >
          <span className={styles.projectName}>{project.name}</span>
          <span className={styles.projectDescription}>{project.description || 'Описание не добавлено'}</span>
        </button>
      </th>
      <td><ProjectStatusBadge status={project.status} /></td>
      <td className={styles.numericCell}>{formatCount(project.totalTestCases)}</td>
      <td>{project.jiraProjectKey || '—'}</td>
      <td>{project.createdBy || '—'}</td>
      <td>{formatDate(project.updatedAt)}</td>
      <td className={styles.actionsCell}>
        <ProjectActions
          project={project}
          onEdit={() => onEdit(project)}
          onArchive={() => onArchive(project)}
          onRestore={() => onRestore(project)}
          onDelete={() => onDelete(project)}
          pending={pendingProjectId === project.id ? pendingAction : null}
        />
      </td>
    </tr>
  );
};

const ProjectCard = ({
  project,
  onOpen,
  onEdit,
  onArchive,
  onRestore,
  onDelete,
  pendingProjectId,
  pendingAction,
}: {
  project: Project;
  onOpen: (project: Project) => void;
  onEdit: (project: Project) => void;
  onArchive: (project: Project) => void;
  onRestore: (project: Project) => void;
  onDelete: (project: Project) => void;
  pendingProjectId?: string | null;
  pendingAction?: 'edit' | 'archive' | 'restore' | 'delete' | null;
}) => (
  <article className={styles.projectCard}>
    <button type="button" className={styles.projectCardOpen} onClick={() => onOpen(project)}>
      <span className={styles.projectName}>{project.name}</span>
      <span className={styles.projectDescription}>{project.description || 'Описание не добавлено'}</span>
      <span className={styles.projectCardMeta}>
        <ProjectStatusBadge status={project.status} />
        <span>{formatCount(project.totalTestCases)} тест-кейсов</span>
      </span>
    </button>
    <div className={styles.projectCardFooter}>
      <span>{formatDate(project.updatedAt)}</span>
      <ProjectActions
        project={project}
        onEdit={() => onEdit(project)}
        onArchive={() => onArchive(project)}
        onRestore={() => onRestore(project)}
        onDelete={() => onDelete(project)}
        pending={pendingProjectId === project.id ? pendingAction : null}
      />
    </div>
  </article>
);

export const ProjectList = ({
  data,
  hasFilters,
  isLoading,
  isFetching,
  isError,
  onRetry,
  onResetFilters,
  onOpen,
  onEdit,
  onArchive,
  onRestore,
  onDelete,
  pendingProjectId = null,
  pendingAction = null,
}: ProjectListProps) => {
  if (isLoading) {
    return (
      <Content variant="section" padding="none" className={styles.tableSurface}>
        <div className={styles.loadingState} role="status" aria-live="polite">
          <span className={styles.tableSkeleton} aria-hidden="true"><i /><i /><i /><i /></span>
          <span>Загружаем проекты...</span>
        </div>
      </Content>
    );
  }

  if (isError) {
    return (
      <Content variant="section" className={styles.state}>
        <h2>Не удалось загрузить проекты</h2>
        <p>Проверьте соединение и повторите запрос.</p>
        <Button type="button" variant="outline" icon={<RefreshCw size={16} />} onClick={onRetry}>Повторить</Button>
      </Content>
    );
  }

  const items = data?.items ?? [];
  if (items.length === 0) {
    const filtered = hasFilters;
    return (
      <Content variant="section" className={styles.state}>
        <h2>{filtered ? 'Проекты не найдены' : 'Проектов пока нет'}</h2>
        <p>{filtered ? 'Измените условия поиска или фильтра.' : 'Создайте первый проект, чтобы управлять его scope в одном месте.'}</p>
        {filtered && <Button type="button" variant="outline" onClick={onResetFilters}>Сбросить фильтры</Button>}
      </Content>
    );
  }

  return (
    <Content variant="section" padding="none" className={styles.tableSurface}>
      {isFetching && <div className={styles.refreshIndicator} role="status">Обновляем список...</div>}
      <div className={styles.desktopTable}>
        <table className={styles.table}>
          <caption className={styles.visuallyHidden}>Каталог проектов</caption>
          <thead>
            <tr>
              <th scope="col">Проект</th>
              <th scope="col">Статус</th>
              <th scope="col">Тест-кейсы</th>
              <th scope="col">Jira</th>
              <th scope="col">Автор</th>
              <th scope="col">Обновлён</th>
              <th scope="col"><span className={styles.visuallyHidden}>Действия</span></th>
            </tr>
          </thead>
          <tbody>
            {items.map((project) => (
              <ProjectRow
                key={project.id}
                project={project}
                onOpen={onOpen}
                onEdit={onEdit}
                onArchive={onArchive}
                onRestore={onRestore}
                onDelete={onDelete}
                pendingProjectId={pendingProjectId}
                pendingAction={pendingAction}
              />
            ))}
          </tbody>
        </table>
      </div>
      <div className={styles.mobileList} aria-label="Список проектов">
        {items.map((project) => (
          <ProjectCard
            key={project.id}
            project={project}
            onOpen={onOpen}
            onEdit={onEdit}
            onArchive={onArchive}
            onRestore={onRestore}
            onDelete={onDelete}
            pendingProjectId={pendingProjectId}
            pendingAction={pendingAction}
          />
        ))}
      </div>
    </Content>
  );
};
