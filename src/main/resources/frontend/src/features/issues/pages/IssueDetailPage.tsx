import React, { useEffect } from 'react';
import { ArrowLeft, Edit2, Trash2, MessageSquare, Link2, BarChart3 } from 'lucide-react';
import { useIssuesStore } from '../store/useIssuesStore';
import { useIssueParams } from '../hooks/useIssueParams';
import { StatusBadge } from '../components/StatusBadge';
import { CommentsList } from '../components/CommentsList';
import { IssueRelationsList } from '../components/IssueRelationsList';
import { IssueActivityLog } from '../components/IssueActivityLog';
import { formatDate, formatDateTime, formatRelativeTime } from '../utils/formatters';
import { useRouter } from '../../../hooks/useRouter';
import { IssueType, IssuePriority, IssueSeverity } from '../types';
import styles from './IssueDetailPage.module.css';

const ISSUE_TYPE_LABELS: Record<IssueType, string> = {
    [IssueType.BUG]: 'Ошибка',
    [IssueType.FEATURE]: 'Фича',
    [IssueType.ISSUE]: 'Задача',
    [IssueType.IMPROVEMENT]: 'Улучшение',
    [IssueType.EPIC]: 'Эпик',
    [IssueType.AGENT_ISSUE]: 'Задача агента',
    [IssueType.SUB_TASK]: 'Подзадача',
};

const ISSUE_PRIORITY_LABELS: Record<IssuePriority, string> = {
    [IssuePriority.LOW]: 'Низкий',
    [IssuePriority.MEDIUM]: 'Средний',
    [IssuePriority.HIGH]: 'Высокий',
    [IssuePriority.CRITICAL]: 'Критический',
    [IssuePriority.BLOCKER]: 'Блокер',
};

const ISSUE_SEVERITY_LABELS: Record<IssueSeverity, string> = {
    [IssueSeverity.TRIVIAL]: 'Тривиальный',
    [IssueSeverity.MINOR]: 'Незначительный',
    [IssueSeverity.MAJOR]: 'Важный',
    [IssueSeverity.CRITICAL]: 'Критический',
    [IssueSeverity.BLOCKER]: 'Блокирующий',
};

/**
 * Детальная страница задачи
 */
export const IssueDetailPage: React.FC = () => {
    const { issueId } = useIssueParams();
    const { navigate } = useRouter();

    const currentIssue = useIssuesStore(state => state.currentIssue);
    const loading = useIssuesStore(state => state.loading);
    const fetchIssueById = useIssuesStore(state => state.fetchIssueById);
    const setCurrentIssue = useIssuesStore(state => state.setCurrentIssue);
    const deleteIssue = useIssuesStore(state => state.deleteIssue);

    useEffect(() => {
        // Если есть issueId в URL, загружаем данные
        if (issueId) {
            fetchIssueById(issueId);
        }

        return () => {
            setCurrentIssue(null);
        };
    }, [issueId]);

    const handleBack = () => {
        navigate('/issues');
    };

    const handleEdit = () => {
        console.log('Edit issue', issueId);
    };

    const handleDelete = async () => {
        console.log('handleDelete called, issueId:', issueId);
        if (window.confirm('Вы действительно хотите удалить эту задачу?')) {
            console.log('User confirmed deletion');
            // Сначала очищаем текущую задачу чтобы предотвратить гонку состояний
            setCurrentIssue(null);
            await deleteIssue(issueId);
            console.log('deleteIssue called');
            // Дополнительно дожидаемся следующего тика перед навигацией
            setTimeout(() => {
                navigate('/issues');
                console.log('navigate called');
            }, 0);
        }
    };

    if (loading) {
        return (
            <div className={styles.loadingContainer}>
                <div className={styles.spinner} />
                <span>Загрузка задачи...</span>
            </div>
        );
    }

    if (!issueId) {
        return (
            <div className={styles.errorContainer}>
                <h3>Некорректный URL задачи</h3>
                <button onClick={handleBack}>Вернуться к списку</button>
            </div>
        );
    }

    if (!currentIssue) {
        return (
            <div className={styles.errorContainer}>
                <h3>Задача не найдена</h3>
                <button onClick={handleBack}>Вернуться к списку</button>
            </div>
        );
    }

    return (
        <div className={styles.container}>
            <div className={styles.header}>
                <button className={styles.backButton} onClick={handleBack}>
                    <ArrowLeft size={16} />
                    <span>К списку задач</span>
                </button>

                <div className={styles.actions}>
                    <button className={styles.actionButton} onClick={handleEdit}>
                        <Edit2 size={16} />
                        <span>Редактировать</span>
                    </button>
                    <button
                        className={`${styles.actionButton} ${styles.danger}`}
                        onClick={handleDelete}
                        data-testid="delete-button"
                    >
                        <Trash2 size={16} />
                        <span>Удалить</span>
                    </button>
                </div>
            </div>

            <div className={styles.content}>
                <div className={styles.mainInfo}>
                    <section>
                        <div className={styles.titleRow}>
                            <span className={styles.issueKey}>{currentIssue.key}</span>
                            <StatusBadge status={currentIssue.status} />
                        </div>
                         <h1 className={styles.title}>{currentIssue.title}</h1>
                        <p className={styles.description}>
                            {currentIssue.description || 'Описание отсутствует'}
                        </p>
                    </section>

                    <section className={styles.metaGrid}>
                         <div className={styles.metaItem}>
                             <span className={styles.metaLabel}>Тип</span>
                             <span className={styles.metaValue}>{ISSUE_TYPE_LABELS[currentIssue.type as IssueType] || currentIssue.type}</span>
                         </div>
                         <div className={styles.metaItem}>
                             <span className={styles.metaLabel}>Приоритет</span>
                             <span className={styles.metaValue}>{ISSUE_PRIORITY_LABELS[currentIssue.priority as IssuePriority] || currentIssue.priority}</span>
                         </div>
                         <div className={styles.metaItem}>
                             <span className={styles.metaLabel}>Серьезность</span>
                             <span className={styles.metaValue}>{ISSUE_SEVERITY_LABELS[currentIssue.severity as IssueSeverity] || currentIssue.severity}</span>
                         </div>
                        <div className={styles.metaItem}>
                            <span className={styles.metaLabel}>Создана</span>
                            <span className={styles.metaValue}>{formatDateTime(currentIssue.createdAt)}</span>
                        </div>
                        <div className={styles.metaItem}>
                            <span className={styles.metaLabel}>Обновлена</span>
                            <span className={styles.metaValue}>{formatRelativeTime(currentIssue.updatedAt)}</span>
                        </div>
                        <div className={styles.metaItem}>
                            <span className={styles.metaLabel}>Срок выполнения</span>
                            <span className={styles.metaValue}>
                                {currentIssue.dueDate ? formatDate(currentIssue.dueDate) : 'Не указан'}
                            </span>
                        </div>
                        <div className={styles.metaItem}>
                            <span className={styles.metaLabel}>Оценка</span>
                            <span className={styles.metaValue}>
                                {currentIssue.estimatedHours != null ? `${currentIssue.estimatedHours}ч` : 'Нет'}
                            </span>
                        </div>
                    </section>

                    <section className={styles.commentsSection}>
                        <CommentsList issueId={currentIssue.id} />
                    </section>
                </div>

                <aside className={styles.sidebar}>
                    <div className={styles.tabs}>
                        <div className={`${styles.tab} ${styles.active}`}>
                            <MessageSquare size={16} />
                            <span>Комментарии</span>
                        </div>
                        <div className={styles.tab}>
                            <Link2 size={16} />
                            <span>Связи</span>
                        </div>
                        <div className={styles.tab}>
                            <BarChart3 size={16} />
                            <span>История</span>
                        </div>
                    </div>

                    <IssueRelationsList issueId={currentIssue.id} />
                    <IssueActivityLog issueId={currentIssue.id} />
                </aside>
            </div>
        </div>
    );
};