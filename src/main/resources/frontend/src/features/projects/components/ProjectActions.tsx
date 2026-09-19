import {Archive, Pencil, RotateCcw, Trash2} from 'lucide-react';
import {Button} from '../../../components';
import type {Project} from '../projectTypes';
import styles from './ProjectActions.module.css';

export interface ProjectActionsProps {
  project: Project;
  onEdit?: () => void;
  onArchive?: () => void;
  onRestore?: () => void;
  onDelete?: () => void;
  pending?: 'edit' | 'archive' | 'restore' | 'delete' | null;
  showDelete?: boolean;
}

export const ProjectActions = ({
  project,
  onEdit,
  onArchive,
  onRestore,
  onDelete,
  pending = null,
  showDelete = true,
}: ProjectActionsProps) => {
  const capabilities = project.capabilities;
  const isArchived = project.status === 'ARCHIVED';
  const canChangeStatus = isArchived ? capabilities.restore : capabilities.archive;

  return (
    <div className={styles.actions} aria-label={`Действия: ${project.name}`}>
      {capabilities.edit && onEdit && (
        <Button
          type="button"
          variant="ghost"
          iconOnly
          icon={<Pencil size={16} />}
          aria-label={`Редактировать проект «${project.name}»`}
          title="Редактировать"
          loading={pending === 'edit'}
          onClick={(event) => { event.stopPropagation(); onEdit(); }}
        />
      )}
      {canChangeStatus && (onArchive || onRestore) && (
        <Button
          type="button"
          variant="ghost"
          iconOnly
          icon={isArchived ? <RotateCcw size={16} /> : <Archive size={16} />}
          aria-label={isArchived ? `Восстановить проект «${project.name}»` : `Архивировать проект «${project.name}»`}
          title={isArchived ? 'Восстановить' : 'Архивировать'}
          loading={pending === (isArchived ? 'restore' : 'archive')}
          onClick={(event) => {
            event.stopPropagation();
            (isArchived ? onRestore : onArchive)?.();
          }}
        />
      )}
      {showDelete && onDelete && (
        <Button
          type="button"
          variant="danger-ghost"
          iconOnly
          icon={<Trash2 size={16} />}
          aria-label={`Удалить проект «${project.name}»`}
          title={capabilities.delete ? 'Удалить' : 'Удаление недоступно: проект используется'}
          disabled={!capabilities.delete}
          loading={pending === 'delete'}
          onClick={(event) => { event.stopPropagation(); onDelete(); }}
        />
      )}
    </div>
  );
};
