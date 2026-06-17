import React, { useEffect, useMemo, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Loader2, MoveRight } from 'lucide-react';
import toast from 'react-hot-toast';
import { Button, FormGroup, ModalOverlay, Select } from '../../../components';
import { KnowledgePage } from '../../../types';
import * as knowledgeApi from '../api/knowledgeApi';
import * as spaceApi from '../api/spaceApi';
import { UnifiedItem } from '../types';
import styles from './GenerateTestsModal.module.css';

interface MovePageToSpaceModalProps {
  isOpen: boolean;
  onClose: () => void;
  item: UnifiedItem | null;
  onMoved?: (page: KnowledgePage) => void;
}

export const MovePageToSpaceModal: React.FC<MovePageToSpaceModalProps> = ({
  isOpen,
  onClose,
  item,
  onMoved,
}) => {
  const queryClient = useQueryClient();
  const [selectedSpaceId, setSelectedSpaceId] = useState('');
  const [isSubmitting, setIsSubmitting] = useState(false);

  const { data: spaces = [], isLoading } = useQuery({
    queryKey: ['knowledgeSpaces'],
    queryFn: spaceApi.getSpaces,
    enabled: isOpen,
  });

  const selectableSpaces = useMemo(() => {
    const activeSpaces = spaces.filter((space) => space.status === 'ACTIVE');
    const currentSpace = item?.spaceId
      ? spaces.find((space) => space.id === item.spaceId)
      : undefined;
    const allSelectableSpaces = currentSpace && !activeSpaces.some((space) => space.id === currentSpace.id)
      ? [...activeSpaces, currentSpace]
      : activeSpaces;

    return [...allSelectableSpaces]
      .sort((a, b) => (a.sortOrder - b.sortOrder) || a.name.localeCompare(b.name));
  }, [item?.spaceId, spaces]);

  const spaceNameById = useMemo(
    () => new Map(spaces.map((space) => [space.id, space.name])),
    [spaces]
  );

  useEffect(() => {
    if (!isOpen || item?.type !== 'page') {
      return;
    }

    setSelectedSpaceId(item.spaceId ?? '');
  }, [isOpen, item]);

  const currentSpaceId = item?.spaceId ?? '';
  const hasChanged = selectedSpaceId !== currentSpaceId;
  const currentSpaceName = item?.spaceId
    ? spaceNameById.get(item.spaceId) ?? 'Текущее пространство'
    : 'Без пространства';

  const handleClose = () => {
    if (isSubmitting) {
      return;
    }
    onClose();
  };

  const handleSubmit = async () => {
    if (!item || item.type !== 'page' || !hasChanged) {
      return;
    }

    try {
      setIsSubmitting(true);
      const updatedPage = await knowledgeApi.updateKnowledgePageSpace(item.id, {
        spaceId: selectedSpaceId || null,
      });

      queryClient.setQueryData(['knowledgePage', item.id], updatedPage);
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] }),
        queryClient.invalidateQueries({ queryKey: ['knowledge-page-tree'] }),
        queryClient.invalidateQueries({ queryKey: ['knowledgeSpaces'] }),
        queryClient.invalidateQueries({ queryKey: ['space-pages'] }),
      ]);

      toast.success('Страница перемещена');
      onMoved?.(updatedPage);
      onClose();
    } catch (error) {
      const message = error instanceof Error ? error.message : 'Не удалось переместить страницу';
      toast.error(message);
    } finally {
      setIsSubmitting(false);
    }
  };

  if (!item || item.type !== 'page') {
    return null;
  }

  return (
    <ModalOverlay
      isOpen={isOpen}
      onClose={handleClose}
      title="Переместить страницу"
    >
      <div className={styles.body}>
        <div className={styles.selectedInfo}>
          <h4 className={styles.sectionTitle}>Страница</h4>
          <div className={styles.itemsList}>
            <div className={styles.itemRow}>
              <span className={styles.itemTitle}>{item.title}</span>
              <span className={styles.itemType}>{currentSpaceName}</span>
            </div>
          </div>
        </div>

        <FormGroup label="Пространство">
          {isLoading ? (
            <div className={styles.loadingState}>
              <Loader2 className="animate-spin" size={16} />
              <span>Загрузка пространств...</span>
            </div>
          ) : (
            <Select
              options={[
                { value: '', label: 'Без пространства' },
                ...selectableSpaces.map((space) => ({
                  value: space.id,
                  label: space.name,
                })),
              ]}
              value={selectedSpaceId}
              onChange={(event) => setSelectedSpaceId(event.target.value)}
              disabled={isSubmitting}
            />
          )}
        </FormGroup>
      </div>

      <div className={styles.footer}>
        <Button
          variant="secondary"
          onClick={handleClose}
          disabled={isSubmitting}
        >
          Отмена
        </Button>
        <Button
          variant="primary"
          onClick={handleSubmit}
          disabled={isSubmitting || isLoading || !hasChanged}
          icon={isSubmitting ? <Loader2 size={16} className="animate-spin" /> : <MoveRight size={16} />}
        >
          {isSubmitting ? 'Перемещение...' : 'Переместить'}
        </Button>
      </div>
    </ModalOverlay>
  );
};

export default MovePageToSpaceModal;
