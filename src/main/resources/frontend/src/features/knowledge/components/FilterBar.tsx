import React, { FC } from 'react';
import { Download, RefreshCw, AlertTriangle, Trash, Settings, Play } from 'lucide-react';
import { Tooltip } from '../../../components/Tooltip';
import { TypeFilter, DateFilter } from '../types';
import styles from '../KnowledgeBase.module.css';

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
        <div className={styles.filterBar}>
            <div className={styles.filterLeft}>
                <select className={styles.statusFilter} value={typeFilter} onChange={(e) => onTypeFilterChange(e.target.value as TypeFilter)}>
                    {typeOptions.map(option => <option key={option.value} value={option.value}>{option.label}</option>)}
                </select>
                <select className={styles.statusFilter} value={dateFilter} onChange={(e) => onDateFilterChange(e.target.value as DateFilter)}>
                    {dateOptions.map(option => <option key={option.value} value={option.value}>{option.label}</option>)}
                </select>
                <select className={styles.statusFilter} value={statusFilter} onChange={(e) => onStatusFilterChange(e.target.value)}>
                    {statusOptions.map(option => <option key={option.value} value={option.value}>{option.label}</option>)}
                </select>
                <Tooltip content={selectedCount > 0 ? `Скачать ${selectedCount} выбранных` : 'Выберите элементы для скачивания'} position="top">
                    <button className={`${styles.bulkActionBtn} ${styles.bulkActionAlwaysEnabled} ${styles.bulkDownloadBtn} ${selectedCount > 0 ? styles.bulkDownloadActive : ''}`} onClick={onBulkDownload}>
                        <Download size={18} />
                    </button>
                </Tooltip>
                <Tooltip content={selectedCount > 0 ? `Переиндексировать ${selectedCount} выбранных` : 'Выберите элементы для переиндексации'} position="top">
                    <button className={`${styles.bulkActionBtn} ${styles.bulkActionAlwaysEnabled} ${selectedCount > 0 ? styles.bulkActionActive : ''}`} onClick={onBulkReindex}>
                        <RefreshCw size={18} />
                    </button>
                </Tooltip>
                <Tooltip content="Переиндексировать записи с ошибками" position="top">
                    <button className={`${styles.bulkActionBtn} ${styles.bulkWarningBtn} ${hasSelectedFailed ? styles.bulkWarningActive : ''}`} onClick={onReindexFailed}>
                        <AlertTriangle size={18} />
                    </button>
                </Tooltip>
                <Tooltip content={selectedCount > 0 ? `Удалить ${selectedCount} выбранных` : 'Выберите элементы для удаления'} position="top">
                    <button className={`${styles.bulkActionBtn} ${styles.bulkActionAlwaysEnabled} ${styles.bulkDeleteBtn} ${selectedCount > 0 ? styles.bulkDeleteActive : ''}`} onClick={onBulkDelete}>
                        <Trash size={18} />
                    </button>
                </Tooltip>
                {onBulkGenerateTests && (
                    <Tooltip content={selectedCount > 0 ? `Сгенерировать тесты из ${selectedCount} выбранных` : 'Выберите страницы для генерации тестов'} position="top">
                        <button
                            className={`${styles.bulkActionBtn} ${styles.bulkActionAlwaysEnabled} ${styles.bulkGenerateBtn} ${selectedCount > 0 ? styles.bulkGenerateActive : ''}`}
                            onClick={onBulkGenerateTests}
                        >
                            <Play size={18} />
                        </button>
                    </Tooltip>
                )}
            </div>
            <div className={styles.filterRight}>
                <button className={styles.configBtn} onClick={onOpenConfig}>
                    <Settings size={18} />
                    <span>Конфигурация</span>
                </button>
            </div>
        </div>
    );
};
