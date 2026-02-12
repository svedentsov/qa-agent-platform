import React, { useEffect, useState } from 'react';
import {
  ArrowLeft,
  Save,
  Plus,
  Trash2,
  Play,
  AlertTriangle,
  GripVertical
} from 'lucide-react';
import { ChecklistDraft, DraftItem, ReviewDecision, ReviewDecisionType } from '../types';
import * as api from '../api/testCaseApi';
import { StatusBadge } from '../components/StatusBadge';
import { ReviewModal } from '../components/ReviewModal';
import { useRouter } from '../../../hooks/useRouter';
import { useDraftId } from '../hooks/useTestCaseParams';
import sharedStyles from './styles/shared.module.css';
import styles from './DraftEditorPage.module.css';

export const DraftEditorPage: React.FC = () => {
  const draftId = useDraftId();
  const { navigate } = useRouter();

  const [draft, setDraft] = useState<ChecklistDraft | null>(null);
  const [items, setItems] = useState<DraftItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [showReviewModal, setShowReviewModal] = useState(false);
  const [reviewDecision, setReviewDecision] = useState<ReviewDecisionType>(ReviewDecision.APPROVED);
  const [reviewComments, setReviewComments] = useState('');
  const [error, setError] = useState<string | null>(null);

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
      console.error('Failed to load draft:', err);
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
      console.error('Failed to save draft:', err);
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
    setItems([...items, newItem]);
  };

  const handleRemoveItem = (index: number) => {
    setItems(items.filter((_, i) => i !== index));
  };

  const handleItemChange = (index: number, field: keyof DraftItem, value: string | string[]) => {
    const updatedItems = [...items];
    updatedItems[index] = { ...updatedItems[index], [field]: value };
    setItems(updatedItems);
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
      navigate(`/test-cases/projects/${draft.projectId}`);
    } catch (err) {
      console.error('Failed to review draft:', err);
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
      navigate(`/test-cases/projects/${draft.projectId}`);
    } catch (err) {
      console.error('Failed to generate test cases:', err);
      setError('Не удалось запустить генерацию тест-кейсов');
    } finally {
      setSaving(false);
    }
  };

  const handleMoveItem = (index: number, direction: 'up' | 'down') => {
    if (direction === 'up' && index === 0) return;
    if (direction === 'down' && index === items.length - 1) return;

    const newItems = [...items];
    const targetIndex = direction === 'up' ? index - 1 : index + 1;
    [newItems[index], newItems[targetIndex]] = [newItems[targetIndex], newItems[index]];
    setItems(newItems);
  };

  if (loading) {
    return <div className={sharedStyles.loading}>Загрузка черновика...</div>;
  }

  if (error) {
    return (
      <div className={sharedStyles['error-container']}>
        <AlertTriangle size={48} />
        <p>{error}</p>
        <button
          className={`${sharedStyles.btn} ${sharedStyles['btn-primary']}`}
          onClick={loadDraft}
        >
          Повторить
        </button>
      </div>
    );
  }

  if (!draft) {
    return <div className={sharedStyles.error}>Черновик не найден</div>;
  }

  const canEdit = draft.status === 'DRAFT' || draft.status === 'NEEDS_CHANGES';
  const canReview = draft.status === 'DRAFT' || draft.status === 'REVIEWING';
  const canGenerate = draft.status === 'APPROVED';

  return (
    <div className={sharedStyles['page-container']}>
      <div className={sharedStyles['page-header']}>
        <button
          className={sharedStyles['btn-icon']}
          onClick={() => navigate(-1)}
          aria-label="Назад"
        >
          <ArrowLeft size={20} />
        </button>
        <div className={sharedStyles['header-content']}>
          <h1>Редактор черновика</h1>
          <StatusBadge status={draft.status} />
        </div>
        <div className={sharedStyles['header-actions']}>
          {canEdit && (
            <button
              className={`${sharedStyles.btn} ${sharedStyles['btn-secondary']}`}
              onClick={handleSave}
              disabled={saving}
            >
              <Save size={16} />
              {saving ? 'Сохранение...' : 'Сохранить'}
            </button>
          )}
          {canReview && (
            <button
              className={`${sharedStyles.btn} ${sharedStyles['btn-primary']}`}
              onClick={() => setShowReviewModal(true)}
            >
              Ревью
            </button>
          )}
          {canGenerate && (
            <button
              className={`${sharedStyles.btn} ${sharedStyles['btn-success']}`}
              onClick={handleGenerateTestCases}
              disabled={saving}
            >
              <Play size={16} />
              Сгенерировать тест-кейсы
            </button>
          )}
        </div>
      </div>

      <div className={styles['draft-info']}>
        <div className={sharedStyles['info-row']}>
          <span className={styles['info-label']}>ID:</span>
          <span className={styles['info-value']}>{draft.id.slice(0, 8)}</span>
        </div>
        <div className={sharedStyles['info-row']}>
          <span className={styles['info-label']}>Создан:</span>
          <span className={styles['info-value']}>{new Date(draft.createdAt).toLocaleString('ru-RU')}</span>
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
          <h2>Пункты чек-листа ({items.length})</h2>
          {canEdit && (
            <button
              className={`${sharedStyles.btn} ${sharedStyles['btn-small']}`}
              onClick={handleAddItem}
            >
              <Plus size={16} />
              Добавить пункт
            </button>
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
                  <button
                    className={`${sharedStyles['btn-icon']} ${sharedStyles['btn-small']}`}
                    onClick={() => handleMoveItem(index, 'up')}
                    disabled={index === 0}
                    title="Переместить вверх"
                  >
                    ↑
                  </button>
                  <button
                    className={`${sharedStyles['btn-icon']} ${sharedStyles['btn-small']}`}
                    onClick={() => handleMoveItem(index, 'down')}
                    disabled={index === items.length - 1}
                    title="Переместить вниз"
                  >
                    ↓
                  </button>
                  <button
                    className={`${sharedStyles['btn-icon']} ${sharedStyles['btn-small']} ${sharedStyles['btn-danger']}`}
                    onClick={() => handleRemoveItem(index)}
                    title="Удалить"
                  >
                    <Trash2 size={14} />
                  </button>
                </div>
              )}
            </div>
          ))}

          {items.length === 0 && (
            <div className={sharedStyles['empty-state']}>
              <p>Нет пунктов в чек-листе</p>
              {canEdit && (
                <button
                  className={`${sharedStyles.btn} ${sharedStyles['btn-primary']}`}
                  onClick={handleAddItem}
                >
                  <Plus size={16} />
                  Добавить первый пункт
                </button>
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
  );
};
