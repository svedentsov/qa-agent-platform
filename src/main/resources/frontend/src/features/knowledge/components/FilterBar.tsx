import React, { FC } from 'react';
import { Download, RefreshCw, AlertTriangle, Trash, Settings, Play } from 'lucide-react';
import { TableToolbar, TableToolbarButton, BulkActionButton } from '../../../components/table-toolbar';
import { TypeFilter, DateFilter } from '../types';
import styles from './FilterBar.module.css';

interface FilterBarProps {
    typeFilter: TypeFilter;
    dateFilter: DateFilter;
    statusFilter: string;
    selectedCount: number;
    hasSelectedFailed: boolean;
    onTypeFilterChange: (value: TypeFilter) => void;
    onDateFilterChange: (value: DateFilter) => void;
    onStatusFilterChange: (value: string) => void;
    onBulkDownload: () => void;
    onBulkReindex: () => void;
    onReindexFailed: () => void;
    onBulkDelete: () => void;
    onBulkGenerateTests?: () => void;
    onOpenConfig: () => void;
}

const typeOptions = [
    { value: 'ALL', label: 'Все типы' },
    { value: 'page', label: 'Страницы' },
    { value: 'file', label: 'Файлы' }
];

const statusOptions = [
    { value: 'ALL', label: 'Все статусы' },
    { value: 'SUCCESS', label: 'Готов' },
    { value: 'INDEXING', label: 'Индексация' },
    { value: 'FAILED', label: 'Ошибка' },
    { value: 'PENDING', label: 'Ожидание' }
];

const dateOptions = [
    { value: 'ALL', label: 'За все время' },
    { value: 'today', label: 'Сегодня' },
    { value: '7days', label: 'За последние 7 дней' },
    { value: '30days', label: 'За последние 30 дней' }
];

/**
 * FilterBar - панель фильтров и действий над таблицей базы знаний
 * Использует атомарные компоненты из table-toolbar
 */
export const FilterBar: FC<FilterBarProps> = ({
    typeFilter,
    dateFilter,
    statusFilter,
    selectedCount,
    hasSelectedFailed,
    onTypeFilterChange,
    onDateFilterChange,
    onStatusFilterChange,
    onBulkDownload,
    onBulkReindex,
    onReindexFailed,
    onBulkDelete,
    onBulkGenerateTests,
    onOpenConfig
}) => {
    return (
        <TableToolbar
            left={
                <>
                    {/* Кнопки массовых действий */}
                    <BulkActionButton
                        icon={<Download size={18} />}
                        selectedCount={selectedCount}
                        tooltipWithSelection="Скачать {count} выбранных"
                        tooltipWithoutSelection="Выберите элементы для скачивания"
                        onClick={onBulkDownload}
                    />
                    <BulkActionButton
                        icon={<RefreshCw size={18} />}
                        selectedCount={selectedCount}
                        tooltipWithSelection="Переиндексировать {count} выбранных"
                        tooltipWithoutSelection="Выберите элементы для переиндексации"
                        onClick={onBulkReindex}
                    />
                    <TableToolbarButton
                        icon={<AlertTriangle size={18} />}
                        variant="warning"
                        active={hasSelectedFailed}
                        tooltip="Переиндексировать записи с ошибками"
                        onClick={onReindexFailed}
                    />
                    <BulkActionButton
                        icon={<Trash size={18} />}
                        variant="danger"
                        selectedCount={selectedCount}
                        tooltipWithSelection="Удалить {count} выбранных"
                        tooltipWithoutSelection="Выберите элементы для удаления"
                        onClick={onBulkDelete}
                    />
                    {onBulkGenerateTests && (
                        <BulkActionButton
                            icon={<Play size={18} />}
                            selectedCount={selectedCount}
                            tooltipWithSelection="Сгенерировать тесты из {count} выбранных"
                            tooltipWithoutSelection="Выберите страницы для генерации тестов"
                            onClick={onBulkGenerateTests}
                        />
                    )}

                    {/* Фильтры */}
                    <select 
                        className={styles.filterSelect} 
                        value={typeFilter} 
                        onChange={(e) => onTypeFilterChange(e.target.value as TypeFilter)}
                    >
                        {typeOptions.map(option => (
                            <option key={option.value} value={option.value}>{option.label}</option>
                        ))}
                    </select>
                    <select 
                        className={styles.filterSelect} 
                        value={dateFilter} 
                        onChange={(e) => onDateFilterChange(e.target.value as DateFilter)}
                    >
                        {dateOptions.map(option => (
                            <option key={option.value} value={option.value}>{option.label}</option>
                        ))}
                    </select>
                    <select 
                        className={styles.filterSelect} 
                        value={statusFilter} 
                        onChange={(e) => onStatusFilterChange(e.target.value)}
                    >
                        {statusOptions.map(option => (
                            <option key={option.value} value={option.value}>{option.label}</option>
                        ))}
                    </select>
                </>
            }
            right={
                <TableToolbarButton
                    icon={<Settings size={18} />}
                    iconOnly={false}
                    onClick={onOpenConfig}
                >
                    Конфигурация
                </TableToolbarButton>
            }
        />
    );
};