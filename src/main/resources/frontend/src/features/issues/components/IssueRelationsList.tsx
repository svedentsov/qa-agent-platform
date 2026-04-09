import React, { useState, useEffect } from 'react';
import { Issue, IssueRelation, IssueRelationType } from '../types';
import { Link2, Plus, X, ExternalLink, Trash2 } from 'lucide-react';
import toast from 'react-hot-toast';
import styles from './IssueRelationsList.module.css';

interface IssueRelationsListProps {
    issueId: string;
}

/**
 * Список связей между задачами
 */
export const IssueRelationsList: React.FC<IssueRelationsListProps> = ({ issueId }) => {
    const [relations, setRelations] = useState<IssueRelation[]>([]);
    const [isLoading, setIsLoading] = useState(false);
    const [isAdding, setIsAdding] = useState(false);
    const [linkedIssueKey, setLinkedIssueKey] = useState('');
    const [relationType, setRelationType] = useState<IssueRelationType>(IssueRelationType.RELATES_TO);

    useEffect(() => {
        loadRelations();
    }, [issueId]);

    const loadRelations = async () => {
        setIsLoading(true);
        try {
            await new Promise(resolve => setTimeout(resolve, 400));
            setRelations([
                {
                    id: '1',
                    type: IssueRelationType.BLOCKS,
                    sourceIssue: { id: '1', key: 'ISS-123', summary: 'Исправить авторизацию пользователей', status: 'IN_PROGRESS' },
                    targetIssue: { id: issueId, key: '', summary: '', status: '' },
                    direction: 'inbound'
                },
                {
                    id: '2',
                    type: IssueRelationType.RELATES_TO,
                    sourceIssue: { id: issueId, key: '', summary: '', status: '' },
                    targetIssue: { id: '2', key: 'ISS-98', summary: 'Обновить документацию API', status: 'RESOLVED' },
                    direction: 'outbound'
                },
                {
                    id: '3',
                    type: IssueRelationType.DUPLICATE,
                    sourceIssue: { id: issueId, key: '', summary: '', status: '' },
                    targetIssue: { id: '3', key: 'ISS-145', summary: 'Ошибка при экспорте отчета', status: 'OPEN' },
                    direction: 'outbound'
                }
            ]);
        } catch (err) {
            toast.error('Ошибка при загрузке связей');
        } finally {
            setIsLoading(false);
        }
    };

    const handleAddRelation = async () => {
        if (!linkedIssueKey.trim()) return;

        try {
            await new Promise(resolve => setTimeout(resolve, 300));
            toast.success('Связь добавлена');
            setLinkedIssueKey('');
            setIsAdding(false);
            loadRelations();
        } catch (err) {
            toast.error('Ошибка при добавлении связи');
        }
    };

    const handleRemoveRelation = async (relationId: string) => {
        try {
            await new Promise(resolve => setTimeout(resolve, 300));
            setRelations(prev => prev.filter(r => r.id !== relationId));
            toast.success('Связь удалена');
        } catch (err) {
            toast.error('Ошибка при удалении связи');
        }
    };

    const getRelationLabel = (type: IssueRelationType, direction: 'inbound' | 'outbound'): string => {
        const labels: Record<IssueRelationType, { inbound: string; outbound: string }> = {
            [IssueRelationType.RELATES_TO]: { inbound: 'Связана с', outbound: 'Связана с' },
            [IssueRelationType.BLOCKS]: { inbound: 'Блокируется', outbound: 'Блокирует' },
            [IssueRelationType.BLOCKED_BY]: { inbound: 'Блокирует', outbound: 'Блокируется' },
            [IssueRelationType.DUPLICATE]: { inbound: 'Дублирует', outbound: 'Дубликат' },
            [IssueRelationType.DEPENDS_ON]: { inbound: 'Зависимость для', outbound: 'Зависит от' },
            [IssueRelationType.PARENT]: { inbound: 'Подзадача для', outbound: 'Родительская задача' }
        };
        return labels[type][direction];
    };

    return (
        <div className={styles.container}>
            <div className={styles.header}>
                <div className={styles.title}>
                    <Link2 size={18} />
                    <span>Связи с задачами ({relations.length})</span>
                </div>
                <button 
                    className={styles.addButton}
                    onClick={() => setIsAdding(!isAdding)}
                >
                    <Plus size={16} />
                    Добавить связь
                </button>
            </div>

            {isAdding && (
                <div className={styles.addForm}>
                    <select
                        className={styles.select}
                        value={relationType}
                        onChange={e => setRelationType(e.target.value as IssueRelationType)}
                    >
                        {Object.values(IssueRelationType).map(type => (
                            <option key={type} value={type}>{type}</option>
                        ))}
                    </select>
                    <input
                        type="text"
                        className={styles.input}
                        value={linkedIssueKey}
                        onChange={e => setLinkedIssueKey(e.target.value)}
                        placeholder="Введите номер задачи..."
                    />
                    <button className={styles.saveButton} onClick={handleAddRelation}>
                        Добавить
                    </button>
                    <button className={styles.cancelButton} onClick={() => setIsAdding(false)}>
                        <X size={16} />
                    </button>
                </div>
            )}

            <div className={styles.list}>
                {isLoading ? (
                    <div className={styles.loading}>Загрузка связей...</div>
                ) : relations.length === 0 ? (
                    <div className={styles.emptyState}>
                        <Link2 size={32} />
                        <p>Нет связанных задач</p>
                    </div>
                ) : (
                    relations.map(relation => {
                        const issue = relation.direction === 'outbound' ? relation.targetIssue : relation.sourceIssue;
                        return (
                            <div key={relation.id} className={styles.relationItem}>
                                <div className={styles.relationType}>
                                    {getRelationLabel(relation.type, relation.direction)}
                                </div>
                                <div className={styles.linkedIssue}>
                                    <span className={styles.issueKey}>{issue.key}</span>
                                    <span className={styles.issueSummary}>{issue.summary}</span>
                                    <span className={`${styles.status} status-${issue.status.toLowerCase()}`}>
                                        {issue.status}
                                    </span>
                                </div>
                                <div className={styles.actions}>
                                    <button className={styles.actionButton} title="Открыть">
                                        <ExternalLink size={14} />
                                    </button>
                                    <button 
                                        className={styles.actionButton} 
                                        title="Удалить связь"
                                        onClick={() => handleRemoveRelation(relation.id)}
                                    >
                                        <Trash2 size={14} />
                                    </button>
                                </div>
                            </div>
                        );
                    })
                )}
            </div>
        </div>
    );
};
