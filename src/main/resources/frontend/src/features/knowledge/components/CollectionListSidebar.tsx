import React, { useRef, useCallback, useLayoutEffect, RefObject, useMemo } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Plus, Loader2, Layers, Archive } from 'lucide-react';
import { SearchInput } from '../../../components/SearchInput';
import { Tooltip } from '../../../components/Tooltip';
import { useKnowledgeStore } from '../store/useKnowledgeStore';
import { KnowledgeCollection } from '../types/collection.types';
import * as api from '../api/collectionApi';
import { CollectionListItem } from './CollectionListItem';
import { useRouter } from '../../../hooks/useRouter';
import styles from './CollectionListSidebar.module.css';

const useScrollDetection = (ref: RefObject<HTMLElement>): boolean => {
  const [isScrollable, setIsScrollable] = React.useState(false);
  useLayoutEffect(() => {
    const element = ref.current;
    if (!element) return;
    const checkForScroll = () => setIsScrollable(element.scrollHeight > element.clientHeight);
    const resizeObserver = new ResizeObserver(checkForScroll);
    resizeObserver.observe(element);
    checkForScroll();
    return () => resizeObserver.disconnect();
  }, [ref]);
  return isScrollable;
};

interface CollectionListSidebarProps {
  currentCollectionId: string | null;
  onSelectCollection: (collectionId: string | null) => void;
  onEditCollection: (collection: KnowledgeCollection) => void;
}

export const CollectionListSidebar: React.FC<CollectionListSidebarProps> = ({
  currentCollectionId,
  onSelectCollection,
  onEditCollection,
}) => {
  const queryClient = useQueryClient();
  const collectionSearchTerm = useKnowledgeStore((state) => state.collectionSearchTerm);
  const setCollectionSearchTerm = useKnowledgeStore((state) => state.setCollectionSearchTerm);
  const { navigate } = useRouter();

  const contentRef = useRef<HTMLDivElement>(null);
  const navListRef = useRef<HTMLUListElement>(null);
  const isContentScrollable = useScrollDetection(contentRef);

  // Fetch collections
  const { data: collections = [], isLoading } = useQuery({
    queryKey: ['knowledgeCollections'],
    queryFn: api.getCollections,
  });

  // Quick create collection mutation
  const createCollectionMutation = useMutation({
    mutationFn: api.createCollectionQuick,
    onSuccess: (newCollection) => {
      toast.success('Коллекция создана');
      queryClient.invalidateQueries({ queryKey: ['knowledgeCollections'] });
      // Переходим к созданной коллекции
      onSelectCollection(newCollection.id);
    },
    onError: (error: Error) => {
      toast.error(`Ошибка создания коллекции: ${error.message}`);
    },
  });

  // Handler for quick collection creation
  const handleCreateCollection = useCallback(() => {
    createCollectionMutation.mutate();
  }, [createCollectionMutation]);

  // Archive mutation
  const archiveMutation = useMutation({
    mutationFn: api.archiveCollection,
    onSuccess: () => {
      toast.success('Коллекция архивирована');
      queryClient.invalidateQueries({ queryKey: ['knowledgeCollections'] });
    },
    onError: (error: Error) => {
      toast.error(`Ошибка: ${error.message}`);
    },
  });

  // Unarchive mutation
  const unarchiveMutation = useMutation({
    mutationFn: api.unarchiveCollection,
    onSuccess: () => {
      toast.success('Коллекция восстановлена');
      queryClient.invalidateQueries({ queryKey: ['knowledgeCollections'] });
    },
    onError: (error: Error) => {
      toast.error(`Ошибка: ${error.message}`);
    },
  });

  // Delete mutation
  const deleteMutation = useMutation({
    mutationFn: api.deleteCollection,
    onSuccess: () => {
      toast.success('Коллекция удалена');
      queryClient.invalidateQueries({ queryKey: ['knowledgeCollections'] });
    },
    onError: (error: Error) => {
      toast.error(`Ошибка: ${error.message}`);
    },
  });

  // Filter collections based on search term
  const filteredCollections = useMemo(() => {
    if (!collectionSearchTerm.trim()) return collections;
    const term = collectionSearchTerm.toLowerCase();
    return collections.filter(
      (c: KnowledgeCollection) =>
        c.name.toLowerCase().includes(term) ||
        (c.description && c.description.toLowerCase().includes(term))
    );
  }, [collections, collectionSearchTerm]);

  // Separate active and archived collections
  const activeCollections = useMemo(() =>
    filteredCollections.filter((c: KnowledgeCollection) => c.status === 'ACTIVE'),
    [filteredCollections]
  );

  const archivedCollections = useMemo(() =>
    filteredCollections.filter((c: KnowledgeCollection) => c.status === 'ARCHIVED'),
    [filteredCollections]
  );

  const handleArchiveCollection = useCallback((collectionId: string) => {
    const collection = collections.find((c: KnowledgeCollection) => c.id === collectionId);
    if (collection && confirm(`Архивировать коллекцию "${collection.name}"?`)) {
      archiveMutation.mutate(collectionId);
    }
  }, [collections, archiveMutation]);

  const handleUnarchiveCollection = useCallback((collectionId: string) => {
    const collection = collections.find((c: KnowledgeCollection) => c.id === collectionId);
    if (collection && confirm(`Вернуть коллекцию "${collection.name}" из архива?`)) {
      unarchiveMutation.mutate(collectionId);
    }
  }, [collections, unarchiveMutation]);

  const handleDeleteCollection = useCallback((collectionId: string) => {
    const collection = collections.find((c: KnowledgeCollection) => c.id === collectionId);
    if (collection && confirm(`Удалить коллекцию "${collection.name}"? Это действие нельзя отменить.`)) {
      deleteMutation.mutate(collectionId);
    }
  }, [collections, deleteMutation]);

  const handleSelectAllItems = useCallback(() => {
    onSelectCollection(null);
  }, [onSelectCollection]);

  const sidebarClasses = `${styles.sidebar} ${isContentScrollable ? styles.isScrollable : ''}`;

  return (
    <nav className={sidebarClasses}>
      <div className={styles.sidebarTop}>
        <div className={styles.sectionHeader}>
          <h3 className={styles.sectionTitle}>Базы знаний</h3>
          <Tooltip content="Создать коллекцию" position="bottom">
            <button
              onClick={handleCreateCollection}
              className={styles.addCollectionButton}
              aria-label="Создать новую коллекцию"
              disabled={createCollectionMutation.isPending}
            >
              {createCollectionMutation.isPending ? (
                <Loader2 size={20} className={styles.spinner} />
              ) : (
                <Plus size={20} strokeWidth={2.5} />
              )}
            </button>
          </Tooltip>
        </div>

        <SearchInput
          value={collectionSearchTerm}
          onChange={setCollectionSearchTerm}
          placeholder="Поиск коллекций..."
          aria-label="Поиск коллекций"
          isAlwaysHighlighted={!!collectionSearchTerm}
        />
      </div>

      <div ref={contentRef} className={`${styles.sidebarContent} customScrollbar`}>
        {/* "All items" option */}
        <div
          className={`${styles.allItemsItem} ${currentCollectionId === null ? styles.active : ''}`}
          onClick={handleSelectAllItems}
        >
          <Layers size={18} className={styles.allItemsIcon} />
          <span>Все элементы</span>
        </div>

        {isLoading && (
          <div className={styles.centered}>
            <Loader2 className={styles.spinner} size={24} />
          </div>
        )}

        {!isLoading && activeCollections.length === 0 && archivedCollections.length === 0 && (
          <div className={styles.emptyState}>
            <small>{collectionSearchTerm ? 'Коллекции не найдены.' : 'Нет коллекций.'}</small>
          </div>
        )}

        {!isLoading && (
          <div className={styles.navListWrapper}>
            <ul ref={navListRef} className={styles.navList}>
              {/* Active collections */}
              {activeCollections.map((collection: KnowledgeCollection) => (
                <li key={collection.id} data-highlight-id={collection.id}>
                  <CollectionListItem
                    collection={collection}
                    isActive={collection.id === currentCollectionId}
                    onNavigate={onSelectCollection}
                    onEdit={onEditCollection}
                    onArchive={handleArchiveCollection}
                    onUnarchive={handleUnarchiveCollection}
                    onDelete={handleDeleteCollection}
                  />
                </li>
              ))}

              {/* Archived collections section */}
              {archivedCollections.length > 0 && (
                <>
                  <div className={styles.archivedSection}>
                    <div className={styles.archivedHeader}>
                      <Archive size={14} />
                      <span>Архив</span>
                    </div>
                  </div>
                  {archivedCollections.map((collection: KnowledgeCollection) => (
                    <li key={collection.id} data-highlight-id={collection.id}>
                      <CollectionListItem
                        collection={collection}
                        isActive={collection.id === currentCollectionId}
                        onNavigate={onSelectCollection}
                        onEdit={onEditCollection}
                        onArchive={handleArchiveCollection}
                        onUnarchive={handleUnarchiveCollection}
                        onDelete={handleDeleteCollection}
                      />
                    </li>
                  ))}
                </>
              )}
            </ul>
          </div>
        )}
      </div>
    </nav>
  );
};
