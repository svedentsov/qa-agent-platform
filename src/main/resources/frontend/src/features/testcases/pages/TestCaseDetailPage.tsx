import React, { useEffect, useState } from 'react';
import {
  ArrowLeft,
  Edit3,
  Trash2,
  CheckCircle,
  Clock,
  User,
  Tag,
  PlayCircle,
  AlertTriangle
} from 'lucide-react';
import { TestCase, ReviewDecision, ReviewDecisionType } from '../types';
import * as api from '../api/testCaseApi';
import { StatusBadge } from '../components/StatusBadge';
import { ReviewModal } from '../components/ReviewModal';
import { useRouter } from '../../../hooks/useRouter';
import { useTestCaseId } from '../hooks/useTestCaseParams';
import sharedStyles from './styles/shared.module.css';
import styles from './TestCaseDetailPage.module.css';

export const TestCaseDetailPage: React.FC = () => {
  const testCaseId = useTestCaseId();
  const { navigate } = useRouter();

  const [testCase, setTestCase] = useState<TestCase | null>(null);
  const [loading, setLoading] = useState(true);
  const [showReviewModal, setShowReviewModal] = useState(false);
  const [reviewDecision, setReviewDecision] = useState<ReviewDecisionType>(ReviewDecision.APPROVED);
  const [reviewComments, setReviewComments] = useState('');

  useEffect(() => {
    if (testCaseId) {
      loadTestCase();
    }
  }, [testCaseId]);

  const loadTestCase = async () => {
    if (!testCaseId) return;

    try {
      setLoading(true);
      const data = await api.getTestCase(testCaseId);
      setTestCase(data);
    } catch (error) {
      console.error('Failed to load test case:', error);
    } finally {
      setLoading(false);
    }
  };

  const handleDelete = async () => {
    if (!testCaseId || !confirm('Вы уверены, что хотите удалить этот тест-кейс?')) return;

    try {
      await api.deleteTestCase(testCaseId);
      if (testCase) {
        navigate(`/test-cases/projects/${testCase.projectId}`);
      }
    } catch (error) {
      console.error('Failed to delete:', error);
    }
  };

  const handleReview = async () => {
    if (!testCaseId) return;

    try {
      await api.reviewTestCase(testCaseId, {
        decision: reviewDecision,
        comments: reviewComments
      });
      setShowReviewModal(false);
      loadTestCase();
    } catch (error) {
      console.error('Failed to review:', error);
    }
  };

  const formatDate = (dateString?: string): string => {
    if (!dateString) return '-';
    return new Date(dateString).toLocaleString('ru-RU');
  };

  if (loading) {
    return <div className={sharedStyles.loading}>Загрузка тест-кейса...</div>;
  }

  if (!testCase) {
    return <div className={sharedStyles.error}>Тест-кейс не найден</div>;
  }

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
          <h1>{testCase.title}</h1>
          <div className={sharedStyles['header-badges']}>
            <StatusBadge status={testCase.status} />
            <StatusBadge status={testCase.type} type="type" />
            <StatusBadge status={testCase.priority} type="priority" />
          </div>
        </div>
        <div className={sharedStyles['header-actions']}>
          <button
            className={`${sharedStyles.btn} ${sharedStyles['btn-secondary']}`}
            onClick={() => navigate(`/test-cases/${testCaseId}/edit`)}
          >
            <Edit3 size={16} />
            Редактировать
          </button>
          {testCase.status === 'PENDING_APPROVAL' && (
            <button
              className={`${sharedStyles.btn} ${sharedStyles['btn-primary']}`}
              onClick={() => setShowReviewModal(true)}
            >
              <CheckCircle size={16} />
              Ревью
            </button>
          )}
          <button
            className={`${sharedStyles.btn} ${sharedStyles['btn-danger']}`}
            onClick={handleDelete}
          >
            <Trash2 size={16} />
            Удалить
          </button>
        </div>
      </div>

      {testCase.description && (
        <div className={sharedStyles['content-section']}>
          <h3>Описание</h3>
          <p>{testCase.description}</p>
        </div>
      )}

      <div className={styles['testcase-grid']}>
        <div className={styles['main-content']}>
          {testCase.preconditions && (
            <section className={sharedStyles['content-section']}>
              <h3><AlertTriangle size={18} /> Предусловия</h3>
              <div className={styles.preconditions}>
                {testCase.preconditions.split('\n').map((line, idx) => (
                  <p key={idx}>{line}</p>
                ))}
              </div>
            </section>
          )}

          <section className={sharedStyles['content-section']}>
            <h3><PlayCircle size={18} /> Шаги выполнения</h3>
            <ol className={styles['steps-list']}>
              {testCase.steps.map((step, index) => (
                <li key={index} className={styles['step-item']}>
                  <span className={styles['step-number']}>{index + 1}</span>
                  <span className={styles['step-text']}>{step}</span>
                </li>
              ))}
            </ol>
          </section>

          <section className={sharedStyles['content-section']}>
            <h3><CheckCircle size={18} /> Ожидаемый результат</h3>
            <div className={styles['expected-result']}>
              {testCase.expectedResult}
            </div>
          </section>

          {testCase.testData && Object.keys(testCase.testData).length > 0 && (
            <section className={sharedStyles['content-section']}>
              <h3>Тестовые данные</h3>
              <div className={styles['test-data']}>
                {Object.entries(testCase.testData).map(([key, value]) => (
                  <div key={key} className={styles['data-row']}>
                    <span className={styles['data-key']}>{key}:</span>
                    <span className={styles['data-value']}>{String(value)}</span>
                  </div>
                ))}
              </div>
            </section>
          )}
        </div>

        <div className={styles.sidebar}>
          <div className={sharedStyles['info-card']}>
            <h4>Информация</h4>

            <div className={sharedStyles['info-row']}>
              <Clock size={16} />
              <div>
                <label>Создан</label>
                <span>{formatDate(testCase.createdAt)}</span>
              </div>
            </div>

            <div className={sharedStyles['info-row']}>
              <User size={16} />
              <div>
                <label>Автор</label>
                <span>{testCase.createdBy}</span>
              </div>
            </div>

            {testCase.approvedBy && (
              <div className={sharedStyles['info-row']}>
                <CheckCircle size={16} />
                <div>
                  <label>Одобрил</label>
                  <span>{testCase.approvedBy}</span>
                  <small>{formatDate(testCase.approvedAt)}</small>
                </div>
              </div>
            )}

            {testCase.automated && (
              <div className={`${sharedStyles['info-row']} ${styles.automated}`}>
                <span>🤖 Автоматизирован</span>
              </div>
            )}
          </div>

          {testCase.tags && testCase.tags.length > 0 && (
            <div className={sharedStyles['info-card']}>
              <h4><Tag size={16} /> Теги</h4>
              <div className={sharedStyles['tags-list']}>
                {testCase.tags.map(tag => (
                  <span key={tag} className={sharedStyles.tag}>{tag}</span>
                ))}
              </div>
            </div>
          )}
        </div>
      </div>

      <ReviewModal
        title="Ревью тест-кейса"
        isOpen={showReviewModal}
        onClose={() => setShowReviewModal(false)}
        onSubmit={handleReview}
        decision={reviewDecision}
        onDecisionChange={setReviewDecision}
        comments={reviewComments}
        onCommentsChange={setReviewComments}
      />
    </div>
  );
};
