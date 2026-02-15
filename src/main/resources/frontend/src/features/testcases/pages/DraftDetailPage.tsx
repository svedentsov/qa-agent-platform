import React from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  Edit3,
  Play,
  CheckCircle,
  XCircle,
  MessageSquare,
  Clock,
  User,
  GripVertical,
  ArrowRight
} from 'lucide-react';
import { DraftStatus } from '../types';
import * as api from '../api/testCaseApi';
import { StatusBadge } from '../components/StatusBadge';
import { useRouter } from '../../../hooks/useRouter';
import { useDraftId } from '../hooks/useTestCaseParams';
import { formatDateTime } from '../utils/formatters';
import { Button, PageHeader, PageHeaderAction, LoadingState, ErrorState } from '../components/shared';
import sharedStyles from './styles/shared.module.css';
import styles from './DraftDetailPage.module.css';

export const DraftDetailPage: React.FC = () => {
  const draftId = useDraftId();
  const { navigate } = useRouter();

  const { data: draft, isLoading, error } = useQuery({
    queryKey: ['checklistDraft', draftId],
    queryFn: () => api.getDraft(draftId!),
    enabled: !!draftId,
  });

  const getStatusIcon = (status: DraftStatus) => {
    switch (status) {
      case 'APPROVED':
        return <CheckCircle size={20} className={styles.statusIconApproved} />;
      case 'REJECTED':
        return <XCircle size={20} className={styles.statusIconRejected} />;
      case 'REVIEWING':
        return <MessageSquare size={20} className={styles.statusIconReviewing} />;
      default:
        return <Clock size={20} className={styles.statusIconDraft} />;
    }
  };

  const getStatusDescription = (status: DraftStatus) => {
    switch (status) {
      case 'DRAFT':
        return 'Черновик создан и ожидает ревью';
      case 'REVIEWING':
        return 'Черновик на рассмотрении';
      case 'APPROVED':
        return 'Черновик одобрен, можно генерировать тест-кейсы';
      case 'REJECTED':
        return 'Черновик отклонен, требуется доработка';
      default:
        return '';
    }
  };

  if (isLoading) {
    return <LoadingState message="Загрузка черновика..." />;
  }

  if (error || !draft) {
    return <ErrorState message="Черновик не найден или произошла ошибка" onRetry={() => navigate(-1)} retryLabel="Назад" />;
  }

  const canEdit = draft.status === 'DRAFT' || draft.status === 'REJECTED';
  const canGenerate = draft.status === 'APPROVED';

  const headerActions: PageHeaderAction[] = [];
  
  if (canEdit) {
    headerActions.push({
      label: 'Редактировать',
      icon: <Edit3 size={16} />,
      onClick: () => navigate(`/test-cases/drafts/${draftId}/edit`)
    });
  }
  
  if (canGenerate) {
    headerActions.push({
      label: 'Сгенерировать тест-кейсы',
      icon: <Play size={16} />,
      variant: 'primary',
      onClick: () => api.submitDraftForDetailing(draftId!, {})
    });
  }

  return (
    <>
      <PageHeader
        title="Просмотр черновика"
        onBack={() => navigate(-1)}
        badges={<StatusBadge status={draft.status} />}
        actions={headerActions}
      />

      <div className={sharedStyles['page-container']}>
        {/* Status Banner */}
        <div className={`${styles.statusBanner} ${styles[draft.status.toLowerCase()]}`}>
          {getStatusIcon(draft.status)}
          <div className={styles.statusInfo}>
            <span className={styles.statusLabel}>Статус</span>
            <span className={styles.statusDescription}>{getStatusDescription(draft.status)}</span>
          </div>
        </div>

        <div className={styles.contentGrid}>
          {/* Main Content */}
          <div className={styles.mainContent}>
            {/* Items Section */}
            <section className={sharedStyles['content-section']}>
              <div className={styles.sectionHeader}>
                <h3>
                  <GripVertical size={18} />
                  Пункты чек-листа ({draft.draftItems.length})
                </h3>
              </div>
              <div className={styles.itemsList}>
                {draft.draftItems.map((item, index) => (
                  <div key={item.id} className={styles.itemCard}>
                    <div className={styles.itemNumber}>{index + 1}</div>
                    <div className={styles.itemContent}>
                      <div className={styles.itemHeader}>
                        <h4 className={styles.itemTitle}>{item.title}</h4>
                        <StatusBadge status={item.priority} type="priority" />
                      </div>
                      {item.description && (
                        <p className={styles.itemDescription}>{item.description}</p>
                      )}
                      {item.tags && item.tags.length > 0 && (
                        <div className={styles.itemTags}>
                          {item.tags.map(tag => (
                            <span key={tag} className={styles.tag}>{tag}</span>
                          ))}
                        </div>
                      )}
                    </div>
                  </div>
                ))}
              </div>
            </section>

            {/* Review Comments */}
            {draft.reviewComments && (
              <section className={`${sharedStyles['content-section']} ${styles.reviewSection}`}>
                <h3>
                  <MessageSquare size={18} />
                  Комментарии ревью
                </h3>
                <div className={styles.reviewComments}>{draft.reviewComments}</div>
              </section>
            )}
          </div>

          {/* Sidebar */}
          <div className={styles.sidebar}>
            {/* Info Card */}
            <div className={sharedStyles['info-card']}>
              <h4>Информация</h4>

              <div className={sharedStyles['info-row']}>
                <Clock size={16} />
                <div>
                  <label>Создан</label>
                  <span>{formatDateTime(draft.createdAt)}</span>
                </div>
              </div>

              <div className={sharedStyles['info-row']}>
                <Clock size={16} />
                <div>
                  <label>Обновлен</label>
                  <span>{formatDateTime(draft.updatedAt)}</span>
                </div>
              </div>

              {draft.reviewedBy && (
                <div className={sharedStyles['info-row']}>
                  <User size={16} />
                  <div>
                    <label>Проверено</label>
                    <span>{draft.reviewedBy}</span>
                    <small>{formatDateTime(draft.reviewedAt)}</small>
                  </div>
                </div>
              )}

              <div className={sharedStyles['info-row']}>
                <CheckCircle size={16} />
                <div>
                  <label>Проверено человеком</label>
                  <span>{draft.humanReviewed ? 'Да' : 'Нет'}</span>
                </div>
              </div>

              <div className={sharedStyles['info-row']}>
                <User size={16} />
                <div>
                  <label>Сгенерировано агентом</label>
                  <span>{draft.generatedByAgent}</span>
                </div>
              </div>
            </div>

            {/* Actions Card */}
            <div className={`${sharedStyles['info-card']} ${styles.actionsCard}`}>
              <h4>Действия</h4>
              
              {canEdit ? (
                <Button
                  variant="primary"
                  fullWidth
                  icon={<Edit3 size={16} />}
                  onClick={() => navigate(`/test-cases/drafts/${draftId}/edit`)}
                >
                  Редактировать черновик
                </Button>
              ) : canGenerate ? (
                <Button
                  variant="primary"
                  fullWidth
                  icon={<Play size={16} />}
                  onClick={() => api.submitDraftForDetailing(draftId!, {})}
                >
                  Сгенерировать тест-кейсы
                </Button>
              ) : (
                <p className={styles.noActionsText}>
                  Ожидается проверка черновика
                </p>
              )}

              <Button
                variant="secondary"
                fullWidth
                icon={<ArrowRight size={16} />}
                onClick={() => navigate(`/test-cases/projects/${draft.projectId}`)}
              >
                Перейти к проекту
              </Button>
            </div>
          </div>
        </div>
      </div>
    </>
  );
};
