import React from 'react';
import { CheckCircle, XCircle, MessageSquare, AlertTriangle, LucideIcon } from 'lucide-react';
import { ReviewDecision, ReviewDecisionType } from '../types';
import sharedStyles from '../pages/styles/shared.module.css';

interface ReviewOption {
  value: ReviewDecisionType;
  label: string;
  description: string;
  icon: LucideIcon;
}

const reviewOptions: ReviewOption[] = [
  {
    value: ReviewDecision.APPROVED,
    label: 'Одобрить',
    description: 'Отправить на генерацию тест-кейсов',
    icon: CheckCircle
  },
  {
    value: ReviewDecision.NEEDS_CHANGES,
    label: 'Требуются изменения',
    description: 'Вернуть на доработку',
    icon: MessageSquare
  },
  {
    value: ReviewDecision.REJECTED,
    label: 'Отклонить',
    description: 'Черновик не актуален',
    icon: XCircle
  }
];

interface ReviewModalProps {
  title: string;
  isOpen: boolean;
  onClose: () => void;
  onSubmit: () => void;
  decision: ReviewDecisionType;
  onDecisionChange: (decision: ReviewDecisionType) => void;
  comments: string;
  onCommentsChange: (comments: string) => void;
  isSubmitting?: boolean;
  submitLabel?: string;
}

export const ReviewModal: React.FC<ReviewModalProps> = ({
  title,
  isOpen,
  onClose,
  onSubmit,
  decision,
  onDecisionChange,
  comments,
  onCommentsChange,
  isSubmitting = false,
  submitLabel = 'Отправить'
}) => {
  if (!isOpen) return null;

  return (
    <div className={sharedStyles['modal-overlay']} onClick={onClose}>
      <div className={sharedStyles.modal} onClick={(e) => e.stopPropagation()}>
        <h2>{title}</h2>

        <div className={sharedStyles['review-options']}>
          {reviewOptions.map((option) => {
            const Icon = option.icon;
            return (
              <label
                key={option.value}
                className={`${sharedStyles['review-option']} ${
                  decision === option.value ? sharedStyles.selected : ''
                }`}
              >
                <input
                  type="radio"
                  name="decision"
                  value={option.value}
                  checked={decision === option.value}
                  onChange={() => onDecisionChange(option.value)}
                />
                <Icon size={20} />
                <div>
                  <strong>{option.label}</strong>
                  <span>{option.description}</span>
                </div>
              </label>
            );
          })}
        </div>

        <div className={sharedStyles['form-group']}>
          <label>Комментарии</label>
          <textarea
            value={comments}
            onChange={(e) => onCommentsChange(e.target.value)}
            rows={4}
            placeholder="Ваши замечания..."
          />
        </div>

        <div className={sharedStyles['modal-actions']}>
          <button
            type="button"
            className={`${sharedStyles.btn} ${sharedStyles['btn-secondary']}`}
            onClick={onClose}
          >
            Отмена
          </button>
          <button
            type="button"
            className={`${sharedStyles.btn} ${sharedStyles['btn-primary']}`}
            onClick={onSubmit}
            disabled={isSubmitting}
          >
            {isSubmitting ? 'Отправка...' : submitLabel}
          </button>
        </div>
      </div>
    </div>
  );
};
