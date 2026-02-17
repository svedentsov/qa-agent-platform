import React, { useCallback, useState, useRef, useEffect } from 'react';
import * as ReactDOM from 'react-dom';
import { Folder, Archive, Edit, Trash2, RotateCcw, MoreVertical } from 'lucide-react';
import { KnowledgeCollection } from '../types/collection.types';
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

export const CollectionListItem: React.FC<CollectionListItemProps> = ({
  collection,
  isActive,
  onNavigate,
  onEdit,
  onArchive,
  onUnarchive,
  onDelete,
}) => {
  const [isMenuOpen, setIsMenuOpen] = useState(false);
  const [menuPosition, setMenuPosition] = useState({ top: 0, left: 0 });
  const menuButtonRef = useRef<HTMLButtonElement>(null);

  const handleClick = useCallback(() => {
    onNavigate(collection.id);
  }, [collection.id, onNavigate]);

  const handleEdit = useCallback(() => {
    onEdit(collection);
    setIsMenuOpen(false);
  }, [collection, onEdit]);

  const handleArchive = useCallback(() => {
    onArchive(collection.id);
    setIsMenuOpen(false);
  }, [collection.id, onArchive]);

  const handleUnarchive = useCallback(() => {
    onUnarchive(collection.id);
    setIsMenuOpen(false);
  }, [collection.id, onUnarchive]);

  const handleDelete = useCallback(() => {
    onDelete(collection.id);
    setIsMenuOpen(false);
  }, [collection.id, onDelete]);

  const handleMenuToggle = useCallback((e: React.MouseEvent) => {
    e.stopPropagation();
    if (!isMenuOpen && menuButtonRef.current) {
      const rect = menuButtonRef.current.getBoundingClientRect();
      setMenuPosition({ top: rect.bottom + 4, left: rect.right - 140 });
    }
    setIsMenuOpen(!isMenuOpen);
  }, [isMenuOpen]);

  // Handle right-click context menu
  const handleContextMenu = useCallback((e: React.MouseEvent) => {
    e.preventDefault();
    e.stopPropagation();
    setMenuPosition({ top: e.clientY, left: e.clientX });
    setIsMenuOpen(true);
  }, []);

  // Close menu on click outside
  useEffect(() => {
    const handleClickOutside = (event: MouseEvent) => {
      const target = event.target as HTMLElement;
      if (!target.closest('.collection-menu-root')) {
        setIsMenuOpen(false);
      }
    };
    if (isMenuOpen) {
      document.addEventListener('mousedown', handleClickOutside);
    }
    return () => document.removeEventListener('mousedown', handleClickOutside);
  }, [isMenuOpen]);

  const isArchived = collection.status === 'ARCHIVED';

  const dropdownMenu = isMenuOpen ? (
    <div
      className={`${styles.dropdownMenu} collection-menu-root`}
      style={{ top: menuPosition.top, left: menuPosition.left }}
    >
      {!isArchived && (
        <>
          <button className={styles.menuItem} onClick={handleEdit}>
            <Edit size={14} />
            <span>Редактировать</span>
          </button>
          <button className={styles.menuItem} onClick={handleArchive}>
            <Archive size={14} />
            <span>Архивировать</span>
          </button>
          <button className={`${styles.menuItem} ${styles.menuItemDanger}`} onClick={handleDelete}>
            <Trash2 size={14} />
            <span>Удалить</span>
          </button>
        </>
      )}
      {isArchived && (
        <>
          <button className={styles.menuItem} onClick={handleUnarchive}>
            <RotateCcw size={14} />
            <span>Восстановить</span>
          </button>
          <button className={`${styles.menuItem} ${styles.menuItemDanger}`} onClick={handleDelete}>
            <Trash2 size={14} />
            <span>Удалить</span>
          </button>
        </>
      )}
    </div>
  ) : null;

  return (
    <>
      <div
        className={`${styles.collectionItem} ${isActive ? styles.active : ''} ${isArchived ? styles.archived : ''}`}
        onClick={handleClick}
        onContextMenu={handleContextMenu}
        data-highlight-id={collection.id}
      >
        <div className={styles.iconWrapper}>
          {isArchived ? <Archive size={18} /> : <Folder size={18} />}
        </div>

        <div className={styles.content}>
          <span className={styles.name}>{collection.name}</span>
        </div>

        <div className={styles.actions} onClick={(e) => e.stopPropagation()}>
          <button
            ref={menuButtonRef}
            className={styles.menuButton}
            onClick={handleMenuToggle}
            title="Действия"
          >
            <MoreVertical size={16} />
          </button>
        </div>
      </div>
      {dropdownMenu && ReactDOM.createPortal(dropdownMenu, document.body)}
    </>
  );
};
