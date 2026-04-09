import React from 'react';
import { IssueStatus, IssuePriority, IssueType, IssueSeverity, IssueSearchFilters } from '../types';
import { Filter, X } from 'lucide-react';
import styles from './IssueFilterPanel.module.css';

interface IssueFilterPanelProps {
    filters: Partial<IssueSearchFilters>;
    onFiltersChange: (filters: Partial<IssueSearchFilters>) => void;
    onClear: () => void;
}

/**
 * Панель расширенной фильтрации задач
 */
export const IssueFilterPanel: React.FC<IssueFilterPanelProps> = ({
    filters,
    onFiltersChange,
    onClear
}) => {
    const handleChange = (field: keyof IssueSearchFilters, value: any) => {
        onFiltersChange({
            ...filters,
            [field]: value
        });
    };

    const hasActiveFilters = filters.status || filters.priority || filters.type || filters.severity || filters.assigneeId;

    return (
        <div className={styles.container}>
            <div className={styles.header}>
                <div className={styles.title}>
                    <Filter size={16} />
                    <span>Фильтры</span>
                    {hasActiveFilters && (
                        <button className={styles.clearButton} onClick={onClear}>
                            <X size={14} />
                            <span>Сбросить все</span>
                        </button>
                    )}
                </div>
            </div>

            <div className={styles.filtersGrid}>
                {/* Статус */}
                <div className={styles.filterGroup}>
                    <label className={styles.label}>Статус</label>
                    <select
                        className={styles.select}
                        value={filters.status || ''}
                        onChange={e => handleChange('status', e.target.value || undefined)}
                    >
                        <option value="">Все статусы</option>
                        {Object.values(IssueStatus).map(status => (
                            <option key={status} value={status}>{status}</option>
                        ))}
                    </select>
                </div>

                {/* Приоритет */}
                <div className={styles.filterGroup}>
                    <label className={styles.label}>Приоритет</label>
                    <select
                        className={styles.select}
                        value={filters.priority || ''}
                        onChange={e => handleChange('priority', e.target.value || undefined)}
                    >
                        <option value="">Все приоритеты</option>
                        {Object.values(IssuePriority).map(priority => (
                            <option key={priority} value={priority}>{priority}</option>
                        ))}
                    </select>
                </div>

                {/* Тип */}
                <div className={styles.filterGroup}>
                    <label className={styles.label}>Тип</label>
                    <select
                        className={styles.select}
                        value={filters.type || ''}
                        onChange={e => handleChange('type', e.target.value || undefined)}
                    >
                        <option value="">Все типы</option>
                        {Object.values(IssueType).map(type => (
                            <option key={type} value={type}>{type}</option>
                        ))}
                    </select>
                </div>

                {/* Серьезность */}
                <div className={styles.filterGroup}>
                    <label className={styles.label}>Серьезность</label>
                    <select
                        className={styles.select}
                        value={filters.severity || ''}
                        onChange={e => handleChange('severity', e.target.value || undefined)}
                    >
                        <option value="">Все уровни</option>
                        {Object.values(IssueSeverity).map(severity => (
                            <option key={severity} value={severity}>{severity}</option>
                        ))}
                    </select>
                </div>

                {/* Исполнитель */}
                <div className={styles.filterGroup}>
                    <label className={styles.label}>Исполнитель</label>
                    <select
                        className={styles.select}
                        value={filters.assigneeId || ''}
                        onChange={e => handleChange('assigneeId', e.target.value || undefined)}
                    >
                        <option value="">Все исполнители</option>
                        <option value="unassigned">Не назначено</option>
                        {/* TODO: Загружать реальный список пользователей */}
                    </select>
                </div>

                {/* Сортировка */}
                <div className={styles.filterGroup}>
                    <label className={styles.label}>Сортировка</label>
                    <select
                        className={styles.select}
                        value={filters.sortBy || 'updatedAt'}
                        onChange={e => handleChange('sortBy', e.target.value)}
                    >
                        <option value="updatedAt">Дата обновления</option>
                        <option value="createdAt">Дата создания</option>
                        <option value="priority">Приоритет</option>
                        <option value="dueDate">Срок выполнения</option>
                    </select>
                </div>
            </div>
        </div>
    );
};
