import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import {
  Archive,
  Check,
  Edit3,
  Home,
  Loader2,
  Plus,
  RotateCcw,
  Save,
  Settings2,
  Trash2,
} from 'lucide-react';
import { Button, ModalOverlay } from '../../../components';
import { Tooltip } from '../../../components/Tooltip';
import { KnowledgeSpace } from '../types/space.types';
import * as api from '../api/spaceApi';
import styles from './KnowledgeSpacesNav.module.css';

interface KnowledgeSpacesNavProps {
  currentSpaceId: string | null;
  onSelectSpace: (spaceId: string | null) => void;
  onOpenSpace?: (spaceId: string | null) => void;
}

const FALLBACK_HOME_SPACE_ID = '__home_fallback__';
const FALLBACK_HOME_SPACE: KnowledgeSpace = {
  id: FALLBACK_HOME_SPACE_ID,
  name: 'Home',
  description: 'Базовое пространство знаний',
  status: 'ACTIVE',
  sortOrder: 0,
  createdBy: 'system',
  createdAt: '',
  updatedAt: '',
  totalItems: 0,
};

export const KnowledgeSpacesNav: React.FC<KnowledgeSpacesNavProps> = ({
  currentSpaceId,
  onSelectSpace,
  onOpenSpace,
}) => {
  const [isManagerOpen, setIsManagerOpen] = useState(false);

  const { data: spaces = [], isLoading } = useQuery({
    queryKey: ['knowledgeSpaces'],
    queryFn: api.getSpaces,
  });

  const activeSpaces = useMemo(
    () => spaces.filter((space) => space.status === 'ACTIVE'),
    [spaces]
  );

  const visibleActiveSpaces = useMemo(
    () => activeSpaces.length > 0 ? activeSpaces : [FALLBACK_HOME_SPACE],
    [activeSpaces]
  );

  useEffect(() => {
    if (currentSpaceId || activeSpaces.length === 0) return;
    const homeSpace = activeSpaces.find((space) => space.name === 'Home') ?? activeSpaces[0];
    onSelectSpace(homeSpace.id);
  }, [activeSpaces, currentSpaceId, onSelectSpace]);

  useEffect(() => {
    if (!currentSpaceId || activeSpaces.some((space) => space.id === currentSpaceId)) return;
    onSelectSpace(activeSpaces[0]?.id ?? null);
  }, [activeSpaces, currentSpaceId, onSelectSpace]);

  const handleSpaceTabClick = useCallback((spaceId: string | null) => {
    if (onOpenSpace) {
      onOpenSpace(spaceId);
      return;
    }

    onSelectSpace(spaceId);
  }, [onOpenSpace, onSelectSpace]);

  return (
    <>
      <div className={styles.spacesNavShell}>
        <nav className={styles.spacesNav} aria-label="Пространства базы знаний">
          {visibleActiveSpaces.map((space) => {
            const isFallbackSpace = space.id === FALLBACK_HOME_SPACE_ID;
            const isActive = isFallbackSpace
              ? (!currentSpaceId || activeSpaces.length === 0)
              : space.id === currentSpaceId;

            return (
              <button
                key={space.id}
                type="button"
                className={`${styles.spaceTab} ${isActive ? styles.active : ''}`}
                onClick={() => handleSpaceTabClick(isFallbackSpace ? null : space.id)}
                title={space.name}
              >
                {space.name === 'Home' && <Home size={16} strokeWidth={1.8} />}
                <span>{space.name}</span>
              </button>
            );
          })}

          {isLoading && (
            <span className={styles.loadingPill}>
              <Loader2 size={14} className={styles.spinner} />
            </span>
          )}
        </nav>

        <div className={styles.navActions}>
          <Tooltip content="Редактировать пространства" position="bottom">
            <Button
              type="button"
              variant="ghost"
              size="small"
              icon={<Settings2 size={16} />}
              aria-label="Редактировать пространства"
              onClick={() => setIsManagerOpen(true)}
              className={styles.spaceSettingsButton}
            >
              Пространства
            </Button>
          </Tooltip>
        </div>
      </div>

      <KnowledgeSpacesManager
        isOpen={isManagerOpen}
        onClose={() => setIsManagerOpen(false)}
        spaces={spaces}
        isLoading={isLoading}
        currentSpaceId={currentSpaceId}
        onSelectSpace={onSelectSpace}
      />
    </>
  );
};

interface KnowledgeSpacesManagerProps {
  isOpen: boolean;
  onClose: () => void;
  spaces: KnowledgeSpace[];
  isLoading: boolean;
  currentSpaceId: string | null;
  onSelectSpace: (spaceId: string | null) => void;
}

const KnowledgeSpacesManager: React.FC<KnowledgeSpacesManagerProps> = ({
  isOpen,
  onClose,
  spaces,
  isLoading,
  currentSpaceId,
  onSelectSpace,
}) => {
  const queryClient = useQueryClient();
  const [editingSpace, setEditingSpace] = useState<KnowledgeSpace | null>(null);
  const [isSpaceFormOpen, setIsSpaceFormOpen] = useState(false);

  const activeSpaces = useMemo(
    () => spaces.filter((space) => space.status === 'ACTIVE'),
    [spaces]
  );

  const displayedActiveSpaces = useMemo(
    () => activeSpaces.length > 0 ? activeSpaces : [FALLBACK_HOME_SPACE],
    [activeSpaces]
  );

  const archivedSpaces = useMemo(
    () => spaces.filter((space) => space.status === 'ARCHIVED'),
    [spaces]
  );

  const refreshSpaces = useCallback(async () => {
    await queryClient.invalidateQueries({ queryKey: ['knowledgeSpaces'] });
  }, [queryClient]);

  const archiveMutation = useMutation({
    mutationFn: api.archiveSpace,
    onSuccess: async (_space, spaceId) => {
      if (currentSpaceId === spaceId) {
        const nextSpace = activeSpaces.find((space) => space.id !== spaceId);
        onSelectSpace(nextSpace?.id ?? null);
      }
      await refreshSpaces();
      toast.success('Пространство архивировано');
    },
    onError: (error: Error) => toast.error(`Ошибка: ${error.message}`),
  });

  const unarchiveMutation = useMutation({
    mutationFn: api.unarchiveSpace,
    onSuccess: async () => {
      await refreshSpaces();
      toast.success('Пространство восстановлено');
    },
    onError: (error: Error) => toast.error(`Ошибка: ${error.message}`),
  });

  const deleteMutation = useMutation({
    mutationFn: api.deleteSpace,
    onSuccess: async (_result, spaceId) => {
      if (currentSpaceId === spaceId) {
        const nextSpace = activeSpaces.find((space) => space.id !== spaceId);
        onSelectSpace(nextSpace?.id ?? null);
      }
      await refreshSpaces();
      toast.success('Пространство удалено');
    },
    onError: (error: Error) => toast.error(`Ошибка: ${error.message}`),
  });

  const handleCreate = useCallback(() => {
    setEditingSpace(null);
    setIsSpaceFormOpen(true);
  }, []);

  const handleEdit = useCallback((space: KnowledgeSpace) => {
    setEditingSpace(space);
    setIsSpaceFormOpen(true);
  }, []);

  const handleArchive = useCallback((space: KnowledgeSpace) => {
    if (confirm(`Архивировать пространство "${space.name}"?`)) {
      archiveMutation.mutate(space.id);
    }
  }, [archiveMutation]);

  const handleUnarchive = useCallback((space: KnowledgeSpace) => {
    unarchiveMutation.mutate(space.id);
  }, [unarchiveMutation]);

  const handleDelete = useCallback((space: KnowledgeSpace) => {
    if (confirm(`Удалить пространство "${space.name}"? Страницы и файлы останутся без пространства.`)) {
      deleteMutation.mutate(space.id);
    }
  }, [deleteMutation]);

  const handleFormClose = useCallback(() => {
    setIsSpaceFormOpen(false);
    setEditingSpace(null);
  }, []);

  const handleFormSaved = useCallback((space: KnowledgeSpace) => {
    onSelectSpace(space.id);
    void refreshSpaces();
    handleFormClose();
  }, [handleFormClose, onSelectSpace, refreshSpaces]);

  const renderSpace = (space: KnowledgeSpace) => {
    const isFallbackSpace = space.id === FALLBACK_HOME_SPACE_ID;
    const isActive = isFallbackSpace ? (!currentSpaceId || activeSpaces.length === 0) : space.id === currentSpaceId;
    const isArchived = space.status === 'ARCHIVED';
    const isMutating =
      archiveMutation.variables === space.id && archiveMutation.isPending ||
      unarchiveMutation.variables === space.id && unarchiveMutation.isPending ||
      deleteMutation.variables === space.id && deleteMutation.isPending;

    return (
      <li key={space.id} className={`${styles.managerRow} ${isActive ? styles.managerRowActive : ''}`}>
        <button
          type="button"
          className={styles.managerSelect}
          onClick={() => onSelectSpace(isFallbackSpace ? null : space.id)}
          disabled={isArchived}
        >
          <span className={styles.managerIcon}>
            {isActive ? <Check size={16} /> : space.name === 'Home' ? <Home size={16} /> : <span className={styles.spaceDot} />}
          </span>
          <span className={styles.managerText}>
            <strong>{space.name}</strong>
            <small>{space.description || `${space.totalItems} элементов`}</small>
          </span>
        </button>

        <div className={styles.managerActions}>
          {isFallbackSpace ? (
            <span className={styles.managerActionsPlaceholder} />
          ) : isMutating ? (
            <span className={styles.rowSpinner}>
              <Loader2 size={16} className={styles.spinner} />
            </span>
          ) : (
            <>
              {!isArchived && (
                <Tooltip content="Переименовать" position="top">
                  <button
                    type="button"
                    className={styles.rowAction}
                    onClick={() => handleEdit(space)}
                    aria-label={`Переименовать ${space.name}`}
                  >
                    <Edit3 size={15} />
                  </button>
                </Tooltip>
              )}
              {isArchived ? (
                <Tooltip content="Восстановить" position="top">
                  <button
                    type="button"
                    className={styles.rowAction}
                    onClick={() => handleUnarchive(space)}
                    aria-label={`Восстановить ${space.name}`}
                  >
                    <RotateCcw size={15} />
                  </button>
                </Tooltip>
              ) : (
                <Tooltip content="Архивировать" position="top">
                  <button
                    type="button"
                    className={styles.rowAction}
                    onClick={() => handleArchive(space)}
                    aria-label={`Архивировать ${space.name}`}
                  >
                    <Archive size={15} />
                  </button>
                </Tooltip>
              )}
              <Tooltip content="Удалить" position="top">
                <button
                  type="button"
                  className={`${styles.rowAction} ${styles.rowActionDanger}`}
                  onClick={() => handleDelete(space)}
                  aria-label={`Удалить ${space.name}`}
                >
                  <Trash2 size={15} />
                </button>
              </Tooltip>
            </>
          )}
        </div>
      </li>
    );
  };

  return (
    <>
      <ModalOverlay
        isOpen={isOpen}
        onClose={onClose}
        title="Пространства"
        maxWidth="680px"
        headerActions={
          <Button
            type="button"
            variant="primary"
            size="small"
            icon={<Plus size={15} />}
            onClick={handleCreate}
          >
            Создать
          </Button>
        }
      >
        <div className={styles.managerContent}>
          {isLoading ? (
            <div className={styles.managerEmpty}>
              <Loader2 size={18} className={styles.spinner} />
            </div>
          ) : (
            <>
              <section className={styles.managerSection}>
                <div className={styles.managerSectionTitle}>Активные</div>
                {displayedActiveSpaces.length > 0 ? (
                  <ul className={styles.managerList}>
                    {displayedActiveSpaces.map(renderSpace)}
                  </ul>
                ) : (
                  <div className={styles.managerEmpty}>Пространств пока нет</div>
                )}
              </section>

              {archivedSpaces.length > 0 && (
                <section className={styles.managerSection}>
                  <div className={styles.managerSectionTitle}>Архив</div>
                  <ul className={styles.managerList}>
                    {archivedSpaces.map(renderSpace)}
                  </ul>
                </section>
              )}
            </>
          )}
        </div>
      </ModalOverlay>

      <KnowledgeSpaceFormModal
        isOpen={isSpaceFormOpen}
        onClose={handleFormClose}
        space={editingSpace}
        onSaved={handleFormSaved}
      />
    </>
  );
};

interface KnowledgeSpaceFormModalProps {
  isOpen: boolean;
  onClose: () => void;
  space: KnowledgeSpace | null;
  onSaved: (space: KnowledgeSpace) => void;
}

const KnowledgeSpaceFormModal: React.FC<KnowledgeSpaceFormModalProps> = ({
  isOpen,
  onClose,
  space,
  onSaved,
}) => {
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [nameError, setNameError] = useState('');

  useEffect(() => {
    if (!isOpen) return;
    setName(space?.name ?? '');
    setDescription(space?.description ?? '');
    setNameError('');
  }, [isOpen, space]);

  const createMutation = useMutation({
    mutationFn: api.createSpace,
    onSuccess: (createdSpace) => {
      toast.success('Пространство создано');
      onSaved(createdSpace);
    },
    onError: (error: Error) => toast.error(`Ошибка создания пространства: ${error.message}`),
  });

  const updateMutation = useMutation({
    mutationFn: ({ id, data }: { id: string; data: { name: string; description?: string } }) =>
      api.updateSpace(id, data),
    onSuccess: (updatedSpace) => {
      toast.success('Пространство обновлено');
      onSaved(updatedSpace);
    },
    onError: (error: Error) => toast.error(`Ошибка обновления пространства: ${error.message}`),
  });

  const isPending = createMutation.isPending || updateMutation.isPending;

  const handleSubmit = (event?: React.FormEvent) => {
    event?.preventDefault();
    const trimmedName = name.trim();
    if (!trimmedName) {
      setNameError('Название пространства обязательно');
      return;
    }

    const data = {
      name: trimmedName,
      description: description.trim() || undefined,
    };

    if (space) {
      updateMutation.mutate({ id: space.id, data });
    } else {
      createMutation.mutate(data);
    }
  };

  return (
    <ModalOverlay
      isOpen={isOpen}
      onClose={onClose}
      title={space ? 'Редактирование пространства' : 'Новое пространство'}
    >
      <form className={styles.spaceForm} onSubmit={handleSubmit}>
        <label className={styles.formField} htmlFor="space-name">
          <span>Название *</span>
          <input
            id="space-name"
            className={`${styles.formInput} ${nameError ? styles.formInputError : ''}`}
            value={name}
            onChange={(event) => {
              setName(event.target.value);
              setNameError('');
            }}
            placeholder="Например: API"
            disabled={isPending}
            autoFocus
          />
          {nameError && <small className={styles.formError}>{nameError}</small>}
        </label>

        <label className={styles.formField} htmlFor="space-description">
          <span>Описание</span>
          <textarea
            id="space-description"
            className={styles.formTextarea}
            value={description}
            onChange={(event) => setDescription(event.target.value)}
            placeholder="Краткое назначение пространства..."
            disabled={isPending}
            rows={3}
          />
        </label>
      </form>

      <div className={styles.formFooter}>
        <Button type="button" variant="secondary" onClick={onClose} disabled={isPending}>
          Отмена
        </Button>
        <Button
          type="button"
          variant="primary"
          onClick={() => handleSubmit()}
          disabled={isPending}
          icon={isPending ? <Loader2 size={16} className={styles.spinner} /> : <Save size={16} />}
        >
          {isPending ? 'Сохранение...' : 'Сохранить'}
        </Button>
      </div>
    </ModalOverlay>
  );
};
