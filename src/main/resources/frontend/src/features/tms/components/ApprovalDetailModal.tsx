import React, { useState } from 'react';
import { X, Check, XCircle, Edit, MessageSquare, GitCompare } from 'lucide-react';
import { PendingApproval } from '../types';
import { ModalOverlay, Button } from '../../../components';
import { alertAction } from '@/components/confirmation/confirmAction';
import styles from './ApprovalDetailModal.module.css';

interface ApprovalDetailModalProps {
  approval: PendingApproval;
  isOpen: boolean;
  onClose: () => void;
  onApprove: (approvalId: string, comments?: string) => void;
  onReject: (approvalId: string, reason: string) => void;
  onRequestChanges: (approvalId: string, comments: string) => void;
  isLoading?: boolean;
}

export const ApprovalDetailModal: React.FC<ApprovalDetailModalProps> = ({
  approval,
  isOpen,
  onClose,
  onApprove,
  onReject,
  onRequestChanges,
  isLoading = false,
}) => {
  const [comments, setComments] = useState('');
  const [mode, setMode] = useState<'view' | 'compare' | 'edit'>('view');
  const [editedContent, setEditedContent] = useState(approval.context);

  const handleApprove = () => {
    onApprove(approval.id, comments || undefined);
  };

  const handleReject = async () => {
    if (!comments.trim()) {
      await alertAction({
        title: 'Нужна причина отклонения',
        message: 'Пожалуйста, укажите причину отклонения.',
      });
      return;
    }
    onReject(approval.id, comments);
  };

  const handleRequestChanges = async () => {
    if (!comments.trim()) {
      await alertAction({
        title: 'Опишите необходимые изменения',
        message: 'Пожалуйста, укажите, что необходимо изменить.',
      });
      return;
    }
    onRequestChanges(approval.id, comments);
  };

  const getApprovalTypeLabel = (type: string) => {
    switch (type) {
      case 'GENERATION':
        return 'Генерация тест-кейса';
      case 'REVIEW':
        return 'ИИ-ревью';
      case 'EDIT':
        return 'Редактирование';
      case 'DETAILING':
        return 'Детализация';
      default:
        return type;
    }
  };

  const renderGeneratedContent = () => {
    const context = approval.context;
    
    return (
      <div className={styles.contentSection}>
        <h4>Сгенерированный контент</h4>
        
        {context.title && (
          <div className={styles.field}>
            <label>Название:</label>
            <p>{context.title as string}</p>
          </div>
        )}
        
        {context.description && (
          <div className={styles.field}>
            <label>Описание:</label>
            <p>{context.description as string}</p>
          </div>
        )}
        
        {context.steps && Array.isArray(context.steps) && (
          <div className={styles.field}>
            <label>Шаги:</label>
            <ol className={styles.stepsList}>
              {(context.steps as string[]).map((step, index) => (
                <li key={index}>{step}</li>
              ))}
            </ol>
          </div>
        )}
        
        {context.expectedResult && (
          <div className={styles.field}>
            <label>Ожидаемый результат:</label>
            <p>{context.expectedResult as string}</p>
          </div>
        )}
        
        {context.priority && (
          <div className={styles.field}>
            <label>Приоритет:</label>
            <span className={`${styles.badge} ${styles[`priority-${(context.priority as string).toLowerCase()}`]}`}>
              {context.priority as string}
            </span>
          </div>
        )}
        
        {context.tags && Array.isArray(context.tags) && (
          <div className={styles.field}>
            <label>Теги:</label>
            <div className={styles.tagsList}>
              {(context.tags as string[]).map((tag, index) => (
                <span key={index} className={styles.tag}>{tag}</span>
              ))}
            </div>
          </div>
        )}
      </div>
    );
  };

  return (
    <ModalOverlay
      isOpen={isOpen}
      onClose={onClose}
      title={getApprovalTypeLabel(approval.approvalType)}
    >
      <div className={styles.meta}>
        <div className={styles.metaItem}>
          <span className={styles.metaLabel}>Запрошено:</span>
          <span>{new Date(approval.requestedAt).toLocaleString('ru-RU')}</span>
        </div>
        <div className={styles.metaItem}>
          <span className={styles.metaLabel}>Автор запроса:</span>
          <span>{approval.requestedBy}</span>
        </div>
        {approval.testCaseId && (
          <div className={styles.metaItem}>
            <span className={styles.metaLabel}>Тест-кейс ID:</span>
            <span className={styles.idLink}>{approval.testCaseId.slice(0, 8)}</span>
          </div>
        )}
      </div>

      <div className={styles.content}>
        {mode === 'view' && renderGeneratedContent()}
        
        {mode === 'compare' && (
          <div className={styles.compareView}>
            <div className={styles.compareColumn}>
              <h4>Оригинал</h4>
              <p className={styles.emptyState}>Нет данных для сравнения</p>
            </div>
            <div className={styles.compareColumn}>
              <h4>Изменения</h4>
              {renderGeneratedContent()}
            </div>
          </div>
        )}
      </div>

      <div className={styles.commentsSection}>
        <label htmlFor="comments">
          <MessageSquare size={16} />
          Комментарий
        </label>
        <textarea
          id="comments"
          value={comments}
          onChange={(e) => setComments(e.target.value)}
          placeholder="Добавьте комментарий..."
          rows={3}
        />
      </div>

      {approval.status === 'PENDING' && (
        <div className={styles.actions}>
          <div className={styles.viewToggle}>
            <Button
              variant={mode === 'view' ? 'primary' : 'secondary'}
              size="small"
              onClick={() => setMode('view')}
            >
              Просмотр
            </Button>
            <Button
              variant={mode === 'compare' ? 'primary' : 'secondary'}
              size="small"
              icon={<GitCompare size={14} />}
              onClick={() => setMode('compare')}
            >
              Сравнить
            </Button>
          </div>
          
          <div className={styles.mainActions}>
            <Button
              variant="destructive"
              icon={<XCircle size={16} />}
              onClick={handleReject}
              disabled={isLoading}
            >
              Отклонить
            </Button>
            <Button
              variant="secondary"
              icon={<Edit size={16} />}
              onClick={handleRequestChanges}
              disabled={isLoading}
            >
              Запросить изменения
            </Button>
            <Button
              variant="primary"
              icon={<Check size={16} />}
              onClick={handleApprove}
              disabled={isLoading}
            >
              Утвердить
            </Button>
          </div>
        </div>
      )}

      {approval.status !== 'PENDING' && (
        <div className={styles.resolvedInfo}>
          {approval.reviewedBy && (
            <p>
              <strong>{approval.status === 'APPROVED' ? 'Утвердил(а):' : 'Отклонил(а):'}</strong> {approval.reviewedBy}
            </p>
          )}
          {approval.reviewedAt && (
            <p>
              <strong>Дата:</strong> {new Date(approval.reviewedAt).toLocaleString('ru-RU')}
            </p>
          )}
          {approval.comments && (
            <p>
              <strong>Комментарий:</strong> {approval.comments}
            </p>
          )}
        </div>
      )}
    </ModalOverlay>
  );
};

export default ApprovalDetailModal;
