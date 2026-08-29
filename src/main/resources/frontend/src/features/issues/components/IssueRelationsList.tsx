import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { AlertCircle, Link2, Plus, Trash2, X } from 'lucide-react';
import toast from 'react-hot-toast';
import { SearchInput } from '../../../components/SearchInput';
import { createIssueLink, deleteIssueLink, getIssueById, getIssueLinks, searchIssues } from '../api/issuesApi';
import { IssueLinkDto, IssueResponse } from '../types';
import { issueErrorMessage } from '../issueErrorMessage';
import styles from './IssueRelationsList.module.css';

interface IssueRelationsListProps {
    issueId: string;
}

const RELATION_LABELS: Record<string, string> = {
    RELATED: 'Связана с',
    RELATES_TO: 'Связана с',
    BLOCKS: 'Блокирует',
    BLOCKED_BY: 'Блокируется',
    DUPLICATE: 'Дубликат',
    DEPENDS_ON: 'Зависит от',
    PARENT: 'Родительская',
    CHILD: 'Дочерняя',
    CAUSES: 'Вызывает',
    CAUSED_BY: 'Вызвана'
};

const RELATION_OPTIONS = ['RELATED', 'BLOCKS', 'BLOCKED_BY', 'DUPLICATE', 'PARENT', 'CHILD'];

const getIssueLabel = (issue: IssueResponse): string => {
    return issue.title || issue.summary || issue.key;
};

export const IssueRelationsList: React.FC<IssueRelationsListProps> = ({ issueId }) => {
    const [relations, setRelations] = useState<IssueLinkDto[]>([]);
    const [issueDetails, setIssueDetails] = useState<Record<string, IssueResponse>>({});
    const [issueOptions, setIssueOptions] = useState<IssueResponse[]>([]);
    const [selectedIssue, setSelectedIssue] = useState<IssueResponse | null>(null);
    const [searchQuery, setSearchQuery] = useState('');
    const [isLoading, setIsLoading] = useState(false);
    const [isSearching, setIsSearching] = useState(false);
    const [isAdding, setIsAdding] = useState(false);
    const [relationType, setRelationType] = useState('RELATED');
    const [error, setError] = useState<string | null>(null);

    const loadRelations = useCallback(async () => {
        setIsLoading(true);
        setError(null);
        try {
            const data = await getIssueLinks(issueId);
            setRelations(data);
        } catch (err) {
            setRelations([]);
            setError(issueErrorMessage(err, 'Не удалось загрузить связи'));
        } finally {
            setIsLoading(false);
        }
    }, [issueId]);

    useEffect(() => {
        loadRelations();
    }, [loadRelations]);

    useEffect(() => {
        if (!isAdding) {
            return;
        }

        const query = searchQuery.trim();
        if (query.length < 2 || selectedIssue) {
            setIssueOptions([]);
            return;
        }

        const timer = window.setTimeout(async () => {
            setIsSearching(true);
            try {
                const result = await searchIssues({
                    searchText: query,
                    page: 0,
                    size: 8,
                    sort: 'updatedAt',
                    sortDir: 'DESC'
                });
                setIssueOptions(result.content.filter(issue => issue.id !== issueId));
            } catch {
                setIssueOptions([]);
            } finally {
                setIsSearching(false);
            }
        }, 250);

        return () => window.clearTimeout(timer);
    }, [isAdding, issueId, searchQuery, selectedIssue]);

    const normalizedRelations = useMemo(() => {
        return relations.map(relation => {
            const isOutbound = relation.sourceIssueId === issueId;
            return {
                ...relation,
                relatedIssueId: isOutbound ? relation.targetIssueId : relation.sourceIssueId,
                direction: isOutbound ? 'outbound' : 'inbound'
            };
        });
    }, [issueId, relations]);

    useEffect(() => {
        const missingIds = normalizedRelations
            .map(relation => relation.relatedIssueId)
            .filter(id => id && !issueDetails[id]);

        if (missingIds.length === 0) {
            return;
        }

        let isCancelled = false;
        Promise.all(
            Array.from(new Set(missingIds)).map(id => getIssueById(id).catch(() => null))
        ).then(issues => {
            if (isCancelled) {
                return;
            }

            const loaded = issues.filter((issue): issue is IssueResponse => Boolean(issue));
            if (loaded.length === 0) {
                return;
            }

            setIssueDetails(prev => {
                const next = { ...prev };
                loaded.forEach(issue => {
                    next[issue.id] = issue;
                });
                return next;
            });
        });

        return () => {
            isCancelled = true;
        };
    }, [issueDetails, normalizedRelations]);

    const resetAddForm = () => {
        setSearchQuery('');
        setSelectedIssue(null);
        setIssueOptions([]);
        setIsAdding(false);
    };

    const handleSelectIssue = (issue: IssueResponse) => {
        setSelectedIssue(issue);
        setSearchQuery(`${issue.key} ${getIssueLabel(issue)}`);
        setIssueOptions([]);
    };

    const handleSearchChange = (value: string) => {
        setSearchQuery(value);
        setSelectedIssue(null);
    };

    const handleAddRelation = async () => {
        if (!selectedIssue || selectedIssue.id === issueId) {
            toast.error('Выберите задачу из списка');
            return;
        }

        try {
            const relation = await createIssueLink(issueId, selectedIssue.id, relationType);
            setRelations(prev => [relation, ...prev]);
            setIssueDetails(prev => ({ ...prev, [selectedIssue.id]: selectedIssue }));
            resetAddForm();
            setError(null);
            toast.success('Связь добавлена');
        } catch (err) {
            toast.error(issueErrorMessage(err, 'Не удалось добавить связь'));
        }
    };

    const handleRemoveRelation = async (relationId: string) => {
        try {
            await deleteIssueLink(issueId, relationId);
            setRelations(prev => prev.filter(relation => relation.id !== relationId));
            toast.success('Связь удалена');
        } catch (err) {
            toast.error(issueErrorMessage(err, 'Не удалось удалить связь'));
        }
    };

    return (
        <div className={styles.container}>
            <div className={styles.header}>
                <div className={styles.title}>
                    <Link2 size={18} />
                    <span>Связи ({relations.length})</span>
                </div>
                <button
                    className={styles.addButton}
                    onClick={() => setIsAdding(!isAdding)}
                >
                    <Plus size={16} />
                    Добавить
                </button>
            </div>

            {isAdding && (
                <div className={styles.addForm}>
                    <select
                        className={styles.select}
                        value={relationType}
                        onChange={e => setRelationType(e.target.value)}
                    >
                        {RELATION_OPTIONS.map(type => (
                            <option key={type} value={type}>{RELATION_LABELS[type]}</option>
                        ))}
                    </select>
                    <div className={styles.searchField}>
                        <SearchInput
                            size="default"
                            value={searchQuery}
                            onChange={handleSearchChange}
                            placeholder="Найти задачу по названию или ключу"
                            aria-label="Поиск связанной задачи"
                            autoComplete="off"
                        />
                        {selectedIssue && (
                            <div className={styles.selectedIssue}>
                                <span className={styles.suggestionKey}>{selectedIssue.key}</span>
                                <span className={styles.suggestionTitle}>{getIssueLabel(selectedIssue)}</span>
                            </div>
                        )}
                        {!selectedIssue && (issueOptions.length > 0 || isSearching) && (
                            <div className={styles.suggestions}>
                                {isSearching ? (
                                    <div className={styles.suggestionMuted}>Поиск...</div>
                                ) : (
                                    issueOptions.map(issue => (
                                        <button
                                            key={issue.id}
                                            type="button"
                                            className={styles.suggestion}
                                            onClick={() => handleSelectIssue(issue)}
                                        >
                                            <span className={styles.suggestionKey}>{issue.key}</span>
                                            <span className={styles.suggestionTitle}>{getIssueLabel(issue)}</span>
                                        </button>
                                    ))
                                )}
                            </div>
                        )}
                    </div>
                    <button className={styles.saveButton} onClick={handleAddRelation} disabled={!selectedIssue}>
                        Добавить
                    </button>
                    <button className={styles.cancelButton} onClick={resetAddForm} aria-label="Отмена">
                        <X size={16} />
                    </button>
                </div>
            )}

            {error && (
                <div className={styles.errorState}>
                    <AlertCircle size={18} />
                    <span>{error}</span>
                </div>
            )}

            <div className={styles.list}>
                {isLoading ? (
                    <div className={styles.loading}>Загрузка связей...</div>
                ) : normalizedRelations.length === 0 && !error ? (
                    <div className={styles.emptyState}>
                        <Link2 size={32} />
                        <p>Связанных задач пока нет</p>
                    </div>
                ) : (
                    normalizedRelations.map(relation => {
                        const relatedIssue = issueDetails[relation.relatedIssueId];

                        return (
                            <div key={relation.id} className={styles.relationItem}>
                                <div className={styles.relationType}>
                                    {RELATION_LABELS[relation.linkType] || relation.linkType}
                                </div>
                                <div className={styles.linkedIssue}>
                                    <span className={styles.issueKey}>{relatedIssue?.key || relation.relatedIssueId}</span>
                                    {relatedIssue && (
                                        <span className={styles.issueTitle}>{getIssueLabel(relatedIssue)}</span>
                                    )}
                                    <span className={styles.direction}>{relation.direction === 'outbound' ? 'исходящая' : 'входящая'}</span>
                                </div>
                                <div className={styles.actions}>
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
