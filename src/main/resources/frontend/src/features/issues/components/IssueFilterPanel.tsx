import React from 'react';
import { FilterControlsPanel, FilterField, FilterSelect } from '../../../components/table-toolbar';
import { AssigneeType, IssueStatus, IssuePriority, IssueType, IssueSeverity, IssueSearchRequest } from '../types';

interface IssueFilterPanelProps {
    filters: Partial<IssueSearchRequest>;
    onFiltersChange: (filters: Partial<IssueSearchRequest>) => void;
}

const ISSUE_STATUS_LABELS: Record<IssueStatus, string> = {
    [IssueStatus.OPEN]: 'Открыто',
    [IssueStatus.IN_PROGRESS]: 'В работе',
    [IssueStatus.IN_REVIEW]: 'На проверке',
    [IssueStatus.RESOLVED]: 'Решено',
    [IssueStatus.CLOSED]: 'Закрыто',
    [IssueStatus.REJECTED]: 'Отклонено',
    [IssueStatus.BLOCKED]: 'Заблокировано',
};

const ISSUE_PRIORITY_LABELS: Record<IssuePriority, string> = {
    [IssuePriority.CRITICAL]: 'Критический',
    [IssuePriority.HIGH]: 'Высокий',
    [IssuePriority.MEDIUM]: 'Средний',
    [IssuePriority.LOW]: 'Низкий',
};

const ISSUE_TYPE_LABELS: Record<IssueType, string> = {
    [IssueType.ISSUE]: 'Задача',
    [IssueType.FEATURE]: 'Фича',
    [IssueType.IMPROVEMENT]: 'Улучшение',
    [IssueType.AGENT_ISSUE]: 'Задача агента',
    [IssueType.EPIC]: 'Эпик',
    [IssueType.SUB_TASK]: 'Подзадача',
    [IssueType.BUG]: 'Ошибка',
};

const ISSUE_SEVERITY_LABELS: Record<IssueSeverity, string> = {
    [IssueSeverity.BLOCKER]: 'Блокирующий',
    [IssueSeverity.CRITICAL]: 'Критический',
    [IssueSeverity.MAJOR]: 'Важный',
    [IssueSeverity.MINOR]: 'Незначительный',
    [IssueSeverity.TRIVIAL]: 'Тривиальный',
};

/**
 * Панель расширенной фильтрации задач
 */
export const IssueFilterPanel: React.FC<IssueFilterPanelProps> = ({
    filters,
    onFiltersChange
}) => {
    const handleChange = (patch: Partial<IssueSearchRequest>) => {
        onFiltersChange(patch);
    };

    return (
        <FilterControlsPanel>
            {/* Статус */}
            <FilterField label="Статус">
                <FilterSelect
                    value={filters.status?.[0] || ''}
                    onChange={e => handleChange({ status: e.target.value ? [e.target.value as IssueStatus] : undefined })}
                >
                    <option value="">Все статусы</option>
                    {Object.values(IssueStatus).map(status => (
                        <option key={status} value={status}>{ISSUE_STATUS_LABELS[status]}</option>
                    ))}
                </FilterSelect>
            </FilterField>

            {/* Приоритет */}
            <FilterField label="Приоритет">
                <FilterSelect
                    value={filters.priority?.[0] || ''}
                    onChange={e => handleChange({ priority: e.target.value ? [e.target.value as IssuePriority] : undefined })}
                >
                    <option value="">Все приоритеты</option>
                    {Object.values(IssuePriority).map(priority => (
                        <option key={priority} value={priority}>{ISSUE_PRIORITY_LABELS[priority]}</option>
                    ))}
                </FilterSelect>
            </FilterField>

            {/* Тип */}
            <FilterField label="Тип">
                <FilterSelect
                    value={filters.type?.[0] || ''}
                    onChange={e => handleChange({ type: e.target.value ? [e.target.value as IssueType] : undefined })}
                >
                    <option value="">Все типы</option>
                    {Object.values(IssueType).map(type => (
                        <option key={type} value={type}>{ISSUE_TYPE_LABELS[type]}</option>
                    ))}
                </FilterSelect>
            </FilterField>

            {/* Серьезность */}
            <FilterField label="Серьезность">
                <FilterSelect
                    value={filters.severity?.[0] || ''}
                    onChange={e => handleChange({ severity: e.target.value ? [e.target.value as IssueSeverity] : undefined })}
                >
                    <option value="">Все уровни</option>
                    {Object.values(IssueSeverity).map(severity => (
                        <option key={severity} value={severity}>{ISSUE_SEVERITY_LABELS[severity]}</option>
                    ))}
                </FilterSelect>
            </FilterField>

            {/* Исполнитель */}
            <FilterField label="Исполнитель">
                <FilterSelect
                    value={filters.assigneeType === AssigneeType.UNASSIGNED ? AssigneeType.UNASSIGNED : filters.assigneeId || ''}
                    onChange={e => {
                        const value = e.target.value;
                        if (value === AssigneeType.UNASSIGNED) {
                            handleChange({ assigneeId: undefined, assigneeType: AssigneeType.UNASSIGNED });
                            return;
                        }
                        handleChange({ assigneeId: value || undefined, assigneeType: undefined });
                    }}
                >
                    <option value="">Все исполнители</option>
                    <option value={AssigneeType.UNASSIGNED}>Не назначено</option>
                </FilterSelect>
            </FilterField>

            {/* Сортировка */}
            <FilterField label="Сортировка" wide>
                <FilterSelect
                    value={filters.sort || 'updatedAt'}
                    onChange={e => handleChange({ sort: e.target.value })}
                >
                    <option value="updatedAt">Дата обновления</option>
                    <option value="createdAt">Дата создания</option>
                    <option value="priority">Приоритет</option>
                    <option value="dueDate">Срок выполнения</option>
                </FilterSelect>
            </FilterField>
        </FilterControlsPanel>
    );
};
