import React, { useEffect, useState } from 'react';
import {
  Save,
  Plus,
  Trash2,
  Play,
  GripVertical
} from 'lucide-react';
import { ChecklistDraft, DraftItem, ReviewDecision, ReviewDecisionType } from '../types';
import * as api from '../api/testCaseApi';
import { StatusBadge } from '../components/StatusBadge';
import { ReviewModal } from '../components/ReviewModal';
import { useRouter } from '../../../hooks/useRouter';
import { useDraftId } from '../hooks/useTestCaseParams';
import { formatDateTime } from '../utils/formatters';
import { useListReorder } from '../hooks';
import { Button, PageHeader, PageHeaderAction, LoadingState, ErrorState } from '../components/shared';
import sharedStyles from './styles/shared.module.css';
import styles from './DraftEditorPage.module.css';

export const DraftEditorPage: React.FC = () => {
  const draftId = useDraftId();
  const { navigate } = useRouter();

  const [draft, setDraft] = useState<ChecklistDraft | null>(null);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [showReviewModal, setShowReviewModal] = useState(false);
  const [reviewDecision, setReviewDecision] = useState<ReviewDecisionType>(ReviewDecision.APPROVED);
  const [reviewComments, setReviewComments] = useState('');
  const [error, setError] = useState<string | null>(null);

  // Use useListReorder hook for items management
  const {
    list: items,
    setList: setItems,
    moveItem,
    addItem,
    removeItem,
    updateItem,
    canMoveUp,
    canMoveDown,
    length: itemsCount
  } = useListReorder<DraftItem>([]);

  useEffect(() => {
    if (draftId) {
      loadDraft();
    }
  }, [draftId]);

  const loadDraft = async () => {
    if (!draftId) return;

    try {
      setLoading(true);
      setError(null);
      const data = await api.getDraft(draftId);
      setDraft(data);
      setItems(data.draftItems || []);
    } catch (err) {
      console.error('Не удалось загрузить черновик:', err);
      setError('Не удалось загрузить черновик');
    } finally {
      setLoading(false);
    }
  };

  const handleSave = async () => {
    if (!draftId) return;

    try {
      setSaving(true);
      setError(null);
      await api.updateDraft(draftId, {
        draftItems: items,
        reviewComments: undefined
      });
      alert('Черновик сохранен');
    } catch (err) {
      console.error('Не удалось сохранить черновик:', err);
      setError('Не удалось сохранить черновик');
    } finally {
      setSaving(false);
    }
  };

  const handleAddItem = () => {
    const newItem: DraftItem = {
      id: `item-${Date.now()}`,
      title: 'Новый пункт',
      description: '',
      priority: 'MEDIUM',
      tags: []
    };
    addItem(newItem);
  };

  const handleItemChange = (index: number, field: keyof DraftItem, value: string | string[]) => {
    updateItem(index, { ...items[index], [field]: value });
  };

  const handleReview = async () => {
    if (!draftId || !draft) return;

    try {
      setSaving(true);
      setError(null);

      await api.reviewDraft(draftId, {
        decision: reviewDecision,
        comments: reviewComments
      });

      if (reviewDecision === ReviewDecision.APPROVED) {
        await api.submitDraftForDetailing(draftId, { assignedTo: draft.reviewedBy });
        alert('Черновик одобрен и отправлен на генерацию тест-кейсов');
      } else {
        alert(reviewDecision === ReviewDecision.REJECTED ? 'Черновик отклонен' : 'Черновик отправлен на доработку');
      }

      setShowReviewModal(false);
      navigate(`/tms/projects/${draft.projectId}`);
    } catch (err) {
      console.error('Не удалось выполнить ревью черновика:', err);
      setError('Не удалось выполнить ревью');
    } finally {
      setSaving(false);
    }
  };

  const handleGenerateTestCases = async () => {
    if (!draftId || !draft) return;

    try {
      setSaving(true);
      setError(null);
      await api.generateTestCasesFromDraft(draftId, {});
      alert('Генерация тест-кейсов запущена');
      navigate(`/tms/projects/${draft.projectId}`);
    } catch (err) {
      console.error('Не удалось сгенерировать тест-кейсы:', err);
      setError('Не удалось запустить генерацию тест-кейсов');
    } finally {
      setSaving(false);
    }
  };

  if (loading) {
    return <LoadingState message="Загрузка черновика..." />;
  }

  if (error) {
    return <ErrorState message={error} onRetry={loadDraft} />;
  }

  if (!draft) {
    return <div className={sharedStyles.error}>Черновик не найден</div>;
  }

  const canEdit = draft.status === 'DRAFT' || draft.status === 'NEEDS_CHANGES';
  const canReview = draft.status === 'DRAFT' || draft.status === 'REVIEWING';
  const canGenerate = draft.status === 'APPROVED';

  const headerActions: PageHeaderAction[] = [];
  
  if (canEdit) {
    headerActions.push({
      label: saving ? 'Сохранение...' : 'Сохранить',
      icon: <Save size={16} />,
      onClick: handleSave,
      loading: saving
    });
  }
  
  if (canReview) {
    headerActions.push({
      label: 'Ревью',
      variant: 'primary',
      onClick: () => setShowReviewModal(true)
    });
  }
  
  if (canGenerate) {
    headerActions.push({
      label: 'Сгенерировать тест-кейсы',
      icon: <Play size={16} />,
      variant: 'success',
      onClick: handleGenerateTestCases,
      loading: saving
    });
  }

  return (
    <>
      <PageHeader
        title="Редактор черновика"
        onBack={() => window.history.back()}
        badges={<StatusBadge status={draft.status} />}
        actions={headerActions}
      />

      <div className={sharedStyles['page-container']}>
        <div className={styles['draft-info']}>
          <div className={sharedStyles['info-row']}>
            <span className={styles['info-label']}>ID:</span>
            <span className={styles['info-value']}>{draft.id.slice(0, 8)}</span>
          </div>
          <div className={sharedStyles['info-row']}>
            <span className={styles['info-label']}>Создан:</span>
            <span className={styles['info-value']}>{formatDateTime(draft.createdAt)}</span>
          </div>
          {draft.reviewedBy && (
            <div className={sharedStyles['info-row']}>
              <span className={styles['info-label']}>Проверено:</span>
              <span className={styles['info-value']}>{draft.reviewedBy}</span>
            </div>
          )}
          {draft.reviewComments && (
            <div className={sharedStyles['info-row']}>
              <span className={styles['info-label']}>Комментарии:</span>
              <span className={styles['info-value']}>{draft.reviewComments}</span>
            </div>
          )}
        </div>

        <div className={styles['items-section']}>
          <div className={styles['section-header']}>
            <h2>Пункты чек-листа ({itemsCount})</h2>
            {canEdit && (
              <Button size="small" icon={<Plus size={16} />} onClick={handleAddItem}>
                Добавить пункт
              </Button>
            )}
          </div>

          <div className={styles['items-list']}>
            {items.map((item, index) => (
              <div key={item.id} className={styles['item-card']}>
                <div className={styles['item-drag-handle']}>
                  <GripVertical size={16} />
                </div>

                <div className={styles['item-number']}>{index + 1}</div>

                <div className={styles['item-content']}>
                  <div className={styles['item-row']}>
                    <input
                      type="text"
                      className={styles['item-title-input']}
                      value={item.title}
                      onChange={(e) => handleItemChange(index, 'title', e.target.value)}
                      placeholder="Название проверки"
                      disabled={!canEdit}
                    />

                    <select
                      className={styles['item-priority-select']}
                      value={item.priority}
                      onChange={(e) => handleItemChange(index, 'priority', e.target.value)}
                      disabled={!canEdit}
                    >
                      <option value="HIGH">Высокий</option>
                      <option value="MEDIUM">Средний</option>
                      <option value="LOW">Низкий</option>
                    </select>
                  </div>

                  <textarea
                    className={styles['item-description-input']}
                    value={item.description}
                    onChange={(e) => handleItemChange(index, 'description', e.target.value)}
                    placeholder="Описание что проверяется..."
                    rows={2}
                    disabled={!canEdit}
                  />

                  <div className={styles['item-tags']}>
                    {item.tags?.map((tag, tagIndex) => (
                      <span key={tagIndex} className={sharedStyles.tag}>
                        {tag}
                      </span>
                    ))}
                    {canEdit && (
                      <input
                        type="text"
                        className={styles['tag-input']}
                        placeholder="+ тег"
                        onKeyDown={(e) => {
                          if (e.key === 'Enter') {
                            e.preventDefault();
                            const value = e.currentTarget.value.trim();
                            if (value) {
                              handleItemChange(index, 'tags', [...(item.tags || []), value]);
                              e.currentTarget.value = '';
                            }
                          }
                        }}
                      />
                    )}
                  </div>
                </div>

                {canEdit && (
                  <div className={styles['item-actions']}>
                    <Button
                      variant="ghost"
                      size="small"
                      onClick={() => moveItem(index, 'up')}
                      disabled={!canMoveUp(index)}
                      title="Переместить вверх"
                    >
                      ↑
                    </Button>
                    <Button
                      variant="ghost"
                      size="small"
                      onClick={() => moveItem(index, 'down')}
                      disabled={!canMoveDown(index)}
                      title="Переместить вниз"
                    >
                      ↓
                    </Button>
                    <Button
                      variant="danger"
                      size="small"
                      icon={<Trash2 size={14} />}
                      onClick={() => removeItem(index)}
                      title="Удалить"
                    />
                  </div>
                )}
              </div>
            ))}

            {itemsCount === 0 && (
              <div className={sharedStyles['empty-state']}>
                <p>Нет пунктов в чек-листе</p>
                {canEdit && (
                  <Button variant="primary" icon={<Plus size={16} />} onClick={handleAddItem}>
                    Добавить первый пункт
                  </Button>
                )}
              </div>
            )}
          </div>
        </div>

        <ReviewModal
          title="Ревью черновика"
          isOpen={showReviewModal}
          onClose={() => setShowReviewModal(false)}
          onSubmit={handleReview}
          decision={reviewDecision}
          onDecisionChange={setReviewDecision}
          comments={reviewComments}
          onCommentsChange={setReviewComments}
          isSubmitting={saving}
        />
      </div>
    </>
  );
};
