import React, { FC } from 'react';
import { ArrowUpDown } from 'lucide-react';
import { OllamaModel } from '../../../types';
import { ModelRow } from './ModelRow';
import styles from './ModelList.module.css';

export type SortField = 'name' | 'size' | 'modified_at';

interface ModelListProps {
    models: OllamaModel[];
    defaultModelName?: string;
    sortField: SortField;
    sortDesc: boolean;
    onSort: (field: SortField) => void;
    onDelete: (model: OllamaModel) => void;
}

export const ModelList: FC<ModelListProps> = ({
    models, defaultModelName, sortField, sortDesc, onSort, onDelete
}) => {

    const HeaderCell: FC<{ field: SortField, label: string, className?: string }> = ({ field, label, className }) => (
        <div role="columnheader" className={`${styles.headerCell} ${className || ''}`} onClick={() => onSort(field)}>
            {label}
            {sortField === field && (
                <ArrowUpDown size={14} className={sortDesc ? styles.sortDesc : styles.sortAsc} />
            )}
        </div>
    );

    if (models.length === 0) {
        return <div className={styles.empty}>Модели не найдены</div>;
    }

    return (
        <div className={styles.grid}>
            <div role="row" className={styles.headerRow}>
                <HeaderCell field="name" label="Модель" />
                <HeaderCell field="name" label="Параметры" className={styles.noSort} />
                <HeaderCell field="name" label="Квантование" className={styles.noSort} />
                <HeaderCell field="size" label="Размер" />
                <HeaderCell field="modified_at" label="Дата обновления" />
                <div role="columnheader" className={`${styles.headerCell} ${styles.actionsHeader}`}>Действия</div>
            </div>

            {models.map(model => (
                <ModelRow
                    key={model.digest}
                    model={model}
                    isDefault={model.name === defaultModelName}
                    onDelete={() => onDelete(model)}
                />
            ))}
        </div>
    );
};
