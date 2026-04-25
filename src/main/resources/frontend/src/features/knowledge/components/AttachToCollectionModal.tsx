import React, { useEffect, useMemo, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { FolderPlus, Loader2 } from 'lucide-react';
import toast from 'react-hot-toast';
import { ModalOverlay, Button } from '../../../components';
import { UnifiedItem } from '../types';
import { KnowledgeCollection } from '../types/collection.types';
import * as collectionApi from '../api/collectionApi';
import styles from './GenerateTestsModal.module.css';

interface AttachToCollectionModalProps {
  isOpen: boolean;
  onClose: () => void;
  item: UnifiedItem | null;
  defaultCollectionId?: string | null;
}

export const AttachToCollectionModal: React.FC<AttachToCollectionModalProps> = ({
  isOpen,
  onClose,
  item,
  defaultCollectionId,
}) => {
  const queryClient = useQueryClient();
  const [selectedCollectionId, setSelectedCollectionId] = useState('');
  const [isSubmitting, setIsSubmitting] = useState(false);

  const { data: collections = [], isLoading } = useQuery({
    queryKey: ['knowledgeCollections'],
    queryFn: collectionApi.getActiveCollections,
    enabled: isOpen,
  });

  const activeCollections = useMemo(
    () => collections.filter((collection: KnowledgeCollection) => collection.status === 'ACTIVE'),
    [collections]
  );

  useEffect(() => {
    if (!isOpen) return;
    setSelectedCollectionId(defaultCollectionId || '');
  }, [isOpen, defaultCollectionId]);

  const handleSubmit = async () => {
    if (!item) return;

    if (!selectedCollectionId) {
      toast.error('Выберите коллекцию');
      return;
    }

    try {
      setIsSubmitting(true);
      await collectionApi.addItemToCollection(selectedCollectionId, {
        itemId: item.id,
        itemType: item.type === 'file' ? 'FILE' : 'PAGE',
      });

      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['knowledgeCollections'] }),
        queryClient.invalidateQueries({ queryKey: ['collection-pages', selectedCollectionId] }),
        queryClient.invalidateQueries({ queryKey: ['collection-files', selectedCollectionId] }),
      ]);

      toast.success(`"${item.title}" закреплен в коллекции`);
      onClose();
    } catch (error) {
      console.error('Failed to attach item to collection:', error);
      toast.error('Не удалось закрепить элемент в коллекции');
    } finally {
      setIsSubmitting(false);
    }
  };

  if (!item) return null;

  return (
    <ModalOverlay
      isOpen={isOpen}
      onClose={onClose}
      title="Закрепление в коллекции"
    >
      <div className={styles.body}>
        <div className={styles.selectedInfo}>
          <h4 className={styles.sectionTitle}>Выбранный элемент</h4>
          <div className={styles.itemsList}>
            <div className={styles.itemRow}>
              <span className={styles.itemTitle}>{item.title}</span>
              <span className={styles.itemType}>
                {item.type === 'file' ? 'Файл' : 'Страница'}
              </span>
            </div>
          </div>
        </div>

        <div className={styles.fieldGroup}>
          <label className={styles.label}>Коллекция</label>
          {isLoading ? (
            <div className={styles.loadingState}>
              <Loader2 className="animate-spin" size={16} />
              <span>Загрузка коллекций...</span>
            </div>
          ) : activeCollections.length === 0 ? (
            <div className={styles.emptyState}>
              <p>Нет активных коллекций</p>
            </div>
          ) : (
            <select
              className={styles.select}
              value={selectedCollectionId}
              onChange={(event) => setSelectedCollectionId(event.target.value)}
              disabled={isSubmitting}
            >
              <option value="">Выберите коллекцию</option>
              {activeCollections.map((collection: KnowledgeCollection) => (
                <option key={collection.id} value={collection.id}>
                  {collection.name}
                </option>
              ))}
            </select>
          )}
        </div>
      </div>

      <div className={styles.footer}>
        <Button
          variant="secondary"
          onClick={onClose}
          disabled={isSubmitting}
        >
          Отмена
        </Button>
        <Button
          variant="primary"
          onClick={handleSubmit}
          disabled={isSubmitting || isLoading || activeCollections.length === 0}
          icon={isSubmitting ? <Loader2 size={16} className="animate-spin" /> : <FolderPlus size={16} />}
        >
          Закрепить
        </Button>
      </div>
    </ModalOverlay>
  );
};
