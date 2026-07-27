import React, { useEffect, useState } from 'react';
import { ArrowLeft, Pencil, Trash2 } from 'lucide-react';
import { useIssuesStore } from '../store/useIssuesStore';
import { useIssueParams } from '../hooks/useIssueParams';
import { StatusBadge } from '../components/StatusBadge';
import { CommentsList } from '../components/CommentsList';
import { IssueRelationsList } from '../components/IssueRelationsList';
import { IssueActivityLog } from '../components/IssueActivityLog';
import { IssueFormModal } from '../components/IssueFormModal';
import { getIssueById } from '../api/issuesApi';
import { formatDate, formatDateTime, formatRelativeTime } from '../utils/formatters';
import { useRouter } from '../../../hooks/useRouter';
import { confirmAction } from '@/components/confirmation/confirmAction';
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
};

const ISSUE_SEVERITY_LABELS: Record<IssueSeverity, string> = {
    [IssueSeverity.TRIVIAL]: 'Тривиальный',
    [IssueSeverity.MINOR]: 'Незначительный',
    [IssueSeverity.MAJOR]: 'Важный',
    [IssueSeverity.CRITICAL]: 'Критический',
    [IssueSeverity.BLOCKER]: 'Блокирующий',
};

export const IssueDetailPage: React.FC = () => {
    const { issueId } = useIssueParams();
    const { navigate, pathname } = useRouter();

    const currentIssue = useIssuesStore(state => state.currentIssue);
    const setCurrentIssue = useIssuesStore(state => state.setCurrentIssue);
    const deleteIssue = useIssuesStore(state => state.deleteIssue);
    const isEditMode = pathname.endsWith('/edit');
    const [isLoadingIssue, setIsLoadingIssue] = useState(Boolean(issueId));
    const [loadError, setLoadError] = useState<string | null>(null);

    useEffect(() => {
        if (!issueId) {
            setIsLoadingIssue(false);
            return;
        }

        let cancelled = false;
        setIsLoadingIssue(true);
        setLoadError(null);

        getIssueById(issueId)
            .then(issue => {
                if (!cancelled) {
                    setCurrentIssue(issue);
                }
            })
            .catch(error => {
                if (!cancelled) {
                    setCurrentIssue(null);
                    setLoadError(error instanceof Error ? error.message : 'Не удалось загрузить задачу');
                }
            })
            .finally(() => {
                if (!cancelled) {
                    setIsLoadingIssue(false);
                }
            });

        return () => {
            cancelled = true;
            setCurrentIssue(null);
        };
    }, [issueId, setCurrentIssue]);

    const handleBack = () => {
        if (currentIssue?.projectId) {
            navigate(`/issues/projects/${currentIssue.projectId}`);
            return;
        }
        navigate('/issues');
    };

    const handleDelete = async () => {
        if (!issueId) return;
        if (await confirmAction('Вы действительно хотите удалить эту задачу?')) {
            setCurrentIssue(null);
            await deleteIssue(issueId);
            navigate('/issues');
        }
    };

    const handleEdit = () => {
        if (issueId) {
            navigate(`/issues/${issueId}/edit`);
        }
    };

    const handleCloseEdit = () => {
        if (issueId) {
            navigate(`/issues/${issueId}`);
        }
    };

    if (isLoadingIssue) {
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
                {loadError && <p>{loadError}</p>}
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
                    <button
                        className={styles.actionButton}
                        onClick={handleEdit}
                    >
                        <Pencil size={16} />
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
                    <section className={styles.summaryPanel}>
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
                            <span className={styles.metaValue}>{ISSUE_SEVERITY_LABELS[currentIssue.severity as IssueSeverity] || currentIssue.severity || 'Не указана'}</span>
                        </div>
                        <div className={styles.metaItem}>
                            <span className={styles.metaLabel}>Исполнитель</span>
                            <span className={styles.metaValue}>{currentIssue.assigneeName || currentIssue.assignee?.displayName || 'Не назначен'}</span>
                        </div>
                        <div className={styles.metaItem}>
                            <span className={styles.metaLabel}>Создана</span>
                            <span className={styles.metaValue}>{formatDateTime(currentIssue.createdAt)}</span>
                        </div>
                        <div className={styles.metaItem}>
                            <span className={styles.metaLabel}>Обновлена</span>
                            <span className={styles.metaValue}>{formatRelativeTime(currentIssue.updatedAt || currentIssue.createdAt)}</span>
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
                                {currentIssue.estimatedHours != null ? `${currentIssue.estimatedHours} ч` : 'Нет'}
                            </span>
                        </div>
                    </section>

                    <section className={styles.commentsSection}>
                        <CommentsList issueId={currentIssue.id} />
                    </section>
                </div>

                <aside className={styles.sidebar}>
                    <IssueRelationsList issueId={currentIssue.id} />
                    <IssueActivityLog issueId={currentIssue.id} />
                </aside>
            </div>

            <IssueFormModal
                isOpen={isEditMode}
                onClose={handleCloseEdit}
                projectId={currentIssue.projectId}
                editIssueId={issueId}
            />
        </div>
    );
};
