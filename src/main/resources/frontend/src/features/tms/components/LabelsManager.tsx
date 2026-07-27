import React, { useState } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Plus, X, Loader2, Tag, Edit2, Trash2 } from 'lucide-react';
import { TestCaseLabel, CreateLabelRequest } from '../types';
import * as api from '../api/testCaseExtendedApi';
import { Heading } from '../../../components/elements';
import { confirmAction } from '@/components/confirmation/confirmAction';
import styles from './LabelsManager.module.css';

interface LabelsManagerProps {
  projectId: string;
  onSelectLabel?: (label: TestCaseLabel) => void;
  selectedLabelIds?: string[];
  editable?: boolean;
}

export const LabelsManager: React.FC<LabelsManagerProps> = ({
  projectId,
  onSelectLabel,
  selectedLabelIds = [],
  editable = false
}) => {
  const queryClient = useQueryClient();
  const [isCreating, setIsCreating] = useState(false);
  const [editingLabel, setEditingLabel] = useState<TestCaseLabel | null>(null);
  const [formData, setFormData] = useState<CreateLabelRequest>({
    name: '',
    color: '#6366f1',
    description: '',
    priority: 0
  });

  const { data: labels, isLoading } = useQuery({
    queryKey: ['projectLabels', projectId],
    queryFn: () => api.getProjectLabels(projectId)
  });

  const createMutation = useMutation({
    mutationFn: (request: CreateLabelRequest) => api.createLabel(projectId, request),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['projectLabels', projectId] });
      setIsCreating(false);
      resetForm();
    }
  });

  const updateMutation = useMutation({
    mutationFn: ({ labelId, request }: { labelId: string; request: CreateLabelRequest }) =>
      api.updateLabel(labelId, request),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['projectLabels', projectId] });
      setEditingLabel(null);
      resetForm();
    }
  });

  const deleteMutation = useMutation({
    mutationFn: (labelId: string) => api.deleteLabel(projectId, labelId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['projectLabels', projectId] });
    }
  });

  const resetForm = () => {
    setFormData({ name: '', color: '#6366f1', description: '', priority: 0 });
  };

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (editingLabel) {
      updateMutation.mutate({ labelId: editingLabel.id, request: formData });
    } else {
      createMutation.mutate(formData);
    }
  };

  const handleEdit = (label: TestCaseLabel) => {
    setEditingLabel(label);
    setFormData({
      name: label.name,
      color: label.color,
      description: label.description || '',
      priority: label.priority
    });
    setIsCreating(true);
  };

  const handleDelete = async (labelId: string) => {
    if (await confirmAction('Удалить лейбл?')) {
      deleteMutation.mutate(labelId);
    }
  };

  const predefinedColors = [
    '#dc3545', '#fd7e14', '#ffc107', '#28a745', '#20c997',
    '#17a2b8', '#6366f1', '#6f42c1', '#e83e8c', '#6c757d'
  ];

  if (isLoading) {
    return (
      <div className={styles.loading}>
        <Loader2 size={24} className={styles.spinner} />
      </div>
    );
  }

  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <Heading level={3} className={styles.title}>Лейблы</Heading>
        {editable && !isCreating && (
          <button
            onClick={() => setIsCreating(true)}
            className={styles.addButton}
          >
            <Plus size={16} />
            Добавить
          </button>
        )}
      </div>

      {isCreating && (
        <form onSubmit={handleSubmit} className={styles.form}>
          <div className={styles.formGroup}>
            <label className={styles.label}>Название</label>
            <input
              type="text"
              value={formData.name}
              onChange={(e) => setFormData({ ...formData, name: e.target.value })}
              className={styles.input}
              placeholder="Название лейбла"
              required
            />
          </div>

          <div className={styles.formGroup}>
            <label className={styles.label}>Цвет</label>
            <div className={styles.colorPicker}>
              {predefinedColors.map((color) => (
                <button
                  key={color}
                  type="button"
                  className={`${styles.colorOption} ${formData.color === color ? styles.selected : ''}`}
                  style={{ backgroundColor: color }}
                  onClick={() => setFormData({ ...formData, color })}
                />
              ))}
            </div>
          </div>

          <div className={styles.formGroup}>
            <label className={styles.label}>Описание</label>
            <input
              type="text"
              value={formData.description}
              onChange={(e) => setFormData({ ...formData, description: e.target.value })}
              className={styles.input}
              placeholder="Описание (опционально)"
            />
          </div>

          <div className={styles.formActions}>
            <button type="submit" className={styles.submitButton}>
              {createMutation.isPending || updateMutation.isPending ? (
                <Loader2 size={16} className={styles.spinner} />
              ) : (
                editingLabel ? 'Сохранить' : 'Создать'
              )}
            </button>
            <button
              type="button"
              onClick={() => { setIsCreating(false); setEditingLabel(null); resetForm(); }}
              className={styles.cancelButton}
            >
              Отмена
            </button>
          </div>
        </form>
      )}

      <div className={styles.labelsList}>
        {labels?.map((label) => (
          <div
            key={label.id}
            className={`${styles.labelItem} ${selectedLabelIds.includes(label.id) ? styles.selected : ''}`}
            onClick={() => onSelectLabel?.(label)}
          >
            <span
              className={styles.labelBadge}
              style={{ backgroundColor: label.color }}
            >
              {label.name}
            </span>
            {editable && (
              <div className={styles.labelActions}>
                <button
                  onClick={(e) => { e.stopPropagation(); handleEdit(label); }}
                  className={styles.iconButton}
                >
                  <Edit2 size={14} />
                </button>
                <button
                  onClick={(e) => { e.stopPropagation(); handleDelete(label.id); }}
                  className={styles.iconButton}
                >
                  <Trash2 size={14} />
                </button>
              </div>
            )}
          </div>
        ))}
        {(!labels || labels.length === 0) && !isCreating && (
          <p className={styles.empty}>Нет лейблов</p>
        )}
      </div>
    </div>
  );
};

export default LabelsManager;
