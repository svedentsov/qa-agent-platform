import React, { useState } from 'react';
import { X, GitMerge, Archive, Check, Link, Eye, AlertTriangle, Loader2 } from 'lucide-react';
import {
  DuplicatePair,
  DuplicateActionTypeType,
  DuplicateActionTypeLabels
} from '../types';
import styles from './DuplicateActionModal.module.css';

interface DuplicateActionModalProps {
  pair: DuplicatePair;
  isOpen: boolean;
  onClose: () => void;
  onConfirm: (action: DuplicateActionTypeType, reason?: string) => Promise<void>;
}

const actionConfig: Record<DuplicateActionTypeType, {
  icon: React.ReactNode;
  description: string;
  warning?: string;
  color: string;
}> = {
  MERGE: {
    icon: <GitMerge size={20} />,
    description: 'Объединить два тест-кейса в один. Шаги и данные будут скомбинированы.',
    warning: 'Дубликат будет удалён после объединения.',
    color: '#3b82f6'
  },
  DEPRECATE: {
    icon: <Archive size={20} />,
    description: 'Пометить дубликат как устаревший. Он будет перемещён в архив.',
    warning: 'Дубликат получит статус ARCHIVED.',
    color: '#f97316'
  },
  KEEP_BOTH: {
    icon: <Check size={20} />,
    description: 'Оставить оба тест-кейса без изменений. Они будут отмечены как проверенные.',
    color: '#28a745'
  },
  LINK_AS_RELATED: {
    icon: <Link size={20} />,
    description: 'Создать связь между тест-кейсами как "связанные".',
    color: '#6b7280'
  },
  NEEDS_REVIEW: {
    icon: <Eye size={20} />,
    description: 'Отметить пару как требующую ручного рассмотрения.',
    color: '#eab308'
  }
};

export const DuplicateActionModal: React.FC<DuplicateActionModalProps> = ({
  pair,
  isOpen,
  onClose,
  onConfirm
}) => {
  const [selectedAction, setSelectedAction] = useState<DuplicateActionTypeType>(
    pair.recommendedAction?.action ?? 'NEEDS_REVIEW'
  );
  const [reason, setReason] = useState('');
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  if (!isOpen) return null;

  const handleConfirm = async () => {
    setIsSubmitting(true);
    setError(null);
    try {
      await onConfirm(selectedAction, reason || undefined);
      onClose();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Произошла ошибка');
    } finally {
      setIsSubmitting(false);
    }
  };

  const config = actionConfig[selectedAction];

  return (
    <div className={styles.overlay} onClick={onClose}>
      <div className={styles.modal} onClick={e => e.stopPropagation()}>
        <div className={styles.header}>
          <h2 className={styles.title}>Применить действие</h2>
          <button className={styles.closeButton} onClick={onClose}>
            <X size={20} />
          </button>
        </div>

        <div className={styles.content}>
          <div className={styles.pairInfo}>
            <div className={styles.testCaseInfo}>
              <span className={styles.label}>Тест-кейс A:</span>
              <span className={styles.title}>{pair.testCaseATitle}</span>
            </div>
            <div className={styles.testCaseInfo}>
              <span className={styles.label}>Тест-кейс B:</span>
              <span className={styles.title}>{pair.testCaseBTitle}</span>
            </div>
            <div className={styles.similarityInfo}>
              Схожесть: {Math.round(pair.similarityScore * 100)}%
            </div>
          </div>

          <div className={styles.actionsList}>
            <h3 className={styles.sectionTitle}>Выберите действие:</h3>
            {(Object.keys(actionConfig) as DuplicateActionTypeType[]).map(action => {
              const cfg = actionConfig[action];
              const isSelected = selectedAction === action;
              const isRecommended = pair.recommendedAction?.action === action;

              return (
                <button
                  key={action}
                  className={`${styles.actionOption} ${isSelected ? styles.selected : ''}`}
                  onClick={() => setSelectedAction(action)}
                  style={{ borderColor: isSelected ? cfg.color : undefined }}
                >
                  <div className={styles.actionHeader}>
                    <span className={styles.actionIcon} style={{ color: cfg.color }}>
                      {cfg.icon}
                    </span>
                    <span className={styles.actionName}>
                      {DuplicateActionTypeLabels[action]}
                    </span>
                    {isRecommended && (
                      <span className={styles.recommendedBadge}>Рекомендуется</span>
                    )}
                  </div>
                  <p className={styles.actionDescription}>{cfg.description}</p>
                  {cfg.warning && (
                    <p className={styles.actionWarning}>
                      <AlertTriangle size={12} />
                      {cfg.warning}
                    </p>
                  )}
                </button>
              );
            })}
          </div>

          <div className={styles.reasonSection}>
            <label className={styles.reasonLabel}>
              Комментарий (опционально):
            </label>
            <textarea
              className={styles.reasonInput}
              value={reason}
              onChange={e => setReason(e.target.value)}
              placeholder="Укажите причину выбранного действия..."
              rows={3}
            />
          </div>

          {error && (
            <div className={styles.error}>
              {error}
            </div>
          )}
        </div>

        <div className={styles.footer}>
          <button
            className={styles.cancelButton}
            onClick={onClose}
            disabled={isSubmitting}
          >
            Отмена
          </button>
          <button
            className={styles.confirmButton}
            onClick={handleConfirm}
            disabled={isSubmitting}
            style={{ backgroundColor: config.color }}
          >
            {isSubmitting ? (
              <>
                <Loader2 size={16} className={styles.spinning} />
                Выполняется...
              </>
            ) : (
              <>
                {config.icon}
                Подтвердить
              </>
            )}
          </button>
        </div>
      </div>
    </div>
  );
};