import React, { useState, useEffect } from 'react';
import { PendingApproval, ApprovalType } from '../types';
import {
  getPendingApprovals,
  getProjectPendingApprovals,
  approveRequest,
  rejectRequest,
  bulkApprove
} from '../api/testCaseApi';
import { Heading } from '../../../components/elements';
import styles from './ApprovalQueuePanel.module.css';

interface ApprovalQueuePanelProps {
  projectId?: string;
  onApprovalHandled?: (approvalId: string, approved: boolean) => void;
}

export const ApprovalQueuePanel: React.FC<ApprovalQueuePanelProps> = ({
  projectId,
  onApprovalHandled
}) => {
  const [approvals, setApprovals] = useState<PendingApproval[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set());
  const [processingId, setProcessingId] = useState<string | null>(null);
  const [rejectModalOpen, setRejectModalOpen] = useState(false);
  const [rejectingApproval, setRejectingApproval] = useState<PendingApproval | null>(null);
  const [rejectionReason, setRejectionReason] = useState('');

  const fetchApprovals = async () => {
    try {
      setIsLoading(true);
      setError(null);
      const data = projectId
        ? await getProjectPendingApprovals(projectId)
        : await getPendingApprovals();
      setApprovals(data);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Не удалось загрузить согласования');
    } finally {
      setIsLoading(false);
    }
  };

  useEffect(() => {
    fetchApprovals();
  }, [projectId]);

  const handleApprove = async (approvalId: string) => {
    try {
      setProcessingId(approvalId);
      await approveRequest(approvalId);
      setApprovals(prev => prev.filter(a => a.id !== approvalId));
      setSelectedIds(prev => {
        const next = new Set(prev);
        next.delete(approvalId);
        return next;
      });
      onApprovalHandled?.(approvalId, true);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Не удалось согласовать');
    } finally {
      setProcessingId(null);
    }
  };

  const handleReject = async () => {
    if (!rejectingApproval || !rejectionReason.trim()) return;

    try {
      setProcessingId(rejectingApproval.id);
      await rejectRequest(rejectingApproval.id, rejectionReason);
      setApprovals(prev => prev.filter(a => a.id !== rejectingApproval.id));
      setSelectedIds(prev => {
        const next = new Set(prev);
        next.delete(rejectingApproval.id);
        return next;
      });
      onApprovalHandled?.(rejectingApproval.id, false);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Не удалось отклонить');
    } finally {
      setProcessingId(null);
      setRejectModalOpen(false);
      setRejectingApproval(null);
      setRejectionReason('');
    }
  };

  const handleBulkApprove = async () => {
    if (selectedIds.size === 0) return;

    try {
      setProcessingId('bulk');
      await bulkApprove(Array.from(selectedIds));
      setApprovals(prev => prev.filter(a => !selectedIds.has(a.id)));
      setSelectedIds(new Set());
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Не удалось выполнить массовое согласование');
    } finally {
      setProcessingId(null);
    }
  };

  const toggleSelection = (id: string) => {
    setSelectedIds(prev => {
      const next = new Set(prev);
      if (next.has(id)) {
        next.delete(id);
      } else {
        next.add(id);
      }
      return next;
    });
  };

  const toggleAll = () => {
    if (selectedIds.size === approvals.length) {
      setSelectedIds(new Set());
    } else {
      setSelectedIds(new Set(approvals.map(a => a.id)));
    }
  };

  const getApprovalTypeLabel = (type: ApprovalType): string => {
    switch (type) {
      case 'GENERATION': return 'Генерация';
      case 'REVIEW': return 'Ревью';
      case 'EDIT': return 'Редактирование';
      case 'DETAILING': return 'Детализация';
      default: return type;
    }
  };

  const getApprovalTypeIcon = (type: ApprovalType): string => {
    switch (type) {
      case 'GENERATION': return '✨';
      case 'REVIEW': return '🔍';
      case 'EDIT': return '✏️';
      case 'DETAILING': return '📋';
      default: return '📄';
    }
  };

  const formatDate = (dateStr: string): string => {
    const date = new Date(dateStr);
    return date.toLocaleString('ru-RU', {
      day: '2-digit',
      month: '2-digit',
      hour: '2-digit',
      minute: '2-digit'
    });
  };

  if (isLoading) {
    return (
      <div className={styles.panel}>
        <div className={styles.loading}>Загрузка...</div>
      </div>
    );
  }

  if (error) {
    return (
      <div className={styles.panel}>
        <div className={styles.error}>{error}</div>
        <button className={styles.retryButton} onClick={fetchApprovals}>
          Повторить
        </button>
      </div>
    );
  }

  if (approvals.length === 0) {
    return (
      <div className={styles.panel}>
        <div className={styles.empty}>
          <span className={styles.emptyIcon}>✓</span>
          <span className={styles.emptyText}>Нет ожидающих утверждений</span>
        </div>
      </div>
    );
  }

  return (
    <div className={styles.panel}>
      <div className={styles.header}>
        <Heading level={3}>Ожидают утверждения</Heading>
        <span className={styles.count}>{approvals.length}</span>
      </div>

      {selectedIds.size > 0 && (
        <div className={styles.bulkActions}>
          <span>Выбрано: {selectedIds.size}</span>
          <button
            className={styles.bulkApproveButton}
            onClick={handleBulkApprove}
            disabled={processingId === 'bulk'}
          >
            Утвердить все
          </button>
        </div>
      )}

      <div className={styles.list}>
        <div className={styles.listHeader}>
          <label className={styles.checkbox}>
            <input
              type="checkbox"
              checked={selectedIds.size === approvals.length}
              onChange={toggleAll}
            />
          </label>
          <span className={styles.colType}>Тип</span>
          <span className={styles.colInfo}>Информация</span>
          <span className={styles.colDate}>Дата</span>
          <span className={styles.colActions}>Действия</span>
        </div>

        {approvals.map(approval => (
          <div key={approval.id} className={styles.item}>
            <label className={styles.checkbox}>
              <input
                type="checkbox"
                checked={selectedIds.has(approval.id)}
                onChange={() => toggleSelection(approval.id)}
              />
            </label>
            <div className={styles.colType}>
              <span className={styles.typeIcon}>
                {getApprovalTypeIcon(approval.approvalType)}
              </span>
              <span className={styles.typeLabel}>
                {getApprovalTypeLabel(approval.approvalType)}
              </span>
            </div>
            <div className={styles.colInfo}>
              <div className={styles.requestedBy}>
                Запросил: {approval.requestedBy}
              </div>
              {approval.context?.title && (
                <div className={styles.contextTitle}>
                  {approval.context.title as string}
                </div>
              )}
            </div>
            <div className={styles.colDate}>
              {formatDate(approval.createdAt)}
            </div>
            <div className={styles.colActions}>
              <button
                className={styles.approveButton}
                onClick={() => handleApprove(approval.id)}
                disabled={processingId === approval.id}
              >
                ✓
              </button>
              <button
                className={styles.rejectButton}
                onClick={() => {
                  setRejectingApproval(approval);
                  setRejectModalOpen(true);
                }}
                disabled={processingId === approval.id}
              >
                ✕
              </button>
            </div>
          </div>
        ))}
      </div>

      {/* Модальное окно отклонения */}
      {rejectModalOpen && (
        <div className={styles.modalOverlay}>
          <div className={styles.modal}>
            <div className={styles.modalHeader}>
              <h4>Отклонить запрос</h4>
              <button
                className={styles.modalClose}
                onClick={() => {
                  setRejectModalOpen(false);
                  setRejectingApproval(null);
                  setRejectionReason('');
                }}
              >
                ×
              </button>
            </div>
            <div className={styles.modalContent}>
              <label className={styles.modalLabel}>
                Причина отклонения:
                <textarea
                  className={styles.modalTextarea}
                  value={rejectionReason}
                  onChange={(e) => setRejectionReason(e.target.value)}
                  placeholder="Укажите причину отклонения..."
                  rows={4}
                />
              </label>
            </div>
            <div className={styles.modalFooter}>
              <button
                className={styles.modalCancelButton}
                onClick={() => {
                  setRejectModalOpen(false);
                  setRejectingApproval(null);
                  setRejectionReason('');
                }}
              >
                Отмена
              </button>
              <button
                className={styles.modalRejectButton}
                onClick={handleReject}
                disabled={!rejectionReason.trim()}
              >
                Отклонить
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};

export default ApprovalQueuePanel;
