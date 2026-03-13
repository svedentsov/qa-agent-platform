import React, { useState, useCallback, useMemo } from 'react';
import { Folder, Archive, Edit, Trash2, RotateCcw } from 'lucide-react';
import { KnowledgeCollection } from '../types/collection.types';
import { ContextMenu } from '../../../components/menu';
import type { ContextMenuItem, DropdownItem } from '../../../components/menu';
import { ItemActions } from '../../../components/shared/molecules';
import styles from './CollectionListItem.module.css';

interface CollectionListItemProps {
  collection: KnowledgeCollection;
  isActive: boolean;
  onNavigate: (collectionId: string) => void;
  onEdit: (collection: KnowledgeCollection) => void;
  onArchive: (collectionId: string) => void;
  onUnarchive: (collectionId: string) => void;
  onDelete: (collectionId: string) => void;
}

/**
 * Хук для отслеживания наведения на элемент
 */
const useHover = () => {
  const [isHovered, setIsHovered] = useState(false);
  
  const onMouseEnter = useCallback(() => setIsHovered(true), []);
  const onMouseLeave = useCallback(() => setIsHovered(false), []);
  
  return { isHovered, onMouseEnter, onMouseLeave };
};

export const CollectionListItem: React.FC<CollectionListItemProps> = ({
  collection,
  isActive,
  onNavigate,
  onEdit,
  onArchive,
  onUnarchive,
  onDelete,
}) => {
  const isArchived = collection.status === 'ARCHIVED';
  const { isHovered, onMouseEnter, onMouseLeave } = useHover();

  const handleEdit = useCallback(() => onEdit(collection), [collection, onEdit]);
  const handleArchive = useCallback(() => onArchive(collection.id), [collection.id, onArchive]);
  const handleUnarchive = useCallback(() => onUnarchive(collection.id), [collection.id, onUnarchive]);
  const handleDelete = useCallback(() => onDelete(collection.id), [collection.id, onDelete]);
  const handleNavigate = useCallback(() => onNavigate(collection.id), [collection.id, onNavigate]);

  // Пункты меню
  const menuItems: (ContextMenuItem | DropdownItem)[] = useMemo(() => {
    if (isArchived) {
      return [
        {
          key: 'unarchive',
          label: 'Восстановить',
          icon: <RotateCcw size={14} />,
          onClick: handleUnarchive,
        },
        {
          key: 'delete',
          label: 'Удалить',
          icon: <Trash2 size={14} />,
          onClick: handleDelete,
          variant: 'danger' as const,
        },
      ];
    }
    return [
      {
        key: 'edit',
        label: 'Редактировать',
        icon: <Edit size={14} />,
        onClick: handleEdit,
      },
      {
        key: 'archive',
        label: 'Архивировать',
        icon: <Archive size={14} />,
        onClick: handleArchive,
      },
      {
        key: 'delete',
        label: 'Удалить',
        icon: <Trash2 size={14} />,
        onClick: handleDelete,
        variant: 'danger' as const,
      },
    ];
  }, [isArchived, handleEdit, handleArchive, handleUnarchive, handleDelete]);

  return (
    <ContextMenu items={menuItems}>
      <div
        className={`${styles.collectionItem} ${isActive ? styles.active : ''} ${isArchived ? styles.archived : ''}`}
        onClick={handleNavigate}
        onMouseEnter={onMouseEnter}
        onMouseLeave={onMouseLeave}
        data-highlight-id={collection.id}
      >
        <div className={styles.iconWrapper}>
          {isArchived ? <Archive size={18} /> : <Folder size={18} />}
        </div>

        <div className={styles.content}>
          <span className={styles.name} title={collection.name}>
            {collection.name}
          </span>
        </div>

        <ItemActions
          items={menuItems}
          isHovered={isHovered}
        />
      </div>
    </ContextMenu>
  );
};