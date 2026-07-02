import React, { useState, useEffect } from 'react';
import { Plus, Loader2, X, Save } from 'lucide-react';
import {
  RequirementType,
  RequirementPriority,
  RequirementDto,
  createRequirement,
  updateRequirement,
  getRequirementTypeLabel,
  getRequirementPriorityLabel,
} from '../../api/requirementsApi';
import styles from './styles/Traceability.module.css';

interface RequirementEditorProps {
  isOpen: boolean;
  onClose: () => void;
  projectId: string;
  onRequirementCreated: () => void;
  requirement?: RequirementDto | null;
}

const REQUIREMENT_TYPES: { value: RequirementType; label: string }[] = [
  { value: 'FUNCTIONAL', label: 'Функциональное' },
  { value: 'NON_FUNCTIONAL', label: 'Нефункциональное' },
  { value: 'BUSINESS_RULE', label: 'Бизнес-правило' },
  { value: 'CONSTRAINT', label: 'Ограничение' },
  { value: 'SECURITY', label: 'Безопасность' },
  { value: 'PERFORMANCE', label: 'Производительность' },
  { value: 'USABILITY', label: 'Юзабилити' },
];

const REQUIREMENT_PRIORITIES: { value: RequirementPriority; label: string }[] = [
  { value: 'CRITICAL', label: 'Критический' },
  { value: 'HIGH', label: 'Высокий' },
  { value: 'MEDIUM', label: 'Средний' },
  { value: 'LOW', label: 'Низкий' },
  { value: 'OPTIONAL', label: 'Опциональный' },
];

interface FormData {
  title: string;
  description: string;
  type: RequirementType;
  priority: RequirementPriority;
}

const initialFormData: FormData = {
  title: '',
  description: '',
  type: 'FUNCTIONAL',
  priority: 'MEDIUM',
};

export const RequirementEditor: React.FC<RequirementEditorProps> = ({
  isOpen,
  onClose,
  projectId,
  onRequirementCreated,
  requirement,
}) => {
  const [formData, setFormData] = useState<FormData>(initialFormData);
  const [creating, setCreating] = useState(false);
  const [errors, setErrors] = useState<Record<string, string>>({});

  const isEditMode = !!requirement;

  // Инициализация формы при редактировании
  useEffect(() => {
    if (requirement) {
      setFormData({
        title: requirement.title || '',
        description: requirement.description || '',
        type: requirement.type || 'FUNCTIONAL',
        priority: requirement.priority || 'MEDIUM',
      });
    } else {
      setFormData(initialFormData);
    }
    setErrors({});
  }, [requirement, isOpen]);

  const validateForm = (): boolean => {
    const newErrors: Record<string, string> = {};

    if (!formData.title.trim()) {
      newErrors.title = 'Название обязательно';
    } else if (formData.title.length < 5) {
      newErrors.title = 'Название должно содержать минимум 5 символов';
    }

    if (formData.description && formData.description.length > 2000) {
      newErrors.description = 'Описание слишком длинное (макс. 2000 символов)';
    }

    setErrors(newErrors);
    return Object.keys(newErrors).length === 0;
  };

  const handleSubmit = async () => {
    if (!validateForm()) return;

    setCreating(true);
    try {
      if (isEditMode && requirement) {
        // Редактирование
        await updateRequirement(requirement.id, {
          title: formData.title.trim(),
          description: formData.description.trim() || undefined,
          type: formData.type,
          priority: formData.priority,
        });
      } else {
        // Создание
        await createRequirement({
          projectId,
          title: formData.title.trim(),
          description: formData.description.trim() || undefined,
          type: formData.type,
          priority: formData.priority,
          status: 'DRAFT',
          sourceType: 'MANUAL',
        });
      }

      setFormData(initialFormData);
      setErrors({});
      onRequirementCreated();
      onClose();
    } catch (error) {
      console.error('Не удалось сохранить требование:', error);
      setErrors({ submit: isEditMode ? 'Не удалось обновить требование. Попробуйте ещё раз.' : 'Не удалось создать требование. Попробуйте ещё раз.' });
    } finally {
      setCreating(false);
    }
  };

  const handleClose = () => {
    setFormData(initialFormData);
    setErrors({});
    onClose();
  };

  if (!isOpen) return null;

  return (
    <div className={styles.modalOverlay} onClick={handleClose}>
      <div className={styles.linkEditorModal} onClick={(e) => e.stopPropagation()}>
        <div className={styles.modalHeader}>
          <h3>{isEditMode ? 'Редактирование требования' : 'Новое требование'}</h3>
          <button className={styles.closeButton} onClick={handleClose}>
            <X size={20} />
          </button>
        </div>

        <div className={styles.modalBody}>
          {/* Title */}
          <div className={styles.formGroup}>
            <label className={styles.formLabel}>
              Название <span className={styles.required}>*</span>
            </label>
            <input
              type="text"
              className={`${styles.formInput} ${errors.title ? styles.inputError : ''}`}
              placeholder="Введите название требования"
              value={formData.title}
              onChange={(e) => setFormData({ ...formData, title: e.target.value })}
              maxLength={200}
            />
            {errors.title && (
              <span className={styles.errorMessage}>{errors.title}</span>
            )}
          </div>

          {/* Description */}
          <div className={styles.formGroup}>
            <label className={styles.formLabel}>Описание</label>
            <textarea
              className={`${styles.formTextarea} ${errors.description ? styles.inputError : ''}`}
              placeholder="Опишите требование подробнее (опционально)"
              value={formData.description}
              onChange={(e) => setFormData({ ...formData, description: e.target.value })}
              rows={4}
              maxLength={2000}
            />
            {errors.description && (
              <span className={styles.errorMessage}>{errors.description}</span>
            )}
            <span className={styles.charCount}>
              {formData.description.length}/2000
            </span>
          </div>

          {/* Type and Priority */}
          <div className={styles.formRow}>
            <div className={styles.selectField}>
              <label className={styles.formLabel}>Тип</label>
              <select
                value={formData.type}
                onChange={(e) =>
                  setFormData({ ...formData, type: e.target.value as RequirementType })
                }
              >
                {REQUIREMENT_TYPES.map((type) => (
                  <option key={type.value} value={type.value}>
                    {type.label}
                  </option>
                ))}
              </select>
            </div>

            <div className={styles.selectField}>
              <label className={styles.formLabel}>Приоритет</label>
              <select
                value={formData.priority}
                onChange={(e) =>
                  setFormData({ ...formData, priority: e.target.value as RequirementPriority })
                }
              >
                {REQUIREMENT_PRIORITIES.map((priority) => (
                  <option key={priority.value} value={priority.value}>
                    {priority.label}
                  </option>
                ))}
              </select>
            </div>
          </div>

          {/* Сообщение об ошибке */}
          {errors.submit && (
            <div className={styles.submitError}>{errors.submit}</div>
          )}

          {/* Actions */}
          <div className={styles.modalActions}>
            <button
              className={`${styles.button} ${styles.buttonSecondary}`}
              onClick={handleClose}
              disabled={creating}
            >
              Отмена
            </button>
            <button
              className={`${styles.button} ${styles.buttonPrimary}`}
              onClick={handleSubmit}
              disabled={creating}
            >
              {creating ? (
                <>
                  <Loader2 size={16} className={styles.spinIcon} />
                  {isEditMode ? 'Сохранение...' : 'Создание...'}
                </>
              ) : (
                <>
                  {isEditMode ? <Save size={16} /> : <Plus size={16} />}
                  {isEditMode ? 'Сохранить' : 'Создать'}
                </>
              )}
            </button>
          </div>
        </div>
      </div>
    </div>
  );
};
