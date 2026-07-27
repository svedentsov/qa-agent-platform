import React, { useState, useEffect } from 'react';
import { X } from 'lucide-react';
import { useIssuesStore } from '../store/useIssuesStore';
import { CreateIssueRequest, IssueType, IssuePriority, IssueSeverity, IssueStatus, AssigneeType, UpdateIssueRequest } from '../types';
import { issueErrorMessage } from '../issueErrorMessage';
import toast from 'react-hot-toast';
import styles from './IssueFormModal.module.css';

interface IssueFormModalProps {
    isOpen: boolean;
    onClose: () => void;
    projectId?: string | null;
    editIssueId?: string;
}

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

const isCreateIssueRequest = (payload: UpdateIssueRequest): payload is CreateIssueRequest => {
    return Boolean(payload.projectId && payload.title);
};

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
    [IssuePriority.CRITICAL]: 'Критический',
    [IssuePriority.HIGH]: 'Высокий',
    [IssuePriority.MEDIUM]: 'Средний',
    [IssuePriority.LOW]: 'Низкий',
};

const ISSUE_SEVERITY_LABELS: Record<IssueSeverity, string> = {
    [IssueSeverity.BLOCKER]: 'Блокирующий',
    [IssueSeverity.CRITICAL]: 'Критический',
    [IssueSeverity.MAJOR]: 'Важный',
    [IssueSeverity.MINOR]: 'Незначительный',
    [IssueSeverity.TRIVIAL]: 'Тривиальный',
};

const ISSUE_STATUS_LABELS: Record<IssueStatus, string> = {
    [IssueStatus.OPEN]: 'Открыт',
    [IssueStatus.IN_PROGRESS]: 'В работе',
    [IssueStatus.IN_REVIEW]: 'На проверке',
    [IssueStatus.RESOLVED]: 'Решен',
    [IssueStatus.CLOSED]: 'Закрыт',
    [IssueStatus.REJECTED]: 'Отклонен',
    [IssueStatus.BLOCKED]: 'Заблокирован',
};

export const IssueFormModal: React.FC<IssueFormModalProps> = ({ isOpen, onClose, projectId, editIssueId }) => {
    const [formData, setFormData] = useState<Partial<CreateIssueRequest>>({
        type: IssueType.ISSUE,
        priority: IssuePriority.MEDIUM,
        severity: IssueSeverity.MINOR,
        status: IssueStatus.OPEN,
        assigneeType: AssigneeType.UNASSIGNED,
    });

    const [isSubmitting, setIsSubmitting] = useState(false);

    const currentIssue = useIssuesStore(state => state.currentIssue);
    const createIssue = useIssuesStore(state => state.createIssue);
    const updateIssue = useIssuesStore(state => state.updateIssue);
    const fetchIssueById = useIssuesStore(state => state.fetchIssueById);

    useEffect(() => {
        if (editIssueId && isOpen) {
            fetchIssueById(editIssueId);
        }
    }, [editIssueId, isOpen]);

    useEffect(() => {
        if (editIssueId && currentIssue?.id === editIssueId) {
            setFormData({
                projectId: currentIssue.projectId,
                title: currentIssue.title,
                description: currentIssue.description,
                type: currentIssue.type,
                priority: currentIssue.priority,
                severity: currentIssue.severity,
                status: currentIssue.status,
                assigneeId: currentIssue.assigneeId || undefined,
                dueDate: currentIssue.dueDate ? currentIssue.dueDate.slice(0, 10) : undefined,
                estimatedHours: currentIssue.estimatedHours ?? undefined,
            });
        }
    }, [editIssueId, currentIssue]);

    useEffect(() => {
        if (!isOpen) {
            setFormData({
                type: IssueType.ISSUE,
                priority: IssuePriority.MEDIUM,
                severity: IssueSeverity.MINOR,
                status: IssueStatus.OPEN,
                assigneeType: AssigneeType.UNASSIGNED,
            });
        }
    }, [isOpen]);

    const handleChange = (field: keyof CreateIssueRequest, value: unknown) => {
        setFormData(prev => ({ ...prev, [field]: value }));
    };

    const buildPayload = (): UpdateIssueRequest | null => {
        const effectiveProjectId = editIssueId ? formData.projectId : (projectId || formData.projectId);

        if (!editIssueId && (!effectiveProjectId || !UUID_RE.test(effectiveProjectId))) {
            toast.error('Требуется валидный UUID проекта');
            return null;
        }

        const estimatedHours = formData.estimatedHours == null
            ? undefined
            : Math.round(Number(formData.estimatedHours));

        return {
            ...(effectiveProjectId ? { projectId: effectiveProjectId } : {}),
            title: formData.title?.trim(),
            description: formData.description?.trim() || undefined,
            type: formData.type,
            priority: formData.priority,
            severity: formData.severity,
            status: formData.status,
            assigneeId: formData.assigneeId || undefined,
            dueDate: formData.dueDate ? `${formData.dueDate}T00:00:00Z` : undefined,
            estimatedHours: Number.isFinite(estimatedHours) ? estimatedHours : undefined
        };
    };

    const handleSubmit = async (e: React.FormEvent) => {
        e.preventDefault();

        if (!formData.title?.trim()) {
            toast.error('Введите название задачи');
            return;
        }

        setIsSubmitting(true);

        try {
            const payload = buildPayload();
            if (!payload) {
                return;
            }

            if (editIssueId) {
                await updateIssue(editIssueId, payload);
                toast.success('Задача обновлена');
            } else {
                if (!isCreateIssueRequest(payload)) {
                    toast.error('Требуется валидный проект и название задачи');
                    return;
                }
                await createIssue(payload);
                toast.success('Задача создана');
            }
            onClose();
        } catch (err) {
            toast.error(issueErrorMessage(err, 'Ошибка при сохранении задачи'));
        } finally {
            setIsSubmitting(false);
        }
    };

    if (!isOpen) return null;

    return (
        <div className={styles.overlay} onClick={onClose}>
            <div className={styles.modal} onClick={e => e.stopPropagation()}>
                <div className={styles.header}>
                    <h2 className={styles.title}>
                        {editIssueId ? 'Редактирование задачи' : 'Новая задача'}
                    </h2>
                    <button className={styles.closeButton} onClick={onClose}>
                        <X size={20} />
                    </button>
                </div>

                <form onSubmit={handleSubmit} className={styles.form}>
                    <div className={styles.fields}>
                        <div className={styles.field}>
                            <label className={styles.label}>Название *</label>
                            <input
                                type="text"
                                className={styles.input}
                                value={formData.title || ''}
                                onChange={e => handleChange('title', e.target.value)}
                                placeholder="Краткое описание задачи"
                                autoFocus
                            />
                        </div>

                        {!editIssueId && projectId == null && (
                            <div className={styles.field}>
                                <label className={styles.label}>ID проекта *</label>
                                <input
                                    type="text"
                                    className={styles.input}
                                    value={formData.projectId || ''}
                                    onChange={e => handleChange('projectId', e.target.value)}
                                    placeholder="UUID проекта"
                                />
                            </div>
                        )}

                        <div className={styles.field}>
                            <label className={styles.label}>Описание</label>
                            <textarea
                                className={styles.textarea}
                                value={formData.description || ''}
                                onChange={e => handleChange('description', e.target.value)}
                                placeholder="Подробное описание задачи"
                                rows={5}
                            />
                        </div>

                        <div className={styles.fieldsGrid}>
                            <div className={styles.field}>
                                <label className={styles.label}>Тип</label>
                                <select
                                    className={styles.select}
                                    value={formData.type}
                                    onChange={e => handleChange('type', e.target.value)}
                                >
                                    {Object.values(IssueType).map(type => (
                                        <option key={type} value={type}>{ISSUE_TYPE_LABELS[type]}</option>
                                    ))}
                                </select>
                            </div>

                            <div className={styles.field}>
                                <label className={styles.label}>Приоритет</label>
                                <select
                                    className={styles.select}
                                    value={formData.priority}
                                    onChange={e => handleChange('priority', e.target.value)}
                                >
                                    {Object.values(IssuePriority).map(priority => (
                                        <option key={priority} value={priority}>{ISSUE_PRIORITY_LABELS[priority]}</option>
                                    ))}
                                </select>
                            </div>

                            <div className={styles.field}>
                                <label className={styles.label}>Серьезность</label>
                                <select
                                    className={styles.select}
                                    value={formData.severity}
                                    onChange={e => handleChange('severity', e.target.value)}
                                >
                                    {Object.values(IssueSeverity).map(severity => (
                                        <option key={severity} value={severity}>{ISSUE_SEVERITY_LABELS[severity]}</option>
                                    ))}
                                </select>
                            </div>

                            <div className={styles.field}>
                                <label className={styles.label}>Статус</label>
                                <select
                                    className={styles.select}
                                    value={formData.status}
                                    onChange={e => handleChange('status', e.target.value)}
                                >
                                    {Object.values(IssueStatus).map(status => (
                                        <option key={status} value={status}>{ISSUE_STATUS_LABELS[status]}</option>
                                    ))}
                                </select>
                            </div>
                        </div>

                        <div className={styles.fieldsGrid}>
                            <div className={styles.field}>
                                <label className={styles.label}>Срок выполнения</label>
                                <input
                                    type="date"
                                    aria-label="Срок выполнения"
                                    className={styles.input}
                                    value={formData.dueDate || ''}
                                    onInput={e => handleChange('dueDate', e.currentTarget.value || undefined)}
                                    onChange={e => handleChange('dueDate', e.target.value || undefined)}
                                />
                            </div>

                            <div className={styles.field}>
                                <label className={styles.label}>Оценка (часы)</label>
                                <input
                                    type="number"
                                    className={styles.input}
                                    value={formData.estimatedHours ?? ''}
                                    onChange={e => handleChange('estimatedHours', e.target.value === '' ? undefined : Number(e.target.value))}
                                    min={0}
                                    step={1}
                                />
                            </div>
                        </div>
                    </div>

                    <div className={styles.actions}>
                        <button
                            type="button"
                            className={`${styles.button} ${styles.secondary}`}
                            onClick={onClose}
                            disabled={isSubmitting}
                        >
                            Отмена
                        </button>
                        <button
                            type="submit"
                            className={`${styles.button} ${styles.primary}`}
                            disabled={isSubmitting}
                        >
                            {isSubmitting ? 'Сохранение...' : (editIssueId ? 'Сохранить' : 'Создать')}
                        </button>
                    </div>
                </form>
            </div>
        </div>
    );
};
