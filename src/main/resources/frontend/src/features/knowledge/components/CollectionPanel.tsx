import React, { useState, useEffect } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Save, Loader2 } from 'lucide-react';
import toast from 'react-hot-toast';
import { KnowledgeCollection } from '../types/collection.types';
import * as api from '../api/collectionApi';
import styles from './CollectionPanel.module.css';

interface CollectionPanelProps {
  isOpen: boolean;
  onClose: () => void;
  mode: 'create' | 'edit';
  collection?: KnowledgeCollection | null;
}

export const CollectionPanel: React.FC<CollectionPanelProps> = ({
  isOpen,
  onClose,
  mode,
  collection,
}) => {
  const queryClient = useQueryClient();
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [errors, setErrors] = useState<{ name?: string }>({});

  // Reset form when panel opens or collection changes
  useEffect(() => {
    if (isOpen) {
      if (mode === 'edit' && collection) {
        setName(collection.name);
        setDescription(collection.description || '');
      } else {
        setName('');
        setDescription('');
      }
      setErrors({});
    }
  }, [isOpen, mode, collection]);

  // Create mutation
  const createMutation = useMutation({
    mutationFn: api.createCollection,
    onSuccess: () => {
      toast.success('Коллекция создана');
      queryClient.invalidateQueries({ queryKey: ['knowledgeCollections'] });
      onClose();
    },
    onError: (error: Error) => {
      toast.error(`Ошибка создания: ${error.message}`);
    },
  });

  // Update mutation
  const updateMutation = useMutation({
    mutationFn: ({ id, data }: { id: string; data: { name: string; description?: string } }) =>
      api.updateCollection(id, data),
    onSuccess: () => {
      toast.success('Коллекция обновлена');
      queryClient.invalidateQueries({ queryKey: ['knowledgeCollections'] });
      onClose();
    },
    onError: (error: Error) => {
      toast.error(`Ошибка обновления: ${error.message}`);
    },
  });

  const validate = (): boolean => {
    const newErrors: { name?: string } = {};

    if (!name.trim()) {
      newErrors.name = 'Название коллекции обязательно';
    }

    setErrors(newErrors);
    return Object.keys(newErrors).length === 0;
  };

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();

    if (!validate()) return;

    const data = {
      name: name.trim(),
      description: description.trim() || undefined,
    };

    if (mode === 'create') {
      createMutation.mutate(data);
    } else if (mode === 'edit' && collection) {
      updateMutation.mutate({ id: collection.id, data });
    }
  };

  const handleClose = () => {
    if (createMutation.isPending || updateMutation.isPending) return;
    onClose();
  };

  const isPending = createMutation.isPending || updateMutation.isPending;
  const title = mode === 'create' ? 'Новая коллекция' : 'Редактирование коллекции';

  if (!isOpen) return null;

    return (
        <div className={styles.overlay} onClick={handleClose}>
            <div className={styles.modal} onClick={(e) => e.stopPropagation()}>
                <h2 className={styles.title}>{title}</h2>

                <form onSubmit={handleSubmit}>
                    <div className={styles.field}>
                        <label className={styles.label} htmlFor="collection-name">
                            Название *
                        </label>
                        <input
                            id="collection-name"
                            type="text"
                            className={`${styles.input} ${errors.name ? styles.error : ''}`}
                            value={name}
                            onChange={(e) => setName(e.target.value)}
                            placeholder="Например: Документация API"
                            disabled={isPending}
                            autoFocus
                        />
                        {errors.name && <span className={styles.errorMessage}>{errors.name}</span>}
                    </div>

                    <div className={styles.field}>
                        <label className={styles.label} htmlFor="collection-description">
                            Описание
                        </label>
                        <textarea
                            id="collection-description"
                            className={styles.textarea}
                            value={description}
                            onChange={(e) => setDescription(e.target.value)}
                            placeholder="Краткое описание коллекции..."
                            disabled={isPending}
                            rows={3}
                        />
                        <span className={styles.hint}>Необязательно. Помогает понять назначение коллекции.</span>
                    </div>
                </form>

                <div className={styles.footer}>
                    <button
                        type="button"
                        className={styles.cancelButton}
                        onClick={handleClose}
                        disabled={isPending}
                    >
                        Отмена
                    </button>
                    <button
                        type="button"
                        className={styles.saveButton}
                        onClick={handleSubmit}
                        disabled={isPending}
                    >
                        {isPending ? (
                            <>
                                <Loader2 size={16} className="spin" />
                                <span>Сохранение...</span>
                            </>
                        ) : (
                            <>
                                <Save size={16} />
                                <span>Сохранить</span>
                            </>
                        )}
                    </button>
                </div>
            </div>
        </div>
    );
};
