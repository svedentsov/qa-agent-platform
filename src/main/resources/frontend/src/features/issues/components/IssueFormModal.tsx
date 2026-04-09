import React, { useState, useEffect } from 'react';
import { X } from 'lucide-react';
import { useIssuesStore } from '../store/useIssuesStore';
import { CreateIssueRequest, IssueType, IssuePriority, IssueSeverity, IssueStatus } from '../types';
import toast from 'react-hot-toast';
import styles from './IssueFormModal.module.css';

interface IssueFormModalProps {
    isOpen: boolean;
    onClose: () => void;
    projectId?: string | null;
    editIssueId?: string;
}

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

export const IssueFormModal: React.FC<IssueFormModalProps> = ({ isOpen, onClose, projectId, editIssueId }) => {
    const [formData, setFormData] = useState<Partial<CreateIssueRequest>>({
        type: IssueType.ISSUE,
        priority: IssuePriority.MEDIUM,
        severity: IssueSeverity.MINOR,
        status: IssueStatus.OPEN,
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
    }, [editIssueId, isOpen, fetchIssueById]);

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
            });
        }
    }, [isOpen]);

    const handleChange = (field: keyof CreateIssueRequest, value: unknown) => {
        setFormData(prev => ({ ...prev, [field]: value }));
    };

    const buildPayload = (): Partial<CreateIssueRequest> | null => {
        const effectiveProjectId = editIssueId ? formData.projectId : (projectId || formData.projectId);

        if (!editIssueId && (!effectiveProjectId || !UUID_RE.test(effectiveProjectId))) {
            toast.error('A valid project UUID is required');
            return null;
        }

        const estimatedHours = formData.estimatedHours == null || formData.estimatedHours === ''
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
            toast.error('Enter issue title');
            return;
        }

        setIsSubmitting(true);

        try {
            const payload = buildPayload();
            if (!payload) {
                return;
            }

            if (editIssueId) {
                await updateIssue(editIssueId, payload as any);
                toast.success('Issue updated');
            } else {
                await createIssue(payload as CreateIssueRequest);
                toast.success('Issue created');
            }
            onClose();
        } catch (err: any) {
            toast.error(err.message || 'Failed to save issue');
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
                        {editIssueId ? 'Edit issue' : 'New issue'}
                    </h2>
                    <button className={styles.closeButton} onClick={onClose}>
                        <X size={20} />
                    </button>
                </div>

                <form onSubmit={handleSubmit} className={styles.form}>
                    <div className={styles.fields}>
                        <div className={styles.field}>
                            <label className={styles.label}>Title *</label>
                            <input
                                type="text"
                                className={styles.input}
                                value={formData.title || ''}
                                onChange={e => handleChange('title', e.target.value)}
                                placeholder="Short issue summary"
                                autoFocus
                            />
                        </div>

                        {!editIssueId && (
                            <div className={styles.field}>
                                <label className={styles.label}>Project ID *</label>
                                <input
                                    type="text"
                                    className={styles.input}
                                    value={projectId || formData.projectId || ''}
                                    onChange={e => handleChange('projectId', e.target.value)}
                                    placeholder="UUID проекта"
                                    disabled={Boolean(projectId)}
                                />
                            </div>
                        )}

                        <div className={styles.field}>
                            <label className={styles.label}>Description</label>
                            <textarea
                                className={styles.textarea}
                                value={formData.description || ''}
                                onChange={e => handleChange('description', e.target.value)}
                                placeholder="Detailed issue description"
                                rows={5}
                            />
                        </div>

                        <div className={styles.fieldsGrid}>
                            <div className={styles.field}>
                                <label className={styles.label}>Type</label>
                                <select
                                    className={styles.select}
                                    value={formData.type}
                                    onChange={e => handleChange('type', e.target.value)}
                                >
                                    {Object.values(IssueType).map(type => (
                                        <option key={type} value={type}>{type}</option>
                                    ))}
                                </select>
                            </div>

                            <div className={styles.field}>
                                <label className={styles.label}>Priority</label>
                                <select
                                    className={styles.select}
                                    value={formData.priority}
                                    onChange={e => handleChange('priority', e.target.value)}
                                >
                                    {Object.values(IssuePriority).map(priority => (
                                        <option key={priority} value={priority}>{priority}</option>
                                    ))}
                                </select>
                            </div>

                            <div className={styles.field}>
                                <label className={styles.label}>Severity</label>
                                <select
                                    className={styles.select}
                                    value={formData.severity}
                                    onChange={e => handleChange('severity', e.target.value)}
                                >
                                    {Object.values(IssueSeverity).map(severity => (
                                        <option key={severity} value={severity}>{severity}</option>
                                    ))}
                                </select>
                            </div>

                            <div className={styles.field}>
                                <label className={styles.label}>Status</label>
                                <select
                                    className={styles.select}
                                    value={formData.status}
                                    onChange={e => handleChange('status', e.target.value)}
                                >
                                    {Object.values(IssueStatus).map(status => (
                                        <option key={status} value={status}>{status}</option>
                                    ))}
                                </select>
                            </div>
                        </div>

                        <div className={styles.fieldsGrid}>
                            <div className={styles.field}>
                                <label className={styles.label}>Due date</label>
                                <input
                                    type="date"
                                    className={styles.input}
                                    value={formData.dueDate || ''}
                                    onChange={e => handleChange('dueDate', e.target.value || undefined)}
                                />
                            </div>

                            <div className={styles.field}>
                                <label className={styles.label}>Estimate (hours)</label>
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
                            Cancel
                        </button>
                        <button
                            type="submit"
                            className={`${styles.button} ${styles.primary}`}
                            disabled={isSubmitting}
                        >
                            {isSubmitting ? 'Saving...' : (editIssueId ? 'Save' : 'Create')}
                        </button>
                    </div>
                </form>
            </div>
        </div>
    );
};
